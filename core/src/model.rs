//! Static catalogue of AirPods models: model identifiers, product names and
//! the feature set each generation supports.

/// Features an app may offer for a given model.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
pub enum Capability {
    /// Noise control with at least ANC and transparency.
    ListeningMode,
    ConversationAwareness,
    /// Stem presses can be remapped and reported as raw events.
    StemConfig,
    /// Nod / shake gestures during calls.
    HeadGestures,
    LoudSoundReduction,
    HearingProtection,
    SleepDetection,
    HearingAid,
    /// Adaptive mode whose strength can be tuned.
    AdaptiveAudio,
    PersonalizedVolume,
    SwipeForVolume,
    HeartRate,
}

impl Capability {
    /// Stable identifier used in state documents.
    pub fn key(self) -> &'static str {
        match self {
            Capability::ListeningMode => "listeningMode",
            Capability::ConversationAwareness => "conversationAwareness",
            Capability::StemConfig => "stemConfig",
            Capability::HeadGestures => "headGestures",
            Capability::LoudSoundReduction => "loudSoundReduction",
            Capability::HearingProtection => "hearingProtection",
            Capability::SleepDetection => "sleepDetection",
            Capability::HearingAid => "hearingAid",
            Capability::AdaptiveAudio => "adaptiveAudio",
            Capability::PersonalizedVolume => "personalizedVolume",
            Capability::SwipeForVolume => "swipeForVolume",
            Capability::HeartRate => "heartRate",
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
pub enum ModelKind {
    AirPods1,
    AirPods2,
    AirPods3,
    AirPods4,
    AirPods4Anc,
    AirPods5,
    AirPods5Wcc,
    AirPodsPro1,
    AirPodsPro2Lightning,
    AirPodsPro2UsbC,
    AirPodsPro3,
    AirPodsMax,
    AirPodsMaxUsbC,
}

impl ModelKind {
    /// Stable identifier used by the host app.
    pub fn key(self) -> &'static str {
        match self {
            ModelKind::AirPods1 => "airpods1",
            ModelKind::AirPods2 => "airpods2",
            ModelKind::AirPods3 => "airpods3",
            ModelKind::AirPods4 => "airpods4",
            ModelKind::AirPods4Anc => "airpods4anc",
            ModelKind::AirPods5 => "airpods5",
            ModelKind::AirPods5Wcc => "airpods5wcc",
            ModelKind::AirPodsPro1 => "airpodspro1",
            ModelKind::AirPodsPro2Lightning => "airpodspro2",
            ModelKind::AirPodsPro2UsbC => "airpodspro2usbc",
            ModelKind::AirPodsPro3 => "airpodspro3",
            ModelKind::AirPodsMax => "airpodsmax",
            ModelKind::AirPodsMaxUsbC => "airpodsmaxusbc",
        }
    }
}

/// A product generation.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct Model {
    pub kind: ModelKind,
    /// Full product name.
    pub name: &'static str,
    /// Short name for chips and notifications.
    pub short_name: &'static str,
    /// Model identifiers reported in the Information message (e.g. `A3048`).
    pub model_numbers: &'static [&'static str],
    /// Model id inside the BLE proximity advertisement, where known.
    pub ble_model_id: Option<u16>,
    pub capabilities: &'static [Capability],
}

impl Model {
    pub fn has(&self, capability: Capability) -> bool {
        self.capabilities.contains(&capability)
    }
}

const PRO_2_CAPS: &[Capability] = &[
    Capability::ListeningMode,
    Capability::ConversationAwareness,
    Capability::StemConfig,
    Capability::HeadGestures,
    Capability::LoudSoundReduction,
    Capability::SleepDetection,
    Capability::HearingAid,
    Capability::AdaptiveAudio,
    Capability::PersonalizedVolume,
    Capability::SwipeForVolume,
];

