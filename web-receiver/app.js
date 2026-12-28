// Ember Web Receiver Application (ESM)
// Client-side drop decryption adhering to docs/protocol-spec.md

import {
    initSodium,
    parseLink,
    unwrapKey,
    deriveContentKey,
    DropOpener
} from './crypto.js';
import { BUNDLE_VERSION, readBundle, safeName } from './bundle.js';
import { drawFolder, drawIcons, icon } from './ui.js';

let parsedLinkData = null;
let remoteBlobMetadata = null;
// Claim held for a burn drop: { blobId, token }. Kept across retries, because the
// relay rejects a second claim and deletes the drop if this one never finishes.
let heldClaim = null;
// The transfer being opened: { blobId, masterKey, opener, pieces, next }. The pieces are decrypted
// but not yet a file: nothing is done with them until the opener says that all of it is there.
let download = null;
// Addresses of the files on screen, so that their memory is freed when they leave it.
let saved = [];
// What "Try again" does.
let retry = () => openFromAddress();

const byId = id => document.getElementById(id);

const views = {
    input: byId('view-input'),
    loading: byId('view-loading'),
    details: byId('view-details'),
    progress: byId('view-progress'),
    result: byId('view-result'),
    error: byId('view-error')
};

const el = {
    boxTitle: byId('box-title'),
    boxNote: byId('box-note'),
    folder: byId('folder'),
    timeLeft: byId('meta-expires'),
    openings: byId('meta-openings'),
    locked: byId('meta-locked'),
    loadingText: byId('loading-text'),
    formLink: byId('form-link'),
    inputLink: byId('input-link'),
    burnNotice: byId('burn-notice'),
    formOpen: byId('form-open'),
    passphraseContainer: byId('passphrase-container'),
    inputPassphrase: byId('input-passphrase'),
    passphraseError: byId('passphrase-error'),
    metaBlobId: byId('meta-blob-id'),
    metaSize: byId('meta-size'),
    metaParts: byId('meta-parts'),
    progressStatus: byId('progress-status'),
    progressFill: byId('progress-fill'),
    progressText: byId('progress-text'),
    textPreviewContainer: byId('text-preview-container'),
    textPreview: byId('text-preview'),
    fileSummary: byId('file-summary'),
    fileList: byId('file-list'),
    resFilename: byId('res-filename'),
    resMeta: byId('res-meta'),
    btnCopyText: byId('btn-copy-text'),
    btnSave: byId('btn-save'),
    resultBurnStatus: byId('result-burn-status'),
    errorMessage: byId('error-message'),
    btnRetry: byId('btn-retry')
};

function setHidden(element, hidden) {
    element.classList.toggle('hidden', hidden);
}

function switchView(viewName) {
    for (const [name, view] of Object.entries(views)) {
        setHidden(view, name !== viewName);
    }
}

/** The headline, a line under it, and the folder with [files] when it says something. */
function setLead(title, { note = '', files = null } = {}) {
    el.boxTitle.textContent = title;
    el.boxNote.textContent = note;
    setHidden(el.boxNote, !note);
    setHidden(el.folder, !files);
    if (files) drawFolder(el.folder, files);
}

function showError(title, message) {
    setLead(title);
    setHidden(el.btnRetry, false);
    el.errorMessage.textContent = message;
    switchView('error');
}

function showGone(title = 'This transfer is gone', message = 'It was opened, cancelled, or its time ran out. If you were meant to be the only one, tell the sender.') {
    showError(title, message);
    setLead(title, { files: [] });
    setHidden(el.btnRetry, true);
}

function showTimeLeft(expiresTimestamp) {
    const seconds = Math.max(0, expiresTimestamp - Math.floor(Date.now() / 1000));
    el.timeLeft.textContent = `${formatDuration(seconds)} left`;
}

function formatDuration(seconds) {
    const hours = Math.floor(seconds / 3600);
    const minutes = Math.floor((seconds % 3600) / 60);
    if (hours > 0) return `${hours} h ${minutes} min`;
    return minutes > 0 ? `${minutes} min` : 'Less than a minute';
}

