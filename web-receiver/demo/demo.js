// The sender's side of a request, with sample files. This is not connected to anything: no
// network code, no encryption, no file picker, and a policy that refuses every connection. The
// code to compare is written below and protects nothing. The relay does not serve this page.
//
// Cover and stamp is the real tool, working on a sample card.

import { loadPicture } from '../prepare.js';
import { mountPrepare } from '../prepare-view.js';
import { drawFolder, drawIcons, drawRuler, durationText, tear } from '../ui.js';
import facade from './facade.webp';
import specimen from './specimen.webp';

const byId = id => document.getElementById(id);
const setHidden = (element, hidden) => element.classList.toggle('hidden', hidden);
const pause = time => new Promise(done => setTimeout(done, time));
const clock = (minutes = 0) => new Date(Date.now() + minutes * 60_000).toLocaleTimeString('en-GB', { hour: '2-digit', minute: '2-digit' });

// What the pretend receiver and relay do. The first is what usually happens.
const SITUATIONS = {
    usual: 'Everything works',
    queue: 'You wait for a turn',
    away: 'They are not connected',
    differ: 'They see a different code',
    refuse: 'They say no',
    timeout: 'Nobody answers',
    closed: 'The request has ended',
    offline: 'You lose the connection',
    slow: 'The upload is interrupted',
    unopened: 'The time runs out',
    race: 'You cancel while they open it',
};

const VIEWS = {
    request: ['Someone needs files from you', 'Ember does not know who. Check with the person who showed you the code.'],
    files: ['Your files', 'Look at what they get before you send it.'],
    prepare: ['Cover and stamp', ''],
    queue: ['Getting ready', 'Keep this page open.'],
    match: ['Do they see this code too?', 'Look at their phone, or let them read it out. Nothing has been sent.'],
    confirming: ['Waiting for them', ''],
    sending: ['Sending', 'Keep this page open until it is done.'],
    sent: ['Sent. No opening reported yet.', ''],
};

// Every way it can stop. In all of them, nothing has reached the other person.
const ENDS = {
    differ: ['The codes differ', 'Nothing was sent. Do not use that QR code again. Ask them to show you a new one on their own phone.', 'Start again'],
    refuse: ['They stopped', 'Nothing was sent. Ask them what happened before you try again.', 'Try again'],
    left: ['You stopped', 'Nothing was sent. Your files are still on this device.', 'Start again'],
    timeout: ['Nobody confirmed in time', 'Nothing was sent. You both have two minutes to compare the codes.', 'Try again'],
    away: ['They are not connected', 'Nothing was sent. Their phone has to show the request while you compare the codes.', 'Try again'],
    closed: ['This request is not taking files', 'It has ended, or it was closed. Nothing was sent. Ask them for a new code.', 'Start again'],
    offline: ['You are offline', 'Nothing was sent. Check your connection, then compare a new code. Your files are still on this device.', 'Try again'],
    cancelled: ['You cancelled it', 'The upload stopped, and the relay reports that it deleted what had arrived. They cannot open anything.', 'Send again'],
};

let files = [];
let round = 0;
let asked = 0;
let card = null;
let work;
const situation = byId('situation');
for (const [value, name] of Object.entries(SITUATIONS)) situation.add(new Option(name, value));

function go(next, [title, note] = VIEWS[next]) {
    // Whatever was still going on belongs to the screen before.
    round++;
    for (const section of document.querySelectorAll('[data-view]')) setHidden(section, section.dataset.view !== next);
    byId('title').textContent = title;
    byId('note').textContent = note;
    setHidden(byId('note'), !note);
    setHidden(byId('folder'), !['request', 'files', 'ended'].includes(next));
    drawFolder(byId('folder'), files);
    document.body.dataset.showing = next;
    document.body.classList.remove('is-over');
    if (next !== 'prepare') byId('title').focus({ preventScroll: true });
    scrollTo(0, 0);
    return round;
}