const PRO_3_CAPS: &[Capability] = &[
    Capability::ListeningMode,
    Capability::ConversationAwareness,
    Capability::StemConfig,
    Capability::HeadGestures,
    Capability::LoudSoundReduction,
    Capability::HearingProtection,
    Capability::SleepDetection,
    Capability::HearingAid,
    Capability::AdaptiveAudio,
    Capability::PersonalizedVolume,
    Capability::SwipeForVolume,
    Capability::HeartRate,
];

const AIRPODS_5_CAPS: &[Capability] = &[
    Capability::ListeningMode,
    Capability::ConversationAwareness,
    Capability::StemConfig,
    Capability::HeadGestures,
    Capability::SleepDetection,
    Capability::AdaptiveAudio,
    Capability::PersonalizedVolume,
];

/// All known models.
pub const MODELS: &[Model] = &[
    Model {
        kind: ModelKind::AirPods1,
        name: "AirPods (1st generation)",
        short_name: "AirPods",
        model_numbers: &["A1523", "A1722"],
        ble_model_id: Some(0x0220),
        capabilities: &[],
    },
    Model {
        kind: ModelKind::AirPods2,
        name: "AirPods (2nd generation)",
        short_name: "AirPods",
        model_numbers: &["A2032", "A2031"],
        ble_model_id: Some(0x0F20),
        capabilities: &[],
    },
    Model {
        kind: ModelKind::AirPods3,
        name: "AirPods (3rd generation)",
        short_name: "AirPods",
        model_numbers: &["A2565", "A2564"],
        ble_model_id: Some(0x1320),
        capabilities: &[Capability::HeadGestures],
    },
    Model {
        kind: ModelKind::AirPods4,
        name: "AirPods (4th generation)",
        short_name: "AirPods",
        model_numbers: &["A3053", "A3050", "A3054"],
        ble_model_id: Some(0x1920),
        capabilities: &[Capability::HeadGestures, Capability::SleepDetection, Capability::PersonalizedVolume],
    },
    Model {
        kind: ModelKind::AirPods4Anc,
        name: "AirPods (4th generation) with Active Noise Cancellation",
        short_name: "AirPods 4",
        model_numbers: &["A3056", "A3055", "A3057"],
        ble_model_id: Some(0x1B20),
        capabilities: &[
            Capability::ListeningMode,
            Capability::ConversationAwareness,
            Capability::HeadGestures,
            Capability::AdaptiveAudio,
            Capability::SleepDetection,
            Capability::PersonalizedVolume,
            Capability::StemConfig,
        ],
    },
    Model {
        kind: ModelKind::AirPods5,
        name: "AirPods (5th generation)",
        short_name: "AirPods 5",
        model_numbers: &["A3531", "A3532", "A3533"],
        ble_model_id: None,
        capabilities: AIRPODS_5_CAPS,
    },
    Model {
        kind: ModelKind::AirPods5Wcc,
        name: "AirPods (5th generation) with Wireless Charging Case",
        short_name: "AirPods 5",
        model_numbers: &["A3439", "A3440", "A3441"],
        ble_model_id: None,
        capabilities: &[
            Capability::ListeningMode,
            Capability::ConversationAwareness,
            Capability::StemConfig,
            Capability::HeadGestures,
            Capability::AdaptiveAudio,
            Capability::SleepDetection,
            Capability::PersonalizedVolume,
            Capability::SwipeForVolume,
        ],
    },
    Model {
        kind: ModelKind::AirPodsPro1,
        name: "AirPods Pro (1st generation)",
        short_name: "AirPods Pro",
        model_numbers: &["A2084", "A2083"],
        ble_model_id: Some(0x0E20),
        capabilities: &[Capability::ListeningMode],
    },
    Model {
        kind: ModelKind::AirPodsPro2Lightning,
        name: "AirPods Pro (2nd generation) with MagSafe Charging Case (Lightning)",
        short_name: "AirPods Pro",
        model_numbers: &["A2931", "A2699", "A2698"],
        ble_model_id: Some(0x1420),
        capabilities: PRO_2_CAPS,
    },
    Model {
        kind: ModelKind::AirPodsPro2UsbC,
        name: "AirPods Pro (2nd generation) with MagSafe Charging Case (USB-C)",
        short_name: "AirPods Pro",
        model_numbers: &["A3047", "A3048", "A3049"],
        ble_model_id: Some(0x2420),
        capabilities: PRO_2_CAPS,
    },
    Model {
        kind: ModelKind::AirPodsPro3,
        name: "AirPods Pro (3rd generation)",
        short_name: "AirPods Pro",
        model_numbers: &["A3063", "A3064", "A3065"],
        ble_model_id: None,
        capabilities: PRO_3_CAPS,
    },
    Model {
        kind: ModelKind::AirPodsMax,
        name: "AirPods Max",
        short_name: "AirPods Max",
        model_numbers: &["A2096"],
        ble_model_id: Some(0x0A20),
        capabilities: &[Capability::ListeningMode, Capability::HeadGestures],
    },
    Model {
        kind: ModelKind::AirPodsMaxUsbC,
        name: "AirPods Max (USB-C)",
        short_name: "AirPods Max",
        model_numbers: &["A3185"],
        ble_model_id: Some(0x1F20),
        capabilities: &[Capability::ListeningMode, Capability::HeadGestures],
    },
];