function formatBytes(bytes) {
    if (bytes === 0) return '0 B';
    const k = 1024;
    const sizes = ['B', 'KB', 'MB', 'GB'];
    const i = Math.floor(Math.log(bytes) / Math.log(k));
    return parseFloat((bytes / Math.pow(k, i)).toFixed(1)) + ' ' + sizes[i];
}

function showProgress(label, percent) {
    el.progressStatus.textContent = label;
    el.progressFill.style.width = `${percent}%`;
    el.progressText.textContent = `${percent}%`;
}

function showPassphraseError(message) {
    el.passphraseError.textContent = message;
    setHidden(el.passphraseError, !message);
    el.inputPassphrase.setAttribute('aria-invalid', String(Boolean(message)));
}

function showLinkForm() {
    setLead('Just the file.', { note: 'Someone sent you an Ember link? Paste it here.', files: [] });
    switchView('input');
}

async function loadDrop(linkString) {
    saved.forEach(address => URL.revokeObjectURL(address));
    saved = [];
    setLead('Checking the link');
    el.loadingText.textContent = 'Asking the relay';
    switchView('loading');

    try {
        parsedLinkData = parseLink(linkString);
    } catch {
        showError('This link is not complete', 'Part of it is missing or changed. Copy the whole link again, including everything after the # sign.');
        return;
    }

    // If blobId was not embedded in the URL path, try window.location pathname
    if (!parsedLinkData.blobId) {
        const pathParts = window.location.pathname.split('/');
        const lastPart = pathParts[pathParts.length - 1];
        if (lastPart && lastPart !== 'd' && lastPart !== '') {
            parsedLinkData.blobId = lastPart;
        }
    }

    if (!parsedLinkData.blobId) {
        showError('This link is not complete', 'It does not say what to open. Copy the whole link again.');
        return;
    }

    try {
        // Safe GET request: never contains hash fragment, never burns the blob
        const res = await fetch(`/v1/blobs/${parsedLinkData.blobId}`);
        if (res.status === 404 || res.status === 410) {
            showGone();
            return;
        }
        if (!res.ok) {
            throw new Error(`HTTP ${res.status}`);
        }
        remoteBlobMetadata = await res.json();
    } catch {
        showError('The relay did not answer', 'Check your connection, then try again. Nothing has been opened.');
        return;
    }

    const { burn } = remoteBlobMetadata;
    setLead(burn ? 'This opens once' : 'A transfer for you', { note: 'Ember does not know who sent this. Open it only if you expected it.' });
    el.openings.textContent = burn ? 'One opening' : 'Opens until it expires';
    setHidden(el.locked, !parsedLinkData.isProtected);
    showTimeLeft(remoteBlobMetadata.expires_at);
    el.metaBlobId.textContent = parsedLinkData.blobId;
    el.metaSize.textContent = formatBytes(remoteBlobMetadata.size);
    el.metaParts.textContent = remoteBlobMetadata.parts;
    setHidden(el.burnNotice, !burn);
    setHidden(el.passphraseContainer, !parsedLinkData.isProtected);
    el.inputPassphrase.value = '';
    showPassphraseError('');

    switchView('details');
}

async function handleDownloadAndDecrypt() {
    let masterKey;

    if (parsedLinkData.isProtected) {
        const passphrase = el.inputPassphrase.value;
        if (!passphrase) {
            showPassphraseError('Enter the passphrase to open this.');
            el.inputPassphrase.focus();
            return;
        }

        el.loadingText.textContent = 'Checking the passphrase';
        switchView('loading');
        await new Promise(r => setTimeout(r, 20)); // allow UI update

        try {
            masterKey = unwrapKey(parsedLinkData.wrapParams, passphrase);
        } catch {
            // Nothing has been claimed yet, so a drop that opens once is still intact.
            switchView('details');
            showPassphraseError('That passphrase does not match. Check it and try again.');
            el.inputPassphrase.select();
            return;
        }
    } else {
        masterKey = parsedLinkData.masterKey;
    }
    await receive(masterKey);
}

