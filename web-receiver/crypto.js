// Ember Drop Format v1 Decryption Primitives (JavaScript / libsodium.js)
// Implements client-side decryption for Ember web receiver.

import sodium from 'libsodium-wrappers-sumo';

export async function initSodium() {
    await sodium.ready;
    return sodium;
}

export const KDF_CONTEXT = 'EMBERv1_';
export const SUBKEY_ID_CONTENT = 1;
export const CHUNK_SIZE = 1048576; // 1 MiB
export const METADATA_RECORD_SIZE = 4096;
export const MAX_CONTENT_BYTES = 2 ** 30;

export const AD_DROP = 'ember-drop-v1';

/**
 * Parses an Ember share link URL or hash fragment.
 */
export function parseLink(urlOrFragment) {
    let fragment = '';
    let blobId = '';

    if (urlOrFragment.includes('#')) {
        const parts = urlOrFragment.split('#');
        fragment = parts[1];
        const pathParts = parts[0].split('/');
        blobId = pathParts[pathParts.length - 1];
    } else if (urlOrFragment.startsWith('#')) {
        fragment = urlOrFragment.slice(1);
    } else {
        fragment = urlOrFragment;
    }

    // Decode base64url payload
    const raw = fromBase64Url(fragment);
    if (raw.length < 2) {
        throw new Error('Link payload too short');
    }

    const version = raw[0];
    if (version !== 1) {
        throw new Error(`Unsupported protocol version: ${version} (upgrade required)`);
    }

    const flags = raw[1];
    if ((flags & ~0x01) !== 0) {
        throw new Error(`Unsupported flag bits: 0x${flags.toString(16)}`);
    }

    const isProtected = (flags & 0x01) !== 0;

    if (!isProtected) {
        if (raw.length !== 34) {
            throw new Error(`Invalid unprotected payload length: expected 34 bytes, got ${raw.length}`);
        }
        const masterKey = raw.slice(2, 34);
        return {
            version,
            isProtected: false,
            blobId,
            masterKey
        };
    } else {
        if (raw.length !== 95) {
            throw new Error(`Invalid protected payload length: expected 95 bytes, got ${raw.length}`);
        }
        const ops = raw[2];
        const view = new DataView(raw.buffer, raw.byteOffset, raw.byteLength);
        const memKib = view.getUint32(3, false); // big-endian
        const salt = raw.slice(7, 23); // 16 bytes
        const nonce = raw.slice(23, 47); // 24 bytes
        const ciphertext = raw.slice(47, 95); // 48 bytes (32 key + 16 poly1305)
        const ad = raw.slice(0, 23); // 23 bytes prefix (version, flags, ops, mem_kib, salt)

        if (ops < 1 || ops > 10) {
            throw new Error(`Passphrase ops parameter ${ops} outside allowed range [1, 10]`);
        }
        if (memKib < 8192 || memKib > 262144) {
            throw new Error(`Passphrase mem_kib parameter ${memKib} outside allowed range [8192, 262144]`);
        }

        return {
            version,
            isProtected: true,
            blobId,
            wrapParams: {
                ops,
                memKib,
                salt,
                nonce,
                ciphertext,
                ad
            }
        };
    }
}

/**
 * Unwraps a passphrase-protected master key using Argon2id and XChaCha20-Poly1305.
 */
export function unwrapKey(wrapParams, passphrase) {
    const { ops, memKib, salt, nonce, ciphertext, ad } = wrapParams;
    const memBytes = memKib * 1024;

    // Derive K_wrap with Argon2id
    const kWrap = sodium.crypto_pwhash(
        32,
        passphrase,
        salt,
        ops,
        memBytes,
        sodium.crypto_pwhash_ALG_ARGON2ID13
    );

    // Decrypt master key K with XChaCha20-Poly1305-IETF using authenticated prefix AD
    try {
        const masterKey = sodium.crypto_aead_xchacha20poly1305_ietf_decrypt(
            null,
            ciphertext,
            ad,
            nonce,
            kWrap
        );
        return masterKey;
    } catch {
        throw new Error('Authentication failed: incorrect passphrase or corrupted key wrap');
    }
}

/**
 * Derives the 32-byte drop content subkey (id 1) using BLAKE2b KDF.
 */
export function deriveContentKey(masterKey) {
    return sodium.crypto_kdf_derive_from_key(
        32,
        SUBKEY_ID_CONTENT,
        KDF_CONTEXT,
        masterKey
    );
}

/**
 * Opens a drop while it arrives, holding at most one encrypted chunk at a time.
 *
 * [onContent] gets each piece of the content once its own tag has been verified. A piece says
 * nothing about the rest: until finish() returns, the drop can still turn out to be cut short,
 * so nothing may be shown, saved or reported as opened before that. After any error the opener
 * is dead, and everything it gave out has to be thrown away.
 */
export class DropOpener {
    #key;
    #onContent;
    #state = null;
    #waiting = new Uint8Array(0);
    #metadata = null;
    #received = 0;
    #sawFinal = false;
    #dead = false;

    constructor(contentKey, onContent) {
        this.#key = contentKey;
        this.#onContent = onContent;
    }

