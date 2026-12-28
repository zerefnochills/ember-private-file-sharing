//! Several files in one drop: the layout, what is refused, and the shared vectors.

use std::io::Cursor;
use std::path::PathBuf;

use ember_core::{
    bundle_names, crc32, decrypt_drop, decrypt_drop_parts, encrypt_drop, encrypt_drop_to_parts,
    plan_bundle, read_bundle, BundleEntry, DropMetadata, SecretKey, MAX_BUNDLE_FILES,
};

fn entry(name: &str, content: &[u8]) -> BundleEntry {
    BundleEntry {
        name: name.into(),
        size: content.len() as u64,
        crc32: crc32(content),
    }
}

fn build(files: &[(&str, Vec<u8>)]) -> Vec<u8> {
    let entries: Vec<_> = files.iter().map(|(n, c)| entry(n, c)).collect();
    let plan = plan_bundle(&entries).unwrap();
    let mut out = Vec::new();
    for (header, (_, content)) in plan.headers.iter().zip(files) {
        out.extend_from_slice(header);
        out.extend_from_slice(content);
    }
    out.extend_from_slice(&plan.trailer);
    assert_eq!(out.len() as u64, plan.total_len);
    out
}

fn sample() -> Vec<(&'static str, Vec<u8>)> {
    vec![
        ("Facade.jpg", (0..=255).cycle().take(70_000).collect()),
        ("empty.txt", vec![]),
        ("नमस्ते é.pdf", b"%PDF-1.7 sample".to_vec()),
    ]
}

fn read(bytes: &[u8]) -> Result<Vec<(String, Vec<u8>)>, ember_core::EmberError> {
    let items = read_bundle(&mut Cursor::new(bytes), bytes.len() as u64)?;
    Ok(items
        .into_iter()
        .map(|item| {
            let start = item.offset as usize;
            let content = bytes[start..start + item.entry.size as usize].to_vec();
            assert_eq!(crc32(&content), item.entry.crc32);
            (item.entry.name, content)
        })
        .collect())
}

#[test]
fn files_come_back_in_order_and_unchanged() {
    let files = sample();
    let found = read(&build(&files)).unwrap();
    assert_eq!(found.len(), files.len());
    for ((name, content), (expected_name, expected)) in found.iter().zip(&files) {
        assert_eq!(name, expected_name);
        assert_eq!(content, expected);
    }
}

#[test]
fn a_bundle_travels_through_the_unchanged_drop_format() {
    let content = build(&sample());
    let key = SecretKey::generate();
    let metadata = DropMetadata::new_bundle("Studio assets", content.len() as u64, 3, true, 1, 2);
    let parts = encrypt_drop_to_parts(&key, &metadata, &content).unwrap();
    let (received, plain) = decrypt_drop_parts(&key, &parts).unwrap();
    assert!(received.is_bundle());
    assert_eq!(received.files, Some(3));
    assert_eq!(received.bundle_title(), "Studio assets");
    assert_eq!(read(&plain).unwrap().len(), 3);
}

/// The previous release's record had no bundle fields. Its clients must see a plain file, and
/// a single file sent now must be exactly what it was before.
#[test]
fn older_clients_see_an_ordinary_zip_and_single_files_do_not_change() {
    #[derive(serde::Deserialize)]
    #[allow(dead_code)]
    struct OldMetadata {
        v: u32,
        kind: String,
        name: String,
        mime: String,
        size: u64,
        burn: bool,
        created: u64,
        expires: u64,
    }
    let bundle = serde_json::to_string(&DropMetadata::new_bundle("A", 10, 2, false, 1, 2)).unwrap();
    let old: OldMetadata = serde_json::from_str(&bundle).unwrap();
    assert_eq!(
        (old.kind.as_str(), old.name.as_str(), old.mime.as_str()),
        ("file", "A.zip", "application/zip")
    );

    let single = serde_json::to_string(&DropMetadata::new_file(
        "a.jpg",
        "image/jpeg",
        3,
        true,
        1,
        2,
    ))
    .unwrap();
    assert_eq!(
        single,
        r#"{"v":1,"kind":"file","name":"a.jpg","mime":"image/jpeg","size":3,"burn":true,"created":1,"expires":2}"#
    );
}

