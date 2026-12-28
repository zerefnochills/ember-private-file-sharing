// Several files in one transfer: docs/protocol-spec.md section 4.4, the same rules as
// core/src/bundle.rs. The content is a ZIP archive in one exact form. It is never interpreted:
// its structure is written again from its own directory and compared byte for byte.

export const BUNDLE_VERSION = 1;
const MAX_FILES = 1000;
const MAX_NAME_BYTES = 255;
const LOCAL = 30;
const CENTRAL = 46;
const END = 22;
// How much of a file is in memory while its checksum is worked out.
const PIECE = 1048576;

const encoder = new TextEncoder();
const table = Uint32Array.from({ length: 256 }, (_, n) => {
    for (let bit = 0; bit < 8; bit++) n = n & 1 ? (n >>> 1) ^ 0xedb88320 : n >>> 1;
    return n >>> 0;
});

/** The checksum of [bytes], going on from [before] when a file is read in pieces. */
export function crc32(bytes, before = 0) {
    let crc = before ^ 0xffffffff;
    for (let i = 0; i < bytes.length; i++) crc = table[(crc ^ bytes[i]) & 0xff] ^ (crc >>> 8);
    return (crc ^ 0xffffffff) >>> 0;
}

// eslint-disable-next-line no-control-regex
const isPlainName = name => name.trim() !== '' && encoder.encode(name).length <= MAX_NAME_BYTES && name !== '.' && name !== '..' && !/[\u0000-\u001f\u007f-\u009f/\\]/.test(name);

/** Lays out [{ name, size, crc32 }]. The content is headers[0], file 0, headers[1], ... trailer. */
export function planBundle(entries) {
    if (!entries.length || entries.length > MAX_FILES) throw new Error('Invalid number of files');
    const seen = new Set();
    const headers = [];
    const central = [];
    let offset = 0;
    for (const { name, size, crc32: crc } of entries) {
        if (!isPlainName(name) || seen.has(name.toLowerCase())) throw new Error('Invalid file name');
        seen.add(name.toLowerCase());
        if (!Number.isSafeInteger(size) || size < 0 || size > 0xffffffff || offset > 0xffffffff) throw new Error('Too large');
        const nameBytes = encoder.encode(name);
        // Version, UTF-8 names, not compressed, no time, 1 January 1980, checksum, both sizes.
        const common = new DataView(new ArrayBuffer(26));
        common.setUint16(0, 10, true);
        common.setUint16(2, 0x0800, true);
        common.setUint16(8, 0x0021, true);
        common.setUint32(10, crc, true);
        common.setUint32(14, size, true);
        common.setUint32(18, size, true);
        common.setUint16(22, nameBytes.length, true);
        const shared = new Uint8Array(common.buffer);

        const header = new Uint8Array(LOCAL + nameBytes.length);
        header.set([0x50, 0x4b, 3, 4]);
        header.set(shared, 4);
        header.set(nameBytes, LOCAL);
        headers.push(header);

        const record = new Uint8Array(CENTRAL + nameBytes.length);
        record.set([0x50, 0x4b, 1, 2, 10, 0]);
        record.set(shared, 6);
        new DataView(record.buffer).setUint32(42, offset, true);
        record.set(nameBytes, CENTRAL);
        central.push(record);
        offset += header.length + size;
    }
    const directory = central.reduce((sum, record) => sum + record.length, 0);
    const trailer = new Uint8Array(directory + END);
    let at = 0;
    for (const record of central) {
        trailer.set(record, at);
        at += record.length;
    }
    const end = new DataView(trailer.buffer, directory);
    trailer.set([0x50, 0x4b, 5, 6], directory);
    end.setUint16(8, entries.length, true);
    end.setUint16(10, entries.length, true);
    end.setUint32(12, directory, true);
    end.setUint32(16, offset, true);
    return { headers, trailer, totalLength: offset + trailer.length };
}

/**
 * Returns [{ name, blob }], or throws when [content], a Blob, is not exactly a bundle. Only the
 * directory and one piece of a file are in memory at a time. The files are parts of [content],
 * not copies.
 */
export async function readBundle(content) {
    const damaged = () => new Error('Not a valid bundle');
    const read = async (start, end) => new Uint8Array(await content.slice(start, end).arrayBuffer());
    if (content.size < END) throw damaged();
    const endAt = content.size - END;
    const end = await read(endAt, content.size);
    const count = new DataView(end.buffer).getUint16(10, true);
    const directory = new DataView(end.buffer).getUint32(12, true);
    if (!count || count > MAX_FILES || directory > endAt || directory > count * (CENTRAL + MAX_NAME_BYTES)) throw damaged();

    const trailer = await read(endAt - directory, content.size);
    const view = new DataView(trailer.buffer);
    const entries = [];
    let at = 0;
    for (let i = 0; i < count; i++) {
        if (at + CENTRAL > directory) throw damaged();
        const length = view.getUint16(at + 28, true);
        if (at + CENTRAL + length > directory) throw damaged();
        entries.push({
            name: new TextDecoder('utf-8', { fatal: true, ignoreBOM: true }).decode(trailer.subarray(at + CENTRAL, at + CENTRAL + length)),
            size: view.getUint32(at + 24, true),
            crc32: view.getUint32(at + 16, true),
        });
        at += CENTRAL + length;
    }

    const plan = planBundle(entries);
    const same = (expected, found) => expected.length === found.length && expected.every((byte, i) => found[i] === byte);
    if (plan.totalLength !== content.size || !same(plan.trailer, trailer)) throw damaged();
    const files = [];
    let offset = 0;
    for (const [i, entry] of entries.entries()) {
        if (!same(plan.headers[i], await read(offset, offset + plan.headers[i].length))) throw damaged();
        offset += plan.headers[i].length;
        let crc = 0;
        for (let done = 0; done < entry.size; done += PIECE) {
            crc = crc32(await read(offset + done, offset + Math.min(entry.size, done + PIECE)), crc);
        }
        if (crc !== entry.crc32) throw new Error('A file changed while it was sent');
        // The type is left out on purpose: a file is saved, never opened in the page.
        files.push({ name: entry.name, blob: content.slice(offset, offset + entry.size, 'application/octet-stream') });
        offset += entry.size;
    }
    return files;
}

/** A name from anywhere, made safe to show and to save: no path, no hidden direction changes. */
export function safeName(name, fallback = 'download.bin') {
    const base = String(name).split(/[/\\]/).filter(Boolean).pop() ?? '';
    // eslint-disable-next-line no-control-regex
    const clean = base.replace(/[\u0000-\u001f\u007f-\u009f\u200e\u200f\u202a-\u202e\u2066-\u2069:<>"|?*]/g, '_').replace(/^[.\s]+|[.\s]+$/g, '');
    return clean || fallback;
}