/** Gets one part, and asks again when the connection fails for a moment. */
async function fetchPart(blobId, partNum, claimToken) {
    const headers = claimToken ? { 'X-Claim': claimToken } : {};
    for (let attempt = 1; ; attempt++) {
        let status = 0;
        try {
            const response = await fetch(`/v1/blobs/${blobId}/parts/${partNum}`, { headers });
            if (response.ok) return new Uint8Array(await response.arrayBuffer());
            status = response.status;
        } catch {
            // No answer. Asking again is safe: reading a part changes nothing.
        }
        const mayPass = status === 0 || status === 429 || status >= 500;
        if (!mayPass || attempt === 4) throw Object.assign(new Error('Part failed'), { status });
        await new Promise(r => setTimeout(r, 300 * 2 ** attempt));
    }
}

async function receive(masterKey) {
    retry = openFromAddress;
    setLead('Opening');
    showProgress('Downloading', 0);
    switchView('progress');

    const blobId = parsedLinkData.blobId;
    let claimToken = heldClaim?.blobId === blobId ? heldClaim.token : null;
    if (remoteBlobMetadata.burn && !claimToken) {
        try {
            const claimRes = await fetch(`/v1/blobs/${blobId}/claim`, {
                method: 'POST'
            });
            if (claimRes.status === 409) {
                showGone('Someone else is opening this', 'It opens once, and another device or tab got there first.');
                return;
            }
            if (claimRes.status === 404 || claimRes.status === 410) {
                showGone();
                return;
            }
            if (!claimRes.ok) {
                throw new Error(`HTTP ${claimRes.status}`);
            }
            const claimData = await claimRes.json();
            claimToken = claimData.claim;
            heldClaim = { blobId, token: claimToken };
        } catch {
            showError('The relay did not answer', 'Check your connection, then try again.');
            return;
        }
    }

    // What has arrived is kept, so trying again goes on where it stopped.
    if (download?.blobId !== blobId || !sameBytes(download.masterKey, masterKey)) {
        const pieces = [];
        // Each piece goes to the browser's own storage for files at once, not into this page's memory.
        const opener = new DropOpener(deriveContentKey(masterKey), piece => pieces.push(new Blob([piece])));
        download = { blobId, masterKey, opener, pieces, next: 0 };
    }
    const totalParts = remoteBlobMetadata.parts;
    const damaged = () => {
        download = null;
        showError('This could not be verified', 'Its contents were damaged or changed on the way, so nothing was opened. Ask the sender for a new link.');
    };
    while (download.next < totalParts) {
        showProgress('Downloading', Math.round((download.next / totalParts) * 90));
        let part;
        try {
            part = await fetchPart(blobId, download.next, claimToken);
        } catch (error) {
            if (error.status === 404 || error.status === 410) {
                download = null;
                showGone();
                return;
            }
            showError('The download stopped', claimToken
                ? 'Keep this page open and try again within 10 minutes. After that the relay deletes the transfer.'
                : 'Check your connection, then try again.');
            retry = () => receive(masterKey);
            return;
        }
        try {
            download.opener.push(part);
        } catch {
            damaged();
            return;
        }
        download.next++;
    }

    let opened;
    try {
        const metadata = download.opener.finish();
        opened = { metadata, content: new Blob(download.pieces, { type: 'application/octet-stream' }) };
    } catch {
        damaged();
        return;
    }
    download = null;

    // If claimed, finish to trigger server-side burn. Treat non-2xx responses
    // like network failures so the result view never claims deletion succeeded
    // without confirmation from the relay.
    let burnConfirmed = !claimToken;
    if (claimToken) {
        showProgress('Asking the relay to delete it', 95);
        try {
            const finishRes = await fetch(`/v1/blobs/${blobId}/finish`, {
                method: 'POST',
                headers: { 'X-Claim': claimToken }
            });
            burnConfirmed = finishRes.ok;
        } catch {
            // Non-fatal if network drops at finish; the relay deletes the drop
            // when the claim expires, but deletion was not confirmed here.
        }
    }

    await showResult(opened, { burn: Boolean(claimToken), burnConfirmed });
}

/** The files of a bundle, or null when the content has to be offered as one ordinary file. */
async function bundledFiles(meta, content) {
    if (meta.bundle !== BUNDLE_VERSION) return null;
    try {
        return await readBundle(content);
    } catch {
        return null;
    }
}

const sameBytes = (a, b) => a.length === b.length && a.every((byte, i) => byte === b[i]);

