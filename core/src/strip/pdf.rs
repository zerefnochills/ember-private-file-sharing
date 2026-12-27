//! PDF metadata stripper.
//!
//! Parses the document instead of searching its bytes, because modern PDFs keep the author
//! and dates inside compressed object streams where a byte search cannot see them. The file
//! is written out again without the information dictionary, XMP packets, editor data, page
//! thumbnails, comment authors, or objects left over from earlier saves.
//!
//! Text, images and attachments inside the pages are content, not metadata, and stay.

use lopdf::{Dictionary, Document, Object};

use super::jpeg::strip_jpeg;

/// What happened to a PDF.
pub enum PdfOutcome {
    /// These fields were removed and the result was checked by reading it back.
    Cleaned { data: Vec<u8>, removed: Vec<String> },
    /// The document was read in full and held none of the fields above.
    NothingFound,
    /// The document was left as it was, for the stated reason.
    LeftUnchanged { reason: &'static str },
}

const UNREADABLE: PdfOutcome = PdfOutcome::LeftUnchanged {
    reason: "This PDF could not be read, so nothing was removed from it",
};

/// Removes document metadata from a PDF.
pub fn strip_pdf(data: &[u8]) -> PdfOutcome {
    let Ok(mut doc) = Document::load_mem(data) else {
        return UNREADABLE;
    };
    if doc.is_encrypted() || doc.trailer.has(b"Encrypt") {
        return PdfOutcome::LeftUnchanged {
            reason: "This PDF is password protected, so nothing was removed from it",
        };
    }
    if doc.objects.values().any(is_signature) {
        return PdfOutcome::LeftUnchanged {
            reason: "This PDF is digitally signed. Removing details would break the signature",
        };
    }
    let pages = doc.get_pages().len();
    if pages == 0 {
        return UNREADABLE;
    }

    let mut removed = Vec::new();
    let mut note = |field: &str| {
        if !removed.iter().any(|f: &String| f == field) {
            removed.push(field.to_string());
        }
    };

    if !doc.prune_objects().is_empty() {
        note("Unused objects from earlier versions");
    }
    if let Some(info) = doc.trailer.remove(b"Info") {
        let id = info.as_reference().ok();
        let dict = match &info {
            Object::Dictionary(dict) => Some(dict),
            _ => id.and_then(|id| doc.get_dictionary(id).ok()),
        };
        for (key, _) in dict.into_iter().flat_map(|dict| dict.iter()) {
            note(&format!(
                "PDF Info field: /{}",
                String::from_utf8_lossy(key)
            ));
        }
        if let Some(id) = id {
            doc.objects.remove(&id);
        }
    }
    // Links copies and versions of the same document to each other.
    doc.trailer.remove(b"ID");

    for object in doc.objects.values_mut() {
        clean_object(object, &mut note);
    }
    // Drops what the removals above left without a reference.
    doc.prune_objects();
    if has_earlier_versions(data) {
        note("Earlier saved versions");
    }

    if removed.is_empty() {
        return PdfOutcome::NothingFound;
    }

    let mut out = Vec::with_capacity(data.len());
    if doc.save_to(&mut out).is_err() {
        return UNREADABLE;
    }
    // Never hand on a damaged document, or claim a removal that did not happen.
    match Document::load_mem(&out) {
        Ok(check) if check.get_pages().len() == pages && !check.trailer.has(b"Info") => {
            PdfOutcome::Cleaned { data: out, removed }
        }
        _ => UNREADABLE,
    }
}

fn is_signature(object: &Object) -> bool {
    object
        .as_dict()
        .is_ok_and(|dict| dict.has(b"ByteRange") && dict.has(b"Contents"))
}

fn clean_object(object: &mut Object, note: &mut impl FnMut(&str)) {
    match object {
        Object::Dictionary(dict) => clean_dictionary(dict, note),
        Object::Stream(stream) => {
            // A photo placed in a PDF usually keeps its own EXIF, including the location.
            let is_jpeg = matches!(
                stream.dict.get(b"Filter").and_then(Object::as_name),
                Ok(b"DCTDecode")
            );
            if is_jpeg {
                if let Ok((clean, _, true)) = strip_jpeg(&stream.content) {
                    stream.set_content(clean);
                    note("Hidden details in embedded photos");
                }
            }
            clean_dictionary(&mut stream.dict, note)
        }
        Object::Array(items) => {
            for item in items {
                clean_object(item, note);
            }
        }
        _ => {}
    }
}

fn clean_dictionary(dict: &mut Dictionary, note: &mut impl FnMut(&str)) {
    for (key, label) in [
        (&b"Metadata"[..], "PDF XMP metadata stream packet"),
        (b"PieceInfo", "Editor data (PieceInfo)"),
        (b"LastModified", "Modification date"),
        (b"Thumb", "Page thumbnails"),
    ] {
        if dict.remove(key).is_some() {
            note(label);
        }
    }

    // Comments and highlights name their author. In a form field /T is the field's own name.
    let subtype = dict.get(b"Subtype").and_then(Object::as_name).ok();
    let is_comment = dict.has(b"Rect") && subtype.is_some_and(|name| name != b"Widget");
    if is_comment {
        for key in [&b"T"[..], b"M", b"CreationDate", b"NM"] {
            if dict.remove(key).is_some() {
                note("Comment authors and dates");
            }
        }
    }

    for (_, value) in dict.iter_mut() {
        clean_object(value, note);
    }
}

/// Editors can append changes and leave the old version in the file.
fn has_earlier_versions(data: &[u8]) -> bool {
    let count = |needle: &[u8]| data.windows(needle.len()).filter(|w| *w == needle).count();
    // A linearised file has a second table for fast web viewing, not for an older version.
    let linearised = data[..data.len().min(1024)]
        .windows(11)
        .any(|w| w == b"/Linearized");
    count(b"startxref") > if linearised { 2 } else { 1 }
}
