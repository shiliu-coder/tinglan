//! AACP messages: per-message-type payloads carried inside Message frames.
//!
//! On the wire a message is a 16-bit little-endian type followed by the
//! payload. Where a payload's length cannot be derived from its content
//! (Information, head-tracking samples, unknown types) the frame boundary
//! supplied by the L2CAP packet is the only delimiter.

use crate::bytes::{mac_msb_from_lsb, DecodeError, Reader};
use crate::control::ControlCommand;

/// Message type codes.
pub mod ty {
    pub const CAPABILITIES_REQUEST: u16 = 0x0001;
    pub const CAPABILITIES: u16 = 0x0002;
    pub const BATTERY_INFO_REQUEST: u16 = 0x0003;
    pub const BATTERY_INFO: u16 = 0x0004;
    pub const EAR_DETECTION_REQUEST: u16 = 0x0005;
    pub const EAR_DETECTION: u16 = 0x0006;
    pub const BUD_ROLE: u16 = 0x0008;
    pub const CONTROL: u16 = 0x0009;
    pub const MAC_ADDRESS: u16 = 0x000C;
    pub const AUDIO_SOURCE_REQUEST: u16 = 0x000D;
    pub const AUDIO_SOURCE: u16 = 0x000E;
    pub const SET_NOTIFICATION_FILTER: u16 = 0x000F;
    pub const SMART_ROUTING: u16 = 0x0010;
    pub const SMART_ROUTING_RESPONSE: u16 = 0x0011;
    pub const CONNECT_PRIORITY_LIST: u16 = 0x0014;
    pub const HEAD_TRACKING: u16 = 0x0017;
    pub const STEM_PRESS: u16 = 0x0019;
    pub const RENAME: u16 = 0x001A;
    pub const TIMESTAMP: u16 = 0x001B;
    pub const INFORMATION: u16 = 0x001D;
    pub const SELECTIVE_SPEECH_LISTENING: u16 = 0x0029;
    pub const CONNECTED_DEVICES_REQUEST: u16 = 0x002D;
    pub const CONNECTED_DEVICES: u16 = 0x002E;
    pub const MAGIC_KEYS_REQUEST: u16 = 0x0030;
    pub const MAGIC_KEYS: u16 = 0x0031;
    pub const CONVERSATION_AWARENESS: u16 = 0x004B;
    pub const SOURCE_FEATURE_CAPABILITIES: u16 = 0x004D;
    pub const PME_CONFIG: u16 = 0x0053;
    pub const EQ: u16 = 0x0063;
}

/// Short name of a known message type (`"unknown"` otherwise).
pub fn type_name(t: u16) -> &'static str {
    match t {
        ty::CAPABILITIES_REQUEST => "capabilitiesRequest",
        ty::CAPABILITIES => "capabilities",
        ty::BATTERY_INFO_REQUEST => "batteryInfoRequest",
        ty::BATTERY_INFO => "batteryInfo",
        ty::EAR_DETECTION_REQUEST => "earDetectionRequest",
        ty::EAR_DETECTION => "earDetection",
        ty::BUD_ROLE => "budRole",
        ty::CONTROL => "control",
        ty::MAC_ADDRESS => "macAddress",
        ty::AUDIO_SOURCE_REQUEST => "audioSourceRequest",
        ty::AUDIO_SOURCE => "audioSource",
        ty::SET_NOTIFICATION_FILTER => "setNotificationFilter",
        ty::SMART_ROUTING => "smartRouting",
        ty::SMART_ROUTING_RESPONSE => "smartRoutingResponse",
        ty::CONNECT_PRIORITY_LIST => "connectPriorityList",
        ty::HEAD_TRACKING => "headTracking",
        ty::STEM_PRESS => "stemPress",
        ty::RENAME => "rename",
        ty::TIMESTAMP => "timestamp",
        ty::INFORMATION => "information",
        ty::SELECTIVE_SPEECH_LISTENING => "selectiveSpeechListening",
        ty::CONNECTED_DEVICES_REQUEST => "connectedDevicesRequest",
        ty::CONNECTED_DEVICES => "connectedDevices",
        ty::MAGIC_KEYS_REQUEST => "magicKeysRequest",
        ty::MAGIC_KEYS => "magicKeys",
        ty::CONVERSATION_AWARENESS => "conversationAwareness",
        ty::SOURCE_FEATURE_CAPABILITIES => "sourceFeatureCapabilities",
        ty::PME_CONFIG => "pmeConfig",
        ty::EQ => "eq",
        _ => "unknown",
    }
}

/// Key types inside a Magic Keys message.
pub mod magic_key {
    /// Identity resolving key for the BLE address.
    pub const IRK: u16 = 0x0001;
    /// Key encrypting the battery block of the proximity advertisement.
    pub const ENC_KEY: u16 = 0x0004;
}

/// Which component a battery entry describes.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
pub enum BatteryComponent {
    /// Over-ear models report a single battery.
    Single,
    Right,
    Left,
    Case,
    Other(u8),
}

impl BatteryComponent {
    pub fn from_byte(b: u8) -> Self {
        match b {
            0x01 => BatteryComponent::Single,
            0x02 => BatteryComponent::Right,
            0x04 => BatteryComponent::Left,
            0x08 => BatteryComponent::Case,
            other => BatteryComponent::Other(other),
        }
    }

    pub fn as_byte(self) -> u8 {
        match self {
            BatteryComponent::Single => 0x01,
            BatteryComponent::Right => 0x02,
            BatteryComponent::Left => 0x04,
            BatteryComponent::Case => 0x08,
            BatteryComponent::Other(b) => b,
        }
    }

