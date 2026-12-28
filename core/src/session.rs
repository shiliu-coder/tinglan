//! Session state: turns inbound packets into events, keeps the latest device
//! state and builds outbound frames.
//!
//! The transport lives elsewhere. The host app opens the L2CAP channel, feeds
//! every inbound packet to [`Session::ingest`] and writes back whatever
//! [`Session::apply`], [`Session::request`] and friends return.

use std::collections::{BTreeMap, VecDeque};
#[cfg(not(target_arch = "wasm32"))]
use std::time::{SystemTime, UNIX_EPOCH};

use crate::bytes::{hex, mac_to_string};
use crate::control::{self, id, ControlCommand, ListeningMode, ListeningModeSet, Setting};
use crate::frame::Frame;
use crate::json::JsonWriter as Json;
use crate::message::{
    self, magic_key, AudioSourceStatus, BatteryComponent, BatteryEntry, BudLocation, Capability, ConnectedDevice,
    EqSettings, HeadTrackingSample, Information, MagicKey, Message, PmeConfig, PressKind,
};
use crate::model::{self, Model};

/// Packet log capacity. Enough to cover a session without growing unbounded.
pub const MAX_LOG_ENTRIES: usize = 600;
/// Longest packet kept verbatim in the log; longer ones are shortened.
const LOG_HEX_LIMIT: usize = 96;
/// Longest Bluetooth name accepted by [`Session::rename`].
pub const MAX_NAME_BYTES: usize = 128;

/// How many buds are in the ear.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
pub enum EarSummary {
    BothIn,
    OneIn,
    NoneIn,
}

impl EarSummary {
    pub fn of(primary: BudLocation, secondary: BudLocation) -> Self {
        match (primary.is_in_ear(), secondary.is_in_ear()) {
            (true, true) => EarSummary::BothIn,
            (true, false) | (false, true) => EarSummary::OneIn,
            (false, false) => EarSummary::NoneIn,
        }
    }

    pub fn key(self) -> &'static str {
        match self {
            EarSummary::BothIn => "bothIn",
            EarSummary::OneIn => "oneIn",
            EarSummary::NoneIn => "noneIn",
        }
    }

    pub fn any_in(self) -> bool {
        self != EarSummary::NoneIn
    }
}

/// What automatic ear detection implies for media playback.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum MediaAction {
    /// At least one bud went in while none was in before.
    Play,
    /// The last bud came out.
    Pause,
}

impl MediaAction {
    pub fn key(self) -> &'static str {
        match self {
            MediaAction::Play => "play",
            MediaAction::Pause => "pause",
        }
    }
}

/// Apple's rule: playback pauses when the last bud leaves the ear and
/// resumes once a bud is back. Taking one bud out while the other stays in
/// changes nothing.
pub fn media_action(previous: EarSummary, now: EarSummary) -> Option<MediaAction> {
    match (previous, now) {
        (EarSummary::NoneIn, now) if now.any_in() => Some(MediaAction::Play),
        (prev, EarSummary::NoneIn) if prev.any_in() => Some(MediaAction::Pause),
        _ => None,
    }
}

/// One entry of the ring-buffered packet log.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct LogEntry {
    /// Unix time in milliseconds.
    pub at_ms: u64,
    pub outgoing: bool,
    pub len: usize,
    /// Uppercase hex, possibly shortened.
    pub hex: String,
}

/// Latest reading per component.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Default)]
pub struct BatteryState {
    pub single: Option<BatteryEntry>,
    pub left: Option<BatteryEntry>,
    pub right: Option<BatteryEntry>,
    pub case: Option<BatteryEntry>,
}

impl BatteryState {
    /// Level to show in compact surfaces: the lower bud level, falling back
    /// to the single (over-ear) reading.
    pub fn headline(&self) -> Option<u8> {
        match (self.left, self.right) {
            (Some(l), Some(r)) => Some(l.level.min(r.level)),
            (Some(l), None) => Some(l.level),
            (None, Some(r)) => Some(r.level),
            (None, None) => self.single.map(|s| s.level),
        }
    }

    pub fn any_charging(&self) -> bool {
        [self.single, self.left, self.right, self.case].iter().flatten().any(|e| e.status.is_charging())
    }

    pub fn to_json(&self) -> String {
        let one = |e: &Option<BatteryEntry>| match e {
            Some(b) => battery_json(b),
            None => "null".to_string(),
        };
        Json::object()
            .raw("single", &one(&self.single))
            .raw("left", &one(&self.left))
            .raw("right", &one(&self.right))
            .raw("case", &one(&self.case))
            .finish()
    }
}

fn battery_json(e: &BatteryEntry) -> String {
    Json::object()
        .str("component", e.component.key())
        .num("level", e.level)
        .str("status", e.status.key())
        .boolean("charging", e.status.is_charging())
        .finish()
}

/// Everything known about the connected accessory.
#[derive(Debug, Clone, PartialEq, Default)]
pub struct DeviceState {
    pub battery: BatteryState,
    pub ear: Option<(BudLocation, BudLocation)>,
    /// Raw values of every control command seen, by identifier.
    pub controls: BTreeMap<u8, [u8; 4]>,
    pub info: Option<Information>,
    pub conversation_level: Option<u8>,
    pub keys: Vec<MagicKey>,
    pub connected_devices: Vec<ConnectedDevice>,
    pub audio_source: Option<([u8; 6], AudioSourceStatus)>,
    pub owns_connection: Option<bool>,
    pub pme: Option<PmeConfig>,
    pub eq: Option<EqSettings>,
    pub capabilities: Vec<Capability>,
    /// Set by [`Session::rename`] until the accessory reports the new name.
    pub renamed_to: Option<String>,
    pub unknown_packets: u32,
}

impl DeviceState {
    pub fn control(&self, id: u8) -> Option<ControlCommand> {
        self.controls.get(&id).map(|raw| ControlCommand { id, raw: *raw })
    }

    /// Typed view of a control command, when the identifier is known.
    pub fn setting(&self, id: u8) -> Option<Setting> {
        Setting::from_control(&self.control(id)?)
    }

    /// State of a `0x01`/`0x02` switch by identifier.
    pub fn toggle(&self, id: u8) -> Option<bool> {
        control::Toggle::from_value(&self.control(id)?.value()).map(|t| t.is_on())
    }

    pub fn listening_mode(&self) -> Option<ListeningMode> {
        ListeningMode::from_byte(self.control(id::LISTENING_MODE)?.first())
    }

    /// Modes in the long-press cycle; all of them until the accessory reports.
    pub fn listening_mode_set(&self) -> ListeningModeSet {
        ListeningModeSet(self.control(id::LISTENING_MODE_CONFIGS).map_or(ListeningModeSet::ALL.0, |c| c.first() & 0x0F))
    }

