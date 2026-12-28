// The sender's side of a request, with sample files. This is not connected to anything: no
// network code, no encryption, no file picker. Its policy also refuses every connection.
// The relay does not serve it.

import { drawFolder, drawIcons, drawRuler, durationText, tear } from '../ui.js';
import facade from './facade.webp';
import specimen from './specimen.webp';

const byId = id => document.getElementById(id);
const setHidden = (element, hidden) => element.classList.toggle('hidden', hidden);

const VIEWS = {
    request: ['Someone needs files from you', 'Ember does not know who. Check with the person who showed you the code.'],
    files: ['Rental documents', ''],
    prepare: ['Cover and stamp', 'Drag across anything they do not need to see.'],
    match: ['Do they see this code too?', 'Compare it with their screen before anything is sent.'],
    sending: ['Sending', ''],
    sent: ['Sent. No opening reported yet.', ''],
    stopped: ['Stopped. Nothing was sent.', 'Ask them to show their code again.'],
    closed: ['This request is closed', 'Ask them for a new code.'],
    failed: ['The relay did not answer', 'Check your connection, then try again. Your files are still on this device.'],
};

let files = [];
let view = '';

function go(next) {
    view = next;
    if (next === 'request') files = [];
    if (next === 'files' && !files.length) {
        files = [
            { id: 'specimen', name: 'Specimen card.jpg', size: '1.2 MB', picture: specimen },
            { id: 'brief', name: 'Contract.pdf', size: '0.4 MB' },
        ];
    }
    for (const section of document.querySelectorAll('[data-view]')) setHidden(section, section.dataset.view !== next);
    const [title, note] = VIEWS[next];
    byId('title').textContent = title;
    byId('note').textContent = note;
    setHidden(byId('note'), !note);
    setHidden(byId('folder'), !['request', 'files', 'closed'].includes(next));
    drawFolder(byId('folder'), files);
    if (next === 'files') listFiles();
    if (next === 'prepare') drawPicture();
    document.body.classList.remove('is-over');
    byId('title').focus({ preventScroll: true });
    scrollTo(0, 0);
}

function listFiles() {
    byId('files').replaceChildren(...files.map(file => {
        const row = document.createElement('li');
        const picture = file.picture ? new Image() : document.createElement('div');
        if (file.picture) Object.assign(picture, { src: file.picture, alt: '' });
        else picture.className = 'blank';
        const words = document.createElement('div');
        const name = document.createElement('p');
        name.className = 'file-name';
        name.textContent = file.name;
        const size = document.createElement('p');
        size.className = 'fact small';
        size.textContent = file.size;
        words.append(name, size);
        row.append(picture, words);
        if (file.id === 'specimen') {
            const prepare = document.createElement('button');
            prepare.type = 'button';
            prepare.dataset.icon = 'cover';
            prepare.setAttribute('aria-label', `Cover and stamp ${file.name}`);
            prepare.append('Cover');
            prepare.addEventListener('click', () => go('prepare'));
            row.append(prepare);
        }
        return row;
    }));
    drawIcons(byId('files'));
}

// Cover and stamp. Covers are painted into a new picture, never laid over the old one.
const canvas = byId('picture');
const original = new Image();
const LINES = [[0.32, 0.375, 0.62, 0.445], [0.32, 0.51, 0.83, 0.58], [0.32, 0.645, 0.72, 0.715], [0.79, 0.67, 0.98, 0.95]];
let covers = [];
let stamped = false;
let dragging = null;

function drawPicture() {
    if (!original.naturalWidth) {
        original.src = specimen;
        original.decode().then(drawPicture);
        return;
    }
    canvas.width = original.naturalWidth;
    canvas.height = original.naturalHeight;
    const paint = canvas.getContext('2d');
    paint.drawImage(original, 0, 0);
    paint.fillStyle = '#000';
    for (const [l, t, r, b] of dragging ? [...covers, dragging] : covers) {
        paint.fillRect(Math.floor(l * canvas.width), Math.floor(t * canvas.height), Math.ceil((r - l) * canvas.width), Math.ceil((b - t) * canvas.height));
    }
    byId('cover-state').textContent = covers.length === 1 ? '1 area covered.' : `${covers.length} areas covered.`;
    byId('undo').disabled = !covers.length && !stamped;
    setHidden(byId('stamp'), !stamped);
}