    pub fn key(self) -> &'static str {
        match self {
            BatteryComponent::Single => "single",
            BatteryComponent::Right => "right",
            BatteryComponent::Left => "left",
            BatteryComponent::Case => "case",
            BatteryComponent::Other(_) => "other",
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
pub enum BatteryStatus {
    Unknown,
    Charging,
    Discharging,
    Disconnected,
    OptimizedCharging,
    Other(u8),
}

impl BatteryStatus {
    pub fn from_byte(b: u8) -> Self {
        match b {
            0x00 => BatteryStatus::Unknown,
            0x01 => BatteryStatus::Charging,
            0x02 => BatteryStatus::Discharging,
            0x04 => BatteryStatus::Disconnected,
            0x05 => BatteryStatus::OptimizedCharging,
            other => BatteryStatus::Other(other),
        }
    }

    pub fn as_byte(self) -> u8 {
        match self {
            BatteryStatus::Unknown => 0x00,
            BatteryStatus::Charging => 0x01,
            BatteryStatus::Discharging => 0x02,
            BatteryStatus::Disconnected => 0x04,
            BatteryStatus::OptimizedCharging => 0x05,
            BatteryStatus::Other(b) => b,
        }
    }

    pub fn key(self) -> &'static str {
        match self {
            BatteryStatus::Unknown => "unknown",
            BatteryStatus::Charging => "charging",
            BatteryStatus::Discharging => "discharging",
            BatteryStatus::Disconnected => "disconnected",
            BatteryStatus::OptimizedCharging => "optimizedCharging",
            BatteryStatus::Other(_) => "other",
        }
    }

    pub fn is_charging(self) -> bool {
        matches!(self, BatteryStatus::Charging | BatteryStatus::OptimizedCharging)
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct BatteryEntry {
    pub component: BatteryComponent,
    /// Battery chemistry/kind byte; always `0x01` on current models.
    pub kind: u8,
    pub level: u8,
    pub status: BatteryStatus,
    /// Trailing status byte; always `0x01` on current models.
    pub extra: u8,
}

/// Where a bud currently is.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
pub enum BudLocation {
    InEar,
    OutOfEar,
    InCase,
    Disconnected,
    Other(u8),
}

impl BudLocation {
    pub fn from_byte(b: u8) -> Self {
        match b {
            0x00 => BudLocation::InEar,
            0x01 => BudLocation::OutOfEar,
            0x02 => BudLocation::InCase,
            0x03 => BudLocation::Disconnected,
            other => BudLocation::Other(other),
        }
    }

    pub fn as_byte(self) -> u8 {
        match self {
            BudLocation::InEar => 0x00,
            BudLocation::OutOfEar => 0x01,
            BudLocation::InCase => 0x02,
            BudLocation::Disconnected => 0x03,
            BudLocation::Other(b) => b,
        }
    }

    pub fn key(self) -> &'static str {
        match self {
            BudLocation::InEar => "inEar",
            BudLocation::OutOfEar => "outOfEar",
            BudLocation::InCase => "inCase",
            BudLocation::Disconnected => "disconnected",
            BudLocation::Other(_) => "other",
        }
    }

    pub fn is_in_ear(self) -> bool {
        self == BudLocation::InEar
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum AudioSourceStatus {
    Idle,
    InCall,
    PlayingMedia,
    Other(u8),
}

impl AudioSourceStatus {
    pub fn from_byte(b: u8) -> Self {
        match b {
            0x00 => AudioSourceStatus::Idle,
            0x01 => AudioSourceStatus::InCall,
            0x02 => AudioSourceStatus::PlayingMedia,
            other => AudioSourceStatus::Other(other),
        }
    }

    pub fn as_byte(self) -> u8 {
        match self {
            AudioSourceStatus::Idle => 0x00,
            AudioSourceStatus::InCall => 0x01,
            AudioSourceStatus::PlayingMedia => 0x02,
            AudioSourceStatus::Other(b) => b,
        }
    }

    pub fn key(self) -> &'static str {
        match self {
            AudioSourceStatus::Idle => "idle",
            AudioSourceStatus::InCall => "inCall",
            AudioSourceStatus::PlayingMedia => "playingMedia",
            AudioSourceStatus::Other(_) => "other",
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum PressKind {
    Single,
    Double,
    Triple,
    Long,
    Other(u8),
}

impl PressKind {
    pub fn from_byte(b: u8) -> Self {
        match b {
            5 => PressKind::Single,
            6 => PressKind::Double,
            7 => PressKind::Triple,
            8 => PressKind::Long,
            other => PressKind::Other(other),
        }
    }

    pub fn as_byte(self) -> u8 {
        match self {
            PressKind::Single => 5,
            PressKind::Double => 6,
            PressKind::Triple => 7,
            PressKind::Long => 8,
            PressKind::Other(b) => b,
        }
    }

    pub fn key(self) -> &'static str {
        match self {
            PressKind::Single => "single",
            PressKind::Double => "double",
            PressKind::Triple => "triple",
            PressKind::Long => "long",
            PressKind::Other(_) => "other",
        }
    }
}

/// Which stem was pressed.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Bud {
    Left,
    Right,
    Other(u8),
}

impl Bud {
    pub fn from_byte(b: u8) -> Self {
        match b {
            1 => Bud::Left,
            2 => Bud::Right,
            other => Bud::Other(other),
        }
    }

    pub fn as_byte(self) -> u8 {
        match self {
            Bud::Left => 1,
            Bud::Right => 2,
            Bud::Other(b) => b,
        }
    }

    pub fn key(self) -> &'static str {
        match self {
            Bud::Left => "left",
            Bud::Right => "right",
            Bud::Other(_) => "other",
        }
    }
}

/// Device information: NUL-terminated strings in a fixed order.
#[derive(Debug, Clone, PartialEq, Eq, Default)]
pub struct Information {
    pub fields: Vec<String>,
}

impl Information {
    pub fn get(&self, index: usize) -> Option<&str> {
        self.fields.get(index).map(String::as_str)
    }

    /// Bluetooth name (index 0).
    pub fn name(&self) -> &str {
        self.get(0).unwrap_or("")
    }

    /// Model identifier such as `A3048` (index 1).
    pub fn model_number(&self) -> &str {
        self.get(1).unwrap_or("")
    }

    /// Always `Apple Inc.` on genuine hardware (index 2).
    pub fn manufacturer(&self) -> &str {
        self.get(2).unwrap_or("")
    }

    /// System serial number (index 3).
    pub fn serial_number(&self) -> &str {
        self.get(3).unwrap_or("")
    }

    /// Active firmware version (index 4).
    pub fn firmware_version(&self) -> &str {
        self.get(4).unwrap_or("")
    }

    /// Pending (staged) firmware version (index 5).
    pub fn firmware_version_pending(&self) -> &str {
        self.get(5).unwrap_or("")
    }

    /// Serial number of the left bud (index 8).
    pub fn left_serial_number(&self) -> &str {
        self.get(8).unwrap_or("")
    }

    /// Serial number of the right bud (index 9).
    pub fn right_serial_number(&self) -> &str {
        self.get(9).unwrap_or("")
    }
}

/// An entry of the Connected Devices list.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct ConnectedDevice {
    /// Most-significant byte first.
    pub mac: [u8; 6],
    pub info1: u8,
    pub info2: u8,
}

/// A key announced by the accessory after a Magic Keys request.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct MagicKey {
    pub key_type: u16,
    pub key: Vec<u8>,
}

/// Locates the key of a given type.
pub fn find_key<'a>(keys: &'a [MagicKey], key_type: u16) -> Option<&'a [u8]> {
    keys.iter().find(|k| k.key_type == key_type).map(|k| k.key.as_slice())
}

