// Cover and Stamp: makes the copy that is sent. The same rules as in the Android app
// (ImagePreparer.kt): the result is a new picture painted from the visible pixels, no byte of
// the original file is reused, covers are solid, and the original is only read.
//
// A stamp discourages reuse. It does not prevent editing and does not certify a document.

/** Large enough to read a document, small enough for phones with little memory. */
export const MAX_SIDE = 2400;
/** JPEG stores colour in blocks of up to 16 pixels. */
const BLOCK = 16;
const INK = '214, 51, 0';
export const STAMP = { purpose: '', date: '', x: 0.5, y: 0.5, size: 1, angle: -7, strength: 0.92, repeated: false };

const clamp = (value, low, high) => Math.min(high, Math.max(low, value));

function canvasOf(width, height) {
    const canvas = document.createElement('canvas');
    canvas.width = Math.max(1, Math.round(width));
    canvas.height = Math.max(1, Math.round(height));
    return canvas;
}

function whitePen(canvas) {
    const pen = canvas.getContext('2d', { alpha: false, willReadFrequently: false });
    pen.fillStyle = '#fff';
    pen.fillRect(0, 0, canvas.width, canvas.height);
    pen.imageSmoothingEnabled = true;
    pen.imageSmoothingQuality = 'high';
    return pen;
}

/** Reads a picture upright and at most MAX_SIDE long. Fails when it is not a picture. */
export async function loadPicture(blob) {
    const url = URL.createObjectURL(blob);
    try {
        const image = new Image();
        image.src = url;
        await image.decode();
        const scale = Math.min(1, MAX_SIDE / Math.max(image.naturalWidth, image.naturalHeight));
        const canvas = canvasOf(image.naturalWidth * scale, image.naturalHeight * scale);
        whitePen(canvas).drawImage(image, 0, 0, canvas.width, canvas.height);
        return { canvas, width: canvas.width, height: canvas.height, grain: BLOCK * scale };
    } finally {
        URL.revokeObjectURL(url);
    }
}

/** A smaller version for the screen. */
export function fitted(picture, side) {
    const scale = Math.min(1, side / Math.max(picture.width, picture.height));
    if (scale === 1) return picture;
    const canvas = canvasOf(picture.width * scale, picture.height * scale);
    whitePen(canvas).drawImage(picture.canvas, 0, 0, canvas.width, canvas.height);
    return { canvas, width: canvas.width, height: canvas.height, grain: picture.grain * scale };
}

export const between = (x1, y1, x2, y2) => ({
    left: clamp(Math.min(x1, x2), 0, 1), top: clamp(Math.min(y1, y2), 0, 1), right: clamp(Math.max(x1, x2), 0, 1), bottom: clamp(Math.max(y1, y2), 0, 1),
});
export const contains = (cover, x, y) => x >= cover.left && x <= cover.right && y >= cover.top && y <= cover.bottom;

/**
 * A cover as it has to be painted. Photos are compressed in blocks, and each block mixes its
 * pixels: letters leave faint traces up to the edge of theirs. So a cover grows to whole blocks,
 * and a little more, because colours are smoothed across the edge.
 */
export function grown(cover, { width, height, grain }) {
    // The blocks count from the edge where the file starts. After turning a photo upright that
    // can be either side, so both are respected.
    const before = (edge, length) => Math.min(Math.floor(edge / grain) * grain, length - Math.ceil((length - edge) / grain) * grain) - grain / 8 - 2;
    return between(
        before(cover.left * width, width) / width, before(cover.top * height, height) / height,
        1 - before(width - cover.right * width, width) / width, 1 - before(height - cover.bottom * height, height) / height,
    );
}

/** Paints the copy: picture, then covers, then the stamp. */
export function render(picture, { covers, stamp }) {
    const { width, height } = picture;
    const out = canvasOf(width, height);
    const pen = whitePen(out);
    pen.drawImage(picture.canvas, 0, 0);
    pen.fillStyle = '#000';
    for (const cover of covers) {
        const { left, top, right, bottom } = grown(cover, picture);
        // Whole pixels, so that no edge is half transparent.
        const x = Math.floor(left * width) - 1;
        const y = Math.floor(top * height) - 1;
        pen.fillRect(x, y, Math.ceil(right * width) + 1 - x, Math.ceil(bottom * height) + 1 - y);
    }
    if (stamp?.purpose) drawStamp(pen, stamp, width, height);
    return out;
}

