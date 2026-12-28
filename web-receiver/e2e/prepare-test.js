// Tests Cover and Stamp in a real browser: the rules, the exported file, the search for codes,
// and the tool as people use it, with touch, mouse and keyboard.
//
//   npm run test:prepare
//
// EMBER_CHROME     path to a Chrome or Chromium binary
// EMBER_COVER_CASES, EMBER_COVER_OUT  also write copies for tools/cover-check
// EMBER_SHOTS      folder for screenshots

import assert from 'node:assert/strict';
import fs from 'node:fs/promises';
import path from 'node:path';
import * as esbuild from 'esbuild';
import { chromium } from 'playwright-core';

const here = import.meta.dirname;
const web = path.dirname(here);
const { outputFiles: [script] } = await esbuild.build({
    stdin: {
        contents: `import * as prepare from './prepare.js'; import * as codes from './codes.js'; import { mountPrepare } from './prepare-view.js'; Object.assign(window, prepare, codes, { mountPrepare });`,
        resolveDir: web,
    },
    bundle: true, write: false, format: 'iife', target: 'es2022',
});
let css = `${await fs.readFile(path.join(web, 'style.css'), 'utf8')}\n${await fs.readFile(path.join(web, 'prepare.css'), 'utf8')}`;
for (const [, name] of css.matchAll(/url\(fonts\/([\w-]+\.woff2)\)/g)) {
    css = css.replace(`fonts/${name}`, `data:font/woff2;base64,${(await fs.readFile(path.join(web, 'fonts', name))).toString('base64')}`);
}
const html = `<!doctype html><html lang="en"><meta charset="utf-8"><meta name="viewport" content="width=device-width"><style>${css}</style><body><div class="page"><main class="prepare" id="host"></main></div></body></html>`;

const browser = await chromium.launch(process.env.EMBER_CHROME ? { executablePath: process.env.EMBER_CHROME } : { channel: 'chrome' });
let context;

async function open(options = {}) {
    await context?.close();
    context = await browser.newContext({ viewport: { width: 390, height: 844 }, hasTouch: true, ...options });
    const page = await context.newPage();
    page.on('pageerror', error => { throw error; });
    // No network at all: a picture must never need one.
    await page.route('**/*', route => route.abort());
    await page.setContent(html);
    await page.addScriptTag({ content: script.text });
    return page;
}

const base64 = async file => (await fs.readFile(file)).toString('base64');
const card = await base64(path.join(web, 'demo', 'specimen.webp'));

/** Shows the tool with a picture and waits until the search for codes is over. */
async function mount(page, picture = card, start = undefined) {
    await page.evaluate(async ([data, begin]) => {
        window.used = [];
        const blob = await (await fetch(`data:application/octet-stream;base64,${data}`)).blob().catch(() => null)
            ?? new Blob([Uint8Array.from(atob(data), c => c.charCodeAt(0))]);
        window.tool = mountPrepare(document.getElementById('host'), {
            picture: await loadPicture(blob), start: begin ?? undefined, today: '28 Dec 2026', onBack: () => { window.left = true; }, onUse: (file, work) => window.used.push([file, work]),
        });
    }, [picture, start]);
    await page.waitForFunction(() => window.tool.codes !== null);
}

const work = page => page.evaluate(() => window.tool.editor.work);
const near = (cover, [left, top, right, bottom], by = 0.012) => {
    for (const [a, b] of [[cover.left, left], [cover.top, top], [cover.right, right], [cover.bottom, bottom]]) assert.ok(Math.abs(a - b) < by, JSON.stringify(cover));
};

async function drag(page, x1, y1, x2, y2) {
    await page.evaluate(() => scrollTo(0, 0));
    const box = await page.locator('.board').boundingBox();
    await page.mouse.move(box.x + box.width * x1, box.y + box.height * y1);
    await page.mouse.down();
    for (let i = 1; i <= 6; i++) await page.mouse.move(box.x + box.width * (x1 + ((x2 - x1) * i) / 6), box.y + box.height * (y1 + ((y2 - y1) * i) / 6));
    await page.mouse.up();
}
const tap = (page, name) => page.getByRole('button', { name, exact: true }).click();
const shot = async (page, name) => { if (process.env.EMBER_SHOTS) await page.screenshot({ path: path.join(process.env.EMBER_SHOTS, `${name}.png`) }); };