/// Orientation and acceleration readings inside a head-tracking sample.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Default)]
pub struct HeadTrackingSample {
    /// Raw orientation channels, in sensor units.
    pub orientation: [i16; 3],
    pub horizontal_accel: i16,
    pub vertical_accel: i16,
}

/// Headphone-accommodation (tone) configuration.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct PmeConfig {
    pub phone_enabled: bool,
    pub media_enabled: bool,
    /// Eight band gains for media playback, each nominally 0..=100.
    pub eq: [f32; 8],
}

/// Three-band tone preset ("Custom EQ").
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct EqSettings {
    pub state: u8,
    pub low: u8,
    pub mid: u8,
    pub high: u8,
}

/// One entry of the Capabilities message.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct Capability {
    pub id: u8,
    pub value: u32,
}

/// Head-tracking "start streaming" payload (after the message type).
pub const HEAD_TRACKING_START: &[u8] = &[
    0x00, 0x00, 0x10, 0x00, 0x10, 0x00, 0x08, 0xA1, 0x02, 0x42, 0x0B, 0x08, 0x0E, 0x10, 0x02, 0x1A, 0x05, 0x01, 0x40, 0x9C,
    0x00, 0x00,
];

/// Head-tracking "stop streaming" payload (after the message type).
pub const HEAD_TRACKING_STOP: &[u8] = &[
    0x00, 0x00, 0x10, 0x00, 0x11, 0x00, 0x08, 0x7E, 0x10, 0x02, 0x42, 0x0B, 0x08, 0x4E, 0x10, 0x02, 0x1A, 0x05, 0x01, 0x00,
    0x00, 0x00, 0x00,
];

/// Feature flags announced to the accessory; unlocks conversation awareness
/// during playback and Adaptive mode on recent firmware.
pub const DEFAULT_FEATURE_FLAGS: u64 = 0xD7;

/// A decoded message.
#[derive(Debug, Clone, PartialEq)]
pub enum Message {
    Capabilities(Vec<Capability>),
    BatteryInfo(Vec<BatteryEntry>),
    EarDetection {
        primary: BudLocation,
        secondary: BudLocation,
    },
    Control(ControlCommand),
    AudioSource {
        mac: [u8; 6],
        status: AudioSourceStatus,
    },
    StemPress {
        kind: PressKind,
        bud: Bud,
    },
    Information(Information),
    ConnectedDevices(Vec<ConnectedDevice>),
    MagicKeys(Vec<MagicKey>),
    ConversationAwareness {
        subtype: u8,
        /// Volume level hint: low values mean "someone is speaking".
        level: Option<u8>,
    },
    SmartRouting {
        /// Device the routing message is about, most-significant byte first.
        target: [u8; 6],
        /// Lossy text of the payload; scanned for routing keywords.
        text: String,
    },
    HeadTracking {
        payload: Vec<u8>,
        sample: Option<HeadTrackingSample>,
    },
    PmeConfig(PmeConfig),
    Eq(EqSettings),
    SetNotificationFilter(u32),
    SourceFeatureCapabilities(u64),
    Rename(String),
    /// Outbound request without a typed payload.
    Request {
        ty: u16,
        payload: Vec<u8>,
    },
    /// A message type this crate does not interpret, kept verbatim.
    Unknown {
        ty: u16,
        body: Vec<u8>,
    },
}

impl Message {
    /// Message type code.
    pub fn ty(&self) -> u16 {
        use Message::*;
        match self {
            Capabilities(_) => ty::CAPABILITIES,
            BatteryInfo(_) => ty::BATTERY_INFO,
            EarDetection { .. } => ty::EAR_DETECTION,
            Control(_) => ty::CONTROL,
            AudioSource { .. } => ty::AUDIO_SOURCE,
            StemPress { .. } => ty::STEM_PRESS,
            Information(_) => ty::INFORMATION,
            ConnectedDevices(_) => ty::CONNECTED_DEVICES,
            MagicKeys(_) => ty::MAGIC_KEYS,
            ConversationAwareness { .. } => ty::CONVERSATION_AWARENESS,
            SmartRouting { .. } => ty::SMART_ROUTING_RESPONSE,
            HeadTracking { .. } => ty::HEAD_TRACKING,
            PmeConfig(_) => ty::PME_CONFIG,
            Eq(_) => ty::EQ,
            SetNotificationFilter(_) => ty::SET_NOTIFICATION_FILTER,
            SourceFeatureCapabilities(_) => ty::SOURCE_FEATURE_CAPABILITIES,
            Rename(_) => ty::RENAME,
            Request { ty, .. } => *ty,
            Unknown { ty, .. } => *ty,
        }
    }

    // ---- constructors ---------------------------------------------------

    pub fn control(cmd: ControlCommand) -> Message {
        Message::Control(cmd)
    }

    /// Notification filter: a bit per event kind; `0xFFFF_FFFF` subscribes to
    /// everything.
    pub fn notification_filter(mask: u32) -> Message {
        Message::SetNotificationFilter(mask)
    }

    pub fn feature_flags(flags: u64) -> Message {
        Message::SourceFeatureCapabilities(flags)
    }

    pub fn rename(name: &str) -> Message {
        Message::Rename(name.to_string())
    }

    pub fn battery_request() -> Message {
        Message::Request { ty: ty::BATTERY_INFO_REQUEST, payload: vec![0x00] }
    }

    pub fn ear_detection_request() -> Message {
        Message::Request { ty: ty::EAR_DETECTION_REQUEST, payload: vec![0x00] }
    }

    pub fn capabilities_request() -> Message {
        Message::Request { ty: ty::CAPABILITIES_REQUEST, payload: vec![0x00] }
    }