/// Every single changed bit of the structure must be noticed. The files themselves are covered
/// by the encryption and by the checksum.
#[test]
fn any_change_to_the_structure_is_refused() {
    let files = vec![("a.txt", b"hello".to_vec()), ("b.txt", b"world!".to_vec())];
    let good = build(&files);
    let content = |at: usize| {
        let first = 30 + 5;
        let second = first + 5 + 30 + 5;
        (first..first + 5).contains(&at) || (second..second + 6).contains(&at)
    };
    for at in 0..good.len() {
        if content(at) {
            continue;
        }
        for bit in 0..8 {
            let mut bad = good.clone();
            bad[at] ^= 1 << bit;
            // A changed name or checksum in one place must disagree with the other place.
            assert!(
                read_bundle(&mut Cursor::new(&bad), bad.len() as u64).is_err(),
                "byte {at}, bit {bit}"
            );
        }
    }
    for cut in 0..good.len() {
        assert!(read_bundle(&mut Cursor::new(&good[..cut]), cut as u64).is_err());
    }
    let mut longer = good.clone();
    longer.push(0);
    assert!(read_bundle(&mut Cursor::new(&longer), longer.len() as u64).is_err());
    let mut in_front = vec![0u8];
    in_front.extend_from_slice(&good);
    assert!(read_bundle(&mut Cursor::new(&in_front), in_front.len() as u64).is_err());
}

#[test]
fn unsafe_names_and_impossible_sizes_are_refused() {
    for name in [
        "",
        " ",
        ".",
        "..",
        "../x",
        "a/b",
        "a\\b",
        "a\nb",
        "a\0b",
        &"x".repeat(256),
    ] {
        assert!(plan_bundle(&[entry(name, b"")]).is_err(), "{name:?}");
    }
    assert!(plan_bundle(&[entry("a.txt", b""), entry("A.TXT", b"")]).is_err());
    assert!(plan_bundle(&[]).is_err());
    let huge = BundleEntry {
        name: "a".into(),
        size: u64::MAX,
        crc32: 0,
    };
    assert!(plan_bundle(&[huge]).is_err());
    let half = |n: &str| BundleEntry {
        name: n.into(),
        size: 600 << 20,
        crc32: 0,
    };
    assert!(plan_bundle(&[half("a"), half("b")]).is_err());
}

#[test]
fn names_from_anywhere_fit_together() {
    let long = format!("{}.jpeg", "é".repeat(200));
    let names = bundle_names(&[
        "photo.jpg",
        "PHOTO.jpg",
        "photo.jpg",
        "/etc/passwd",
        "..",
        "",
        "CON.txt",
        "invoice\u{202E}fdp.exe",
        ".hidden",
        &long,
        &long,
    ]);
    assert_eq!(&names[..3], ["photo.jpg", "PHOTO (2).jpg", "photo (3).jpg"]);
    assert_eq!(names[3], "passwd");
    assert_eq!(names[6], "_CON.txt");
    assert!(!names[7].contains('\u{202E}'));
    assert!(names.iter().all(|n| n.len() <= 255 && !n.is_empty()));
    let entries: Vec<_> = names.iter().map(|n| entry(n, b"x")).collect();
    plan_bundle(&entries).unwrap();
}

/// Tools that know nothing about Ember must be able to open what older clients save.
#[test]
fn other_programs_can_open_a_bundle() {
    let files: Vec<(String, Vec<u8>)> = (0..MAX_BUNDLE_FILES)
        .map(|i| (format!("файл {i}.bin"), vec![i as u8; i * 1_000]))
        .collect();
    let borrowed: Vec<_> = files.iter().map(|(n, c)| (n.as_str(), c.clone())).collect();
    let path = std::env::temp_dir().join(format!("ember-bundle-{}.zip", std::process::id()));
    std::fs::write(&path, build(&borrowed)).unwrap();
    let script = "import sys,zipfile\nz=zipfile.ZipFile(sys.argv[1])\nassert z.testzip() is None\nassert [i.filename for i in z.infolist()]==['файл %d.bin'%i for i in range(20)]\nassert all(z.read(i)==bytes([n])*(n*1000) for n,i in enumerate(z.infolist()))\n";
    let result = std::process::Command::new("python3")
        .args(["-c", script])
        .arg(&path)
        .output();
    let _ = std::fs::remove_file(&path);
    match result {
        Ok(output) => assert!(
            output.status.success(),
            "{}",
            String::from_utf8_lossy(&output.stderr)
        ),
        Err(_) => eprintln!("python3 is not installed; skipped"),
    }
}

