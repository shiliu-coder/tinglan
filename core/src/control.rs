//! Control commands: the settings vocabulary carried by the "Control" message.
//!
//! A control command is seven bytes — an identifier plus up to four value
//! bytes, zero-padded. Most switches encode *enabled* as `0x01` and
//! *disabled* as `0x02` (never `0x00`), which is why [`Toggle`] exists.

use crate::bytes::DecodeError;

/// Well-known control identifiers.
pub mod id {
    pub const MIC_MODE: u8 = 0x01;
    pub const BUTTON_SEND_MODE: u8 = 0x05;
    pub const OWNS_CONNECTION: u8 = 0x06;
    pub const EAR_DETECTION: u8 = 0x0A;
    pub const LISTENING_MODE: u8 = 0x0D;
    pub const VOICE_TRIGGER: u8 = 0x12;
    pub const SINGLE_CLICK_MODE: u8 = 0x14;
    pub const DOUBLE_CLICK_MODE: u8 = 0x15;
    pub const CLICK_HOLD_MODE: u8 = 0x16;
    pub const DOUBLE_CLICK_INTERVAL: u8 = 0x17;
    pub const CLICK_HOLD_INTERVAL: u8 = 0x18;
    pub const LISTENING_MODE_CONFIGS: u8 = 0x1A;
    pub const ONE_BUD_ANC_MODE: u8 = 0x1B;
    pub const CROWN_ROTATION_DIRECTION: u8 = 0x1C;
    pub const AUTO_ANSWER_MODE: u8 = 0x1E;
    pub const CHIME_VOLUME: u8 = 0x1F;
    pub const AUTOMATIC_CONNECTION: u8 = 0x20;
    pub const VOLUME_SWIPE_INTERVAL: u8 = 0x23;
    pub const CALL_MANAGEMENT_CONFIG: u8 = 0x24;
    pub const VOLUME_SWIPE_MODE: u8 = 0x25;
    pub const ADAPTIVE_VOLUME_CONFIG: u8 = 0x26;
    pub const SOFTWARE_MUTE_CONFIG: u8 = 0x27;
    pub const CONVERSATION_DETECT_CONFIG: u8 = 0x28;
    pub const SSL: u8 = 0x29;
    pub const HEARING_AID: u8 = 0x2C;
    pub const AUTO_ANC_STRENGTH: u8 = 0x2E;
    pub const HPS_GAIN_SWIPE: u8 = 0x2F;
    pub const HRM_STATE: u8 = 0x30;
    pub const IN_CASE_TONE_CONFIG: u8 = 0x31;
    pub const SIRI_MULTITONE_CONFIG: u8 = 0x32;
    pub const HEARING_ASSIST_CONFIG: u8 = 0x33;
    pub const ALLOW_OFF_OPTION: u8 = 0x34;
    pub const SLEEP_DETECTION_CONFIG: u8 = 0x35;
    pub const ALLOW_AUTO_CONNECT: u8 = 0x36;
    pub const PPE_TOGGLE_CONFIG: u8 = 0x37;
    pub const PPE_CAP_LEVEL_CONFIG: u8 = 0x38;
    pub const STEM_CONFIG: u8 = 0x39;
    pub const TEMPORARY_PAIRING_CONFIG: u8 = 0x3A;
    pub const DYNAMIC_END_OF_CHARGE: u8 = 0x3B;
    pub const SYSTEM_SIRI_MESSAGE_CONFIG: u8 = 0x3C;
    pub const HEARING_AID_GENERIC_CONFIG: u8 = 0x3D;
    pub const UPLINK_EQ_BUD_CONFIG: u8 = 0x3E;
    pub const UPLINK_EQ_SOURCE_CONFIG: u8 = 0x3F;
    pub const IN_CASE_TONE_VOLUME: u8 = 0x40;
    pub const DISABLE_BUTTON_INPUT: u8 = 0x41;
}