    /// `mask` is a bitwise OR of [`magic_key`] types (e.g. `IRK | ENC_KEY`).
    pub fn magic_keys_request(mask: u16) -> Message {
        Message::Request { ty: ty::MAGIC_KEYS_REQUEST, payload: mask.to_le_bytes().to_vec() }
    }

    pub fn connected_devices_request() -> Message {
        Message::Request { ty: ty::CONNECTED_DEVICES_REQUEST, payload: Vec::new() }
    }

    pub fn audio_source_request() -> Message {
        Message::Request { ty: ty::AUDIO_SOURCE_REQUEST, payload: Vec::new() }
    }

    pub fn head_tracking_start() -> Message {
        Message::Request { ty: ty::HEAD_TRACKING, payload: HEAD_TRACKING_START.to_vec() }
    }

    pub fn head_tracking_stop() -> Message {
        Message::Request { ty: ty::HEAD_TRACKING, payload: HEAD_TRACKING_STOP.to_vec() }
    }

    /// Must precede tone/EQ configuration on some firmware.
    pub fn selective_speech_listening_enable() -> Message {
        Message::Request {
            ty: ty::SELECTIVE_SPEECH_LISTENING,
            payload: vec![0x00, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF],
        }
    }

    /// Headphone accommodation: the eight band gains are repeated four times
    /// on the wire.
    pub fn pme_config(phone: bool, media: bool, eq: &[f32; 8]) -> Message {
        Message::PmeConfig(PmeConfig { phone_enabled: phone, media_enabled: media, eq: *eq })
    }

    // ---- decoding -------------------------------------------------------

    /// Decodes a message from the body that follows the four-byte frame
    /// header: 16-bit type plus payload.
    pub fn decode_body(body: &[u8]) -> Result<Message, DecodeError> {
        let mut r = Reader::new(body);
        let t = r.u16_le()?;
        decode_payload(t, r.rest())
    }

    fn encode_payload(&self) -> Vec<u8> {
        use Message::*;
        match self {
            Capabilities(caps) => {
                let mut out = vec![caps.len() as u8];
                for cap in caps {
                    out.push(cap.id);
                    if matches!(cap.id, 0x03 | 0x04 | 0x06 | 0x07 | 0x30) {
                        out.extend_from_slice(&cap.value.to_le_bytes());
                    } else {
                        out.push(cap.value as u8);
                    }
                }
                out
            }
            BatteryInfo(entries) => {
                let mut out = vec![entries.len() as u8];
                for e in entries {
                    out.extend_from_slice(&[e.component.as_byte(), e.kind, e.level, e.status.as_byte(), e.extra]);
                }
                out
            }
            EarDetection { primary, secondary } => vec![primary.as_byte(), secondary.as_byte()],
            Control(cmd) => cmd.encode(),
            AudioSource { mac, status } => {
                let mut out = mac_msb_from_lsb(mac).to_vec();
                out.push(status.as_byte());
                out
            }
            StemPress { kind, bud } => vec![kind.as_byte(), bud.as_byte()],
            Information(info) => info.encode(),
            ConnectedDevices(devices) => {
                let mut out = vec![0x00, 0x00, devices.len() as u8];
                for d in devices {
                    out.extend_from_slice(&mac_msb_from_lsb(&d.mac));
                    out.extend_from_slice(&[d.info1, d.info2]);
                }
                out
            }
            MagicKeys(keys) => {
                let mut out = vec![keys.len() as u8];
                for k in keys {
                    out.extend_from_slice(&k.key_type.to_le_bytes());
                    out.extend_from_slice(&(k.key.len() as u16).to_le_bytes());
                    out.extend_from_slice(&k.key);
                }
                out
            }
            ConversationAwareness { subtype, level } => {
                let mut out = Vec::new();
                let len: u16 = if level.is_some() { 2 } else { 1 };
                out.extend_from_slice(&len.to_le_bytes());
                out.push(*subtype);
                if let Some(l) = level {
                    out.push(*l);
                }
                out
            }
            SmartRouting { target, .. } => {
                let mut out = mac_msb_from_lsb(target).to_vec();
                out.extend_from_slice(&[0x00, 0x00]);
                out
            }
            HeadTracking { payload, .. } => payload.clone(),
            PmeConfig(cfg) => {
                let mut out = Vec::with_capacity(140);
                out.extend_from_slice(&132u16.to_le_bytes());
                out.extend_from_slice(&[0x02, 0x02]);
                out.push(u8::from(cfg.phone_enabled));
                out.push(u8::from(cfg.media_enabled));
                for _ in 0..4 {
                    for gain in cfg.eq {
                        out.extend_from_slice(&gain.to_le_bytes());
                    }
                }
                out
            }
            Eq(eq) => vec![0x05, 0x00, 0x01, eq.state, eq.low, eq.mid, eq.high],
            SetNotificationFilter(mask) => mask.to_le_bytes().to_vec(),
            SourceFeatureCapabilities(flags) => flags.to_le_bytes().to_vec(),
            Rename(name) => {
                let bytes = name.as_bytes();
                let mut out = vec![0x01];
                out.extend_from_slice(&(bytes.len() as u16).to_le_bytes());
                out.extend_from_slice(bytes);
                out
            }
            Request { payload, .. } => payload.clone(),
            Unknown { body, .. } => body.clone(),
        }
    }

    /// Serializes the message: 16-bit little-endian type plus payload.
    pub fn encode_body(&self) -> Vec<u8> {
        let mut out = Vec::with_capacity(16);
        out.extend_from_slice(&self.ty().to_le_bytes());
        out.extend_from_slice(&self.encode_payload());
        out
    }
}

impl Information {
    fn decode(payload: &[u8]) -> Result<Information, DecodeError> {
        let mut r = Reader::new(payload);
        let _flags = r.u8()?;
        let _length = r.u16_le()?;
        let _version = r.u16_le()?;
        let rest = r.rest();

        let mut fields: Vec<String> = rest
            .split(|b| *b == 0)
            .map(|part| String::from_utf8_lossy(part).into_owned())
            .collect();
        // The string section is NUL-terminated as a whole; some firmware put
        // an extra separator in front of the first string as well.
        if matches!(fields.last(), Some(f) if f.is_empty()) {
            fields.pop();
        }
        if matches!(fields.first(), Some(f) if f.is_empty()) {
            fields.remove(0);
        }
        Ok(Information { fields })
    }