    pub fn model(&self) -> Option<&'static Model> {
        model::by_model_number(self.info.as_ref()?.model_number())
    }

    pub fn capabilities(&self) -> &'static [model::Capability] {
        self.model().map(|m| m.capabilities).unwrap_or(&[])
    }

    /// The name to show: a pending rename, else the reported name.
    pub fn display_name(&self) -> &str {
        self.renamed_to.as_deref().or_else(|| self.info.as_ref().map(Information::name)).unwrap_or("AirPods")
    }

    pub fn irk(&self) -> Option<&[u8]> {
        message::find_key(&self.keys, magic_key::IRK)
    }

    pub fn enc_key(&self) -> Option<&[u8]> {
        message::find_key(&self.keys, magic_key::ENC_KEY)
    }

    /// Proximity keys as `{"irk":"HEX…","encKey":"HEX…"}`, `null` while
    /// unknown. Kept out of [`DeviceState::to_json`] on purpose so keys never
    /// end up in logs or the cached snapshot.
    pub fn keys_json(&self) -> String {
        let irk = self.irk().map(hex);
        let enc_key = self.enc_key().map(hex);
        Json::object().opt_str("irk", irk.as_deref()).opt_str("encKey", enc_key.as_deref()).finish()
    }

    pub fn to_json(&self) -> String {
        let info = self.info.as_ref();
        let model = self.model();
        let byte_of = |ctrl_id: u8| self.control(ctrl_id).map(|c| c.first() as i64);
        // Typed string value of one control command, if the accessory has
        // reported it in a shape we understand.
        let typed_str = |ctrl_id: u8, pick: &dyn Fn(Setting) -> Option<&'static str>| -> Option<&'static str> {
            self.setting(ctrl_id).and_then(|s| pick(s))
        };
        let hold = match self.setting(id::CLICK_HOLD_MODE) {
            Some(Setting::PressAndHold { right, left }) => Some((right.key(), left.key())),
            _ => None,
        };
        let stem = match self.setting(id::STEM_CONFIG) {
            Some(Setting::RawStemPresses(c)) => c,
            _ => Default::default(),
        };
        let hearing_aid = match self.setting(id::HEARING_AID) {
            Some(Setting::HearingAid { enrolled, enabled }) => (Some(enrolled.is_on()), Some(enabled.is_on())),
            _ => (None, None),
        };

        Json::object()
            .str("name", self.display_name())
            .opt_str("modelNumber", info.map(Information::model_number))
            .opt_str("modelName", model.map(|m| m.name))
            .opt_str("modelKind", model.map(|m| m.kind.key()))
            .arr("capabilities", |a| self.capabilities().iter().fold(a, |a, c| a.push_str(c.key())))
            .opt_str("serialNumber", info.map(Information::serial_number))
            .opt_str("firmwareVersion", info.map(Information::firmware_version))
            .arr("infoFields", |a| match info {
                Some(i) => i.fields.iter().fold(a, |a, f| a.push_str(f)),
                None => a,
            })
            .raw("battery", &self.battery.to_json())
            .obj("ear", |w| {
                let (primary, secondary, summary) = match self.ear {
                    Some((p, s)) => (p.key(), s.key(), EarSummary::of(p, s).key()),
                    None => ("unknown", "unknown", "unknown"),
                };
                w.str("primary", primary).str("secondary", secondary).str("summary", summary)
            })
            .opt_str("listeningMode", self.listening_mode().map(|m| m.key()))
            .num("listeningModeSet", self.listening_mode_set().0 as i64)
            .opt_bool("earDetection", self.toggle(id::EAR_DETECTION))
            .opt_bool("conversationAwareness", self.toggle(id::CONVERSATION_DETECT_CONFIG))
            .opt_bool("allowOff", self.toggle(id::ALLOW_OFF_OPTION))
            .opt_bool("oneBudNoiseControl", self.toggle(id::ONE_BUD_ANC_MODE))
            .opt_bool("automaticConnection", self.toggle(id::AUTOMATIC_CONNECTION))
            .opt_bool("volumeSwipe", self.toggle(id::VOLUME_SWIPE_MODE))
            .opt_bool("personalizedVolume", self.toggle(id::ADAPTIVE_VOLUME_CONFIG))
            .opt_bool("inCaseTone", self.toggle(id::IN_CASE_TONE_CONFIG))
            .opt_bool("hearingAssist", self.toggle(id::HEARING_ASSIST_CONFIG))
            .opt_bool("sleepDetection", self.toggle(id::SLEEP_DETECTION_CONFIG))
            .opt_bool("allowAutoConnect", self.toggle(id::ALLOW_AUTO_CONNECT))
            .opt_bool("hpsGainSwipe", self.toggle(id::HPS_GAIN_SWIPE))
            .opt_bool("dynamicEndOfCharge", self.toggle(id::DYNAMIC_END_OF_CHARGE))
            .opt_bool("voiceTrigger", self.toggle(id::VOICE_TRIGGER))
            .opt_bool("autoAnswer", self.toggle(id::AUTO_ANSWER_MODE))
            .opt_bool("softwareMute", self.toggle(id::SOFTWARE_MUTE_CONFIG))
            .opt_bool("heartRate", self.toggle(id::HRM_STATE))
            .opt_bool("siriMultitone", self.toggle(id::SIRI_MULTITONE_CONFIG))
            .opt_bool("hearingProtection", self.toggle(id::PPE_TOGGLE_CONFIG))
            .opt_num("hearingProtectionLevel", byte_of(id::PPE_CAP_LEVEL_CONFIG))
            .opt_num("adaptiveStrength", byte_of(id::AUTO_ANC_STRENGTH))
            .opt_num("chimeVolume", byte_of(id::CHIME_VOLUME))
            .opt_num("inCaseToneVolume", byte_of(id::IN_CASE_TONE_VOLUME))
            .opt_str("microphone", typed_str(id::MIC_MODE, &|s| match s {
                Setting::Microphone(v) => Some(v.key()),
                _ => None,
            }))
            .opt_str("volumeSwipeSpeed", typed_str(id::VOLUME_SWIPE_INTERVAL, &|s| match s {
                Setting::VolumeSwipeSpeed(v) => Some(v.key()),
                _ => None,
            }))
            .opt_str("doublePressSpeed", typed_str(id::DOUBLE_CLICK_INTERVAL, &|s| match s {
                Setting::DoublePressSpeed(v) => Some(v.key()),
                _ => None,
            }))
            .opt_str("holdDuration", typed_str(id::CLICK_HOLD_INTERVAL, &|s| match s {
                Setting::HoldDuration(v) => Some(v.key()),
                _ => None,
            }))
            .opt_str("singlePress", typed_str(id::SINGLE_CLICK_MODE, &|s| match s {
                Setting::SinglePress(v) => Some(v.key()),
                _ => None,
            }))
            .opt_str("doublePress", typed_str(id::DOUBLE_CLICK_MODE, &|s| match s {
                Setting::DoublePress(v) => Some(v.key()),
                _ => None,
            }))
            .opt_str("crownRotation", typed_str(id::CROWN_ROTATION_DIRECTION, &|s| match s {
                Setting::CrownRotation(v) => Some(v.key()),
                _ => None,
            }))
            .obj("pressAndHold", |w| w.opt_str("right", hold.map(|h| h.0)).opt_str("left", hold.map(|h| h.1)))
            .obj("rawStemPresses", |w| {
                w.boolean("single", stem.single())
                    .boolean("double", stem.double())
                    .boolean("triple", stem.triple())
                    .boolean("long", stem.long())
            })
            .obj("hearingAid", |w| w.opt_bool("enrolled", hearing_aid.0).opt_bool("enabled", hearing_aid.1))
            .opt_num("conversationLevel", self.conversation_level.map(i64::from))
            .opt_bool("ownsConnection", self.owns_connection)
            .obj("audioSource", |w| match self.audio_source {
                Some((mac, status)) => w.str("mac", &mac_to_string(&mac)).str("status", status.key()),
                None => w.raw("mac", "null").raw("status", "null"),
            })
            .arr("connectedDevices", |a| self.connected_devices.iter().fold(a, |a, d| a.push_str(&mac_to_string(&d.mac))))
            .obj("tone", |w| match self.pme {
                Some(p) => w
                    .boolean("phone", p.phone_enabled)
                    .boolean("media", p.media_enabled)
                    .arr("eq", |a| p.eq.iter().fold(a, |a, g| a.push_float(*g))),
                None => w.raw("phone", "null").raw("media", "null").raw("eq", "null"),
            })
            .obj("eq", |w| match self.eq {
                Some(e) => w.num("state", e.state).num("low", e.low).num("mid", e.mid).num("high", e.high),
                None => w.raw("state", "null"),
            })
            .obj("rawControls", |w| {
                self.controls.iter().fold(w, |w, (ctrl_id, raw)| {
                    w.arr(&ctrl_id.to_string(), |a| ControlCommand { id: *ctrl_id, raw: *raw }.value().iter().fold(a, |a, b| a.push_num(*b)))
                })
            })
            .num("unknownPackets", self.unknown_packets as i64)
            .finish()
    }
}

