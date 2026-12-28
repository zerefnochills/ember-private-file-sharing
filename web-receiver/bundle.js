// Several files in one transfer: docs/protocol-spec.md section 4.4, the same rules as
// core/src/bundle.rs. The content is a ZIP archive in one exact form. It is never interpreted:
// its structure is written again from its own directory and compared byte for byte.

export const BUNDLE_VERSION = 1;
const MAX_FILES = 1000;
const MAX_NAME_BYTES = 255;
const LOCAL = 30;
const CENTRAL = 46;
const END = 22;

const encoder = new TextEncoder();
const table = Uint32Array.from({ length: 256 }, (_, n) => {
    for (let bit = 0; bit < 8; bit++) n = n & 1 ? (n >>> 1) ^ 0xedb88320 : n >>> 1;
    return n >>> 0;
});

export function crc32(bytes) {
    let crc = 0xffffffff;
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

/** Returns [{ name, bytes }], or throws when the content is not exactly a bundle. */
export function readBundle(content) {
    const damaged = () => new Error('Not a valid bundle');
    if (content.length < END) throw damaged();
    const view = new DataView(content.buffer, content.byteOffset, content.length);
    const endAt = content.length - END;
    const count = view.getUint16(endAt + 10, true);
    const directory = view.getUint32(endAt + 12, true);
    if (!count || count > MAX_FILES || directory > endAt) throw damaged();

    const entries = [];
    let at = endAt - directory;
    for (let i = 0; i < count; i++) {
        if (at + CENTRAL > endAt) throw damaged();
        const length = view.getUint16(at + 28, true);
        if (at + CENTRAL + length > endAt) throw damaged();
        entries.push({
            name: new TextDecoder('utf-8', { fatal: true, ignoreBOM: true }).decode(content.subarray(at + CENTRAL, at + CENTRAL + length)),
            size: view.getUint32(at + 24, true),
            crc32: view.getUint32(at + 16, true),
        });
        at += CENTRAL + length;
    }

    const plan = planBundle(entries);
    const same = (expected, start) => expected.every((byte, i) => content[start + i] === byte);
    if (plan.totalLength !== content.length || !same(plan.trailer, endAt - directory)) throw damaged();
    let offset = 0;
    return entries.map((entry, i) => {
        if (!same(plan.headers[i], offset)) throw damaged();
        offset += plan.headers[i].length;
        const bytes = content.subarray(offset, offset + entry.size);
        offset += entry.size;
        if (crc32(bytes) !== entry.crc32) throw new Error('A file changed while it was sent');
        return { name: entry.name, bytes };
    });
}

/** A name from anywhere, made safe to show and to save: no path, no hidden direction changes. */
export function safeName(name, fallback = 'download.bin') {
    const base = String(name).split(/[/\\]/).filter(Boolean).pop() ?? '';
    // eslint-disable-next-line no-control-regex
    const clean = base.replace(/[\u0000-\u001f\u007f-\u009f\u200e\u200f\u202a-\u202e\u2066-\u2069:<>"|?*]/g, '_').replace(/^[.\s]+|[.\s]+$/g, '');
    return clean || fallback;
}
