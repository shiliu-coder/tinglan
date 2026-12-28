//! AES block cipher (FIPS-197) with key sizes of 128/192/256 bits.
//!
//! Only single-block operation is exposed. Both users in this crate — the
//! Bluetooth `ah` address-hash function and the proximity-advertisement
//! payload — operate on exactly one 16-byte block.

use std::fmt;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum KeyError {
    /// AES accepts 16, 24 or 32 byte keys.
    BadLength(usize),
}

impl fmt::Display for KeyError {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        match self {
            KeyError::BadLength(n) => write!(f, "AES key must be 16, 24 or 32 bytes, got {n}"),
        }
    }
}

impl std::error::Error for KeyError {}

/// Multiplication in GF(2^8) modulo x^8 + x^4 + x^3 + x + 1 (0x11B).
const fn gf_mul(mut a: u8, mut b: u8) -> u8 {
    let mut p = 0u8;
    while b != 0 {
        if b & 1 != 0 {
            p ^= a;
        }
        let overflow = a & 0x80;
        a <<= 1;
        if overflow != 0 {
            a ^= 0x1B;
        }
        b >>= 1;
    }
    p
}

const fn rotl8(x: u8, n: u32) -> u8 {
    (x << n) | (x >> (8 - n))
}

/// Derives the S-box and its inverse at compile time, which rules out typos
/// that a hand-typed 256-entry table would invite.
const fn build_tables() -> ([u8; 256], [u8; 256]) {
    // Discrete log over GF(2^8) with generator 0x03.
    let mut exp = [0u8; 255];
    let mut log = [0u8; 256];
    let mut x: u8 = 1;
    let mut i = 0;
    while i < 255 {
        exp[i] = x;
        log[x as usize] = i as u8;
        x = gf_mul(x, 3);
        i += 1;
    }

    // S-box: multiplicative inverse followed by the affine transform.
    let mut sbox = [0u8; 256];
    let mut inv_sbox = [0u8; 256];
    let mut v = 0;
    while v < 256 {
        let inv: u8 = if v == 0 { 0 } else { exp[(255 - log[v] as usize) % 255] };
        let s = inv ^ rotl8(inv, 1) ^ rotl8(inv, 2) ^ rotl8(inv, 3) ^ rotl8(inv, 4) ^ 0x63;
        sbox[v] = s;
        inv_sbox[s as usize] = v as u8;
        v += 1;
    }
    (sbox, inv_sbox)
}

const TABLES: ([u8; 256], [u8; 256]) = build_tables();
const SBOX: [u8; 256] = TABLES.0;
const INV_SBOX: [u8; 256] = TABLES.1;
const RCON: [u8; 10] = [0x01, 0x02, 0x04, 0x08, 0x10, 0x20, 0x40, 0x80, 0x1B, 0x36];

/// An expanded AES key.
#[derive(Clone)]
pub struct Aes {
    round_keys: [[u8; 16]; 15],
    rounds: usize,
}

impl fmt::Debug for Aes {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        // Key material must not leak into logs.
        write!(f, "Aes({} rounds)", self.rounds)
    }
}

impl Aes {
    /// Expands a 16, 24 or 32 byte key.
    pub fn new(key: &[u8]) -> Result<Aes, KeyError> {
        let nk = match key.len() {
            16 => 4,
            24 => 6,
            32 => 8,
            n => return Err(KeyError::BadLength(n)),
        };
        let rounds = nk + 6;
        let words = 4 * (rounds + 1);

        let mut w = [[0u8; 4]; 60];
        for i in 0..nk {
            w[i] = [key[4 * i], key[4 * i + 1], key[4 * i + 2], key[4 * i + 3]];
        }
        for i in nk..words {
            let mut t = w[i - 1];
            if i % nk == 0 {
                t = [
                    SBOX[t[1] as usize] ^ RCON[i / nk - 1],
                    SBOX[t[2] as usize],
                    SBOX[t[3] as usize],
                    SBOX[t[0] as usize],
                ];
            } else if nk > 6 && i % nk == 4 {
                t = t.map(|b| SBOX[b as usize]);
            }
            for j in 0..4 {
                w[i][j] = w[i - nk][j] ^ t[j];
            }
        }

        let mut round_keys = [[0u8; 16]; 15];
        for r in 0..=rounds {
            for c in 0..4 {
                for j in 0..4 {
                    round_keys[r][4 * c + j] = w[4 * r + c][j];
                }
            }
        }
        Ok(Aes { round_keys, rounds })
    }

    /// Encrypts one 16-byte block in place.
    pub fn encrypt_block(&self, block: &mut [u8; 16]) {
        let mut s = *block;
        add_round_key(&mut s, &self.round_keys[0]);
        for round in 1..=self.rounds {
            sub_bytes(&mut s, &SBOX);
            shift_rows(&mut s, false);
            if round != self.rounds {
                mix_columns(&mut s, false);
            }
            add_round_key(&mut s, &self.round_keys[round]);
        }
        *block = s;
    }