function addressOf(blob) {
    const address = URL.createObjectURL(blob);
    saved.push(address);
    return address;
}

function fileRow({ name, blob }) {
    const shown = safeName(name);
    const row = document.createElement('li');
    const words = document.createElement('div');
    const title = document.createElement('p');
    title.className = 'file-name';
    title.textContent = shown;
    const size = document.createElement('p');
    size.className = 'fact small';
    size.textContent = formatBytes(blob.size);
    words.append(title, size);
    const save = document.createElement('a');
    save.className = 'save-one';
    save.href = addressOf(blob);
    save.download = shown;
    save.setAttribute('aria-label', `Save ${shown}`);
    save.append(icon('receive'), 'Save');
    row.append(words, save);
    return row;
}

async function showResult({ metadata: meta, content }, { burn, burnConfirmed }) {
    let text = null;
    if (meta.kind === 'text') {
        try {
            text = new TextDecoder('utf-8', { fatal: true }).decode(await content.arrayBuffer());
        } catch {
            // Not valid text after all: offer it as a file below.
        }
    }
    const isText = text !== null;
    const files = isText ? null : await bundledFiles(meta, content);
    const filename = meta.kind === 'text' ? 'message.txt' : safeName(meta.name);

    el.btnSave.href = addressOf(content);
    el.btnSave.download = filename;
    el.btnSave.querySelector('span').textContent = isText ? 'Save as a text file' : files ? 'Save all as one .zip' : 'Save file';
    el.btnSave.classList.toggle('btn-primary', !isText);
    el.btnSave.classList.toggle('btn-outline', isText);
    el.resFilename.textContent = filename;
    el.resMeta.textContent = formatBytes(meta.size);
    el.textPreview.value = text ?? '';
    setHidden(el.btnCopyText, !isText);
    setHidden(el.textPreviewContainer, !isText);
    setHidden(el.fileSummary, isText || Boolean(files));
    setHidden(el.fileList, !files);
    el.fileList.replaceChildren(...(files ?? []).map(fileRow));

    if (!burn) {
        el.resultBurnStatus.textContent = 'Anyone with the link can open this until it expires.';
    } else if (burnConfirmed) {
        el.resultBurnStatus.textContent = 'The relay reports that it deleted this transfer. After you close this page, the link will not open again.';
    } else {
        el.resultBurnStatus.textContent = 'The relay did not confirm that it deleted this transfer. It is due for deletion within 10 minutes.';
    }

    const inFolder = files?.map((file, i) => ({ id: `received-${i}`, name: file.name })) ?? [{ id: 'received', name: filename }];
    setLead(isText ? 'Your message' : files ? filename.replace(/\.zip$/, '') : 'Your file', {
        note: files ? `${files.length} ${files.length === 1 ? 'file' : 'files'}, ${formatBytes(files.reduce((sum, file) => sum + file.blob.size, 0))}` : '',
        files: isText ? null : inFolder,
    });
    switchView('result');
    if (isText) {
        el.textPreview.style.height = 'auto';
        el.textPreview.style.height = `${el.textPreview.scrollHeight}px`;
    }
}

function openFromAddress() {
    if (window.location.hash) {
        loadDrop(window.location.href);
    } else {
        showLinkForm();
    }
}

// Event Listeners
el.formOpen.addEventListener('submit', e => {
    e.preventDefault();
    handleDownloadAndDecrypt();
});

el.btnRetry.addEventListener('click', () => retry());

el.formLink.addEventListener('submit', e => {
    e.preventDefault();
    const val = el.inputLink.value.trim();
    if (val) {
        loadDrop(val);
    }
});

el.btnCopyText.addEventListener('click', () => {
    navigator.clipboard.writeText(el.textPreview.value).then(() => {
        const label = el.btnCopyText.querySelector('span');
        label.textContent = 'Message copied';
        setTimeout(() => {
            label.textContent = 'Copy message';
        }, 2000);
    });
});

// App Initialization
async function initApp() {
    byId('slow').remove();
    drawIcons();
    try {
        await initSodium();
    } catch {
        showError('This browser cannot open transfers', 'It needs WebAssembly, which is missing or turned off here. Try another browser or the Ember app.');
        return;
    }
    openFromAddress();
}

initApp();