/// Human-readable identifier name, or `None` for identifiers this crate
/// does not know.
pub fn name(id: u8) -> Option<&'static str> {
    Some(match id {
        id::MIC_MODE => "micMode",
        id::BUTTON_SEND_MODE => "buttonSendMode",
        id::OWNS_CONNECTION => "ownsConnection",
        id::EAR_DETECTION => "earDetection",
        id::LISTENING_MODE => "listeningMode",
        id::VOICE_TRIGGER => "voiceTrigger",
        id::SINGLE_CLICK_MODE => "singleClickMode",
        id::DOUBLE_CLICK_MODE => "doubleClickMode",
        id::CLICK_HOLD_MODE => "clickHoldMode",
        id::DOUBLE_CLICK_INTERVAL => "doubleClickInterval",
        id::CLICK_HOLD_INTERVAL => "clickHoldInterval",
        id::LISTENING_MODE_CONFIGS => "listeningModeConfigs",
        id::ONE_BUD_ANC_MODE => "oneBudAncMode",
        id::CROWN_ROTATION_DIRECTION => "crownRotationDirection",
        id::AUTO_ANSWER_MODE => "autoAnswerMode",
        id::CHIME_VOLUME => "chimeVolume",
        id::AUTOMATIC_CONNECTION => "automaticConnection",
        id::VOLUME_SWIPE_INTERVAL => "volumeSwipeInterval",
        id::CALL_MANAGEMENT_CONFIG => "callManagementConfig",
        id::VOLUME_SWIPE_MODE => "volumeSwipeMode",
        id::ADAPTIVE_VOLUME_CONFIG => "adaptiveVolumeConfig",
        id::SOFTWARE_MUTE_CONFIG => "softwareMuteConfig",
        id::CONVERSATION_DETECT_CONFIG => "conversationDetectConfig",
        id::SSL => "ssl",
        id::HEARING_AID => "hearingAid",
        id::AUTO_ANC_STRENGTH => "autoAncStrength",
        id::HPS_GAIN_SWIPE => "hpsGainSwipe",
        id::HRM_STATE => "hrmState",
        id::IN_CASE_TONE_CONFIG => "inCaseToneConfig",
        id::SIRI_MULTITONE_CONFIG => "siriMultitoneConfig",
        id::HEARING_ASSIST_CONFIG => "hearingAssistConfig",
        id::ALLOW_OFF_OPTION => "allowOffOption",
        id::SLEEP_DETECTION_CONFIG => "sleepDetectionConfig",
        id::ALLOW_AUTO_CONNECT => "allowAutoConnect",
        id::PPE_TOGGLE_CONFIG => "ppeToggleConfig",
        id::PPE_CAP_LEVEL_CONFIG => "ppeCapLevelConfig",
        id::STEM_CONFIG => "stemConfig",
        id::TEMPORARY_PAIRING_CONFIG => "temporaryPairingConfig",
        id::DYNAMIC_END_OF_CHARGE => "dynamicEndOfCharge",
        id::SYSTEM_SIRI_MESSAGE_CONFIG => "systemSiriMessageConfig",
        id::HEARING_AID_GENERIC_CONFIG => "hearingAidGenericConfig",
        id::UPLINK_EQ_BUD_CONFIG => "uplinkEqBudConfig",
        id::UPLINK_EQ_SOURCE_CONFIG => "uplinkEqSourceConfig",
        id::IN_CASE_TONE_VOLUME => "inCaseToneVolume",
        id::DISABLE_BUTTON_INPUT => "disableButtonInput",
        _ => return None,
    })
}

/// The `0x01` = on / `0x02` = off convention.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Toggle {
    On,
    Off,
}

impl Toggle {
    pub fn from_bool(on: bool) -> Self {
        if on {
            Toggle::On
        } else {
            Toggle::Off
        }
    }

    /// Interprets the first value byte; `None` when it is neither 1 nor 2.
    pub fn from_value(value: &[u8]) -> Option<Toggle> {
        match value.first() {
            Some(1) => Some(Toggle::On),
            Some(2) => Some(Toggle::Off),
            _ => None,
        }
    }

    pub fn as_byte(self) -> u8 {
        match self {
            Toggle::On => 1,
            Toggle::Off => 2,
        }
    }

    pub fn is_on(self) -> bool {
        self == Toggle::On
    }
}

/// Noise-control listening modes.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
pub enum ListeningMode {
    Off = 1,
    NoiseCancellation = 2,
    Transparency = 3,
    Adaptive = 4,
}

impl ListeningMode {
    pub const ALL: [ListeningMode; 4] = [
        ListeningMode::Off,
        ListeningMode::NoiseCancellation,
        ListeningMode::Transparency,
        ListeningMode::Adaptive,
    ];

    pub fn from_byte(b: u8) -> Option<Self> {
        Some(match b {
            1 => ListeningMode::Off,
            2 => ListeningMode::NoiseCancellation,
            3 => ListeningMode::Transparency,
            4 => ListeningMode::Adaptive,
            _ => return None,
        })
    }

    pub fn as_byte(self) -> u8 {
        self as u8
    }