/// Something worth telling the host app about.
#[derive(Debug, Clone, PartialEq)]
pub enum Event {
    /// A connect / disconnect frame on the control channel.
    Link {
        kind: &'static str,
        status: u16,
        major: u16,
        minor: u16,
        features: u64,
    },
    /// Bytes that could not be interpreted.
    Undecodable { hex: String },
    Battery(BatteryState),
    EarDetection {
        primary: BudLocation,
        secondary: BudLocation,
        summary: EarSummary,
        /// `None` for the first report after connecting.
        previous: Option<EarSummary>,
        /// Suggested media action for this transition.
        action: Option<MediaAction>,
    },
    ListeningMode(ListeningMode),
    ConversationAwareness {
        level: Option<u8>,
        /// `Some(true)` when someone starts speaking, `Some(false)` when the
        /// volume should be restored.
        speaking: Option<bool>,
    },
    StemPress {
        kind: PressKind,
        bud: message::Bud,
    },
    /// Device information arrived or changed.
    Information,
    MagicKeys,
    ConnectedDevices,
    AudioSource {
        mac: [u8; 6],
        status: AudioSourceStatus,
    },
    /// Whether this host owns the audio route.
    Ownership(bool),
    HeadTracking(HeadTrackingSample),
    PmeConfig(PmeConfig),
    Eq(EqSettings),
    Capabilities,
    /// Routing message from another connected device.
    SmartRouting {
        target: String,
        release_ownership: bool,
        show_nearby: bool,
        reversed: bool,
    },
    /// A control command without a dedicated event.
    Control {
        id: u8,
        value: Vec<u8>,
    },
    Unknown {
        ty: u16,
        body_hex: String,
    },
    UnknownFrame {
        kind: u16,
        service: u16,
    },
}

impl Event {
    pub fn to_json(&self) -> String {
        match self {
            Event::Link { kind, status, major, minor, features } => Json::object()
                .str("type", "link")
                .str("kind", kind)
                .num("status", *status as i64)
                .num("major", *major as i64)
                .num("minor", *minor as i64)
                .num("features", *features as i64)
                .finish(),
            Event::Undecodable { hex } => Json::object().str("type", "undecodable").str("hex", hex).finish(),
            Event::Battery(battery) => Json::object().str("type", "battery").raw("battery", &battery.to_json()).finish(),
            Event::EarDetection { primary, secondary, summary, previous, action } => Json::object()
                .str("type", "earDetection")
                .str("primary", primary.key())
                .str("secondary", secondary.key())
                .str("summary", summary.key())
                .opt_str("previous", previous.map(|p| p.key()))
                .opt_str("action", action.map(|a| a.key()))
                .finish(),
            Event::ListeningMode(mode) => Json::object().str("type", "listeningMode").str("mode", mode.key()).finish(),
            Event::ConversationAwareness { level, speaking } => Json::object()
                .str("type", "conversationAwareness")
                .opt_num("level", level.map(i64::from))
                .opt_bool("speaking", *speaking)
                .finish(),
            Event::StemPress { kind, bud } => {
                Json::object().str("type", "stemPress").str("press", kind.key()).str("bud", bud.key()).finish()
            }
            Event::Information => Json::object().str("type", "information").finish(),
            Event::MagicKeys => Json::object().str("type", "magicKeys").finish(),
            Event::ConnectedDevices => Json::object().str("type", "connectedDevices").finish(),
            Event::AudioSource { mac, status } => {
                Json::object().str("type", "audioSource").str("mac", &mac_to_string(mac)).str("status", status.key()).finish()
            }
            Event::Ownership(owns) => Json::object().str("type", "ownership").boolean("owns", *owns).finish(),
            Event::HeadTracking(sample) => Json::object()
                .str("type", "headTracking")
                .num("o1", sample.orientation[0] as i64)
                .num("o2", sample.orientation[1] as i64)
                .num("o3", sample.orientation[2] as i64)
                .num("horizontal", sample.horizontal_accel as i64)
                .num("vertical", sample.vertical_accel as i64)
                .finish(),
            Event::PmeConfig(cfg) => Json::object()
                .str("type", "tone")
                .boolean("phone", cfg.phone_enabled)
                .boolean("media", cfg.media_enabled)
                .arr("eq", |a| cfg.eq.iter().fold(a, |a, g| a.push_float(*g)))
                .finish(),
            Event::Eq(eq) => Json::object()
                .str("type", "eq")
                .num("state", eq.state)
                .num("low", eq.low)
                .num("mid", eq.mid)
                .num("high", eq.high)
                .finish(),
            Event::Capabilities => Json::object().str("type", "capabilities").finish(),
            Event::SmartRouting { target, release_ownership, show_nearby, reversed } => Json::object()
                .str("type", "smartRouting")
                .str("target", target)
                .boolean("releaseOwnership", *release_ownership)
                .boolean("showNearby", *show_nearby)
                .boolean("reversed", *reversed)
                .finish(),
            Event::Control { id, value } => Json::object()
                .str("type", "control")
                .num("id", *id as i64)
                .opt_str("name", control::name(*id))
                .arr("value", |a| value.iter().fold(a, |a, b| a.push_num(*b)))
                .finish(),
            Event::Unknown { ty, body_hex } => {
                Json::object().str("type", "unknown").num("opcode", *ty as i64).str("body", body_hex).finish()
            }
            Event::UnknownFrame { kind, service } => {
                Json::object().str("type", "unknownFrame").num("kind", *kind as i64).num("service", *service as i64).finish()
            }
        }
    }
}

/// Serializes events as a JSON array.
pub fn events_json(events: &[Event]) -> String {
    events.iter().fold(Json::array(), |a, e| a.push_raw(&e.to_json())).finish()
}

/// One-shot requests beyond typed settings.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
#[repr(i32)]
pub enum Request {
    Battery = 0,
    EarDetection = 1,
    MagicKeys = 2,
    ConnectedDevices = 3,
    AudioSource = 4,
    HeadTrackingStart = 5,
    HeadTrackingStop = 6,
    ClaimOwnership = 7,
    ReleaseOwnership = 8,
    /// Must precede tone/EQ configuration on some firmware.
    ToneConfigEnable = 9,
    Capabilities = 10,
    Notifications = 11,
    FeatureFlags = 12,
}

impl Request {
    pub fn from_i32(v: i32) -> Option<Request> {
        Some(match v {
            0 => Request::Battery,
            1 => Request::EarDetection,
            2 => Request::MagicKeys,
            3 => Request::ConnectedDevices,
            4 => Request::AudioSource,
            5 => Request::HeadTrackingStart,
            6 => Request::HeadTrackingStop,
            7 => Request::ClaimOwnership,
            8 => Request::ReleaseOwnership,
            9 => Request::ToneConfigEnable,
            10 => Request::Capabilities,
            11 => Request::Notifications,
            12 => Request::FeatureFlags,
            _ => return None,
        })
    }
}

/// A frame to send, preceded by a pause.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct StartupStep {
    /// Milliseconds to wait before sending, counted from the previous step.
    pub delay_ms: u32,
    pub frame: Vec<u8>,
}

/// Serializes startup steps for the JNI bridge: per step a 32-bit delay, a
/// 32-bit length and the frame bytes, all little-endian.
pub fn encode_steps(steps: &[StartupStep]) -> Vec<u8> {
    let total: usize = steps.iter().map(|s| s.frame.len()).sum();
    let mut out = Vec::with_capacity(steps.len() * 8 + total);
    for step in steps {
        out.extend_from_slice(&step.delay_ms.to_le_bytes());
        out.extend_from_slice(&(step.frame.len() as u32).to_le_bytes());
        out.extend_from_slice(&step.frame);
    }
    out
}

#[cfg(not(target_arch = "wasm32"))]
fn now_ms() -> u64 {
    SystemTime::now().duration_since(UNIX_EPOCH).map(|d| d.as_millis() as u64).unwrap_or(0)
}

