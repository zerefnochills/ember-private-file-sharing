// Builds the demo into one file, demo/dist/ember-demo.html, that opens without a server.
import fs from 'node:fs/promises';
import path from 'node:path';
import * as esbuild from 'esbuild';

const here = import.meta.dirname;
const web = path.dirname(here);
const read = (...parts) => fs.readFile(path.join(...parts));

let css = `${await read(web, 'style.css')}\n${await read(web, 'prepare.css')}\n${await read(here, 'demo.css')}`;
for (const [url, name] of css.matchAll(/fonts\/([\w-]+\.woff2)/g)) {
    css = css.replace(url, `data:font/woff2;base64,${(await read(web, 'fonts', name)).toString('base64')}`);
}
const { outputFiles: [script] } = await esbuild.build({
    entryPoints: [path.join(here, 'demo.js')], bundle: true, write: false, format: 'iife', target: 'es2022', minify: true, loader: { '.webp': 'dataurl' },
});
const html = String(await read(here, 'index.html'))
    .replace('<!-- styles -->', () => `<style>${css}</style>`)
    .replace('<!-- script -->', () => `<script>${script.text.replaceAll('</script', '<\\/script')}</script>`);
await fs.mkdir(path.join(here, 'dist'), { recursive: true });
await fs.writeFile(path.join(here, 'dist', 'ember-demo.html'), html);
console.log('Demo built -> web-receiver/demo/dist/ember-demo.html');
