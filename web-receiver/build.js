import { createHash } from 'crypto';
import fs from 'fs';
import path from 'path';
import { fileURLToPath } from 'url';
import * as esbuild from 'esbuild';

const __filename = fileURLToPath(import.meta.url);
const __dirname = path.dirname(__filename);

async function build() {
    const distDir = path.resolve(__dirname, 'dist');
    if (!fs.existsSync(distDir)) {
        fs.mkdirSync(distDir, { recursive: true });
    }

    console.log('Building web receiver bundle...');
    await esbuild.build({
        entryPoints: [path.resolve(__dirname, 'app.js')],
        bundle: true,
        format: 'esm',
        outfile: path.resolve(distDir, 'app.js'),
        target: 'es2022',
        minify: true,
    });

    console.log('Copying static assets (style.css, fonts)...');
    fs.copyFileSync(
        path.resolve(__dirname, 'style.css'),
        path.resolve(distDir, 'style.css')
    );

    fs.cpSync(path.resolve(__dirname, 'fonts'), path.resolve(distDir, 'fonts'), { recursive: true });

    // Every build gets its own address, made from its content, so that a new page never meets an
    // old script. The integrity values make the browser refuse anything but these exact files.
    const read = name => fs.readFileSync(path.resolve(distDir, name));
    const names = ['app.js', 'style.css', ...fs.readdirSync(path.resolve(distDir, 'fonts')).sort().map(name => `fonts/${name}`)];
    const all = createHash('sha256');
    for (const name of names) all.update(`${name}\0${read(name).length}\0`).update(read(name));
    const version = all.digest('hex').slice(0, 16);
    const integrity = name => `sha384-${createHash('sha384').update(read(name)).digest('base64')}`;
    const page = fs.readFileSync(path.resolve(__dirname, 'index.html'), 'utf8')
        .replaceAll('%ASSETS%', `/assets/${version}`)
        .replace('%STYLE_INTEGRITY%', integrity('style.css'))
        .replace('%SCRIPT_INTEGRITY%', integrity('app.js'));
    if (page.includes('%')) throw new Error('index.html has a placeholder that was not filled in');
    fs.writeFileSync(path.resolve(distDir, 'index.html'), page);
    fs.writeFileSync(path.resolve(distDir, 'version.txt'), version);

    console.log('Build completed successfully -> web-receiver/dist');
}

build().catch(err => {
    console.error('Build failed:', err);
    process.exit(1);
});