function end(reason) {
    const [title, note, action] = ENDS[reason];
    byId('folder').dataset.files = '';
    document.querySelector('[data-act="again"] span').textContent = action;
    document.querySelector('[data-act="again"]').dataset.to = action === 'Start again' ? 'request' : 'files';
    go('ended', [title, note]);
}

function showFiles() {
    if (!files.length) {
        files = [
            { id: 'specimen', name: 'Specimen card.jpg', size: '1.2 MB', picture: specimen },
            { id: 'facade', name: 'Facade.jpg', size: '7.6 MB', picture: facade },
            { id: 'brief', name: 'Contract.pdf', size: '0.4 MB' },
        ];
    }
    go('files');
    byId('files').replaceChildren(...files.map(file => {
        const row = document.createElement('li');
        const picture = file.picture ? Object.assign(new Image(), { src: file.picture, alt: '' }) : Object.assign(document.createElement('div'), { className: 'blank' });
        const words = document.createElement('div');
        words.append(
            Object.assign(document.createElement('p'), { className: 'file-name', textContent: file.name }),
            Object.assign(document.createElement('p'), { className: 'fact small', textContent: file.size }),
        );
        row.append(picture, words);
        if (file.id === 'specimen') {
            const prepare = Object.assign(document.createElement('button'), { type: 'button', textContent: 'Cover' });
            prepare.dataset.icon = 'cover';
            prepare.setAttribute('aria-label', `Cover and stamp ${file.name}`);
            prepare.addEventListener('click', openPrepare);
            row.append(prepare);
        }
        return row;
    }));
    drawIcons(byId('files'));
}

async function openPrepare() {
    go('prepare');
    // The sample is part of this page, so nothing is fetched.
    card ??= await loadPicture(new Blob([Uint8Array.from(atob(specimen.split(',')[1]), c => c.charCodeAt(0))]));
    mountPrepare(byId('prepare'), {
        picture: card, start: work, today: new Date().toLocaleDateString('en-GB', { day: 'numeric', month: 'short', year: 'numeric' }),
        onUse(file, next) {
            work = next;
            files = files.map(old => (old.id === 'specimen' ? { ...old, name: 'Prepared copy.jpg', size: `${(file.size / 1048576).toFixed(1)} MB`, picture: URL.createObjectURL(file) } : old));
            showFiles();
        },
        onBack: showFiles,
        onProblem: () => { byId('note').textContent = 'This browser could not make the copy. Nothing was changed.'; setHidden(byId('note'), false); },
    });
}

async function connect() {
    const mine = go('queue');
    const gone = () => mine !== round;
    const words = byId('queue-words');
    const is = situation.value;
    words.textContent = 'Connecting to their phone.';
    await pause(900);
    if (gone()) return;
    if (is === 'closed') return void end('closed');
    if (is === 'offline') return void end('offline');
    if (is === 'away') {
        words.textContent = 'They are not connected right now. Waiting a moment longer.';
        await pause(3500);
        return void (gone() || end('away'));
    }
    if (is === 'queue') {
        // Never a number of people: a sender must not learn about other senders.
        words.textContent = 'Waiting for them to be ready. This can take a few minutes.';
        await pause(4000);
        if (gone()) return;
    }
    await compare();
}

async function compare() {
    const mine = go('match');
    navigator.vibrate?.(12);
    for (let left = situation.value === 'timeout' ? 6 : 120; left > 0; left--) {
        byId('match-time').textContent = `${Math.floor(left / 60)}:${String(left % 60).padStart(2, '0')} left`;
        await pause(1000);
        if (mine !== round) return;
    }
    end('timeout');
}

async function confirm() {
    const mine = go('confirming');
    await pause(1500);
    if (mine !== round) return;
    if (['differ', 'refuse'].includes(situation.value)) return void end(situation.value);
    await send();
}

async function send() {
    const mine = go('sending');
    const words = byId('sending-words');
    for (let percent = 0; percent <= 100; percent += 5) {
        byId('sending').style.width = `${percent}%`;
        words.textContent = `Pretending to encrypt and upload, ${percent}%`;
        if (percent === 45 && situation.value === 'slow') {
            words.textContent = 'The connection was lost. What has arrived is kept. Going on as soon as you are back.';
            await pause(3000);
        }
        await pause(110);
        if (mine !== round) return;
    }
    ticket();
}

