// The Cover and Stamp tool as people see it. The work is done in prepare.js.
// Used by the demo only, until sending from a browser exists.

import { findCodes, visibleCodes } from './codes.js';
import { between, contains, Editor, exportCopy, fitted, gripAt, grown, movedBy, render, STAMP } from './prepare.js';
import { drawIcons } from './ui.js';

const PAGE = `
<div class="tool-bar"><button type="button" class="tool" data-do="back" data-icon="back" aria-label="Back"></button><h1 tabindex="-1">Cover and stamp</h1></div>
<div class="choice" role="radiogroup" aria-label="Preview">
    <button type="button" role="radio" data-show="after">What they get</button>
    <button type="button" role="radio" data-show="before">Original</button>
</div>
<div class="board-host">
    <div class="board" data-part="board" tabindex="0" role="application" aria-describedby="prepare-keys"><canvas></canvas><div class="marks" aria-hidden="true"></div></div>
</div>
<div class="board-tools">
    <button type="button" class="tool" data-do="undo" data-icon="undo" aria-label="Undo"></button>
    <button type="button" class="tool" data-do="redo" data-icon="redo" aria-label="Do again"></button>
    <button type="button" class="text-action" data-do="zoom"></button>
</div>
<p id="prepare-keys" class="visually-hidden">Drag to cover. With the keyboard: C adds a cover, Tab and the buttons below change it, arrow keys move it, Shift with arrow keys resizes it, Delete removes it, Control Z takes the last step back.</p>
<div class="code-warning" role="status" data-part="codes"><p class="problem" data-icon="alert"><span></span></p><button type="button" class="text-action" data-do="cover-codes">Cover it</button></div>
<div class="tabs" role="tablist">
    <button type="button" role="tab" data-tool="cover" data-icon="cover">Cover</button>
    <button type="button" role="tab" data-tool="stamp" data-icon="stamp">Stamp</button>
</div>
<div data-part="cover" class="panel">
    <p class="small" data-part="count" aria-live="polite"></p>
    <div data-part="adjust" class="panel">
        <div class="choice" role="radiogroup" aria-label="Arrows change">
            <button type="button" role="radio" data-size="no">Move</button>
            <button type="button" role="radio" data-size="yes">Size</button>
        </div>
        <div class="arrows">
            <button type="button" class="tool" data-nudge="-1 0" data-icon="back"></button>
            <button type="button" class="tool" data-nudge="0 -1" data-icon="back"></button>
            <button type="button" class="tool" data-nudge="0 1" data-icon="back"></button>
            <button type="button" class="tool" data-nudge="1 0" data-icon="back"></button>
            <button type="button" class="text-action" data-do="remove">Remove</button>
        </div>
    </div>
    <button type="button" class="text-action" data-do="add">Add a cover</button>
    <p class="small">Covers are solid and become part of a new picture. Your original stays as it is. A cover is painted a little larger than you draw it, because photos blur into the area around letters.</p>
</div>
<div data-part="stamp" class="panel">
    <label class="field">Purpose<input type="text" data-field="purpose" maxlength="40" placeholder="For flat viewing only" autocomplete="off"></label>
    <label class="field">Date<input type="text" data-field="date" maxlength="20" placeholder="No date" autocomplete="off"></label>
    <button type="button" class="btn btn-outline" data-do="stamp" data-icon="stamp"><span>Stamp it</span></button>
    <div data-part="stamp-settings" class="panel">
        <div class="choice" role="radiogroup" aria-label="Layout">
            <button type="button" role="radio" data-repeated="no">One stamp</button>
            <button type="button" role="radio" data-repeated="yes">All over</button>
        </div>
        <div class="slider"><label for="stamp-size">Size</label><output for="stamp-size"></output><input type="range" id="stamp-size" data-field="size" min="0.6" max="2" step="0.1"></div>
        <div class="slider"><label for="stamp-angle">Angle</label><output for="stamp-angle"></output><input type="range" id="stamp-angle" data-field="angle" min="-45" max="45" step="1"></div>
        <div class="slider"><label for="stamp-strength">Strength</label><output for="stamp-strength"></output><input type="range" id="stamp-strength" data-field="strength" min="0.3" max="1" step="0.05"></div>
        <button type="button" class="text-action" data-do="unstamp">Remove the stamp</button>
    </div>
    <p class="small">A stamp discourages reuse. It cannot prevent editing, and it does not make a copy official.</p>
</div>
<button type="button" class="btn btn-primary" data-do="use"><span>Use this copy</span></button>
<dialog data-part="leave"><h2>Discard your covers?</h2><p>If you go back now, the picture stays as it was before. Nothing on it will be covered.</p>
    <div class="actions"><button type="button" class="btn btn-block" data-do="keep"><span>Keep editing</span></button><button type="button" class="btn btn-outline" data-do="discard"><span>Discard</span></button></div></dialog>
<dialog data-part="code"><h2>A code can still be read</h2><p>A QR code or barcode often repeats what is printed, also what you covered. Anyone can read it with a phone.</p>
    <div class="actions"><button type="button" class="btn btn-block" data-do="keep"><span>Keep editing</span></button><button type="button" class="btn btn-outline" data-do="anyway"><span>Use it anyway</span></button></div></dialog>`;

