//! Small byte-level helpers shared by the protocol modules.

use std::fmt;

/// Error returned when a buffer does not contain the structure it should.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum DecodeError {
    /// The buffer ends before the structure is complete.
    Truncated { needed: usize, available: usize },
    /// The structure is complete but carries a nonsensical value.
    Invalid(&'static str),
}

impl fmt::Display for DecodeError {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        match self {
            DecodeError::Truncated { needed, available } => {
                write!(f, "truncated: needed {needed} bytes, only {available} available")
            }
            DecodeError::Invalid(what) => write!(f, "invalid data: {what}"),
        }
    }
}

impl std::error::Error for DecodeError {}

/// Cursor over a byte slice with little-endian readers.
#[derive(Clone, Copy)]
pub struct Reader<'a> {
    data: &'a [u8],
    pos: usize,
}

impl<'a> Reader<'a> {
    pub fn new(data: &'a [u8]) -> Self {
        Reader { data, pos: 0 }
    }

    /// Number of bytes consumed so far.
    pub fn position(&self) -> usize {
        self.pos
    }

    pub fn remaining(&self) -> usize {
        self.data.len() - self.pos
    }

    pub fn is_empty(&self) -> bool {
        self.remaining() == 0
    }

    pub fn peek(&self) -> Option<u8> {
        self.data.get(self.pos).copied()
    }

    /// Consumes and returns everything that is left.
    pub fn rest(&mut self) -> &'a [u8] {
        let s = &self.data[self.pos..];
        self.pos = self.data.len();
        s
    }

    pub fn take(&mut self, n: usize) -> Result<&'a [u8], DecodeError> {
        if self.remaining() < n {
            return Err(DecodeError::Truncated { needed: self.pos + n, available: self.data.len() });
        }
        let s = &self.data[self.pos..self.pos + n];
        self.pos += n;
        Ok(s)
    }

    pub fn array<const N: usize>(&mut self) -> Result<[u8; N], DecodeError> {
        let mut out = [0u8; N];
        out.copy_from_slice(self.take(N)?);
        Ok(out)
    }

    pub fn u8(&mut self) -> Result<u8, DecodeError> {
        Ok(self.take(1)?[0])
    }

    pub fn u16_le(&mut self) -> Result<u16, DecodeError> {
        let b = self.take(2)?;
        Ok(u16::from_le_bytes([b[0], b[1]]))
    }

    pub fn u16_be(&mut self) -> Result<u16, DecodeError> {
        let b = self.take(2)?;
        Ok(u16::from_be_bytes([b[0], b[1]]))
    }

    pub fn i16_le(&mut self) -> Result<i16, DecodeError> {
        Ok(self.u16_le()? as i16)
    }

    pub fn u32_le(&mut self) -> Result<u32, DecodeError> {
        Ok(u32::from_le_bytes(self.array::<4>()?))
    }

    pub fn u64_le(&mut self) -> Result<u64, DecodeError> {
        Ok(u64::from_le_bytes(self.array::<8>()?))
    }

    pub fn f32_le(&mut self) -> Result<f32, DecodeError> {
        Ok(f32::from_bits(self.u32_le()?))
    }
}

/// Uppercase hex without separators, e.g. `04000400`.
pub fn hex(bytes: &[u8]) -> String {
    bytes.iter().map(|b| format!("{b:02X}")).collect()
}

/// Uppercase hex separated by single spaces, e.g. `04 00 04 00`.
pub fn hex_spaced(bytes: &[u8]) -> String {
    bytes.iter().map(|b| format!("{b:02X}")).collect::<Vec<_>>().join(" ")
}

/// Parses hex with or without separators (`:` or whitespace).
pub fn parse_hex(s: &str) -> Option<Vec<u8>> {
    let mut out = Vec::new();
    let mut high: Option<u8> = None;
    for c in s.chars() {
        if c.is_whitespace() || c == ':' || c == '-' {
            continue;
        }
        let digit = c.to_digit(16)? as u8;
        match high.take() {
            None => high = Some(digit),
            Some(h) => out.push((h << 4) | digit),
        }
    }
    if high.is_some() {
        return None;
    }
    Some(out)
}

/// Formats a MAC address that is stored most-significant-byte first.
pub fn mac_to_string(mac: &[u8; 6]) -> String {
    mac.iter().map(|b| format!("{b:02X}")).collect::<Vec<_>>().join(":")
}

/// Parses `AA:BB:CC:DD:EE:FF` into most-significant-byte-first bytes.
pub fn mac_from_str(s: &str) -> Option<[u8; 6]> {
    let v = parse_hex(s)?;
    if v.len() != 6 {
        return None;
    }
    let mut mac = [0u8; 6];
    mac.copy_from_slice(&v);
    Some(mac)
}

