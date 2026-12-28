//! BLE proximity advertisement: the "Nearby" message AirPods broadcast while
//! the case is around. It drives the case-opened popup and carries battery
//! levels even when the earbuds are not connected over classic Bluetooth.
//!
//! Layout of the Apple manufacturer-specific data (company id 0x004C):
//!
//! ```text
//! offset  size  meaning
//! 0       1     message type (0x07)
//! 1       1     length (25)
//! 2       1     paired flag (1 = already paired)
//! 3       2     model id, big-endian
//! 5       1     status: 0x02 / 0x08 in-ear, 0x20 primary-is-left, 0x40 in-case
//! 6       1     coarse bud levels, one nibble each (0-9 → 0-90 %, A-E → 100 %, F unknown)
//! 7       1     high nibble charging flags, low nibble coarse case level
//! 8       1     lid state: bit 3 clear → open
//! 9       1     colour
//! 10      1     connection state
//! 11      16    fine battery block, AES-encrypted with the proximity key
//! ```

use crate::aes::Aes;
use crate::bytes::DecodeError;
use crate::json::JsonWriter as Json;

/// Company id that identifies Apple advertisements.
pub const APPLE_COMPANY_ID: u16 = 0x004C;
/// Message type of the proximity packet.
pub const MESSAGE_TYPE: u8 = 0x07;
/// Declared length of the proximity packet.
pub const MESSAGE_LENGTH: u8 = 25;
/// Bytes needed for the unencrypted fields.
pub const MIN_LEN: usize = 21;
/// Total length including the encrypted battery block.
pub const FULL_LEN: usize = 27;

/// A battery reading.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Default)]
pub struct BatteryLevel {
    /// 0..=100 percent.
    pub level: u8,
    pub charging: bool,
}

/// A decoded proximity advertisement.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct ProximityAd {
    pub paired: bool,
    pub model_id: u16,
    pub lid_open: bool,
    pub color: u8,
    pub connection_state: u8,
    pub left_in_ear: bool,
    pub right_in_ear: bool,
    pub left: Option<BatteryLevel>,
    pub right: Option<BatteryLevel>,
    pub case: Option<BatteryLevel>,
    /// Whether the readings come from the encrypted block (exact percent)
    /// rather than from the coarse nibbles (steps of ten).
    pub precise: bool,
}

fn nibble_to_level(n: u8) -> Option<u8> {
    match n {
        0..=9 => Some(n * 10),
        0xA..=0xE => Some(100),
        _ => None,
    }
}

fn byte_to_level(b: u8) -> BatteryLevel {
    BatteryLevel { level: b & 0x7F, charging: b & 0x80 != 0 }
}

impl ProximityAd {
    /// Parses manufacturer-specific data. With a proximity key the encrypted
    /// battery block is decrypted; without one only coarse levels are
    /// available.
    pub fn parse(data: &[u8], enc_key: Option<&[u8]>) -> Result<ProximityAd, DecodeError> {
        if data.len() < MIN_LEN {
            return Err(DecodeError::Truncated { needed: MIN_LEN, available: data.len() });
        }
        if data[0] != MESSAGE_TYPE {
            return Err(DecodeError::Invalid("not a proximity message"));
        }

        let paired = data[2] == 1;
        let model_id = u16::from_be_bytes([data[3], data[4]]);
        let status = data[5];
        let pods = data[6];
        let flags_case = data[7];
        let lid = data[8];

        // Which in-ear bit belongs to the left bud depends on which bud is
        // primary and whether the sender is the one sitting in the case.
        let primary_left = status & 0x20 != 0;
        let in_case = status & 0x40 != 0;
        let flipped = !primary_left;
        let left_bit = if primary_left ^ in_case { 0x08 } else { 0x02 };
        let left_in_ear = status & left_bit != 0;
        let right_in_ear = status & (0x0A ^ left_bit) != 0;

        let flags = flags_case >> 4;
        let left_charging = if flipped { flags & 0x02 != 0 } else { flags & 0x01 != 0 };
        let right_charging = if flipped { flags & 0x01 != 0 } else { flags & 0x02 != 0 };
        let case_charging = flags & 0x04 != 0;

        let left_nibble = if flipped { pods >> 4 } else { pods & 0x0F };
        let right_nibble = if flipped { pods & 0x0F } else { pods >> 4 };

        let mut ad = ProximityAd {
            paired,
            model_id,
            lid_open: (lid >> 3) & 1 == 0,
            color: data[9],
            connection_state: data[10],
            left_in_ear,
            right_in_ear,
            left: nibble_to_level(left_nibble).map(|level| BatteryLevel { level, charging: left_charging }),
            right: nibble_to_level(right_nibble).map(|level| BatteryLevel { level, charging: right_charging }),
            case: nibble_to_level(flags_case & 0x0F).map(|level| BatteryLevel { level, charging: case_charging }),
            precise: false,
        };

        if let Some(key) = enc_key {
            if data.len() >= 16 {
                let aes = Aes::new(key).map_err(|_| DecodeError::Invalid("proximity key must be 16, 24 or 32 bytes"))?;
                let mut block = [0u8; 16];
                block.copy_from_slice(&data[data.len() - 16..]);
                aes.decrypt_block(&mut block);

                let left_byte = if flipped { 2 } else { 1 };
                let right_byte = if flipped { 1 } else { 2 };
                ad.left = Some(byte_to_level(block[left_byte]));
                ad.right = Some(byte_to_level(block[right_byte]));
                let case = byte_to_level(block[3]);
                ad.case = if block[3] == 0xFF || (case.charging && case.level == 127) { None } else { Some(case) };
                ad.precise = true;
            }
        }
        Ok(ad)
    }