    /// Bit inside [`ListeningModeSet`].
    pub fn bit(self) -> u8 {
        match self {
            ListeningMode::Off => 0x01,
            ListeningMode::NoiseCancellation => 0x02,
            ListeningMode::Transparency => 0x04,
            ListeningMode::Adaptive => 0x08,
        }
    }

    /// Stable identifier used in event documents and app settings.
    pub fn key(self) -> &'static str {
        match self {
            ListeningMode::Off => "off",
            ListeningMode::NoiseCancellation => "anc",
            ListeningMode::Transparency => "transparency",
            ListeningMode::Adaptive => "adaptive",
        }
    }

    pub fn from_key(s: &str) -> Option<Self> {
        ListeningMode::ALL.into_iter().find(|m| m.key() == s)
    }
}

/// Which listening modes are enabled and therefore visited by the
/// long-press cycle.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Default)]
pub struct ListeningModeSet(pub u8);

impl ListeningModeSet {
    pub const ALL: ListeningModeSet = ListeningModeSet(0x0F);

    pub fn contains(self, mode: ListeningMode) -> bool {
        self.0 & mode.bit() != 0
    }

    pub fn with(self, mode: ListeningMode, enabled: bool) -> Self {
        if enabled {
            ListeningModeSet(self.0 | mode.bit())
        } else {
            ListeningModeSet(self.0 & !mode.bit())
        }
    }

    /// Enabled modes in cycle order.
    pub fn modes(self) -> Vec<ListeningMode> {
        ListeningMode::ALL.into_iter().filter(|m| self.contains(*m)).collect()
    }

    /// The mode that follows `current` in the cycle, skipping disabled modes.
    pub fn next(self, current: ListeningMode) -> Option<ListeningMode> {
        let order = ListeningMode::ALL;
        let start = order.iter().position(|m| *m == current)?;
        for step in 1..=order.len() {
            let candidate = order[(start + step) % order.len()];
            if self.contains(candidate) {
                return Some(candidate);
            }
        }
        None
    }
}

/// Action assigned to a stem's press-and-hold.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum PressHoldAction {
    NoiseControl = 1,
    Assistant = 5,
}

impl PressHoldAction {

    /// Stable identifier used in state documents.
    pub fn key(self) -> &'static str {
        match self {
            PressHoldAction::NoiseControl => "noiseControl",
            PressHoldAction::Assistant => "assistant",
        }
    }
    pub fn from_byte(b: u8) -> Option<Self> {
        Some(match b {
            1 => PressHoldAction::NoiseControl,
            5 => PressHoldAction::Assistant,
            _ => return None,
        })
    }

    pub fn as_byte(self) -> u8 {
        self as u8
    }
}

/// Which stem presses are forwarded to the host as raw events instead of
/// being handled by the earbuds themselves.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Default)]
pub struct StemConfig(pub u8);

impl StemConfig {
    pub const SINGLE: u8 = 0x01;
    pub const DOUBLE: u8 = 0x02;
    pub const TRIPLE: u8 = 0x04;
    pub const LONG: u8 = 0x08;

    pub fn with(self, bit: u8, enabled: bool) -> Self {
        StemConfig(if enabled { self.0 | bit } else { self.0 & !bit })
    }

    pub fn has(self, bit: u8) -> bool {
        self.0 & bit != 0
    }

    pub fn single(self) -> bool {
        self.has(StemConfig::SINGLE)
    }

    pub fn double(self) -> bool {
        self.has(StemConfig::DOUBLE)
    }

    pub fn triple(self) -> bool {
        self.has(StemConfig::TRIPLE)
    }

    pub fn long(self) -> bool {
        self.has(StemConfig::LONG)
    }
}

/// Which microphone is used for calls.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum MicMode {
    Automatic = 0,
    AlwaysRight = 1,
    AlwaysLeft = 2,
}

impl MicMode {

    pub fn key(self) -> &'static str {
        match self {
            MicMode::Automatic => "auto",
            MicMode::AlwaysRight => "right",
            MicMode::AlwaysLeft => "left",
        }
    }
    pub fn from_byte(b: u8) -> Option<Self> {
        Some(match b {
            0 => MicMode::Automatic,
            1 => MicMode::AlwaysRight,
            2 => MicMode::AlwaysLeft,
            _ => return None,
        })
    }

    pub fn as_byte(self) -> u8 {
        self as u8
    }
}

/// Duration presets for double-press and press-and-hold.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum PressSpeed {
    Default = 0,
    Slower = 1,
    Slowest = 2,
}

impl PressSpeed {

