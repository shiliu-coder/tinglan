//! AACP framing.
//!
//! Every packet on the control channel starts with a four-byte header —
//! a 16-bit frame type and a 16-bit service id, both little-endian — followed
//! by a type-specific body. Message frames carry one more 16-bit message type
//! before the message payload.
//!
//! ```text
//! +0      +2      +4
//! | type  | service | body ...
//!   00 00   04 00     01 00 02 00 00 00 00 00 00 00 00 00   <- Connect (the "handshake")
//!   04 00   04 00     09 00 0D 02 00 00 00                  <- Message: Control, ANC
//! ```

use crate::bytes::{DecodeError, Reader};
use crate::message::{self, Message};

/// L2CAP PSM that carries the control channel.
pub const PSM: u16 = 0x1001;
/// Service id seen on every AACP frame.
pub const SERVICE: u16 = 0x0004;
/// Protocol version announced in the Connect frame.
pub const VERSION_MAJOR: u16 = 1;
pub const VERSION_MINOR: u16 = 2;

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
pub enum FrameKind {
    Connect,
    ConnectResponse,
    Disconnect,
    DisconnectResponse,
    Message,
}

impl FrameKind {
    pub fn from_u16(v: u16) -> Option<Self> {
        Some(match v {
            0x0000 => FrameKind::Connect,
            0x0001 => FrameKind::ConnectResponse,
            0x0002 => FrameKind::Disconnect,
            0x0003 => FrameKind::DisconnectResponse,
            0x0004 => FrameKind::Message,
            _ => return None,
        })
    }

    pub fn as_u16(self) -> u16 {
        match self {
            FrameKind::Connect => 0x0000,
            FrameKind::ConnectResponse => 0x0001,
            FrameKind::Disconnect => 0x0002,
            FrameKind::DisconnectResponse => 0x0003,
            FrameKind::Message => 0x0004,
        }
    }

    pub fn name(self) -> &'static str {
        match self {
            FrameKind::Connect => "connect",
            FrameKind::ConnectResponse => "connectResponse",
            FrameKind::Disconnect => "disconnect",
            FrameKind::DisconnectResponse => "disconnectResponse",
            FrameKind::Message => "message",
        }
    }
}

/// One decoded frame.
#[derive(Debug, Clone, PartialEq)]
pub enum Frame {
    Connect {
        major: u16,
        minor: u16,
        features: u64,
    },
    ConnectResponse {
        status: u16,
        major: u16,
        minor: u16,
        features: u64,
    },
    Disconnect {
        status: u16,
    },
    DisconnectResponse {
        status: u16,
    },
    Message(Message),
    /// A frame type this crate does not interpret, kept verbatim.
    Unknown {
        kind: u16,
        service: u16,
        body: Vec<u8>,
    },
}

impl Frame {
    /// The Connect frame that must be sent before the earbuds answer
    /// anything else: protocol version 1.2, no extra feature flags.
    pub fn handshake() -> Frame {
        Frame::Connect { major: VERSION_MAJOR, minor: VERSION_MINOR, features: 0 }
    }

    /// Wraps a message in a Message frame.
    pub fn message(message: Message) -> Frame {
        Frame::Message(message)
    }

    /// Decodes exactly one frame from a packet. Callers that read from a
    /// byte stream should use [`Frame::decode_all`] instead.
    pub fn decode(sdu: &[u8]) -> Result<Frame, DecodeError> {
        let mut r = Reader::new(sdu);
        let kind = r.u16_le()?;
        let service = r.u16_le()?;
        let body = &sdu[4..];
        Ok(match FrameKind::from_u16(kind) {
            Some(FrameKind::Connect) => Frame::Connect { major: r.u16_le()?, minor: r.u16_le()?, features: r.u64_le()? },
            Some(FrameKind::ConnectResponse) => {
                Frame::ConnectResponse { status: r.u16_le()?, major: r.u16_le()?, minor: r.u16_le()?, features: r.u64_le()? }
            }
            Some(FrameKind::Disconnect) => Frame::Disconnect { status: r.u16_le()? },
            Some(FrameKind::DisconnectResponse) => Frame::DisconnectResponse { status: r.u16_le()? },
            Some(FrameKind::Message) => Frame::Message(Message::decode_body(body)?),
            None => Frame::Unknown { kind, service, body: body.to_vec() },
        })
    }