/// Looks a model up by its model identifier (`A3048`). Case-insensitive.
pub fn by_model_number(model_number: &str) -> Option<&'static Model> {
    let wanted = model_number.trim();
    MODELS.iter().find(|m| m.model_numbers.iter().any(|n| n.eq_ignore_ascii_case(wanted)))
}

/// Looks a model up by the id carried in the BLE proximity advertisement.
pub fn by_ble_model_id(id: u16) -> Option<&'static Model> {
    MODELS.iter().find(|m| m.ble_model_id == Some(id))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn lookup_by_model_number() {
        let m = by_model_number("A3048").unwrap();
        assert_eq!(m.kind, ModelKind::AirPodsPro2UsbC);
        assert_eq!(m.short_name, "AirPods Pro");
        assert!(m.has(Capability::ListeningMode));
        assert!(m.has(Capability::HearingAid));
        assert!(!m.has(Capability::HeartRate));

        assert_eq!(by_model_number(" a3048 ").unwrap().kind, ModelKind::AirPodsPro2UsbC);
        assert_eq!(by_model_number("A1523").unwrap().kind, ModelKind::AirPods1);
        assert!(!by_model_number("A1523").unwrap().has(Capability::ListeningMode));
        assert!(by_model_number("A9999").is_none());
        assert!(by_model_number("").is_none());
    }

    #[test]
    fn lookup_by_ble_id() {
        assert_eq!(by_ble_model_id(0x1420).unwrap().kind, ModelKind::AirPodsPro2Lightning);
        assert_eq!(by_ble_model_id(0x0A20).unwrap().name, "AirPods Max");
        assert!(by_ble_model_id(0x0000).is_none());
    }

    #[test]
    fn capability_keys() {
        let mut keys = std::collections::HashSet::new();
        for cap in PRO_3_CAPS {
            assert!(keys.insert(cap.key()), "duplicate capability key {}", cap.key());
        }
    }

    #[test]
    fn catalogue_is_consistent() {
        let mut keys = std::collections::HashSet::new();
        let mut numbers = std::collections::HashSet::new();
        let mut ble = std::collections::HashSet::new();
        for m in MODELS {
            assert!(keys.insert(m.kind.key()), "duplicate kind key {}", m.kind.key());
            for n in m.model_numbers {
                assert!(numbers.insert(*n), "duplicate model number {n}");
            }
            if let Some(id) = m.ble_model_id {
                assert!(ble.insert(id), "duplicate ble id {id:#x}");
            }
        }
        assert_eq!(MODELS.len(), 13);
    }
}