    /// Decrypts one 16-byte block in place.
    pub fn decrypt_block(&self, block: &mut [u8; 16]) {
        let mut s = *block;
        add_round_key(&mut s, &self.round_keys[self.rounds]);
        for round in (1..self.rounds).rev() {
            shift_rows(&mut s, true);
            sub_bytes(&mut s, &INV_SBOX);
            add_round_key(&mut s, &self.round_keys[round]);
            mix_columns(&mut s, true);
        }
        shift_rows(&mut s, true);
        sub_bytes(&mut s, &INV_SBOX);
        add_round_key(&mut s, &self.round_keys[0]);
        *block = s;
    }
}

fn add_round_key(s: &mut [u8; 16], rk: &[u8; 16]) {
    for (b, k) in s.iter_mut().zip(rk) {
        *b ^= *k;
    }
}

fn sub_bytes(s: &mut [u8; 16], table: &[u8; 256]) {
    for b in s.iter_mut() {
        *b = table[*b as usize];
    }
}

/// Row `r` sits at indices `r, r+4, r+8, r+12` and rotates left by `r`
/// (right by `r` for the inverse).
fn shift_rows(s: &mut [u8; 16], inverse: bool) {
    let t = *s;
    for r in 1..4 {
        for c in 0..4 {
            s[r + 4 * c] = if inverse { t[r + 4 * ((c + 4 - r) % 4)] } else { t[r + 4 * ((c + r) % 4)] };
        }
    }
}

/// x · n in GF(2^8) for the few coefficients MixColumns needs.
fn gmul(x: u8, n: u8) -> u8 {
    let x2 = (x << 1) ^ (((x >> 7) & 1) * 0x1B);
    let x4 = (x2 << 1) ^ (((x2 >> 7) & 1) * 0x1B);
    let x8 = (x4 << 1) ^ (((x4 >> 7) & 1) * 0x1B);
    match n {
        1 => x,
        2 => x2,
        3 => x2 ^ x,
        9 => x8 ^ x,
        11 => x8 ^ x2 ^ x,
        13 => x8 ^ x4 ^ x,
        14 => x8 ^ x4 ^ x2,
        _ => unreachable!("unsupported GF coefficient"),
    }
}

fn mix_columns(s: &mut [u8; 16], inverse: bool) {
    // Forward matrix rows: [2 3 1 1], inverse: [14 11 13 9]; the other rows
    // are cyclic rotations of the first.
    let m: [[u8; 4]; 4] = if inverse {
        [[14, 11, 13, 9], [9, 14, 11, 13], [13, 9, 14, 11], [11, 13, 9, 14]]
    } else {
        [[2, 3, 1, 1], [1, 2, 3, 1], [1, 1, 2, 3], [3, 1, 1, 2]]
    };
    for c in 0..4 {
        let i = 4 * c;
        let a = [s[i], s[i + 1], s[i + 2], s[i + 3]];
        for r in 0..4 {
            s[i + r] = gmul(a[0], m[r][0]) ^ gmul(a[1], m[r][1]) ^ gmul(a[2], m[r][2]) ^ gmul(a[3], m[r][3]);
        }
    }
}

/// Bluetooth `ah`: the 24-bit hash used to resolve random private addresses.
///
/// `irk` is the key exactly as announced by the accessory (most-significant
/// byte first) and `prand_le` is the 24-bit random part of the address in
/// least-significant-byte-first order, as the Core Specification defines it.
/// The returned hash is likewise least-significant byte first.
pub fn ah(irk: &[u8; 16], prand_le: &[u8; 3]) -> [u8; 3] {
    // AES consumes the key and block most-significant byte first, so both the
    // little-endian key and the zero-padded random part are byte-reversed.
    let mut key = *irk;
    key.reverse();
    let mut block = [0u8; 16];
    block[..3].copy_from_slice(prand_le);
    block.reverse();

    let aes = Aes::new(&key).expect("irk is 16 bytes");
    aes.encrypt_block(&mut block);

    block.reverse();
    [block[0], block[1], block[2]]
}

/// Whether `addr` (most-significant byte first) is a resolvable private
/// address generated from `irk`.
pub fn rpa_matches(addr: &[u8; 6], irk: &[u8; 16]) -> bool {
    let hash_le = [addr[5], addr[4], addr[3]];
    let prand_le = [addr[2], addr[1], addr[0]];
    ah(irk, &prand_le) == hash_le
}

#[cfg(test)]
mod tests {
    use super::*;

    fn block(bytes: &[u8]) -> [u8; 16] {
        let mut b = [0u8; 16];
        b.copy_from_slice(bytes);
        b
    }

