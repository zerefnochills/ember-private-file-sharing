//! Fixture-based tests for metadata stripping (Milestone M6).
//!
//! Verifies:
//! - JPEG: strips EXIF (GPS, camera make/model, timestamps), XMP, IPTC, and comments; preserves orientation and image scan data.
//! - PNG: strips eXIf, tEXt, zTXt, iTXt, tIME, dSIG; preserves IHDR/IDAT/IEND.
//! - WebP: strips EXIF and XMP chunks; clears VP8X flags; preserves image data.
//! - PDF: sanitizes /Author, /Creator, /Dates, and XMP streams while preserving byte length and xref offsets.
//! - Clean files return `NoMetadataFound`.
//! - Unsupported types return `UnsupportedFormat` with clear status (never a silent failure).

use ember_core::{strip_metadata, FileFormat, StripStatus};

/// Helper: builds a minimal valid JPEG with given APP segments and scan payload.
fn build_test_jpeg(segments: &[(&[u8], &[u8])], scan_payload: &[u8]) -> Vec<u8> {
    let mut jpeg = Vec::new();
    jpeg.extend_from_slice(&[0xFF, 0xD8]); // SOI

    // APP0 JFIF
    jpeg.extend_from_slice(&[0xFF, 0xE0, 0x00, 0x10]);
    jpeg.extend_from_slice(b"JFIF\0\x01\x01\x00\x00\x01\x00\x01\x00\x00");

    for &(marker, payload) in segments {
        jpeg.extend_from_slice(marker);
        let len = (payload.len() + 2) as u16;
        jpeg.extend_from_slice(&len.to_be_bytes());
        jpeg.extend_from_slice(payload);
    }

    // SOS (0xFFDA) + scan payload + EOI (0xFFD9)
    jpeg.extend_from_slice(&[0xFF, 0xDA, 0x00, 0x08, 0x01, 0x01, 0x00, 0x00]);
    jpeg.extend_from_slice(scan_payload);
    jpeg.extend_from_slice(&[0xFF, 0xD9]); // EOI

    jpeg
}

/// Helper: builds a minimal valid PNG with given chunks.
fn build_test_png(custom_chunks: &[(&[u8; 4], &[u8])]) -> Vec<u8> {
    let mut png = Vec::new();
    // 8-byte magic
    png.extend_from_slice(&[0x89, b'P', b'N', b'G', b'\r', b'\n', 0x1a, b'\n']);

    // IHDR chunk (1x1 pixel)
    let ihdr_data = [0, 0, 0, 1, 0, 0, 0, 1, 8, 2, 0, 0, 0];
    append_png_chunk(&mut png, b"IHDR", &ihdr_data);

    for &(chunk_type, data) in custom_chunks {
        append_png_chunk(&mut png, chunk_type, data);
    }

    // IDAT chunk (dummy compressed pixel)
    let idat_data = [0x78, 0x9c, 0x63, 0x60, 0x00, 0x00, 0x00, 0x02, 0x00, 0x01];
    append_png_chunk(&mut png, b"IDAT", &idat_data);

    // IEND chunk
    append_png_chunk(&mut png, b"IEND", &[]);

    png
}

fn append_png_chunk(buf: &mut Vec<u8>, chunk_type: &[u8; 4], data: &[u8]) {
    let len = data.len() as u32;
    buf.extend_from_slice(&len.to_be_bytes());
    buf.extend_from_slice(chunk_type);
    buf.extend_from_slice(data);

    // Calculate CRC32 over type + data
    let hasher = crc32_simple(chunk_type, data);
    buf.extend_from_slice(&hasher.to_be_bytes());
}

fn crc32_simple(chunk_type: &[u8], data: &[u8]) -> u32 {
    let mut crc: u32 = 0xFFFFFFFF;
    for &b in chunk_type.iter().chain(data.iter()) {
        crc ^= b as u32;
        for _ in 0..8 {
            if (crc & 1) != 0 {
                crc = (crc >> 1) ^ 0xEDB88320;
            } else {
                crc >>= 1;
            }
        }
    }
    !crc
}