    fn encode(&self) -> Vec<u8> {
        let mut strings = Vec::new();
        for field in &self.fields {
            strings.extend_from_slice(field.as_bytes());
            strings.push(0);
        }
        let mut out = vec![0x00];
        out.extend_from_slice(&(strings.len() as u16).to_le_bytes());
        out.extend_from_slice(&0x0004u16.to_le_bytes());
        out.extend_from_slice(&strings);
        out
    }
}

impl BatteryEntry {
    fn decode(r: &mut Reader) -> Result<BatteryEntry, DecodeError> {
        Ok(BatteryEntry {
            component: BatteryComponent::from_byte(r.u8()?),
            kind: r.u8()?,
            level: r.u8()?,
            status: BatteryStatus::from_byte(r.u8()?),
            extra: r.u8()?,
        })
    }
}

fn decode_capabilities(r: &mut Reader) -> Result<Vec<Capability>, DecodeError> {
    let count = r.u8()?;
    let mut caps = Vec::with_capacity(count as usize);
    for _ in 0..count {
        let id = r.u8()?;
        let value = if matches!(id, 0x03 | 0x04 | 0x06 | 0x07 | 0x30) { r.u32_le()? } else { r.u8()? as u32 };
        caps.push(Capability { id, value });
    }
    Ok(caps)
}

fn decode_connected_devices(r: &mut Reader) -> Result<Vec<ConnectedDevice>, DecodeError> {
    let _a = r.u8()?;
    let _b = r.u8()?;
    let count = r.u8()?;
    let mut devices = Vec::with_capacity(count as usize);
    for _ in 0..count {
        let lsb_first = r.array::<6>()?;
        devices.push(ConnectedDevice { mac: mac_msb_from_lsb(&lsb_first), info1: r.u8()?, info2: r.u8()? });
    }
    Ok(devices)
}

fn decode_magic_keys(r: &mut Reader) -> Result<Vec<MagicKey>, DecodeError> {
    let count = r.u8()?;
    let mut keys = Vec::with_capacity(count as usize);
    for _ in 0..count {
        let key_type = r.u16_le()?;
        let len = r.u16_le()? as usize;
        keys.push(MagicKey { key_type, key: r.take(len)?.to_vec() });
    }
    Ok(keys)
}

fn decode_pme_config(r: &mut Reader) -> Result<PmeConfig, DecodeError> {
    let _len = r.u16_le()?;
    let _a = r.u8()?;
    let _b = r.u8()?;
    let phone = r.u8()? == 0x01;
    let media = r.u8()? == 0x01;
    let mut gains = [0f32; 32];
    for g in gains.iter_mut() {
        *g = r.f32_le()?;
    }
    let eq = [gains[0], gains[1], gains[2], gains[3], gains[4], gains[5], gains[6], gains[7]];
    Ok(PmeConfig { phone_enabled: phone, media_enabled: media, eq })
}

fn decode_eq(r: &mut Reader) -> Result<EqSettings, DecodeError> {
    let _len = r.u16_le()?;
    let _version = r.u8()?;
    Ok(EqSettings { state: r.u8()?, low: r.u8()?, mid: r.u8()?, high: r.u8()? })
}

fn decode_head_tracking_sample(payload: &[u8]) -> Option<HeadTrackingSample> {
    // Offsets are relative to the frame start (43, 45, 47, 51, 53); the
    // payload begins six bytes in.
    let mut r = Reader::new(payload);
    r.take(37).ok()?;
    let o1 = r.i16_le().ok()?;
    let o2 = r.i16_le().ok()?;
    let o3 = r.i16_le().ok()?;
    r.take(2).ok()?;
    let h = r.i16_le().ok()?;
    let v = r.i16_le().ok()?;
    Some(HeadTrackingSample { orientation: [o1, o2, o3], horizontal_accel: h, vertical_accel: v })
}

fn decode_payload(t: u16, payload: &[u8]) -> Result<Message, DecodeError> {
    let mut r = Reader::new(payload);
    Ok(match t {
        ty::CAPABILITIES => Message::Capabilities(decode_capabilities(&mut r)?),
        ty::BATTERY_INFO => {
            let count = r.u8()?;
            let mut entries = Vec::with_capacity(count as usize);
            for _ in 0..count {
                entries.push(BatteryEntry::decode(&mut r)?);
            }
            Message::BatteryInfo(entries)
        }
        ty::EAR_DETECTION => {
            let primary = BudLocation::from_byte(r.u8()?);
            let secondary = BudLocation::from_byte(r.u8()?);
            Message::EarDetection { primary, secondary }
        }
        ty::CONTROL => Message::Control(ControlCommand::decode(payload)?),
        ty::AUDIO_SOURCE => {
            let lsb_first = r.array::<6>()?;
            Message::AudioSource { mac: mac_msb_from_lsb(&lsb_first), status: AudioSourceStatus::from_byte(r.u8()?) }
        }
        ty::STEM_PRESS => Message::StemPress { kind: PressKind::from_byte(r.u8()?), bud: Bud::from_byte(r.u8()?) },
        ty::INFORMATION => Message::Information(Information::decode(payload)?),
        ty::CONNECTED_DEVICES => Message::ConnectedDevices(decode_connected_devices(&mut r)?),
        ty::MAGIC_KEYS => Message::MagicKeys(decode_magic_keys(&mut r)?),
        ty::CONVERSATION_AWARENESS => {
            let _len = r.u16_le()?;
            let subtype = r.u8()?;
            let level = r.peek();
            Message::ConversationAwareness { subtype, level }
        }
        ty::SMART_ROUTING | ty::SMART_ROUTING_RESPONSE => {
            let lsb_first = r.array::<6>()?;
            Message::SmartRouting { target: mac_msb_from_lsb(&lsb_first), text: String::from_utf8_lossy(payload).into_owned() }
        }
        ty::HEAD_TRACKING => Message::HeadTracking { payload: payload.to_vec(), sample: decode_head_tracking_sample(payload) },
        ty::PME_CONFIG => Message::PmeConfig(decode_pme_config(&mut r)?),
        ty::EQ => Message::Eq(decode_eq(&mut r)?),
        ty::SET_NOTIFICATION_FILTER => Message::SetNotificationFilter(r.u32_le()?),
        ty::SOURCE_FEATURE_CAPABILITIES => Message::SourceFeatureCapabilities(r.u64_le()?),
        ty::RENAME => {
            let _tag = r.u8()?;
            let len = r.u16_le()? as usize;
            Message::Rename(String::from_utf8_lossy(r.take(len)?).into_owned())
        }
        _ => Message::Unknown { ty: t, body: payload.to_vec() },
    })
}