    pub fn key(self) -> &'static str {
        match self {
            PressSpeed::Default => "default",
            PressSpeed::Slower => "slower",
            PressSpeed::Slowest => "slowest",
        }
    }
    pub fn from_byte(b: u8) -> Option<Self> {
        Some(match b {
            0 => PressSpeed::Default,
            1 => PressSpeed::Slower,
            2 => PressSpeed::Slowest,
            _ => return None,
        })
    }

    pub fn as_byte(self) -> u8 {
        self as u8
    }
}

/// Distance presets for the volume swipe.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum SwipeSpeed {
    Default = 0,
    Longer = 1,
    Longest = 2,
}

impl SwipeSpeed {

    pub fn key(self) -> &'static str {
        match self {
            SwipeSpeed::Default => "default",
            SwipeSpeed::Longer => "longer",
            SwipeSpeed::Longest => "longest",
        }
    }
    pub fn from_byte(b: u8) -> Option<Self> {
        Some(match b {
            0 => SwipeSpeed::Default,
            1 => SwipeSpeed::Longer,
            2 => SwipeSpeed::Longest,
            _ => return None,
        })
    }

    pub fn as_byte(self) -> u8 {
        self as u8
    }
}

/// Actions assignable to a single or double press on models that expose
/// them (tap-style AirPods).
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum ButtonAction {
    Unknown = 0,
    Assistant = 1,
    PlayPause = 2,
    Next = 3,
    Previous = 4,
    NoiseControl = 5,
    VolumeUp = 6,
    VolumeDown = 7,
    Off = 0x7F,
}

impl ButtonAction {

    pub fn key(self) -> &'static str {
        match self {
            ButtonAction::Unknown => "unknown",
            ButtonAction::Assistant => "assistant",
            ButtonAction::PlayPause => "playPause",
            ButtonAction::Next => "next",
            ButtonAction::Previous => "previous",
            ButtonAction::NoiseControl => "noiseControl",
            ButtonAction::VolumeUp => "volumeUp",
            ButtonAction::VolumeDown => "volumeDown",
            ButtonAction::Off => "off",
        }
    }
    pub fn from_byte(b: u8) -> Option<Self> {
        Some(match b {
            0 => ButtonAction::Unknown,
            1 => ButtonAction::Assistant,
            2 => ButtonAction::PlayPause,
            3 => ButtonAction::Next,
            4 => ButtonAction::Previous,
            5 => ButtonAction::NoiseControl,
            6 => ButtonAction::VolumeUp,
            7 => ButtonAction::VolumeDown,
            0x7F => ButtonAction::Off,
            _ => return None,
        })
    }

    pub fn as_byte(self) -> u8 {
        self as u8
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum CrownRotationDirection {
    FrontToBack = 1,
    BackToFront = 2,
}

impl CrownRotationDirection {
    pub fn key(self) -> &'static str {
        match self {
            CrownRotationDirection::FrontToBack => "frontToBack",
            CrownRotationDirection::BackToFront => "backToFront",
        }
    }
    pub fn from_byte(b: u8) -> Option<CrownRotationDirection> {
        match b {
            1 => Some(CrownRotationDirection::FrontToBack),
            2 => Some(CrownRotationDirection::BackToFront),
            _ => None,
        }
    }

    pub fn as_byte(self) -> u8 {
        self as u8
    }
}

/// A raw control command: identifier plus the four value bytes as sent.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct ControlCommand {
    pub id: u8,
    pub raw: [u8; 4],
}

impl ControlCommand {
    /// Decodes the payload that follows the message type (five bytes).
    pub fn decode(payload: &[u8]) -> Result<ControlCommand, DecodeError> {
        let mut raw = [0u8; 4];
        if payload.len() < 5 {
            return Err(DecodeError::Truncated { needed: 5, available: payload.len() });
        }
        raw.copy_from_slice(&payload[1..5]);
        Ok(ControlCommand { id: payload[0], raw })
    }

    /// The five-byte payload: identifier followed by the value bytes.
    pub fn encode(&self) -> Vec<u8> {
        let mut out = Vec::with_capacity(5);
        out.push(self.id);
        out.extend_from_slice(&self.raw);
        out
    }

    /// Value bytes with trailing zero padding removed. An all-zero value is
    /// reported as a single zero byte rather than empty.
    pub fn value(&self) -> Vec<u8> {
        let end = self.raw.iter().rposition(|b| *b != 0).map_or(1, |i| i + 1);
        self.raw[..end].to_vec()
    }

