// Shared drawing for the receiver page and the demo: icons, the folder, tickets, the expiry
// ruler. Path data matches the Android app (ui/Icons.kt and ui/Folder.kt).
// Styles are set through the DOM, because the page's policy refuses inline style attributes.

const NS = 'http://www.w3.org/2000/svg';

// [stroke, fill]
const ICONS = {
    receive: ['M12 2.5 V14.5 M7.3 9.8 L12 14.5 L16.7 9.8 M3 14.5 V20.5 H21 V14.5'],
    plus: ['M12 3.5 V20.5 M3.5 12 H20.5'],
    close: ['M4.5 4.5 L19.5 19.5 M19.5 4.5 L4.5 19.5'],
    back: ['M21.5 12 H3.2 M10.2 4.8 L3 12 L10.2 19.2'],
    clock: ['M12 2.8 A9.2 9.2 0 1 1 11.99 2.8 Z M12 6.8 V12.4 L15.8 14.8'],
    eye: ['M1.8 12 C4.8 7.2 8 5.2 12 5.2 S19.2 7.2 22.2 12 C19.2 16.8 16 18.8 12 18.8 S4.8 16.8 1.8 12 Z M12 9 A3 3 0 1 1 11.99 9 Z'],
    folder: ['M2.8 4.8 H9.4 L11.6 7.6 H21.2 V19.2 H2.8 Z'],
    copy: ['M2.8 2.8 H15.4 V15.4 H2.8 Z M8.6 15.4 V21.2 H21.2 V8.6 H15.4'],
    out: ['M5 19 L18.8 5.2 M8.4 5 H19 V15.6'],
    check: ['M3.5 12.6 L9.4 18.5 L20.5 6'],
    lock: ['M4.8 10.4 H19.2 V21.2 H4.8 Z M8 10.4 V7 A4 4 0 0 1 16 7 V10.4 M12 14 V17.6'],
    cover: ['M3 5 H21 M3 19 H14', 'M3 9 H21 V15 H3 Z'],
    stamp: ['M4 21 H20 M4.8 17.6 V13.6 H10 V11 L8.6 6.4 A3.5 3.5 0 0 1 15.4 6.4 L14 11 V13.6 H19.2 V17.6 Z'],
    undo: ['M8.6 4.4 L3.4 9.6 L8.6 14.8 M3.4 9.6 H15 A5.2 5.2 0 0 1 15 20 H8.4'],
    redo: ['M15.4 4.4 L20.6 9.6 L15.4 14.8 M20.6 9.6 H9 A5.2 5.2 0 0 0 9 20 H15.6'],
    alert: ['M12 3 L22 20.6 H2 Z M12 9.6 V15', 'M11.2 16.6 h1.6 v1.6 h-1.6 z'],
};

export function svg(name, attributes = {}, ...children) {
    const node = document.createElementNS(NS, name);
    for (const [key, value] of Object.entries(attributes)) node.setAttribute(key, value);
    node.append(...children);
    return node;
}

export function icon(name) {
    const [stroke, fill] = ICONS[name];
    const node = svg('svg', { viewBox: '0 0 24 24', class: 'icon', 'aria-hidden': 'true' },
        svg('path', { d: stroke, fill: 'none', stroke: 'currentColor', 'stroke-width': 1.6, 'stroke-miterlimit': 8 }));
    if (fill) node.append(svg('path', { d: fill, fill: 'currentColor' }));
    return node;
}

/** Puts an icon into every element that asks for one with data-icon. */
export function drawIcons(root = document) {
    for (const element of root.querySelectorAll('[data-icon]')) {
        if (!element.querySelector('.icon')) element.prepend(icon(element.dataset.icon));
    }
}

const BACK = 'M0 392 V160 Q0 153 7 153 H16 Q22 153 23 160 L27 182 H396 L410 392 Z';
const POCKET = 'M0 205 Q0 195 10 195 L300 203 C330 204 322 170 350 170 H401 Q415 170 415 184 V392 Q415 406 401 406 H14 Q0 406 0 392 Z';
const SEAM = 'M14 210 L300 217 C338 218 334 186 358 186 H401 V386 Q401 392 395 392 H20 Q14 392 14 386 Z';
const SLOTS = [[138, 206, 216, 290, -8.5], [306, 214, 164, 262, 8], [284, 152, 216, 290, 5]];