/// Reverses a MAC so that it is stored most-significant-byte first. Several
/// AACP messages carry the address least-significant-byte first.
pub fn mac_msb_from_lsb(lsb_first: &[u8]) -> [u8; 6] {
    let mut mac = [0u8; 6];
    for (i, slot) in mac.iter_mut().enumerate() {
        *slot = lsb_first.get(5 - i).copied().unwrap_or(0);
    }
    mac
}

const B64_ALPHABET: &[u8; 64] =
    b"ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";

/// Standard base64 with padding.
pub fn base64_encode(data: &[u8]) -> String {
    let mut out = String::with_capacity(data.len().div_ceil(3) * 4);
    for chunk in data.chunks(3) {
        let n = ((chunk[0] as u32) << 16)
            | ((chunk.get(1).copied().unwrap_or(0) as u32) << 8)
            | chunk.get(2).copied().unwrap_or(0) as u32;
        out.push(B64_ALPHABET[(n >> 18) as usize & 63] as char);
        out.push(B64_ALPHABET[(n >> 12) as usize & 63] as char);
        out.push(if chunk.len() > 1 { B64_ALPHABET[(n >> 6) as usize & 63] as char } else { '=' });
        out.push(if chunk.len() > 2 { B64_ALPHABET[n as usize & 63] as char } else { '=' });
    }
    out
}

/// Standard base64 decoder; ignores padding and line breaks. Returns `None`
/// on any character outside the alphabet.
pub fn base64_decode(s: &str) -> Option<Vec<u8>> {
    let mut acc: u32 = 0;
    let mut bits: u32 = 0;
    let mut out = Vec::new();
    for c in s.bytes() {
        if c == b'=' || c == b'\n' || c == b'\r' {
            continue;
        }
        let v = match c {
            b'A'..=b'Z' => c - b'A',
            b'a'..=b'z' => c - b'a' + 26,
            b'0'..=b'9' => c - b'0' + 52,
            b'+' => 62,
            b'/' => 63,
            _ => return None,
        } as u32;
        acc = (acc << 6) | v;
        bits += 6;
        if bits >= 8 {
            bits -= 8;
            out.push((acc >> bits) as u8);
        }
    }
    Some(out)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn base64_known_answers() {
        assert_eq!(base64_encode(b""), "");
        assert_eq!(base64_encode(b"f"), "Zg==");
        assert_eq!(base64_encode(b"fo"), "Zm8=");
        assert_eq!(base64_encode(b"foobar"), "Zm9vYmFy");
        assert_eq!(base64_decode("Zm9vYmFy").unwrap(), b"foobar");
        assert_eq!(base64_decode("Zg==").unwrap(), b"f");
        assert_eq!(base64_decode("Zm8=").unwrap(), b"fo");
        assert!(base64_decode("Zm9v*mFy").is_none());
    }

    #[test]
    fn base64_roundtrip() {
        for n in 0..40usize {
            let data: Vec<u8> = (0..n).map(|i| (i * 37 % 256) as u8).collect();
            assert_eq!(base64_decode(&base64_encode(&data)).unwrap(), data);
        }
    }

    #[test]
    fn hex_helpers() {
        assert_eq!(hex(&[0x04, 0x00, 0x04, 0x00]), "04000400");
        assert_eq!(hex_spaced(&[0x04, 0x00, 0x04, 0x00]), "04 00 04 00");
        assert_eq!(parse_hex("04 00:04-00").unwrap(), vec![4, 0, 4, 0]);
        assert!(parse_hex("04 00 0").is_none());
        assert!(parse_hex("04 0g").is_none());
        assert_eq!(mac_from_str("AA:bb:0C:DD:EE:FF").unwrap(), [0xAA, 0xBB, 0x0C, 0xDD, 0xEE, 0xFF]);
        assert_eq!(mac_to_string(&[0xAA, 0xBB, 0x0C, 0xDD, 0xEE, 0xFF]), "AA:BB:0C:DD:EE:FF");
        assert_eq!(mac_msb_from_lsb(&[1, 2, 3, 4, 5, 6]), [6, 5, 4, 3, 2, 1]);
    }

    #[test]
    fn reader_reports_truncation() {
        let mut r = Reader::new(&[0x01, 0x02]);
        assert_eq!(r.u16_le(), Ok(0x0201));
        assert_eq!(r.u8(), Err(DecodeError::Truncated { needed: 3, available: 2 }));
        assert_eq!(DecodeError::Invalid("x").to_string(), "invalid data: x");
    }
}
