/*
 * Outlined Vela wordmarks for the simple proposal set.
 * One voice across all three directions: Sora SemiBold, lowercase "vela",
 * tight tracking, no dot and no ornament. Colour changes by background only.
 *
 * Requires fontkit: npm install fontkit (fontkit 2.x).
 */
const fs = require('fs');
const path = require('path');
const { execFileSync } = require('child_process');
const fk = require('fontkit');

const ROOT = path.resolve(__dirname, '..');
const FONT = path.join(ROOT, 'fonts/installed/Sora-Variable.ttf');
const OUT = path.join(ROOT, 'candidates');

const font = fk.openSync(FONT).getVariation({ wght: 600 });
const SIZE = 220;
const TRACKING = -6.5;
const PAD_X = 10;
const PAD_TOP = 14;
const PAD_BOTTOM = 22;

const run = font.layout('vela');
const s = SIZE / font.unitsPerEm;
let pen = 0;
let minX = Infinity, minY = Infinity, maxX = -Infinity, maxY = -Infinity;
const pieces = [];
for (let i = 0; i < run.glyphs.length; i++) {
  const glyph = run.glyphs[i];
  const pos = run.positions[i];
  const bx = pen + pos.xOffset * s;
  const gy = pos.yOffset * s;
  const bb = glyph.bbox;
  minX = Math.min(minX, bx + bb.minX * s);
  maxX = Math.max(maxX, bx + bb.maxX * s);
  minY = Math.min(minY, gy - bb.maxY * s);
  maxY = Math.max(maxY, gy - bb.minY * s);
  pieces.push(
    `<path transform="translate(${bx.toFixed(2)} ${gy.toFixed(2)}) scale(${s.toFixed(6)} ${(-s).toFixed(6)})" d="${glyph.path.toSVG()}"/>`
  );
  pen += pos.xAdvance * s + TRACKING;
}

const baseline = PAD_TOP + Math.abs(minY);
const left = PAD_X - minX;
const W = Math.ceil(PAD_X + (maxX - minX) + PAD_X);
const H = Math.ceil(baseline + Math.max(maxY, 0) + PAD_BOTTOM);

const VARIANTS = {
  '05-paper': { light: '#12213A', dark: '#F7F3EC' },
  '06-cobalt': { light: '#1848DE', dark: '#FFFFFF' },
  '07-moon': { light: '#15191E', dark: '#F4EFE4' },
};

for (const [id, colours] of Object.entries(VARIANTS)) {
  const dir = path.join(OUT, id);
  fs.mkdirSync(dir, { recursive: true });
  for (const variant of ['light', 'dark']) {
    const body =
      `<g fill="${colours[variant]}" transform="translate(${left.toFixed(2)} ${baseline.toFixed(2)})">` +
      pieces.join('') +
      '</g>';
    const svg =
      `<svg xmlns="http://www.w3.org/2000/svg" width="${W}" height="${H}" viewBox="0 0 ${W} ${H}" role="img" aria-label="vela">\n` +
      body +
      '\n</svg>\n';
    const file = path.join(dir, `wordmark-on-${variant}.svg`);
    fs.writeFileSync(file, svg);
    execFileSync('rsvg-convert', [file, '-o', file.replace(/\.svg$/, '.png')]);
  }
}
console.log(`Outlined "vela" wordmarks for 3 candidates (${W}×${H} px each).`);
