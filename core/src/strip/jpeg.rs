//! JPEG metadata stripper.
//!
//! Works from an allow-list: only the segments a decoder needs are copied. That drops EXIF,
//! XMP, IPTC, comments, embedded thumbnails and unknown application data, and also anything
//! stored after the end of the image, which is where motion photos keep their video.
//! If EXIF contains an orientation tag (0x0112), a minimal clean EXIF APP1 segment
//! containing ONLY the orientation tag is preserved so the image renders with correct orientation.
//! Compressed image data is copied bit for bit.

use crate::error::EmberError;

fn note(removed: &mut Vec<String>, field: &str) {
    if !removed.iter().any(|f| f == field) {
        removed.push(field.to_string());
    }
}

/// Removes everything from a JPEG that is not needed to show the image.
/// Preserves orientation if present in EXIF.
pub fn strip_jpeg(data: &[u8]) -> Result<(Vec<u8>, Vec<String>, bool), EmberError> {
    if data.len() < 4 || data[0] != 0xFF || data[1] != 0xD8 {
        return Err(EmberError::InvalidMetadata(
            "Invalid JPEG: missing SOI marker (0xFFD8)".to_string(),
        ));
    }

    let mut removed = Vec::new();
    let mut orientation: Option<u16> = None;
    let mut body = Vec::with_capacity(data.len());
    let mut offset = 2;

    while offset + 1 < data.len() {
        if data[offset] != 0xFF {
            // Decoders skip stray bytes between segments, so they can hide data.
            note(&mut removed, "Stray data between image segments");
            offset += 1;
            continue;
        }
        let marker = data[offset + 1];
        if marker == 0xFF {
            offset += 1;
            continue;
        }
        let start = offset;
        offset += 2;

        match marker {
            0xD9 => {
                body.extend_from_slice(&[0xFF, 0xD9]);
                if offset < data.len() {
                    note(
                        &mut removed,
                        "Data stored after the image, such as a motion photo video",
                    );
                }
                return finish(data, orientation, body, removed);
            }
            // Markers without a length: none of them belong between segments.
            0x00 | 0x01 | 0xD0..=0xD8 => continue,
            _ => {}
        }

        if offset + 2 > data.len() {
            return Err(EmberError::InvalidMetadata(
                "Truncated JPEG marker segment length".to_string(),
            ));
        }
        let seg_len = u16::from_be_bytes([data[offset], data[offset + 1]]) as usize;
        if seg_len < 2 || offset + seg_len > data.len() {
            return Err(EmberError::InvalidMetadata(
                "Invalid JPEG marker segment length".to_string(),
            ));
        }
        let end = offset + seg_len;
        let payload = &data[offset + 2..end];
        offset = end;

        match marker {
            // Start of scan: the header, then compressed data up to the next real marker.
            // Progressive images have several scans with tables between them.
            0xDA => {
                while offset < data.len() {
                    let next = data.get(offset + 1).copied();
                    if data[offset] == 0xFF
                        && !matches!(next, Some(0x00) | Some(0xFF) | Some(0xD0..=0xD7) | None)
                    {
                        break;
                    }
                    offset += 1;
                }
                body.extend_from_slice(&data[start..offset]);
            }
            // Frame headers, Huffman and arithmetic tables, quantisation, restart interval.
            0xC0..=0xCF | 0xDB | 0xDC | 0xDD | 0xDE | 0xDF => {
                body.extend_from_slice(&data[start..end])
            }
            // JFIF header, without its optional thumbnail.
            0xE0 if payload.starts_with(b"JFIF\0") && payload.len() >= 14 => {
                if payload.len() > 14 || payload[12] != 0 || payload[13] != 0 {
                    note(&mut removed, "Embedded thumbnail (APP0)");
                }
                body.extend_from_slice(&[0xFF, 0xE0, 0x00, 0x10]);
                body.extend_from_slice(&payload[..12]);
                body.extend_from_slice(&[0, 0]);
            }
            // Colour profile and the Adobe colour transform change how the image looks.
            0xE2 if payload.starts_with(b"ICC_PROFILE\0") => {
                body.extend_from_slice(&data[start..end])
            }
            0xEE if payload.starts_with(b"Adobe") => body.extend_from_slice(&data[start..end]),

            0xE1 if payload.starts_with(b"Exif\0\0") => {
                note(&mut removed, "EXIF metadata / GPS coordinates (APP1)");
                if let Some(value) = extract_exif_orientation(&payload[6..]) {
                    if (1..=8).contains(&value) {
                        orientation = Some(value);
                    }
                }
            }
            0xE1 if payload.starts_with(b"http://ns.adobe.com/") => {
                note(&mut removed, "XMP metadata packet (APP1)")
            }
            0xE0 => note(&mut removed, "Embedded thumbnail (APP0)"),
            0xED => note(&mut removed, "Photoshop / IPTC metadata (APP13)"),
            0xFE => note(&mut removed, "User comments (COM)"),
            other => note(
                &mut removed,
                &format!("Application data (segment 0x{other:02X})"),
            ),
        }
    }

    // No end marker: the image is cut short, but everything kept above is image data.
    finish(data, orientation, body, removed)
}