    pub fn first(&self) -> u8 {
        self.raw[0]
    }
}

/// A typed setting. Every variant maps to exactly one control command, so
/// the UI, persistence and protocol all speak the same vocabulary.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Setting {
    ListeningMode(ListeningMode),
    ListeningModeSet(ListeningModeSet),
    AllowOff(Toggle),
    ConversationAwareness(Toggle),
    EarDetection(Toggle),
    /// Strength of Adaptive mode, 0 (more ambient noise) to 100 (less).
    AdaptiveStrength(u8),
    PressAndHold { right: PressHoldAction, left: PressHoldAction },
    RawStemPresses(StemConfig),
    Microphone(MicMode),
    OneBudNoiseControl(Toggle),
    AutomaticConnection(Toggle),
    VolumeSwipe(Toggle),
    VolumeSwipeSpeed(SwipeSpeed),
    DoublePressSpeed(PressSpeed),
    HoldDuration(PressSpeed),
    ChimeVolume(u8),
    PersonalizedVolume(Toggle),
    HearingAid { enrolled: Toggle, enabled: Toggle },
    InCaseTone(Toggle),
    InCaseToneVolume(u8),
    HearingAssist(Toggle),
    SleepDetection(Toggle),
    AllowAutoConnect(Toggle),
    SinglePress(ButtonAction),
    DoublePress(ButtonAction),
    CrownRotation(CrownRotationDirection),
    HpsGainSwipe(Toggle),
    DynamicEndOfCharge(Toggle),
    VoiceTrigger(Toggle),
    /// Auto-answer incoming calls.
    AutoAnswer(Toggle),
    /// Software mute for calls.
    SoftwareMute(Toggle),
    /// Heart-rate monitoring (AirPods Pro 3).
    HeartRate(Toggle),
    SiriMultitone(Toggle),
    /// Hearing protection (PPE) toggle and level, AirPods Pro 3.
    HearingProtection(Toggle),
    HearingProtectionLevel(u8),
    /// Escape hatch for identifiers without a typed variant.
    Raw { id: u8, value: [u8; 4] },
}

impl Setting {
    /// Builds the wire representation.
    pub fn control_command(self) -> ControlCommand {
        use Setting::*;
        let one = |id: u8, b: u8| ControlCommand { id, raw: [b, 0, 0, 0] };
        match self {
            ListeningMode(mode) => one(id::LISTENING_MODE, mode.as_byte()),
            ListeningModeSet(set) => one(id::LISTENING_MODE_CONFIGS, set.0),
            AllowOff(t) => one(id::ALLOW_OFF_OPTION, t.as_byte()),
            ConversationAwareness(t) => one(id::CONVERSATION_DETECT_CONFIG, t.as_byte()),
            EarDetection(t) => one(id::EAR_DETECTION, t.as_byte()),
            OneBudNoiseControl(t) => one(id::ONE_BUD_ANC_MODE, t.as_byte()),
            AutomaticConnection(t) => one(id::AUTOMATIC_CONNECTION, t.as_byte()),
            VolumeSwipe(t) => one(id::VOLUME_SWIPE_MODE, t.as_byte()),
            PersonalizedVolume(t) => one(id::ADAPTIVE_VOLUME_CONFIG, t.as_byte()),
            InCaseTone(t) => one(id::IN_CASE_TONE_CONFIG, t.as_byte()),
            HearingAssist(t) => one(id::HEARING_ASSIST_CONFIG, t.as_byte()),
            SleepDetection(t) => one(id::SLEEP_DETECTION_CONFIG, t.as_byte()),
            AllowAutoConnect(t) => one(id::ALLOW_AUTO_CONNECT, t.as_byte()),
            HpsGainSwipe(t) => one(id::HPS_GAIN_SWIPE, t.as_byte()),
            DynamicEndOfCharge(t) => one(id::DYNAMIC_END_OF_CHARGE, t.as_byte()),
            VoiceTrigger(t) => one(id::VOICE_TRIGGER, t.as_byte()),
            AutoAnswer(t) => one(id::AUTO_ANSWER_MODE, t.as_byte()),
            SoftwareMute(t) => one(id::SOFTWARE_MUTE_CONFIG, t.as_byte()),
            HeartRate(t) => one(id::HRM_STATE, t.as_byte()),
            SiriMultitone(t) => one(id::SIRI_MULTITONE_CONFIG, t.as_byte()),
            HearingProtection(t) => one(id::PPE_TOGGLE_CONFIG, t.as_byte()),
            HearingProtectionLevel(level) => one(id::PPE_CAP_LEVEL_CONFIG, level.min(100)),
            AdaptiveStrength(level) => one(id::AUTO_ANC_STRENGTH, level.min(100)),
            PressAndHold { right, left } => ControlCommand { id: id::CLICK_HOLD_MODE, raw: [right.as_byte(), left.as_byte(), 0, 0] },
            RawStemPresses(cfg) => one(id::STEM_CONFIG, cfg.0),
            Microphone(mode) => one(id::MIC_MODE, mode.as_byte()),
            VolumeSwipeSpeed(speed) => one(id::VOLUME_SWIPE_INTERVAL, speed.as_byte()),
            DoublePressSpeed(speed) => one(id::DOUBLE_CLICK_INTERVAL, speed.as_byte()),
            HoldDuration(speed) => one(id::CLICK_HOLD_INTERVAL, speed.as_byte()),
            ChimeVolume(level) => one(id::CHIME_VOLUME, level.min(100)),
            InCaseToneVolume(level) => one(id::IN_CASE_TONE_VOLUME, level.min(100)),
            HearingAid { enrolled, enabled } => ControlCommand { id: id::HEARING_AID, raw: [enrolled.as_byte(), enabled.as_byte(), 0, 0] },
            SinglePress(action) => one(id::SINGLE_CLICK_MODE, action.as_byte()),
            DoublePress(action) => one(id::DOUBLE_CLICK_MODE, action.as_byte()),
            CrownRotation(direction) => one(id::CROWN_ROTATION_DIRECTION, direction.as_byte()),
            Raw { id, value } => ControlCommand { id, raw: value },
        }
    }