fn vector_path() -> PathBuf {
    PathBuf::from(env!("CARGO_MANIFEST_DIR")).join("../testvectors/bundle-v1.json")
}

fn hex(bytes: &[u8]) -> String {
    bytes.iter().map(|b| format!("{b:02x}")).collect()
}

fn unhex(text: &str) -> Vec<u8> {
    (0..text.len())
        .step_by(2)
        .map(|i| u8::from_str_radix(&text[i..i + 2], 16).unwrap())
        .collect()
}

/// Run with EMBER_WRITE_VECTORS=1 after a deliberate change of the layout.
#[test]
fn shared_vectors_pass() {
    if std::env::var_os("EMBER_WRITE_VECTORS").is_some() {
        let files = vec![
            ("Brief.pdf", b"%PDF-1.7 sample".to_vec()),
            ("empty.txt", vec![]),
            ("नमस्ते é.txt", "नमस्ते".as_bytes().to_vec()),
        ];
        let content = build(&files);
        let mut key_bytes = [0u8; 32];
        for (i, byte) in key_bytes.iter_mut().enumerate() {
            *byte = i as u8;
        }
        let key = SecretKey::from_bytes(key_bytes);
        let metadata = DropMetadata::new_bundle(
            "Studio assets",
            content.len() as u64,
            3,
            true,
            1_800_000_000,
            1_800_021_600,
        );
        let mut repeated = content.clone();
        let end = repeated.len();
        repeated[end - 1] = 1;
        let vector = serde_json::json!({
            "version": 1,
            "note": "A bundle is the content of an ordinary file drop. See docs/protocol-spec.md section 4.4.",
            "title": "Studio assets",
            "files": files.iter().map(|(n, c)| serde_json::json!({"name": n, "content_hex": hex(c), "crc32": crc32(c)})).collect::<Vec<_>>(),
            "content_hex": hex(&content),
            "K_hex": hex(&key_bytes),
            "ciphertext_hex": hex(&encrypt_drop(&key, &metadata, &content).unwrap()),
            "refused_content_hex": [hex(&content[1..]), hex(&content[..end - 1]), hex(&repeated), hex(b"PK\x05\x06"), ""],
        });
        std::fs::write(
            vector_path(),
            serde_json::to_string_pretty(&vector).unwrap() + "\n",
        )
        .unwrap();
    }
    let vector: serde_json::Value =
        serde_json::from_str(&std::fs::read_to_string(vector_path()).unwrap()).unwrap();
    let files: Vec<(String, Vec<u8>)> = vector["files"]
        .as_array()
        .unwrap()
        .iter()
        .map(|f| {
            (
                f["name"].as_str().unwrap().into(),
                unhex(f["content_hex"].as_str().unwrap()),
            )
        })
        .collect();
    let borrowed: Vec<_> = files.iter().map(|(n, c)| (n.as_str(), c.clone())).collect();
    let content = unhex(vector["content_hex"].as_str().unwrap());
    assert_eq!(build(&borrowed), content);
    assert_eq!(read(&content).unwrap(), files);

    let key: [u8; 32] = unhex(vector["K_hex"].as_str().unwrap()).try_into().unwrap();
    let (metadata, plain) = decrypt_drop(
        &SecretKey::from_bytes(key),
        &unhex(vector["ciphertext_hex"].as_str().unwrap()),
    )
    .unwrap();
    assert!(metadata.is_bundle());
    assert_eq!(metadata.bundle_title(), vector["title"].as_str().unwrap());
    assert_eq!(plain, content);
    for refused in vector["refused_content_hex"].as_array().unwrap() {
        assert!(read(&unhex(refused.as_str().unwrap())).is_err());
    }
}
