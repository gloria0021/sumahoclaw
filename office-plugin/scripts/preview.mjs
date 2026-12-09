// 見た目の確認用のプレビューを作る（Gateway に入れずに、ビルドした画面をブラウザで見る）。
// 書き出し先は architect のワークスペースの常設プレビュー（tailnet の中だけ。http://server.tail705122.ts.net:8765/architect/claws-office/）。
// エージェントの名前・説明・アバターは Gateway の agents.list から取る（アバターの画像を含むので、リポジトリには入れない）。
import { execFileSync } from 'node:child_process';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const out = process.env.CLAWS_PREVIEW_DIR ?? path.join(process.env.HOME, '.openclaw/workspace-architect/output/preview/claws-office');
const manifest = JSON.parse(fs.readFileSync(path.join(root, 'openclaw.plugin.json'), 'utf8'));
const built = path.dirname(path.join(root, manifest.controlUi.entry));

fs.rmSync(out, { recursive: true, force: true });
fs.mkdirSync(out, { recursive: true });
// ビルドごとに別のフォルダ名にして、ブラウザの古い控えを使わせない
const rev = path.basename(built).slice(0, 12);
fs.cpSync(built, path.join(out, `plugin-${rev}`), { recursive: true });
fs.writeFileSync(path.join(out, 'index.html'), fs.readFileSync(path.join(root, 'preview', 'index.html'), 'utf8').replaceAll('./plugin/', `./plugin-${rev}/`).replace('./harness.js', `./harness.js?${rev}`));
fs.writeFileSync(path.join(out, 'harness.js'), fs.readFileSync(path.join(root, 'preview', 'harness.js'), 'utf8').replace("'./plugin/index.js'", `'./plugin-${rev}/index.js'`).replace("'./data.js'", `'./data.js?${rev}'`));

const list = JSON.parse(execFileSync('openclaw', ['gateway', 'call', 'agents.list', '--json'], { encoding: 'utf8', maxBuffer: 64 << 20 }));
const agents = list.agents.map((a) => ({ id: a.id, name: a.name, description: a.description, identity: { avatarUrl: a.identity?.avatarUrl } }));
fs.writeFileSync(path.join(out, 'data.js'), `export const AGENTS = ${JSON.stringify(agents)};\n`);
console.log(`preview: ${out}`);