const tests = {
    async 'covers are drawn, resized, moved, removed, taken back and done again'() {
        const page = await open();
        await mount(page);
        await drag(page, 0.3, 0.3, 0.6, 0.5);
        near((await work(page)).covers[0], [0.3, 0.3, 0.6, 0.5]);
        await shot(page, 'web-prepare-selected');
        await drag(page, 0.6, 0.5, 0.72, 0.62);
        near((await work(page)).covers[0], [0.3, 0.3, 0.72, 0.62]);
        await drag(page, 0.5, 0.45, 0.4, 0.35);
        near((await work(page)).covers[0], [0.2, 0.2, 0.62, 0.52]);
        await tap(page, 'Remove');
        assert.equal((await work(page)).covers.length, 0);
        for (let i = 0; i < 4; i++) await tap(page, 'Undo');
        assert.ok(await page.getByRole('button', { name: 'Undo' }).isDisabled());
        await tap(page, 'Do again');
        near((await work(page)).covers[0], [0.3, 0.3, 0.6, 0.5]);
        assert.ok(await page.getByRole('button', { name: 'Use this copy' }).isEnabled());
    },

    async 'everything works with the keyboard alone'() {
        const page = await open();
        await mount(page);
        await page.locator('.board').focus();
        await page.keyboard.press('c');
        const [first] = (await work(page)).covers;
        for (let i = 0; i < 4; i++) await page.keyboard.press('ArrowLeft');
        await page.keyboard.press('Shift+ArrowDown');
        const [next] = (await work(page)).covers;
        near(next, [first.left - 0.02, first.top, first.right - 0.02, first.bottom + 0.005], 0.001);
        await page.keyboard.press('Control+z');
        await page.keyboard.press('Control+z');
        near((await work(page)).covers[0], [first.left, first.top, first.right, first.bottom], 0.001);
        await page.keyboard.press('Control+Shift+z');
        near((await work(page)).covers[0], [first.left - 0.02, first.top, first.right - 0.02, first.bottom], 0.001);
        // Every control can be reached, and says what it is.
        const names = [];
        for (let i = 0; i < 27; i++) {
            await page.keyboard.press('Tab');
            names.push(await page.evaluate(() => document.activeElement.getAttribute('aria-label') ?? document.activeElement.textContent.trim()));
        }
        for (const name of ['Undo', 'Do again', 'Cover it', 'Stamp', 'Add a cover', 'Use this copy']) assert.ok(names.includes(name), `${name} in ${names}`);
        assert.ok(names.every((name, i) => name || i > 15), 'no control without a name');
    },

    async 'two fingers look closer and never draw'() {
        const page = await open();
        await mount(page);
        const box = await page.locator('.board').boundingBox();
        const cdp = await context.newCDPSession(page);
        const touch = (type, points) => cdp.send('Input.dispatchTouchEvent', { type, touchPoints: points.map(([x, y], id) => ({ x: box.x + box.width * x, y: box.y + box.height * y, id })) });
        await touch('touchStart', [[0.45, 0.5]]);
        await touch('touchStart', [[0.45, 0.5], [0.55, 0.5]]);
        for (let i = 1; i <= 8; i++) await touch('touchMove', [[0.45 - 0.025 * i, 0.5], [0.55 + 0.025 * i, 0.5]]);
        await touch('touchEnd', []);
        assert.equal((await work(page)).covers.length, 0);
        await drag(page, 0.25, 0.25, 0.75, 0.75);
        const [cover] = (await work(page)).covers;
        assert.ok(cover.right - cover.left < 0.2 && cover.right - cover.left > 0.05, JSON.stringify(cover));
        assert.ok(Math.abs((cover.left + cover.right) / 2 - 0.5) < 0.03);
    },

    async 'the stamp is adjustable, and typing is one step'() {
        const page = await open();
        await mount(page);
        await page.getByRole('tab', { name: 'Stamp' }).click();
        await page.getByLabel('Purpose').pressSequentially('Flat viewing');
        await page.getByRole('button', { name: 'Stamp it' }).click();
        await page.getByLabel('Purpose').press('End');
        await page.getByLabel('Purpose').pressSequentially(' only');
        assert.equal((await work(page)).stamp.purpose, 'Flat viewing only');
        await shot(page, 'web-prepare-stamp');
        await page.getByLabel('Size').fill('1.5');
        await page.getByLabel('Angle').fill('20');
        await page.getByLabel('Strength').fill('0.5');
        await page.getByRole('radio', { name: 'All over' }).click();
        await page.getByLabel('Date').fill('');
        assert.deepEqual((await work(page)).stamp, { purpose: 'Flat viewing only', date: '', x: 0.5, y: 0.5, size: 1.5, angle: 20, strength: 0.5, repeated: true });
        await shot(page, 'web-prepare-repeated');
        for (let i = 0; i < 6; i++) await tap(page, 'Undo');
        assert.equal((await work(page)).stamp.purpose, 'Flat viewing');
    },

    async 'a visible code has to be confirmed, and the copy is a clean file'() {
        const page = await open();
        await mount(page);
        await drag(page, 0.3, 0.3, 0.6, 0.4);
        await tap(page, 'Use this copy');
        assert.ok(await page.getByText('A code can still be read').isVisible());
        await shot(page, 'web-prepare-code');
        await tap(page, 'Keep editing');
        assert.equal(await page.evaluate(() => window.used.length), 0);
        await tap(page, 'Cover it');
        await tap(page, 'Use this copy');
        await page.waitForFunction(() => window.used.length === 1);
        const bytes = Buffer.from(await page.evaluate(async () => Array.from(new Uint8Array(await window.used[0][0].arrayBuffer()))));
        assert.equal(bytes.readUInt16BE(0), 0xffd8);
        for (const trace of ['Exif', 'ICC_PROFILE', 'http', 'Adobe']) assert.ok(!bytes.includes(trace), trace);
        assert.ok(await page.evaluate(async () => {
            const again = await loadPicture(window.used[0][0]);
            return findCodes(again).length === 0;
        }), 'nothing that looks like a code is left');
    },

    async 'codes of many kinds are pointed out, and plain pages are not'() {
        const page = await open();
        const folder = path.join(here, 'pictures');
        const missed = [];
        for (const file of (await fs.readdir(folder)).sort()) {
            const [name, place] = file.replace('.png', '').split('@');
            const [x, y] = place.split(',').map(n => n / 1000);
            const result = await page.evaluate(async data => {
                const picture = await loadPicture(new Blob([Uint8Array.from(atob(data), c => c.charCodeAt(0))]));
                const began = performance.now();
                const codes = findCodes(picture);
                const time = performance.now() - began;
                const covered = { covers: codes, stamp: null };
                return { codes, time, left: findCodes({ ...picture, canvas: render(picture, covered) }), open: visibleCodes(codes, codes.map(code => grown(code, picture))) };
            }, await base64(path.join(folder, file)));
            const found = result.codes.some(code => x >= code.left && x <= code.right && y >= code.top && y <= code.bottom);
            if (!found) missed.push(name);
            else assert.equal(result.left.length + result.open.length, 0, `${name}: still visible after covering`);
            assert.ok(result.codes.every(code => (code.right - code.left) * (code.bottom - code.top) < 0.5), `${name}: covers half the page`);
        }
        assert.deepEqual(missed, ['aztec'], 'known gap: Aztec codes');
        const alarms = await page.evaluate(async data => {
            const picture = await loadPicture(new Blob([Uint8Array.from(atob(data), c => c.charCodeAt(0))]));
            return findCodes(picture).length;
        }, await base64(path.join(web, 'demo', 'facade.webp')));
        assert.equal(alarms, 0, 'a photo of a building is not a code');
    },

    async 'broken and foreign files are refused'() {
        const page = await open();
        for (const text of ['', '%PDF-1.7 not a picture', '<svg xmlns="http://www.w3.org/2000/svg"']) {
            assert.equal(await page.evaluate(async body => loadPicture(new Blob([body])).then(() => 'opened', () => 'refused'), text), 'refused');
        }
    },

    async 'nothing overflows on small screens and with large text'() {
        for (const [name, width, height, size] of [['small', 320, 568, 16], ['large-text', 390, 844, 26], ['wide', 1280, 800, 16]]) {
            const page = await open({ viewport: { width, height }, colorScheme: name === 'wide' ? 'dark' : 'light' });
            await page.addStyleTag({ content: `html { font-size: ${size}px; }` });
            await mount(page, card, { covers: [{ left: 0.32, top: 0.375, right: 0.62, bottom: 0.445 }], stamp: { purpose: 'For flat viewing only', date: '28 Dec 2026', x: 0.44, y: 0.82, size: 1, angle: -7, strength: 0.92, repeated: false } });
            for (const tool of ['Cover', 'Stamp']) {
                await page.getByRole('tab', { name: tool }).click();
                assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth), `${name}, ${tool}`);
                const low = await page.evaluate(() => [...document.querySelectorAll('button, input')].filter(e => e.offsetParent && e.getBoundingClientRect().height < 43).map(e => e.textContent || e.type));
                assert.deepEqual(low, [], 'every control is tall enough for a finger');
                await shot(page, `web-prepare-${name}-${tool.toLowerCase()}`);
            }
        }
    },
};