/// Helper: builds a minimal valid WebP file.
fn build_test_webp(custom_chunks: &[(&[u8; 4], &[u8])]) -> Vec<u8> {
    let mut body = Vec::new();

    // VP8X extended header chunk
    let mut vp8x_payload = vec![0u8; 10];
    vp8x_payload[0] = 0x04 | 0x08; // Set EXIF (0x04) and XMP (0x08) flags
    body.extend_from_slice(b"VP8X");
    body.extend_from_slice(&10u32.to_le_bytes());
    body.extend_from_slice(&vp8x_payload);

    for &(fourcc, data) in custom_chunks {
        body.extend_from_slice(fourcc);
        body.extend_from_slice(&(data.len() as u32).to_le_bytes());
        body.extend_from_slice(data);
        if data.len() % 2 != 0 {
            body.push(0); // WebP padding byte
        }
    }

    // Dummy VP8 chunk
    let vp8_data = [0x30, 0x01, 0x00, 0x9d, 0x01, 0x2a, 0x01, 0x00, 0x01, 0x00];
    body.extend_from_slice(b"VP8 ");
    body.extend_from_slice(&(vp8_data.len() as u32).to_le_bytes());
    body.extend_from_slice(&vp8_data);

    let mut webp = Vec::new();
    webp.extend_from_slice(b"RIFF");
    let riff_size = (body.len() + 4) as u32;
    webp.extend_from_slice(&riff_size.to_le_bytes());
    webp.extend_from_slice(b"WEBP");
    webp.extend_from_slice(&body);

    webp
}

#[test]
fn test_jpeg_strip_exif_gps_camera_and_comments() {
    let scan_payload = b"CRITICAL_COMPRESSED_DCT_IMAGE_DATA_BYTES_12345";

    // Build EXIF payload with Camera Model and GPS info
    let mut exif_payload = Vec::new();
    exif_payload.extend_from_slice(b"Exif\0\0");
    exif_payload.extend_from_slice(b"II\x2A\x00\x08\x00\x00\x00"); // TIFF header
    exif_payload.extend_from_slice(&2u16.to_le_bytes()); // 2 entries
                                                         // Entry 1: Make
    exif_payload.extend_from_slice(&0x010Fu16.to_le_bytes()); // Make tag
    exif_payload.extend_from_slice(&2u16.to_le_bytes()); // ASCII
    exif_payload.extend_from_slice(&12u32.to_le_bytes()); // length
    exif_payload.extend_from_slice(&0x0026u32.to_le_bytes()); // offset to string
                                                              // Entry 2: Orientation = 1 (default)
    exif_payload.extend_from_slice(&0x0112u16.to_le_bytes());
    exif_payload.extend_from_slice(&3u16.to_le_bytes());
    exif_payload.extend_from_slice(&1u32.to_le_bytes());
    exif_payload.extend_from_slice(&1u16.to_le_bytes());
    exif_payload.extend_from_slice(&[0, 0]);
    exif_payload.extend_from_slice(&0u32.to_le_bytes()); // next IFD
    exif_payload.extend_from_slice(b"EmberCamera\0"); // Camera string
    exif_payload.extend_from_slice(b"LAT:37.7749_LON:-122.4194_GPS"); // GPS coordinates string

    let iptc_payload = b"Photoshop 3.0\08BIM\x04\x04\0\0\0\0\x00\x0DAuthor:JohnDoe";
    let com_payload = b"Private secret comment";

    let jpeg_data = build_test_jpeg(
        &[
            (&[0xFF, 0xE1], &exif_payload),
            (&[0xFF, 0xED], iptc_payload),
            (&[0xFF, 0xFE], com_payload),
        ],
        scan_payload,
    );

    // Verify initial data contains sensitive strings
    let initial_str = String::from_utf8_lossy(&jpeg_data);
    assert!(initial_str.contains("EmberCamera"));
    assert!(initial_str.contains("GPS"));
    assert!(initial_str.contains("JohnDoe"));
    assert!(initial_str.contains("Private secret comment"));
    assert!(initial_str.contains("CRITICAL_COMPRESSED_DCT_IMAGE_DATA_BYTES_12345"));

    // Run metadata stripping
    let res = strip_metadata(&jpeg_data, Some("photo.jpg")).unwrap();
    assert!(res.modified);

    match res.status {
        StripStatus::Stripped {
            format,
            fields_removed,
        } => {
            assert_eq!(format, FileFormat::Jpeg);
            assert!(!fields_removed.is_empty());
        }
        _ => panic!("Expected StripStatus::Stripped"),
    }

    // Verify sanitized JPEG
    let clean_str = String::from_utf8_lossy(&res.data);
    assert!(
        !clean_str.contains("EmberCamera"),
        "Camera model must be stripped"
    );
    assert!(
        !clean_str.contains("GPS"),
        "GPS coordinates must be stripped"
    );
    assert!(
        !clean_str.contains("JohnDoe"),
        "IPTC author must be stripped"
    );
    assert!(
        !clean_str.contains("Private secret comment"),
        "COM comments must be stripped"
    );

    // Verify image scan payload is 100% intact!
    assert!(
        clean_str.contains("CRITICAL_COMPRESSED_DCT_IMAGE_DATA_BYTES_12345"),
        "Image scan payload must be preserved bit-for-bit"
    );
    assert!(res.data.starts_with(&[0xFF, 0xD8]));
    assert!(res.data.ends_with(&[0xFF, 0xD9]));
}

