// アプリの Hugeicons（app/src/main/res/drawable/ic_huge_*.xml。Stroke Rounded、MIT）から、Web 版で使うものだけを SVG の文字列にする。
// アイコンの正はアプリの drawable（写しを手で持たない）。npm run build の前に流す。
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const here = path.dirname(fileURLToPath(import.meta.url));
const drawables = path.resolve(here, '../../app/src/main/res/drawable');
const out = path.resolve(here, '../src/icons.generated.ts');
const NAMES = ['settings', 'automation', 'ai_chat', 'close', 'arrow_up', 'arrow_down', 'chevron_right', 'timer', 'play', 'stop', 'download'];

const attr = (tag, name) => tag.match(new RegExp(`android:${name}="([^"]*)"`))?.[1];
const icons = {};
for (const name of NAMES) {
  const xml = fs.readFileSync(path.join(drawables, `ic_huge_${name}.xml`), 'utf8');
  const vw = attr(xml, 'viewportWidth') ?? '24', vh = attr(xml, 'viewportHeight') ?? '24';
  const paths = [...xml.matchAll(/<path\b[^>]*\/>/g)].map(([tag]) => {
    const d = attr(tag, 'pathData');
    const filled = attr(tag, 'fillColor') && !attr(tag, 'strokeColor');
    const a = [`d="${d}"`];
    if (filled) a.push('fill="currentColor"', 'stroke="none"');
    else {
      a.push('fill="none"', 'stroke="currentColor"', `stroke-width="${attr(tag, 'strokeWidth') ?? '1.5'}"`);
      const cap = attr(tag, 'strokeLineCap'), join = attr(tag, 'strokeLineJoin');
      if (cap) a.push(`stroke-linecap="${cap}"`);
      if (join) a.push(`stroke-linejoin="${join}"`);
    }
    return `<path ${a.join(' ')}/>`;
  });
  if (!paths.length) throw new Error(`no paths in ic_huge_${name}.xml`);
  icons[name] = `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 ${vw} ${vh}" width="20" height="20" aria-hidden="true" focusable="false">${paths.join('')}</svg>`;
}
const body = Object.entries(icons).map(([k, v]) => `  ${JSON.stringify(k)}: ${JSON.stringify(v)},`).join('\n');
fs.writeFileSync(out, `// scripts/icons.mjs が作る（手で直さない）。Hugeicons Stroke Rounded（MIT、app/src/main/assets/licenses/）。\nexport const ICONS = {\n${body}\n} as const;\nexport type IconName = keyof typeof ICONS;\n`);
console.log('icons', Object.keys(icons).length);