    pub fn color_name(&self) -> Option<&'static str> {
        color_name(self.color)
    }

    pub fn connection_state_name(&self) -> Option<&'static str> {
        connection_state_name(self.connection_state)
    }

    pub fn to_json(&self) -> String {
        let level = |l: &Option<BatteryLevel>| match l {
            Some(v) => Json::object().num("level", v.level).boolean("charging", v.charging).finish(),
            None => "null".to_string(),
        };
        let w = Json::object()
            .boolean("paired", self.paired)
            .num("modelId", self.model_id)
            .raw("model", &model_json(self.model_id))
            .boolean("lidOpen", self.lid_open)
            .num("color", self.color)
            .str("colorName", self.color_name().unwrap_or("unknown"))
            .num("connectionState", self.connection_state)
            .str("connectionStateName", self.connection_state_name().unwrap_or("unknown"))
            .boolean("leftInEar", self.left_in_ear)
            .boolean("rightInEar", self.right_in_ear)
            .raw("left", &level(&self.left))
            .raw("right", &level(&self.right))
            .raw("case", &level(&self.case))
            .boolean("precise", self.precise);
        w.finish()
    }
}

fn model_json(model_id: u16) -> String {
    match crate::model::by_ble_model_id(model_id) {
        Some(m) => Json::object().str("kind", m.kind.key()).str("name", m.name).finish(),
        None => "null".to_string(),
    }
}

pub fn color_name(color: u8) -> Option<&'static str> {
    Some(match color {
        0x00 => "white",
        0x01 => "black",
        0x02 => "red",
        0x03 => "blue",
        0x04 => "pink",
        0x05 => "gray",
        0x06 => "silver",
        0x07 => "gold",
        0x08 => "roseGold",
        0x09 => "spaceGray",
        0x0A => "darkBlue",
        0x0B => "lightBlue",
        0x0C => "yellow",
        _ => return None,
    })
}

pub fn connection_state_name(state: u8) -> Option<&'static str> {
    Some(match state {
        0x00 => "disconnected",
        0x04 => "idle",
        0x05 => "music",
        0x06 => "call",
        0x07 => "ringing",
        0x09 => "hangingUp",
        _ => return None,
    })
}