/// WebAssembly has no clock of its own; the host provides `env.pod_host_now_ms`
/// (the WebView glue answers it with `Date.now()`).
#[cfg(target_arch = "wasm32")]
fn now_ms() -> u64 {
    #[link(wasm_import_module = "env")]
    extern "C" {
        fn pod_host_now_ms() -> f64;
    }
    unsafe { pod_host_now_ms() as u64 }
}

fn ownership_frame(owns: bool) -> Vec<u8> {
    Frame::message(Message::Control(ControlCommand { id: id::OWNS_CONNECTION, raw: [u8::from(owns), 0, 0, 0] })).encode()
}

/// State machine for one connection to an accessory.
#[derive(Debug)]
pub struct Session {
    pub state: DeviceState,
    /// Whether the startup sequence claims the audio route. This mirrors
    /// what Apple devices do, but takes over from another connected device.
    pub claim_ownership_on_start: bool,
    log: VecDeque<LogEntry>,
}

impl Default for Session {
    fn default() -> Self {
        Session::new()
    }
}

impl Session {
    pub fn new() -> Session {
        Session { state: DeviceState::default(), claim_ownership_on_start: true, log: VecDeque::new() }
    }

    /// Frames to send right after the channel opens. The handshake must come
    /// first or the earbuds stay silent; the sequence is repeated because
    /// early packets can get lost while the accessory settles.
    pub fn startup_steps(&mut self) -> Vec<StartupStep> {
        const ALL: u32 = 0xFFFF_FFFF;
        let flags = || Frame::message(Message::feature_flags(message::DEFAULT_FEATURE_FLAGS)).encode();
        let handshake = || Frame::handshake().encode();
        let notifications = || Frame::message(Message::notification_filter(ALL)).encode();
        let keys = || Frame::message(Message::magic_keys_request(magic_key::IRK | magic_key::ENC_KEY)).encode();

        let mut steps = vec![
            StartupStep { delay_ms: 0, frame: handshake() },
            StartupStep { delay_ms: 60, frame: flags() },
            StartupStep { delay_ms: 60, frame: notifications() },
            StartupStep { delay_ms: 60, frame: keys() },
            StartupStep { delay_ms: 240, frame: handshake() },
            StartupStep { delay_ms: 200, frame: flags() },
            StartupStep { delay_ms: 200, frame: notifications() },
            StartupStep { delay_ms: 200, frame: Frame::message(Message::selective_speech_listening_enable()).encode() },
            StartupStep { delay_ms: 200, frame: keys() },
        ];
        if self.claim_ownership_on_start {
            steps.push(StartupStep { delay_ms: 200, frame: ownership_frame(true) });
        }
        steps.extend([
            StartupStep { delay_ms: 3000, frame: handshake() },
            StartupStep { delay_ms: 200, frame: flags() },
            StartupStep { delay_ms: 200, frame: notifications() },
        ]);
        for step in &steps {
            self.log_packet(true, &step.frame);
        }
        steps
    }

    /// Feeds one inbound packet (an L2CAP SDU) and returns what changed.
    pub fn ingest(&mut self, sdu: &[u8]) -> Vec<Event> {
        self.log_packet(false, sdu);
        let mut events = Vec::new();
        let (frames, used) = Frame::decode_all(sdu);
        let decoded = frames.len();
        for frame in frames {
            self.handle_frame(frame, &mut events);
        }
        if decoded == 0 || used < sdu.len() {
            events.push(Event::Undecodable { hex: hex(&sdu[used..]) });
        }
        events
    }

    fn handle_frame(&mut self, frame: Frame, events: &mut Vec<Event>) {
        match frame {
            Frame::Message(message) => self.handle_message(message, events),
            Frame::Connect { major, minor, features } => {
                events.push(Event::Link { kind: "connect", status: 0, major, minor, features })
            }
            Frame::ConnectResponse { status, major, minor, features } => {
                events.push(Event::Link { kind: "connectResponse", status, major, minor, features })
            }
            Frame::Disconnect { status } => events.push(Event::Link { kind: "disconnect", status, major: 0, minor: 0, features: 0 }),
            Frame::DisconnectResponse { status } => {
                events.push(Event::Link { kind: "disconnectResponse", status, major: 0, minor: 0, features: 0 })
            }
            Frame::Unknown { kind, service, body } => {
                let _ = body;
                events.push(Event::UnknownFrame { kind, service })
            }
        }
    }

    fn handle_message(&mut self, message: Message, events: &mut Vec<Event>) {
        match message {
            Message::Capabilities(caps) => {
                self.state.capabilities = caps;
                events.push(Event::Capabilities);
            }
            Message::BatteryInfo(entries) => {
                for e in entries {
                    let slot = match e.component {
                        BatteryComponent::Left => &mut self.state.battery.left,
                        BatteryComponent::Right => &mut self.state.battery.right,
                        BatteryComponent::Case => &mut self.state.battery.case,
                        BatteryComponent::Single => &mut self.state.battery.single,
                        BatteryComponent::Other(_) => continue,
                    };
                    *slot = Some(e);
                }
                events.push(Event::Battery(self.state.battery));
            }
            Message::EarDetection { primary, secondary } => {
                let previous = self.ear_summary();
                let summary = EarSummary::of(primary, secondary);
                self.state.ear = Some((primary, secondary));
                let action = previous.and_then(|p| media_action(p, summary));
                events.push(Event::EarDetection { primary, secondary, summary, previous, action });
            }
            Message::Control(cmd) => {
                self.state.controls.insert(cmd.id, cmd.raw);
                if cmd.id == id::LISTENING_MODE {
                    if let Some(mode) = ListeningMode::from_byte(cmd.first()) {
                        events.push(Event::ListeningMode(mode));
                    }
                }
                if cmd.id == id::OWNS_CONNECTION {
                    let owns = cmd.first() == 1;
                    self.state.owns_connection = Some(owns);
                    events.push(Event::Ownership(owns));
                }
                events.push(Event::Control { id: cmd.id, value: cmd.value() });
            }
            Message::ConversationAwareness { level, .. } => {
                self.state.conversation_level = level;
                let speaking = match level {
                    Some(1) | Some(2) => Some(true),
                    Some(6) | Some(8) | Some(9) => Some(false),
                    _ => None,
                };
                events.push(Event::ConversationAwareness { level, speaking });
            }
            Message::StemPress { kind, bud } => events.push(Event::StemPress { kind, bud }),
            Message::Information(info) => {
                // After a rename the accessory keeps reporting the old name
                // for a while; the override stays until the new one lands.
                if self.state.renamed_to.as_deref() == Some(info.name()) {
                    self.state.renamed_to = None;
                }
                self.state.info = Some(info);
                events.push(Event::Information);
            }
            Message::MagicKeys(keys) => {
                self.state.keys = keys;
                events.push(Event::MagicKeys);
            }
            Message::ConnectedDevices(devices) => {
                self.state.connected_devices = devices;
                events.push(Event::ConnectedDevices);
            }
            Message::AudioSource { mac, status } => {
                self.state.audio_source = Some((mac, status));
                events.push(Event::AudioSource { mac, status });
            }
            Message::SmartRouting { target, text } => events.push(Event::SmartRouting {
                target: mac_to_string(&target),
                release_ownership: text.contains("SetOwnershipToFalse"),
                show_nearby: text.contains("ShowNearbyUI"),
                reversed: text.contains("ReverseBannerTapped"),
            }),
            Message::HeadTracking { sample, .. } => {
                if let Some(sample) = sample {
                    events.push(Event::HeadTracking(sample));
                }
            }
            Message::PmeConfig(cfg) => {
                self.state.pme = Some(cfg);
                events.push(Event::PmeConfig(cfg));
            }
            Message::Eq(eq) => {
                self.state.eq = Some(eq);
                events.push(Event::Eq(eq));
            }
            Message::Request { ty, payload } => {
                self.state.unknown_packets += 1;
                events.push(Event::Unknown { ty, body_hex: hex(&payload) });
            }
            Message::Unknown { ty, body } => {
                self.state.unknown_packets += 1;
                events.push(Event::Unknown { ty, body_hex: hex(&body) });
            }
            // Echoes of our own frames carry no news.
            Message::SetNotificationFilter(_) | Message::SourceFeatureCapabilities(_) | Message::Rename(_) => {}
        }
    }

