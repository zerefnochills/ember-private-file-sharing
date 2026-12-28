// Test harness: verifies web receiver decryption against testvectors/drop-v1.json

import fs from 'fs';
import path from 'path';
import { fileURLToPath } from 'url';
import {
    initSodium,
    deriveContentKey,
    decryptDrop,
    DropOpener,
    parseLink,
    unwrapKey,
    hexToBytes,
    bytesToHex
} from './crypto.js';

import { crc32, planBundle, readBundle } from './bundle.js';

const __filename = fileURLToPath(import.meta.url);
const __dirname = path.dirname(__filename);

async function main() {
    console.log('=== Web Receiver Test Vector Verification ===');
    const sodium = await initSodium();
    console.log('libsodium initialized successfully.');

    const vectorPath = path.resolve(__dirname, '../testvectors/drop-v1.json');
    const vectorJson = JSON.parse(fs.readFileSync(vectorPath, 'utf8'));

    let passed = 0;
    let failed = 0;

    // 1. Verify decrypt cases
    console.log(`\nRunning ${vectorJson.decrypt_cases.length} decrypt test cases...`);
    for (const testCase of vectorJson.decrypt_cases) {
        try {
            const masterKey = hexToBytes(testCase.K_hex);
            const contentKey = deriveContentKey(masterKey);
            const ciphertext = hexToBytes(testCase.ciphertext_hex);

            const { metadata, content } = decryptDrop(contentKey, ciphertext);

            if (metadata.kind !== testCase.expect.kind) {
                throw new Error(`kind mismatch: expected ${testCase.expect.kind}, got ${metadata.kind}`);
            }
            if (testCase.expect.name && metadata.name !== testCase.expect.name) {
                throw new Error(`name mismatch: expected ${testCase.expect.name}, got ${metadata.name}`);
            }
            if (metadata.size !== testCase.expect.size) {
                throw new Error(`size mismatch: expected ${testCase.expect.size}, got ${metadata.size}`);
            }

            const contentHex = bytesToHex(content);
            if (contentHex !== testCase.expect.content_hex) {
                throw new Error(`content mismatch on case ${testCase.name}`);
            }

            console.log(`  [OK] Decrypt: ${testCase.name} (${metadata.size} bytes)`);
            passed++;
        } catch (e) {
            console.error(`  [FAIL] Decrypt: ${testCase.name}: ${e.message}`);
            failed++;
        }
    }

    // The same drops, arriving in pieces of every awkward size, and damaged in transit
    const inPieces = (key, ciphertext, size) => {
        const pieces = [];
        const opener = new DropOpener(key, piece => pieces.push(piece.slice()));
        for (let at = 0; at < ciphertext.length; at += size) opener.push(ciphertext.subarray(at, at + size));
        const metadata = opener.finish();
        return { metadata, content: Buffer.concat(pieces) };
    };
    const throws = work => {
        try {
            work();
            return false;
        } catch {
            return true;
        }
    };
    try {
        for (const testCase of vectorJson.decrypt_cases) {
            const key = deriveContentKey(hexToBytes(testCase.K_hex));
            const ciphertext = hexToBytes(testCase.ciphertext_hex);
            for (const size of [23, 24, 4113, 4137, 65537, 1048576, 1048593, 1048594]) {
                if (inPieces(key, ciphertext, size).content.toString('hex') !== testCase.expect.content_hex) throw new Error(`${testCase.name} in pieces of ${size}`);
            }
            const damaged = {
                'cut by one byte': ciphertext.subarray(0, -1),
                'only the metadata': ciphertext.subarray(0, 4137),
                'one byte more': Buffer.concat([ciphertext, Buffer.from([0])]),
                'a second time at the end': Buffer.concat([ciphertext, ciphertext.subarray(24)]),
                'last byte changed': ciphertext.map((byte, i) => (i === ciphertext.length - 1 ? byte ^ 1 : byte)),
                'header changed': ciphertext.map((byte, i) => (i === 0 ? byte ^ 1 : byte)),
            };
            for (const [what, bytes] of Object.entries(damaged)) {
                if (!throws(() => inPieces(key, bytes, 1048593))) throw new Error(`${testCase.name}, ${what}, was accepted`);
            }
        }
        const { K_hex: K, ciphertext_hex: hex } = vectorJson.decrypt_cases[0];
        const opener = new DropOpener(deriveContentKey(hexToBytes(K)), () => {});
        if (!throws(() => opener.push(hexToBytes(hex).fill(1, 30, 40))) && !throws(() => opener.finish())) throw new Error('damage was missed');
        if (!throws(() => opener.push(hexToBytes(hex))) || !throws(() => opener.finish())) throw new Error('a failed opener went on');
        console.log('  [OK] Decrypt: in pieces of any size, and refused when damaged');
        passed++;
    } catch (e) {
        console.error(`  [FAIL] In pieces: ${e.message}`);
        failed++;
    }

    // 2. Verify wrap cases
    console.log(`\nRunning ${vectorJson.wrap_cases.length} passphrase wrap test cases...`);
    for (const testCase of vectorJson.wrap_cases) {
        try {
            // Test 1: parse base64url payload
            const parsed = parseLink(testCase.payload_b64url);
            if (!parsed.isProtected) {
                throw new Error('Expected isProtected=true');
            }

            // Test 2: unwrap key
            const unwrappedKey = unwrapKey(parsed.wrapParams, testCase.passphrase_utf8);
            const unwrappedHex = bytesToHex(unwrappedKey);

            if (unwrappedHex !== testCase.K_hex) {
                throw new Error(`Unwrapped key mismatch: expected ${testCase.K_hex}, got ${unwrappedHex}`);
            }

            // Test 3: wrong passphrase must fail
            let wrongFailed = false;
            try {
                unwrapKey(parsed.wrapParams, testCase.passphrase_utf8 + '_wrong');
            } catch {
                wrongFailed = true;
            }
            if (!wrongFailed) {
                throw new Error('Wrong passphrase did not throw an error');
            }

            console.log(`  [OK] Wrap: ${testCase.name}`);
            passed++;
        } catch (e) {
            console.error(`  [FAIL] Wrap: ${testCase.name}: ${e.message}`);
            failed++;
        }
    }

    // 3. Verify negative cases from testvectors
    console.log(`\nRunning ${vectorJson.negative_cases.length} negative test cases from testvectors...`);
    for (const negCase of vectorJson.negative_cases) {
        try {
            if (negCase.ciphertext_hex) {
                const masterKey = hexToBytes(negCase.K_hex);
                const contentKey = deriveContentKey(masterKey);
                const ciphertext = hexToBytes(negCase.ciphertext_hex);
                let rejected = false;
                try {
                    decryptDrop(contentKey, ciphertext);
                } catch {
                    rejected = true;
                }
                if (!rejected) {
                    throw new Error(`Negative case ${negCase.name} unexpectedly succeeded`);
                }
            } else if (negCase.payload_b64url) {
                let rejected = false;
                try {
                    parseLink(negCase.payload_b64url);
                } catch {
                    rejected = true;
                }
                if (!rejected) {
                    throw new Error(`Negative case ${negCase.name} unexpectedly succeeded`);
                }
            }
            console.log(`  [OK] Negative: ${negCase.name} rejected correctly`);
            passed++;
        } catch (e) {
            console.error(`  [FAIL] Negative: ${negCase.name}: ${e.message}`);
            failed++;
        }
    }

    // 4. Several files in one drop
    try {
        const vector = JSON.parse(fs.readFileSync(path.resolve(__dirname, '../testvectors/bundle-v1.json'), 'utf8'));
        const { metadata, content } = decryptDrop(deriveContentKey(hexToBytes(vector.K_hex)), hexToBytes(vector.ciphertext_hex));
        const equal = (a, b, what) => {
            if (a !== b) throw new Error(`${what} differs`);
        };
        equal(metadata.bundle, 1, 'bundle version');
        equal(metadata.name, `${vector.title}.zip`, 'title');
        equal(bytesToHex(content), vector.content_hex, 'content');
        const files = await readBundle(new Blob([content]));
        for (const file of files) file.bytes = new Uint8Array(await file.blob.arrayBuffer());
        equal(files.length, vector.files.length, 'number of files');
        files.forEach((file, i) => {
            equal(file.name, vector.files[i].name, 'name');
            equal(bytesToHex(file.bytes), vector.files[i].content_hex, file.name);
        });
        const plan = planBundle(files.map(({ name, bytes }) => ({ name, size: bytes.length, crc32: crc32(bytes) })));
        const written = plan.headers.map((header, i) => bytesToHex(header) + vector.files[i].content_hex).join('') + bytesToHex(plan.trailer);
        equal(written, vector.content_hex, 'written bundle');
        const refused = vector.refused_content_hex.map(hexToBytes);
        // Any changed byte outside the files is refused, and inside a file the checksum notices.
        for (let i = 0; i < content.length; i++) refused.push(content.map((byte, at) => (at === i ? byte ^ 1 : byte)));
        for (const bad of refused) {
            let accepted = true;
            try {
                await readBundle(new Blob([bad]));
            } catch {
                accepted = false;
            }
            if (accepted) throw new Error('a damaged bundle was accepted');
        }
        console.log(`  [OK] Bundle: ${files.length} files, ${refused.length} damaged versions refused`);
        passed++;
    } catch (e) {
        console.error(`  [FAIL] Bundle: ${e.message}`);
        failed++;
    }

    console.log(`\nResults: ${passed} passed, ${failed} failed.`);
    if (failed > 0) {
        process.exit(1);
    }
}

main().catch(err => {
    console.error('Fatal error:', err);
    process.exit(1);
});