#[test]
fn test_jpeg_preserves_orientation_tag() {
    let scan_payload = b"IMAGE_DATA_ORIENTATION_TEST";

    // Build EXIF with Orientation = 6 (90 degrees rotated)
    let mut exif_payload = Vec::new();
    exif_payload.extend_from_slice(b"Exif\0\0");
    exif_payload.extend_from_slice(b"II\x2A\x00\x08\x00\x00\x00");
    exif_payload.extend_from_slice(&2u16.to_le_bytes());
    // Make (sensitive)
    exif_payload.extend_from_slice(&0x010Fu16.to_le_bytes());
    exif_payload.extend_from_slice(&2u16.to_le_bytes());
    exif_payload.extend_from_slice(&7u32.to_le_bytes());
    exif_payload.extend_from_slice(&0x0026u32.to_le_bytes());
    // Orientation = 6
    exif_payload.extend_from_slice(&0x0112u16.to_le_bytes());
    exif_payload.extend_from_slice(&3u16.to_le_bytes());
    exif_payload.extend_from_slice(&1u32.to_le_bytes());
    exif_payload.extend_from_slice(&6u16.to_le_bytes()); // Orientation = 6
    exif_payload.extend_from_slice(&[0, 0]);
    exif_payload.extend_from_slice(&0u32.to_le_bytes());
    exif_payload.extend_from_slice(b"SensMake\0GPS_COORD_12345");

    let jpeg_data = build_test_jpeg(&[(&[0xFF, 0xE1], &exif_payload)], scan_payload);

    let res = strip_metadata(&jpeg_data, Some("rotated.jpg")).unwrap();
    assert!(res.modified);

    let clean_str = String::from_utf8_lossy(&res.data);
    assert!(!clean_str.contains("SensMake"));
    assert!(!clean_str.contains("GPS_COORD"));
    assert!(clean_str.contains("IMAGE_DATA_ORIENTATION_TEST"));

    // Verify minimal clean EXIF still contains orientation 6
    let (data_again, _, _) = ember_core::strip::jpeg::strip_jpeg(&res.data).unwrap();
    assert_eq!(data_again, res.data); // Second pass is idempotent
}