if (process.env.EMBER_COVER_CASES) {
    tests['copies for the independent check'] = async () => {
        const [from, to] = [process.env.EMBER_COVER_CASES, process.env.EMBER_COVER_OUT];
        await fs.mkdir(to, { recursive: true });
        for (const { name, file, cover } of JSON.parse(await fs.readFile(path.join(from, 'cases.json')))) {
            for (const side of ['a', 'b']) {
                const page = await open();
                await page.evaluate(() => { const input = document.createElement('input'); input.type = 'file'; input.id = 'file'; document.body.append(input); });
                await page.setInputFiles('#file', path.join(from, `${name}-${side}.${file}`));
                const data = await page.evaluate(async box => {
                    const picture = await loadPicture(document.getElementById('file').files[0]);
                    const copy = new Uint8Array(await (await exportCopy(picture, { covers: [box], stamp: null })).arrayBuffer());
                    let text = '';
                    for (let i = 0; i < copy.length; i += 8192) text += String.fromCharCode(...copy.subarray(i, i + 8192));
                    return btoa(text);
                }, { left: cover[0], top: cover[1], right: cover[2], bottom: cover[3] });
                await fs.writeFile(path.join(to, `${name}-${side}.jpg`), Buffer.from(data, 'base64'));
            }
        }
    };
}

let failed = 0;
for (const [name, test] of Object.entries(tests)) {
    try {
        await test();
        console.log(`  [OK] ${name}`);
    } catch (error) {
        failed++;
        console.log(`  [FAIL] ${name}: ${error.message}`);
    }
}
await browser.close();
console.log(`\nCover and Stamp in the browser: ${Object.keys(tests).length - failed} passed, ${failed} failed.`);
process.exitCode = failed ? 1 : 0;