function sheet(item, [x, y, w, h, angle], fresh) {
    const paper = svg('g', { class: fresh ? 'sheet is-landing' : 'sheet' },
        svg('rect', { x: -w / 2, y: -h / 2, width: w, height: h, fill: '#f8f7f4', stroke: '#000', 'stroke-opacity': 0.14 }));
    if (item.picture) {
        paper.append(svg('image', { href: item.picture, x: 7 - w / 2, y: 7 - h / 2, width: w - 14, height: h - 14, preserveAspectRatio: 'xMidYMid slice' }));
    } else {
        const kind = svg('text', { x: 18 - w / 2, y: 34 - h / 2, class: 'sheet-kind' });
        kind.textContent = (item.name.match(/\.([a-z0-9]{1,5})$/i)?.[1] ?? 'file').toUpperCase();
        paper.append(kind);
        for (let line = 0, at = 56; at < h - 20; line++, at += 15) {
            paper.append(svg('rect', { x: 18 - w / 2, y: at - h / 2, width: line % 6 === 5 ? w * 0.42 : w - 36, height: 1.6, fill: '#2a2927' }));
        }
    }
    return svg('g', { transform: `translate(${x} ${y}) rotate(${angle})` }, paper);
}

/**
 * Draws the translucent folder with [{ id, name, picture }] inside. Drawing into the same
 * element again lets only the new files slide in.
 */
export function drawFolder(host, items) {
    const known = new Set((host.dataset.files ?? '').split('\n'));
    host.dataset.files = items.map(item => item.id).join('\n');
    const shown = items.slice(0, SLOTS.length);
    const sheets = () => shown.map((item, i) => sheet(item, SLOTS[i], !known.has(item.id))).reverse();
    const id = `pocket-${host.id}`;
    const top = shown.length ? 0 : 140;
    const code = svg('text', { x: 30, y: 384, class: 'folder-code' });
    code.textContent = `EMB\u2014${String(items.length).padStart(2, '0')}`;
    host.replaceChildren(svg('svg', { viewBox: `-14 ${top} 443 ${428 - top}`, class: 'folder', role: 'img',
        'aria-label': items.length === 1 ? 'Folder with 1 file' : items.length ? `Folder with ${items.length} files` : 'Folder, empty' },
        svg('defs', {},
            svg('clipPath', { id }, svg('path', { d: POCKET })),
            svg('filter', { id: `${id}-frost`, 'color-interpolation-filters': 'sRGB', x: '-10%', y: '-10%', width: '120%', height: '120%' },
                svg('feGaussianBlur', { stdDeviation: 3.4 }), svg('feColorMatrix', { type: 'saturate', values: 0 }),
                // Seen through the plastic, brightness becomes a depth of orange.
                svg('feComponentTransfer', {},
                    svg('feFuncR', { type: 'table', tableValues: '0.54 0.85 1' }), svg('feFuncG', { type: 'table', tableValues: '0.13 0.23 0.33' }),
                    svg('feFuncB', { type: 'table', tableValues: '0.03 0.06 0.14' }), svg('feFuncA', { type: 'linear', slope: 0.82 }))),
            svg('filter', { id: `${id}-soft`, x: '-5%', y: '-5%', width: '110%', height: '110%' }, svg('feGaussianBlur', { stdDeviation: 2.4 })),
            svg('linearGradient', { id: `${id}-turn`, x1: 0, y1: 0, x2: 0, y2: 1 },
                svg('stop', { offset: 0.68, 'stop-color': '#7a1a00', 'stop-opacity': 0 }), svg('stop', { offset: 1, 'stop-color': '#7a1a00', 'stop-opacity': 0.2 })),
            svg('filter', { id: `${id}-shade`, x: '-20%', y: '-200%', width: '140%', height: '500%' }, svg('feGaussianBlur', { stdDeviation: '7 5' })),
            svg('linearGradient', { id: `${id}-light`, x1: 0, y1: 0, x2: 1, y2: 1 },
                svg('stop', { offset: 0, 'stop-color': '#fff', 'stop-opacity': 0.12 }),
                svg('stop', { offset: 0.5, 'stop-color': '#fff', 'stop-opacity': 0 }),
                svg('stop', { offset: 1, 'stop-color': '#000', 'stop-opacity': 0.08 }))),
        svg('g', { filter: `url(#${id}-shade)` },
            svg('rect', { x: 2, y: 300, width: 413, height: 110, rx: 18, class: 'folder-ambient' }),
            svg('rect', { x: 12, y: 392, width: 392, height: 18, rx: 9, class: 'folder-contact' })),
        svg('path', { d: BACK, fill: '#d6380d' }),
        svg('path', { d: BACK, fill: 'none', stroke: '#ffb294', 'stroke-opacity': 0.45, 'stroke-width': 1.4 }),
        ...sheets(),
        // The plastic is inside the clipped group, because blending stops at a group's edge.
        svg('g', { 'clip-path': `url(#${id})` },
            svg('path', { d: POCKET, fill: '#f0430f' }),
            svg('g', { filter: `url(#${id}-frost)`, class: 'folder-frost' }, ...sheets()),
            svg('rect', { x: 0, y: 160, width: 415, height: 250, fill: `url(#${id}-light)` }),
            svg('rect', { x: 0, y: 160, width: 415, height: 250, fill: `url(#${id}-turn)` }),
            // The welded rim, lit from the upper left.
            svg('path', { d: POCKET, fill: 'none', stroke: '#ff6b3d', 'stroke-opacity': 0.4, 'stroke-width': 15, filter: `url(#${id}-soft)` }),
            svg('path', { d: POCKET, fill: 'none', stroke: '#c22e04', 'stroke-opacity': 0.5, 'stroke-width': 5, filter: `url(#${id}-soft)` }),
            svg('rect', { x: 0, y: 195, width: 11, height: 211, fill: '#db3c10', 'fill-opacity': 0.75 }),
            svg('path', { d: 'M5.5 199 V402', stroke: '#fff', 'stroke-opacity': 0.16, 'stroke-width': 8, 'stroke-dasharray': '0.7 1.9' }),
            svg('path', { d: SEAM, fill: 'none', stroke: '#a82603', 'stroke-opacity': 0.45, 'stroke-width': 1.1 }),
            svg('path', { d: SEAM, fill: 'none', stroke: '#ff9470', 'stroke-opacity': 0.7, 'stroke-width': 1, transform: 'translate(0.9 1)' })),
        svg('path', { d: POCKET, fill: 'none', stroke: '#ff8a63', 'stroke-opacity': 0.65, 'stroke-width': 1.2 }),
        svg('path', { d: 'M12 405.4 H403', stroke: '#b92e08', 'stroke-opacity': 0.8, 'stroke-width': 1.4 }),
        code));
}

