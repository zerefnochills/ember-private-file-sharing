// Runs the Rust core in Chromium: every test vector, its speed and memory next to libsodium, and
// whether both reach the same verdict about unusual transfers. See README.md.
//
//   node experiments/browser-core/run.mjs FOLDER_FROM_WASM_BINDGEN

import fs from 'node:fs/promises';
import http from 'node:http';
import path from 'node:path';
import { createRequire } from 'node:module';

const root = path.resolve(import.meta.dirname, '../..');
const need = createRequire(path.join(root, 'web-receiver', 'package.json'));
const { chromium } = need('playwright-core');
const esbuild = need('esbuild');
const built = path.resolve(process.argv[2] ?? '.');

const { outputFiles: [bundle] } = await esbuild.build({
    stdin: { contents: "export * from './crypto.js'; export { default as sodium } from 'libsodium-wrappers-sumo';", resolveDir: path.join(root, 'web-receiver') },
    bundle: true, format: 'esm', platform: 'browser', external: ['fs', 'path', 'crypto'], write: false,
});
const files = {
    '/': ['text/html', '<!doctype html><title>Experiment</title>'],
    '/js.js': ['text/javascript', bundle.contents],
    '/rust.js': ['text/javascript', await fs.readFile(path.join(built, 'browser_core_experiment.js'))],
    '/browser_core_experiment_bg.wasm': ['application/wasm', await fs.readFile(path.join(built, 'browser_core_experiment_bg.wasm'))],
    '/drop.json': ['application/json', await fs.readFile(path.join(root, 'testvectors', 'drop-v1.json'))],
    '/bundle.json': ['application/json', await fs.readFile(path.join(root, 'testvectors', 'bundle-v1.json'))],
};
const server = http.createServer((request, response) => {
    const [type, body] = files[request.url] ?? [];
    response.writeHead(type ? 200 : 404, { 'Content-Type': type ?? 'text/plain' }).end(body);
}).listen(0, '127.0.0.1');
await new Promise(done => server.once('listening', done));

