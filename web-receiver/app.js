// Ember Web Receiver Application (ESM)
// Client-side drop decryption adhering to docs/protocol-spec.md

import {
    initSodium,
    parseLink,
    unwrapKey,
    deriveContentKey,
    decryptDrop
} from './crypto.js';

let parsedLinkData = null;
let remoteBlobMetadata = null;
// Claim held for a burn drop: { blobId, token }. Kept across retries, because the
// relay rejects a second claim and deletes the drop if this one never finishes.
let heldClaim = null;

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
    box: byId('box'),
    boxTitle: byId('box-title'),
    boxNote: byId('box-note'),
    matches: byId('matches'),
    timeLeft: byId('meta-expires'),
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

function setBox(title, { note = '', spent = false } = {}) {
    el.boxTitle.textContent = title;
    el.boxNote.textContent = note;
    setHidden(el.boxNote, !note);
    el.box.classList.toggle('is-spent', spent);
}

function showError(title, message) {
    setBox(title);
    setHidden(el.btnRetry, false);
    el.errorMessage.textContent = message;
    switchView('error');
}

function showGone(title = 'This drop is gone', message = 'It was already opened, or its time ran out. If you did not open it yourself, tell the sender: someone else may have used the link.') {
    showError(title, message);
    setBox(title, { spent: true });
    showMatches(0);
    setHidden(el.btnRetry, true);
}

// A drop lives for 12 hours at most, so each match stands for one hour.
const MAX_HOURS = 12;
const MATCH_SHAPES = `
    <g class="whole"><rect class="stick" x="4.6" y="10" width="2.8" height="62" rx="0.6"/><ellipse class="head" cx="6" cy="8.5" rx="4.1" ry="7"/></g>
    <path class="burnt" d="M6 71 V40 C6 30 9.5 29 8.5 21"/>`;

function showMatches(hoursLeft) {
    if (!el.matches.childElementCount) {
        for (let i = 0; i < MAX_HOURS; i++) {
            const match = document.createElementNS('http://www.w3.org/2000/svg', 'svg');
            match.setAttribute('viewBox', '0 0 12 72');
            match.setAttribute('class', 'match');
            match.style.setProperty('--i', MAX_HOURS - 1 - i);
            match.innerHTML = MATCH_SHAPES;
            el.matches.append(match);
        }
    }
    [...el.matches.children].forEach((match, i) => {
        match.classList.toggle('is-burnt', i >= hoursLeft);
    });
    el.matches.setAttribute('aria-label', `${hoursLeft} of ${MAX_HOURS} matches left, one for each hour`);
    setHidden(el.matches, false);
    if (hoursLeft === 0) {
        setHidden(el.timeLeft, true);
    }
}

function hideMatches() {
    setHidden(el.matches, true);
    setHidden(el.timeLeft, true);
}

function showTimeLeft(expiresTimestamp) {
    const seconds = Math.max(0, expiresTimestamp - Math.floor(Date.now() / 1000));
    el.timeLeft.textContent = `${formatDuration(seconds)} left`;
    setHidden(el.timeLeft, false);
    showMatches(Math.min(MAX_HOURS, Math.ceil(seconds / 3600)));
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
    setBox('Open a drop', { note: 'Paste the Ember link someone sent you.' });
    hideMatches();
    switchView('input');
}

