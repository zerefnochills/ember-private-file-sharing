// Walks through the demo of sending to a request: every way it can go, the words people read,
// small screens, large text and accessibility. The demo is simulated and must stay so.
//
//   npm run test:demo        EMBER_CHROME, EMBER_SHOTS as in prepare-test.js

import assert from 'node:assert/strict';
import fs from 'node:fs/promises';
import path from 'node:path';
import { pathToFileURL } from 'node:url';
import { chromium } from 'playwright-core';

const file = path.join(path.dirname(import.meta.dirname), 'demo', 'dist', 'ember-demo.html');
const axe = await fs.readFile(path.join(path.dirname(import.meta.dirname), 'node_modules', 'axe-core', 'axe.min.js'), 'utf8');
const browser = await chromium.launch(process.env.EMBER_CHROME ? { executablePath: process.env.EMBER_CHROME } : { channel: 'chrome' });
let context;
let problems;

async function open(situation = 'usual', options = {}) {
    await context?.close();
    context = await browser.newContext({ viewport: { width: 390, height: 844 }, deviceScaleFactor: 2, hasTouch: true, reducedMotion: 'reduce', ...options });
    const page = await context.newPage();
    problems = [];
    page.on('pageerror', error => problems.push(error.message));
    page.on('request', request => { if (!/^(file|data|blob):/.test(request.url())) problems.push(`a request to ${request.url()}`); });
    await page.goto(`${pathToFileURL(file)}#${situation}`);
    return page;
}
const press = (page, name) => page.getByRole('button', { name, exact: true }).click();
const heading = page => page.locator('#title').textContent();
const reads = (page, text, timeout = 12_000) => page.getByText(text).first().waitFor({ timeout });
const shot = async (page, name) => { if (process.env.EMBER_SHOTS) await page.screenshot({ path: path.join(process.env.EMBER_SHOTS, `demo-${name}.png`) }); };
/** Up to the code. */
async function toCode(page) {
    await press(page, 'Add sample files');
    await press(page, 'Continue');
    await page.waitForFunction(() => document.body.dataset.showing === 'match', null, { timeout: 15_000 });
}
async function toTicket(page) {
    await toCode(page);
    await press(page, 'Yes, it matches');
    await page.waitForFunction(() => document.body.dataset.showing === 'sent', null, { timeout: 20_000 });
}

