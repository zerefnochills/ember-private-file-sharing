//! Several files in one drop.
//!
//! Follows `docs/protocol-spec.md` section 4.4. The content of such a drop is an ordinary ZIP
//! archive without compression, encrypted exactly like any other file. A client that knows
//! nothing about this simply receives a `.zip` that every system can open.
//!
//! Ember writes one exact form of ZIP and, when reading, accepts only that form: it reads the
//! directory at the end, writes the archive's structure again from it, and compares every byte.
//! So there is nothing to interpret: no paths, compression, hidden entries, or disagreement
//! between the two places where a ZIP describes a file.

use std::io::{Read, Seek, SeekFrom};

use crate::error::EmberError;
use ember_protocol::MAX_CONTENT_BYTES;

/// Layout version, stored in the drop's metadata.
pub const BUNDLE_VERSION: u32 = 1;

/// The most files Ember puts into one drop.
pub const MAX_BUNDLE_FILES: usize = 20;

/// The most files Ember accepts, so that the sending limit can grow without a new format.
pub const MAX_BUNDLE_FILES_ACCEPTED: usize = 1_000;

const MAX_NAME_BYTES: usize = 255;
const LOCAL_SIGNATURE: u32 = 0x0403_4b50;
const CENTRAL_SIGNATURE: u32 = 0x0201_4b50;
const END_SIGNATURE: u32 = 0x0605_4b50;
const LOCAL_LEN: u64 = 30;
const CENTRAL_LEN: usize = 46;
const END_LEN: usize = 22;
/// Version 1.0, which is all that uncompressed files need.
const ZIP_VERSION: u16 = 10;
/// Names are UTF-8.
const FLAG_UTF8: u16 = 1 << 11;
/// 1 January 1980. When a file was last changed is nobody's business.
const ZIP_DATE: u16 = (1 << 5) | 1;

/// One file of a bundle.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct BundleEntry {
    /// A plain file name, never a path.
    pub name: String,
    /// Length in bytes.
    pub size: u64,
    /// CRC-32 as ZIP defines it. Integrity comes from the encryption, not from this.
    pub crc32: u32,
}

/// Everything around the files. The content of the drop is `headers[0]`, file 0, `headers[1]`,
/// file 1 and so on, then `trailer`.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct BundlePlan {
    /// The bytes that go before each file.
    pub headers: Vec<Vec<u8>>,
    /// The bytes after the last file.
    pub trailer: Vec<u8>,
    /// Length of the whole content.
    pub total_len: u64,
}

/// A file found in a bundle, and where its bytes start.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct BundleItem {
    /// Name, size and checksum.
    pub entry: BundleEntry,
    /// Offset of the first byte of the file.
    pub offset: u64,
}

fn invalid(reason: impl Into<String>) -> EmberError {
    EmberError::InvalidMetadata(reason.into())
}

fn is_plain_name(name: &str) -> bool {
    !name.trim().is_empty()
        && name.len() <= MAX_NAME_BYTES
        && name != "."
        && name != ".."
        && !name
            .chars()
            .any(|c| c.is_control() || matches!(c, '/' | '\\'))
}