/// Decodes an advertisement for a host bridge and wraps the outcome in the
/// JSON document both bridges share:
///
/// * `{"ok":true,"addressVerified":true|false|null,"ad":{…}}`
/// * `{"ok":false,"error":"…"}`
///
/// The encrypted battery block is only decrypted when `irk` resolves `rpa`;
/// decrypting with a key that does not belong to the advertiser would yield
/// plausible-looking garbage.
pub fn analyze(adv: Option<&[u8]>, enc_key: Option<&[u8]>, irk: Option<&[u8]>, rpa: Option<&[u8]>) -> Vec<u8> {
    let error = |msg: String| Json::object().boolean("ok", false).str("error", &msg).finish().into_bytes();
    let Some(adv) = adv else {
        return error("advertisement is null".into());
    };
    let verified = match (irk, rpa) {
        (Some(irk), Some(rpa)) if irk.len() == 16 && rpa.len() == 6 => {
            Some(crate::aes::rpa_matches(rpa.try_into().unwrap(), irk.try_into().unwrap()))
        }
        _ => None,
    };
    let key = if verified == Some(true) { enc_key } else { None };
    match ProximityAd::parse(adv, key) {
        Ok(ad) => Json::object()
            .boolean("ok", true)
            .opt_bool("addressVerified", verified)
            .raw("ad", &ad.to_json())
            .finish()
            .into_bytes(),
        Err(DecodeError::Truncated { needed, available }) => {
            error(format!("advertisement too short: needed {needed} bytes, only {available} available"))
        }
        Err(DecodeError::Invalid(what)) => error(what.to_string()),
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    /// Builds a 27-byte advertisement with the given unencrypted fields and an
    /// encrypted block derived from `plain`.
    fn build(model_id: u16, status: u8, pods: u8, flags_case: u8, lid: u8, key: &[u8; 16], plain: [u8; 16]) -> Vec<u8> {
        let mut data = vec![MESSAGE_TYPE, MESSAGE_LENGTH, 1];
        data.extend_from_slice(&model_id.to_be_bytes());
        data.extend_from_slice(&[status, pods, flags_case, lid, 0x00, 0x05]);
        let mut block = plain;
        Aes::new(key).unwrap().encrypt_block(&mut block);
        data.extend_from_slice(&block);
        assert_eq!(data.len(), FULL_LEN);
        data
    }

    #[test]
    fn decrypts_fine_battery_levels() {
        let key = [0x42u8; 16];
        // primary is left, not flipped: left at index 1, right at 2, case at 3.
        let plain = {
            let mut p = [0u8; 16];
            p[1] = 0x80 | 78; // left 78 %, charging
            p[2] = 0x80 | 64; // right 64 %, charging
            p[3] = 0x80 | 41; // case 41 %, charging
            p
        };
        let data = build(0x2420, 0x20, 0x9A, 0x7A, 0x0F, &key, plain);
        let ad = ProximityAd::parse(&data, Some(&key)).unwrap();
        assert!(ad.precise);
        assert!(ad.paired);
        assert!(!ad.lid_open);
        assert_eq!(ad.model_id, 0x2420);
        assert_eq!(ad.color_name(), Some("white"));
        assert_eq!(ad.connection_state_name(), Some("music"));
        assert_eq!(ad.left, Some(BatteryLevel { level: 78, charging: true }));
        assert_eq!(ad.right, Some(BatteryLevel { level: 64, charging: true }));
        assert_eq!(ad.case, Some(BatteryLevel { level: 41, charging: true }));
    }

    #[test]
    fn flipped_primary_swaps_left_and_right() {
        let key = [0x07u8; 16];
        // Right is primary (bit 5 clear) → flipped: left at index 2, right at 1.
        let mut plain = [0u8; 16];
        plain[1] = 55;
        plain[2] = 66;
        plain[3] = 100;
        let data = build(0x1420, 0x02, 0x00, 0x00, 0x0F, &key, plain);
        let ad = ProximityAd::parse(&data, Some(&key)).unwrap();
        assert_eq!(ad.left, Some(BatteryLevel { level: 66, charging: false }));
        assert_eq!(ad.right, Some(BatteryLevel { level: 55, charging: false }));
        assert_eq!(ad.case, Some(BatteryLevel { level: 100, charging: false }));
        assert!(ad.left_in_ear);
        assert!(!ad.right_in_ear);
    }

    #[test]
    fn case_placeholder_is_unknown() {
        let key = [0u8; 16];
        for raw in [0xFFu8, 0x80 | 127] {
            let mut plain = [0u8; 16];
            plain[3] = raw;
            let data = build(0x0E20, 0x00, 0x00, 0x00, 0x00, &key, plain);
            let ad = ProximityAd::parse(&data, Some(&key)).unwrap();
            assert_eq!(ad.case, None, "raw case byte {raw:#x}");
        }
    }

    #[test]
    fn coarse_levels_without_key() {
        let data = build(0x1320, 0x20 | 0x08, 0x9C, 0x4A, 0x00, &[9u8; 16], [0u8; 16]);
        let ad = ProximityAd::parse(&data, None).unwrap();
        assert!(!ad.precise);
        assert!(ad.lid_open);
        assert_eq!(ad.left, Some(BatteryLevel { level: 100, charging: false })); // low nibble 0xC → 100
        assert_eq!(ad.right, Some(BatteryLevel { level: 90, charging: false })); // high nibble 9 → 90
        assert_eq!(ad.case, Some(BatteryLevel { level: 100, charging: true })); // low nibble 0xA → 100, flag bit 2
        assert!(ad.left_in_ear);
        assert!(!ad.right_in_ear);

        // Unknown nibble (0xF) yields no reading; short packets are fine to
        // read without a key but never produce fine levels.
        let data = build(0x0F20, 0x00, 0xFF, 0xFF, 0x00, &[9u8; 16], [0u8; 16]);
        let ad = ProximityAd::parse(&data[..MIN_LEN], None).unwrap();
        assert!(!ad.precise);
        assert_eq!((ad.left, ad.right, ad.case), (None, None, None));
    }

    #[test]
    fn rejects_wrong_type_length_and_key() {
        let key = [1u8; 16];
        let data = build(0x2420, 0x00, 0x00, 0x00, 0x00, &key, [0u8; 16]);
        assert_eq!(ProximityAd::parse(&data[..5], None), Err(DecodeError::Truncated { needed: MIN_LEN, available: 5 }));
        let mut wrong = data.clone();
        wrong[0] = 0x10;
        assert_eq!(ProximityAd::parse(&wrong, None), Err(DecodeError::Invalid("not a proximity message")));
        assert_eq!(ProximityAd::parse(&data, Some(&[1u8; 10])), Err(DecodeError::Invalid("proximity key must be 16, 24 or 32 bytes")));
        // The wrong key decrypts to garbage without failing: callers must
        // only trust `precise` readings from an address resolved with the IRK.
        assert!(ProximityAd::parse(&data, Some(&[2u8; 16])).unwrap().precise);
    }

    #[test]
    fn analyze_document_checks_the_address_first() {
        let key = [0x11u8; 16];
        let irk: [u8; 16] = core::array::from_fn(|i| i as u8);
        let mut plain = [0u8; 16];
        plain[1] = 0x80 | 78;
        crate::aes::Aes::new(&key).unwrap().encrypt_block(&mut plain);
        let mut adv = vec![0x07, 0x19, 1, 0x24, 0x20, 0x20, 0x00, 0x00, 0x0F, 0x00, 0x05];
        adv.extend_from_slice(&plain);

        let json = |doc: Vec<u8>| String::from_utf8(doc).unwrap();
        // No address to check: nothing is verified, the key stays unused.
        let text = json(analyze(Some(&adv), Some(&key), None, None));
        assert!(text.starts_with(r#"{"ok":true,"addressVerified":null,"ad":"#), "{text}");
        assert!(text.contains(r#""precise":false"#), "{text}");

        // Resolving address: exact level from the encrypted block.
        let prand_le = [0x35u8, 0x12, 0x7A];
        let hash_le = crate::aes::ah(&irk, &prand_le);
        let rpa = [prand_le[2], prand_le[1], prand_le[0], hash_le[2], hash_le[1], hash_le[0]];
        let text = json(analyze(Some(&adv), Some(&key), Some(&irk), Some(&rpa)));
        assert!(text.contains(r#""addressVerified":true"#), "{text}");
        assert!(text.contains(r#""left":{"level":78,"charging":true}"#), "{text}");

        // Somebody else's address: key ignored.
        let foreign = [0xAAu8, 0xBB, 0xCC, 0xDD, 0xEE, 0xFF];
        let text = json(analyze(Some(&adv), Some(&key), Some(&irk), Some(&foreign)));
        assert!(text.contains(r#""addressVerified":false"#), "{text}");
        assert!(text.contains(r#""precise":false"#), "{text}");

        assert_eq!(json(analyze(None, None, None, None)), r#"{"ok":false,"error":"advertisement is null"}"#);
        assert!(json(analyze(Some(&[0x07, 0x19]), None, None, None)).contains("advertisement too short"));
        assert!(json(analyze(Some(&[0x10; 27]), None, None, None)).contains("not a proximity message"));
    }

    #[test]
    fn json_document() {
        let key = [3u8; 16];
        let mut plain = [0u8; 16];
        plain[1] = 50;
        plain[3] = 0xFF;
        let ad = ProximityAd::parse(&build(0x2420, 0x20, 0x00, 0x00, 0x00, &key, plain), Some(&key)).unwrap();
        let json = ad.to_json();
        assert!(json.starts_with(r#"{"paired":true,"modelId":9248,"model":{"kind":"airpodspro2usbc","name":"AirPods Pro (2nd generation) with MagSafe Charging Case (USB-C)"},"lidOpen":true,"color":0,"colorName":"white","connectionState":5,"connectionStateName":"music","leftInEar":false,"rightInEar":false,"left":{"level":50,"charging":false},"right":{"level":0,"charging":false},"case":null,"precise":true}"#), "{json}");
        assert_eq!(color_name(0x0C), Some("yellow"));
        assert_eq!(color_name(0x7F), None);
        assert_eq!(connection_state_name(0x07), Some("ringing"));
        assert_eq!(connection_state_name(0x01), None);
    }
}