async function loadDrop(linkString) {
    setBox('Checking the link');
    hideMatches();
    el.loadingText.textContent = 'Asking the relay…';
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
        showError('This link is not complete', 'It does not say which drop to open. Copy the whole link again.');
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
        showError('The relay did not answer', 'Check your connection, then try again. The drop has not been opened.');
        return;
    }

    const { burn } = remoteBlobMetadata;
    setBox(burn ? 'This drop opens once' : 'A drop is waiting for you', {
        note: parsedLinkData.isProtected ? 'The sender locked it with a passphrase.' : ''
    });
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
            showPassphraseError('Enter the passphrase to open this drop.');
            el.inputPassphrase.focus();
            return;
        }

        el.loadingText.textContent = 'Checking the passphrase…';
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

    setBox('Opening the drop');
    showProgress('Downloading…', 0);
    switchView('progress');

    const blobId = parsedLinkData.blobId;
    let claimToken = heldClaim?.blobId === blobId ? heldClaim.token : null;
    if (remoteBlobMetadata.burn && !claimToken) {
        try {
            const claimRes = await fetch(`/v1/blobs/${blobId}/claim`, {
                method: 'POST'
            });
            if (claimRes.status === 409) {
                showGone('Someone else is opening this drop', 'It opens once, and another device or tab got there first.');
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

    // Download parts sequentially
    const totalParts = remoteBlobMetadata.parts;
    const partHeaders = claimToken ? { 'X-Claim': claimToken } : {};
    const downloadedParts = [];
    let totalDownloadedBytes = 0;

    for (let partNum = 0; partNum < totalParts; partNum++) {
        showProgress('Downloading…', Math.round((partNum / totalParts) * 80));

        try {
            const partRes = await fetch(`/v1/blobs/${blobId}/parts/${partNum}`, {
                headers: partHeaders
            });
            if (!partRes.ok) {
                throw new Error(`HTTP ${partRes.status}`);
            }
            const partBytes = new Uint8Array(await partRes.arrayBuffer());
            downloadedParts.push(partBytes);
            totalDownloadedBytes += partBytes.length;
        } catch {
            showError('The download stopped', claimToken
                ? 'Keep this page open and try again within 10 minutes. After that the relay deletes the drop.'
                : 'Check your connection, then try again.');
            return;
        }
    }

    showProgress('Decrypting…', 85);
    await new Promise(r => setTimeout(r, 10));

    // Concatenate all parts
    const fullCiphertext = new Uint8Array(totalDownloadedBytes);
    let offset = 0;
    for (const part of downloadedParts) {
        fullCiphertext.set(part, offset);
        offset += part.length;
    }

    let decrypted;
    try {
        const contentKey = deriveContentKey(masterKey);
        decrypted = decryptDrop(contentKey, fullCiphertext);
    } catch {
        showError('This drop could not be verified', 'Its contents were damaged or changed on the way, so nothing was opened. Ask the sender for a new link.');
        return;
    }

    // If claimed, finish to trigger server-side burn. Treat non-2xx responses
    // like network failures so the result view never claims deletion succeeded
    // without confirmation from the relay.
    let burnConfirmed = !claimToken;
    if (claimToken) {
        showProgress('Deleting it from the relay…', 95);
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

    showResult(decrypted, { burn: Boolean(claimToken), burnConfirmed });
}

function showResult({ metadata: meta, content }, { burn, burnConfirmed }) {
    let text = null;
    if (meta.kind === 'text') {
        try {
            text = new TextDecoder('utf-8', { fatal: true }).decode(content);
        } catch {
            // Not valid text after all: offer it as a file below.
        }
    }
    const isText = text !== null;
    const filename = meta.name || (meta.kind === 'text' ? 'message.txt' : 'download.bin');

    el.btnSave.href = URL.createObjectURL(new Blob([content], { type: meta.mime || 'application/octet-stream' }));
    el.btnSave.download = filename;
    el.btnSave.textContent = isText ? 'Save as a text file' : 'Save file';
    el.btnSave.classList.toggle('btn-primary', !isText);
    el.btnSave.classList.toggle('btn-secondary', isText);
    el.resFilename.textContent = filename;
    el.resMeta.textContent = formatBytes(meta.size);
    el.textPreview.value = text ?? '';
    setHidden(el.btnCopyText, !isText);
    setHidden(el.textPreviewContainer, !isText);
    setHidden(el.fileSummary, isText);

    if (!burn) {
        el.resultBurnStatus.textContent = 'Anyone with the link can open this drop until its time runs out.';
    } else if (burnConfirmed) {
        el.resultBurnStatus.textContent = 'The relay has deleted this drop. After you close this page, the link will not open again.';
    } else {
        el.resultBurnStatus.textContent = 'The relay did not confirm that it deleted this drop. It will be deleted within 10 minutes.';
    }

    setBox(isText ? 'Here is your message' : 'Your file is ready');
    switchView('result');
    if (burn) {
        showMatches(0);
    }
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

el.btnRetry.addEventListener('click', openFromAddress);

el.formLink.addEventListener('submit', e => {
    e.preventDefault();
    const val = el.inputLink.value.trim();
    if (val) {
        loadDrop(val);
    }
});

el.btnCopyText.addEventListener('click', () => {
    navigator.clipboard.writeText(el.textPreview.value).then(() => {
        el.btnCopyText.textContent = 'Message copied';
        setTimeout(() => {
            el.btnCopyText.textContent = 'Copy message';
        }, 2000);
    });
});

// App Initialization
async function initApp() {
    try {
        await initSodium();
    } catch {
        showError('This browser cannot open drops', 'It needs WebAssembly, which is missing or turned off here. Try another browser or the Ember app.');
        return;
    }
    openFromAddress();
}

initApp();