/// Lays out a bundle. `entries` keep their order.
pub fn plan_bundle(entries: &[BundleEntry]) -> Result<BundlePlan, EmberError> {
    if entries.is_empty() || entries.len() > MAX_BUNDLE_FILES_ACCEPTED {
        return Err(invalid(format!(
            "A bundle cannot hold {} files",
            entries.len()
        )));
    }
    let mut seen = std::collections::HashSet::new();
    let mut headers = Vec::with_capacity(entries.len());
    let mut central = Vec::new();
    let mut offset = 0u64;
    for entry in entries {
        if !is_plain_name(&entry.name) {
            return Err(invalid("A file in the bundle has an invalid name"));
        }
        // Many systems do not tell names apart by case.
        if !seen.insert(entry.name.to_lowercase()) {
            return Err(invalid("Two files in the bundle have the same name"));
        }
        let start = u32::try_from(offset).map_err(|_| invalid("The bundle is too large"))?;
        let size = u32::try_from(entry.size).map_err(|_| invalid("A file is too large"))?;
        let name = entry.name.as_bytes();

        let mut common = Vec::with_capacity(26);
        common.extend_from_slice(&ZIP_VERSION.to_le_bytes());
        common.extend_from_slice(&FLAG_UTF8.to_le_bytes());
        common.extend_from_slice(&0u16.to_le_bytes()); // stored, not compressed
        common.extend_from_slice(&0u16.to_le_bytes()); // time
        common.extend_from_slice(&ZIP_DATE.to_le_bytes());
        common.extend_from_slice(&entry.crc32.to_le_bytes());
        common.extend_from_slice(&size.to_le_bytes());
        common.extend_from_slice(&size.to_le_bytes());
        common.extend_from_slice(&(name.len() as u16).to_le_bytes());
        common.extend_from_slice(&0u16.to_le_bytes()); // no extra field

        let mut header = Vec::with_capacity(LOCAL_LEN as usize + name.len());
        header.extend_from_slice(&LOCAL_SIGNATURE.to_le_bytes());
        header.extend_from_slice(&common);
        header.extend_from_slice(name);

        central.extend_from_slice(&CENTRAL_SIGNATURE.to_le_bytes());
        central.extend_from_slice(&ZIP_VERSION.to_le_bytes());
        central.extend_from_slice(&common);
        central.extend_from_slice(&[0u8; 10]); // comment, disk, attributes
        central.extend_from_slice(&start.to_le_bytes());
        central.extend_from_slice(name);

        offset = offset
            .checked_add(header.len() as u64)
            .and_then(|at| at.checked_add(entry.size))
            .filter(|at| *at <= MAX_CONTENT_BYTES)
            .ok_or_else(|| invalid("The bundle is too large"))?;
        headers.push(header);
    }

    let count = entries.len() as u16;
    let start = u32::try_from(offset).map_err(|_| invalid("The bundle is too large"))?;
    let length = u32::try_from(central.len()).map_err(|_| invalid("The bundle is too large"))?;
    let mut trailer = central;
    trailer.extend_from_slice(&END_SIGNATURE.to_le_bytes());
    trailer.extend_from_slice(&[0u8; 4]); // one disk
    trailer.extend_from_slice(&count.to_le_bytes());
    trailer.extend_from_slice(&count.to_le_bytes());
    trailer.extend_from_slice(&length.to_le_bytes());
    trailer.extend_from_slice(&start.to_le_bytes());
    trailer.extend_from_slice(&0u16.to_le_bytes()); // no comment

    let total_len = offset + trailer.len() as u64;
    if total_len > MAX_CONTENT_BYTES {
        return Err(invalid("The bundle is too large"));
    }
    Ok(BundlePlan {
        headers,
        trailer,
        total_len,
    })
}

