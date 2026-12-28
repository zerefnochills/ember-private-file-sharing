// Looks for QR codes and barcodes in a picture, to warn about them. Nothing is read: this only
// finds places that look like a code. It can miss codes and can be wrong, so the wording must
// never promise that there are none.

const SIDE = 1200;

/** Black and white, decided against the surroundings, so that shadows do not matter. */
function blackAndWhite(picture) {
    const scale = Math.min(1, SIDE / Math.max(picture.width, picture.height));
    const width = Math.max(1, Math.round(picture.width * scale));
    const height = Math.max(1, Math.round(picture.height * scale));
    const canvas = document.createElement('canvas');
    canvas.width = width;
    canvas.height = height;
    const pen = canvas.getContext('2d', { willReadFrequently: true });
    pen.imageSmoothingQuality = 'high';
    pen.drawImage(picture.canvas, 0, 0, width, height);
    const { data } = pen.getImageData(0, 0, width, height);
    const row = width + 1;
    const sums = new Float64Array(row * (height + 1));
    const grey = new Uint8Array(width * height);
    for (let y = 0; y < height; y++) {
        let sum = 0;
        for (let x = 0; x < width; x++) {
            const i = (y * width + x) * 4;
            grey[y * width + x] = (data[i] * 3 + data[i + 1] * 6 + data[i + 2]) / 10;
            sum += grey[y * width + x];
            sums[(y + 1) * row + x + 1] = sums[y * row + x + 1] + sum;
        }
    }
    const reach = Math.max(12, Math.round(Math.max(width, height) / 24));
    const dark = new Uint8Array(width * height);
    for (let y = 0; y < height; y++) {
        const [top, bottom] = [Math.max(0, y - reach), Math.min(height, y + reach + 1)];
        for (let x = 0; x < width; x++) {
            const [left, right] = [Math.max(0, x - reach), Math.min(width, x + reach + 1)];
            const mean = (sums[bottom * row + right] - sums[top * row + right] - sums[bottom * row + left] + sums[top * row + left]) / ((right - left) * (bottom - top));
            dark[y * width + x] = grey[y * width + x] < mean - 10 ? 1 : 0;
        }
    }
    return { width, height, dark };
}

/** The corner marks of QR codes: dark, light, dark, light, dark in widths of 1, 1, 3, 1, 1. */
function cornerMarks({ width, height, dark }) {
    const at = (x, y) => (x >= 0 && y >= 0 && x < width && y < height ? dark[y * width + x] : 0);
    const fits = runs => {
        const module = runs.reduce((sum, run) => sum + run, 0) / 7;
        return module >= 1.1 && runs.every((run, i) => Math.abs(run - module * (i === 2 ? 3 : 1)) < module * (i === 2 ? 1.2 : 0.75)) ? module : 0;
    };
    /** Measures the same five runs through a point, in a direction. */
    const cross = (x, y, dx, dy, limit) => {
        const count = (sign, start) => {
            const runs = [0, 0, 0];
            let step = start;
            for (let part = 0; part < 3; part++) {
                while (runs[part] <= limit && at(Math.round(x + dx * sign * step), Math.round(y + dy * sign * step)) === (part === 1 ? 0 : 1)) {
                    runs[part]++;
                    step++;
                }
            }
            return runs;
        };
        const [a, b] = [count(-1, 0), count(1, 1)];
        const module = fits([a[2], a[1], a[0] + b[0], b[1], b[2]]);
        return module ? { module, shift: (b[0] - a[0] + 1) / 2 } : null;
    };
    const marks = [];
    for (let y = 0; y < height; y++) {
        const runs = [];
        let start = 0;
        for (let x = 1; x <= width; x++) {
            if (x < width && at(x, y) === at(start, y)) continue;
            runs.push(x - start);
            if (at(start, y) === 1 && runs.length >= 5) {
                const five = runs.slice(-5);
                const module = fits(five);
                if (module) {
                    const middle = x - five[4] - five[3] - five[2] / 2;
                    const down = cross(Math.floor(middle), y, 0, 1, module * 5);
                    if (down && down.module < module * 2 && down.module > module / 2) {
                        const centre = { x: middle, y: y + down.shift, module: (module + down.module) / 2, seen: 1 };
                        if (cross(Math.floor(centre.x), Math.round(centre.y), 1, 0, module * 5)) {
                            const same = marks.find(mark => Math.hypot(mark.x - centre.x, mark.y - centre.y) < mark.module * 3);
                            if (same) same.seen++;
                            else marks.push(centre);
                        }
                    }
                }
            }
            start = x;
        }
    }
    // The middle of a real mark is three modules high. Inside a dense code, lines look like a mark
    // by chance, but only a few of them in a row.
    return marks.filter(mark => mark.seen >= mark.module * 1.6).slice(0, 60);
}

function qrCodes(image) {
    const marks = cornerMarks(image);
    const found = [];
    // Three marks of one size at a right angle belong to one code.
    for (const corner of marks) {
        for (const one of marks) {
            for (const two of marks) {
                if (corner === one || corner === two || marks.indexOf(one) >= marks.indexOf(two)) continue;
                const module = (corner.module + one.module + two.module) / 3;
                if ([corner, one, two].some(mark => Math.abs(mark.module - module) > module * 0.4)) continue;
                const [ax, ay, bx, by] = [one.x - corner.x, one.y - corner.y, two.x - corner.x, two.y - corner.y];
                const [a, b] = [Math.hypot(ax, ay), Math.hypot(bx, by)];
                if (Math.min(a, b) < module * 11 || Math.max(a, b) > module * 190 || Math.abs(a - b) > Math.max(a, b) * 0.22) continue;
                if (Math.abs(ax * bx + ay * by) > a * b * 0.22) continue;
                const xs = [corner.x, one.x, two.x, one.x + bx];
                const ys = [corner.y, one.y, two.y, one.y + by];
                // From the middle of a mark to the edge, turned as well, and a margin.
                const reach = module * 5.5 + 2;
                found.push([Math.min(...xs) - reach, Math.min(...ys) - reach, Math.max(...xs) + reach, Math.max(...ys) + reach]);
            }
        }
    }
    return found;
}