const browser = await chromium.launch(process.env.EMBER_CHROME ? { executablePath: process.env.EMBER_CHROME } : { channel: 'chrome' });
const page = await browser.newPage();
page.on('pageerror', error => console.error(error));
await page.goto(`http://127.0.0.1:${server.address().port}/`);
const result = await page.evaluate(async () => {
    const js = await import('/js.js');
    const sodium = await js.initSodium();
    const wasm = await (await import('/rust.js')).default('/browser_core_experiment_bg.wasm');
    const { hexToBytes: bytes, bytesToHex: hex } = js;
    const CHUNK = 1048576;

    // The Rust side. Everything handed over is copied into its memory and freed afterwards.
    const lend = (inputs, work) => {
        const at = inputs.map(input => {
            const place = wasm.take(input.length);
            new Uint8Array(wasm.memory.buffer).set(input, place);
            return place;
        });
        try {
            return work(...at.flatMap((place, i) => [place, inputs[i].length]));
        } finally {
            at.forEach((place, i) => wasm.give_back(place, inputs[i].length));
        }
    };
    const out = length => {
        if (length < 0) throw new Error('refused');
        const at = wasm.out();
        return new Uint8Array(wasm.memory.buffer).slice(at, at + length);
    };
    const rust = {
        parts(ciphertext) {
            const parts = [ciphertext.subarray(0, 4137)];
            for (let at = 4137; at < ciphertext.length; at += CHUNK + 17) parts.push(ciphertext.subarray(at, at + CHUNK + 17));
            return parts;
        },
        open(key, ciphertext, onPiece) {
            const [first, ...rest] = Array.isArray(ciphertext) ? ciphertext : rust.parts(ciphertext);
            const stream = lend([key, first], (k, _, part, length) => wasm.open_start(k, part, length));
            if (!stream) throw new Error('refused');
            for (const part of rest) onPiece(out(lend([part], (at, length) => wasm.open_part(stream, at, length))));
            out(wasm.open_finish(stream));
        },
        seal(key, metadata, content, onPart) {
            const json = new TextEncoder().encode(JSON.stringify(metadata));
            const stream = lend([key, json], (k, _, at, length) => wasm.seal_start(k, at, length));
            if (!stream) throw new Error('refused');
            onPart(out(4137));
            for (let at = 0; at < content.length; at += CHUNK) {
                const sealed = out(lend([content.subarray(at, at + CHUNK)], (place, length) => wasm.seal_part(stream, place, length)));
                for (let i = 0; i < sealed.length; i += CHUNK + 17) onPart(sealed.slice(i, i + CHUNK + 17));
            }
            onPart(out(wasm.seal_finish(stream)));
        },
        unlock: (link, pass) => out(lend([link, pass].map(text => new TextEncoder().encode(text)), (...all) => wasm.unlock(...all))),
        bundle: content => lend([content], (at, length) => wasm.bundle(at, length)),
    };
    const refuses = work => {
        try {
            work();
            return false;
        } catch {
            return true;
        }
    };
    const both = pieces => {
        const all = new Uint8Array(pieces.reduce((sum, piece) => sum + piece.length, 0));
        let at = 0;
        for (const piece of pieces) {
            all.set(piece, at);
            at += piece.length;
        }
        return all;
    };

    // 1. Vectors
    const checks = {};
    const drop = await (await fetch('/drop.json')).json();
    for (const test of drop.decrypt_cases) {
        const pieces = [];
        rust.open(bytes(test.K_hex), bytes(test.ciphertext_hex), piece => pieces.push(piece));
        checks[`opens ${test.name}`] = hex(both(pieces)) === test.expect.content_hex;
    }
    const passphrases = () => {
        for (const test of drop.wrap_cases) checks[`unlocks ${test.name}`] = hex(rust.unlock(test.payload_b64url, test.passphrase_utf8)) === test.K_hex && refuses(() => rust.unlock(test.payload_b64url, 'wrong'));
    };
    for (const test of drop.negative_cases) {
        checks[`refuses ${test.name}`] = refuses(() => (test.ciphertext_hex ? rust.open(bytes(test.K_hex), bytes(test.ciphertext_hex), () => {}) : rust.unlock(test.payload_b64url, '')));
    }
    const several = await (await fetch('/bundle.json')).json();
    checks['reads the bundle'] = rust.bundle(bytes(several.content_hex)) === several.files.length;
    checks['refuses damaged bundles'] = several.refused_content_hex.every(content => rust.bundle(bytes(content)) < 0);

    // 2. 50 MB, less the space for the format, both ways
    const key = crypto.getRandomValues(new Uint8Array(32));
    const content = new Uint8Array(49 * CHUNK);
    for (let at = 0; at < content.length; at += 65536) crypto.getRandomValues(content.subarray(at, at + 65536));
    const digest = async data => hex(new Uint8Array(await crypto.subtle.digest('SHA-256', data)));
    const wanted = await digest(content);
    const metadata = { v: 1, kind: 'file', name: 'x', mime: 'application/octet-stream', size: content.length, burn: false, created: 1, expires: 2 };
    const median = times => times.sort((a, b) => a - b)[times.length >> 1];
    const timed = work => {
        const began = performance.now();
        work();
        return performance.now() - began;
    };
    const times = { seal: [], rust: [], js: [], argonRust: [], argonJs: [] };
    let parts;
    for (let i = 0; i < 5; i++) {
        times.seal.push(timed(() => {
            parts = [];
            rust.seal(key, metadata, content, part => { if (part.length) parts.push(part); });
        }));
    }
    const got = {};
    for (let i = 0; i < 5; i++) {
        let pieces = [];
        times.rust.push(timed(() => rust.open(key, parts, piece => pieces.push(piece))));
        got.rust = await digest(both(pieces));
        pieces = [];
        times.js.push(timed(() => {
            const opener = new js.DropOpener(js.deriveContentKey(key), piece => pieces.push(piece));
            for (const part of parts) opener.push(part);
            opener.finish();
        }));
        got.js = await digest(both(pieces));
    }
    checks['Rust in the browser seals, both open the same 49 MB'] = got.rust === wanted && got.js === wanted;
    // Before any passphrase, because this memory only ever grows.
    const streaming = [wasm.memory.buffer.byteLength, sodium.libsodium.HEAPU8.length];
    passphrases();
    const wrap = drop.wrap_cases[0];
    for (let i = 0; i < 3; i++) {
        times.argonRust.push(timed(() => rust.unlock(wrap.payload_b64url, wrap.passphrase_utf8)));
        times.argonJs.push(timed(() => js.unwrapKey(js.parseLink(wrap.payload_b64url).wrapParams, wrap.passphrase_utf8)));
    }

    // 3. Unusual transfers from a sender who knows the key. Do both sides agree?
    const T = { message: sodium.crypto_secretstream_xchacha20poly1305_TAG_MESSAGE, push: sodium.crypto_secretstream_xchacha20poly1305_TAG_PUSH, final: sodium.crypto_secretstream_xchacha20poly1305_TAG_FINAL };
    const make = (size, chunks, { firstTag = T.message, record = {} } = {}) => {
        const { state, header } = sodium.crypto_secretstream_xchacha20poly1305_init_push(js.deriveContentKey(key));
        const json = new TextEncoder().encode(JSON.stringify({ ...metadata, size, ...record }));
        const first = new Uint8Array(4096);
        new DataView(first.buffer).setUint32(0, json.length);
        first.set(json, 4);
        const push = (data, tag) => sodium.crypto_secretstream_xchacha20poly1305_push(state, data, js.AD_DROP, tag);
        return both([header, push(first, firstTag), ...chunks.map(([length, tag]) => push(new Uint8Array(length), tag))]);
    };
    const unusual = {
        'ordinary, for comparison': make(100, [[4096, T.final]]),
        'metadata is the last message': make(0, [], { firstTag: T.final }),
        'last chunk shorter than 4096 bytes': make(100, [[100, T.final]]),
        'more padding than the format has': make(100, [[65536, T.final]]),
        'a whole extra chunk of padding': make(100, [[CHUNK, T.message], [4096, T.final]]),
        'a tag the format does not use': make(CHUNK + 100, [[CHUNK, T.push], [CHUNK, T.final]]),
        'an unknown version in the metadata': make(100, [[4096, T.final]], { record: { v: 2 } }),
        'an unknown kind': make(100, [[4096, T.final]], { record: { kind: 'other' } }),
        'size is not a number': make('100', [[4096, T.final]]),
        'more than 1 GiB announced': make(2 ** 30 + 1, [[4096, T.final]]),
    };
    const verdicts = Object.entries(unusual).map(([name, ciphertext]) => [
        name, !refuses(() => rust.open(key, ciphertext, () => {})), !refuses(() => js.decryptDrop(js.deriveContentKey(key), ciphertext)),
    ]);
    return {
        checks, verdicts,
        times: Object.fromEntries(Object.entries(times).map(([name, all]) => [name, Math.round(median(all))])),
        memory: { streaming, afterwards: [wasm.memory.buffer.byteLength, sodium.libsodium.HEAPU8.length] },
        argon: js.parseLink(wrap.payload_b64url).wrapParams.memKib / 1024,
    };
});
await browser.close();
server.close();

const failed = Object.entries(result.checks).filter(([, ok]) => !ok);
for (const [name, ok] of Object.entries(result.checks)) console.log(`  [${ok ? 'OK' : 'FAIL'}] ${name}`);
const mb = bytes => `${(bytes / 1048576).toFixed(1)} MB`;
const { times, memory } = result;
console.log(`\nOpening 49 MB: Rust ${times.rust} ms, libsodium ${times.js} ms. Sealing with Rust ${times.seal} ms.`);
console.log(`Passphrase (${result.argon} MB): Rust ${times.argonRust} ms, libsodium ${times.argonJs} ms.`);
for (const [i, name] of ['Rust', 'libsodium'].entries()) console.log(`Memory of the ${name} module: ${mb(memory.streaming[i])} after 49 MB, ${mb(memory.afterwards[i])} after a passphrase.`);
console.log('\nVerdicts                              Rust      browser');
for (const [name, inRust, inJs] of result.verdicts) console.log(`  ${name.padEnd(36)}${(inRust ? 'opens' : 'refuses').padEnd(10)}${inJs ? 'opens' : 'refuses'}`);
process.exitCode = failed.length ? 1 : 0;