fn finish(
    data: &[u8],
    orientation: Option<u16>,
    body: Vec<u8>,
    removed: Vec<String>,
) -> Result<(Vec<u8>, Vec<String>, bool), EmberError> {
    let mut out = Vec::with_capacity(body.len() + 40);
    out.extend_from_slice(&[0xFF, 0xD8]);
    if let Some(value) = orientation.filter(|value| *value > 1) {
        out.extend_from_slice(&build_minimal_orientation_app1(value));
    }
    out.extend_from_slice(&body);
    if out == data {
        return Ok((out, Vec::new(), false));
    }
    Ok((out, removed, true))
}

/// Parses TIFF header inside EXIF payload to extract Orientation tag 0x0112.
fn extract_exif_orientation(tiff: &[u8]) -> Option<u16> {
    if tiff.len() < 8 {
        return None;
    }

    let is_le = if &tiff[0..2] == b"II" {
        true
    } else if &tiff[0..2] == b"MM" {
        false
    } else {
        return None;
    };

    let read_u16 = |buf: &[u8]| -> u16 {
        if is_le {
            u16::from_le_bytes([buf[0], buf[1]])
        } else {
            u16::from_be_bytes([buf[0], buf[1]])
        }
    };

    let read_u32 = |buf: &[u8]| -> u32 {
        if is_le {
            u32::from_le_bytes([buf[0], buf[1], buf[2], buf[3]])
        } else {
            u32::from_be_bytes([buf[0], buf[1], buf[2], buf[3]])
        }
    };

    let magic = read_u16(&tiff[2..4]);
    if magic != 42 {
        return None;
    }

    let ifd0_offset = read_u32(&tiff[4..8]) as usize;
    if ifd0_offset + 2 > tiff.len() {
        return None;
    }

    let num_entries = read_u16(&tiff[ifd0_offset..ifd0_offset + 2]) as usize;
    let mut entry_offset = ifd0_offset + 2;

    for _ in 0..num_entries {
        if entry_offset + 12 > tiff.len() {
            break;
        }

        let tag = read_u16(&tiff[entry_offset..entry_offset + 2]);
        let tag_type = read_u16(&tiff[entry_offset + 2..entry_offset + 4]);
        let count = read_u32(&tiff[entry_offset + 4..entry_offset + 8]);

        if tag == 0x0112 && tag_type == 3 && count == 1 {
            // Orientation tag (SHORT, count 1)
            let val = read_u16(&tiff[entry_offset + 8..entry_offset + 10]);
            return Some(val);
        }

        entry_offset += 12;
    }

    None
}

/// Builds a minimal 30-byte EXIF APP1 segment containing ONLY orientation.
fn build_minimal_orientation_app1(orientation: u16) -> Vec<u8> {
    let mut seg = Vec::with_capacity(32);
    seg.extend_from_slice(&[0xFF, 0xE1]); // APP1 marker

    // Payload: "Exif\0\0" (6B) + TIFF (II, 42, offset 8) (8B) + 1 entry (14B) + next IFD 0 (4B) = 32 bytes
    // Marker length = payload length + 2 = 34 bytes
    let seg_len: u16 = 34;
    seg.extend_from_slice(&seg_len.to_be_bytes());
    seg.extend_from_slice(b"Exif\0\0");

    // TIFF Header: Little Endian ("II"), 42, IFD0 offset 8
    seg.extend_from_slice(b"II");
    seg.extend_from_slice(&42u16.to_le_bytes());
    seg.extend_from_slice(&8u32.to_le_bytes());

    // IFD0: 1 entry
    seg.extend_from_slice(&1u16.to_le_bytes());

    // Tag 0x0112 (Orientation), Type 3 (SHORT), Count 1, Value
    seg.extend_from_slice(&0x0112u16.to_le_bytes());
    seg.extend_from_slice(&3u16.to_le_bytes());
    seg.extend_from_slice(&1u32.to_le_bytes());
    seg.extend_from_slice(&orientation.to_le_bytes());
    seg.extend_from_slice(&[0u8, 0u8]); // 2 bytes padding to fill 4-byte value field

    // Offset to next IFD: 0
    seg.extend_from_slice(&0u32.to_le_bytes());

    seg
}