/// Length of the payload that follows the 16-bit message type, for message
/// types whose length is derivable from their leading bytes.
pub fn payload_len(t: u16, p: &[u8]) -> Option<usize> {
    let u16le = |i: usize| Some(u16::from_le_bytes([*p.get(i)?, *p.get(i + 1)?]) as usize);
    Some(match t {
        ty::CAPABILITIES_REQUEST | ty::BATTERY_INFO_REQUEST => 1,
        ty::CAPABILITIES => {
            let count = *p.first()? as usize;
            let mut off = 1;
            for _ in 0..count {
                let cap = *p.get(off)?;
                off += 1 + if matches!(cap, 0x03 | 0x04 | 0x06 | 0x07 | 0x30) { 4 } else { 1 };
            }
            off
        }
        ty::BATTERY_INFO => 1 + 5 * (*p.first()? as usize),
        ty::EAR_DETECTION | ty::STEM_PRESS => 2,
        ty::BUD_ROLE => 4,
        ty::CONTROL => 5,
        ty::MAC_ADDRESS => 8,
        ty::AUDIO_SOURCE => 7,
        ty::SET_NOTIFICATION_FILTER => 4,
        ty::SMART_ROUTING | ty::SMART_ROUTING_RESPONSE => 6 + 2 + u16le(6)?,
        ty::CONNECT_PRIORITY_LIST => 1 + 6 * (*p.first()? as usize),
        ty::RENAME => 1 + 2 + u16le(1)?,
        ty::TIMESTAMP => 8 + 2 + u16le(8)?,
        ty::SELECTIVE_SPEECH_LISTENING => 8,
        ty::CONNECTED_DEVICES => 3 + 8 * (*p.get(2)? as usize),
        ty::MAGIC_KEYS_REQUEST => 2,
        ty::MAGIC_KEYS => {
            let count = *p.first()? as usize;
            let mut off = 1;
            for _ in 0..count {
                off += 4 + u16le(off + 2)?;
                if off > p.len() {
                    return None;
                }
            }
            off
        }
        ty::CONVERSATION_AWARENESS | ty::PME_CONFIG | ty::EQ => 2 + u16le(0)?,
        ty::SOURCE_FEATURE_CAPABILITIES => 8,
        _ => return None,
    })
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::bytes::{hex, parse_hex};

    fn from_hex(s: &str) -> Vec<u8> {
        parse_hex(s).unwrap()
    }

    /// Encode → decode must return the same value.
    fn roundtrip(msg: Message) {
        let body = msg.encode_body();
        assert_eq!(Message::decode_body(&body).unwrap(), msg, "roundtrip failed for {msg:?}");
    }

    /// Like [`roundtrip`], and the payload length must be derivable from the
    /// leading bytes so that glued frames can be split.
    fn roundtrip_sized(msg: Message) {
        let body = msg.encode_body();
        roundtrip(msg);
        assert_eq!(payload_len(Message::decode_body(&body).unwrap().ty(), &body[2..]), Some(body.len() - 2), "payload_len for {:#x}", u16::from_le_bytes([body[0], body[1]]));
    }

    #[test]
    fn documented_examples() {
        // Conversational awareness: person started speaking.
        let m = Message::decode_body(&from_hex("4B 00 02 00 01 01")).unwrap();
        assert_eq!(m, Message::ConversationAwareness { subtype: 1, level: Some(1) });

        // Notification filter and feature flags, as captured from a Mac.
        let m = Message::decode_body(&from_hex("0F 00 FF FF FF FF")).unwrap();
        assert_eq!(m, Message::notification_filter(0xFFFF_FFFF));
        let m = Message::decode_body(&from_hex("4D 00 FF 00 00 00 00 00 00 00")).unwrap();
        assert_eq!(m, Message::feature_flags(0xFF));
        assert_eq!(hex(&Message::feature_flags(DEFAULT_FEATURE_FLAGS).encode_body()), "4D00D700000000000000");

        // Rename to "abc".
        let m = Message::decode_body(&from_hex("1A 00 01 03 00 61 62 63")).unwrap();
        assert_eq!(m, Message::rename("abc"));

        // Hearing-aid / tone: state 1, low 50, mid 70, high 80.
        let m = Message::decode_body(&from_hex("63 00 05 00 01 01 32 46 50")).unwrap();
        assert_eq!(m, Message::Eq(EqSettings { state: 1, low: 50, mid: 70, high: 80 }));
    }

    #[test]
    fn information_parses_documented_packet() {
        // Layout captured from an AirPods Pro: a five-byte header
        // (02 d5 00 04 00) followed by NUL-terminated strings, then a short
        // binary trailer. Built here so the test cannot rot from a typo.
        let fields = [
            "AirPods Pro",
            "A3048",
            "Apple Inc.",
            "TESTSERIAL01",
            "1.2.3.4",
            "1.2.3.4",
            "1.0.0",
            "com.apple.accessory.updater.app.test",
            "LEFTSERIAL01",
            "RIGHTSERIAL01",
            "7654321",
        ];
        let mut body = from_hex("1D 00 02 D5 00 04 00");
        for field in fields {
            body.extend_from_slice(field.as_bytes());
            body.push(0);
        }
        body.extend_from_slice(&[0x89, 0x31, 0x2A, 0x65, 0x00]);
        let info = match Message::decode_body(&body).unwrap() {
            Message::Information(info) => info,
            other => panic!("unexpected {other:?}"),
        };
        assert_eq!(info.fields.len(), 12);
        assert_eq!(info.name(), "AirPods Pro");
        assert_eq!(info.model_number(), "A3048");
        assert_eq!(info.manufacturer(), "Apple Inc.");
        assert_eq!(info.serial_number(), "TESTSERIAL01");
        assert_eq!(info.firmware_version(), "1.2.3.4");
        assert_eq!(info.firmware_version_pending(), info.firmware_version());
        assert_eq!(info.get(6), Some("1.0.0"));
        assert_eq!(info.get(7), Some("com.apple.accessory.updater.app.test"));
        assert_eq!(info.left_serial_number(), "LEFTSERIAL01");
        assert_eq!(info.right_serial_number(), "RIGHTSERIAL01");
        assert_eq!(info.get(99), None);
    }

    #[test]
    fn information_string_separators() {
        // With a leading separator: prefix, empty string, "B", terminator.
        let with_lead = vec![0x1D, 0x00, 0x00, 0x03, 0x00, 0x00, 0x04, 0x00, b'B', 0x00];
        // Without: prefix, "B", terminator.
        let plain = vec![0x1D, 0x00, 0x00, 0x02, 0x00, 0x00, 0x04, b'B', 0x00];
        for body in [with_lead, plain] {
            match Message::decode_body(&body).unwrap() {
                Message::Information(info) => assert_eq!(info.fields, vec!["B".to_string()]),
                other => panic!("unexpected {other:?}"),
            }
        }
        let info = Information { fields: vec!["x".into(), "y".into()] };
        match Message::decode_body(&Message::Information(info.clone()).encode_body()).unwrap() {
            Message::Information(back) => assert_eq!(back, info),
            other => panic!("unexpected {other:?}"),
        }
        assert!(Message::decode_body(&[0x1D, 0x00, 0x00, 0x00]).is_err());
    }

    #[test]
    fn stem_press_decodes() {
        let m = Message::decode_body(&from_hex("19 00 06 01")).unwrap();
        assert_eq!(m, Message::StemPress { kind: PressKind::Double, bud: Bud::Left });
        roundtrip_sized(m);
        let m = Message::decode_body(&from_hex("19 00 63 09")).unwrap();
        assert_eq!(m, Message::StemPress { kind: PressKind::Other(0x63), bud: Bud::Other(9) });
    }

    #[test]
    fn connected_devices_and_audio_source_decode() {
        // Two opaque bytes, count, then per device: MAC (LSB first) + 2 bytes.
        let m = Message::decode_body(&from_hex("2E 00 01 00 02 06 05 04 03 02 01 11 22 0C 0B 0A 09 08 07 33 44")).unwrap();
        assert_eq!(
            m,
            Message::ConnectedDevices(vec![
                ConnectedDevice { mac: [0x01, 0x02, 0x03, 0x04, 0x05, 0x06], info1: 0x11, info2: 0x22 },
                ConnectedDevice { mac: [0x07, 0x08, 0x09, 0x0A, 0x0B, 0x0C], info1: 0x33, info2: 0x44 },
            ])
        );
        roundtrip_sized(m);

        let m = Message::decode_body(&from_hex("0E 00 06 05 04 03 02 01 02")).unwrap();
        assert_eq!(m, Message::AudioSource { mac: [0x01, 0x02, 0x03, 0x04, 0x05, 0x06], status: AudioSourceStatus::PlayingMedia });
        roundtrip_sized(m);
    }

    #[test]
    fn magic_keys_decode() {
        let irk: Vec<u8> = (0u8..16).collect();
        let enc: Vec<u8> = (16u8..32).collect();
        let mut body = vec![0x31, 0x00, 0x02, 0x01, 0x00, 0x10, 0x00];
        body.extend_from_slice(&irk);
        body.extend_from_slice(&[0x04, 0x00, 0x10, 0x00]);
        body.extend_from_slice(&enc);
        match Message::decode_body(&body).unwrap() {
            Message::MagicKeys(keys) => {
                assert_eq!(keys.len(), 2);
                assert_eq!(find_key(&keys, magic_key::IRK), Some(irk.as_slice()));
                assert_eq!(find_key(&keys, magic_key::ENC_KEY), Some(enc.as_slice()));
                assert_eq!(find_key(&keys, 0x0002), None);
            }
            other => panic!("unexpected {other:?}"),
        }
        // A key body cut short is an error, not a panic.
        assert!(Message::decode_body(&[0x31, 0x00, 0x01, 0x01, 0x00, 0x10, 0x00, 0xAA]).is_err());
    }

    #[test]
    fn head_tracking_payloads_match_captures() {
        assert_eq!(hex(&Message::head_tracking_start().encode_body()), "170000001000100008A102420B080E10021A0501409C0000");
        assert_eq!(hex(&Message::head_tracking_stop().encode_body()), "1700000010001100087E1002420B084E10021A050100000000");

        // In a frame, the readings sit at 43/45/47/51/53; the payload starts at 6.
        let mut payload = vec![0u8; 49];
        payload[37..39].copy_from_slice(&19000i16.to_le_bytes());
        payload[39..41].copy_from_slice(&(-250i16).to_le_bytes());
        payload[41..43].copy_from_slice(&7i16.to_le_bytes());
        payload[45..47].copy_from_slice(&(-3i16).to_le_bytes());
        payload[47..49].copy_from_slice(&300i16.to_le_bytes());
        let sample = Some(HeadTrackingSample { orientation: [19000, -250, 7], horizontal_accel: -3, vertical_accel: 300 });
        roundtrip(Message::HeadTracking { payload, sample });
        roundtrip(Message::HeadTracking { payload: vec![0, 0, 0, 0], sample: None });
    }

    #[test]
    fn pme_config_decode() {
        let mut body = vec![0x53, 0x00];
        body.extend_from_slice(&132u16.to_le_bytes());
        body.extend_from_slice(&[0x02, 0x02, 0x01, 0x02]);
        let eq = [0.0f32, 1.0, 2.0, 3.0, 4.0, 5.0, 6.0, 7.0];
        for _ in 0..4 {
            for gain in eq {
                body.extend_from_slice(&gain.to_le_bytes());
            }
        }
        let expected = Message::PmeConfig(PmeConfig { phone_enabled: true, media_enabled: false, eq });
        assert_eq!(Message::decode_body(&body).unwrap(), expected);
        assert_eq!(body.len(), 140 - 4);
        roundtrip_sized(expected);
    }

    #[test]
    fn capabilities_decode() {
        let caps = vec![
            Capability { id: 0x07, value: 5 },
            Capability { id: 0x03, value: 0x0403_0201 },
            Capability { id: 0x18, value: 1 },
        ];
        let m = Message::Capabilities(caps);
        roundtrip_sized(m);
    }

    #[test]
    fn smart_routing_decodes_target_and_text() {
        let mut body = vec![0x11, 0x00, 0x06, 0x05, 0x04, 0x03, 0x02, 0x01];
        body.extend_from_slice(&10u16.to_le_bytes());
        body.extend_from_slice(b"SetOwnershipToFalse");
        match Message::decode_body(&body).unwrap() {
            Message::SmartRouting { target, text } => {
                assert_eq!(target, [0x01, 0x02, 0x03, 0x04, 0x05, 0x06]);
                assert!(text.contains("SetOwnershipToFalse"));
            }
            other => panic!("unexpected {other:?}"),
        }
    }

    #[test]
    fn battery_and_ear_detection_roundtrip() {
        let entries = vec![
            BatteryEntry { component: BatteryComponent::Right, kind: 1, level: 100, status: BatteryStatus::Discharging, extra: 1 },
            BatteryEntry { component: BatteryComponent::Case, kind: 1, level: 17, status: BatteryStatus::Charging, extra: 1 },
        ];
        roundtrip_sized(Message::BatteryInfo(entries));
        roundtrip_sized(Message::EarDetection { primary: BudLocation::OutOfEar, secondary: BudLocation::InEar });
        roundtrip_sized(Message::ConversationAwareness { subtype: 1, level: Some(3) });
    }

    #[test]
    fn requests_encode_to_expected_bytes() {
        assert_eq!(Message::magic_keys_request(magic_key::IRK | magic_key::ENC_KEY).encode_body(), vec![0x30, 0x00, 0x05, 0x00]);
        assert_eq!(Message::selective_speech_listening_enable().encode_body(), vec![0x29, 0x00, 0x00, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF]);
        assert_eq!(Message::battery_request().encode_body(), vec![0x03, 0x00, 0x00]);
        assert_eq!(Message::connected_devices_request().encode_body(), vec![0x2D, 0x00]);
        assert_eq!(Message::notification_filter(0xFFFF_FFFF).encode_body(), vec![0x0F, 0x00, 0xFF, 0xFF, 0xFF, 0xFF]);
    }

    #[test]
    fn unknown_messages_are_preserved() {
        roundtrip(Message::Unknown { ty: 0x1234, body: vec![1, 2, 3] });
        match Message::decode_body(&[0x03, 0x00, 0x00]).unwrap() {
            Message::Unknown { ty, body } => assert_eq!((ty, body), (0x03, vec![0])),
            other => panic!("unexpected {other:?}"),
        }
    }

    #[test]
    fn rename_roundtrip_with_unicode() {
        roundtrip_sized(Message::rename("我的耳机 ✨"));
    }

    #[test]
    fn payload_len_known_types() {
        assert_eq!(payload_len(ty::CONTROL, &[0x0D, 2, 0, 0, 0]), Some(5));
        assert_eq!(payload_len(ty::BATTERY_INFO, &[3]), Some(16));
        assert_eq!(payload_len(ty::BATTERY_INFO, &[]), None);
        assert_eq!(payload_len(ty::INFORMATION, &[0]), None);
        assert_eq!(payload_len(ty::MAGIC_KEYS, &[1, 1, 0, 2, 0, 0xAA, 0xBB]), Some(7));
        assert_eq!(payload_len(ty::MAGIC_KEYS, &[1, 1, 0, 2, 0, 0xAA]), None);
        assert_eq!(payload_len(ty::SMART_ROUTING_RESPONSE, &[0, 0, 0, 0, 0, 0, 4, 0]), Some(12));
        assert_eq!(payload_len(ty::CAPABILITIES, &[2, 0x03, 1, 2, 3, 4, 0x18, 1]), Some(8));
    }

    #[test]
    fn enum_keys_and_bytes() {
        assert_eq!(BatteryComponent::from_byte(4), BatteryComponent::Left);
        assert_eq!(BatteryComponent::Left.as_byte(), 0x04);
        assert_eq!(BatteryComponent::from_byte(0x40), BatteryComponent::Other(0x40));
        assert_eq!(BatteryComponent::Other(9).as_byte(), 9);
        assert_eq!(BatteryComponent::Case.key(), "case");
        assert!(BatteryStatus::from_byte(1).is_charging());
        assert!(!BatteryStatus::from_byte(2).is_charging());
        assert_eq!(BatteryStatus::Disconnected.as_byte(), 4);
        assert_eq!(BatteryStatus::OptimizedCharging.key(), "optimizedCharging");
        assert!(BudLocation::from_byte(0).is_in_ear());
        assert!(!BudLocation::from_byte(2).is_in_ear());
        assert_eq!(BudLocation::from_byte(9), BudLocation::Other(9));
        assert_eq!(BudLocation::InCase.as_byte(), 2);
        assert_eq!(AudioSourceStatus::from_byte(1).key(), "inCall");
        assert_eq!(AudioSourceStatus::InCall.as_byte(), 1);
        assert_eq!(PressKind::from_byte(8).key(), "long");
        assert_eq!(PressKind::Triple.as_byte(), 7);
        assert_eq!(Bud::from_byte(2).key(), "right");
        assert_eq!(Bud::Left.as_byte(), 1);
    }

    #[test]
    fn type_names() {
        assert_eq!(type_name(ty::BATTERY_INFO), "batteryInfo");
        assert_eq!(type_name(ty::STEM_PRESS), "stemPress");
        assert_eq!(type_name(0x9999), "unknown");
        // Every code in the `ty` module has a name.
        for t in [
            ty::CAPABILITIES_REQUEST, ty::CAPABILITIES, ty::BATTERY_INFO_REQUEST, ty::BATTERY_INFO, ty::EAR_DETECTION_REQUEST,
            ty::EAR_DETECTION, ty::BUD_ROLE, ty::CONTROL, ty::MAC_ADDRESS, ty::AUDIO_SOURCE_REQUEST, ty::AUDIO_SOURCE,
            ty::SET_NOTIFICATION_FILTER, ty::SMART_ROUTING, ty::SMART_ROUTING_RESPONSE, ty::CONNECT_PRIORITY_LIST,
            ty::HEAD_TRACKING, ty::STEM_PRESS, ty::RENAME, ty::TIMESTAMP, ty::INFORMATION, ty::SELECTIVE_SPEECH_LISTENING,
            ty::CONNECTED_DEVICES_REQUEST, ty::CONNECTED_DEVICES, ty::MAGIC_KEYS_REQUEST, ty::MAGIC_KEYS,
            ty::CONVERSATION_AWARENESS, ty::SOURCE_FEATURE_CAPABILITIES, ty::PME_CONFIG, ty::EQ,
        ] {
            assert_ne!(type_name(t), "unknown", "type {t:#x} has no name");
        }
    }
}