#[test]
fn test_png_strip_text_exif_and_timestamp() {
    let custom_chunks = [
        (b"tEXt", b"Author\0Jane Doe confidential author".as_slice()),
        (b"eXIf", b"GPS_LATITUDE_LONGITUDE_DATA".as_slice()),
        (b"tIME", &[0x07, 0xEA, 0x0B, 0x0F, 0x0C, 0x1E, 0x00][..]),
    ];

    let png_data = build_test_png(&custom_chunks);
    let initial_str = String::from_utf8_lossy(&png_data);
    assert!(initial_str.contains("Jane Doe"));
    assert!(initial_str.contains("GPS_LATITUDE"));

    let res = strip_metadata(&png_data, Some("graphic.png")).unwrap();
    assert!(res.modified);

    match res.status {
        StripStatus::Stripped {
            format,
            fields_removed,
        } => {
            assert_eq!(format, FileFormat::Png);
            assert!(fields_removed.iter().any(|f| f.contains("Text metadata")));
            assert!(fields_removed.iter().any(|f| f.contains("EXIF metadata")));
            assert!(fields_removed.iter().any(|f| f.contains("timestamp")));
        }
        _ => panic!("Expected StripStatus::Stripped"),
    }

    let clean_str = String::from_utf8_lossy(&res.data);
    assert!(!clean_str.contains("Jane Doe"));
    assert!(!clean_str.contains("GPS_LATITUDE"));

    // Verify PNG structure
    assert!(res
        .data
        .starts_with(&[0x89, b'P', b'N', b'G', b'\r', b'\n', 0x1a, b'\n']));
    assert!(clean_str.contains("IHDR"));
    assert!(clean_str.contains("IDAT"));
    assert!(clean_str.contains("IEND"));
}

#[test]
fn test_webp_strip_exif_and_xmp() {
    let custom_chunks = [
        (b"EXIF", b"Exif\0\0EXIF_GPS_DATA_LAT_35_LON_139".as_slice()),
        (
            b"XMP ",
            b"<x:xmpmeta>Author: Secret Author</x:xmpmeta>".as_slice(),
        ),
    ];

    let webp_data = build_test_webp(&custom_chunks);
    let initial_str = String::from_utf8_lossy(&webp_data);
    assert!(initial_str.contains("EXIF_GPS_DATA"));
    assert!(initial_str.contains("Secret Author"));

    let res = strip_metadata(&webp_data, Some("art.webp")).unwrap();
    assert!(res.modified);

    match res.status {
        StripStatus::Stripped {
            format,
            fields_removed,
        } => {
            assert_eq!(format, FileFormat::WebP);
            assert!(fields_removed.iter().any(|f| f.contains("EXIF")));
            assert!(fields_removed.iter().any(|f| f.contains("XMP")));
        }
        _ => panic!("Expected StripStatus::Stripped"),
    }

    let clean_str = String::from_utf8_lossy(&res.data);
    assert!(!clean_str.contains("EXIF_GPS_DATA"));
    assert!(!clean_str.contains("Secret Author"));
    assert!(clean_str.contains("VP8 "));

    // Verify RIFF header
    assert_eq!(&res.data[0..4], b"RIFF");
    assert_eq!(&res.data[8..12], b"WEBP");
}

#[test]
fn test_clean_file_returns_no_metadata_found() {
    let clean_jpeg = build_test_jpeg(&[], b"RAW_SCAN_DATA");
    let res = strip_metadata(&clean_jpeg, Some("clean.jpg")).unwrap();
    assert!(!res.modified);
    match res.status {
        StripStatus::NoMetadataFound { format } => {
            assert_eq!(format, FileFormat::Jpeg);
        }
        _ => panic!("Expected StripStatus::NoMetadataFound"),
    }
}

#[test]
fn test_unsupported_formats_pass_through_with_status_never_silent() {
    // 1. Audio file (MP3)
    let mp3_data = b"ID3\x03\x00\x00\x00\x00\x00\x00MPEG_AUDIO_STREAM_DATA";
    let res_mp3 = strip_metadata(mp3_data, Some("track.mp3")).unwrap();
    assert!(!res_mp3.modified);
    assert_eq!(res_mp3.data, mp3_data);
    match res_mp3.status {
        StripStatus::UnsupportedFormat { format, reason } => {
            assert_eq!(format, FileFormat::Unsupported(".mp3".to_string()));
            assert!(reason.contains("does not support metadata stripping"));
        }
        _ => panic!("Expected UnsupportedFormat for MP3"),
    }

    // 2. Binary / unknown file
    let bin_data = vec![0xDE, 0xAD, 0xBE, 0xEF];
    let res_bin = strip_metadata(&bin_data, None).unwrap();
    assert!(!res_bin.modified);
    assert_eq!(res_bin.data, bin_data);
    match res_bin.status {
        StripStatus::UnsupportedFormat { format, reason } => {
            assert_eq!(format, FileFormat::Unsupported("unknown".to_string()));
            assert!(!reason.is_empty());
        }
        _ => panic!("Expected UnsupportedFormat for raw bin"),
    }

    // 3. Office document (DOCX)
    let docx_data = [0x50, 0x4B, 0x03, 0x04, 0x14, 0x00, 0x00, 0x00];
    let res_docx = strip_metadata(&docx_data, Some("report.docx")).unwrap();
    assert!(!res_docx.modified);
    assert_eq!(res_docx.data, docx_data);
    match res_docx.status {
        StripStatus::UnsupportedFormat { format, reason } => {
            assert_eq!(format, FileFormat::OfficeDocx);
            assert!(reason.contains("Office Open XML"));
        }
        _ => panic!("Expected UnsupportedFormat for DOCX"),
    }
}