/** Parts a ticket along its perforation. Call it only when an opening was confirmed. */
export function tear(ticket) {
    const [stub, body] = ticket.children;
    const steps = 48;
    const edge = [];
    for (let i = 0; i <= steps; i++) {
        const wave = Math.sin(i * 12.9898) * 43758.5;
        edge.push([(100 * i) / steps, 3 + (wave - Math.floor(wave)) * 5]);
    }
    stub.style.clipPath = `polygon(0 0, 100% 0, ${[...edge].reverse().map(([x, y]) => `${x.toFixed(2)}% calc(100% - ${y.toFixed(1)}px)`).join(', ')})`;
    body.style.clipPath = `polygon(${edge.map(([x, y]) => `${x.toFixed(2)}% ${(9 - y).toFixed(1)}px`).join(', ')}, 100% 110%, 0 110%)`;
    ticket.classList.add('is-torn');
}

export function durationText(minutes) {
    const hours = Math.floor(minutes / 60);
    const rest = minutes % 60;
    if (!hours) return `${rest} min`;
    return rest ? `${hours} h ${rest} min` : hours === 1 ? '1 hour' : `${hours} hours`;
}

/** Turns <div class="ruler"><input type="range"></div> into the expiry ruler, in half hours. */
export function drawRuler(host, output) {
    const input = host.querySelector('input');
    const max = Number(input.max);
    const ticks = svg('svg', { viewBox: `0 0 ${max * 20 - 20} 70`, class: 'ruler-ticks', 'aria-hidden': 'true' });
    for (let step = 1; step <= max; step++) {
        const labelled = [2, 12, 24].includes(step);
        ticks.append(svg('path', { d: `M${step * 20 - 20} 18 V${labelled ? 50 : 34}`, 'data-step': step }));
    }
    const mark = svg('path', { d: 'M0 0 V54', class: 'ruler-mark' });
    ticks.append(mark);
    const labels = document.createElement('p');
    labels.className = 'ruler-labels';
    labels.setAttribute('aria-hidden', 'true');
    for (const step of [2, 12, 24]) {
        const label = document.createElement('span');
        label.textContent = `${step / 2}h`;
        label.style.left = `${((step - 1) / (max - 1)) * 100}%`;
        labels.append(label);
    }
    host.prepend(ticks, labels);
    const update = () => {
        const step = Number(input.value);
        mark.style.transform = `translateX(${step * 20 - 20}px)`;
        for (const tick of ticks.querySelectorAll('[data-step]')) tick.classList.toggle('is-in', Number(tick.dataset.step) <= step);
        input.setAttribute('aria-valuetext', durationText(step * 30));
        output.textContent = durationText(step * 30);
    };
    input.addEventListener('input', () => {
        update();
        navigator.vibrate?.(4);
    });
    update();
}