    /// Serializes the frame.
    pub fn encode(&self) -> Vec<u8> {
        let mut out = Vec::with_capacity(16);
        match self {
            Frame::Connect { major, minor, features } => {
                out.extend_from_slice(&FrameKind::Connect.as_u16().to_le_bytes());
                out.extend_from_slice(&SERVICE.to_le_bytes());
                out.extend_from_slice(&major.to_le_bytes());
                out.extend_from_slice(&minor.to_le_bytes());
                out.extend_from_slice(&features.to_le_bytes());
            }
            Frame::ConnectResponse { status, major, minor, features } => {
                out.extend_from_slice(&FrameKind::ConnectResponse.as_u16().to_le_bytes());
                out.extend_from_slice(&SERVICE.to_le_bytes());
                out.extend_from_slice(&status.to_le_bytes());
                out.extend_from_slice(&major.to_le_bytes());
                out.extend_from_slice(&minor.to_le_bytes());
                out.extend_from_slice(&features.to_le_bytes());
            }
            Frame::Disconnect { status } => {
                out.extend_from_slice(&FrameKind::Disconnect.as_u16().to_le_bytes());
                out.extend_from_slice(&SERVICE.to_le_bytes());
                out.extend_from_slice(&status.to_le_bytes());
            }
            Frame::DisconnectResponse { status } => {
                out.extend_from_slice(&FrameKind::DisconnectResponse.as_u16().to_le_bytes());
                out.extend_from_slice(&SERVICE.to_le_bytes());
                out.extend_from_slice(&status.to_le_bytes());
            }
            Frame::Message(message) => {
                out.extend_from_slice(&FrameKind::Message.as_u16().to_le_bytes());
                out.extend_from_slice(&SERVICE.to_le_bytes());
                out.extend_from_slice(&message.encode_body());
            }
            Frame::Unknown { kind, service, body } => {
                out.extend_from_slice(&kind.to_le_bytes());
                out.extend_from_slice(&service.to_le_bytes());
                out.extend_from_slice(body);
            }
        }
        out
    }

    /// Decodes as many frames as the buffer holds. Returns the frames plus
    /// the number of bytes they occupied; leftover bytes are an incomplete
    /// trailing frame.
    ///
    /// Most message types have a determinable length, so frames that arrive
    /// glued together are split correctly. Message types without a length
    /// (Information, head-tracking samples, unknown types) consume the rest.
    pub fn decode_all(buf: &[u8]) -> (Vec<Frame>, usize) {
        let mut frames = Vec::new();
        let mut pos = 0;
        while buf.len() - pos >= 4 {
            let slice = &buf[pos..];
            let total = match encoded_len(slice) {
                Some(n) => n,
                None => slice.len(),
            };
            if slice.len() < total {
                break;
            }
            match Frame::decode(&slice[..total]) {
                Ok(frame) => frames.push(frame),
                Err(_) => break,
            }
            pos += total;
        }
        (frames, pos)
    }
}