/**
 * Barcodes: many changes along a line that stay the same on the lines above and below. In stacked
 * barcodes the lines are only a few pixels high, but there are many of them.
 */
function barcodes({ width, height, dark }, standing, stacked) {
    const shift = stacked ? 2 : 7;
    const [along, across] = standing ? [height, width] : [width, height];
    const at = standing ? (i, j) => dark[i * width + j] : (i, j) => dark[j * width + i];
    const cell = 8;
    const window = 72;
    const [columns, rows] = [Math.floor(along / cell), Math.floor(across / cell)];
    const hit = new Uint8Array(columns * rows);
    for (let row = 1; row < rows - 1; row++) {
        const line = row * cell;
        for (let column = 0; column * cell + window < along; column++) {
            let [changes, above, below, ink] = [0, 0, 0, 0];
            for (let i = column * cell; i < column * cell + window; i++) {
                const here = at(i, line);
                ink += here;
                changes += here !== at(i + 1, line) ? 1 : 0;
                above += here === at(i, line - shift) ? 1 : 0;
                below += here === at(i, line + shift) ? 1 : 0;
            }
            if (changes >= (stacked ? 8 : 14) && ink > window * 0.2 && ink < window * 0.8 && Math.min(above, below) >= window * 0.9) {
                for (let i = 0; i < window / cell; i++) hit[row * columns + column + i] = 1;
            }
        }
    }
    const found = [];
    for (let seed = 0; seed < hit.length; seed++) {
        if (hit[seed] !== 1) continue;
        const box = [columns, rows, 0, 0];
        const open = [seed];
        hit[seed] = 2;
        while (open.length) {
            const next = open.pop();
            const [x, y] = [next % columns, Math.floor(next / columns)];
            box[0] = Math.min(box[0], x);
            box[1] = Math.min(box[1], y);
            box[2] = Math.max(box[2], x);
            box[3] = Math.max(box[3], y);
            for (const [dx, dy] of [[1, 0], [-1, 0], [0, 1], [0, -1], [0, 2], [0, -2]]) {
                const [nx, ny] = [x + dx, y + dy];
                if (nx >= 0 && ny >= 0 && nx < columns && ny < rows && hit[ny * columns + nx] === 1) {
                    hit[ny * columns + nx] = 2;
                    open.push(ny * columns + nx);
                }
            }
        }
        const [left, top, right, bottom] = box;
        if (right - left < (stacked ? 14 : 8) || bottom - top < (stacked ? 6 : 1)) continue;
        // Wide bars at the ends change too rarely to be counted. Go on while bars follow that are as
        // tall as the rest.
        const lines = [0.3, 0.5, 0.7].map(share => Math.round((top + (bottom + 1 - top) * share) * cell));
        const bar = i => i >= 0 && i < along && lines.every(line => at(i, line));
        const end = (from, step) => {
            let last = from;
            for (let i = from; Math.abs(i - last) < 32 && i >= 0 && i < along; i += step) if (bar(i)) last = i;
            return last;
        };
        const [first, last] = [end(left * cell, -1), end((right + 1) * cell, 1)];
        // The outer lines are only partly inside the windows that were counted.
        const edges = [Math.min(first - 12, (left - 1) * cell), (top - 2) * cell, Math.max(last + 12, (right + 2) * cell), (bottom + 3) * cell];
        found.push(standing ? [edges[1], edges[0], edges[3], edges[2]] : edges);
    }
    return found;
}

/** Areas that look like a code, as fractions of the picture. */
export function findCodes(picture) {
    const image = blackAndWhite(picture);
    const boxes = [];
    for (const box of [...qrCodes(image), ...[false, true].flatMap(standing => [...barcodes(image, standing, false), ...barcodes(image, standing, true)])]) {
        const same = boxes.find(other => box[0] < other[2] && other[0] < box[2] && box[1] < other[3] && other[1] < box[3]);
        if (same) same.splice(0, 4, Math.min(same[0], box[0]), Math.min(same[1], box[1]), Math.max(same[2], box[2]), Math.max(same[3], box[3]));
        else boxes.push([...box]);
    }
    const share = (value, length) => Math.min(1, Math.max(0, value / length));
    return boxes.map(([left, top, right, bottom]) => ({
        left: share(left, image.width), top: share(top, image.height), right: share(right, image.width), bottom: share(bottom, image.height),
    }));
}

/** Codes that can still be seen, at least in part. `painted` are the covers as they are drawn. */
export function visibleCodes(codes, painted) {
    const steps = [0, 1, 2, 3, 4, 5, 6, 7, 8];
    return codes.filter(code => steps.some(i => steps.some(j => {
        const x = code.left + ((code.right - code.left) * i) / 8;
        const y = code.top + ((code.bottom - code.top) * j) / 8;
        return !painted.some(cover => x >= cover.left && x <= cover.right && y >= cover.top && y <= cover.bottom);
    })));
}