/// Finds the files in a decrypted bundle of `len` bytes. Anything that is not exactly what
/// [`plan_bundle`] writes is refused. Checksums are left to whoever reads the files.
pub fn read_bundle<R: Read + Seek>(
    source: &mut R,
    len: u64,
) -> Result<Vec<BundleItem>, EmberError> {
    let damaged = || invalid("This is not a valid bundle");
    if len < END_LEN as u64 || len > MAX_CONTENT_BYTES {
        return Err(damaged());
    }
    let end = read_at(source, len - END_LEN as u64, END_LEN)?;
    if le32(&end, 0) != END_SIGNATURE {
        return Err(damaged());
    }
    let count = usize::from(u16::from_le_bytes([end[10], end[11]]));
    let central_len = u64::from(le32(&end, 12));
    let central_at = u64::from(le32(&end, 16));
    if count == 0
        || count > MAX_BUNDLE_FILES_ACCEPTED
        || central_len > (count * (CENTRAL_LEN + MAX_NAME_BYTES)) as u64
        || central_at.checked_add(central_len) != Some(len - END_LEN as u64)
    {
        return Err(damaged());
    }

    let central = read_at(source, central_at, central_len as usize)?;
    let mut entries = Vec::with_capacity(count);
    let mut at = 0usize;
    for _ in 0..count {
        let record = central.get(at..at + CENTRAL_LEN).ok_or_else(damaged)?;
        let name_len = usize::from(u16::from_le_bytes([record[28], record[29]]));
        let name = central
            .get(at + CENTRAL_LEN..at + CENTRAL_LEN + name_len)
            .ok_or_else(damaged)?;
        entries.push(BundleEntry {
            name: String::from_utf8(name.to_vec()).map_err(|_| damaged())?,
            size: u64::from(le32(record, 24)),
            crc32: le32(record, 16),
        });
        at += CENTRAL_LEN + name_len;
    }

    let plan = plan_bundle(&entries)?;
    if plan.total_len != len || plan.trailer[..central.len()] != central[..] {
        return Err(damaged());
    }
    if plan.trailer[central.len()..] != end[..] {
        return Err(damaged());
    }
    let mut items = Vec::with_capacity(count);
    let mut offset = 0u64;
    for (entry, header) in entries.into_iter().zip(&plan.headers) {
        if read_at(source, offset, header.len())? != *header {
            return Err(damaged());
        }
        offset += header.len() as u64;
        let size = entry.size;
        items.push(BundleItem { entry, offset });
        offset += size;
    }
    Ok(items)
}

fn le32(bytes: &[u8], at: usize) -> u32 {
    u32::from_le_bytes([bytes[at], bytes[at + 1], bytes[at + 2], bytes[at + 3]])
}

fn read_at<R: Read + Seek>(source: &mut R, offset: u64, len: usize) -> Result<Vec<u8>, EmberError> {
    let mut bytes = vec![0u8; len];
    source
        .seek(SeekFrom::Start(offset))
        .and_then(|_| source.read_exact(&mut bytes))
        .map_err(|_| invalid("The bundle could not be read"))?;
    Ok(bytes)
}

/// CRC-32 as ZIP defines it.
#[derive(Default, Clone)]
pub struct Crc32(crc32fast::Hasher);

impl Crc32 {
    /// Starts a new checksum.
    pub fn new() -> Self {
        Self::default()
    }

    /// Adds bytes.
    pub fn update(&mut self, bytes: &[u8]) {
        self.0.update(bytes);
    }

    /// The checksum of everything added so far.
    pub fn value(&self) -> u32 {
        self.0.clone().finalize()
    }
}

/// CRC-32 of a whole slice.
pub fn crc32(bytes: &[u8]) -> u32 {
    crc32fast::hash(bytes)
}

/// Turns names from anywhere into names that fit together in one bundle: no paths, no control
/// characters, and "photo.jpg", "photo (2).jpg" for two files with the same name.
pub fn bundle_names<S: AsRef<str>>(names: &[S]) -> Vec<String> {
    let mut seen = std::collections::HashSet::new();
    names
        .iter()
        .map(|raw| {
            let clean = crate::metadata::sanitize_file_name(raw.as_ref());
            let (stem, extension) = match clean.rfind('.') {
                Some(at) if at > 0 && clean.len() - at <= 16 => clean.split_at(at),
                _ => (clean.as_str(), ""),
            };
            let mut number = 1usize;
            loop {
                let suffix = if number == 1 {
                    String::new()
                } else {
                    format!(" ({number})")
                };
                let room = MAX_NAME_BYTES - extension.len() - suffix.len();
                let mut cut = stem.len().min(room);
                while !stem.is_char_boundary(cut) {
                    cut -= 1;
                }
                let name = format!("{}{suffix}{extension}", &stem[..cut]);
                if seen.insert(name.to_lowercase()) {
                    return name;
                }
                number += 1;
            }
        })
        .collect()
}