// The ticket. It tears only when the pretend relay reports an opening.
function rows(opening, copy) {
    byId('row-opening').textContent = opening;
    byId('row-copy').textContent = copy;
}

const WHILE = {
    once: 'You can cancel until an opening is reported or the time runs out.',
    many: 'You can cancel until the time runs out.',
};
const COPIES = ' Cancelling cannot remove a copy they saved.';
const NOTHING = 'Nothing reported. That does not prove it was unopened.';

function ticket() {
    const minutes = byId('minutes').value * 30;
    asked = 0;
    byId('ticket-facts').textContent = `${files.length} files\u00a0\u00b7 9.2 MB`;
    byId('row-limit').textContent = `${clock(minutes)}, in ${durationText(minutes)}`;
    rows(NOTHING, `Kept until ${clock(minutes)}`);
    byId('ticket').className = 'ticket is-printing';
    for (const half of byId('ticket').children) half.style.clipPath = '';
    byId('mark').hidden = true;
    setHidden(byId('ticket-actions'), false);
    byId('ticket-note').textContent = WHILE[byId('once').checked ? 'once' : 'many'] + COPIES;
    byId('ticket-small').textContent = 'This page is the only place that can cancel, unless you keep the ticket. The ticket cannot open the files.';
    go('sent');
    if (situation.value === 'unopened') {
        const mine = round;
        pause(4500).then(() => mine === round && over('Time ran out', NOTHING, 'EXPIRED', 'It can no longer be opened from the relay. A copy they saved before stays with them.'));
    }
}

function over(title, opening, mark, note) {
    rows(opening, `Relay reports it deleted, ${clock()}`);
    byId('title').textContent = title;
    setHidden(byId('ticket-actions'), true);
    document.body.classList.add('is-over');
    byId('ticket-note').textContent = note;
    byId('ticket-small').textContent = '';
    byId('mark').textContent = mark ?? '';
    byId('mark').hidden = !mark;
}

const ACTIONS = {
    ready: connect,
    yes: confirm,
    no: () => end('differ'),
    leave: () => end('left'),
    again: button => (button.dataset.to === 'request' ? start() : showFiles()),
    'cancel-sending': () => end('cancelled'),
    keep: () => { byId('ticket-small').textContent = 'This is a demo. In Ember, this copies a private link that can cancel the transfer and show this receipt. It cannot open the files.'; },
    'take-back': () => {
        const started = asked > 0 || situation.value === 'race';
        over(
            'You cancelled it', started ? 'Someone had started. They may have part or all of it.' : NOTHING, 'CANCELLED',
            `${started ? 'Cancelling stopped what they had not downloaded yet.' : 'The files can no longer be opened from the relay.'} A copy they saved stays with them.`,
        );
    },
    ask: () => {
        asked++;
        if (!byId('once').checked) return rows('Cannot be known for a transfer that opens more than once', byId('row-copy').textContent);
        if (asked === 1) {
            byId('title').textContent = 'Opening started';
            return rows('Someone started. Nothing reported yet.', byId('row-copy').textContent);
        }
        over('Reported opened', `An opening was reported, ${clock()}`, null, 'It can no longer be cancelled. The report came through the relay. It does not prove who opened it, and a copy they saved stays with them.');
        tear(byId('ticket'));
        return navigator.vibrate?.([8, 40, 14]);
    },
};

function start() {
    files = [];
    work = undefined;
    byId('folder').dataset.files = '';
    go('request');
}

document.addEventListener('click', event => {
    const button = event.target.closest('[data-act], [data-go]');
    if (button?.dataset.go) showFiles();
    else if (button) ACTIONS[button.dataset.act](button);
});
situation.addEventListener('change', start);
drawIcons();
drawRuler(byId('ruler'), byId('limit'));
// #closed, #differ and the others start with that situation, for pictures and for showing it.
if (location.hash.slice(1) in SITUATIONS) situation.value = location.hash.slice(1);
start();
