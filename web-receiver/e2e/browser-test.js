// End-to-end browser test for the web receiver.
//
// Starts the real ember-server, creates drops with the real CLI, and opens the
// share links in headless Chrome. This covers what test-vectors.js cannot: that
// the page works at the /d/<id> URL that recipients actually open.
//
// Build the binaries first:  cargo build -p ember-server -p ember-cli
// Then run:                  npm run test:e2e
//
// Optional environment variables:
//   EMBER_CHROME   path to a Chrome or Chromium binary (default: installed Chrome)
//   EMBER_BIN_DIR  directory holding ember and ember-server (default: target/debug)

import assert from 'node:assert/strict';
import { execFile, spawn } from 'node:child_process';
import { randomBytes } from 'node:crypto';
import fs from 'node:fs/promises';
import net from 'node:net';
import os from 'node:os';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { promisify } from 'node:util';
import { chromium } from 'playwright-core';

const run = promisify(execFile);
const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '../..');
const binDir = path.resolve(process.env.EMBER_BIN_DIR || path.join(root, 'target/debug'));
const exe = name => path.join(binDir, process.platform === 'win32' ? `${name}.exe` : name);

const tempDir = await fs.mkdtemp(path.join(os.tmpdir(), 'ember-web-e2e-'));
const port = await freePort();
const relay = `http://127.0.0.1:${port}`;
let server;
let browser;

function freePort() {
    return new Promise((resolve, reject) => {
        const probe = net.createServer();
        probe.once('error', reject);
        probe.listen(0, '127.0.0.1', () => {
            const { port: free } = probe.address();
            probe.close(() => resolve(free));
        });
    });
}

async function startServer() {
    server = spawn(exe('ember-server'), [
        '--port', String(port),
        '--storage-dir', path.join(tempDir, 'blobs'),
        '--access-log-file', path.join(tempDir, 'access.log'),
        '--pow-difficulty', '8'
    ], { stdio: 'ignore' });
    let startError;
    server.once('error', err => { startError = err; });
    for (let i = 0; i < 100; i++) {
        if (startError) throw startError;
        if (server.exitCode !== null) throw new Error(`ember-server exited with code ${server.exitCode}`);
        try {
            if ((await fetch(relay)).ok) return;
        } catch {
            // Not listening yet.
        }
        await new Promise(r => setTimeout(r, 100));
    }
    throw new Error('ember-server did not become ready');
}