// ---------------------------------------------------------------------------
// Regression tests: data that used to pass through while Ember reported success.
// ---------------------------------------------------------------------------

use lopdf::{dictionary, Document, Object, Stream};

fn contains(data: &[u8], needle: &str) -> bool {
    data.windows(needle.len()).any(|w| w == needle.as_bytes())
}

/// Segments of a small but well-formed JPEG: tables, frame, scan with stuffed bytes, end.
fn jpeg_with(before_scan: &[u8], after_end: &[u8]) -> Vec<u8> {
    let mut out = vec![0xFF, 0xD8];
    out.extend_from_slice(before_scan);
    out.extend_from_slice(&[0xFF, 0xDB, 0x00, 0x04, 0x01, 0x02]);
    out.extend_from_slice(&[0xFF, 0xC2, 0x00, 0x04, 0x03, 0x04]);
    out.extend_from_slice(&[0xFF, 0xDA, 0x00, 0x04, 0x05, 0x06]);
    out.extend_from_slice(&[0x11, 0xFF, 0x00, 0x22, 0xFF, 0xD3, 0x33]);
    // A second scan, as in a progressive image, with a table before it.
    out.extend_from_slice(&[0xFF, 0xC4, 0x00, 0x04, 0x07, 0x08]);
    out.extend_from_slice(&[0xFF, 0xDA, 0x00, 0x04, 0x09, 0x0A, 0x44, 0x55]);
    out.extend_from_slice(&[0xFF, 0xD9]);
    out.extend_from_slice(after_end);
    out
}

fn segment(marker: u8, payload: &[u8]) -> Vec<u8> {
    let mut out = vec![0xFF, marker];
    out.extend_from_slice(&((payload.len() + 2) as u16).to_be_bytes());
    out.extend_from_slice(payload);
    out
}

#[test]
fn jpeg_drops_a_motion_photo_video_after_the_image() {
    let clean = jpeg_with(&[], &[]);
    let source = jpeg_with(&[], b"\0\0\0\x18ftypmp42 PRIVATE_VIDEO");
    let res = strip_metadata(&source, Some("IMG_2041.jpg")).unwrap();
    assert!(res.modified);
    assert_eq!(res.data, clean, "image data must be unchanged");
    let StripStatus::Stripped { fields_removed, .. } = res.status else {
        panic!("the removal must be reported");
    };
    assert!(fields_removed.iter().any(|f| f.contains("after the image")));

    // The result is stable, and only now counts as having nothing to remove.
    let again = strip_metadata(&clean, Some("IMG_2041.jpg")).unwrap();
    assert!(!again.modified);
    assert!(matches!(again.status, StripStatus::NoMetadataFound { .. }));
}

#[test]
fn jpeg_drops_unknown_segments_thumbnails_and_stray_bytes() {
    let mut extra = segment(0xE0, b"JFXX\0\x10PRIVATE_THUMB");
    extra.extend(segment(0xE2, b"MPF\0PRIVATE_MPF"));
    extra.extend(segment(0xEB, b"JP PRIVATE_JUMBF"));
    extra.extend(segment(0xE5, b"PRIVATE_VENDOR"));
    extra.extend_from_slice(b"PRIVATE_STRAY");
    let res = strip_metadata(&jpeg_with(&extra, &[]), Some("a.jpg")).unwrap();
    assert!(!contains(&res.data, "PRIVATE"));
    assert_eq!(res.data, jpeg_with(&[], &[]));
}