    pub fn ear_summary(&self) -> Option<EarSummary> {
        self.state.ear.map(|(p, s)| EarSummary::of(p, s))
    }

    /// Sends an arbitrary message.
    pub fn send(&mut self, message: Message) -> Vec<u8> {
        let bytes = Frame::message(message).encode();
        self.log_packet(true, &bytes);
        bytes
    }

    /// Changes a setting. Local state updates immediately so the UI stays
    /// responsive; the accessory confirms with a Control message.
    pub fn apply(&mut self, setting: Setting) -> Vec<u8> {
        let cmd = setting.control_command();
        self.state.controls.insert(cmd.id, cmd.raw);
        self.send(Message::control(cmd))
    }

    pub fn request(&mut self, request: Request) -> Vec<u8> {
        let message = match request {
            Request::Battery => Message::battery_request(),
            Request::EarDetection => Message::ear_detection_request(),
            Request::MagicKeys => Message::magic_keys_request(magic_key::IRK | magic_key::ENC_KEY),
            Request::ConnectedDevices => Message::connected_devices_request(),
            Request::AudioSource => Message::audio_source_request(),
            Request::HeadTrackingStart => Message::head_tracking_start(),
            Request::HeadTrackingStop => Message::head_tracking_stop(),
            Request::ClaimOwnership => return self.set_ownership(true),
            Request::ReleaseOwnership => return self.set_ownership(false),
            Request::ToneConfigEnable => Message::selective_speech_listening_enable(),
            Request::Capabilities => Message::capabilities_request(),
            Request::Notifications => Message::notification_filter(0xFFFF_FFFF),
            Request::FeatureFlags => Message::feature_flags(message::DEFAULT_FEATURE_FLAGS),
        };
        self.send(message)
    }

    fn set_ownership(&mut self, owns: bool) -> Vec<u8> {
        self.state.owns_connection = Some(owns);
        let bytes = ownership_frame(owns);
        self.log_packet(true, &bytes);
        bytes
    }

    /// Renames the accessory. Android keeps the old Bluetooth name until the
    /// earbuds are re-paired; [`DeviceState::display_name`] covers the gap.
    pub fn rename(&mut self, name: &str) -> Vec<u8> {
        let mut trimmed = String::new();
        for ch in name.trim().chars() {
            if trimmed.len() + ch.len_utf8() > MAX_NAME_BYTES {
                break;
            }
            trimmed.push(ch);
        }
        let name = if trimmed.is_empty() { "AirPods".to_string() } else { trimmed };
        self.state.renamed_to = Some(name.clone());
        self.send(Message::rename(&name))
    }

    /// Headphone accommodation (tone) for phone and media audio.
    pub fn set_tone(&mut self, phone: bool, media: bool, eq: &[f32; 8]) -> Vec<u8> {
        self.state.pme = Some(PmeConfig { phone_enabled: phone, media_enabled: media, eq: *eq });
        self.send(Message::pme_config(phone, media, eq))
    }

    /// Three-band custom equalizer. `enabled` switches the custom bands in.
    pub fn set_eq(&mut self, enabled: bool, low: u8, mid: u8, high: u8) -> Vec<u8> {
        let eq = EqSettings { state: u8::from(enabled) + 1, low: low.min(100), mid: mid.min(100), high: high.min(100) };
        self.state.eq = Some(eq);
        self.send(Message::Eq(eq))
    }

    /// Drops everything that only holds for one connection. Device identity
    /// (information, keys) is kept so the UI and the BLE popup keep working
    /// while disconnected.
    pub fn disconnected(&mut self) {
        let kept_info = self.state.info.take();
        let kept_keys = std::mem::take(&mut self.state.keys);
        let renamed = self.state.renamed_to.take();
        self.state = DeviceState::default();
        self.state.info = kept_info;
        self.state.keys = kept_keys;
        self.state.renamed_to = renamed;
    }

    /// The packet log as a JSON array, oldest first, limited to the last
    /// `max` entries.
    pub fn packet_log_json(&self, max: usize) -> String {
        let skip = self.log.len().saturating_sub(max);
        self.log
            .iter()
            .skip(skip)
            .fold(Json::array(), |a, e| {
                a.push_obj(|o| {
                    o.num("t", e.at_ms as i64)
                        .str("dir", if e.outgoing { "out" } else { "in" })
                        .num("len", e.len as i64)
                        .str("hex", &e.hex)
                })
            })
            .finish()
    }