function drawStamp(pen, stamp, width, height) {
    const unit = (Math.min(width, height) / 20) * clamp(stamp.size, 0.6, 2);
    const turn = (clamp(stamp.angle, -45, 45) * Math.PI) / 180;
    const bold = size => `700 ${size}px Inter, sans-serif`;
    const mono = size => `400 ${size}px Mono, monospace`;
    pen.save();
    pen.fillStyle = pen.strokeStyle = `rgba(${INK}, ${clamp(stamp.strength, 0.3, 1)})`;
    if (stamp.repeated) {
        // Rows of the same line, moved against each other, from edge to edge.
        const size = unit * 0.95;
        const line = stamp.date ? `${stamp.purpose}  ${stamp.date}` : stamp.purpose;
        pen.font = bold(size);
        const across = pen.measureText(line).width + size * 2.2;
        const down = size * 3.4;
        const reach = Math.hypot(width, height) / 2;
        pen.translate(width / 2, height / 2);
        pen.rotate(turn);
        for (let row = -Math.ceil(reach / down); row * down <= reach; row++) {
            for (let x = -reach - across + (row % 2 ? across / 2 : 0); x < reach; x += across) pen.fillText(line, x, row * down);
        }
        pen.restore();
        return;
    }
    let large = unit * 1.25;
    let small = unit * 0.9;
    const widest = () => {
        pen.font = bold(large);
        const purpose = pen.measureText(stamp.purpose).width;
        pen.font = mono(small);
        return Math.max(purpose, stamp.date ? pen.measureText(stamp.date).width : 0);
    };
    // Long purposes shrink to stay on the picture.
    const room = (width * 0.82) / widest();
    if (room < 1) {
        large *= room;
        small *= room;
    }
    const half = widest() / 2 + unit * 0.7;
    const up = large * 1.15;
    const under = stamp.date ? small * 1.5 : large * 0.45;
    const border = unit * 0.16;
    // Room for the turned box, so no corner leaves the picture.
    const edge = border * 1.5 + 2;
    const [cos, sin, tall] = [Math.cos(turn), Math.abs(Math.sin(turn)), Math.max(up, under)];
    const reachX = half * cos + tall * sin + edge;
    const reachY = tall * cos + half * sin + edge;
    const fit = Math.min(1, width / 2 / reachX, height / 2 / reachY);
    pen.translate(
        clamp(stamp.x * width, reachX * fit, Math.max(width - reachX * fit, reachX * fit)),
        clamp(stamp.y * height, reachY * fit, Math.max(height - reachY * fit, reachY * fit)),
    );
    pen.rotate(turn);
    pen.scale(fit, fit);
    pen.lineWidth = border;
    pen.strokeRect(-half, -up, half * 2, up + under);
    pen.lineWidth = unit * 0.06;
    const inset = unit * 0.24;
    pen.strokeRect(inset - half, inset - up, (half - inset) * 2, up + under - inset * 2);
    pen.textAlign = 'center';
    pen.font = bold(large);
    pen.fillText(stamp.purpose, 0, 0);
    if (stamp.date) {
        pen.font = mono(small);
        pen.fillText(stamp.date, 0, small * 1.05);
    }
    pen.restore();
}

/**
 * Some browsers add a colour profile or other data. The copy is plain sRGB, which every program
 * assumes, so everything that is not the picture itself is left out.
 */
export function onlyPicture(jpeg) {
    const parts = [jpeg.subarray(0, 2)];
    let at = 2;
    while (at + 4 <= jpeg.length) {
        const marker = jpeg[at + 1];
        const end = at + 2 + (jpeg[at + 2] << 8) + jpeg[at + 3];
        if (jpeg[at] !== 0xff || end > jpeg.length) break;
        if (marker === 0xda) {
            parts.push(jpeg.subarray(at));
            return new Blob(parts, { type: 'image/jpeg' });
        }
        // Application data and comments, except the plain JFIF header.
        if (!(marker > 0xe0 && marker <= 0xef) && marker !== 0xfe) parts.push(jpeg.subarray(at, end));
        at = end;
    }
    throw new Error('The copy could not be checked');
}