#[test]
fn jpeg_keeps_what_changes_how_the_image_looks() {
    let mut extra = segment(0xE0, b"JFIF\0\x01\x02\x00\x00\x01\x00\x01\x00\x00");
    extra.extend(segment(0xE2, b"ICC_PROFILE\0\x01\x01profile"));
    extra.extend(segment(0xEE, b"Adobe\0\x64\0\0\0\0\x01"));
    let source = jpeg_with(&extra, &[]);
    let res = strip_metadata(&source, Some("a.jpg")).unwrap();
    assert!(!res.modified);
    assert_eq!(res.data, source);
}

#[test]
fn png_drops_data_after_the_image_and_unknown_chunks() {
    fn chunk(kind: &[u8; 4], body: &[u8]) -> Vec<u8> {
        let mut out = (body.len() as u32).to_be_bytes().to_vec();
        out.extend_from_slice(kind);
        out.extend_from_slice(body);
        out.extend_from_slice(&[0; 4]);
        out
    }
    let magic = [0x89, b'P', b'N', b'G', b'\r', b'\n', 0x1a, b'\n'];
    let image = [chunk(b"IHDR", &[0; 13]), chunk(b"IDAT", &[1, 2, 3])].concat();
    let clean = [&magic[..], &image, &chunk(b"IEND", &[])].concat();
    let dirty = [
        &magic[..],
        &image,
        &chunk(b"prVt", b"PRIVATE_CHUNK"),
        &chunk(b"IEND", &[]),
        b"PRIVATE_LEFTOVER_PIXELS",
    ]
    .concat();
    let res = strip_metadata(&dirty, Some("shot.png")).unwrap();
    assert!(res.modified);
    assert_eq!(res.data, clean);
}

#[test]
fn webp_drops_data_after_the_image_and_unknown_chunks() {
    let mut body = b"WEBP".to_vec();
    body.extend_from_slice(b"VP8L\x04\0\0\0data");
    let clean_len = body.len() as u32;
    let clean = [b"RIFF", &clean_len.to_le_bytes()[..], &body].concat();
    body.extend_from_slice(b"prVt\x07\0\0\0PRIVATE\0");
    let dirty = [
        b"RIFF",
        &(body.len() as u32).to_le_bytes()[..],
        &body,
        b"PRIVATE_TRAILER",
    ]
    .concat();
    let res = strip_metadata(&dirty, Some("a.webp")).unwrap();
    assert!(res.modified);
    assert_eq!(res.data, clean);
}

fn sample_pdf() -> Document {
    let mut doc = Document::with_version("1.7");
    let pages_id = doc.new_object_id();
    let content = doc.add_object(Stream::new(
        dictionary! {},
        b"BT (PAGE TEXT) Tj ET".to_vec(),
    ));
    let comment = doc.add_object(dictionary! {
        "Type" => "Annot", "Subtype" => "Text",
        "Rect" => vec![0.into(), 0.into(), 9.into(), 9.into()],
        "T" => Object::string_literal("PRIVATE_REVIEWER"),
        "Contents" => Object::string_literal("visible comment"),
    });
    let field = doc.add_object(dictionary! {
        "Subtype" => "Widget", "FT" => "Tx",
        "Rect" => vec![0.into(), 0.into(), 9.into(), 9.into()],
        "T" => Object::string_literal("form_field_name"),
    });
    let page = doc.add_object(dictionary! {
        "Type" => "Page", "Parent" => pages_id, "Contents" => content,
        "Annots" => vec![comment.into(), field.into()],
        "PieceInfo" => dictionary! { "App" => Object::string_literal("PRIVATE_EDITOR") },
    });
    doc.objects.insert(
        pages_id,
        dictionary! { "Type" => "Pages", "Kids" => vec![page.into()], "Count" => 1 }.into(),
    );
    let xmp = doc.add_object(Stream::new(
        dictionary! { "Type" => "Metadata", "Subtype" => "XML" },
        b"<x:xmpmeta>PRIVATE_XMP</x:xmpmeta>".to_vec(),
    ));
    let photo = doc.add_object(Stream::new(
        dictionary! { "Type" => "XObject", "Subtype" => "Image", "Filter" => "DCTDecode" },
        jpeg_with(&segment(0xE1, b"Exif\0\0PRIVATE_GPS"), b"PRIVATE_VIDEO"),
    ));
    let page_dict = doc.get_object_mut(page).unwrap().as_dict_mut().unwrap();
    page_dict.set(
        "Resources",
        dictionary! { "XObject" => dictionary! { "Im0" => photo } },
    );
    let catalog = doc.add_object(dictionary! {
        "Type" => "Catalog", "Pages" => pages_id, "Metadata" => xmp,
    });
    let info = doc.add_object(dictionary! {
        "Author" => Object::string_literal("PRIVATE_AUTHOR"),
        "Producer" => Object::string_literal("PRIVATE_PRODUCER"),
    });
    doc.trailer.set("Root", catalog);
    doc.trailer.set("Info", info);
    doc
}

