//! The existing Rust core behind a few plain functions that a page can call. Written to answer
//! questions about speed, memory and size, not to be used: there is one global output buffer, the
//! interface is not memory safe towards a careless caller, and it has not been reviewed.

use ember_core::{
    decode_payload, read_bundle, unwrap_key, DropDecryptStream, DropEncryptStream, DropMetadata,
    LinkPayload, SecretKey,
};
use std::cell::RefCell;
use std::io::Cursor;

thread_local! {
    static OUT: RefCell<Vec<u8>> = const { RefCell::new(Vec::new()) };
}

/// Keeps the result where the page can read it, and returns its length. -1 stands for "refused".
fn give<E>(result: Result<Vec<u8>, E>) -> i32 {
    match result {
        Ok(bytes) => OUT.with(|out| {
            let len = bytes.len() as i32;
            *out.borrow_mut() = bytes;
            len
        }),
        Err(_) => -1,
    }
}

unsafe fn bytes<'a>(at: *const u8, len: usize) -> &'a [u8] {
    std::slice::from_raw_parts(at, len)
}

unsafe fn key(at: *const u8) -> SecretKey {
    SecretKey::from_bytes(bytes(at, 32).try_into().unwrap())
}

#[no_mangle]
pub extern "C" fn out() -> *const u8 {
    OUT.with(|out| out.borrow().as_ptr())
}

#[no_mangle]
pub extern "C" fn take(len: usize) -> *mut u8 {
    Box::leak(vec![0u8; len].into_boxed_slice()).as_mut_ptr()
}

/// # Safety
/// `at` and `len` come from [`take`].
#[no_mangle]
pub unsafe extern "C" fn give_back(at: *mut u8, len: usize) {
    drop(Box::from_raw(std::ptr::slice_from_raw_parts_mut(at, len)));
}

/// Null when the first part is refused. The metadata is in the output buffer.
///
/// # Safety
/// The pointers are valid for the lengths.
#[no_mangle]
pub unsafe extern "C" fn open_start(k: *const u8, part0: *const u8, len: usize) -> *mut DropDecryptStream {
    match DropDecryptStream::new(&key(k), bytes(part0, len)) {
        Ok(stream) => {
            give(serde_json::to_vec(stream.metadata()));
            Box::into_raw(Box::new(stream))
        }
        Err(_) => std::ptr::null_mut(),
    }
}

/// # Safety
/// `stream` comes from [`open_start`].
#[no_mangle]
pub unsafe extern "C" fn open_part(stream: *mut DropDecryptStream, part: *const u8, len: usize) -> i32 {
    give((*stream).push_part(bytes(part, len)).map(|(plain, _)| plain))
}

/// # Safety
/// `stream` comes from [`open_start`] and is not used again.
#[no_mangle]
pub unsafe extern "C" fn open_finish(stream: *mut DropDecryptStream) -> i32 {
    give(Box::from_raw(stream).finish().map(|_| Vec::new()))
}

/// # Safety
/// The pointers are valid for the lengths.
#[no_mangle]
pub unsafe extern "C" fn seal_start(k: *const u8, json: *const u8, len: usize) -> *mut DropEncryptStream {
    let Ok(metadata) = serde_json::from_slice::<DropMetadata>(bytes(json, len)) else {
        return std::ptr::null_mut();
    };
    match DropEncryptStream::new(&key(k), &metadata) {
        Ok((stream, part0)) => {
            give::<()>(Ok(part0));
            Box::into_raw(Box::new(stream))
        }
        Err(_) => std::ptr::null_mut(),
    }
}

/// # Safety
/// `stream` comes from [`seal_start`].
#[no_mangle]
pub unsafe extern "C" fn seal_part(stream: *mut DropEncryptStream, plain: *const u8, len: usize) -> i32 {
    give((*stream).update(bytes(plain, len)).map(|parts| parts.concat()))
}

/// # Safety
/// `stream` comes from [`seal_start`] and is not used again.
#[no_mangle]
pub unsafe extern "C" fn seal_finish(stream: *mut DropEncryptStream) -> i32 {
    give(Box::from_raw(stream).finish().map(|parts| parts.concat()))
}

/// The key inside a protected link.
///
/// # Safety
/// The pointers are valid for the lengths.
#[no_mangle]
pub unsafe extern "C" fn unlock(link: *const u8, link_len: usize, pass: *const u8, pass_len: usize) -> i32 {
    let text = |at, len| std::str::from_utf8(bytes(at, len)).unwrap_or("");
    let Ok(payload) = decode_payload(text(link, link_len)) else {
        return -1;
    };
    match payload {
        LinkPayload::Unprotected(key) => give::<()>(Ok(key.as_bytes().to_vec())),
        LinkPayload::Protected(raw) => give(unwrap_key(&raw, text(pass, pass_len)).map(|key| key.as_bytes().to_vec())),
    }
}

/// The number of files, when the content is exactly a bundle.
///
/// # Safety
/// The pointer is valid for the length.
#[no_mangle]
pub unsafe extern "C" fn bundle(content: *const u8, len: usize) -> i32 {
    read_bundle(&mut Cursor::new(bytes(content, len)), len as u64).map_or(-1, |files| files.len() as i32)
}