const at = event => {
    const box = canvas.getBoundingClientRect();
    return [(event.clientX - box.left) / box.width, (event.clientY - box.top) / box.height].map(n => Math.min(1, Math.max(0, n)));
};
canvas.addEventListener('pointerdown', event => {
    canvas.setPointerCapture(event.pointerId);
    const [x, y] = at(event);
    dragging = [x, y, x, y];
    dragging.from = [x, y];
});
canvas.addEventListener('pointermove', event => {
    if (!dragging) return;
    const [x, y] = at(event);
    const [fx, fy] = dragging.from;
    dragging = Object.assign([Math.min(x, fx), Math.min(y, fy), Math.max(x, fx), Math.max(y, fy)], { from: [fx, fy] });
    drawPicture();
});
canvas.addEventListener('pointerup', () => {
    if (dragging && dragging[2] - dragging[0] > 0.02 && dragging[3] - dragging[1] > 0.01) covers.push([...dragging]);
    dragging = null;
    drawPicture();
});
canvas.addEventListener('pointercancel', () => {
    dragging = null;
    drawPicture();
});
canvas.addEventListener('keydown', event => {
    if (event.key.toLowerCase() !== 'c' || covers.length >= LINES.length) return;
    covers.push(LINES[covers.length]);
    drawPicture();
});
byId('do-stamp').addEventListener('click', () => {
    stamped = true;
    byId('stamp-date').textContent = new Date().toLocaleDateString('en-GB', { day: 'numeric', month: 'short', year: 'numeric' });
    const mark = byId('stamp');
    mark.classList.remove('is-landing-stamp');
    drawPicture();
    void mark.offsetWidth;
    mark.classList.add('is-landing-stamp');
    navigator.vibrate?.(18);
});
byId('undo').addEventListener('click', () => {
    if (stamped) stamped = false;
    else covers.pop();
    drawPicture();
});
byId('use-copy').addEventListener('click', () => {
    if (stamped) {
        const paint = canvas.getContext('2d');
        const mark = byId('stamp');
        const unit = canvas.width / canvas.clientWidth;
        paint.translate((mark.offsetLeft + mark.offsetWidth / 2) * unit, (mark.offsetTop + mark.offsetHeight / 2) * unit);
        paint.rotate(-0.122);
        paint.scale(unit, unit);
        const [w, h] = [mark.offsetWidth, mark.offsetHeight];
        paint.strokeStyle = paint.fillStyle = '#d43c10';
        paint.lineWidth = 1.6;
        paint.strokeRect(-w / 2, -h / 2, w, h);
        paint.textAlign = 'center';
        paint.font = '600 13px Inter';
        paint.fillText('For flat viewing only', 0, 0);
        paint.font = '11px Mono';
        paint.fillText(byId('stamp-date').textContent, 0, h / 2 - 8);
    }
    files = files.map(file => (file.id === 'specimen' ? { ...file, name: 'Prepared copy.jpg', picture: canvas.toDataURL('image/jpeg', 0.9) } : file));
    byId('folder').dataset.files = '';
    go('files');
});

// The ticket. It tears only when the pretend relay reports a confirmed opening.
let asked = 0;
const later = minutes => new Date(Date.now() + minutes * 60_000).toLocaleTimeString('en-GB', { hour: '2-digit', minute: '2-digit' });

function rows(opening, copy) {
    byId('row-opening').textContent = opening;
    byId('row-copy').textContent = copy;
}

function finish(title) {
    byId('title').textContent = title;
    setHidden(byId('ask'), true);
    setHidden(byId('take-back'), true);
    document.body.classList.add('is-over');
    setHidden(byId('keep-open'), true);
}

byId('matches').addEventListener('click', async () => {
    go('sending');
    for (let percent = 0; percent <= 100; percent += 10) {
        byId('sending').style.width = `${percent}%`;
        await new Promise(done => setTimeout(done, 90));
    }
    const minutes = byId('minutes').value * 30;
    asked = 0;
    byId('ticket-facts').textContent = `${files.length} files \u00b7 1.6 MB`;
    byId('row-limit').textContent = `${later(minutes)}, in ${durationText(minutes)}`;
    rows('Nothing reported. That does not prove it was unopened.', `Kept until ${later(minutes)}`);
    setHidden(byId('ask'), false);
    setHidden(byId('take-back'), false);
    setHidden(byId('keep-open'), false);
    byId('ticket').className = 'ticket is-printing';
    for (const half of byId('ticket').children) half.style.clipPath = '';
    go('sent');
});
byId('ask').addEventListener('click', () => {
    asked++;
    if (asked === 1) {
        byId('title').textContent = 'Opening started';
        rows('Someone started. Nothing reported yet.', byId('row-copy').textContent);
        return;
    }
    if (!byId('once').checked) {
        rows('Cannot be known for a transfer that opens more than once', byId('row-copy').textContent);
        return;
    }
    rows(`An opening was reported, ${later(0)}`, `Relay reports it deleted, ${later(0)}`);
    finish('Reported opened');
    tear(byId('ticket'));
    navigator.vibrate?.([8, 40, 14]);
});
byId('take-back').addEventListener('click', () => {
    rows('Nothing reported. That does not prove it was unopened.', `Relay reports it deleted, ${later(0)}`);
    finish('You cancelled it');
});

for (const button of document.querySelectorAll('[data-go]')) button.addEventListener('click', () => go(button.dataset.go));
drawIcons();
drawRuler(byId('ruler'), byId('limit'));
// #closed and #failed show the states that need a relay to reach.
go(['closed', 'failed'].includes(location.hash.slice(1)) ? location.hash.slice(1) : 'request');