    fn log_packet(&mut self, outgoing: bool, bytes: &[u8]) {
        let shown = &bytes[..bytes.len().min(LOG_HEX_LIMIT)];
        let mut h = hex(shown);
        if shown.len() < bytes.len() {
            h.push('…');
        }
        self.log.push_back(LogEntry { at_ms: now_ms(), outgoing, len: bytes.len(), hex: h });
        while self.log.len() > MAX_LOG_ENTRIES {
            self.log.pop_front();
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::bytes::parse_hex;
    use crate::message::{Bud, BatteryStatus};

    fn pkt(s: &str) -> Vec<u8> {
        parse_hex(s).unwrap()
    }

    /// A frame carrying an Information message with the given string fields.
    fn information_packet(fields: &[&str]) -> Vec<u8> {
        let info = Information { fields: fields.iter().map(|f| f.to_string()).collect() };
        let mut packet = vec![0x04, 0x00, 0x04, 0x00];
        packet.extend(Message::Information(info).encode_body());
        packet
    }

    /// JSON of the single event, asserting there was exactly one.
    fn one(events: &[Event]) -> String {
        assert_eq!(events.len(), 1, "expected one event, got {events:?}");
        events[0].to_json()
    }

    #[test]
    fn ear_summary_and_media_policy() {
        use BudLocation::*;
        assert_eq!(EarSummary::of(InEar, InEar), EarSummary::BothIn);
        assert_eq!(EarSummary::of(InEar, OutOfEar), EarSummary::OneIn);
        assert_eq!(EarSummary::of(InCase, Disconnected), EarSummary::NoneIn);
        assert!(EarSummary::OneIn.any_in());
        assert_eq!(EarSummary::NoneIn.key(), "noneIn");

        assert_eq!(media_action(EarSummary::NoneIn, EarSummary::OneIn), Some(MediaAction::Play));
        assert_eq!(media_action(EarSummary::NoneIn, EarSummary::BothIn), Some(MediaAction::Play));
        assert_eq!(media_action(EarSummary::OneIn, EarSummary::NoneIn), Some(MediaAction::Pause));
        assert_eq!(media_action(EarSummary::BothIn, EarSummary::NoneIn), Some(MediaAction::Pause));
        // One bud out, one bud in: keep playing. Same state repeated: nothing.
        assert_eq!(media_action(EarSummary::BothIn, EarSummary::OneIn), None);
        assert_eq!(media_action(EarSummary::OneIn, EarSummary::BothIn), None);
        assert_eq!(media_action(EarSummary::NoneIn, EarSummary::NoneIn), None);
        assert_eq!(media_action(EarSummary::BothIn, EarSummary::BothIn), None);
        assert_eq!(MediaAction::Play.key(), "play");
    }

    #[test]
    fn battery_events_track_components() {
        let mut s = Session::new();
        // right 100, left 99 (charging), case 17
        let json = one(&s.ingest(&pkt("04 00 04 00 04 00 03 02 01 64 02 01 04 01 63 01 01 08 01 11 02 01")));
        assert!(json.contains(r#""right":{"component":"right","level":100,"status":"discharging","charging":false}"#), "{json}");
        assert!(json.contains(r#""left":{"component":"left","level":99,"status":"charging","charging":true}"#), "{json}");
        assert!(json.contains(r#""case":{"component":"case","level":17"#), "{json}");
        assert_eq!(s.state.battery.headline(), Some(99));
        assert!(s.state.battery.any_charging());

        // A single-bud update only replaces that bud.
        s.ingest(&pkt("04 00 04 00 04 00 01 02 01 50 02 01"));
        assert_eq!(s.state.battery.right.unwrap().level, 80);
        assert_eq!(s.state.battery.left.unwrap().level, 99);
        assert_eq!(s.state.battery.headline(), Some(80));

        // A disconnected bud keeps its last level but reports the status.
        s.ingest(&pkt("04 00 04 00 04 00 01 04 01 63 04 01"));
        assert_eq!(s.state.battery.left.unwrap().status, BatteryStatus::Disconnected);
        assert!(!s.state.battery.any_charging());

        // Over-ear models report a single battery.
        s.ingest(&pkt("04 00 04 00 04 00 01 01 01 55 02 01"));
        assert_eq!(s.state.battery.headline(), Some(80));
        let mut over_ear = BatteryState::default();
        over_ear.single = Some(BatteryEntry { component: BatteryComponent::Single, kind: 1, level: 70, status: BatteryStatus::Discharging, extra: 1 });
        assert_eq!(over_ear.headline(), Some(70));
        assert_eq!(BatteryState::default().headline(), None);
        assert!(!BatteryState::default().any_charging());
    }

    #[test]
    fn ear_detection_transitions() {
        let mut s = Session::new();
        let first = one(&s.ingest(&pkt("04 00 04 00 06 00 00 00")));
        assert!(first.contains(r#""summary":"bothIn","previous":null,"action":null"#), "{first}");

        let out = one(&s.ingest(&pkt("04 00 04 00 06 00 01 00")));
        assert!(out.contains(r#""primary":"outOfEar","secondary":"inEar","summary":"oneIn","previous":"bothIn","action":null"#), "{out}");

        let out = one(&s.ingest(&pkt("04 00 04 00 06 00 01 01")));
        assert!(out.contains(r#""summary":"noneIn","previous":"oneIn","action":"pause""#), "{out}");

        let out = one(&s.ingest(&pkt("04 00 04 00 06 00 02 00")));
        assert!(out.contains(r#""summary":"oneIn","previous":"noneIn","action":"play""#), "{out}");
        assert_eq!(s.ear_summary(), Some(EarSummary::OneIn));
        assert_eq!(Session::new().ear_summary(), None);
    }

    #[test]
    fn control_events_update_state() {
        let mut s = Session::new();
        // Transparency selected on the stem.
        let ev = s.ingest(&pkt("04 00 04 00 09 00 0D 03 00 00 00"));
        assert_eq!(ev.len(), 2);
        assert_eq!(ev[0].to_json(), r#"{"type":"listeningMode","mode":"transparency"}"#);
        assert_eq!(ev[1].to_json(), r#"{"type":"control","id":13,"name":"listeningMode","value":[3]}"#);
        assert_eq!(s.state.listening_mode(), Some(ListeningMode::Transparency));

        // Conversation awareness enabled; ownership claimed; a two-byte value.
        s.ingest(&pkt("04 00 04 00 09 00 28 01 00 00 00"));
        assert_eq!(s.state.toggle(id::CONVERSATION_DETECT_CONFIG), Some(true));
        let ev = s.ingest(&pkt("04 00 04 00 09 00 06 01 00 00 00"));
        assert_eq!(ev.len(), 2);
        assert_eq!(ev[0].to_json(), r#"{"type":"ownership","owns":true}"#);
        assert_eq!(ev[1].to_json(), r#"{"type":"control","id":6,"name":"ownsConnection","value":[1]}"#);
        assert_eq!(s.state.owns_connection, Some(true));
        s.ingest(&pkt("04 00 04 00 09 00 16 01 05 00 00"));
        assert_eq!(
            s.state.setting(id::CLICK_HOLD_MODE),
            Some(Setting::PressAndHold { right: control::PressHoldAction::NoiseControl, left: control::PressHoldAction::Assistant })
        );
        s.ingest(&pkt("04 00 04 00 09 00 1A 0B 00 00 00"));
        assert_eq!(s.state.listening_mode_set().0, 0x0B);
        assert_eq!(s.state.toggle(id::EAR_DETECTION), None);
        assert_eq!(s.state.setting(id::EAR_DETECTION), None);
    }

    #[test]
    fn conversation_awareness_and_stem_press() {
        let mut s = Session::new();
        let j = one(&s.ingest(&pkt("04 00 04 00 4B 00 02 00 01 01")));
        assert_eq!(j, r#"{"type":"conversationAwareness","level":1,"speaking":true}"#);
        let j = one(&s.ingest(&pkt("04 00 04 00 4B 00 02 00 01 03")));
        assert_eq!(j, r#"{"type":"conversationAwareness","level":3,"speaking":null}"#);
        let j = one(&s.ingest(&pkt("04 00 04 00 4B 00 02 00 01 09")));
        assert_eq!(j, r#"{"type":"conversationAwareness","level":9,"speaking":false}"#);
        assert_eq!(s.state.conversation_level, Some(9));

        let j = one(&s.ingest(&pkt("04 00 04 00 19 00 06 02")));
        assert_eq!(j, r#"{"type":"stemPress","press":"double","bud":"right"}"#);
        assert_eq!(Bud::from_byte(2), Bud::Right);
    }

    #[test]
    fn information_magic_keys_and_routing() {
        let mut s = Session::new();
        let info = Information {
            fields: ["AirPods Pro", "A3048", "Apple Inc.", "TESTSERIAL01", "1.2.3.4", "1.0.0"]
                .iter()
                .map(|s| s.to_string())
                .collect(),
        };
        let mut packet = vec![0x04, 0x00, 0x04, 0x00];
        packet.extend(Message::Information(info).encode_body());
        let ev = s.ingest(&packet);
        assert_eq!(one(&ev), r#"{"type":"information"}"#);
        assert_eq!(s.state.display_name(), "AirPods Pro");
        assert_eq!(s.state.model().unwrap().kind, model::ModelKind::AirPodsPro2UsbC);
        assert!(s.state.capabilities().contains(&model::Capability::HearingAid));

        let ev = s.ingest(&pkt("04 00 04 00 31 00 02 01 00 02 00 AA BB 04 00 02 00 CC DD"));
        assert_eq!(one(&ev), r#"{"type":"magicKeys"}"#);
        assert_eq!(s.state.irk(), Some(&[0xAA, 0xBB][..]));
        assert_eq!(s.state.enc_key(), Some(&[0xCC, 0xDD][..]));

        let mut routing = pkt("04 00 04 00 11 00 06 05 04 03 02 01 14 00 01");
        routing.extend_from_slice(b"SetOwnershipToFalse");
        let j = one(&s.ingest(&routing));
        assert!(j.contains(r#""type":"smartRouting","target":"01:02:03:04:05:06","releaseOwnership":true,"showNearby":false,"reversed":false"#), "{j}");

        let mut routing = pkt("04 00 04 00 10 00 06 05 04 03 02 01 21 00 01");
        routing.extend_from_slice(b"ShowNearbyUI\x01ReverseBannerTapped");
        let j = one(&s.ingest(&routing));
        assert!(j.contains(r#""releaseOwnership":false,"showNearby":true,"reversed":true"#), "{j}");
    }

    #[test]
    fn audio_source_and_connected_devices() {
        let mut s = Session::new();
        let ev = s.ingest(&pkt("04 00 04 00 0E 00 06 05 04 03 02 01 02"));
        assert_eq!(one(&ev), r#"{"type":"audioSource","mac":"01:02:03:04:05:06","status":"playingMedia"}"#);
        assert_eq!(s.state.audio_source.map(|a| a.1), Some(AudioSourceStatus::PlayingMedia));

        let ev = s.ingest(&pkt("04 00 04 00 2E 00 01 00 02 06 05 04 03 02 01 11 22 0C 0B 0A 09 08 07 33 44"));
        assert_eq!(one(&ev), r#"{"type":"connectedDevices"}"#);
        assert_eq!(s.state.connected_devices.len(), 2);
    }

    #[test]
    fn link_frames_unknowns_and_garbage() {
        let mut s = Session::new();
        let ev = s.ingest(&pkt("01 00 04 00 00 00 01 00 02 00 D7 00 00 00 00 00 00 00"));
        assert_eq!(one(&ev), r#"{"type":"link","kind":"connectResponse","status":0,"major":1,"minor":2,"features":215}"#);
        let ev = s.ingest(&pkt("02 00 04 00 00 00"));
        assert!(one(&ev).contains(r#""kind":"disconnect""#));
        let ev = s.ingest(&pkt("00 00 04 00 01 00 02 00 00 00 00 00 00 00 00 00"));
        assert!(one(&ev).contains(r#""kind":"connect""#));
        let ev = s.ingest(&pkt("03 00 04 00 01 00"));
        assert!(one(&ev).contains(r#""kind":"disconnectResponse","status":1"#));

        // Unknown message type and unknown frame type are reported, not dropped.
        let ev = s.ingest(&pkt("04 00 04 00 7A 00 DE AD BE EF"));
        assert_eq!(one(&ev), r#"{"type":"unknown","opcode":122,"body":"DEADBEEF"}"#);
        assert_eq!(s.state.unknown_packets, 1);
        let ev = s.ingest(&pkt("09 00 04 00 01"));
        assert_eq!(one(&ev), r#"{"type":"unknownFrame","kind":9,"service":4}"#);

        // Garbage is flagged as undecodable.
        let ev = s.ingest(&pkt("FF FF"));
        assert_eq!(one(&ev), r#"{"type":"undecodable","hex":"FFFF"}"#);

        // Two packets glued into one read yield every event.
        let mut glued = pkt("04 00 04 00 06 00 00 00");
        glued.extend(pkt("04 00 04 00 09 00 0D 02 00 00 00"));
        let ev = s.ingest(&glued);
        assert_eq!(ev.len(), 3, "{ev:?}");
        assert_eq!(s.state.listening_mode(), Some(ListeningMode::NoiseCancellation));

        // Echoes of our own frames are logged but produce no event.
        let ev = s.ingest(&pkt("04 00 04 00 0F 00 FF FF FF FF"));
        assert!(ev.is_empty());
    }

    #[test]
    fn head_tracking_tone_and_eq_events() {
        let mut s = Session::new();
        let mut sample = pkt("04 00 04 00 17 00");
        sample.extend(vec![0u8; 37]);
        sample.extend(19000i16.to_le_bytes());
        sample.extend(0i16.to_le_bytes());
        sample.extend(0i16.to_le_bytes());
        sample.extend([0, 0]);
        sample.extend((-5i16).to_le_bytes());
        sample.extend(9i16.to_le_bytes());
        let j = one(&s.ingest(&sample));
        assert_eq!(j, r#"{"type":"headTracking","o1":19000,"o2":0,"o3":0,"horizontal":-5,"vertical":9}"#);

        let mut tone = pkt("04 00 04 00 53 00 84 00 02 02 01 00");
        for i in 0..32u32 {
            tone.extend((i as f32 * 0.5).to_le_bytes());
        }
        let j = one(&s.ingest(&tone));
        assert_eq!(j, r#"{"type":"tone","phone":true,"media":false,"eq":[0.0,0.5,1.0,1.5,2.0,2.5,3.0,3.5]}"#);

        let j = one(&s.ingest(&pkt("04 00 04 00 63 00 05 00 01 02 32 46 50")));
        assert_eq!(j, r#"{"type":"eq","state":2,"low":50,"mid":70,"high":80}"#);

        let ev = s.ingest(&pkt("04 00 04 00 02 00 02 07 05 00 00 00 18 01"));
        assert_eq!(one(&ev), r#"{"type":"capabilities"}"#);
        assert_eq!(s.state.capabilities.len(), 2);
        assert_eq!(s.state.capabilities[0], crate::message::Capability { id: 0x07, value: 5 });
        assert_eq!(s.state.capabilities[1], crate::message::Capability { id: 0x18, value: 1 });
    }

    #[test]
    fn startup_sequence_shape() {
        let mut s = Session::new();
        let steps = s.startup_steps();
        assert_eq!(steps[0].delay_ms, 0);
        assert_eq!(hex(&steps[0].frame), "00000400010002000000000000000000");
        assert_eq!(hex(&steps[1].frame), "040004004D00D700000000000000");
        assert_eq!(hex(&steps[2].frame), "040004000F00FFFFFFFF");
        assert_eq!(hex(&steps[3].frame), "0400040030000500");
        assert_eq!(hex(&steps[4].frame), "00000400010002000000000000000000");
        assert_eq!(hex(&steps[7].frame), "04000400290000FFFFFFFFFFFFFF");
        assert_eq!(hex(&steps[9].frame), "0400040009000601000000");
        assert!(steps[10].delay_ms >= 3000);
        assert_eq!(steps.len(), 13);
        assert_eq!(s.state.owns_connection, None, "ownership is only assumed once sent");

        let encoded = encode_steps(&steps);
        let delay = u32::from_le_bytes(encoded[0..4].try_into().unwrap());
        let len = u32::from_le_bytes(encoded[4..8].try_into().unwrap());
        assert_eq!((delay, len as usize), (0, 16));
        assert_eq!(&encoded[8..8 + len as usize], &steps[0].frame[..]);
        assert_eq!(encoded.len(), steps.len() * 8 + steps.iter().map(|s| s.frame.len()).sum::<usize>());

        // Without the ownership claim the sequence is one step shorter.
        s.claim_ownership_on_start = false;
        let shorter = s.startup_steps();
        assert_eq!(shorter.len(), steps.len() - 1);
        assert!(!hex(&encode_steps(&shorter)).contains("09000601"));
    }

    #[test]
    fn outbound_helpers_build_expected_frames() {
        let mut s = Session::new();
        assert_eq!(hex(&s.apply(Setting::ListeningMode(ListeningMode::Adaptive))), "0400040009000D04000000");
        assert_eq!(s.state.listening_mode(), Some(ListeningMode::Adaptive));
        assert_eq!(hex(&s.request(Request::ClaimOwnership)), "0400040009000601000000");
        assert_eq!(s.state.owns_connection, Some(true));
        assert_eq!(hex(&s.request(Request::ReleaseOwnership)), "0400040009000600000000");
        assert_eq!(s.state.owns_connection, Some(false));
        assert_eq!(hex(&s.request(Request::HeadTrackingStop)), "040004001700000010001100087E1002420B084E10021A050100000000");
        assert_eq!(s.request(Request::Notifications).len(), 10);
        assert_eq!(hex(&s.set_eq(true, 120, 50, 60)), "0400040063000500010264323C");
        assert_eq!(s.state.eq, Some(EqSettings { state: 2, low: 100, mid: 50, high: 60 }));
        assert_eq!(s.set_eq(false, 10, 20, 30).len(), 13);
        assert_eq!(s.state.eq.unwrap().state, 1);
        assert_eq!(s.set_tone(true, false, &[0.0; 8]).len(), 4 + 2 + 134);
        assert_eq!(s.state.pme.unwrap().media_enabled, false);
        for req in [
            Request::Battery,
            Request::EarDetection,
            Request::MagicKeys,
            Request::ConnectedDevices,
            Request::AudioSource,
            Request::HeadTrackingStart,
            Request::ToneConfigEnable,
            Request::Capabilities,
            Request::FeatureFlags,
        ] {
            assert!(!s.request(req).is_empty());
        }
        for n in -1..14 {
            assert_eq!(Request::from_i32(n).is_some(), (0..=12).contains(&n));
        }
        assert_eq!(s.send(Message::battery_request()), vec![0x04, 0x00, 0x04, 0x00, 0x03, 0x00, 0x00]);
    }

    #[test]
    fn rename_clamps_and_tracks_pending_name() {
        let mut s = Session::new();
        s.state.info = Some(Information { fields: vec!["AirPods Pro".into(), "A3048".into()] });
        assert_eq!(hex(&s.rename("  我的耳机 ")), format!("040004001A00010C00{}", hex("我的耳机".as_bytes())));
        let bytes = s.rename(&"x".repeat(500));
        assert_eq!(bytes.len(), 6 + 3 + MAX_NAME_BYTES);
        assert_eq!(s.state.display_name(), &"x".repeat(MAX_NAME_BYTES));

        // A blank name falls back to "AirPods".
        assert_eq!(hex(&s.rename("   ")), "040004001A00010700416972506F6473");

        // The accessory keeps reporting the old name: the override stays.
        s.rename("Pods");
        assert_eq!(s.state.display_name(), "Pods");
        s.ingest(&information_packet(&["AirPods Pro", "A3048"]));
        assert_eq!(s.state.display_name(), "Pods");
        // Once the new name lands, the override is dropped.
        s.ingest(&information_packet(&["Pods", "A3048"]));
        assert_eq!(s.state.display_name(), "Pods");
        assert_eq!(s.state.renamed_to, None);

        // Multi-byte characters are never cut in half.
        let bytes = s.rename(&"耳".repeat(100));
        assert_eq!(bytes[6 + 3..].len(), MAX_NAME_BYTES - 2);
        assert!(std::str::from_utf8(&bytes[6 + 3..]).is_ok());
        assert_eq!(Session::new().state.display_name(), "AirPods");
    }

    #[test]
    fn disconnect_keeps_identity_drops_volatile_state() {
        let mut s = Session::new();
        s.ingest(&information_packet(&["AirPods Pro", "A3048"]));
        s.ingest(&pkt("04 00 04 00 04 00 01 02 01 64 02 01"));
        s.ingest(&pkt("04 00 04 00 09 00 0D 02 00 00 00"));
        s.ingest(&pkt("04 00 04 00 31 00 01 01 00 02 00 AA BB"));
        assert!(s.state.battery.right.is_some());
        s.disconnected();
        assert_eq!(s.state.battery.headline(), None);
        assert_eq!(s.state.listening_mode(), None);
        assert_eq!(s.state.ear, None);
        assert_eq!(s.state.display_name(), "AirPods Pro");
        let expected: [&str; 3] = ["A3047", "A3048", "A3049"];
        assert_eq!(s.state.model().unwrap().model_numbers, &expected[..]);
        assert_eq!(s.state.irk(), Some(&[0xAA, 0xBB][..]));
        assert_eq!(s.log.len(), 4, "the log survives a reconnect");
    }

    #[test]
    fn state_document_shape() {
        let mut s = Session::new();
        let doc = s.state.to_json();
        assert!(doc.contains(r#""name":"AirPods""#));
        assert!(doc.contains(r#""listeningMode":null"#));
        assert!(doc.contains(r#""listeningModeSet":15"#));
        assert!(doc.contains(r#""ear":{"primary":"unknown","secondary":"unknown","summary":"unknown"}"#));
        assert!(doc.contains(r#""battery":{"single":null,"left":null,"right":null,"case":null}"#));
        assert!(doc.contains(r#""capabilities":[]"#));
        assert!(doc.ends_with(r#""unknownPackets":0}"#));
        assert_eq!(BatteryState::default().to_json(), r#"{"single":null,"left":null,"right":null,"case":null}"#);

        s.ingest(&information_packet(&["AirPods Pro", "A3048"]));
        for packet in [
            "04 00 04 00 09 00 0D 03 00 00 00",
            "04 00 04 00 09 00 28 02 00 00 00",
            "04 00 04 00 09 00 16 05 01 00 00",
            "04 00 04 00 09 00 01 01 00 00 00",
            "04 00 04 00 09 00 39 09 00 00 00",
            "04 00 04 00 09 00 2C 01 02 00 00",
            "04 00 04 00 09 00 1C 01 00 00 00",
            "04 00 04 00 09 00 1E 01 00 00 00",
            "04 00 04 00 09 00 27 02 00 00 00",
            "04 00 04 00 09 00 30 01 00 00 00",
            "04 00 04 00 09 00 32 01 00 00 00",
            "04 00 04 00 09 00 37 01 00 00 00",
            "04 00 04 00 09 00 38 4B 00 00 00",
            "04 00 04 00 63 00 05 00 01 02 32 46 50",
            "04 00 04 00 0E 00 06 05 04 03 02 01 02",
        ] {
            s.ingest(&pkt(packet));
        }
        let mut tone = pkt("04 00 04 00 53 00 84 00 02 02 01 01");
        tone.extend(vec![0u8; 128]);
        s.ingest(&tone);
        let doc = s.state.to_json();
        for fragment in [
            r#""modelKind":"airpodspro2usbc""#,
            r#""infoFields":["AirPods Pro","A3048"]"#,
            r#""listeningMode":"transparency""#,
            r#""conversationAwareness":false"#,
            r#""microphone":"right""#,
            r#""pressAndHold":{"right":"assistant","left":"noiseControl"}"#,
            r#""rawStemPresses":{"single":true,"double":false,"triple":false,"long":true}"#,
            r#""hearingAid":{"enrolled":true,"enabled":false}"#,
            r#""eq":{"state":2,"low":50,"mid":70,"high":80}"#,
            r#""tone":{"phone":true,"media":true,"eq":[0.0,0.0,0.0,0.0,0.0,0.0,0.0,0.0]}"#,
            r#""audioSource":{"mac":"01:02:03:04:05:06","status":"playingMedia"}"#,
            r#""crownRotation":"frontToBack""#,
            r#""autoAnswer":true"#,
            r#""softwareMute":false"#,
            r#""heartRate":true"#,
            r#""siriMultitone":true"#,
            r#""hearingProtection":true"#,
            r#""hearingProtectionLevel":75"#,
            r#""rawControls":{"1":[1],"13":[3],"22":[5,1],"28":[1],"30":[1],"39":[2],"40":[2],"44":[1,2],"48":[1],"50":[1],"55":[1],"56":[75],"57":[9]}"#,
        ] {
            assert!(doc.contains(fragment), "missing {fragment} in\n{doc}");
        }

        let ev = s.ingest(&pkt("04 00 04 00 09 00 17 01 00 00 00"));
        assert_eq!(ev[0].to_json(), r#"{"type":"control","id":23,"name":"doubleClickInterval","value":[1]}"#);
        let ev = s.ingest(&pkt("04 00 04 00 09 00 7F 01 00 00 00"));
        assert_eq!(ev[0].to_json(), r#"{"type":"control","id":127,"name":null,"value":[1]}"#);
    }

    #[test]
    fn packet_log_is_bounded_and_json() {
        let mut s = Session::new();
        s.startup_steps();
        for _ in 0..MAX_LOG_ENTRIES + 40 {
            s.ingest(&pkt("04 00 04 00 06 00 00 00"));
        }
        let log = s.packet_log_json(MAX_LOG_ENTRIES * 2);
        assert!(log.starts_with(r#"[{"t":"#));
        assert!(log.contains(r#""dir":"in","len":8,"hex":"0400040006000000"}"#));
        assert_eq!(s.log.len(), MAX_LOG_ENTRIES);
        assert!(!log.contains('…'));
        // Long packets are shortened with an ellipsis.
        s.ingest(&vec![0x04u8; 200]);
        assert!(s.packet_log_json(1).contains('…'));
        assert_eq!(s.packet_log_json(0), "[]");
    }

    #[test]
    fn events_json_array() {
        let events = [Event::Capabilities, Event::Ownership(false)];
        assert_eq!(events_json(&events), r#"[{"type":"capabilities"},{"type":"ownership","owns":false}]"#);
        assert_eq!(events_json(&[]), "[]");
    }
}