    // FIPS-197 Appendix C known answers.
    #[test]
    fn fips_197_known_answers() {
        let pt = block(&[0x00, 0x11, 0x22, 0x33, 0x44, 0x55, 0x66, 0x77, 0x88, 0x99, 0xaa, 0xbb, 0xcc, 0xdd, 0xee, 0xff]);
        let key128: Vec<u8> = (0u8..16).collect();
        let key192: Vec<u8> = (0u8..24).collect();
        let key256: Vec<u8> = (0u8..32).collect();

        let cases: [(Vec<u8>, [u8; 16]); 3] = [
            (key128, block(&[0x69, 0xc4, 0xe0, 0xd8, 0x6a, 0x7b, 0x04, 0x30, 0xd8, 0xcd, 0xb7, 0x80, 0x70, 0xb4, 0xc5, 0x5a])),
            (key192, block(&[0xdd, 0xa9, 0x7c, 0xa4, 0x86, 0x4c, 0xdf, 0xe0, 0x6e, 0xaf, 0x70, 0xa0, 0xec, 0x0d, 0x71, 0x91])),
            (key256, block(&[0x8e, 0xa2, 0xb7, 0xca, 0x51, 0x67, 0x45, 0xbf, 0xea, 0xfc, 0x49, 0x90, 0x4b, 0x49, 0x60, 0x89])),
        ];

        for (key, ct) in cases {
            let aes = Aes::new(&key).unwrap();
            let mut b = pt;
            aes.encrypt_block(&mut b);
            assert_eq!(b, ct, "encrypt with {}-byte key", key.len());

            let mut d = ct;
            aes.decrypt_block(&mut d);
            assert_eq!(d, pt, "decrypt with {}-byte key", key.len());
        }
    }

    #[test]
    fn key_lengths() {
        assert!(matches!(Aes::new(&[0u8; 15]), Err(KeyError::BadLength(15))));
        assert!(matches!(Aes::new(&[0u8; 17]), Err(KeyError::BadLength(17))));
        assert!(Aes::new(&[0u8; 16]).is_ok());
        assert!(Aes::new(&[0u8; 24]).is_ok());
        assert!(Aes::new(&[0u8; 32]).is_ok());
        assert_eq!(KeyError::BadLength(3).to_string(), "AES key must be 16, 24 or 32 bytes, got 3");
    }

    #[test]
    fn roundtrip_random_blocks() {
        let mut seed = 0x1234_5678u32;
        let mut next = move || {
            seed ^= seed << 13;
            seed ^= seed >> 17;
            seed ^= seed << 5;
            seed
        };
        for key_len in [16usize, 24, 32] {
            let key: Vec<u8> = (0..key_len).map(|_| next() as u8).collect();
            let aes = Aes::new(&key).unwrap();
            for _ in 0..64 {
                let mut b = [0u8; 16];
                for byte in b.iter_mut() {
                    *byte = next() as u8;
                }
                let original = b;
                aes.encrypt_block(&mut b);
                assert_ne!(b, original);
                aes.decrypt_block(&mut b);
                assert_eq!(b, original);
            }
        }
    }

    #[test]
    fn ah_follows_byte_order_convention() {
        // Computed step by step from the same primitives, mirroring how the
        // Bluetooth stack does it: reverse key and padded input, encrypt,
        // reverse output, keep the first three bytes.
        let irk: [u8; 16] = core::array::from_fn(|i| 15 - i as u8);
        let prand_le = [0xCC, 0xBB, 0xAA];

        let mut expected_block = [0u8; 16];
        expected_block[..3].copy_from_slice(&prand_le);
        expected_block.reverse();
        Aes::new(&(0u8..16).collect::<Vec<u8>>()).unwrap().encrypt_block(&mut expected_block);
        expected_block.reverse();

        assert_eq!(ah(&irk, &prand_le), [expected_block[0], expected_block[1], expected_block[2]]);
    }

    #[test]
    fn rpa_resolution() {
        let irk = [0x7Bu8, 0x01, 0x52, 0x33, 0x11, 0x44, 0x9C, 0xD8, 0xA3, 0x5F, 0x21, 0x6E, 0x0B, 0x77, 0x2A, 0x90];
        let prand_le = [0x35, 0x12, 0x7A];
        let hash_le = ah(&irk, &prand_le);
        // MSB-first address = prand (big-endian) followed by hash (big-endian).
        let addr = [prand_le[2], prand_le[1], prand_le[0], hash_le[2], hash_le[1], hash_le[0]];
        assert!(rpa_matches(&addr, &irk));

        let other_irk = [0u8; 16];
        assert!(!rpa_matches(&addr, &other_irk));

        let mut tampered = addr;
        tampered[5] ^= 0x01;
        assert!(!rpa_matches(&tampered, &irk));
    }

    #[test]
    fn debug_hides_key_material() {
        let aes = Aes::new(&[0xABu8; 16]).unwrap();
        let rendered = format!("{aes:?}");
        assert_eq!(rendered, "Aes(10 rounds)");
        assert!(!rendered.contains("AB"));
    }
}