/** The file that is sent. Its name says nothing about the original. */
export async function exportCopy(picture, work) {
    await document.fonts.ready;
    const canvas = render(picture, work);
    const blob = await new Promise(done => canvas.toBlob(done, 'image/jpeg', 0.88));
    canvas.width = canvas.height = 0;
    // A browser without memory, or one that protects against fingerprinting, may refuse.
    if (!blob || blob.type !== 'image/jpeg') throw new Error('This browser could not make the copy');
    return onlyPicture(new Uint8Array(await blob.arrayBuffer()));
}

/** Every step of the work on one picture, so that each can be taken back and done again. */
export class Editor {
    constructor(start = { covers: [], stamp: null }) {
        this.start = start;
        this.steps = [start];
        this.at = 0;
        this.kind = null;
        this.moving = null;
        this.selected = null;
    }

    get work() { return this.moving ?? this.steps[this.at]; }
    get canUndo() { return this.at > 0; }
    get canRedo() { return this.at < this.steps.length - 1; }
    get changed() { return this.steps[this.at] !== this.start; }
    get isEmpty() { return !this.work.covers.length && !this.work.stamp; }

    /** Adds a step. Steps of the same kind in a row, such as typing, count as one. */
    change(next, kind = null) {
        this.moving = null;
        if (JSON.stringify(next) === JSON.stringify(this.steps[this.at])) return;
        this.steps.length = this.at + 1;
        if (kind && kind === this.kind && this.at > 0) this.steps[this.at] = next;
        else this.at = this.steps.push(next) - 1;
        this.kind = kind;
        if (!(this.selected < next.covers.length)) this.selected = null;
    }

    /** The next change is a step of its own, also when it is of the same kind. */
    seal() { this.kind = null; }

    go(step) {
        this.moving = this.kind = this.selected = null;
        if (step >= 0 && step < this.steps.length) this.at = step;
    }

    undo() { this.go(this.at - 1); }
    redo() { this.go(this.at + 1); }

    add(cover) {
        this.change({ ...this.work, covers: [...this.work.covers, cover] });
        this.selected = this.work.covers.length - 1;
    }

    remove() {
        if (this.selected === null) return;
        this.change({ ...this.work, covers: this.work.covers.filter((_, i) => i !== this.selected) });
        this.selected = null;
    }

    with(index, cover) { return { ...this.work, covers: this.work.covers.map((old, i) => (i === index ? cover : old)) }; }

    /** Moves or resizes the selected cover in small steps, for precision and without drawing. */
    nudge(x, y, size, step = 0.005) {
        const cover = this.work.covers[this.selected];
        if (!cover) return;
        const next = size
            ? { ...cover, right: clamp(cover.right + x * step, cover.left + 0.006, 1), bottom: clamp(cover.bottom + y * step, cover.top + 0.006, 1) }
            : movedBy(cover, x * step, y * step);
        this.change(this.with(this.selected, next), `nudge ${this.selected} ${size}`);
    }
}

/** Keeps its size at the edges of the picture. */
export function movedBy(cover, dx, dy) {
    const x = clamp(dx, -cover.left, 1 - cover.right);
    const y = clamp(dy, -cover.top, 1 - cover.bottom);
    return { left: cover.left + x, top: cover.top + y, right: cover.right + x, bottom: cover.bottom + y };
}

/** The sides of a cover that a finger or pointer holds, or null. */
export function gripAt(cover, x, y, reachX, reachY) {
    if (x < cover.left - reachX || x > cover.right + reachX || y < cover.top - reachY || y > cover.bottom + reachY) return null;
    // On a small cover both sides are near. The closer one wins, so it can always be made larger.
    const left = Math.abs(x - cover.left) <= reachX && x - cover.left <= cover.right - x;
    const right = !left && Math.abs(x - cover.right) <= reachX;
    const top = Math.abs(y - cover.top) <= reachY && y - cover.top <= cover.bottom - y;
    const bottom = !top && Math.abs(y - cover.bottom) <= reachY;
    const middle = Math.min(x - cover.left, cover.right - x) > (cover.right - cover.left) * 0.3 && Math.min(y - cover.top, cover.bottom - y) > (cover.bottom - cover.top) * 0.3;
    if (middle || !(left || right || top || bottom)) return null;
    return (atX, atY) => between(left ? atX : cover.left, top ? atY : cover.top, right ? atX : cover.right, bottom ? atY : cover.bottom);
}