/// Total encoded length of the frame at the start of `buf`, when the message
/// type makes it determinable.
fn encoded_len(buf: &[u8]) -> Option<usize> {
    let kind = u16::from_le_bytes([buf[0], buf[1]]);
    Some(match FrameKind::from_u16(kind)? {
        FrameKind::Connect => 16,
        FrameKind::ConnectResponse => 18,
        FrameKind::Disconnect | FrameKind::DisconnectResponse => 6,
        FrameKind::Message => 4 + 2 + message::payload_len(u16::from_le_bytes([*buf.get(4)?, *buf.get(5)?]), buf.get(6..)?)?,
    })
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::bytes::{hex, parse_hex};
    use crate::control::{ControlCommand, ListeningMode, Setting};
    use crate::message::{self, BatteryComponent, BatteryStatus, Message};

    fn from_hex(s: &str) -> Vec<u8> {
        parse_hex(s).unwrap()
    }

    #[test]
    fn handshake_matches_documented_bytes() {
        let bytes = Frame::handshake().encode();
        assert_eq!(hex(&bytes), "00000400010002000000000000000000");
        assert_eq!(bytes, from_hex("00 00 04 00 01 00 02 00 00 00 00 00 00 00 00 00"));
        assert_eq!(Frame::decode(&bytes).unwrap(), Frame::handshake());
    }

    #[test]
    fn decodes_documented_examples() {
        // Battery: right 100% discharging, left 99% charging, case 17% discharging.
        let f = Frame::decode(&from_hex("04 00 04 00 04 00 03 02 01 64 02 01 04 01 63 01 01 08 01 11 02 01")).unwrap();
        match f {
            Frame::Message(Message::BatteryInfo(entries)) => {
                assert_eq!(entries.len(), 3);
                assert_eq!(entries[0].component, BatteryComponent::Right);
                assert_eq!((entries[0].level, entries[0].status), (100, BatteryStatus::Discharging));
                assert_eq!(entries[1].component, BatteryComponent::Left);
                assert_eq!((entries[1].level, entries[1].status), (99, BatteryStatus::Charging));
                assert_eq!(entries[2].component, BatteryComponent::Case);
                assert_eq!((entries[2].level, entries[2].status), (17, BatteryStatus::Discharging));
            }
            other => panic!("unexpected frame {other:?}"),
        }

        // Noise control: ANC.
        let f = Frame::decode(&from_hex("04 00 04 00 09 00 0D 02 00 00 00")).unwrap();
        assert_eq!(
            f,
            Frame::Message(Message::Control(Setting::ListeningMode(ListeningMode::NoiseCancellation).control_command()))
        );

        // Ear detection: primary out of ear, secondary in ear.
        let f = Frame::decode(&from_hex("04 00 04 00 06 00 01 00")).unwrap();
        assert_eq!(f, Frame::Message(Message::EarDetection { primary: message::BudLocation::OutOfEar, secondary: message::BudLocation::InEar }));
    }

    #[test]
    fn control_frame_roundtrip() {
        let setting = Setting::ConversationAwareness(crate::control::Toggle::On);
        let frame = Frame::Message(Message::Control(setting.control_command()));
        let bytes = frame.encode();
        assert_eq!(hex(&bytes), "0400040009002801000000");
        assert_eq!(Frame::decode(&bytes).unwrap(), frame);
        assert_eq!(ControlCommand::decode(&[0x28, 1, 0, 0, 0]).unwrap().value(), vec![1]);
    }

    #[test]
    fn splits_concatenated_frames() {
        let mut stream = from_hex("04 00 04 00 04 00 01 08 01 55 02 01"); // battery, single entry
        stream.extend(from_hex("04 00 04 00 09 00 0D 03 00 00 00")); // control: transparency
        stream.extend(from_hex("04 00 04 00 06 00 00 00")); // ear detection
        let (frames, used) = Frame::decode_all(&stream);
        assert_eq!(used, stream.len());
        assert_eq!(frames.len(), 3);
        assert!(matches!(frames[0], Frame::Message(Message::BatteryInfo(_))));
        assert!(matches!(frames[1], Frame::Message(Message::Control(_))));
        assert!(matches!(frames[2], Frame::Message(Message::EarDetection { .. })));
    }

    #[test]
    fn incomplete_trailing_frame_is_left_over() {
        let mut stream = from_hex("04 00 04 00 06 00 00 00");
        stream.extend_from_slice(&[0x04, 0x00, 0x04, 0x00, 0x09]); // cut mid-frame
        let (frames, used) = Frame::decode_all(&stream);
        assert_eq!(frames.len(), 1);
        assert_eq!(used, 8);
    }

    #[test]
    fn unknown_frame_kind_is_preserved() {
        let bytes = from_hex("07 00 04 00 AA BB");
        let f = Frame::decode(&bytes).unwrap();
        assert_eq!(f, Frame::Unknown { kind: 7, service: 4, body: vec![0xAA, 0xBB] });
        assert_eq!(f.encode(), bytes);
    }

    #[test]
    fn connect_response_roundtrip() {
        let f = Frame::ConnectResponse { status: 0, major: 1, minor: 2, features: 0xFF };
        let bytes = f.encode();
        assert_eq!(bytes.len(), 18);
        assert_eq!(Frame::decode(&bytes).unwrap(), f);
        let d = Frame::Disconnect { status: 0 };
        assert_eq!(d.encode().len(), 6);
        assert_eq!(Frame::decode(&d.encode()).unwrap(), d);
    }

    #[test]
    fn truncated_frames_are_rejected() {
        assert!(Frame::decode(&[0x00, 0x00, 0x04, 0x00, 0x01]).is_err());
        assert!(Frame::decode(&[0x04, 0x00, 0x04, 0x00, 0x04, 0x00, 0x02]).is_err());
        assert!(Frame::decode(&[0x04, 0x00]).is_err());
        assert!(Frame::decode(&[]).is_err());
    }

    #[test]
    fn frame_kind_metadata() {
        for kind in [FrameKind::Connect, FrameKind::ConnectResponse, FrameKind::Disconnect, FrameKind::DisconnectResponse, FrameKind::Message] {
            assert_eq!(FrameKind::from_u16(kind.as_u16()), Some(kind));
            assert!(!kind.name().is_empty());
        }
        assert_eq!(FrameKind::from_u16(5), None);
    }
}