    /// Best-effort typed view of a received command.
    pub fn from_control(cmd: &ControlCommand) -> Option<Setting> {
        use Setting::*;
        let first = cmd.first();
        let toggle = || Toggle::from_value(&cmd.raw);
        Some(match cmd.id {
            id::LISTENING_MODE => ListeningMode(self::ListeningMode::from_byte(first)?),
            id::LISTENING_MODE_CONFIGS => ListeningModeSet(self::ListeningModeSet(first & 0x0F)),
            id::ALLOW_OFF_OPTION => AllowOff(toggle()?),
            id::CONVERSATION_DETECT_CONFIG => ConversationAwareness(toggle()?),
            id::EAR_DETECTION => EarDetection(toggle()?),
            id::AUTO_ANC_STRENGTH => AdaptiveStrength(first.min(100)),
            id::CLICK_HOLD_MODE => PressAndHold {
                right: self::PressHoldAction::from_byte(cmd.raw[0])?,
                left: self::PressHoldAction::from_byte(cmd.raw[1])?,
            },
            id::STEM_CONFIG => RawStemPresses(self::StemConfig(first)),
            id::MIC_MODE => Microphone(self::MicMode::from_byte(first)?),
            id::ONE_BUD_ANC_MODE => OneBudNoiseControl(toggle()?),
            id::AUTOMATIC_CONNECTION => AutomaticConnection(toggle()?),
            id::VOLUME_SWIPE_MODE => VolumeSwipe(toggle()?),
            id::VOLUME_SWIPE_INTERVAL => VolumeSwipeSpeed(self::SwipeSpeed::from_byte(first)?),
            id::DOUBLE_CLICK_INTERVAL => DoublePressSpeed(self::PressSpeed::from_byte(first)?),
            id::CLICK_HOLD_INTERVAL => HoldDuration(self::PressSpeed::from_byte(first)?),
            id::CHIME_VOLUME => ChimeVolume(first.min(100)),
            id::IN_CASE_TONE_VOLUME => InCaseToneVolume(first.min(100)),
            id::ADAPTIVE_VOLUME_CONFIG => PersonalizedVolume(toggle()?),
            id::HEARING_AID => HearingAid {
                enrolled: Toggle::from_value(&cmd.raw[..1])?,
                enabled: Toggle::from_value(&cmd.raw[1..2])?,
            },
            id::IN_CASE_TONE_CONFIG => InCaseTone(toggle()?),
            id::HEARING_ASSIST_CONFIG => HearingAssist(toggle()?),
            id::SLEEP_DETECTION_CONFIG => SleepDetection(toggle()?),
            id::ALLOW_AUTO_CONNECT => AllowAutoConnect(toggle()?),
            id::SINGLE_CLICK_MODE => SinglePress(self::ButtonAction::from_byte(first)?),
            id::DOUBLE_CLICK_MODE => DoublePress(self::ButtonAction::from_byte(first)?),
            id::CROWN_ROTATION_DIRECTION => CrownRotation(self::CrownRotationDirection::from_byte(first)?),
            id::HPS_GAIN_SWIPE => HpsGainSwipe(toggle()?),
            id::DYNAMIC_END_OF_CHARGE => DynamicEndOfCharge(toggle()?),
            id::VOICE_TRIGGER => VoiceTrigger(toggle()?),
            id::AUTO_ANSWER_MODE => AutoAnswer(toggle()?),
            id::SOFTWARE_MUTE_CONFIG => SoftwareMute(toggle()?),
            id::HRM_STATE => HeartRate(toggle()?),
            id::SIRI_MULTITONE_CONFIG => SiriMultitone(toggle()?),
            id::PPE_TOGGLE_CONFIG => HearingProtection(toggle()?),
            id::PPE_CAP_LEVEL_CONFIG => HearingProtectionLevel(first.min(100)),
            _ => Raw { id: cmd.id, value: cmd.raw },
        })
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn control_command_value_trims_padding() {
        let cmd = ControlCommand::decode(&[0x0D, 0x02, 0x00, 0x00, 0x00]).unwrap();
        assert_eq!((cmd.id, cmd.raw), (0x0D, [2, 0, 0, 0]));
        assert_eq!(cmd.value(), vec![2]);
        assert_eq!(ControlCommand { id: 0x16, raw: [1, 5, 0, 0] }.value(), vec![1, 5]);
        assert_eq!(ControlCommand { id: 6, raw: [0, 0, 0, 0] }.value(), vec![0]);
        assert_eq!(ControlCommand { id: 6, raw: [0, 0, 3, 0] }.value(), vec![0, 0, 3]);
        assert_eq!(cmd.encode(), vec![0x0D, 0x02, 0, 0, 0]);
        assert!(ControlCommand::decode(&[0x0D, 0x02]).is_err());
    }

    #[test]
    fn toggle_encoding() {
        assert_eq!(Toggle::from_bool(true).as_byte(), 1);
        assert_eq!(Toggle::from_bool(false).as_byte(), 2);
        assert_eq!(Toggle::from_value(&[1]), Some(Toggle::On));
        assert_eq!(Toggle::from_value(&[2, 9]), Some(Toggle::Off));
        assert_eq!(Toggle::from_value(&[0]), None);
        assert_eq!(Toggle::from_value(&[]), None);
    }

    #[test]
    fn listening_mode_cycle() {
        let all = ListeningModeSet::ALL;
        assert_eq!(all.next(ListeningMode::Off), Some(ListeningMode::NoiseCancellation));
        assert_eq!(all.next(ListeningMode::Adaptive), Some(ListeningMode::Off));

        let no_off = all.with(ListeningMode::Off, false);
        assert_eq!(no_off.modes(), vec![ListeningMode::NoiseCancellation, ListeningMode::Transparency, ListeningMode::Adaptive]);
        assert_eq!(no_off.next(ListeningMode::Adaptive), Some(ListeningMode::NoiseCancellation));

        let anc_only = ListeningModeSet(ListeningMode::NoiseCancellation.bit());
        assert_eq!(anc_only.next(ListeningMode::NoiseCancellation), Some(ListeningMode::NoiseCancellation));
        assert_eq!(ListeningModeSet(0).next(ListeningMode::Off), None);

        assert_eq!(ListeningMode::from_byte(3), Some(ListeningMode::Transparency));
        assert_eq!(ListeningMode::from_key("adaptive"), Some(ListeningMode::Adaptive));
        assert_eq!(ListeningMode::NoiseCancellation.as_byte(), 2);
    }

    #[test]
    fn every_typed_setting_roundtrips_through_the_wire() {
        let settings = [
            Setting::ListeningMode(ListeningMode::Adaptive),
            Setting::ListeningModeSet(ListeningModeSet(0x05)),
            Setting::AllowOff(Toggle::Off),
            Setting::ConversationAwareness(Toggle::On),
            Setting::EarDetection(Toggle::Off),
            Setting::AdaptiveStrength(42),
            Setting::PressAndHold { right: PressHoldAction::NoiseControl, left: PressHoldAction::Assistant },
            Setting::RawStemPresses(StemConfig::default().with(StemConfig::LONG, true).with(StemConfig::SINGLE, true)),
            Setting::Microphone(MicMode::AlwaysLeft),
            Setting::OneBudNoiseControl(Toggle::On),
            Setting::AutomaticConnection(Toggle::Off),
            Setting::VolumeSwipe(Toggle::On),
            Setting::VolumeSwipeSpeed(SwipeSpeed::Longest),
            Setting::DoublePressSpeed(PressSpeed::Slower),
            Setting::HoldDuration(PressSpeed::Slowest),
            Setting::ChimeVolume(75),
            Setting::PersonalizedVolume(Toggle::On),
            Setting::HearingAid { enrolled: Toggle::On, enabled: Toggle::Off },
            Setting::InCaseTone(Toggle::Off),
            Setting::InCaseToneVolume(30),
            Setting::HearingAssist(Toggle::On),
            Setting::SleepDetection(Toggle::On),
            Setting::AllowAutoConnect(Toggle::On),
            Setting::SinglePress(ButtonAction::Next),
            Setting::DoublePress(ButtonAction::Off),
            Setting::CrownRotation(CrownRotationDirection::BackToFront),
            Setting::HpsGainSwipe(Toggle::On),
            Setting::DynamicEndOfCharge(Toggle::Off),
            Setting::VoiceTrigger(Toggle::On),
            Setting::AutoAnswer(Toggle::On),
            Setting::SoftwareMute(Toggle::Off),
            Setting::HeartRate(Toggle::On),
            Setting::SiriMultitone(Toggle::Off),
            Setting::HearingProtection(Toggle::On),
            Setting::HearingProtectionLevel(80),
            Setting::Raw { id: 0x2A, value: [1, 2, 3, 4] },
        ];
        for setting in settings {
            let cmd = setting.control_command();
            assert_eq!(Setting::from_control(&cmd), Some(setting), "roundtrip failed for {setting:?}");
        }
        assert!(Setting::from_control(&ControlCommand { id: 0x0D, raw: [9, 0, 0, 0] }).is_none());
        assert_eq!(
            Setting::from_control(&ControlCommand { id: 0x2A, raw: [9, 0, 0, 0] }),
            Some(Setting::Raw { id: 0x2A, value: [9, 0, 0, 0] })
        );
    }

    #[test]
    fn known_wire_values() {
        // Documented packets: ANC on, transparency/adaptive bitmasks, hold = assistant on both stems.
        assert_eq!(Setting::ListeningMode(ListeningMode::NoiseCancellation).control_command().encode(), vec![0x0D, 0x02, 0, 0, 0]);
        assert_eq!(Setting::ListeningModeSet(ListeningModeSet(0x0B)).control_command().encode(), vec![0x1A, 0x0B, 0, 0, 0]);
        assert_eq!(
            Setting::PressAndHold { right: PressHoldAction::Assistant, left: PressHoldAction::Assistant }.control_command().encode(),
            vec![0x16, 0x05, 0x05, 0, 0]
        );
        assert_eq!(Setting::AdaptiveStrength(200).control_command().first(), 100);
        assert_eq!(Setting::Microphone(MicMode::Automatic).control_command().encode(), vec![0x01, 0x00, 0, 0, 0]);
        assert_eq!(Setting::HearingProtection(Toggle::On).control_command().encode(), vec![0x37, 0x01, 0, 0, 0]);
        assert_eq!(Setting::HearingProtectionLevel(150).control_command().encode(), vec![0x38, 100, 0, 0, 0]);
        assert_eq!(Setting::HeartRate(Toggle::Off).control_command().encode(), vec![0x30, 0x02, 0, 0, 0]);
    }

    #[test]
    fn enum_keys_are_stable() {
        assert_eq!(PressHoldAction::Assistant.key(), "assistant");
        assert_eq!(MicMode::AlwaysLeft.key(), "left");
        assert_eq!(PressSpeed::Slowest.key(), "slowest");
        assert_eq!(SwipeSpeed::Longer.key(), "longer");
        assert_eq!(ButtonAction::PlayPause.key(), "playPause");
        assert_eq!(CrownRotationDirection::FrontToBack.key(), "frontToBack");
    }

    #[test]
    fn names_cover_all_known_ids() {
        for id in [
            0x01u8, 0x05, 0x06, 0x0A, 0x0D, 0x16, 0x1A, 0x1C, 0x1E, 0x24, 0x27, 0x28, 0x29, 0x2E, 0x30, 0x32,
            0x37, 0x38, 0x39, 0x3A, 0x3C, 0x3D, 0x3E, 0x3F, 0x40, 0x41,
        ] {
            assert!(name(id).is_some(), "id {id:#x} has no name");
        }
        assert!(name(0x00).is_none());
    }
}