/**
 * Shows the tool in an element. `onUse` gets the finished file and the work, so that it can be
 * opened again. Returns { editor, close }.
 */
export function mountPrepare(host, { picture, start, today, onUse, onBack, onProblem = () => {} }) {
    host.innerHTML = PAGE;
    drawIcons(host);
    const find = selector => host.querySelector(selector);
    const part = name => find(`[data-part="${name}"]`);
    const editor = new Editor(start);
    const small = fitted(picture, 1400);
    const board = part('board');
    const canvas = board.querySelector('canvas');
    const marks = board.querySelector('.marks');
    let tool = 'cover';
    let before = false;
    let resizing = false;
    let codes = null;
    let drawn = null;
    let view = { zoom: 1, x: 0, y: 0 };
    let queued = 0;

    board.style.aspectRatio = `${picture.width} / ${picture.height}`;
    board.style.setProperty('--ratio', picture.width / picture.height);
    canvas.width = small.width;
    canvas.height = small.height;

    const stillVisible = () => visibleCodes(codes ?? [], editor.work.covers.map(cover => grown(cover, picture)));

    function keep(next) {
        const zoom = Math.min(8, Math.max(1, next.zoom));
        const edge = value => Math.min(0, Math.max(1 - zoom, value));
        view = { zoom, x: edge(next.x), y: edge(next.y) };
    }

    function paint() {
        queued = 0;
        const { work } = editor;
        const shown = before ? small.canvas : render(small, work);
        canvas.getContext('2d').drawImage(shown, 0, 0);
        canvas.style.transform = `translate(${view.x * 100}%, ${view.y * 100}%) scale(${view.zoom})`;
        const place = (cover, name) => {
            const box = document.createElement('div');
            box.className = name;
            box.style.left = `${(view.x + cover.left * view.zoom) * 100}%`;
            box.style.top = `${(view.y + cover.top * view.zoom) * 100}%`;
            box.style.width = `${(cover.right - cover.left) * view.zoom * 100}%`;
            box.style.height = `${(cover.bottom - cover.top) * view.zoom * 100}%`;
            return box;
        };
        const selected = tool === 'cover' && !before ? work.covers[editor.selected] : null;
        marks.replaceChildren(...[drawn && place(drawn, 'drawing'), selected && place(selected, 'selected')].filter(Boolean));
    }

    function update() {
        queued ||= requestAnimationFrame(paint);
        const { work } = editor;
        const count = work.covers.length;
        const press = (selector, on) => {
            const button = find(selector);
            button.setAttribute(button.getAttribute('role') === 'tab' ? 'aria-selected' : 'aria-checked', on);
        };
        press('[data-show="after"]', !before);
        press('[data-show="before"]', before);
        press('[data-tool="cover"]', tool === 'cover');
        press('[data-tool="stamp"]', tool === 'stamp');
        press('[data-size="no"]', !resizing);
        press('[data-size="yes"]', resizing);
        press('[data-repeated="no"]', !work.stamp?.repeated);
        press('[data-repeated="yes"]', Boolean(work.stamp?.repeated));
        part('cover').hidden = tool !== 'cover';
        part('stamp').hidden = tool !== 'stamp';
        part('adjust').hidden = editor.selected === null;
        part('stamp-settings').hidden = !work.stamp;
        find('[data-do="stamp"]').hidden = Boolean(work.stamp);
        find('[data-do="undo"]').disabled = !editor.canUndo;
        find('[data-do="redo"]').disabled = !editor.canRedo;
        const next = view.zoom < 1.9 ? 2 : view.zoom < 3.9 ? 4 : 1;
        find('[data-do="zoom"]').textContent = next === 1 ? 'Whole picture' : `Look closer, ${next}\u00d7`;
        const said = !count ? 'Drag across anything they do not need to see.'
            : editor.selected !== null ? `Cover ${editor.selected + 1} of ${count} is selected. Drag its corners, or use the arrows for small steps.`
                : `${count} ${count === 1 ? 'area' : 'areas'} covered. Select a cover to change it.`;
        if (part('count').textContent !== said) part('count').textContent = said;
        const names = resizing ? ['Narrower', 'Shorter', 'Taller', 'Wider'] : ['Move left', 'Move up', 'Move down', 'Move right'];
        host.querySelectorAll('[data-nudge]').forEach((button, i) => button.setAttribute('aria-label', names[i]));
        board.setAttribute('aria-label', before ? 'The original picture' : 'The picture they get');
        const visible = stillVisible();
        part('codes').hidden = codes !== null && !visible.length;
        part('codes').querySelector('.icon').toggleAttribute('hidden', codes === null);
        find('[data-do="cover-codes"]').hidden = codes === null;
        const warning = codes === null ? 'Looking for QR codes and barcodes\u2026'
            : `${visible.length === 1 ? 'This looks like a code. It' : `These look like ${visible.length} codes. They`} may repeat what you covered. Ember can miss others.`;
        const words = part('codes').querySelector('span');
        if (words.textContent !== warning) words.textContent = warning;
        find('[data-do="use"]').disabled = editor.isEmpty || codes === null;
        for (const input of host.querySelectorAll('[data-field]')) {
            const value = work.stamp?.[input.dataset.field];
            if (value !== undefined && String(value) !== input.value.trim()) input.value = value;
            const output = input.parentElement.querySelector('output');
            if (output && value !== undefined) output.textContent = input.dataset.field === 'angle' ? `${value}\u00b0` : `${Math.round(value * 100)}%`;
        }
    }

    // Pointers. One draws, resizes or moves. Two look closer, and drop what the first had begun.
    const fingers = new Map();
    let hold = null;
    let looking = null;
    const spot = event => {
        const box = board.getBoundingClientRect();
        return [(event.clientX - box.left) / box.width, (event.clientY - box.top) / box.height];
    };
    const inside = ([x, y]) => [Math.min(1, Math.max(0, (x - view.x) / view.zoom)), Math.min(1, Math.max(0, (y - view.y) / view.zoom))];
    const spread = () => {
        const [[ax, ay], [bx, by]] = [...fingers.values()];
        return { x: (ax + bx) / 2, y: (ay + by) / 2, size: Math.max(0.01, Math.hypot(ax - bx, (ay - by) * (board.clientHeight / board.clientWidth))) };
    };
    board.addEventListener('pointerdown', event => {
        if (event.button) return;
        board.setPointerCapture(event.pointerId);
        fingers.set(event.pointerId, spot(event));
        if (fingers.size === 2) {
            hold = drawn = editor.moving = null;
            looking = { ...spread(), view };
            return update();
        }
        if (fingers.size > 2 || before) return;
        const [x, y] = inside(spot(event));
        const cover = editor.work.covers[editor.selected];
        const reach = (event.pointerType === 'mouse' ? 9 : 22) / view.zoom;
        const grip = tool === 'cover' && cover && gripAt(cover, x, y, reach / board.clientWidth, reach / board.clientHeight);
        hold = { x, y, at: [event.clientX, event.clientY], moved: false, kind: tool === 'stamp' ? 'stamp' : grip ? 'resize' : cover && contains(cover, x, y) ? 'move' : 'draw', grip, cover };
    });
    board.addEventListener('pointermove', event => {
        if (!fingers.has(event.pointerId)) return;
        fingers.set(event.pointerId, spot(event));
        if (looking && fingers.size >= 2) {
            const now = spread();
            const zoom = Math.min(8, Math.max(1, (looking.view.zoom * now.size) / looking.size));
            const grow = zoom / looking.view.zoom;
            keep({ zoom, x: now.x - (looking.x - looking.view.x) * grow, y: now.y - (looking.y - looking.view.y) * grow });
            return update();
        }
        if (!hold) return;
        if (!hold.moved && Math.hypot(event.clientX - hold.at[0], event.clientY - hold.at[1]) < 4) return;
        hold.moved = true;
        const [x, y] = inside(spot(event));
        const { work } = editor;
        if (hold.kind === 'draw') drawn = between(hold.x, hold.y, x, y);
        else if (hold.kind === 'resize') editor.moving = editor.with(editor.selected, hold.grip(x, y));
        else if (hold.kind === 'move') editor.moving = editor.with(editor.selected, movedBy(hold.cover, x - hold.x, y - hold.y));
        else if (work.stamp) editor.moving = { ...work, stamp: { ...work.stamp, x, y } };
        update();
    });
    const lift = (event, finished) => {
        if (!fingers.delete(event.pointerId)) return;
        if (!fingers.size) looking = null;
        const held = hold;
        if (fingers.size) return;
        hold = null;
        const cover = drawn;
        drawn = null;
        if (held && finished) {
            if (!held.moved && held.kind === 'stamp') {
                if (editor.work.stamp) editor.change({ ...editor.work, stamp: { ...editor.work.stamp, x: held.x, y: held.y } });
            } else if (!held.moved) {
                const under = editor.work.covers.findLastIndex(old => contains(old, held.x, held.y));
                editor.selected = under < 0 ? null : under;
            } else if (held.kind === 'draw') {
                if (cover && (cover.right - cover.left) * board.clientWidth * view.zoom > 6 && (cover.bottom - cover.top) * board.clientHeight * view.zoom > 3) editor.add(cover);
            } else {
                editor.change(editor.work);
            }
        }
        editor.moving = null;
        update();
    };
    board.addEventListener('pointerup', event => {
        if (hold?.moved) board.dispatchEvent(new PointerEvent('pointermove', event));
        lift(event, true);
    });
    board.addEventListener('pointercancel', event => lift(event, false));
    board.addEventListener('wheel', event => {
        if (!event.ctrlKey) return;
        event.preventDefault();
        const [x, y] = spot(event);
        const zoom = Math.min(8, Math.max(1, view.zoom * Math.exp(-event.deltaY / 200)));
        keep({ zoom, x: x - (x - view.x) * (zoom / view.zoom), y: y - (y - view.y) * (zoom / view.zoom) });
        update();
    }, { passive: false });

    const actions = {
        undo: () => editor.undo(),
        redo: () => editor.redo(),
        add: () => editor.add({ left: 0.25, top: 0.46, right: 0.75, bottom: 0.54 }),
        remove: () => editor.remove(),
        'cover-codes': () => editor.change({ ...editor.work, covers: [...editor.work.covers, ...stillVisible()] }),
        stamp: () => {
            const purpose = find('[data-field="purpose"]').value.trim();
            if (!purpose) return find('[data-field="purpose"]').focus();
            editor.change({ ...editor.work, stamp: { ...STAMP, purpose, date: find('[data-field="date"]').value.trim() } });
            navigator.vibrate?.(18);
            return null;
        },
        unstamp: () => editor.change({ ...editor.work, stamp: null }),
        zoom: () => {
            const zoom = view.zoom < 1.9 ? 2 : view.zoom < 3.9 ? 4 : 1;
            const cover = editor.work.covers[editor.selected] ?? { left: 0, top: 0, right: 1, bottom: 1 };
            keep({ zoom, x: 0.5 - ((cover.left + cover.right) / 2) * zoom, y: 0.5 - ((cover.top + cover.bottom) / 2) * zoom });
        },
        back: () => (editor.changed ? part('leave').showModal() : onBack()),
        discard: () => {
            part('leave').close();
            onBack();
        },
        use: () => (stillVisible().length ? part('code').showModal() : use()),
        keep: () => host.querySelectorAll('dialog').forEach(dialog => dialog.close()),
        anyway: () => {
            part('code').close();
            use();
        },
    };
    async function use() {
        const button = find('[data-do="use"]');
        button.disabled = true;
        try {
            const { work } = editor;
            const file = await exportCopy(picture, work);
            onUse(file, work);
        } catch {
            onProblem();
            button.disabled = false;
        }
    }
    const listen = event => {
        const button = event.target.closest('button');
        if (!button || !host.contains(button)) return;
        const { show, tool: nextTool, size, repeated, nudge } = button.dataset;
        if (show) before = show === 'before';
        else if (nextTool) tool = nextTool;
        else if (size) resizing = size === 'yes';
        else if (repeated) editor.change({ ...editor.work, stamp: { ...editor.work.stamp, repeated: repeated === 'yes' } });
        else if (nudge) editor.nudge(...nudge.split(' ').map(Number), resizing);
        else actions[button.dataset.do]?.();
        update();
        // A button that has done its work disappears. The keyboard goes on from the place next to it.
        if (!button.isConnected || button.offsetParent || find('dialog[open]')) return;
        const next = { stamp: '[data-repeated="no"]', unstamp: '[data-field="purpose"]' }[button.dataset.do];
        (next ? find(next) : board).focus({ preventScroll: true });
    };
    host.addEventListener('click', listen);
    host.addEventListener('input', event => {
        const { field } = event.target.dataset;
        if (!field || !editor.work.stamp) return;
        const value = event.target.type === 'range' ? Number(event.target.value) : event.target.value.trim();
        // A stamp without words would be an empty box. The last words stay until there are new ones.
        if (field === 'purpose' && !value) return;
        editor.change({ ...editor.work, stamp: { ...editor.work.stamp, [field]: value } }, field);
        update();
    });
    host.addEventListener('change', () => editor.seal());
    const keys = event => {
        const typing = event.target.matches('input');
        if ((event.ctrlKey || event.metaKey) && event.key.toLowerCase() === 'z' && !typing) {
            if (event.shiftKey) editor.redo();
            else editor.undo();
        } else if (event.key === 'Escape' && !find('dialog[open]')) {
            actions.back();
        } else if (event.target !== board || event.ctrlKey || event.metaKey) {
            return;
        } else if (event.key.toLowerCase() === 'c') {
            actions.add();
        } else if (['Delete', 'Backspace'].includes(event.key)) {
            editor.remove();
        } else if (event.key.startsWith('Arrow') && editor.selected !== null) {
            const [x, y] = { ArrowLeft: [-1, 0], ArrowRight: [1, 0], ArrowUp: [0, -1], ArrowDown: [0, 1] }[event.key];
            editor.nudge(x, y, event.shiftKey);
        } else {
            return;
        }
        event.preventDefault();
        update();
    };
    host.addEventListener('keydown', keys);

    find('h1').focus({ preventScroll: true });
    find('[data-field="date"]').value = editor.work.stamp?.date ?? today;
    update();
    // After the first picture is on screen, because this takes a moment.
    setTimeout(() => {
        try {
            codes = findCodes(picture);
        } catch {
            codes = [];
        }
        update();
    }, 60);
    return { editor, get codes() { return codes; } };
}