async function send(...args) {
    const { stdout, stderr } = await run(exe('ember'), ['send', '--relay', relay, ...args]);
    const match = `${stdout}\n${stderr}`.match(/https?:\/\/[^/\s]+(\/d\/[^#\s]+)#(\S+)/);
    assert.ok(match, 'the CLI printed a share link');
    // Share links are always https; the local test relay speaks plain http.
    return { url: `${relay}${match[1]}#${match[2]}`, path: match[1], fragment: match[2] };
}

// Opens a page that records everything it sends, runs the check, then asserts
// that the fragment stayed in the browser and that nothing failed to load.
async function withPage(fragment, check) {
    const context = await browser.newContext({ acceptDownloads: true });
    const page = await context.newPage();
    const sent = [];
    const problems = [];
    page.on('request', req => {
        sent.push([req.url().split('#')[0], JSON.stringify(req.headers()), req.postData() ?? ''].join('\n'));
        if (new URL(req.url()).origin !== relay && !req.url().startsWith('blob:')) {
            problems.push('request to a host other than the relay');
        }
    });
    page.on('pageerror', err => problems.push(`page error: ${err.message}`));
    page.on('console', msg => {
        // Script, stylesheet and CSP refusals surface only as console errors.
        if (msg.type() === 'error' && /MIME type|Content Security Policy|module script/i.test(msg.text())) {
            problems.push(msg.text().split('#')[0]);
        }
    });
    page.setDefaultTimeout(15_000);
    try {
        await check(page);
        assert.deepEqual(problems, []);
        assert.ok(sent.length > 0);
        assert.ok(!sent.some(entry => entry.includes(fragment)), 'the link fragment left the browser');
    } finally {
        await context.close();
    }
}

// Checks the class as well as the layout, because with the stylesheet missing
// every view is laid out, including the ones the app has hidden.
async function visible(page, id) {
    await page.waitForFunction(elementId => {
        const element = document.getElementById(elementId);
        return element && !element.closest('.hidden') && element.getClientRects().length > 0;
    }, id);
}

async function saveDownload(page) {
    const [download] = await Promise.all([page.waitForEvent('download'), page.click('#btn-save')]);
    return { name: download.suggestedFilename(), bytes: await fs.readFile(await download.path()) };
}

const tests = {
    async 'a script from another build is refused, and the page says what to do'() {
        const context = await browser.newContext();
        const page = await context.newPage();
        try {
            await page.route('**/app.js', async route => {
                const response = await route.fetch();
                await route.fulfill({ response, body: `window.ran = true;${await response.text()}` });
            });
            await page.goto(relay);
            assert.equal(await page.isVisible('#slow'), false, 'not at once: a slow connection is normal');
            await page.evaluate(() => document.getElementById('slow').getAnimations()[0].finish());
            assert.equal(await page.isVisible('#slow'), true);
            assert.equal(await page.evaluate(() => window.ran), undefined, 'the changed script did not run');

            const intact = await (await browser.newContext()).newPage();
            const cached = [];
            intact.on('response', res => { if (res.url().includes('/assets/')) cached.push(res.headers()['cache-control']); });
            await intact.goto(relay);
            await visible(intact, 'view-input');
            assert.equal(await intact.locator('#slow').count(), 0);
            await intact.context().close();
            assert.ok(cached.length >= 2 && cached.every(value => value === 'public, max-age=3600'));
        } finally {
            await context.close();
        }
    },

    async 'share link opens a text drop'() {
        const text = 'Ember web receiver ✓ नमस्ते\nsecond line';
        const drop = await send('--text', text);
        await withPage(drop.fragment, async page => {
            await page.goto(drop.url);
            await visible(page, 'view-details');
            assert.match(await page.textContent('#meta-expires'), /^(12 h 0|11 h 59) min left$/);
            assert.equal(await page.textContent('#meta-openings'), 'Opens until it expires');
            // The stylesheet must load from this URL too, not only the script.
            assert.ok(await page.evaluate(() => document.styleSheets[0].cssRules.length > 0));
            await page.click('#btn-download');
            await visible(page, 'text-preview');
            assert.equal(await page.inputValue('#text-preview'), text);
        });
    },

    async 'link pasted on the landing page opens the drop'() {
        const drop = await send('--text', 'pasted');
        await withPage(drop.fragment, async page => {
            await page.goto(relay);
            await visible(page, 'view-input');
            await page.fill('#input-link', drop.url);
            await page.click('#form-link button[type=submit]');
            await visible(page, 'view-details');
            await page.click('#btn-download');
            await visible(page, 'text-preview');
            assert.equal(await page.inputValue('#text-preview'), 'pasted');
        });
    },

    async 'passphrase drop rejects a wrong passphrase, then opens'() {
        const passphrase = 'correct horse';
        const drop = await send('--text', 'locked', '--passphrase', passphrase);
        await withPage(drop.fragment, async page => {
            await page.goto(drop.url);
            await visible(page, 'input-passphrase');
            await page.fill('#input-passphrase', 'wrong');
            await page.click('#btn-download');
            await visible(page, 'passphrase-error');
            await page.fill('#input-passphrase', passphrase);
            await page.click('#btn-download');
            await visible(page, 'text-preview');
            assert.equal(await page.inputValue('#text-preview'), 'locked');
        });
    },

    async 'burn drop interrupted mid-download can be retried'() {
        const drop = await send('--text', 'second try', '--burn');
        await withPage(drop.fragment, async page => {
            // More failures than the page repairs by itself.
            await page.route('**/parts/1', route => route.abort(), { times: 4 });
            const asked = [];
            page.on('request', req => asked.push(new URL(req.url()).pathname.split('/').slice(4).join('/')));
            await page.goto(drop.url);
            await visible(page, 'view-details');
            await page.click('#btn-download');
            await visible(page, 'view-error');
            await page.click('#btn-retry');
            await visible(page, 'text-preview');
            // It went on where it stopped: one claim, and the first part only once.
            assert.equal(asked.filter(path => path === 'claim').length, 1);
            assert.equal(asked.filter(path => path === 'parts/0').length, 1);
            assert.equal(await page.inputValue('#text-preview'), 'second try');
            assert.match(await page.textContent('#result-burn-status'), /^The relay reports that it deleted this transfer/);
        });
    },

    async 'damage in the middle gives out nothing, and the relay is not told it was opened'() {
        const file = path.join(tempDir, 'damaged.bin');
        await fs.writeFile(file, randomBytes(3_400_000));
        for (const [what, change] of Object.entries({
            'a changed byte': body => { body[500_000] ^= 1; return body; },
            'a part cut short': body => body.subarray(0, body.length - 1),
            'an empty part': () => Buffer.alloc(0),
        })) {
            const drop = await send(file, '--burn', '--no-strip');
            await withPage(drop.fragment, async page => {
                const asked = [];
                page.on('request', req => asked.push(new URL(req.url()).pathname.split('/').at(-1)));
                await page.route('**/parts/3', async route => {
                    const response = await route.fetch();
                    await route.fulfill({ status: 200, contentType: 'application/octet-stream', body: change(await response.body()) });
                });
                await page.goto(drop.url);
                await visible(page, 'view-details');
                await page.click('#btn-download');
                await visible(page, 'view-error');
                assert.equal(await page.textContent('#box-title'), 'This could not be verified', what);
                assert.ok(!asked.includes('finish'), what);
                assert.equal(await page.getAttribute('#btn-save', 'href'), null, what);
                assert.equal(await page.locator('.save-one').count(), 0, what);
            });
        }
    },

    async 'several files are listed, saved one by one, and saved together'() {
        const names = ['Facade.jpg', 'Brief.pdf', 'नमस्ते é.txt'];
        const contents = [randomBytes(1_300_000), randomBytes(5_000), Buffer.from('hello')];
        const paths = names.map(name => path.join(tempDir, name));
        await Promise.all(paths.map((file, i) => fs.writeFile(file, contents[i])));
        const drop = await send(...paths, '--name', 'Studio assets', '--burn', '--no-strip');
        await withPage(drop.fragment, async page => {
            // One short failure is repaired without telling anyone.
            await page.route('**/parts/1', route => route.abort(), { times: 1 });
            await page.goto(drop.url);
            await visible(page, 'view-details');
            await page.click('#btn-download');
            await visible(page, 'file-list');
            assert.equal(await page.textContent('#box-title'), 'Studio assets');
            assert.deepEqual(await page.locator('#file-list .file-name').allTextContents(), names);
            for (let i = 0; i < names.length; i++) {
                const [download] = await Promise.all([page.waitForEvent('download'), page.locator('.save-one').nth(i).click()]);
                assert.equal(download.suggestedFilename(), names[i]);
                assert.ok((await fs.readFile(await download.path())).equals(contents[i]), names[i]);
            }
            const all = await saveDownload(page);
            assert.equal(all.name, 'Studio assets.zip');
            assert.ok(contents.every(content => all.bytes.includes(content)));
            assert.match(await page.textContent('#result-burn-status'), /^The relay reports that it deleted this transfer/);
        });
    },

    async 'multi-part burn file saves exact bytes and is gone afterwards'() {
        const bytes = randomBytes(2 * 1024 * 1024 + 123);
        const file = path.join(tempDir, 'sample.bin');
        await fs.writeFile(file, bytes);
        const drop = await send(file, '--burn');
        // Opening the page, as a link preview would, must not use up the drop.
        await withPage(drop.fragment, async page => {
            await page.goto(drop.url);
            await visible(page, 'burn-notice');
        });
        await withPage(drop.fragment, async page => {
            await page.goto(drop.url);
            await visible(page, 'view-details');
            await page.click('#btn-download');
            await visible(page, 'view-result');
            assert.match(await page.textContent('#result-burn-status'), /^The relay reports that it deleted this transfer/);
            const saved = await saveDownload(page);
            assert.equal(saved.name, 'sample.bin');
            assert.ok(saved.bytes.equals(bytes), 'saved bytes match the original');
        });
        await withPage(drop.fragment, async page => {
            await page.goto(drop.url);
            await visible(page, 'view-error');
            assert.match(await page.textContent('#error-message'), /It was opened, cancelled, or its time ran out/);
        });
    }
};

let failed = 0;
try {
    await startServer();
    browser = await chromium.launch({
        ...(process.env.EMBER_CHROME ? { executablePath: process.env.EMBER_CHROME } : { channel: 'chrome' }),
        // Without a UTF-8 locale, Chrome on Linux cannot save names such as "नमस्ते.txt".
        env: { ...process.env, LC_ALL: process.platform === 'linux' ? 'C.UTF-8' : process.env.LC_ALL },
    });
    for (const [name, test] of Object.entries(tests)) {
        try {
            await test();
            console.log(`  [OK] ${name}`);
        } catch (err) {
            failed++;
            console.error(`  [FAIL] ${name}: ${err.message}`);
        }
    }
} finally {
    await browser?.close();
    if (server && server.exitCode === null && server.pid) {
        const exited = new Promise(resolve => server.once('exit', resolve));
        server.kill();
        await exited;
    }
    await fs.rm(tempDir, { recursive: true, force: true });
}

console.log(`\nBrowser results: ${Object.keys(tests).length - failed} passed, ${failed} failed.`);
process.exitCode = failed ? 1 : 0;