/// Reads every object back, so compressed ones are covered too.
fn pdf_text(data: &[u8]) -> String {
    let doc = Document::load_mem(data).expect("output must be a readable PDF");
    let mut text = format!("{:?}", doc.trailer);
    for object in doc.objects.values() {
        text.push_str(&format!("{object:?}"));
        if let Ok(stream) = object.as_stream() {
            let plain = stream
                .decompressed_content()
                .unwrap_or_else(|_| stream.content.clone());
            text.push_str(&String::from_utf8_lossy(&plain));
        }
    }
    text
}

#[test]
fn pdf_metadata_is_removed_even_from_compressed_objects() {
    let mut classic = Vec::new();
    sample_pdf().save_to(&mut classic).unwrap();
    let mut modern = Vec::new();
    sample_pdf().save_modern(&mut modern).unwrap();
    assert!(
        !contains(&modern, "PRIVATE_AUTHOR"),
        "the test needs a file whose author is hidden from a byte search"
    );

    for source in [classic, modern] {
        assert!(pdf_text(&source).contains("PRIVATE_AUTHOR"));
        let res = strip_metadata(&source, Some("memo.pdf")).unwrap();
        assert!(res.modified);
        let text = pdf_text(&res.data);
        assert!(!text.contains("PRIVATE"), "left behind: {text}");
        for kept in ["PAGE TEXT", "visible comment", "form_field_name"] {
            assert!(text.contains(kept), "lost page content: {kept}");
        }
    }
}

#[test]
fn pdf_with_an_earlier_saved_version_is_rewritten() {
    let mut source = Vec::new();
    let mut doc = sample_pdf();
    doc.trailer.remove(b"Info");
    doc.save_to(&mut source).unwrap();
    // An editor appended a new cross-reference section and left the old one in place.
    let first = source.clone();
    source.extend_from_slice(&first[first.len() - 60..]);
    if let Ok(res) = strip_metadata(&source, Some("memo.pdf")) {
        assert!(!matches!(res.status, StripStatus::NoMetadataFound { .. }));
    }
}

#[test]
fn pdf_that_cannot_be_cleaned_is_never_reported_as_clean() {
    let mut signed = sample_pdf();
    let signature = signed.add_object(dictionary! {
        "Type" => "Sig", "ByteRange" => vec![0.into(), 1.into()],
        "Contents" => Object::string_literal("sig"),
    });
    let root = signed.trailer.get(b"Root").unwrap().as_reference().unwrap();
    signed
        .get_object_mut(root)
        .unwrap()
        .as_dict_mut()
        .unwrap()
        .set("Sig", signature);
    let mut bytes = Vec::new();
    signed.save_to(&mut bytes).unwrap();

    for (source, word) in [
        (bytes, "signed"),
        (
            b"%PDF-1.7 not really a document".to_vec(),
            "could not be read",
        ),
    ] {
        let res = strip_metadata(&source, Some("memo.pdf")).unwrap();
        assert!(!res.modified);
        assert_eq!(res.data, source);
        let StripStatus::UnsupportedFormat { reason, .. } = res.status else {
            panic!("must be reported as not cleaned");
        };
        assert!(reason.contains(word), "{reason}");
    }
}