    /** The next bytes of the ciphertext, cut anywhere. */
    push(bytes) {
        this.#guard(() => {
            let rest = bytes;
            for (;;) {
                const length = this.#nextLength();
                if (this.#waiting.length + rest.length < length) break;
                const missing = length - this.#waiting.length;
                // Whole chunks are used where they are. Only a chunk cut in two is put together.
                const chunk = this.#waiting.length ? join(this.#waiting, rest.subarray(0, missing)) : rest.subarray(0, length);
                this.#waiting = new Uint8Array(0);
                rest = rest.subarray(missing);
                this.#open(chunk);
            }
            if (rest.length) this.#waiting = join(this.#waiting, rest);
        });
    }

    /** All bytes have been pushed. Returns the metadata, or throws when anything is missing. */
    finish() {
        return this.#guard(() => {
            if (!this.#metadata) {
                throw new Error('Ciphertext too short for header and metadata record');
            }
            if (this.#waiting.length) {
                const last = this.#waiting;
                this.#waiting = new Uint8Array(0);
                this.#open(last);
            }
            if (!this.#sawFinal) {
                throw new Error('Cipherstream ended prematurely without FINAL tag');
            }
            if (this.#metadata.size > this.#received) {
                throw new Error(`Size mismatch: stated content size (${this.#metadata.size}) exceeds decrypted length (${this.#received})`);
            }
            this.#dead = true;
            return this.#metadata;
        });
    }

    #guard(work) {
        if (this.#dead) throw new Error('This drop can no longer be read');
        try {
            return work();
        } catch (error) {
            this.#dead = true;
            throw error;
        }
    }

    #nextLength() {
        if (!this.#state) return sodium.crypto_secretstream_xchacha20poly1305_HEADERBYTES;
        return (this.#metadata ? CHUNK_SIZE : METADATA_RECORD_SIZE) + sodium.crypto_secretstream_xchacha20poly1305_ABYTES;
    }

    #open(chunk) {
        if (!this.#state) {
            this.#state = sodium.crypto_secretstream_xchacha20poly1305_init_pull(chunk, this.#key);
            return;
        }
        if (this.#sawFinal) {
            throw new Error('Unexpected trailing bytes after FINAL chunk');
        }
        const pull = sodium.crypto_secretstream_xchacha20poly1305_pull(this.#state, chunk, AD_DROP);
        if (!pull) {
            throw new Error('Authentication failed');
        }
        this.#sawFinal = pull.tag === sodium.crypto_secretstream_xchacha20poly1305_TAG_FINAL;
        if (!this.#metadata) {
            this.#metadata = readMetadata(pull.message);
            return;
        }
        // What lies beyond the stated size is padding, and has to be zero.
        const content = Math.min(pull.message.length, Math.max(0, this.#metadata.size - this.#received));
        for (let i = content; i < pull.message.length; i++) {
            if (pull.message[i] !== 0) {
                throw new Error('Invalid padding: non-zero byte in content padding region');
            }
        }
        this.#received += pull.message.length;
        if (content) this.#onContent(pull.message.subarray(0, content));
    }
}

function join(a, b) {
    const both = new Uint8Array(a.length + b.length);
    both.set(a);
    both.set(b, a.length);
    return both;
}

/** Layout: u32 big-endian json_len || json (UTF-8) || zero padding up to 4096. */
function readMetadata(record) {
    if (record.length !== METADATA_RECORD_SIZE) {
        throw new Error(`Unexpected metadata record size: ${record.length}`);
    }
    const jsonLen = new DataView(record.buffer, record.byteOffset, record.byteLength).getUint32(0, false);
    if (jsonLen > METADATA_RECORD_SIZE - 4) {
        throw new Error(`Declared JSON length ${jsonLen} exceeds limit 4092`);
    }
    for (let i = 4 + jsonLen; i < METADATA_RECORD_SIZE; i++) {
        if (record[i] !== 0) {
            throw new Error(`Invalid padding in metadata record at offset ${i}`);
        }
    }
    const metadata = JSON.parse(new TextDecoder('utf-8', { fatal: true }).decode(record.subarray(4, 4 + jsonLen)));
    // docs/protocol-spec.md section 4.3, rule 4
    if (!Number.isSafeInteger(metadata?.size) || metadata.size < 0 || metadata.size > MAX_CONTENT_BYTES) {
        throw new Error('Invalid content size in metadata record');
    }
    return metadata;
}

/** A whole drop at once, for small ones and the test vectors. The same code as above. */
export function decryptDrop(contentKey, ciphertext) {
    let content = new Uint8Array(0);
    const opener = new DropOpener(contentKey, piece => { content = join(content, piece); });
    opener.push(ciphertext);
    return { metadata: opener.finish(), content };
}

/**
 * Base64url decode helper.
 */
export function fromBase64Url(str) {
    let base64 = str.replace(/-/g, '+').replace(/_/g, '/');
    while (base64.length % 4 !== 0) {
        base64 += '=';
    }
    const binary = atob(base64);
    const bytes = new Uint8Array(binary.length);
    for (let i = 0; i < binary.length; i++) {
        bytes[i] = binary.charCodeAt(i);
    }
    return bytes;
}

/**
 * Hex to Uint8Array helper.
 */
export function hexToBytes(hex) {
    const bytes = new Uint8Array(hex.length / 2);
    for (let i = 0; i < hex.length; i += 2) {
        bytes[i / 2] = parseInt(hex.substring(i, i + 2), 16);
    }
    return bytes;
}

/**
 * Uint8Array to hex helper.
 */
export function bytesToHex(bytes) {
    return Array.from(bytes)
        .map(b => b.toString(16).padStart(2, '0'))
        .join('');
}