const tests = {
    async 'the usual way: address, files, code, ticket, opening'() {
        const page = await open();
        assert.equal(await page.locator('.address-name').textContent(), 'links.example.org');
        assert.ok(await page.getByText('Ember does not know who').isVisible());
        await shot(page, '1-request');
        await press(page, 'Add sample files');
        // Two different times, in different words.
        assert.ok(await page.getByText('They can open it for').isVisible());
        assert.ok(await page.getByText('It does not depend on when the request ends at 20:00.').isVisible());
        await shot(page, '2-files');
        await press(page, 'Continue');
        await page.waitForFunction(() => document.body.dataset.showing === 'match');
        assert.match(await page.locator('.code').textContent(), /^\d{3} \d{3}$/);
        await shot(page, '4-match');
        await press(page, 'Yes, it matches');
        assert.ok(await page.getByText('Nothing is sent until they do too.').isVisible());
        await reads(page, 'Sent. No opening reported yet.');
        assert.ok(await page.locator('#ticket-note').getByText('You can cancel until an opening is reported').isVisible());
        await shot(page, '5-sent');
        await press(page, 'Keep this ticket');
        assert.ok(await page.getByText('It cannot open the files.').isVisible());
        await press(page, 'Ask the relay');
        assert.equal(await heading(page), 'Opening started');
        await press(page, 'Ask the relay');
        assert.equal(await heading(page), 'Reported opened');
        assert.ok(await page.locator('.is-torn').count());
        assert.equal(await page.getByRole('button', { name: 'Cancel transfer' }).count(), 0, 'nothing to cancel any more');
        assert.ok(await page.getByText('It can no longer be cancelled.').isVisible());
        await shot(page, '6-opened');
    },

    async 'every way it can stop says that nothing was sent'() {
        const stops = { differ: 'The codes differ', refuse: 'They stopped', timeout: 'Nobody confirmed in time', away: 'They are not connected', closed: 'This request is not taking files', offline: 'You are offline' };
        await Promise.all(Object.entries(stops).map(async ([situation, title]) => {
            const own = await browser.newContext({ viewport: { width: 390, height: 844 }, deviceScaleFactor: 2 });
            const page = await own.newPage();
            await page.goto(`${pathToFileURL(file)}#${situation}`);
            await press(page, 'Add sample files');
            await press(page, 'Continue');
            if (['differ', 'refuse'].includes(situation)) await page.getByRole('button', { name: 'Yes, it matches' }).click({ timeout: 10_000 });
            await page.getByRole('heading', { name: title }).waitFor({ timeout: 20_000 });
            assert.match(await page.locator('#note').textContent(), /Nothing was sent/, situation);
            await shot(page, `stop-${situation}`);
            await own.close();
        }));
    },

    async 'saying no, leaving and cancelling work at every step'() {
        const page = await open();
        await toCode(page);
        await press(page, 'No, stop');
        assert.equal(await heading(page), 'The codes differ');
        await press(page, 'Start again');
        await toCode(page);
        await press(page, 'Yes, it matches');
        await press(page, 'Stop');
        assert.equal(await heading(page), 'You stopped');
        await page.waitForTimeout(2000);
        assert.equal(await heading(page), 'You stopped', 'nothing goes on in the background');
        await press(page, 'Start again');
        await toCode(page);
        await press(page, 'Yes, it matches');
        await page.getByRole('button', { name: 'Cancel', exact: true }).click({ timeout: 8000 });
        assert.equal(await heading(page), 'You cancelled it');
    },

    async 'a waiting sender learns nothing about others'() {
        const page = await open('queue');
        await press(page, 'Add sample files');
        await press(page, 'Continue');
        await reads(page, 'Waiting for them to be ready.');
        const text = await page.locator('main').innerText();
        assert.ok(!/\d+ (people|others|senders)|third|second|queue/i.test(text), text);
        await shot(page, '3-queue');
        await reads(page, 'Do they see this code too?');
    },

    async 'an interrupted upload goes on, and time can run out'() {
        const page = await open('slow');
        await toCode(page);
        await press(page, 'Yes, it matches');
        await reads(page, 'The connection was lost. What has arrived is kept.');
        await reads(page, 'Sent. No opening reported yet.');
        const late = await open('unopened');
        await toTicket(late);
        await late.getByRole('heading', { name: 'Time ran out' }).waitFor({ timeout: 10_000 });
        assert.ok(await late.getByText('That does not prove it was unopened.').isVisible());
        await shot(late, '7-expired');
    },

    async 'cancelling never claims to reach saved copies'() {
        const page = await open();
        await toTicket(page);
        await press(page, 'Cancel transfer');
        assert.ok(await page.getByText('A copy they saved stays with them.').isVisible());
        await shot(page, '8-cancelled');
        const during = await open('race');
        await toTicket(during);
        await press(during, 'Cancel transfer');
        assert.ok(await during.getByText('They may have part or all of it.').isVisible());
    },

    async 'cover and stamp is the real tool, and its copy replaces the sample'() {
        const page = await open();
        await press(page, 'Add sample files');
        await press(page, 'Cover and stamp Specimen card.jpg');
        await page.getByRole('button', { name: 'Cover it' }).click();
        await shot(page, '9-cover');
        await press(page, 'Use this copy');
        await page.getByText('Prepared copy.jpg').waitFor();
        await press(page, 'Cover and stamp Prepared copy.jpg');
        await page.getByText('1 area covered.').waitFor();
    },

    async 'screens fit small phones and large text, and pass the accessibility check'() {
        for (const [name, width, height, size, scheme] of [['small', 320, 568, 16, 'light'], ['large-text', 390, 844, 28, 'light'], ['wide', 1280, 800, 16, 'dark']]) {
            const page = await open('usual', { viewport: { width, height }, colorScheme: scheme });
            await page.addStyleTag({ content: `html { font-size: ${size}px; }` });
            await page.addScriptTag({ content: axe }).catch(() => {});
            const check = async step => {
                assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth), `${name}, ${step}: wider than the screen`);
                const found = await page.evaluate(async () => (await window.axe.run(document, { rules: { region: { enabled: false } } })).violations.map(v => `${v.id}: ${v.nodes.map(n => n.target).join(' ')}`));
                assert.deepEqual(found, [], `${name}, ${step}`);
                await shot(page, `${name}-${step}`);
            };
            await check('request');
            await press(page, 'Add sample files');
            await check('files');
            await press(page, 'Cover and stamp Specimen card.jpg');
            await page.getByRole('button', { name: 'Cover it' }).waitFor();
            await check('cover');
            await page.getByRole('tab', { name: 'Stamp' }).click();
            await page.getByLabel('Purpose').fill('For flat viewing only');
            await press(page, 'Stamp it');
            await check('stamp');
            await page.keyboard.press('Escape');
            assert.ok(await page.getByText('Discard your covers?').isVisible(), 'covers are not lost by accident');
            await press(page, 'Discard');
            await press(page, 'Continue');
            await page.waitForFunction(() => document.body.dataset.showing === 'match', null, { timeout: 10_000 });
            await check('match');
            await press(page, 'Yes, it matches');
            await page.waitForFunction(() => document.body.dataset.showing === 'sent', null, { timeout: 10_000 });
            await check('ticket');
        }
    },
};

let failed = 0;
for (const [name, test] of Object.entries(tests)) {
    try {
        await test();
        assert.deepEqual(problems, []);
        console.log(`  [OK] ${name}`);
    } catch (error) {
        failed++;
        console.log(`  [FAIL] ${name}: ${error.message.slice(0, 900)}`);
    }
}
await browser.close();
console.log(`\nDemo: ${Object.keys(tests).length - failed} passed, ${failed} failed.`);
process.exitCode = failed ? 1 : 0;
