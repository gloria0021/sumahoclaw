// SumahoClaw のバーチャルオフィス（spec 009）の本体。部屋・人・動きのすべてをここに置き、描く枠は使う側が渡す。
// 使う側は 2 つ: アプリの WebView（同じフォルダの index.html）と、OpenClaw の Control UI のプラグイン（office-plugin/）。
// どちらもこのファイルをそのまま読み、状態は office.setAgents で流し込む。外へは通信しない（three.js も同梱）。
// 1 つの文書に 1 つ（WebGL の描き手を 1 つ持ち続け、attach で枠を付け替える）。
import * as THREE from './three.module.min.js';

/** 位置・法線・UV だけを持つ、索引の無い形どうしを 1 つにつなぐ。 */
function mergeGeometries(list) {
  let count = 0;
  for (const g of list) count += g.attributes.position.count;
  const out = new THREE.BufferGeometry();
  for (const name of ['position', 'normal', 'uv']) {
    const size = list[0].attributes[name].itemSize, arr = new Float32Array(count * size);
    let o = 0;
    for (const g of list) { arr.set(g.attributes[name].array, o); o += g.attributes[name].array.length; }
    out.setAttribute(name, new THREE.BufferAttribute(arr, size));
  }
  return out;
}

// ============================================================
// 色。家具の色はライト・ダークで共通（暗さは明かりで出す）
// ============================================================
const COLORS = {
  wall: '#ebe6dc', trim: '#cfc8ba', baseboard: '#8a7f70', beam: '#ddd6c9',
  windowFrame: '#4a4f58', sill: '#d8d2c6',
  deskTop: '#cfa97f', deskLeg: '#3d424a', partition: '#86a294', partitionTop: '#5c6a63',
  monitor: '#23262c', keyboard: '#dfe1e6', paper: '#fafafa', paper2: '#e9edf2',
  mugRed: '#e06a5a', mugWhite: '#f4f4f4', mugYellow: '#f0b23e', mugBlue: '#5b8fd6',
  chair: '#3f4655', chairBase: '#2c3038',
  shelf: '#a7835f', book1: '#c0504d', book2: '#4f81bd', book3: '#9bbb59', book4: '#f0b23e', book5: '#8064a2', book6: '#e8e2d4',
  cabinet: '#b8bcc4', handle: '#5a5f68',
  board: '#ffffff', clockRim: '#2b2f36', clockFace: '#fafafa', hand: '#2b2f36',
  counter: '#eae6de', counterTop: '#5a5f68', machine: '#2b2f36', steel: '#b9bec6',
  cooler: '#e8eef5', coolerWater: '#8fc1e8', printer: '#dfe1e6', printerDark: '#4a4f58',
  sofa: '#5b7fa6', sofaCushion: '#6f93ba', coffeeTable: '#8a6a4e', loungeRug: '#d9cbb5', magazine: '#e06a5a',
  lampBase: '#3d424a', lampShade: '#f3e6c8',
  bedFrame: '#b8916b', mattress: '#f4f1ea', pillow: '#ffffff', blanket: '#7f9cc9', nightstand: '#a7835f', napRug: '#bfcec2',
  artFrame: '#2b2f36', art1: '#e9b44c', art2: '#4f81bd', art3: '#e06a5a', art4: '#86a294',
  potWhite: '#e6e1d8', potTerra: '#b86b3c', potDark: '#3a3f47', soil: '#4a3a2c', trunk: '#7a5a3c',
  leaf: '#4f8a4b', leaf2: '#3f7a3c', leaf3: '#6aa35a', leaf4: '#2f6b3a',
  glassFrame: '#9aa0a8',
};
// 1 日の光（マスター指定 2026-12-10）。時刻（時）ごとの空・環境光・日差し・窓の外・夜の明かりの点き具合（night 0〜1）を決め、
// あいだは混ぜる。夜のオフィスは全体が青みの暗がりで、デスクの島の上だけ暗めの蛍光灯、モニターの照り返し、仮眠室とラウンジは暖色。
// 日差しは朝は左から低く、昼は高く、夕方は右から低く差す（影が回る）
const NIGHT_SKY = { hemiSky: '#8ea2cc', hemiGround: '#2c2f38', hemi: 0.85, sun: 0.22, sunColor: '#9fb4e0', bg: '#3a3c44',
  skyTop: '#0d1630', skyBottom: '#2a3d66', sunX: -8, sunY: 26, night: 1 };
const NOON_SKY = { hemiSky: '#ffffff', hemiGround: '#b8ad9a', hemi: 1.55, sun: 1.45, sunColor: '#fff4e2', bg: '#e6e0d5',
  skyTop: '#8fc6ee', skyBottom: '#e2f1fb', sunX: -8, sunY: 26, night: 0 };
const SKY_KEYS = [
  [0, NIGHT_SKY],
  [4.5, NIGHT_SKY],
  // 夜明け: 紫がかった空の下が橙に染まる。明かりはまだ半分
  [5.5, { hemiSky: '#c9b8d8', hemiGround: '#5a5048', hemi: 1.0, sun: 0.55, sunColor: '#ffb27a', bg: '#8d8590',
    skyTop: '#3b4a7a', skyBottom: '#f2a477', sunX: -22, sunY: 9, night: 0.55 }],
  // 朝: 澄んだ青と、地平の淡い橙。日差しは左から
  [7.5, { hemiSky: '#fff6ea', hemiGround: '#b8ad9a', hemi: 1.45, sun: 1.35, sunColor: '#ffe6c4', bg: '#e8ded0',
    skyTop: '#9fd0f0', skyBottom: '#fde9cf', sunX: -18, sunY: 16, night: 0 }],
  [11, { ...NOON_SKY, sunX: -10, sunY: 26 }],
  [14, { ...NOON_SKY, sunX: -2, sunY: 25 }],
  // 夕方: 空の下が茜色に、光は暖かく右から低く
  [17, { hemiSky: '#ffd2a8', hemiGround: '#7a6656', hemi: 1.2, sun: 1.05, sunColor: '#ff9a55', bg: '#c9a98f',
    skyTop: '#5b6fa8', skyBottom: '#ffa25e', sunX: 8, sunY: 12, night: 0.15 }],
  // 日暮れ: 紫の残照。明かりが点き始める
  [18.3, { hemiSky: '#a9a6c8', hemiGround: '#3a3640', hemi: 0.95, sun: 0.4, sunColor: '#c08aa0', bg: '#5e5866',
    skyTop: '#1f2a55', skyBottom: '#b0607a', sunX: 10, sunY: 8, night: 0.8 }],
  [19.3, NIGHT_SKY],
  [24, NIGHT_SKY],
];
/** 決めた見た目の時刻（設定の「朝」「夜」）。 */
const MORNING_HOUR = 8, NIGHT_HOUR = 22;
const skyColor = new THREE.Color(), skyColor2 = new THREE.Color();
/** [hour] 時の光。色は混ぜ、数は線形に。 */
function skyAt(hour) {
  const h = ((hour % 24) + 24) % 24;
  let i = 0;
  while (i < SKY_KEYS.length - 2 && SKY_KEYS[i + 1][0] <= h) i++;
  const [h0, a] = SKY_KEYS[i], [h1, b] = SKY_KEYS[i + 1];
  const k = h1 > h0 ? (h - h0) / (h1 - h0) : 0;
  const out = {};
  for (const key of Object.keys(a)) {
    out[key] = typeof a[key] === 'number' ? a[key] + (b[key] - a[key]) * k
      : '#' + skyColor.set(a[key]).lerp(skyColor2.set(b[key]), k).getHexString();
  }
  return out;
}
// キャラクター 16 種（人 8・犬 4・猫 4。マスター指定 2026-11-28）。並びは設定の画面のアバターと同じ（0 始まりの番号で保存する）
const PRESETS = [
  // 人（男性 4）
  { kind: 'human', skin: '#f1c7a5', hair: '#2b2421', cut: 'sweep', top: '#4c7bd9', bottom: '#3a3f4b', hairStyle: 'short' },
  { kind: 'human', skin: '#e0b08a', hair: '#7a4a2a', cut: 'crop', top: '#e06a5a', bottom: '#33363f', hairStyle: 'short', acc: 'glasses' },
  { kind: 'human', skin: '#f6d3b8', hair: '#e2c25a', cut: 'waves', top: '#4fae7a', bottom: '#41454f', hairStyle: 'spiky', acc: 'headphones' },
  { kind: 'human', skin: '#c68b62', hair: '#1e1a18', cut: 'part', top: '#2c3e63', bottom: '#2c3e63', hairStyle: 'short', outfit: 'suit' },
  // 人（女性 4）
  { kind: 'human', skin: '#f6d3b8', hair: '#1e1a18', top: '#f4f2ee', bottom: '#2c3e63', hairStyle: 'long', skirt: true },
  { kind: 'human', skin: '#f1c7a5', hair: '#7a4a2a', top: '#e88aa8', bottom: '#4a6a9a', hairStyle: 'ponytail' },
  { kind: 'human', skin: '#e0b08a', hair: '#e2c25a', top: '#2f9fb3', bottom: '#5a5f68', hairStyle: 'bob', skirt: true },
  { kind: 'human', skin: '#f6d3b8', hair: '#b34a3a', top: '#f4f4f4', bottom: '#3a3f4b', hairStyle: 'bun', outfit: 'labcoat', acc: 'glasses' },
  // 犬
  { kind: 'quad', name: 'dachshund', coat: '#8b4a26', light: '#a8653a', len: 0.84, h: 0.22, w: 0.22, legH: 0.1, legW: 0.08,
    head: [0.22, 0.2, 0.22], snout: [0.12, 0.1, 0.16], snoutColor: '#8b4a26', ears: 'floppy', earColor: '#5e2f17', tail: 'thin', eye: '#1d1d22' },
  { kind: 'quad', name: 'shiba', coat: '#d98b3a', light: '#f3e3c8', len: 0.56, h: 0.26, w: 0.26, legH: 0.2, legW: 0.08,
    head: [0.26, 0.22, 0.22], snout: [0.13, 0.09, 0.1], snoutColor: '#f3e3c8', ears: 'pointy', earColor: '#d98b3a', tail: 'curl', eye: '#1d1d22', chest: true, socks: true },
  { kind: 'quad', name: 'corgi', coat: '#e0913a', light: '#f6f2ea', len: 0.64, h: 0.26, w: 0.3, legH: 0.1, legW: 0.09,
    head: [0.26, 0.22, 0.22], snout: [0.13, 0.09, 0.1], snoutColor: '#f6f2ea', ears: 'big', earColor: '#e0913a', tail: 'stub', eye: '#1d1d22', chest: true, socks: true },
  { kind: 'quad', name: 'bulldog', coat: '#d8c0a0', light: '#f2ece2', len: 0.5, h: 0.3, w: 0.36, legH: 0.15, legW: 0.1,
    head: [0.34, 0.26, 0.22], snout: [0.24, 0.12, 0.06], snoutColor: '#f2ece2', ears: 'small', earColor: '#8a6a50', tail: 'stub', eye: '#1d1d22', chest: true },
  // 猫（色違い）
  { kind: 'quad', name: 'cat-black', coat: '#2b2b30', light: '#3a3a40', len: 0.42, h: 0.24, w: 0.29, legH: 0.13, legW: 0.085,
    head: [0.35, 0.29, 0.27], snout: [0.1, 0.06, 0.04], snoutColor: '#3a3a40', ears: 'cat', earColor: '#2b2b30', tail: 'long', eye: '#f2d14a' },
  { kind: 'quad', name: 'cat-white', coat: '#f2f0ea', light: '#ffffff', len: 0.42, h: 0.24, w: 0.29, legH: 0.13, legW: 0.085,
    head: [0.35, 0.29, 0.27], snout: [0.1, 0.06, 0.04], snoutColor: '#ffffff', ears: 'cat', earColor: '#f2f0ea', tail: 'long', eye: '#6fb3e6' },
  { kind: 'quad', name: 'cat-orange', coat: '#e0913a', light: '#f6e2c4', len: 0.42, h: 0.24, w: 0.29, legH: 0.13, legW: 0.085,
    head: [0.35, 0.29, 0.27], snout: [0.1, 0.06, 0.04], snoutColor: '#f6e2c4', ears: 'cat', earColor: '#e0913a', tail: 'long', eye: '#7cbf4a', stripes: '#b8692a' },
  { kind: 'quad', name: 'cat-gray', coat: '#9aa0a8', light: '#d8dbe0', len: 0.42, h: 0.24, w: 0.29, legH: 0.13, legW: 0.085,
    head: [0.35, 0.29, 0.27], snout: [0.1, 0.06, 0.04], snoutColor: '#d8dbe0', ears: 'cat', earColor: '#9aa0a8', tail: 'long', eye: '#f2d14a', stripes: '#5f656d' },
  // Append only: these indices are stored on the device.
  {kind:'human', agent:'blue', cut:'blue', skin:'#f2d8d9', hair:'#354577', top:'#434061', bottom:'#332d42'},
  {kind:'human', agent:'oracle', cut:'kino', skin:'#f3d1b6', hair:'#273846', top:'#d9c9aa', bottom:'#495461'},
  {kind:'human', agent:'codeholder', cut:'cj', skin:'#e3cecb', hair:'#30262e', top:'#3c2934', bottom:'#272630'},
  {kind:'human', agent:'architect', cut:'moon', skin:'#e9d4c4', hair:'#352f30', top:'#332f32', bottom:'#28282e'},
];
let FPS = 60;              // 描く回数の上限（電池のため。試作で 30 / 60 / 上限なし を比べる）
const WALK_SPEED = 2.6;    // 1 秒に進むマス（作業に向かうとき）
const STROLL_SPEED = WALK_SPEED / 2;   // 手が空いているときの歩き（マスター指定 2026-11-28: 仕事に向かうとき以外は半分の速さ）
const LANES = [[-0.16, -0.12], [0.16, 0.12], [-0.12, 0.16], [0.12, -0.16]];   // 人ごとの歩く筋のずれ（通路の幅に収まる大きさ）
const SEATS = 4;           // 机とベッドの上限。サイドパネルのエージェントは最大 4 体（MAX_SIDEBAR_AGENTS）

// 決まった乱数（開くたびに同じ部屋）
function rng(seed) { return () => { seed |= 0; seed = (seed + 0x6D2B79F5) | 0; let t = Math.imul(seed ^ (seed >>> 15), 1 | seed); t = (t + Math.imul(t ^ (t >>> 7), 61 | t)) ^ t; return ((t ^ (t >>> 14)) >>> 0) / 4294967296; }; }

// ============================================================
// 描画の土台
// ============================================================
let hero = null;   // 描く枠（attach で受け取る。外したら null で、描かない）
// ?shot: 画面を撮って確かめるとき（描いた絵を残す。ふだんは残さない）
const renderer = new THREE.WebGLRenderer({ antialias: true, powerPreference: 'low-power', preserveDrawingBuffer: new URLSearchParams(location.search).has('shot') });
renderer.setPixelRatio(Math.min(window.devicePixelRatio, 2));
renderer.shadowMap.enabled = true;
renderer.shadowMap.type = THREE.PCFShadowMap;

const scene = new THREE.Scene();
const camera = new THREE.OrthographicCamera(-1, 1, 1, -1, 0.1, 400);
camera.position.copy(new THREE.Vector3(1, 1.25, 1).normalize()).multiplyScalar(90);
camera.lookAt(0, 0, 0);

const hemi = new THREE.HemisphereLight(); scene.add(hemi);
const sun = new THREE.DirectionalLight();
sun.position.set(-8, 26, 16);
sun.castShadow = true;
sun.shadow.mapSize.set(1024, 1024);
Object.assign(sun.shadow.camera, { left: -14, right: 14, top: 14, bottom: -14, near: 1, far: 90 });
sun.shadow.bias = -0.0015;
scene.add(sun);

let theme = skyAt(12), themeKey = '';
const mats = {};
const mat = (role) => (mats[role] ??= new THREE.MeshLambertMaterial({ color: COLORS[role], flatShading: true }));
const GEO = { box: new THREE.BoxGeometry(1, 1, 1), ico: new THREE.IcosahedronGeometry(1, 0) };
const cylGeo = {};
const cylinder = (rt, rb, seg) => (cylGeo[`${rt}|${rb}|${seg}`] ??= new THREE.CylinderGeometry(rt, rb, 1, seg));

function mesh(parent, geo, material, sx, sy, sz, x, y, z) {
  const m = new THREE.Mesh(geo, material);
  m.scale.set(sx, sy, sz); m.position.set(x, y, z);
  m.castShadow = true; m.receiveShadow = true;
  parent.add(m); return m;
}
/** 箱。y は底の高さ。 */
const box = (p, role, w, h, d, x, y, z, material) => mesh(p, GEO.box, material ?? mat(role), w, h, d, x, y + h / 2, z);
/** 円柱。y は底の高さ。 */
const cyl = (p, role, r, h, x, y, z, seg = 10, rb = r) => mesh(p, cylinder(1, rb / r, seg), mat(role), r, h, r, x, y + h / 2, z);
/** 葉の塊（角ばった球）。y は中心。 */
const ico = (p, role, sx, sy, sz, x, y, z) => mesh(p, GEO.ico, mat(role), sx, sy, sz, x, y, z);

function canvasTexture(w, h, draw, repeat) {
  const c = document.createElement('canvas'); c.width = w; c.height = h;
  draw(c.getContext('2d'), w, h);
  const t = new THREE.CanvasTexture(c);
  t.colorSpace = THREE.SRGBColorSpace; t.anisotropy = 4;
  if (repeat) { t.wrapS = t.wrapT = THREE.RepeatWrapping; t.repeat.set(repeat[0], repeat[1]); }
  return t;
}

// ============================================================
// 部屋の配置（奥の 2 面が壁。手前は開けたまま床が続く）
//   左奥の壁 x = -7.5（窓・本棚・書類棚）、右奥の壁 z = -7.5（ホワイトボード・給湯・仮眠室）
//   デスクの島は左、仮眠室は右奥（ガラスの仕切り）、ラウンジは右手前
//   机とベッドは人数分だけ置く（マスター指定 2026-12-23。以前はいつも 4 つずつで、2 人だと半分が空いて寂しかった）:
//     1〜2 人: 机もベッドも 1 列。手前の物を奥へ詰め、そのぶん寄る（2 人で約 1.3 倍）
//     3 人: 2 列のまま、空いた机 1 台分に丸テーブル、ベッド 1 台分に一人掛け
//     4 人: 2×2
// ============================================================
const WALL_X = -7.5, WALL_Z = -7.5;
const NAP_X0 = 1.2;                                // 仮眠室: x > 1.2、z < plan.napZ1
const DOOR = { x: 2.1 };                           // 仮眠室の出入口（手前の仕切り）
const AISLE = { napX: 4.0, officeX: 0.6 };         // 通路の真ん中（仮眠室・デスクの島の右）
const ROW = 2.7;                                   // 机・ベッドの前後の列の間隔
/** [count] 人の部屋の配置。座標は床の上（x, z）。 */
function roomPlan(count) {
  const tight = count <= 2, one = count === 1;
  const shift = tight ? -ROW : 0;                  // 1 列なら、仮眠室の仕切りから手前の物を 1 列分だけ奥へ詰める
  const grid = (x0, z0, dx) => [0, 1, 2, 3].map((i) => [x0 + (i % 2) * dx, z0 + Math.floor(i / 2) * ROW]).slice(0, count);
  const desks = one ? [[-1.55, -4.0]] : grid(-3.65, tight ? -4.0 : -2.25, 2.1);   // 1 人の机は仮眠室の側
  const beds = grid(3.0, -5.6, 2.0);
  return {
    count, tight, shift, desks, beds,
    napZ1: -0.6 + shift, napZ: -1.3 + shift, frontZ: 0.3 + shift,                 // 仮眠室の手前の仕切り・その内側と外側の通路
    deskRug: one ? [3.6, 3.7, -1.3, -3.4, [2, 2]] : tight ? [6.2, 3.7, -2.6, -3.4, [3.5, 2]] : [6.2, 7.0, -2.6, -0.8, [3.5, 3.5]],   // 幅・奥行き・x・z・模様の数
    planter: { x: one ? -2.87 : -4.97, z: tight ? -3.6 : -0.8, length: tight ? 2.3 : 4.25, count: tight ? 4 : 8 },
    // デスクの島の右の通路の手前の端と、手前のベッドの足元
    aisleEnd: tight ? -1.2 : 1.85, bedAisleEnd: tight ? -4.3 : -2.7,
    // 見せたい所（デスクとベッド）: x の端・z の端・高さ。ベッドは足元・サイドテーブルまで
    focus: tight ? [[one ? -2.9 : -4.6, -0.7, -4.65, -2.5, 1.3], [1.9, one ? 4.4 : 6.1, -6.7, -4.4, 1.0]]
      : [[-4.5, -0.7, -2.9, 1.9, 1.3], [1.9, 6.1, -6.7, -1.7, 1.0]],
  };
}
let plan = null;             // 今の部屋の配置（最初の setAgents まで部屋は無い）
let world = null;            // 今の部屋の物すべて（人は入れない）。人数が変わったら丸ごと捨てて組み直す
let room = null;             // そのうち動かない物。組み終えたら材質ごとに 1 つにまとめる

// --- 床
const woodTex = canvasTexture(256, 256, (g, w, h) => {
  const r = rng(7), rows = 8, ph = h / rows;
  for (let i = 0; i < rows; i++) {
    let x = -r() * 120;
    while (x < w) {
      const len = 90 + r() * 110, tone = 190 + r() * 26;
      g.fillStyle = `rgb(${tone},${tone * 0.8 | 0},${tone * 0.6 | 0})`;
      g.fillRect(x, i * ph, len, ph);
      g.fillStyle = 'rgba(80,50,25,.10)';
      for (let k = 0; k < 3; k++) g.fillRect(x, i * ph + r() * ph, len, 1);
      g.fillStyle = 'rgba(70,45,25,.35)'; g.fillRect(x + len - 1, i * ph, 1.5, ph);
      x += len;
    }
    g.fillStyle = 'rgba(70,45,25,.32)'; g.fillRect(0, i * ph, w, 1.5);
  }
}, [52, 52]);
const floor = new THREE.Mesh(new THREE.PlaneGeometry(170, 170), new THREE.MeshLambertMaterial({ map: woodTex }));
floor.rotation.x = -Math.PI / 2; floor.receiveShadow = true; scene.add(floor);

function rug(w, d, x, z, material) {
  const m = new THREE.Mesh(new THREE.PlaneGeometry(w, d), material);
  m.rotation.x = -Math.PI / 2; m.position.set(x, 0.012, z); m.receiveShadow = true; world.add(m); return m;
}
/** 敷物と奥の 2 面の壁。 */
function placeFloorAndWalls() {
  // デスクの島の下はタイルカーペット
  const [rugW, rugD, rugX, rugZ, rugRepeat] = plan.deskRug;
  rug(rugW, rugD, rugX, rugZ, new THREE.MeshLambertMaterial({ map: canvasTexture(128, 128, (g) => {
    for (let i = 0; i < 2; i++) for (let j = 0; j < 2; j++) {
      g.fillStyle = (i + j) % 2 ? '#628484' : '#6f9190'; g.fillRect(i * 64, j * 64, 64, 64);
      g.strokeStyle = 'rgba(0,0,0,.08)';
      for (let k = 0; k < 64; k += 6) { g.beginPath(); if ((i + j) % 2) { g.moveTo(i * 64 + k, j * 64); g.lineTo(i * 64 + k, j * 64 + 64); } else { g.moveTo(i * 64, j * 64 + k); g.lineTo(i * 64 + 64, j * 64 + k); } g.stroke(); }
    }
  }, rugRepeat) }));
  // 仮眠室とラウンジのラグ
  rug(5.6, 6.2 + plan.shift, 4.35, -4.0 + plan.shift / 2, new THREE.MeshLambertMaterial({ map: canvasTexture(128, 128, (g) => {
    g.fillStyle = '#bfcec2'; g.fillRect(0, 0, 128, 128);
    g.strokeStyle = '#8ba69a'; g.lineWidth = 6; g.strokeRect(8, 8, 112, 112);
  }) }));
  // Woven maritime chart: tide contours, a buoy and an ivory selvedge.
  rug(4.15,3.05,3.65,2.72+plan.shift,new THREE.MeshLambertMaterial({map:canvasTexture(512,352,(g,w,h)=>{
   g.fillStyle='#305756';g.fillRect(0,0,w,h);g.strokeStyle='#d0c49d';g.lineWidth=3;g.strokeRect(10,10,w-20,h-20);g.save();g.beginPath();g.rect(18,18,w-36,h-36);g.clip();
   for(let i=0;i<16;i++){g.beginPath();for(let x=0;x<=w;x+=4){let y=25*i-40+24*Math.sin(x/85+i*.18)+14*Math.cos(x/44);x?g.lineTo(x,y):g.moveTo(x,y)}g.strokeStyle=i%4?'#628783':'#aaa986';g.lineWidth=i%4?1.6:3.2;g.stroke();}g.restore();g.fillStyle='#dc9770';g.fillRect(62,257,14,14);
  })}));
  // --- 壁（手前へ長く伸ばし、枠の端で切れ目を見せない）
  box(room, 'wall', 0.3, 8, 60, WALL_X - 0.15, 0, 22.5);
  box(room, 'wall', 60, 8, 0.3, 22.5, 0, WALL_Z - 0.15);
  box(room, 'baseboard', 0.05, 0.12, 60, WALL_X + 0.02, 0, 22.5);
  box(room, 'baseboard', 60, 0.12, 0.05, 22.5, 0, WALL_Z + 0.02);
  box(room, 'beam', 0.14, 0.16, 60, WALL_X + 0.07, 3.1, 22.5);
  box(room, 'beam', 60, 0.16, 0.14, 22.5, 3.1, WALL_Z + 0.07);
}

// --- 窓（左奥の壁。外は時刻の空と街。夜はビルの窓に明かりが点る）
const windowMat = new THREE.MeshBasicMaterial();
function windowTexture(sky) {
  return canvasTexture(256, 160, (g, w, h) => {
    const grad = g.createLinearGradient(0, 0, 0, h);
    grad.addColorStop(0, sky.skyTop); grad.addColorStop(1, sky.skyBottom);
    g.fillStyle = grad; g.fillRect(0, 0, w, h);
    const r = rng(3);
    const building = '#' + skyColor.set('#c4d3e0').lerp(skyColor2.set('#161f36'), Math.min(1, sky.night * 1.25)).getHexString();
    const pane = '#' + skyColor.set('#aebfcf').lerp(skyColor2.set('#ffd98a'), sky.night).getHexString();
    let x = 0;
    while (x < w) {
      const bw = 18 + r() * 34, bh = 40 + r() * 90;
      g.fillStyle = building; g.fillRect(x, h - bh, bw, bh);
      for (let yy = h - bh + 6; yy < h - 4; yy += 9) for (let xx = x + 4; xx < x + bw - 4; xx += 7) {
        // 窓ごとの乱数は昼も夜も同じ順に引く（時刻で街並みが変わらない）。夜が深いほど点る窓が増える
        const lit = r() < 0.5, deep = r();
        if (lit && (sky.night < 0.2 || deep < 0.28 / 0.5 * sky.night)) { g.fillStyle = pane; g.fillRect(xx, yy, 3, 4); }
      }
      x += bw + 2;
    }
  });
}
function windowOnWallX(zc) {
  const w = 2.5, y0 = 0.95, h = 1.7, x = WALL_X;
  box(room, null, 0.02, h - 0.1, w - 0.1, x + 0.01, y0 + 0.05, zc, windowMat);
  for (const dz of [-w / 2, w / 2]) box(room, 'windowFrame', 0.08, h, 0.07, x + 0.04, y0, zc + dz);
  for (const yy of [y0, y0 + h - 0.07]) box(room, 'windowFrame', 0.08, 0.07, w, x + 0.04, yy, zc);
  box(room, 'windowFrame', 0.06, h, 0.04, x + 0.04, y0, zc);
  box(room, 'windowFrame', 0.06, 0.04, w, x + 0.04, y0 + h * 0.62, zc);
  box(room, 'sill', 0.2, 0.05, w + 0.2, x + 0.1, y0 - 0.05, zc);
}

// --- 植物
function fiddleLeaf(x, z, s = 1, seed = 1) {
  const r = rng(seed), g = new THREE.Group(); g.position.set(x, 0, z); g.scale.setScalar(s); room.add(g);
  cyl(g, 'potWhite', 0.24, 0.42, 0, 0, 0, 10, 0.19); cyl(g, 'soil', 0.21, 0.02, 0, 0.41, 0);
  box(g, 'trunk', 0.05, 1.5, 0.05, 0, 0.42, 0);
  for (let i = 0; i < 14; i++) {
    const a = r() * Math.PI * 2, y = 0.95 + r() * 0.95, d = 0.12 + r() * 0.2;
    const l = ico(g, ['leaf', 'leaf2', 'leaf3'][i % 3], 0.19, 0.06, 0.13, Math.cos(a) * d, y, Math.sin(a) * d);
    l.rotation.set(r() * 0.8 - 0.4, a, r() * 0.9 - 0.45);
  }
}
function snakePlant(x, z, s = 1, seed = 2) {
  const r = rng(seed), g = new THREE.Group(); g.position.set(x, 0, z); g.scale.setScalar(s); room.add(g);
  box(g, 'potDark', 0.36, 0.38, 0.36, 0, 0, 0); box(g, 'soil', 0.3, 0.02, 0.3, 0, 0.37, 0);
  for (let i = 0; i < 9; i++) {
    const h = 0.55 + r() * 0.55, b = box(g, i % 2 ? 'leaf4' : 'leaf2', 0.07, h, 0.025, (r() - 0.5) * 0.18, 0.38, (r() - 0.5) * 0.18);
    b.rotation.set((r() - 0.5) * 0.35, r() * Math.PI, (r() - 0.5) * 0.35);
  }
}
function monstera(x, z, s = 1, seed = 3) {
  const r = rng(seed), g = new THREE.Group(); g.position.set(x, 0, z); g.scale.setScalar(s); room.add(g);
  cyl(g, 'potTerra', 0.26, 0.4, 0, 0, 0, 10, 0.2); cyl(g, 'soil', 0.23, 0.02, 0, 0.39, 0);
  for (let i = 0; i < 9; i++) {
    const a = (i / 9) * Math.PI * 2 + r() * 0.4, d = 0.25 + r() * 0.2, y = 0.6 + r() * 0.55;
    const stem = box(g, 'leaf2', 0.025, y - 0.35, 0.025, Math.cos(a) * d * 0.5, 0.38, Math.sin(a) * d * 0.5);
    stem.rotation.set(Math.sin(a) * 0.4, 0, -Math.cos(a) * 0.4);
    const l = ico(g, i % 2 ? 'leaf' : 'leaf4', 0.26, 0.045, 0.2, Math.cos(a) * d, y, Math.sin(a) * d);
    l.rotation.set(0, -a, 0.35);
  }
}
function succulent(p, x, y, z, seed = 4) {
  const r = rng(seed);
  cyl(p, 'potWhite', 0.06, 0.08, x, y, z, 8, 0.05);
  for (let i = 0; i < 4; i++) ico(p, i % 2 ? 'leaf3' : 'leaf', 0.04, 0.05, 0.04, x + (r() - 0.5) * 0.06, y + 0.11, z + (r() - 0.5) * 0.06);
}

// --- 本棚・書類棚（左奥の壁）
function bookshelf(zc, seed) {
  const r = rng(seed), x = WALL_X + 0.22, w = 1.8, d = 0.4, h = 2.0;
  for (const dz of [-w / 2, w / 2]) box(room, 'shelf', d, h, 0.05, x, 0, zc + dz);
  box(room, 'shelf', 0.03, h, w, WALL_X + 0.03, 0, zc);
  const levels = [0.02, 0.5, 1.0, 1.5];
  for (const y of [...levels, 1.96]) box(room, 'shelf', d, 0.04, w, x, y, zc);
  levels.forEach((y, li) => {
    let z = zc - w / 2 + 0.06;
    while (z < zc + w / 2 - 0.12) {
      if (r() < 0.12) { z += 0.15; continue; }
      const bw = 0.05 + r() * 0.06, bh = 0.26 + r() * 0.16;
      if (r() < 0.1 && li > 0) {           // 平積み
        for (let k = 0; k < 3; k++) box(room, `book${1 + ((k + li) % 6)}`, 0.26, 0.05, 0.3, x, y + 0.04 + k * 0.05, z + 0.15);
        z += 0.34; continue;
      }
      box(room, `book${1 + Math.floor(r() * 6)}`, 0.28, bh, bw, x + 0.02, y + 0.04, z + bw / 2);
      z += bw + 0.008;
    }
  });
  // 上にポトス
  cyl(room, 'potWhite', 0.1, 0.14, x, 2.0, zc + 0.55, 8);
  for (let i = 0; i < 6; i++) ico(room, i % 2 ? 'leaf3' : 'leaf', 0.08, 0.05, 0.08, x + 0.05 + (r() - 0.3) * 0.12, 2.14 - i * 0.12, zc + 0.5 + (r() - 0.5) * 0.25);
}
function fileCabinet(zc) {
  const x = WALL_X + 0.27;
  box(room, 'cabinet', 0.5, 1.05, 0.5, x, 0, zc);
  for (let i = 1; i < 3; i++) box(room, 'handle', 0.01, 0.01, 0.48, x + 0.255, i * 0.35, zc);
  for (let i = 0; i < 3; i++) box(room, 'handle', 0.02, 0.03, 0.14, x + 0.26, 0.22 + i * 0.35, zc);
}

/** 奥の 2 面の壁ぎわの物。 */
function placeBackWall() {
  windowOnWallX(-0.1); windowOnWallX(2.9);
  bookshelf(-4.6, 11);
  fileCabinet(-2.75); fileCabinet(-2.2);
  box(room, 'paper', 0.3, 0.06, 0.22, WALL_X + 0.3, 1.05, -2.6); box(room, 'mugBlue', 0.08, 0.1, 0.08, WALL_X + 0.32, 1.05, -2.2);
  // --- 右奥の壁: プリンター・ホワイトボード・時計・給湯
  { // ウォーターサーバー
    const x = WALL_X + 0.55, z = WALL_Z + 0.4;
    box(room, 'cooler', 0.36, 0.95, 0.36, x, 0, z);
    box(room, 'handle', 0.1, 0.06, 0.02, x, 0.62, z + 0.19);
    cyl(room, 'coolerWater', 0.15, 0.42, x, 0.95, z, 12);
  }
  { // 複合機
    const x = -5.5, z = WALL_Z + 0.35;
    box(room, 'cabinet', 0.8, 0.55, 0.55, x, 0, z);
    box(room, 'printer', 0.72, 0.36, 0.5, x, 0.55, z);
    box(room, 'printerDark', 0.5, 0.03, 0.3, x, 0.91, z);
    box(room, 'paper', 0.3, 0.02, 0.2, x - 0.12, 0.6, z + 0.27);
  }
  { // ホワイトボード（付箋のかんばん）
    const xc = -3.2, z = WALL_Z;
    const tex = canvasTexture(256, 128, (g) => {
      g.fillStyle = '#fbfbfb'; g.fillRect(0, 0, 256, 128);
      g.strokeStyle = '#9aa3ad'; g.lineWidth = 1.5;
      for (const x of [86, 172]) { g.beginPath(); g.moveTo(x, 10); g.lineTo(x, 120); g.stroke(); }
      g.fillStyle = '#4a5260'; g.font = 'bold 11px system-ui';
      ['TODO', 'DOING', 'DONE'].forEach((t, i) => g.fillText(t, 10 + i * 86, 18));
      const r = rng(5), notes = ['#ffe680', '#ffb3c7', '#a8e6cf', '#9fd3ff'];
      for (let c = 0; c < 3; c++) for (let k = 0; k < 4 - c; k++) {
        g.fillStyle = notes[Math.floor(r() * 4)];
        const x = 12 + c * 86 + (k % 2) * 36, y = 26 + Math.floor(k / 2) * 34;
        g.fillRect(x, y, 30, 28);
        g.fillStyle = 'rgba(0,0,0,.25)'; g.fillRect(x + 4, y + 8, 20, 2); g.fillRect(x + 4, y + 14, 14, 2);
      }
      g.strokeStyle = '#3d6fd0'; g.lineWidth = 2; g.beginPath(); g.moveTo(100, 104); g.bezierCurveTo(130, 90, 150, 118, 170, 100); g.stroke();
    });
    box(room, 'glassFrame', 2.7, 1.4, 0.05, xc, 0.95, z + 0.03);
    box(room, null, 2.58, 1.28, 0.02, xc, 1.01, z + 0.065, new THREE.MeshLambertMaterial({ map: tex }));
    box(room, 'glassFrame', 2.0, 0.04, 0.12, xc, 0.95, z + 0.1);
    box(room, 'mugRed', 0.14, 0.03, 0.025, xc - 0.5, 0.99, z + 0.12);
  }
  { // 時計
    const x = -2.0, y = 2.85, z = WALL_Z;
    const rim = cyl(room, 'clockRim', 0.27, 0.06, x, y, z + 0.03, 20); rim.rotation.x = Math.PI / 2; rim.position.set(x, y, z + 0.03);
    const face = cyl(room, 'clockFace', 0.23, 0.02, x, y, z + 0.065, 20); face.rotation.x = Math.PI / 2; face.position.set(x, y, z + 0.065);
    const hh = box(room, 'hand', 0.025, 0.13, 0.01, x, y, z + 0.08); hh.position.y = y + 0.05; hh.rotation.z = -0.9;
    const mh = box(room, 'hand', 0.018, 0.19, 0.01, x, y, z + 0.085); mh.position.y = y + 0.08; mh.rotation.z = 0.5;
  }
  { // 給湯（カウンター・コーヒーメーカー・吊り棚）
    const xc = -0.45, z = WALL_Z + 0.32;
    box(room, 'counter', 2.5, 0.86, 0.6, xc, 0, z);
    for (const dx of [-0.62, 0.62]) box(room, 'handle', 0.01, 0.8, 0.01, xc + dx, 0.03, z + 0.305);
    for (const dx of [-0.75, -0.5, 0.5, 0.75]) box(room, 'handle', 0.02, 0.12, 0.02, xc + dx, 0.55, z + 0.31);
    box(room, 'counterTop', 2.58, 0.05, 0.64, xc, 0.86, z);
    box(room, 'machine', 0.32, 0.44, 0.3, xc - 0.8, 0.91, z - 0.05);
    box(room, 'steel', 0.2, 0.02, 0.14, xc - 0.8, 0.91, z + 0.12);
    cyl(room, 'mugWhite', 0.04, 0.09, xc - 0.8, 0.93, z + 0.12, 8);
    cyl(room, 'steel', 0.08, 0.22, xc - 0.3, 0.91, z - 0.05, 10, 0.1);
    for (const [i, c] of ['mugRed', 'mugYellow', 'mugBlue', 'mugWhite'].entries()) cyl(room, c, 0.045, 0.1, xc + 0.15 + i * 0.13, 0.91, z + 0.12, 8);
    succulent(room, xc + 0.95, 0.91, z, 9);
    box(room, 'shelf', 2.0, 0.04, 0.26, xc, 1.62, WALL_Z + 0.13);
    for (let i = 0; i < 5; i++) cyl(room, i % 2 ? 'steel' : 'potWhite', 0.07, 0.18 + (i % 3) * 0.04, xc - 0.8 + i * 0.38, 1.66, WALL_Z + 0.13, 8);
  }
}

// --- デスクの島（モニターは奥向き、間に布の仕切り）
const desks = [];
// ============================================================
// PC の画面（動く。マスター指定 2026-12-08）
//   作業中はコーディング、未読があって手が空いているときは 6 種類（メール・チャット・Web 会議・表計算・スライド・予定と ToDo）。
//   画面ごとに 2D の canvas を 1 枚持ち、席に人が座っているあいだだけ [SCREEN_FPS] で描き直す（コマ送り）。
//   draw の t は、その画面を出してからの秒。i は席（色や中身を席ごとに少し変える）。
//   「アニメーションを削除」では、少し進んだ所（[SCREEN_STILL_T]）で止めて描く
// ============================================================
// 作業中も未読のときも、座るたびに 7 種類からどれか（マスター指定 2026-12-08。以前は作業中はコーディングだけ）
const DESK_SCREENS = ['code', 'mail', 'chat', 'meet', 'sheet', 'slide', 'plan'];
const SCREEN_W = 384, SCREEN_H = 216;
const SCREEN_FPS = 5;          // 画面のコマ送りの速さ（描き直しと転送の重さ・電池のため低め）
const SCREEN_STILL_T = 24;     // 動きを止めるときに描く時点
const SCREEN_HEAD_START = 4;   // 画面を出すとき、頭から何秒進めた所から始めるか
const DESK_BUBBLE_Y = 1.58;    // PC の上の吹き出しの尾の先の高さ（画面の上端の少し上）
const SEAT_ACCENT = ['#4bdac2', '#94cf68', '#ef9c88', '#a6a2ef'];
const AVATAR_COLORS = ['#e0a66b', '#6aa7c8', '#9b8fd6', '#7cbf8e', '#d98b8b', '#c9b26a'];
function screenPen(g) {
  return {
    rect: (x, y, w, h, c) => { if (w <= 0 || h <= 0) return; g.fillStyle = c; g.fillRect(x, y, w, h); },
    round: (x, y, w, h, r, c) => { if (w <= 0 || h <= 0) return; g.fillStyle = c; g.beginPath(); g.roundRect(x, y, w, h, Math.min(r, w / 2, h / 2)); g.fill(); },
    dot: (x, y, r, c) => { g.fillStyle = c; g.beginPath(); g.arc(x, y, r, 0, Math.PI * 2); g.fill(); },
    label: (t, x, y, n, c, mono) => { g.fillStyle = c; g.font = 'bold ' + n + 'px ' + (mono ? 'monospace' : 'sans-serif'); g.fillText(t, x, y); },
    frame: (x, y, w, h, c, lw = 2) => { g.strokeStyle = c; g.lineWidth = lw; g.strokeRect(x, y, w, h); },
  };
}
const blinkOn = (t) => Math.floor(t * 2.4) % 2 === 0;
const clamp01 = (v) => Math.max(0, Math.min(1, v));
const ease = (v) => { v = clamp01(v); return v * v * (3 - 2 * v); };

// --- コーディング: エディターで 1 文字ずつ書き進め（カーソルが点滅）、右はビルドが進んで通る
const CODE_CPS = 16, CODE_CHAR_PX = 5.2, CODE_ROWS = 9;
const codePrograms = [];
function codeProgram(i) {
  if (codePrograms[i]) return codePrograms[i];
  const r = rng(i * 977 + 13), lines = [], palette = ['#ffb9a0', SEAT_ACCENT[i], '#adcbdb', '#c9a0ff', '#7fd1ff'];
  let indent = 0, at = 0;
  for (let k = 0; k < 26; k++) {
    if (k > 0 && r() < 0.14) { lines.push({ indent: 0, tokens: [], start: at, end: at + 0.6 }); at += 0.6; continue; }   // 空行
    if (r() < 0.25 && indent < 3) indent++; else if (r() < 0.3 && indent > 0) indent--;
    const tokens = []; let chars = 0;
    for (let n = 1 + Math.floor(r() * 4); n > 0; n--) { const w = 3 + Math.floor(r() * 9); tokens.push({ w, c: palette[Math.floor(r() * palette.length)] }); chars += w + 1; }
    const dur = chars / CODE_CPS + 0.35;   // 行の終わりで少し考える
    lines.push({ indent, tokens, start: at, end: at + dur, chars }); at += dur;
  }
  return (codePrograms[i] = { lines, total: at + 3 });   // 書き終えて 3 秒眺めてから、次のファイルへ
}
function drawCode(g, i, right, t) {
  const { rect, label, round, dot } = screenPen(g), acc = SEAT_ACCENT[i];
  if (!right) {
    const prog = codeProgram(i), cycle = Math.floor(t / prog.total), tt = t - cycle * prog.total;
    const files = [['studio.ts', 'notes.md', 'review.ts', 'scene.ts'], ['api.ts', 'store.kt', 'office.js', 'build.gradle'], ['main.py', 'app.tsx', 'theme.kt', 'cli.rs']];
    rect(0, 0, SCREEN_W, SCREEN_H, '#15253b'); rect(0, 0, SCREEN_W, 31, '#304962');
    label(files[cycle % files.length][i], 14, 22, 18, '#fff3dc', true); rect(0, 31, 44, 185, '#223448');
    let cur = prog.lines.findIndex((l) => tt < l.end); if (cur < 0) cur = prog.lines.length - 1;
    const first = Math.max(0, cur - (CODE_ROWS - 1));
    for (let row = 0; row < CODE_ROWS; row++) {
      const k = first + row; if (k > cur) break;
      const l = prog.lines[k], y = 44 + row * 19;
      rect(12, y, 8 + (k + 1).toString().length * 5, 5, k === cur ? '#b8cfd6' : '#5f7a86');
      let x = 56 + l.indent * 16;
      // 書いている行は、書けた文字の分だけ描く
      let budget = k < cur || tt >= l.end ? Infinity : Math.max(0, (tt - l.start) * CODE_CPS);
      for (const tok of l.tokens) {
        const w = Math.min(tok.w, budget); if (w <= 0) break;
        rect(x, y, w * CODE_CHAR_PX, 6, tok.c); x += (tok.w + 1) * CODE_CHAR_PX; budget -= tok.w + 1;
        if (budget <= 0) { x -= (tok.w + 1 - w) * CODE_CHAR_PX; break; }
      }
      if (k === cur && blinkOn(t)) rect(Math.min(x, 372), y - 3, 3, 12, '#fff3dc');
    }
  } else {
    const cyc = 14, ph = t % cyc, run = clamp01(ph / 10), done = ph >= 10;
    rect(0, 0, SCREEN_W, SCREEN_H, '#f4e9ce'); rect(0, 0, SCREEN_W, 33, '#28625f'); label('PROJECT / 0' + (i + 1), 14, 23, 18, '#ffffff');
    label(done ? 'PASS' : ['BUILD', 'INDEX', 'CHECK', 'SYNC'][i], 16, 60, 21, done ? '#2f7d4f' : '#293f4f');
    round(16, 68, 206, 8, 4, '#d6dfd0'); round(16, 68, 206 * run, 8, 4, done ? '#2f9e5f' : '#3b867b');
    rect(16, 86, 206, 112, '#d6dfd0');
    for (let k = 0; k < 10; k++) {
      const h = (16 + (k * 19 + i * 13) % 73) * (0.85 + 0.15 * Math.sin(t * 1.7 + k));
      rect(24 + k * 19, 190 - h, 13, h, k > 6 ? '#d38446' : '#3b867b');
    }
    for (let k = 0; k < 3; k++) {
      const ok = run >= (k + 1) / 3, y = 92 + k * 34;
      if (ok) rect(240, y, 16, 16, '#59978a');
      else { rect(240, y, 16, 16, '#c9c2ae'); if (blinkOn(t + k * 0.2) && run > k / 3) dot(248, y + 8, 4, '#d89156'); }
      rect(265, y + 5, 76 - k * 11, 7, ok ? '#6c7d78' : '#a9b2ad');
    }
  }
}

// --- メール: 新しいメールが届いて上に入り、開いて読む。右は文書を書き進める
function drawMail(g, i, right, t) {
  const { rect, round, dot, label } = screenPen(g), acc = SEAT_ACCENT[i];
  if (!right) {
    const cyc = 10, n = Math.floor(t / cyc), ph = t - n * cyc, slide = ease(ph / 0.6), opened = ph > 2.2;
    rect(0, 0, SCREEN_W, SCREEN_H, '#f6f7f9'); rect(0, 0, SCREEN_W, 31, '#2f5d8a'); label('INBOX', 14, 22, 17, '#ffffff'); round(318, 9, 52, 13, 6, '#4f7eaa');
    rect(0, 31, 150, 185, '#e9edf2');
    g.save(); g.beginPath(); g.rect(0, 31, 150, 185); g.clip();
    for (let k = 0; k < 7; k++) {
      const y = 37 + (k - 1 + slide) * 30, id = n - k, r = rng(id * 31 + i * 7 + 1000);
      if ((k === 0 && opened) || (k === 1 && !opened)) rect(0, y - 3, 150, 30, '#d3deea');
      dot(15, y + 12, 8, AVATAR_COLORS[Math.floor(r() * AVATAR_COLORS.length)]);
      rect(30, y + 4, 44 + r() * 50, 6, '#4a5563'); rect(30, y + 15, 70 + r() * 40, 4, '#9aa5b1');
      if (k === 0 && !opened) dot(141, y + 8, 4, acc);
    }
    g.restore();
    // 読んでいるメール（開くと 1 行ずつ現れる）
    const lines = opened ? Math.floor((ph - 2.2) * 4) : 7, r = rng((opened ? n : n - 1) * 31 + i * 7 + 1000);
    rect(164, 44, 100 + r() * 60, 10, '#2c3440'); rect(164, 62, 92, 5, '#8d97a3'); rect(164, 76, 206, 1, '#d5dae0');
    for (let k = 0; k < Math.min(7, lines); k++) rect(164, 88 + k * 14, k === 6 ? 96 : 160 + r() * 46, 5, '#7b8794');
    round(164, 190, 64, 16, 4, opened && ph > 7 ? acc : '#c7ced6');
  } else {
    const perLine = 2.6, lines = 9, page = perLine * lines + 3, n = Math.floor(t / page), tt = t - n * page;
    rect(0, 0, SCREEN_W, SCREEN_H, '#d8dce2'); rect(0, 0, SCREEN_W, 24, '#eef0f3'); for (let k = 0; k < 6; k++) rect(12 + k * 22, 8, 14, 8, '#b4bcc6');
    rect(72, 32, 240, 184, '#ffffff'); const r = rng(n * 17 + i * 5 + 300); rect(96, 50, 110 + r() * 70, 10, '#2c3440');
    let cx = 96, cy = 74;
    for (let k = 0; k < lines; k++) {
      const y = 74 + k * 14, full = k === 8 ? 70 : 150 + r() * 42; if (k === 4) continue;   // 段落の区切り
      const w = full * clamp01((tt - k * perLine) / (perLine - 0.4)); if (w <= 0) break;
      rect(96, y, w, 5, '#8d97a3'); cx = 96 + w; cy = y;
    }
    if (blinkOn(t)) rect(cx + 2, cy - 4, 3, 12, acc);
  }
}

// --- チャット: 新しい発言が下から入ってきて流れる。右は DM のやり取り（相手は入力中の点のあとに返事）
function drawChat(g, i, right, t) {
  const { rect, round, dot, label } = screenPen(g);
  if (!right) {
    const cyc = 3.2, n = Math.floor(t / cyc), ph = t - n * cyc, rise = (1 - ease(ph / 0.45)) * 36;
    rect(0, 0, SCREEN_W, SCREEN_H, '#ffffff'); rect(0, 0, 100, 216, '#3f1d4a'); label('TEAM', 10, 22, 15, '#ffffff');
    for (let r = 0; r < 8; r++) {
      const y = 38 + r * 21;
      if (r === 1) round(4, y - 6, 92, 19, 4, '#6b3a7d');
      rect(12, y, 6, 7, '#a58fb0'); rect(24, y + 1, 34 + (r * 13 + i * 7) % 34, 6, r === 1 || r === 3 ? '#ffffff' : '#bfa9c9');
      if (r === 3 && blinkOn(t * 0.5)) round(78, y - 2, 14, 11, 5, '#e01e5a');
    }
    rect(100, 0, 284, 28, '#f8f8f8'); label('# general', 110, 19, 14, '#1d1c1d'); rect(100, 28, 284, 1, '#e2e2e2');
    g.save(); g.beginPath(); g.rect(100, 29, 284, 152); g.clip();
    for (let m = 0; m < 5; m++) {
      const id = n - m, r = rng(id * 13 + i * 3 + 50), y = 146 - m * 36 + rise;
      round(110, y, 22, 22, 5, AVATAR_COLORS[Math.floor(r() * AVATAR_COLORS.length)]);
      const nw = 30 + r() * 30; rect(140, y + 2, nw, 6, '#1d1c1d'); rect(146 + nw, y + 3, 22, 4, '#b4b4b4');
      rect(140, y + 13, 120 + r() * 110, 5, '#616061'); if (r() < 0.5) rect(140, y + 22, 60 + r() * 90, 5, '#616061');
    }
    g.restore();
    round(110, 186, 264, 22, 6, '#ffffff'); g.strokeStyle = '#c9c9c9'; g.lineWidth = 2; g.strokeRect(110, 186, 264, 22);
    const typing = 200 * clamp01((ph - 0.8) / 2); rect(120, 194, typing, 5, '#8a8a8a'); if (blinkOn(t)) rect(122 + typing, 191, 2, 11, '#1d1c1d');
  } else {
    const cyc = 2.6, n = Math.floor(t / cyc), ph = t - n * cyc, grow = ease(ph / 0.35);
    rect(0, 0, SCREEN_W, SCREEN_H, '#f4f1f7'); rect(0, 0, SCREEN_W, 28, '#4a154b'); label('DM', 14, 19, 14, '#ffffff'); dot(50, 14, 4, '#2bac76');
    for (let k = 0; k < 5; k++) {
      const id = n - k, mine = id % 2 === 0, r = rng(id * 7 + i * 11 + 90), w = 110 + r() * 110;
      const y = 166 - k * 32 + (1 - grow) * 32, s = k === 0 ? grow : 1;
      const x = mine ? 370 - w * s : 14;
      round(x, y + (1 - s) * 12, w * s, 24 * s, 10, mine ? '#8e6bb0' : '#ffffff');
      if (s > 0.8) rect(x + 12, y + 9, w - 24 - r() * 30, 5, mine ? '#efe6f7' : '#8a8a8a');
    }
    // 次が相手の返事なら、少し前から入力中の点を跳ねさせる
    if ((n + 1) % 2 === 1 && ph > cyc - 1.4) for (let k = 0; k < 3; k++) dot(26 + k * 11, 204 - Math.max(0, Math.sin(t * 9 - k * 0.9)) * 4, 3.5, '#9a8aa8');
  }
}

// --- Web 会議: 話している人が替わり（枠が光り、口と声の帯が動く）、右は共有画面のグラフが順に伸びる
function drawMeet(g, i, right, t) {
  const { rect, round, dot } = screenPen(g);
  const people = [['#f1c9a5', '#3b2a20', '#4f81bd'], ['#e0b08c', '#1f1f1f', '#c0504d'], ['#f6d7bd', '#a0622d', '#9bbb59'], ['#c98e66', '#2b2b2b', '#8064a2']];
  const speaker = Math.floor(t / 4 + i) % 4, talk = 0.35 + 0.65 * Math.abs(Math.sin(t * 11)) * Math.abs(Math.sin(t * 3.3));
  const face = (x, y, s, who, speaking) => {
    const [skin, hair, top] = people[who];
    round(x - s * 1.1, y + s * 0.9, s * 2.2, s * 1.4, s * 0.6, top);
    dot(x, y, s * 0.75, skin); g.fillStyle = hair; g.beginPath(); g.arc(x, y - s * 0.1, s * 0.78, Math.PI, 0); g.fill();
    const mh = speaking ? Math.max(1, s * 0.22 * talk) : 1;
    rect(x - s * 0.18, y + s * 0.38 - mh / 2, s * 0.36, mh, '#7a3b33');
  };
  rect(0, 0, SCREEN_W, SCREEN_H, '#202124');
  if (!right) {
    const tiles = ['#3c4a5a', '#4a3c52', '#3a5045', '#55483a'];
    for (let k = 0; k < 4; k++) {
      const x = 8 + (k % 2) * 188, y = 6 + Math.floor(k / 2) * 90, who = (k + i) % 4, on = who === speaker;
      round(x, y, 180, 84, 8, tiles[k]);
      g.save(); g.beginPath(); g.roundRect(x, y, 180, 84, 8); g.clip(); face(x + 90, y + 38, 18, who, on); g.restore();
      round(x + 8, y + 68, 46, 10, 4, 'rgba(0,0,0,.45)');
      if (on) {
        g.strokeStyle = '#8ab4f8'; g.lineWidth = 3; g.beginPath(); g.roundRect(x + 1.5, y + 1.5, 177, 81, 7); g.stroke();
        for (let b = 0; b < 3; b++) round(x + 160 + b * 5, y + 14 - (3 + 7 * Math.abs(Math.sin(t * 13 + b * 1.7))) / 2, 3, 3 + 7 * Math.abs(Math.sin(t * 13 + b * 1.7)), 1.5, '#8ab4f8');
      }
    }
    for (let k = 0; k < 4; k++) dot(150 + k * 26, 199, 9, '#3c4043');
    round(256, 190, 34, 18, 9, '#ea4335');
  } else {
    const cyc = 9, ph = t % cyc;
    round(12, 10, 360, 160, 6, '#ffffff'); rect(12, 10, 360, 26, '#3c4043'); rect(24, 20, 90, 7, '#e8eaed');
    let px = 0, py = 0;
    for (let k = 0; k < 6; k++) {
      const full = 20 + (k * 23 + i * 11) % 80, h = full * ease((ph - k * 0.7) / 0.7);
      rect(36 + k * 28, 156 - h, 18, h, k === 4 ? '#fbbc04' : '#4285f4');
      if (h > 0) { px = 45 + k * 28; py = 150 - h; }
    }
    for (let r = 0; r < 4; r++) rect(230, 56 + r * 22, (110 - (r * 17) % 40) * ease((ph - 4.5 - r * 0.6) / 0.6), 6, '#9aa0a6');
    if (px) dot(px + 8, py - 6, 4, '#ea4335');   // 指し示す点
    for (let k = 0; k < 4; k++) {
      const who = (k + i + 2) % 4;
      round(12 + k * 92, 178, 84, 32, 5, '#3c4043');
      g.save(); g.beginPath(); g.rect(12 + k * 92, 178, 84, 32); g.clip(); face(54 + k * 92, 192, 8, who, who === speaker); g.restore();
      if (who === speaker) { g.strokeStyle = '#8ab4f8'; g.lineWidth = 2; g.strokeRect(13 + k * 92, 179, 82, 30); }
    }
  }
}

// --- 表計算: 選んだマスに数を打って次のマスへ。右は折れ線を 1 点ずつ引き、数字が更新される
function drawSheet(g, i, right, t) {
  const { rect, round, label, frame } = screenPen(g);
  if (!right) {
    const step = 0.75, cells = 54, s = Math.floor(t / step), cycle = Math.floor(s / cells), at = s % cells, ph = (t / step) % 1;
    const col = 1 + at % 6, row = 1 + Math.floor(at / 6);
    rect(0, 0, SCREEN_W, SCREEN_H, '#ffffff'); rect(0, 0, SCREEN_W, 24, '#1e7145'); label('SHEET', 12, 17, 13, '#ffffff');
    rect(0, 24, SCREEN_W, 14, '#f1f3f4'); rect(8, 28, 26, 6, '#80868b'); rect(42, 28, 120 * clamp01(ph * 1.6), 6, '#5f6368');
    rect(0, 38, SCREEN_W, 14, '#e8eaed'); rect(0, 38, 22, 178, '#e8eaed');
    for (let c = 0; c < 7; c++) rect(22 + c * 52, 38, 1, 178, '#dadce0');
    for (let r = 0; r < 11; r++) rect(0, 52 + r * 15, SCREEN_W, 1, '#dadce0');
    for (let r = 0; r < 10; r++) for (let c = 0; c < 7; c++) {
      const y = 52 + r * 15, x = 22 + c * 52;
      if (r === 0) { rect(x + 6, y + 5, 30, 5, '#202124'); continue; }
      if (c === 0) { rect(x + 6, y + 5, 22 + (r * 7) % 18, 5, '#5f6368'); continue; }
      const idx = (r - 1) * 6 + (c - 1), filled = idx < at, typingHere = idx === at;
      const w = 14 + (r * c * 7 + i + cycle * 5) % 22;
      if ((r + c + i + cycle) % 5 === 0 && filled) rect(x + 1, y + 1, 51, 14, '#ceead6');
      if (filled) rect(x + 42 - w, y + 5, w, 5, '#5f6368');
      else if (typingHere) rect(x + 6, y + 5, w * clamp01(ph * 1.6), 5, '#202124');
    }
    frame(22 + col * 52, 52 + row * 15, 52, 15, '#1e8e3e', 2.5);
  } else {
    const cyc = 12, n = Math.floor(t / cyc), ph = t - n * cyc;
    rect(0, 0, SCREEN_W, SCREEN_H, '#f8faf9'); rect(0, 0, SCREEN_W, 26, '#e6f4ea'); label('REPORT', 12, 18, 14, '#137333');
    for (let k = 0; k < 3; k++) {
      const wob = 64 - k * 9 + Math.round(Math.sin(Math.floor(t * 1.5) * 1.7 + k) * 6);
      round(12 + k * 122, 34, 114, 40, 6, '#ffffff'); rect(22 + k * 122, 44, 40, 5, '#80868b'); rect(22 + k * 122, 56, wob, 9, k === 1 ? '#d93025' : '#188038');
    }
    round(12, 82, 220, 124, 6, '#ffffff');
    const pts = []; for (let k = 0; k < 9; k++) pts.push([24 + k * 25, 186 - ((k * 37 + i * 19 + n * 23) % 70 + k * 5)]);
    const drawn = ph / 0.9;   // 0.9 秒で 1 区間
    g.strokeStyle = '#1e8e3e'; g.lineWidth = 3; g.beginPath(); g.moveTo(pts[0][0], pts[0][1]);
    for (let k = 1; k < pts.length; k++) {
      const f = clamp01(drawn - (k - 1)); if (f <= 0) break;
      g.lineTo(pts[k - 1][0] + (pts[k][0] - pts[k - 1][0]) * f, pts[k - 1][1] + (pts[k][1] - pts[k - 1][1]) * f);
    }
    g.stroke();
    round(240, 82, 132, 124, 6, '#ffffff');
    for (let k = 0; k < 5; k++) { const w = (30 + (k * 29 + i * 13 + n * 7) % 80) * ease(ph / 1.5 - k * 0.15); rect(252, 98 + k * 21, w, 11, k === 0 ? '#34a853' : '#a8dab5'); }
  }
}

// --- スライド: タイトルを打ち、箇条書きを 1 行ずつ足し、絵を置いて次のスライドへ。右はメモを書き、円グラフが回る
function drawSlide(g, i, right, t) {
  const { rect, round, dot, label, frame } = screenPen(g);
  const brands = ['#e8743b', '#d9534f', '#e0a33b', '#c8643b'];
  const cyc = 12, n = Math.floor(t / cyc), ph = t - n * cyc, brand = brands[(i + n) % 4];
  if (!right) {
    rect(0, 0, SCREEN_W, SCREEN_H, '#e9e6e2'); rect(0, 0, SCREEN_W, 22, '#c55a2b'); label('SLIDES', 10, 16, 12, '#ffffff');
    const sel = n % 4;
    for (let k = 0; k < 4; k++) {
      const y = 30 + k * 46; rect(8, y, 60, 36, '#ffffff'); rect(8, y, 60, 9, brands[(i + n - sel + k) % 4]); rect(13, y + 15, 34, 4, '#b9b2aa'); rect(13, y + 23, 26, 4, '#d4cec7');
      if (k === sel) frame(7, y - 1, 62, 38, brand, 2.5);
    }
    rect(80, 30, 294, 176, '#ffffff'); rect(80, 30, 294, 44, brand);
    const title = 150 * clamp01(ph / 1.6); rect(96, 44, title, 14, '#ffffff'); if (ph < 1.8 && blinkOn(t)) rect(98 + title, 42, 3, 18, '#ffffff');
    for (let r = 0; r < 4; r++) {
      const f = clamp01((ph - 2 - r * 1.4) / 1.1); if (f <= 0) break;
      dot(102, 96 + r * 24, 4, brand); rect(112, 93 + r * 24, (100 - (r * 19) % 40) * f, 6, '#6d6862');
    }
    const pic = ease((ph - 8) / 0.8);
    if (pic > 0) {
      g.globalAlpha = pic;
      rect(252, 86, 108, 104, '#f6d8c2'); g.fillStyle = '#e08a57'; g.beginPath(); g.moveTo(258, 184); g.lineTo(296, 122); g.lineTo(326, 160); g.lineTo(340, 144); g.lineTo(356, 184); g.fill(); dot(336, 108, 9, '#fff3c4');
      g.globalAlpha = 1;
    } else { g.setLineDash([5, 4]); frame(252, 86, 108, 104, '#d4cec7', 1.5); g.setLineDash([]); }
  } else {
    rect(0, 0, SCREEN_W, SCREEN_H, '#fdf7f2'); rect(0, 0, SCREEN_W, 24, '#3a3330'); label('NOTES', 12, 17, 13, '#ffffff');
    round(300, 6, 72, 12, 6, '#5a514c'); round(300, 6, 72 * ((t % 60) / 60), 12, 6, brand);   // 発表の時間
    rect(14, 34, 176, 100, '#ffffff'); rect(14, 34, 176, 18, brand);
    const sweep = Math.PI * 2 * (0.35 + 0.1 * i) * ease(ph / 2.5), a0 = -Math.PI / 2;
    g.fillStyle = '#f2c4a6'; g.beginPath(); g.arc(70, 96, 32, 0, Math.PI * 2); g.fill();
    g.fillStyle = brand; g.beginPath(); g.moveTo(70, 96); g.arc(70, 96, 32, a0, a0 + sweep); g.fill();
    for (let r = 0; r < 3; r++) rect(118, 72 + r * 16, 58 - r * 10, 6, '#b9b2aa');
    const r2 = rng(n * 19 + i);
    let cx = 206, cy = 38;
    for (let r = 0; r < 7; r++) {
      const w = (100 + r2() * 50) * clamp01((ph - r * 1.5) / 1.3); if (w <= 0) break;
      rect(206, 38 + r * 16, w, 5, '#7b746d'); cx = 206 + w; cy = 38 + r * 16;
    }
    if (blinkOn(t)) rect(cx + 2, cy - 4, 2, 12, brand);
    for (let k = 0; k < 4; k++) { rect(14 + k * 92, 148, 84, 50, '#ffffff'); rect(14 + k * 92, 148, 84, 10, k === n % 4 ? brand : '#d8d0c8'); }
  }
}

// --- 予定と ToDo: 新しい予定の枠を引き伸ばして置き、今の時刻の線が下りる。右は ToDo を 1 つずつ済ませる
function drawPlan(g, i, right, t) {
  const { rect, round, label } = screenPen(g);
  const ev = ['#f48fb1', '#ffd54f', '#81d4fa', '#a5d6a7', '#ce93d8'];
  if (!right) {
    const cyc = 8, n = Math.floor(t / cyc), ph = t - n * cyc;
    rect(0, 0, SCREEN_W, SCREEN_H, '#ffffff'); rect(0, 0, SCREEN_W, 26, '#c2185b'); label('WEEK', 12, 18, 14, '#ffffff');
    rect(0, 26, SCREEN_W, 20, '#fce4ec');
    for (let d = 0; d < 7; d++) { rect(30 + d * 50, 26, 1, 190, '#eceff1'); rect(40 + d * 50, 33, 24, 6, d === 2 ? '#c2185b' : '#90a4ae'); }
    for (let h = 0; h < 8; h++) { rect(30, 46 + h * 21, 354, 1, '#eceff1'); rect(6, 48 + h * 21, 16, 5, '#b0bec5'); }
    for (let k = 0; k < 9; k++) {
      const d = (k * 3 + i) % 7, h = (k * 5 + i * 2) % 6, len = 1 + (k % 3);
      round(32 + d * 50, 48 + h * 21, 46, len * 21 - 3, 4, ev[k % ev.length]); rect(37 + d * 50, 53 + h * 21, 26, 4, 'rgba(0,0,0,.35)');
    }
    // 引き伸ばして置く予定（空いている所を選ぶ。置き終えたら名前が入る）
    const r = rng(n * 41 + i), d = Math.floor(r() * 7), h = 2 + Math.floor(r() * 4), len = 1 + Math.floor(r() * 2);
    const grow = ease((ph - 0.5) / 1.5);
    if (grow > 0) {
      round(33 + d * 50, 49 + h * 21, 44, Math.max(4, (len * 21 - 5) * grow), 4, '#7986cb');
      if (ph > 2.3) rect(38 + d * 50, 54 + h * 21, 26 * clamp01((ph - 2.3) / 0.8), 4, '#ffffff');
    }
    const now = 46 + ((t * 2.5 + i * 40) % 168);
    rect(30, now, 354, 2, '#e53935'); g.fillStyle = '#e53935'; g.beginPath(); g.arc(30, now + 1, 4, 0, Math.PI * 2); g.fill();
  } else {
    const per = 2.4, items = 7, cyc = per * items + 3, n = Math.floor(t / cyc), ph = t - n * cyc;
    rect(0, 0, SCREEN_W, SCREEN_H, '#fff8e1'); rect(0, 0, SCREEN_W, 26, '#f9a825'); label('TODO', 12, 18, 14, '#3e2723');
    const r = rng(n * 23 + i * 3);
    let doneCount = 0;
    for (let k = 0; k < items; k++) {
      const y = 36 + k * 22, f = clamp01((ph - (k + 1) * per) / 0.4), done = f > 0;
      if (done) doneCount += f;
      round(16, y, 14, 14, 3, done ? '#f9a825' : '#ffffff'); g.strokeStyle = '#c49000'; g.lineWidth = 1.5; g.strokeRect(16, y, 14, 14);
      if (done) { g.strokeStyle = '#ffffff'; g.lineWidth = 2.5; g.beginPath(); g.moveTo(19, y + 7); g.lineTo(22, y + 11); g.lineTo(28, y + 3); g.stroke(); }
      const w = 150 + r() * 120; rect(40, y + 5, w, 5, done ? '#c8b98a' : '#5d4037');
      if (done) rect(38, y + 7, (w + 4) * f, 1.5, '#8d6e63');
    }
    round(16, 196, 352, 10, 5, '#ffe082'); round(16, 196, 352 * doneCount / items, 10, 5, '#f9a825');
  }
}

const SCREEN_DRAW = { code: drawCode, mail: drawMail, chat: drawChat, meet: drawMeet, sheet: drawSheet, slide: drawSlide, plan: drawPlan };
// 画面 1 枚分の canvas とテクスチャ
function makeScreenCanvas() {
  const c = document.createElement('canvas'); c.width = SCREEN_W; c.height = SCREEN_H;
  const tex = new THREE.CanvasTexture(c); tex.colorSpace = THREE.SRGBColorSpace; tex.anisotropy = 4;
  return { c, g: c.getContext('2d'), tex };
}
function paintScreen(s, mode, i, right, t) {
  s.g.save(); SCREEN_DRAW[mode](s.g, i, right, t); s.g.restore(); s.tex.needsUpdate = true;
}

/** デスクの島。机は人数分。 */
function placeDesks() {
  for (let i = 0; i < plan.count; i++) {
    const [x, z] = plan.desks[i];   // 仮眠室の横（マスター指定 2026-11-28: 右上の空きへ寄せ、横並びに近づける）
    const g = new THREE.Group(); g.position.set(x, 0, z); room.add(g);
    box(g, 'deskTop', 1.6, 0.05, 0.8, 0, 0.72, 0);
    for (const s of [-1, 1]) box(g, 'deskLeg', 0.05, 0.72, 0.7, s * 0.74, 0, 0);
    box(g, 'deskLeg', 1.4, 0.3, 0.03, 0, 0.4, -0.36);
    box(g, 'partition', 1.6, 0.42, 0.05, 0, 0.77, -0.43);
    box(g, 'partitionTop', 1.62, 0.03, 0.07, 0, 1.19, -0.43);
    // モニター
    const screens=[], canvases=[makeScreenCanvas(),makeScreenCanvas()];   // 画面は席ごとに左右 1 枚ずつ（描き直して動かす）
    for(const side of [-1,1]){
      const arm=new THREE.Group();g.add(arm);arm.position.set(side*.405,0,-.245);arm.rotation.y=-side*.15;
      box(arm,'monitor',.22,.025,.16,0,.77,0);box(arm,'steel',.054,.29,.055,0,.79,0);
      box(arm,'monitor',.78,.46,.045,0,1.025,0);
      const scr=new THREE.Mesh(new THREE.PlaneGeometry(.739,.414),new THREE.MeshBasicMaterial({map:canvases[side>0?1:0].tex}));
      arm.updateWorldMatrix(true,false);scr.position.set(0,1.255,.025).applyMatrix4(arm.matrixWorld);scr.rotation.y=arm.rotation.y;world.add(scr);screens.push(scr);
    }
    box(g, 'keyboard', 0.46, 0.022, 0.15, 0, 0.77, 0.06);
    box(g, 'keyboard', 0.06, 0.025, 0.1, 0.34, 0.77, 0.08);
    // 机の上の小物（席ごとに少しずつ違う）
    const mugs = ['mugRed', 'mugWhite', 'mugYellow', 'mugBlue'];
    cyl(g, mugs[i], 0.045, 0.1, -0.6, 0.77, 0.12, 8);
    box(g, 'paper', 0.24, 0.02 + (i % 2) * 0.03, 0.3, 0.55, 0.77, -0.12);
    if (i % 2 === 0) succulent(g, -0.62, 0.77, -0.22, 20 + i);
    else { box(g, 'book2', 0.22, 0.04, 0.28, -0.55, 0.77, -0.15); box(g, 'book4', 0.2, 0.04, 0.26, -0.55, 0.81, -0.15); }
    box(g,'shelf',1.61,.035,.81,0,.69,0);
    for(let r=0;r<3;r++)for(let k=0;k<10;k++)box(g,'handle',.032,.008,.027,-.197+k*.043,.792,.016+r*.042);
    for(let k=0;k<3;k++)box(g,['book4','paper','book2'][(i+k)%3],.16,.145,.012,-.54+k*.2,.94+(k%2)*.055,-.396);
    box(g,'deskLeg',.48,.025,.34,.51,.51,.08);box(g,'shelf',.46,.17,.32,.51,.535,.08);box(g,'handle',.14,.022,.014,.51,.624,.249);
    // 椅子
    cyl(g, 'chairBase', 0.26, 0.04, 0, 0.02, 0.72, 10);
    cyl(g, 'chairBase', 0.035, 0.36, 0, 0.06, 0.72, 8);
    box(g, 'chair', 0.5, 0.08, 0.48, 0, 0.42, 0.72);
    box(g, 'chair', 0.48, 0.55, 0.07, 0, 0.55, 0.98);
    // 画面と照り返し（状態で変わるので、まとめる対象の外に置く）

    // 届く範囲は自分の机だけ（1.6）。以前の 2.6 だと、奥の机の明かりが手前の机のキーボード（約 2.67 先）にちょうど届くか届かないかの境で、
    // 端末の GPU では計算の粗さから明るい・暗いが入れ替わってチカチカした（マスター指摘 2026-12-08: 夜、奥だけ座ると手前のキーボードがチラつく）
    const glow = new THREE.PointLight('#9cc8ff', 0, 1.6, 2); glow.position.set(x, 1.05, z + 0.1); glow.userData.on = 2.2; world.add(glow);
    desks.push({ screens, canvases, mode: 'code', shown: null, since: 0, paintedAt: -Infinity, top: new THREE.Vector3(x, DESK_BUBBLE_Y, z - 0.3), bubble: null, bubbleState: null, glow, seat: new THREE.Vector3(x, 0.07, z + 0.72), stand: new THREE.Vector3(x, 0, z + 1.4), on: false });
  }
}

// --- 仮眠室（ガラスの仕切り。真ん中が通路）
const beds = [];
const glassMat = new THREE.MeshLambertMaterial({ color: '#cfe3ee', transparent: true, opacity: 0.18, depthWrite: false });
function partitionSegment(x0, x1, z0, z1) {
  const alongX = Math.abs(x1 - x0) > Math.abs(z1 - z0), len = alongX ? x1 - x0 : z1 - z0;
  const cx = (x0 + x1) / 2, cz = (z0 + z1) / 2, w = alongX ? len : 0.08, d = alongX ? 0.08 : len;
  box(room, 'trim', w, 0.9, d, cx, 0, cz);
  const glass = box(room, null, alongX ? len : 0.03, 1.3, alongX ? 0.03 : len, cx, 0.9, cz, glassMat); glass.castShadow = false;
  box(room, 'glassFrame', alongX ? len : 0.06, 0.06, alongX ? 0.06 : len, cx, 2.2, cz);
  const n = Math.max(1, Math.round(len / 1.5));
  for (let k = 0; k <= n; k++) {
    const t = k / n, px = alongX ? x0 + len * t : cx, pz = alongX ? cz : z0 + len * t;
    box(room, 'glassFrame', 0.05, 1.3, 0.05, px, 0.9, pz);
  }
}
/** 仮眠室。ベッドは人数分。 */
function placeNapRoom() {
  partitionSegment(NAP_X0, NAP_X0, WALL_Z, plan.napZ1);
  partitionSegment(DOOR.x + 0.55, 7.6, plan.napZ1, plan.napZ1);
  partitionSegment(NAP_X0, DOOR.x - 0.55, plan.napZ1, plan.napZ1);
  box(room, 'glassFrame', 1.1, 0.06, 0.06, DOOR.x, 2.2, plan.napZ1);

  for (let i = 0; i < plan.count; i++) {
    const [x, z] = plan.beds[i];
    const g = new THREE.Group(); g.position.set(x, 0, z); room.add(g);
    box(g, 'bedFrame', 1.05, 0.3, 2.1, 0, 0, 0);
    box(g, 'bedFrame', 1.05, 0.62, 0.1, 0, 0, -1.05);
    box(g, 'mattress', 0.95, 0.16, 1.98, 0, 0.3, 0);
    box(g, 'pillow', 0.62, 0.1, 0.32, 0, 0.46, -0.76);
    for(const dx of [-.36,-.24,-.12,0,.12,.24,.36])box(g,'shelf',.073,.48,.05,dx,.19,-.982);
    // サイドテーブルとランプ（外側）
    const sx = i % 2 === 0 ? -0.85 : 0.85;
    box(g, 'nightstand', 0.45, 0.5, 0.42, sx, 0, -0.8);
    box(g, 'handle', 0.14, 0.02, 0.01, sx, 0.32, -0.585);
    cyl(g, 'lampBase', 0.06, 0.2, sx, 0.5, -0.85, 8);
    cyl(g, 'lampShade', 0.1, 0.14, sx, 0.68, -0.85, 10, 0.14);
    // 毛布（寝ていると膨らむので、まとめる対象の外）
    const blanket = new THREE.Mesh(GEO.box, mat('blanket'));
    blanket.castShadow = blanket.receiveShadow = true; blanket.scale.set(0.98, 0.06, 1.3); blanket.position.set(x, 0.49, z + 0.32); world.add(blanket);
    beds.push({ blanket, lie: new THREE.Vector3(x, 0.6, z + 0.3), stand: new THREE.Vector3(AISLE.napX, 0, z + 0.2), used: false });
  }
  // Oak acoustic wall with a pixel-landscape triptych.
  for(let j=0;j<57;j++)box(room,'shelf',.070,2.72,.065,1.45+j*.10,0,WALL_Z+.06);
  const ridge=canvasTexture(576,144,(g,w,h)=>{
   g.fillStyle='#ecd1a1';g.fillRect(0,0,w,h);g.fillStyle='#e89c68';g.fillRect(400,16,34,34);g.fillRect(394,22,46,22);
   for(const [base,amp,phase,color] of [[63,22,1,'#91aa9c'],[80,25,3,'#678b89'],[99,21,.5,'#436f75'],[121,14,5,'#305859']]){g.fillStyle=color;for(let x=0;x<w;x+=4){let y=4*Math.round((base+amp*Math.sin(x*.013+phase)+amp*.44*Math.sin(x*.038+phase))/4);g.fillRect(x,y,4,h-y);}}
   for(let i=0;i<24;i++){let x=i*73%w,y=104+i*7%24;g.fillStyle='#264e51';for(let k=0;k<4;k++)g.fillRect(x-k*2,y+k*3,k*4+2,4);}
  });
  box(room,'artFrame',4.75,1.18,.09,4.25,1.27,WALL_Z+.13);
  box(room,null,4.60,1.04,.025,4.25,1.34,WALL_Z+.194,new THREE.MeshLambertMaterial({map:ridge}));
  snakePlant(7.0, -1.15 + plan.shift, 0.95, 31);
}

/** ラウンジ（右手前）。 */
function placeLounge() {
  {
    const x = SOFA.x, z = SOFA.z + plan.shift;   // 枠の端で切れにくいよう、少し左へ
    box(room,'shelf',2.32,.37,.83,x,.10,z);
    // Chaise and channel-stitched terracotta upholstery read from across the room.
    const fabric=new THREE.MeshLambertMaterial({color:'#bd7259'}), piping=new THREE.MeshLambertMaterial({color:'#d99a75'});
    box(room,null,.85,.4,1.42,x+.78,.09,z+.28,fabric);
    for(let i=0;i<3;i++) {box(room,null,.70,.15,i===2?1.31:.65,x-.72+i*.72,.48,z+(i===2?.32:.08),fabric);box(room,null,.70,.42,.17,x-.72+i*.72,.60,z-.29,fabric);}
    for(const side of [-1,1])box(room,null,.22,.65,.88,x+side*1.15,.05,z,piping);
    for(const [dx,clr] of [[-.77,'book3'],[.38,'mugYellow']]){let cushion=box(room,clr,.32,.29,.12,x+dx,.60,z-.135);cushion.rotation.z=dx*.17;}
    // ローテーブル
    box(room, 'coffeeTable', 1.1, 0.05, 0.6, x, 0.36, z + 1.35);
    for (const [dx, dz] of [[-0.48, -0.24], [0.48, -0.24], [-0.48, 0.24], [0.48, 0.24]]) box(room, 'deskLeg', 0.04, 0.36, 0.04, x + dx, 0, z + 1.35 + dz);
    box(room, 'magazine', 0.3, 0.02, 0.22, x - 0.2, 0.41, z + 1.3);
    cyl(room, 'mugWhite', 0.045, 0.1, x + 0.3, 0.41, z + 1.4, 8);
    succulent(room, x + 0.05, 0.41, z + 1.45, 40);
    // フロアランプ
    cyl(room, 'lampBase', 0.16, 0.03, 5.35, 0, 1.15 + plan.shift, 12);
    box(room, 'lampBase', 0.03, 1.4, 0.03, 5.35, 0, 1.15 + plan.shift);
    cyl(room, 'lampShade', 0.17, 0.26, 5.35, 1.38, 1.15 + plan.shift, 12, 0.24);
  }
  monstera(1.75, 1.6 + plan.shift, 1.1, 41);
  fiddleLeaf(5.7, 5.2 + plan.shift, 0.95, 42);
}

/** デスクの島の横の植え込みと、壁ぎわの植物。 */
function placePlants() {
  // Planted bench along the desk island, outside the central walkway.
  const bench = plan.planter;
  box(room,'shelf',.52,.49,bench.length,bench.x,.045,bench.z);box(room,'deskLeg',.53,.065,bench.length+.01,bench.x,.50,bench.z);
  const planterLeaf=['#456b58','#6f9562','#89a66a'].map(color=>new THREE.MeshLambertMaterial({color}));
  for(let i=0;i<bench.count;i++){let z=bench.z-(bench.count-1)*.245+i*.49;for(let j=0;j<3;j++){let leaf=box(room,null,.09,.35+((i+j)%3)*.07,.16,bench.x+(j-1)*.105,.55,z+.06*(j%2),planterLeaf[(i+j)%3]);leaf.rotation.z=(j-1)*.23;}}
  // --- オフィス側の植物
  fiddleLeaf(WALL_X + 0.45, 1.4, 1.05, 51);
  snakePlant(WALL_X + 0.45, 5.9, 1.0, 52);
  monstera(WALL_X + 0.6, -6.1, 0.9, 53);
  if (!plan.tight) snakePlant(0.1, 3.0, 0.85, 54);   // 1 列の部屋では通路にかかる
}

// --- 3 人のとき、空いた机とベッドの場所に置く物
function roundRug(r, x, z, color, ring) {
  const m = rug(1, 1, x, z, new THREE.MeshLambertMaterial({ map: canvasTexture(256, 256, (g) => {
    g.fillStyle = color; g.fillRect(0, 0, 256, 256); g.strokeStyle = ring; g.lineWidth = 7;
    for (const q of [116, 92]) { g.beginPath(); g.arc(128, 128, q, 0, Math.PI * 2); g.stroke(); }
  }) }));
  m.geometry = new THREE.CircleGeometry(r, 40); m.position.y = 0.02;   // 下の敷物より上
}
function stool(x, z, material) {
  cyl(room, 'chairBase', 0.17, 0.03, x, 0, z, 12); cyl(room, 'steel', 0.03, 0.38, x, 0.03, z, 8);
  cyl(room, 'chair', 0.21, 0.09, x, 0.41, z, 14).material = material;
}
/** 丸テーブルとスツール（空いた机）、一人掛けとランプ（空いたベッド）。 */
function placeSpareFurniture() {
  const paint = (color) => new THREE.MeshLambertMaterial({ color });
  {
    const x = -1.5, z = 0.45;
    roundRug(1.0, x, z, '#d8c7a0', '#b88f5f');
    cyl(room, 'chairBase', 0.26, 0.03, x, 0.02, z, 14); cyl(room, 'steel', 0.04, 0.66, x, 0.05, z, 8); cyl(room, 'deskTop', 0.5, 0.05, x, 0.71, z, 22);
    stool(x - 0.72, z + 0.1, paint('#bd7259')); stool(x + 0.5, z + 0.58, paint('#81916d'));
    cyl(room, 'mugYellow', 0.045, 0.1, x - 0.2, 0.76, z + 0.1, 8); succulent(room, x + 0.12, 0.76, z - 0.12, 61);
  }
  {
    const x = 5.1, z = -2.9, teal = paint('#4e7774'), sand = paint('#e2cfa6');
    const part = (w, h, d, dx, y, dz, material) => box(room, null, w, h, d, x + dx, y, z + dz, material);
    roundRug(1.0, x, z + 0.1, '#a9bda2', '#66806a');
    part(0.8, 0.34, 0.75, 0, 0.08, 0, teal); part(0.62, 0.12, 0.62, 0, 0.42, 0.05, sand); part(0.8, 0.55, 0.16, 0, 0.42, -0.33, teal);
    for (const side of [-0.42, 0.42]) part(0.15, 0.5, 0.78, side, 0.08, 0, teal);
    box(room, 'shelf', 0.34, 0.42, 0.34, x + 0.78, 0, z - 0.1); cyl(room, 'mugWhite', 0.045, 0.1, x + 0.78, 0.42, z - 0.1, 8);
    cyl(room, 'lampBase', 0.15, 0.03, x + 0.8, 0, z - 0.55, 12); box(room, 'lampBase', 0.03, 1.2, 0.03, x + 0.8, 0, z - 0.55); cyl(room, 'lampShade', 0.15, 0.24, x + 0.8, 1.18, z - 0.55, 12, 0.22);
  }
}

// 動かない物を材質ごとに 1 つのメッシュへ（描く回数を数百 → 数十に）
function mergeStatic(group) {
  group.updateMatrixWorld(true);
  const buckets = new Map();
  group.traverse((o) => {
    if (!o.isMesh) return;
    let gg = o.geometry.clone().applyMatrix4(o.matrixWorld);
    if (gg.index) gg = gg.toNonIndexed();
    if (!buckets.has(o.material)) buckets.set(o.material, []);
    buckets.get(o.material).push(gg);
  });
  for (const [m, list] of buckets) {
    const merged = mergeGeometries(list);
    if (!merged) continue;
    const mm = new THREE.Mesh(merged, m);
    mm.castShadow = !m.transparent; mm.receiveShadow = true;
    world.add(mm);
  }
}
// clawsoffice / a port-side studio. Signage is painted once, never in the render loop.
const enamel=new THREE.MeshLambertMaterial({color:'#294948'}), brass=new THREE.MeshLambertMaterial({color:'#c39962'});
function printPanel(x,y,z,w,h,draw,frame=enamel){const tex=canvasTexture(768,192,draw);box(room,null,w+.06,h+.06,.07,x,y-.03,z,frame);box(room,null,w,h,.015,x,y,z+.043,new THREE.MeshLambertMaterial({map:tex}));}
// クロードロイドくん（アプリのアイコン）を看板の絵に描く。(cx, cy) は真ん中、r は丸い台紙の半径（縦の px）。
// sx は横の縮み（看板の絵は板に横へ引き伸ばして貼るので、丸が丸く見えるよう横を縮めて描く）
function drawMascot(g, cx, cy, r, sx, plate) {
  g.save(); g.translate(cx, cy); g.scale(sx, 1);
  g.fillStyle = plate; g.beginPath(); g.arc(0, 0, r, 0, Math.PI * 2); g.fill();
  // アイコンの絵（432px）の座標を、マスコットの高さが台紙の 1.25 倍の半径になるよう縮める
  const k = (r * 1.25) / 228; g.scale(k, k); g.translate(-216, -216);
  const red = '#e4443c', dark = '#c93034', claw = '#ef6450';
  g.lineCap = 'round'; g.strokeStyle = red; g.lineWidth = 11;
  for (const [x0, x1] of [[176, 190], [256, 242]]) { g.beginPath(); g.moveTo(x0, 106); g.lineTo(x1, 128); g.stroke(); }
  g.fillStyle = red; g.beginPath(); g.arc(216, 186, 80, Math.PI, 0); g.closePath(); g.fill();          // 頭
  g.fillStyle = dark;                                                                                   // 足
  for (const x of [177, 225]) { g.beginPath(); g.roundRect(x, 284, 30, 44, 7); g.fill(); }
  g.fillStyle = red; g.beginPath(); g.moveTo(136, 193); g.lineTo(296, 193); g.lineTo(296, 220);         // 胴
  g.arc(216, 220, 80, 0, Math.PI); g.closePath(); g.fill();
  for (const [x, dir] of [[125, -1], [307, 1]]) {                                                       // はさみ（上の外側に切れ込み）
    g.fillStyle = claw; g.beginPath(); g.arc(x, 214, 34, 0, Math.PI * 2); g.fill();
    g.fillStyle = plate; g.beginPath(); g.moveTo(x + dir * 4, 210); g.lineTo(x + dir * 40, 178); g.lineTo(x + dir * 40, 214); g.closePath(); g.fill();
  }
  g.fillStyle = '#111'; for (const x of [188, 244]) { g.beginPath(); g.arc(x, 158, 11, 0, Math.PI * 2); g.fill(); }  // 目
  g.fillStyle = '#29e0e6'; for (const x of [188, 244]) { g.beginPath(); g.arc(x, 158, 5.5, 0, Math.PI * 2); g.fill(); }
  g.restore();
}
/** 看板・給湯の壁・灯台・ベッドの掛け布。 */
function placeSigns() {
  // 仮眠室の看板は、OpenClaw の象徴の赤をくすませた色（パキッとした赤にしない。マスター指定 2026-12-05）。右の空きにクロードロイドくん
  // 文字は CLAWS OFFICE（大文字。CLAWS の後を少し空ける）を大きく 1 段、左に 🦞（マスター指定 2026-12-05）。
  // 板に横へ引き伸ばして貼るので、横を縮めて描いて字の形を保つ
  printPanel(4.45,.29,plan.napZ1+.07,2.65,.55,(g,w,h)=>{g.fillStyle='#94463d';g.fillRect(0,0,w,h);
   const sx=(w/2.65)/(h/.55),r=72;drawMascot(g,w-14-r*sx,h/2,r,sx,'#f2dcb3');
   g.save();g.scale(sx,1);const right=(w-14-2*r*sx)/sx-22,cy=h/2+5;g.textBaseline='middle';
   g.font='92px sans-serif';g.fillText('🦞',20,cy);const x0=20+g.measureText('🦞').width+18;
   let size=112,gap,wc;const fit=()=>{g.font=`bold ${size}px sans-serif`;wc=g.measureText('CLAWS').width;gap=size*.42;return wc+gap+g.measureText('OFFICE').width;};
   while(fit()>right-x0&&size>40)size-=2;
   g.fillStyle='#f2dcb3';g.fillText('CLAWS',x0,cy);g.fillText('OFFICE',x0+wc+gap,cy);g.restore();},new THREE.MeshLambertMaterial({color:'#6b302a'}));
  // A tiled coffee bar and a painted menu behind the counter.
  for(let row=0;row<4;row++)for(let col=0;col<12;col++)box(room,null,.205,.128,.025,-1.61+col*.212,.94+row*.136,WALL_Z+.022,enamel);
  printPanel(-.45,1.96,WALL_Z+.10,2.4,.56,(g,w,h)=>{g.fillStyle='#294947';g.fillRect(0,0,w,h);g.fillStyle='#ffe1ae';g.font='bold 74px serif';g.fillText('TIDE COFFEE',40,105);g.font='22px monospace';g.fillText('ESPRESSO   /   FILTER   /   TEA',43,150);});
  // Small lighthouse on a low chart cabinet by the lounge, not in the aisle.
  const lx=5.77,lz=2.55+plan.shift;box(room,'shelf',.70,.52,1.12,lx,0,lz);box(room,null,.74,.045,1.17,lx,.52,lz,brass);
  for(let j=0;j<4;j++)box(room,j%2?'mugRed':'paper',.18-j*.018,.13,.18-j*.018,lx,.565+j*.13,lz+.18);
  box(room,'lampBase',.22,.045,.22,lx,1.085,lz+.18);box(room,'lampShade',.13,.13,.13,lx,1.13,lz+.18);box(room,'lampBase',.19,.055,.19,lx,1.26,lz+.18);
  // Quilted bed runners: painted on the existing blanket so they stay attached during sleep.
  const throws=['#4e7774','#be805e','#6c8399','#81916d'];
  beds.forEach((b,i)=>{b.blanket.material=new THREE.MeshLambertMaterial({map:canvasTexture(160,256,(g,w,h)=>{g.fillStyle='#e5dfcd';g.fillRect(0,0,w,h);g.fillStyle=throws[i];g.fillRect(0,0,w,143);for(const y of [7,15,119,126]){g.fillStyle='#eadabc';g.fillRect(0,y,w,3)}g.strokeStyle='rgba(85,78,68,.16)';for(let x=12;x<w;x+=26){g.beginPath();g.moveTo(x,0);g.lineTo(x,h);g.stroke()}})});});
}

// --- 夜の明かり（器具は描かない。天井は視点より上で、描くと部屋を隠す。光の溜まりで見せる）
const nightLights = [];
function nightLight(color, intensity, distance, decay, x, y, z) {
  const l = new THREE.PointLight(color, 0, distance, decay); l.position.set(x, y, z); l.userData.on = intensity; world.add(l); nightLights.push(l);
}
/** 夜の明かり。 */
function placeNightLights() {
  nightLight('#eaf2ff', 15, 7.5, 1.6, -2.6, 3.2, plan.tight ? -3.6 : -2.0);   // 蛍光灯（デスクの島）
  nightLight('#eaf2ff', plan.tight ? 7 : 15, 7.5, 1.6, -2.6, 3.2, plan.tight ? -1.2 : 0.7);
  nightLight('#eaf2ff', 6, 5, 1.8, -0.5, 2.9, -6.0);     // 給湯の上
  nightLight('#ffc98a', 5, 6, 1.8, 4.0, 2.4, plan.tight ? -5.2 : -4.4);      // 仮眠室の常夜灯
  nightLight('#ffc98a', 3, 4, 1.8, 5.35, 1.7, 1.4 + plan.shift);      // ラウンジのフロアランプ
  if (plan.count === 3) nightLight('#ffc98a', 3, 4, 1.8, 5.9, 1.5, -3.45);   // 一人掛けのランプ
}

// --- 部屋を組む・組み直す
/** 今の部屋を捨てる（頭の上のアイコンの絵は、次の部屋でも使うので残す）。 */
function disposeRoom() {
  if (!world) return;
  scene.remove(world);
  const shared = new Set([...Object.values(mats), windowMat, glassMat]);
  world.traverse((o) => {
    if (o.isSprite) { o.material.dispose(); return; }
    if (!o.isMesh) return;
    o.geometry.dispose();
    if (!shared.has(o.material)) { o.material.map?.dispose(); o.material.dispose(); }
  });
  world = null;
  for (const list of [desks, beds, nightLights]) list.length = 0;
}
/** [count] 人の部屋にする。人数が同じなら何もしない。組み直したら true（人は全員置き直す）。 */
function useRoom(count) {
  if (plan?.count === count) return false;
  disposeRoom();
  plan = roomPlan(count);
  world = new THREE.Group(); scene.add(world);
  room = new THREE.Group();
  placeFloorAndWalls(); placeBackWall(); placeDesks(); placeNapRoom(); placeLounge(); placePlants();
  if (count === 3) placeSpareFurniture();
  placeSigns();
  mergeStatic(room); room = null;
  placeNightLights();
  nightLights.forEach((l) => (l.intensity = l.userData.on * theme.night));
  buildPaths();
  layout();
  return true;
}

// ============================================================
// 人（積み木）
// ============================================================
function spriteFromCanvas(w, h, draw) {
  const s = new THREE.Sprite(new THREE.SpriteMaterial({ map: canvasTexture(w, h, draw), transparent: true, depthTest: false }));
  s.renderOrder = 10; return s;
}
// Zzz（マスター指定 2026-12-08: タバコの煙のように縦に立ちのぼる）。z を 1 文字ずつ頭から出し、
// 上へ昇りながらゆらゆら左右に揺れ、少しずつ大きく・薄くなって消える。白文字に薄い縁取り（どちらのテーマでも読める）
const ZZZ_COUNT = 3;        // 同時に昇っている z の数（マスター指定 2026-12-08: 4 から 1 つ減らした）
const ZZZ_LIFE = 3.6;       // 1 文字が出てから消えるまで（秒）
const ZZZ_RISE = 0.75;      // 消えるまでに昇る高さ（z どうしの間隔 = 高さ ÷ 数。マスター指定 2026-12-08: 間隔を狭めた。以前は 1.05）
const zzzTexture = canvasTexture(128, 128, (g) => {
  g.font = '900 104px system-ui'; g.textAlign = 'center'; g.textBaseline = 'middle';
  g.lineJoin = 'round'; g.lineWidth = 12; g.strokeStyle = 'rgba(30,32,40,.5)'; g.fillStyle = '#ffffff';
  g.strokeText('z', 64, 58); g.fillText('z', 64, 58);
});
zzzTexture.anisotropy = 8;
function zzzSprites() {
  return Array.from({ length: ZZZ_COUNT }, () => {
    const s = new THREE.Sprite(new THREE.SpriteMaterial({ map: zzzTexture, transparent: true, depthTest: false }));
    s.renderOrder = 10; s.visible = false; scene.add(s);
    return s;
  });
}
// 作業中の印: 漫画で言葉にならない叫び・焦りを表す記号の並び（グロウリクス）。Zzz と同じ白文字・薄い縁取りで、
// 頭の上から 1 つずつ飛び出しては上へ流れて消える。動いているあいだだけ（終わって 20 秒デスクで待つあいだは出さない）。
// 小さくても形が崩れず、意味を持たない記号だけを選ぶ（数字・英字・顔文字に見えるものは避ける）
const GRAWLIX = ['#', '@', '$', '%', '&', '!', '*', '?'];
const GRAWLIX_SPAWN = 0.32;      // 次の記号が出るまで（秒）
const GRAWLIX_SLOTS = 3;         // 同時に見えている記号の数（寿命 = 間隔 × 数）
const glyphTextures = {};
function glyphMaterial(ch) {
  glyphTextures[ch] ??= canvasTexture(64, 64, (g) => {
    g.font = '900 50px system-ui'; g.textAlign = 'center'; g.textBaseline = 'middle';
    g.lineJoin = 'round'; g.lineWidth = 7; g.strokeStyle = 'rgba(30,32,40,.55)'; g.fillStyle = '#ffffff';
    g.strokeText(ch, 32, 34); g.fillText(ch, 32, 34);
  });
  return glyphTextures[ch];
}
// 頭の上のアイコン（マスター指定 2026-12-08）。吹き出しは付けず、Zzz・作業中の記号と同じ「白い面に薄い縁取り」で描く
//   ジョブ稼働中: 時計（長針が回る）。未読あり: 白い縁の赤い丸の付いた封筒（ときどきぴょこっと跳ねる）
//   絵は 512 px の大きな絵を 1 度だけ描き、段階の縮小（mipmap）を付けて使う。押して寄ったときも粗くならない
//   （マスター指摘 2026-12-08: 全体の大きさに合わせて描いていたので、寄ると引き伸ばされて粗かった。縁取りの線は太いので、
//   縮めても灰色に薄まらない）。時計の長針は別の絵にして回す（コマを何枚も持たない）
const ICON_PX = 512;                       // 絵の大きさ（px）
const ICON_DESIGN = { w: 256, h: 256 };    // 形を決める座標
const ICON_SIZE = 0.74;                    // 部屋の中での幅（マスター指定 2026-12-08: 気持ち大きめに。以前は 0.62）
const ICON_EDGE = 'rgba(30,32,40,.55)';    // Zzz・記号と同じ縁取り
const CLOCK_TURN_SECONDS = 3;              // 長針が 1 周する秒数
const CLOCK_R = 84;                        // 文字盤の半径（形の座標）
function drawHeadIcon(g, kind) {
  g.scale(ICON_PX / ICON_DESIGN.w, ICON_PX / ICON_DESIGN.h);
  const cx = ICON_DESIGN.w / 2, cy = ICON_DESIGN.h / 2;
  g.lineJoin = 'round'; g.lineCap = 'round';
  // 白い面に薄い縁取り（外側に太い縁を引いてから、内側を白で塗る。Zzz と同じ作り）
  const outlined = (path, edge) => { g.strokeStyle = ICON_EDGE; g.lineWidth = edge; path(); g.stroke(); g.fillStyle = '#ffffff'; path(); g.fill(); };
  if (kind === 'clockFace') {   // 文字盤と短針（10 時すぎ）と真ん中の点
    outlined(() => { g.beginPath(); g.arc(cx, cy, CLOCK_R, 0, Math.PI * 2); }, 30);
    g.strokeStyle = ICON_EDGE; g.lineWidth = 15;
    const a = -Math.PI / 2 + 2.1;
    g.beginPath(); g.moveTo(cx, cy); g.lineTo(cx + Math.cos(a) * CLOCK_R * 0.42, cy + Math.sin(a) * CLOCK_R * 0.42); g.stroke();
    g.fillStyle = ICON_EDGE; g.beginPath(); g.arc(cx, cy, 11, 0, Math.PI * 2); g.fill();
    return;
  }
  if (kind === 'clockHand') {   // 長針だけ（真ん中から真上へ）。回して使う
    g.strokeStyle = ICON_EDGE; g.lineWidth = 15;
    g.beginPath(); g.moveTo(cx, cy); g.lineTo(cx, cy - CLOCK_R * 0.62); g.stroke();
    return;
  }
  // 封筒
  const w = 176, h = 124, x = cx - w / 2, y = cy - h / 2 + 10;
  outlined(() => { g.beginPath(); g.roundRect(x, y, w, h, 16); }, 30);
  g.strokeStyle = ICON_EDGE; g.lineWidth = 14;
  g.beginPath(); g.moveTo(x + 12, y + 12); g.lineTo(cx, y + h * 0.58); g.lineTo(x + w - 12, y + 12); g.stroke();
  // 赤い丸（白い縁）
  const bx = x + w - 4, by = y + 4;
  g.fillStyle = '#ffffff'; g.beginPath(); g.arc(bx, by, 36, 0, Math.PI * 2); g.fill();
  g.fillStyle = '#e2342b'; g.beginPath(); g.arc(bx, by, 28, 0, Math.PI * 2); g.fill();
}
let iconTextures = null;
const iconWorld = { w: ICON_SIZE, h: ICON_SIZE * ICON_DESIGN.h / ICON_DESIGN.w };
function iconTexture(kind) {
  const c = document.createElement('canvas'); c.width = ICON_PX; c.height = ICON_PX;
  drawHeadIcon(c.getContext('2d'), kind);
  const t = new THREE.CanvasTexture(c);
  t.colorSpace = THREE.SRGBColorSpace; t.anisotropy = 8;   // mipmap は既定のまま（縮めてもなめらか）
  return t;
}
function ensureIcons() {
  iconTextures ??= { mail: iconTexture('mail'), clockFace: iconTexture('clockFace'), clockHand: iconTexture('clockHand') };
}
// 部屋の寄りが変わったときに呼ばれる（以前は描き直していた。今は大きな絵を使い回すので、作るだけ）
function refreshMailBubble() { ensureIcons(); }
function iconSprite(map, cx, cy) {
  const b = new THREE.Sprite(new THREE.SpriteMaterial({ map, transparent: true, depthTest: false }));
  b.scale.set(iconWorld.w, iconWorld.h, 1); b.center.set(cx, cy);
  b.renderOrder = 10; b.visible = false; world.add(b);
  return b;
}
function deskBubble(d) {
  if (!d.bubble) {
    ensureIcons();
    d.bubble = iconSprite(iconTextures.mail, 0.5, 0);          // 下端の真ん中を頭の上に置く
    d.hand = iconSprite(iconTextures.clockHand, 0.5, 0.5);     // 長針（文字盤の真ん中を軸に回す）
    d.hand.renderOrder = 11;
  }
  return d.bubble;
}
// 封筒のぴょこっと: 2.4 秒ごとに 1 回、0.35 秒で跳ねて戻る（高さは部屋の長さ）
const MAIL_HOP = { every: 2.4, dur: 0.35, height: 0.06 };
function mailHop(t, slot) {
  const ph = (t + slot * 0.7) % MAIL_HOP.every;
  return ph < MAIL_HOP.dur ? Math.sin((ph / MAIL_HOP.dur) * Math.PI) * MAIL_HOP.height : 0;
}
const MUG_ARM = 0.9;   // カップを持つ腕の上げ方
function grawlixSprites() {
  return Array.from({ length: GRAWLIX_SLOTS }, () => {
    const s = new THREE.Sprite(new THREE.SpriteMaterial({ map: glyphMaterial('#'), transparent: true, depthTest: false }));
    s.renderOrder = 10; s.visible = false; scene.add(s);
    return { s, cycle: -1, dx: 0 };
  });
}

// ------------------------------------------------------------
// 人と動物の組み立て。どちらも root（床）→ body（体の向き）→ head、脚は legs、腕・前脚は arms。顔は -z を向く
// ------------------------------------------------------------
const SIT_HEAD_TILT = 0.15;   // 座った動物の首のうつむき
const ANIMAL_SCALE = 1.25;   // 動物は少し大きく（小さな枠でも見分けられるように）
const BED_LIE_Y = 0.6, BED_LIE_DZ = 0.3;   // ベッドの寝る位置（beds の lie。ベッドの中心から）
const LIE_BACK_TOP = 0.7;                  // 伏せた動物の背中の高さ（膨らんだ布団の上面 0.76 より下）
const LIE_HEAD_Z = -0.55;                  // 伏せた動物の頭の位置（ベッドの中心から。布団の端 -0.33 と枕 -0.76 のあいだ）
function lambert(color) { return new THREE.MeshLambertMaterial({ color, flatShading: true }); }
function cone(p, color, r, h, x, y, z, rx = 0, rz = 0) {   // 4 角すい（とがった耳）。y は底
  const m = new THREE.Mesh(new THREE.ConeGeometry(r, h, 4), lambert(color));
  m.position.set(x, y + h / 2, z); m.rotation.set(rx, Math.PI / 4, rz); m.castShadow = true; p.add(m); return m;
}

// Shared low-poly profiles: a broad cheek, tapered chin and rounded crown.
function sculpt(rings) {
  const xyz = [], idx = [], n = 12;
  const curve = t => Math.sign(t) * Math.pow(Math.abs(t), .72);
  for (const [y, r] of rings) for (let j = 0; j < n; j++) {
    const a = j * 2 * Math.PI / n;
    xyz.push(curve(Math.cos(a))*r/2, y, curve(Math.sin(a))*r/2);
  }
  for (let k = 0; k < rings.length-1; k++) for (let j = 0; j < n; j++) {
    const a=k*n+j, b=k*n+(j+1)%n; idx.push(a,a+n,b, b,a+n,b+n);
  }
  const top=(rings.length-1)*n;
  for (let j=1;j<n-1;j++) idx.push(0,j,j+1, top,top+j+1,top+j);
  const g=new THREE.BufferGeometry(); g.setAttribute('position', new THREE.Float32BufferAttribute(xyz,3)); g.setIndex(idx); g.computeVertexNormals(); return g;
}
const porcelain = sculpt([[0,.52],[.15,.88],[.42,1],[.76,.98],[.94,.8],[1,.48]]);
const figurine = (parent,g,w,h,d,x,y,z,material) => mesh(parent,g,material,w,h,d,x,y,z);
const tailored = sculpt([[0,.86],[.12,.98],[.68,1],[.9,.93],[1,.64]]);
const flared = sculpt([[0,.95],[.07,1],[.82,.77],[1,.72]]);
const spectacle = new THREE.TorusGeometry(1,.095,6,18);
const smileArc = new THREE.TorusGeometry(1,.14,6,12,Math.PI*.76);
// Bold silhouettes taken from the four agent portraits.
// Kino's own stepped pixie, face and scarf. Units are one small voxel.
function kinoPortrait(head,body,p,m) {
  const tile=(g,x,y,z,w,h,d,c)=>box(g,null,w*.02,h*.02,d*.02,x*.02,y*.02,z*.02,m(c));
  const h=(...args)=>tile(head,...args), b=(...args)=>tile(body,...args);
  h(0,1,0,21,16,16,p.skin); h(0,0,0,17,1,14,p.skin);
  const ink='#202f3b', blue=p.hair, light='#344959';
  h(0,6,7,23,13,5,ink); h(0,16,0,24,4,19,blue);
  h(-.5,20,.5,21,2,16,blue); h(-2,22,1,13,1,11,light);
  h(5,21,-3,7,1.5,7,blue); h(-5,21,4,9,1.5,7,blue);
  const fringe=[10,14,16,16,15,14,13,12,11,10,8,6];
  fringe.forEach((y,i)=>h(-11+i*2,y,-8.7,2,20-y,3+(i%3)*.24,i<4?blue:i<9?light:blue));
  for(const side of [-1,1]) {
    h(side*11,8,.5,3,11,15,blue); h(side*11.4,5,3.5,2.5,9,9,ink);
    h(side*11,side<0?4:9,-6,2,side<0?11:7,5,blue);
    h(side*11,5,-2.5,2,4,3,p.skin);
    h(side*12.1,12,-3.5,1.3,6,5,blue); h(side*12.25,9,.5,1.3,7,3.2,blue);
    h(side*12,7,4,1.6,7,3,blue); h(side*11.6,4,6.8,1.4,6,2.8,ink);
    const x=side*5;
    h(x,5.8,-8.13,3.1,4.7,.4,'#273835'); h(x,5.8,-8.39,2.85,1.9,.23,'#558067');
    h(x-.55,9.15,-8.41,1,1,.22,'#fff5d9'); h(side*7.3,4.3,-8.13,2.8,.72,.35,'#eab1a4');
  }
  h(0,3.5,-8.12,1.8,.48,.32,'#b87972'); h(11,4.6,-2.4,2.3,1.1,1.4,'#c99c56');
  b(0,37,0,25,6,18,'#5d7459'); b(-.5,41,-.5,24,3,18,'#829776');
  b(5,26,-7.2,6,13,3,'#728a66'); b(5,27,-8.8,6,1,.5,'#b4bc90');
  for(const y of [26,32]) b(-1,y,-6.65,1.2,1.2,1,'#9f7957');
}
// Crossed blindfold, parted fringe and twin gold pendants.
function moonPortrait(head,body,p,m) {
  const tile=(g,x,y,z,w,h,d,c)=>box(g,null,w*.02,h*.02,d*.02,x*.02,y*.02,z*.02,m(c));
  const h=(...a)=>tile(head,...a), b=(...a)=>tile(body,...a);
  const hair=p.hair, shine='#463a38', shade='#2a2529', gold='#ce9e53', glint='#f2cd80';
  h(0,1,0,21,16,16,p.skin);h(0,0,-.3,17,1,14,p.skin);
  h(0,16,0,24,4,19,hair);h(.5,20,.3,20,2,16,hair);h(1,22,1,13,1,12,shine);
  h(0,0,7,22,17,6,shade);h(0,6.4,-.2,21.6,5.6,16.8,'#1b191e');
  for(let i=0;i<7;i++) {
    h((i-3)*3,7.4+i*.51,-8.75,3.08,1.65,.7,'#353037');
    h((i-3)*3,10.4-i*.51,-9.12,3.08,1.16,.54,'#282329');
  }
  for(const side of [-1,1]) {
    h(side*11,3,1,3.5,16,15,hair);h(side*11.7,-.5,3,2.5,12,8,shade);
    h(side*11.4,6,-5.6,2.6,12,4.5,shine);h(side*12.4,2,5,1.9,9,5,hair);
    const x=side*12.6;
    h(x,11,-6.7,2.2,2.2,2.2,gold);h(x,1,-7,.65,10,1,glint);
    h(x,.5,-7.1,2.3,2,1.6,gold);h(x,-1.8,-7.1,1.1,2.5,1.1,glint);
    h(x,-3.1,-7.1,2.1,1.5,1.4,gold);
    for(let i=0;i<4;i++) h(side*(3.8+i*2.05),16-i*1.38,-8.9,2.7,4+i*.4,2.9,i%3===0?shine:hair);
    h(side*1.75,18,-8.45,1.4,2.3,2,shine);
    b(side*8,37,-5.8,5.8,3.1,3.6,shade);b(side*8,39.5,-6.6,5.8,1,2.2,gold);
    for(let i=0;i<4;i++) b(side*(2+i*1.45),32+i*1.8,-6.68,1.65,1.9,1,gold);
  }
  h(0,3.25,-8.2,2.1,.55,.55,'#9f7470');
  b(0,39,0,13,5,13.5,shade);b(0,21,-6.63,1,12,.7,'#9b753d');
  b(0,31,-7,2.3,2.3,1.2,glint);b(0,19,0,23,3,13.5,shade);
}
// Blue's skull hood sits above the fringe rather than hiding the face.
function bluePortrait(head,body,p,m) {
  const tile=(g,x,y,z,w,h,d,c)=>box(g,null,w*.02,h*.02,d*.02,x*.02,y*.02,z*.02,m(c));
  const h=(...a)=>tile(head,...a), b=(...a)=>tile(body,...a);
  head.scale.multiplyScalar(.88); // the white hood reads larger than dark hair, so keep the hooded head at the others' size
  const bone='#efdfeb', seam='#c0accc', shadow='#342c44', pink='#f257a3', cobalt='#455e9a';
  h(0,1,0,21,16,16,p.skin);h(0,0,-.2,17,1,14,p.skin);
  h(0,4,7,22,15,6,p.hair);h(0,14,0,23,5,18,p.hair);
  h(0,17,0,26,6,20,bone);h(0,23,.4,22,2,17,bone);h(-1,25,1,16,1,12,bone);
  h(0,3,8,25,15,6,shadow);
  // Hood back: a stitched centre seam and one off-centre heart patch, kept asymmetric so it never reads as a face.
  const print=bluePortrait.backPrint??=(()=>{
    const tex=canvasTexture(32,24,g=>{
      const fill=(x,y,w,h,c)=>{g.fillStyle=c;g.fillRect(x,y,w,h)};
      fill(0,0,32,24,bone);fill(0,19,32,5,shadow);fill(15,0,2,19,seam);
      for(const y of [2,6,10,14])fill(13,y,6,1,pink);
      fill(20,9,10,8,'#201c2c');fill(21,8,8,10,'#201c2c');
      ['.##..##.','########','########','.######.','..####..','...##...'].forEach((row,y)=>[...row].forEach((c,x)=>{if(c==='#')fill(21+x,10+y,1,1,pink)}));
      fill(2,2,4,1,'#caafca');fill(3,21,3,1,pink);
    });tex.magFilter=THREE.NearestFilter;
    return new THREE.MeshLambertMaterial({map:tex});})();
  const back=new THREE.Mesh(new THREE.PlaneGeometry(.50,.38),print);back.position.set(0,.25,.222);head.add(back);
  // The lower black edge continues around the sides, with a pair of pink stitch marks.
  for(const s of [-1,1]){h(s*13.22,5,3.2,1,3,11,shadow);h(s*13.69,6,5.5,.32,1.1,2.6,pink);h(s*13.69,7.1,3.8,.32,1.1,1.3,pink);}
  for(const side of [-1,1]) {
    h(side*11.8,4,1,3.7,15,16,bone);h(side*12,2,3,3,5,11,seam);
    h(side*10.4,4,-6.3,3.2,12,4,cobalt);h(side*10,2,-6.3,1.8,4,3,p.hair);
    const x=side*7;
    h(x,17.3,-10,6.6,5.8,1.8,shadow);h(x,16.7,-10,4.8,7,1.75,shadow);
    for(const step of [-1,0,1]) {
      h(x+step*1.32,19.3+step*1.32,-10.99,1.55,1.55,.4,pink);
      if(step) h(x+step*1.32,19.3-step*1.32,-10.99,1.55,1.55,.4,pink);
    }
    const eye=side*5;
    h(eye,6,-8.15,3.6,4.4,.5,'#46213e');h(eye,6,-8.48,3.2,2.5,.28,'#cc4081');
    h(eye-.65,9.1,-8.55,1.1,1,.4,'#fff0ed');h(side*7.3,4.8,-8.2,2.6,.7,.48,'#e9a4ba');
    b(side*5,35,-6.9,.85,5.3,.9,'#e6d9ef');
  }
  [12,14,15,14,13,12,11,10,11,13].forEach((y,i)=>h(-9+i*2,y,-8.7,2.1,18-y,2.7,i%4===0?'#5a73aa':cobalt));
  h(0,17,-10,2.4,1.35,1.2,shadow);h(0,18.25,-10,1.1,.9,1.2,shadow);
  h(0,3.7,-8.23,2.2,.55,.55,'#ac6481');h(1.25,4.1,-8.23,.65,.55,.55,'#ac6481');
  b(0,38,0,24,5,16,'#993c77');b(0,20,-6.63,.9,19,.6,'#c9bdd6');b(0,35,-7,1.8,2.3,.9,'#e4cddc');
}
// CJ: keep the red eye unobstructed, with longer locks on the opposite cheek.
function cjPortrait(head,body,p,m) {
  const tile=(g,x,y,z,w,h,d,c)=>box(g,null,w*.02,h*.02,d*.02,x*.02,y*.02,z*.02,m(c));
  const h=(...a)=>tile(head,...a), b=(...a)=>tile(body,...a);
  const ink=p.hair, sheen='#453842', deep='#242127', wine='#772b40', silver='#c3abb1';
  h(0,1,0,21,16,16,p.skin);h(0,0,-.3,17,1,14,p.skin);
  h(0,16,0,24,4,19,ink);h(-.5,20,0,21,2,16,ink);h(-1,22,1,15,1,12,sheen);
  h(0,2,7,22,16,7,deep); h(-3,-2,8,15,8,5,ink);
  for(const side of [-1,1]) {
    h(side*11,8,1,3,11,15,ink);h(side*11,2,4,3,11,9,deep);
    h(side*11,side<0?-2:9,-5,2.6,side<0?16:7,5,sheen);
    const x=side*5;
    h(x,6,-8.16,3.6,4.65,.55,side>0?'#652331':'#373039');
    h(x,6,-8.52,3.3,2.9,.28,side>0?'#e5394a':'#77717e');
    h(x-.7,9.25,-8.54,1,.95,.35,'#fff2ec');
    h(x+side*1.25,10.36,-8.14,2.3,.64,.45,deep);
  }
  [8,9,11,12,14,16,17,16,14,12].forEach((y,i)=>h(-9+i*2,y,-8.72,2.08,20-y,2.6,i===3||i===7?sheen:ink));
  // Iron circlet, front clasp and a warded key hanging over the fringe.
  const iron='#615360', rim='#93838a', metal='#d5bcb3';
  for(const z of [-8.35,8.35]) h(0,20.1,z,22,1.55,1.3,iron);
  for(const side of [-1,1]) {
    h(side*10.55,20.1,0,1.35,1.55,16.8,iron);
    for(const z of [-5,4]) {h(side*10.55,21.55,z,1.25,1.45,2.1,iron);h(side*10.55,23,z,1,1.05,1,rim);}
  }
  for(const x of [-8,0,8]) {h(x,21.65,-8.35,2.8,1.15,1.15,iron);h(x,22.8,-8.35,1.45,1.8,1.1,rim);}
  const k=(x,y,w,height)=>h(x,y,-10.65,w,height,.8,metal);
  h(.5,20.25,-9.45,1.35,1.1,2.6,rim);k(.5,18.85,.55,1.9);
  k(.5,18.3,3.2,.7);k(-.78,16.2,.66,2.15);k(1.78,16.2,.66,2.15);
  k(.5,15.65,3.2,.7);k(.5,11.4,.78,4.3);
  k(1.35,11.45,2.25,.82);k(1.38,12.85,1.65,.66);
  h(0,3.3,-8.24,2.25,.57,.52,'#a36c78');
  // Layered garnet petals and a narrow silver drop at the swept-back temple.
  h(11.7,14,-4.8,3.6,3.6,3.6,wine);h(12.8,15.6,-3.7,2.6,2.8,2.8,'#92364d');
  h(12.4,13.2,-6,2.2,2.5,2.2,'#572636');h(12.9,15.1,-5.75,1.65,1.7,1.8,'#b7485c');
  h(10.9,5,-3,2.1,3.8,3.8,p.skin);h(11.8,2.75,-3.6,1,2.5,1,silver);h(11.8,1.4,-3.6,1.45,1.55,1.4,'#9c4356');
  b(0,39,0,14,4.5,14,deep); b(0,20,0,23,4,14,deep);
  for(let i=0;i<8;i++) b(7-i*1.4,37-i*1.7,-6.72,2.15,2.3,.9,wine);
  b(-3,32,-7,2,1.2,1,silver);b(-4,23,-6.75,1.3,1.4,.9,silver);
}
function femalePortrait(head,p,m) {
  const h=(x,y,z,w,height,d,c)=>box(head,null,w*.02,height*.02,d*.02,x*.02,y*.02,z*.02,m(c));
  const style=p.hairStyle;
  const [hair,shine,iris]=({long:['#312b40','#453950','#79647f'],ponytail:[p.hair,'#a36b49','#778454'],bob:[p.hair,'#f0d581','#43847f'],bun:[p.hair,'#cb7053','#835837']})[style];
  h(0,1,0,21,16,16,p.skin);h(0,0,-.2,17,1,14,p.skin);
  for(const s of [-1,1]) {
    h(s*10.7,5,-1,2,4,3.6,p.skin);const x=s*5;
    h(x,6,-8.16,3.3,4.5,.5,'#483538');h(x,6,-8.46,3.05,2,.3,iris);
    h(x-.58,9.13,-8.52,1.05,.95,.35,'#fff1df');h(x+s*1.6,10,-8.21,.85,.65,.5,'#483538');
    h(s*7.2,4.55,-8.18,2.3,.6,.44,'#d59988');
  }
  h(0,3.5,-8.2,1.85,.54,.45,'#aa666a');h(1.05,3.84,-8.2,.64,.48,.45,'#aa666a');
  h(0,16,0,23.5,4,18.5,hair);h(-.4,20,.4,20,2,16,hair);h(-.7,22,.8,15,1,12,shine);
  const low=style==='long'?-6:style==='bob'?2:7;
  h(0,low,7,22,18-low,6,hair);
  for(const s of [-1,1]) h(s*10.9,low,1,3,18-low,13.5,hair);
  const fringe=({long:[10,13,15,17,16,15,14,12,10,8],ponytail:[9,11,13,15,16,16,15,13,12,10],bob:[12,12,12,12,13,13,12,12,12,11],bun:[14,15,16,17,17,16,15,14,13,11]})[style];
  fringe.forEach((y,i)=>h(-9+i*2,y,-8.55,2.06,20-y,2.7,i===3||i===4?shine:hair));
  if(style==='long') {
    for(const s of [-1,1]) {h(s*10.5,-7,-5,3,20,5,hair);h(s*11.2,-3,-2.8,2.4,18,3.2,shine);h(s*10,-9,4,2.8,10,5,hair);}
  } else if(style==='ponytail') {
    h(6,16,8,7,6,5,'#e8ac82');h(8,13,11,8,8,8,hair);h(9,6,14,7,10,7,shine);h(9,1,16,6,7,6,hair);h(8,-2,17,4,4,4,hair);
    h(-10,6,-6,2.3,9,3,hair);
  } else if(style==='bob') {
    for(const s of [-1,1]) {h(s*11.3,3,-4,3.2,13,7,hair);h(s*10.5,1,-3,3,3,7,shine);}
    for(const y of [12.5,14.3]) h(12.85,y,-3.4,.9,.85,4.5,'#307f83');
  } else {
    h(1,21,3.5,10,3.5,9,'#833e39');h(1,24,4,11,4,10,hair);h(.5,28,4,8,2.5,8,shine);
    for(const x of [-5,5]) {
      for(const y of [5,11]) h(x,y,-9.15,4.5,.72,.8,'#70454b');
      for(const s of [-1,1]) {h(x+s*3.15,6.1,-9.15,.72,4.4,.8,'#70454b');for(const y of [5.5,10.4]) h(x+s*2.48,y,-9.15,1.15,1.2,.8,'#70454b');}
    }
    h(0,9.4,-9.15,3.5,.7,.8,'#70454b');for(const s of [-1,1])h(s*9.55,9.7,-4.8,2.3,.72,9,'#70454b');
  }
}
function malePortrait(head,p,m) {
  const h=(x,y,z,w,height,d,c)=>box(head,null,w*.02,height*.02,d*.02,x*.02,y*.02,z*.02,m(c));
  const {hair,skin,cut}=p, ink='#3c302e';
  const [iris,shine]=({sweep:['#865d44','#433536'],crop:['#68714e','#975d37'],waves:['#47748a','#f4d586'],part:['#604336','#393332']})[cut];
  h(0,1,0,21,16,16,skin);h(0,0,0,17,1,14,skin);
  for(const side of [-1,1]) {
    h(side*10.7,5,-1,2,4.4,3.5,skin);
    const x=side*5;
    h(x,6,-8.15,3.25,4.5,.45,ink);h(x,6,-8.43,3.05,2,.3,iris);h(x-.55,9.15,-8.49,.95,.9,.32,'#fff1de');
    h(x,11.6,-8.18,3.4,cut==='part'?1.05:.75,.45,hair);
  }
  h(0,3.4,-8.18,2,.55,.5,'#995f54');if(cut!=='part')h(1.15,3.75,-8.18,.6,.5,.5,'#995f54');
  h(0,6,7,22,13,5,hair);h(0,16,0,23,4,18,hair);
  for(const side of [-1,1]) h(side*10.8,9,1,2.4,9,13,hair);
  if(cut==='sweep') { // Long diagonal fringe, weight concentrated on one temple.
    h(-1,20,0,20,2,16,hair);h(-3,22,-1,13,1.5,11,shine);
    [16,17,16,15,14,13,12,11,10,8].forEach((y,i)=>h(-9+i*2,y,-8.65,2.1,20-y,2.8,i===4||i===5?shine:hair));
    h(11,6,-6,2.5,10,4.6,hair);
  } else if(cut==='crop') { // Close-clipped sides, short level fringe, textured top.
    h(0,20,0,19,1.4,15,shine);h(0,14.45,-8.1,21,2.6,2.3,hair);
    for(const x of [-7,-2,3,8])h(x,14+(x===3?-.55:0),-8.65,2.4,2.5,1.8,shine);
    for(const x of [-5,5]) {
      for(const y of [5,10.9])h(x,y,-9.4,7.6,.85,1,'#473b38');
      for(const edge of [-3.5,3.5])h(x+edge,5.4,-9.4,.78,5.7,1,'#473b38');
    }
    h(0,9.4,-9.4,3.2,.85,1,'#473b38');for(const side of [-1,1])h(side*9.85,10,-4.4,1.9,.85,10,'#473b38');
  } else if(cut==='waves') { // Tousled blond waves with separated, upturned ends.
    for(const [x,y,z,w,ht,d] of [[-7,18,-4,8,5,8],[0,19,-5,9,5,8],[7,18,-2,8,4,9],[-5,21,-4,4,4,5],[2,22,-5,5,4,5],[9,20,-2,4,3,5],[-3,20,4,12,2,7]])h(x,y,z,w,ht,d,shine);
    for(const [x,y,w] of [[-8,12,5],[-3,10,5],[2,13,5],[7,11.5,5]])h(x,y,-8.6,w,19-y,3.2,x===2?shine:hair);
    h(0,21.5,2.5,23.6,1.6,3,'#3a4050');for(const side of [-1,1]) {h(side*11.45,11,2.5,1.5,11,3,'#3a4050');h(side*12,6,-.4,3.6,7.5,7,'#353947');h(side*13.6,7.7,-.4,1.1,4.1,4.8,'#8494a4');}
  } else { // Brushed-back quiff: exposed forehead, high roll and stepped side part.
    h(-2,20,0,17,3,15,hair);h(-3,23,-2,13,2,11,shine);h(-3,24,-5,11,2,6,hair);
    for(const [x,y,w] of [[-8,14,5],[-4,15.5,4],[0,17,4],[4,18.5,3],[8,15,4]])h(x,y,-8.2,w,21-y,2.4,hair);
    h(9,19.8,-1,4,1.8,14,shine);
  }
}
function buildHuman(p) {
  const male = ['sweep','crop','waves','part'].includes(p.cut);
  const voxel = male || !!p.agent || ['long','ponytail','bob','bun'].includes(p.hairStyle);
  const mm = {}, m = (c) => (mm[c] ??= voxel ? new THREE.MeshLambertMaterial({color:c}) : lambert(c));
  const root = new THREE.Group(), body = new THREE.Group(); root.add(body);
  const legs = [], arms = [];
  for (const s of [-1, 1]) {
    const hip = new THREE.Group(); hip.position.set(s * 0.1, 0.42, 0);
    if (voxel) {
      box(hip,null,.18,.45,.19,0,-.42,0,m(p.skirt ? p.skin : p.bottom));
      box(hip,null,.185,.09,.235,0,-.42,-.02,m(p.cut === 'moon' ? '#302831' : '#5e514e'));
    } else if (p.cut) {
      figurine(hip,tailored,.165,.44,.18,0,-.42,0,m(p.bottom));
      figurine(hip,porcelain,.18,.083,.235,0,-.42,-.024,m(p.outfit ? '#403635' : '#eee6d9'));
    } else {
      figurine(hip,tailored,.155,.46,.17,0,-.42,0,m(p.skirt ? p.skin : p.bottom));
      figurine(hip,porcelain,.17,.079,.217,0,-.42,-.02,m(p.skirt ? '#473d42' : '#ece3d7'));
    }
    body.add(hip); legs.push(hip);
  }
  const coat = p.outfit === 'labcoat';
  if (voxel) box(body,null,.44,.46,.26,0,.395,0,m(p.top));
  else figurine(body, tailored, 0.45, 0.45, 0.26, 0, 0.42, 0, m(p.top));
  if (p.cut === 'sweep') {
    box(body,null,.39,.11,.28,0,.755,.034,m('#3c66ad'));
    for (const side of [-1,1]) box(body,null,.016,.10,.018,side*.046,.703,-.135,m('#e7e4d8'));
  } else if (p.cut === 'crop') {
    box(body,null,.13,.32,.024,0,.52,-.135,m('#f6e9cc'));
  } else if (p.cut === 'waves') {
    box(body,null,.444,.045,.267,0,.65,0,m('#d7e6ca'));
  }
  if (p.skirt) { box(body,null,.45,.13,.28,0,.36,0,m(p.bottom)); box(body,null,.48,.11,.30,0,.26,0,m(p.bottom)); }
  if (p.hairStyle==='long') {
    for (const side of [-1,1]) box(body,null,.077,.085,.024,side*.04,.75,-.14,m('#8494a6')).rotation.z=side*.48;
  } else if (p.hairStyle==='ponytail') {
    box(body,null,.12,.34,.026,0,.51,-.135,m('#f7e8d6'));
  } else if (coat) {
    box(body,null,.12,.30,.025,0,.54,-.135,m('#588e94'));
  }
  if (coat) box(body, null, 0.44, 0.24, 0.26, 0, 0.22, 0, m(p.top));            // 白衣の裾
  if (p.outfit === 'suit') {                                                       // シャツとネクタイ
    box(body, null, 0.12, 0.3, 0.01, 0, 0.54, -0.125, m('#f4f4f4'));
    box(body, null, 0.05, 0.24, 0.012, 0, 0.56, -0.132, m('#c0504d'));
  }
  if (coat) box(body, null, 0.03, 0.42, 0.01, 0, 0.42, -0.125, m('#d6d8dc'));    // 白衣の合わせ
  for (const s of [-1, 1]) {
    const sh = new THREE.Group(); sh.position.set(s * (voxel ? .236 : .28), 0.8, 0);
    if (voxel) {
      box(sh,null,.14,.29,.18,0,-.255,0,m(p.top));
      box(sh,null,.108,.10,.13,0,-.35,0,m(p.skin));
    } else {
      figurine(sh, tailored, 0.15, 0.32, 0.17, 0, -0.32, 0, m(p.top));
      box(sh, null, 0.12, 0.08, 0.13, 0, -0.4, 0, m(p.skin));
    }
    body.add(sh); arms.push(sh);
  }
  const head = new THREE.Group(); head.position.y = 0.84; body.add(head);
  head.scale.setScalar(voxel ? 1.39 : 1.18);
  if (p.cut === 'kino') kinoPortrait(head,body,p,m);
  else if (p.cut === 'moon') moonPortrait(head,body,p,m);
  else if (p.cut === 'blue') bluePortrait(head,body,p,m);
  else if (p.cut === 'cj') cjPortrait(head,body,p,m);
  else if (male) malePortrait(head,p,m); else femalePortrait(head,p,m);
  return { kind: 'human', root, body, legs, arms, head, bodyZ: 0, typeBase: 1.15, sitDy: 0, lieDy: 0, lieDz: 0, lieRot: Math.PI };
}

// Shared rounded geometry for office props.
const plush = new THREE.SphereGeometry(.5, 16, 12);
function kittenFace(head,p,m,w,h,d) {
  const v=(x,y,z,a,b,c,color)=>box(head,null,a*w/20,b*h/20,c*d/20,x*w/20,y*h/20,z*d/20,m(color));
  const white=p.name==='cat-white', gray=p.name==='cat-gray', black=p.name==='cat-black';
  v(0,2,0,20,14,16,p.coat);v(0,16,.35,17,1.8,14,p.coat);v(0,.5,-.4,17,3,14,p.coat);
  for(const s of [-1,1]) {
    // Upright, tufted, wide-set or folded ears change the outline even in silhouette.
    const base=s*(gray?8.1:7.3),rise=black?1.35:white?1.06:1;
    if(gray){v(base,15,.4,6.3,3.7,6,p.coat);v(base+s*1.3,14,-2,4.7,3.3,3.2,p.coat);v(base+s*2.2,13,-2.5,2.7,2.5,2.9,p.stripes);}
    else {for(let i=0;i<3;i++)v(base+s*i*.45,15.2+i*2.15*rise,-.2,6-i*1.85,2.4*rise,5-i*.7,p.coat);v(base+s*.3,16.1,-2.72,3.5,2,.54,black?'#aa7d8a':'#e4a6a6');}
    if(white){v(s*9.7,4,0,2.8,6,12,p.light);v(s*10.8,6,-.5,2.1,2.8,10,p.light);}
    const x=s*5;v(x,7.4,-8.18,3.5,4.1,.62,'#353038');v(x,7.5,-8.55,3.1,3.35,.35,p.eye);
    v(x,8,-8.78,1.3,2.8,.25,'#3b3237');v(x-.68,10.1,-8.93,.95,.9,.23,'#fff8e9');
    v(s*1.55,3.7,-8.48,3.4,2.55,1.8,p.light);
    const whisker=black?'#998c96':white?'#b7a6aa':'#856c68';
    v(s*8.3,5.6,-8.38,4.2,.38,.5,whisker);v(s*8.6,4.45,-8.33,3.35,.34,.45,whisker);
    if(p.stripes){v(s*8.55,9.1,-8.18,2.1,.9,.46,p.stripes);v(s*3,13.85,-8.18,1.45,2.4,.46,p.stripes);}
  }
  if(p.stripes)v(0,12.8,-8.18,1.55,3.6,.48,p.stripes);
  v(0,5.5,-9.55,2.05,1.25,.85,black?'#c899a2':'#d78e91');v(0,5,-9.57,.86,.65,.8,'#ba7e82');
}
function puppyFace(head,p,m,hw,hh,hd) {
  const w=hw*1.32,h=hh*1.28,d=hd*1.16;
  // Normalised face grid; snout depth and ear silhouette carry the breed.
  const v=(x,y,z,a,b,c,color)=>box(head,null,a*w/20,b*h/20,c*d/20,x*w/20,y*h/20,z*d/20,m(color));
  const floppy=p.ears==='floppy',big=p.ears==='big',fold=p.ears==='small';
  v(0,1,0,20,16,16,p.coat);v(0,17,.4,17,1.6,14,p.coat);v(0,0,-.4,16,2,14,p.coat);
  const depth=floppy?10:fold?3.8:5.2, width=fold?6.5:4.7, nose=-8-depth;
  if(big){v(0,9,-8.1,2.2,8,.6,p.light);v(0,16,-5.8,2.5,1.6,5,p.light);}
  if(fold)v(5.2,7.5,-8.1,7,7,.65,p.earColor);
  for(const s of [-1,1]) {
    v(s*5.4,8.25,-8.6,2.75,3.6,.9,'#332c30');v(s*5.4,8.25,-9.1,2.3,1,.45,'#61483e');v(s*5.4-.55,10.6,-9.2,.9,.85,.46,'#fff6df');
    if(floppy||p.name==='shiba')v(s*5.6,13.1,-8.25,2.9,1.35,.6,p.light);
    v(s*width*.45,3,-8-depth/2+.1,width,4.9,depth+.6,p.light);
    if(floppy) {v(s*10,4,0,4.8,12.5,9,p.earColor);v(s*10.4,1,1,4.3,5.4,7,p.earColor);v(s*10.4,-.5,1.4,3.3,2.2,5.5,p.earColor);}
    else if(fold){v(s*9.2,15,0,6,4,7,p.earColor);v(s*11.3,12.8,-1,3.1,4,5,p.earColor);}
    else {const k=big?1.36:1;for(let i=0;i<3;i++)v(s*(6.7+i*.55),16+i*2.4*k,-.3,(6-i*1.65)*k,2.6*k,5-i*.65,p.earColor);v(s*7.25,17,-3,3*k,2.5*k,.55,'#c38070');}
  }
  v(0,6,nose,4,2.6,1.65,'#322a2c');v(-.8,7.5,nose-.87,1.15,.55,.25,'#80665e');
  if(fold||big)v(.55,2,nose+.25,2.5,2.15,1.1,'#db8e88');
}
function buildQuad(p) {
  const dog=p.ears!=='cat';
  const mm = {}, m = (c) => (mm[c] ??= new THREE.MeshLambertMaterial({color:c}));

  const coat = m(p.coat), light = m(p.light);
  const root = new THREE.Group(), scaled = new THREE.Group(); scaled.scale.setScalar(ANIMAL_SCALE); root.add(scaled);
  const { len, h, w, legH, legW } = p;
  const legs = [], arms = [];
  const legX = w * 0.36 - legW * 0.4;
  // 後ろ脚（root に付ける。座っても床・座面に残る）
  for (const s of [-1, 1]) {
    const hip = new THREE.Group(); hip.position.set(s * legX, legH, len * 0.36);
    box(hip,null, legW, legH + h*.25, legW, 0, -legH, 0, coat);
    if (dog) box(hip,null,legW*1.23,legW*.72,legW*1.58,0,-legH,-legW*.19,p.socks ? light : coat);
    scaled.add(hip); legs.push(hip);
  }
  // 体（腰を軸に起き上がる）
  const body = new THREE.Group(); const bodyZ = len * 0.42; body.position.set(0, legH, bodyZ); scaled.add(body);
  box(body,null, w*1.05, h, len, 0, 0, -len / 2, coat);
  if (p.chest) {if(dog) box(body,null,w*.72,h*.81,len*.12,0,h*.08,-len*.96,light);else mesh(body, plush, light, w*.72,h*.81,len*.27,0,h*.43,-len*.92);}
  if (p.stripes) for(let i=0;i<3;i++) box(body,null,w*1.058,h*(.18+i*.035),.038,0,h*(.83-i*.035),-len*(.24+i*.23),m(p.stripes));
  for (const s of [-1, 1]) {
    const sh = new THREE.Group(); sh.position.set(s * legX, 0.02, -len + legW * 0.9);
    box(sh,null, legW, legH + 0.02 + h*.25, legW, 0, -legH - 0.02, 0, coat);
    if (dog) box(sh,null,legW*1.23,legW*.72,legW*1.58,0,-legH-.02,-legW*.19,p.socks ? light : coat);
    body.add(sh); arms.push(sh);
  }
  // しっぽ
  const tail = new THREE.Group(); tail.position.set(0, h * 0.75, 0); body.add(tail);
  switch (p.tail) {
    case 'curl':
      box(tail,null,.09,.09,.14,0,-.03,.045,coat);box(tail,null,.09,.14,.08,0,.04,.08,coat);
      box(tail,null,.09,.08,.16,0,.14,.035,coat);box(tail,null,.085,.08,.075,0,.09,-.035,light);break;
    case 'long':
      // Compact stepped hook; the white cat has a broader plume.
      {const t=p.name==='cat-white'?.091:.062;
       box(tail,null,t,t,.14,0,-.02,.056,coat);
       box(tail,null,t,.12,t,0,.025,.105,coat);box(tail,null,t,.11,t,.022,.134,.105,coat);
       box(tail,null,t*1.3,.066,t,.052,.225,.105,p.stripes?m(p.stripes):coat);
       box(tail,null,t,.058,t,.09,.202,.104,p.stripes?m(p.stripes):coat);}
      break;
    case 'thin': {
      const base = new THREE.Group(); base.rotation.x = -0.35; tail.add(base);
      box(base, null, 0.04, 0.04, 0.28, 0, -0.02, 0.13, coat);
      break;
    }
    default: box(tail, null, 0.06, 0.06, 0.05, 0, -0.02, 0.02, coat);   // stub
  }
  // 頭（体の前、少し上）
  const [hw, hh, hd] = p.head;
  const head = new THREE.Group(); head.position.set(0, h * 0.55, -len - hd * 0.3); body.add(head);
  head.scale.setScalar(1.16);
  if (p.ears === 'cat') {
    kittenFace(head,p,m,hw,hh,hd);
  } else {
    puppyFace(head,p,m,hw,hh,hd);
  }
  return {
    kind: 'quad', dog, root, body, legs, arms, head, bodyZ, longBody: len > 0.7,
    typeBase: 0.15, tail,
    // 座面（高さ 0.5）にお尻が乗る高さ
    sitDy: 0.43 - legH * ANIMAL_SCALE,
    // ベッドでは、背中が布団（上面 0.76）の下に収まる高さに伏せ、頭が布団の端から出て枕に乗るよう前へずらす
    lieDy: LIE_BACK_TOP - (h + legH) * ANIMAL_SCALE - BED_LIE_Y,
    lieDz: LIE_HEAD_Z - ANIMAL_SCALE * (-0.58 * len - 0.3 * hd) - BED_LIE_DZ, lieRot: 0,
  };
}

function buildFigure(presetIndex) {
  const p = PRESETS[((presetIndex % PRESETS.length) + PRESETS.length) % PRESETS.length];
  return p.kind === 'quad' ? buildQuad(p) : buildHuman(p);
}

function makeCharacter(presetIndex) {
  const c = buildFigure(presetIndex);
  c.root.traverse((o) => { if (o.isMesh) { o.castShadow = true; o.receiveShadow = true; } });
  c.zzz = zzzSprites();
  c.grawlix = grawlixSprites();
  if (c.kind === 'human') {   // コーヒーのカップ（右手。持っているときだけ見せる）
    c.mug = new THREE.Mesh(cylinder(1, 1, 10), lambert('#f4f4f4'));
    c.mug.scale.set(0.055, 0.11, 0.055); c.mug.position.set(0, -0.45, -0.05); c.mug.rotation.x = -MUG_ARM; c.mug.visible = false;
    c.arms[1].add(c.mug);
  }
  c.presetIndex = presetIndex;
  scene.add(c.root);
  return c;
}
const disposeCharacter = (c) => scene.remove(c.root, ...c.zzz, ...c.grawlix.map((g) => g.s));
function poseStand(c) {
  c.body.rotation.set(0, 0, 0); c.body.scale.set(1, 1, 1); c.head.rotation.set(0, 0, 0);
  c.legs.forEach((l) => l.rotation.set(0, 0, 0)); c.arms.forEach((a) => a.rotation.set(0, 0, 0));
  c.body.position.z = c.bodyZ;
  if (c.tail) c.tail.visible = true;
  c.root.position.y = 0;
}
function poseSit(c) {
  poseStand(c);
  c.legs.forEach((l) => (l.rotation.x = Math.PI / 2));
  c.arms.forEach((a) => (a.rotation.x = c.typeBase));
  // お座りして、前脚をキーボードへ。胴の長い犬は立ち上がりすぎないよう浅く
  if (c.kind === 'quad') {
    c.body.rotation.x = c.longBody ? 0.75 : 1.2; c.body.position.z = c.legs[0].position.z;
    // 首はパソコンへ向ける（胴を起こした分だけ戻し、少しうつむく）。ダックスは胴が長いので起こしたままが面白い（マスター指定 2026-11-28）
    if (!c.longBody) c.head.rotation.x = -c.body.rotation.x + SIT_HEAD_TILT;
  }
}
function poseLie(c) {
  poseStand(c);
  if (c.kind === 'quad') {   // 伏せて、脚をたたむ
    c.legs.forEach((l) => (l.rotation.x = -1.3)); c.arms.forEach((a) => (a.rotation.x = 1.3)); c.head.rotation.x = 0.15;
    if (c.tail) c.tail.visible = false;   // 布団の中
  } else c.body.rotation.x = Math.PI / 2;
}
// ============================================================
// 状態 → 居場所（マスター指定 2026-12-08。以前は、手が空いていれば寝る・散歩・談笑・本・ホワイトボードなどを気ままに選んでいた）
//   作業中（動いている・動き終わって 20 秒以内）: 自分のデスクで仕事（画面はコーディング）
//   手が空いていて未読がある: 8 割は自分のデスクでメール・文章を書く（画面はメール・文章）、2 割でコーヒーを入れに行く（人だけ）か
//     ソファで休む。作業が来たら、何をしていてもすぐデスクへ向かう
//   手が空いていて未読が無い: 仮眠室の自分のベッドで寝る
//   歩く道は、床の上の決まった点（NODES）を結んだ線（EDGES）だけ。家具・仮眠室のガラスを横切らない
// ============================================================
const people = new Map();
let reduced = false, paused = false, firstSet = true, dirty = true, lastTime = 0;
let simT = 0;   // 手が空いているときの過ごし方を決める時計（秒）。描いているあいだと、止めていた分（catchUp）だけ進む
const defaultPreset = id => { const named=PRESETS.findIndex(p=>p.agent===id); return named<0 ? hashId(id)%16 : named; };
const hashId = (id) => { let h = 0; for (const ch of id) h = (h * 31 + ch.codePointAt(0)) | 0; return Math.abs(h); };
const V = (x, z) => new THREE.Vector3(x, 0, z);
const rand = (a, b) => a + Math.random() * (b - a);

// --- 床の上の点（x, z）
const SOFA = { x: 3.6, z: 1.7, seatZ: 1.78, seatY: 0.14, seats: [3.08, 4.12] };   // z は 2 列の部屋の値（1 列なら plan.shift を足す）
const COFFEE_X = [-1.25, -0.7, -0.15, 0.4], COFFEE_Z = -6.45;
let NODES = {}, LINKS = {};
/** 今の部屋の、歩く点と道を作る。 */
function buildPaths() {
  const loungeZ = 2.5 + plan.shift, n = plan.count;
  NODES = {
    oa0: V(AISLE.officeX, desks[0].stand.z), oa1: V(AISLE.officeX, plan.aisleEnd),         // デスクの島の右の通路
    F: V(DOOR.x, plan.frontZ), ND: V(DOOR.x, plan.napZ), NA: V(AISLE.napX, plan.napZ),     // 手前の通路・仮眠室の出入口・仮眠室の通路
    bs0: V(AISLE.napX, beds[0].stand.z), bs1: V(AISLE.napX, plan.bedAisleEnd),             // ベッドの足元（2 台で 1 つ）
    ca: V(AISLE.officeX, -6.4), G0: V(AISLE.officeX, -5.9),                                // 給湯の前の通路
    SL: V(1.5, loungeZ), s0: V(SOFA.seats[0], loungeZ), s1: V(SOFA.seats[1], loungeZ),     // ラウンジ（ソファの前）
  };
  desks.forEach((d, i) => (NODES[`d${i}`] = d.stand.clone()));
  COFFEE_X.forEach((x, i) => (NODES[`c${i}`] = V(x, COFFEE_Z)));
  const edges = [
    // 机の列ごとに、右の通路へ
    ...(n > 1 ? [['d0', 'd1'], ['d1', 'oa0']] : [['d0', 'oa0']]),
    ...(n > 3 ? [['d2', 'd3'], ['d3', 'oa1']] : n > 2 ? [['d2', 'oa1']] : []),
    ['oa0', 'oa1'], ['oa0', 'F'], ['oa1', 'F'],
    ['oa0', 'G0'], ['G0', 'ca'], ['ca', 'c3'], ['c3', 'c2'], ['c2', 'c1'], ['c1', 'c0'],
    ['F', 'ND'], ['ND', 'NA'], ['NA', 'bs1'], ['bs1', 'bs0'],
    ['oa1', 'SL'], ['SL', 's0'], ['s0', 's1'],
  ];
  LINKS = {};
  for (const [a, b] of edges) { (LINKS[a] ??= []).push(b); (LINKS[b] ??= []).push(a); }
}
// いちばん短い道（点の名前の並び。a を含まない）
function pathBetween(a, b) {
  if (a === b) return [];
  const dist = { [a]: 0 }, prev = {}, open = new Set([a]);
  while (open.size) {
    let u = null;
    for (const n of open) if (u === null || dist[n] < dist[u]) u = n;
    open.delete(u);
    if (u === b) break;
    for (const v of LINKS[u] ?? []) {
      const d = dist[u] + NODES[u].distanceTo(NODES[v]);
      if (dist[v] === undefined || d < dist[v]) { dist[v] = d; prev[v] = u; open.add(v); }
    }
  }
  const out = [];
  for (let n = b; n !== a; n = prev[n]) { if (n === undefined) return []; out.unshift(n); }
  return out;
}

// --- 居場所（spot）
const spotDesk = (slot) => ({ kind: 'desk', node: `d${slot}` });
const spotBed = (slot) => ({ kind: 'bed', node: slot < 2 ? 'bs0' : 'bs1' });
const spotSofa = (k) => ({ kind: 'sofa', node: `s${k}`, seat: k });
const spotCoffee = (k) => ({ kind: 'coffee', node: `c${k}` });
// 埋まっている席（エージェントの id）
const held = { sofa: [null, null], coffee: [null, null, null, null] };
// 手が空いていて未読がある（起きている）
const roaming = (p) => !p.agent.working && !!p.agent.roam;
// 手が空いているときに、デスクを選ぶ割合と休む割合（マスター指定 2026-12-08: 8 割はメールの机、2 割でコーヒーかソファ）
const DESK_WEIGHT = 8, BREAK_WEIGHT = 2;

function placeAt(p, spot) {
  const c = p.c;
  // 姿勢を先に決めてから置く（姿勢を戻すときに高さを 0 に戻すので、逆だとベッドの中に沈む）
  if (spot.kind === 'desk') { poseSit(c); p.headBase = c.head.rotation.x; c.root.position.copy(desks[p.slot].seat); c.root.position.y += c.sitDy; c.root.rotation.y = 0; }
  else if (spot.kind === 'bed') {
    poseLie(c); c.root.position.copy(beds[p.slot].lie);
    c.root.position.y += c.lieDy; c.root.position.z += c.lieDz; c.root.rotation.y = c.lieRot;
  } else if (spot.kind === 'sofa') {
    if (c.kind === 'quad') {
      // 動物はソファの上で伏せる（お座りは脚の角度が不自然だった。マスター指摘 2026-11-28）。座面の長い方に体を沿わせ、頭は肘掛けの方へ。
      // 高さは座面（上面 0.57）に腹が乗るところ（座ったときと同じく、脚の長さ = 0.43 - sitDy で決まる）
      poseLie(c); if (c.tail) c.tail.visible = true;
      c.root.position.set(SOFA.seats[spot.seat], SOFA.seatY + c.sitDy, SOFA.seatZ + plan.shift);
      c.root.rotation.y = spot.seat === 0 ? Math.PI / 2 : -Math.PI / 2;
    } else {
      // 人はソファに座る（ローテーブルの方を向き、手をひざに）
      poseSit(c); c.arms.forEach((a) => (a.rotation.x = 0.35));
      c.root.position.set(SOFA.seats[spot.seat], SOFA.seatY + c.sitDy, SOFA.seatZ + plan.shift); c.root.rotation.y = Math.PI;
    }
  } else {
    poseStand(c); const n = NODES[spot.node]; c.root.position.set(n.x, 0, n.z);
    if (spot.kind === 'coffee') c.root.rotation.y = 0;   // カウンターを向く
  }
  p.place = spot.kind; p.at = spot.node; p.spot = spot; p.walk = null; refreshFurniture();
}
// [spot] へ歩く。歩いている途中なら、来た点へ戻ってから道を選び直す
function goTo(p, spot) {
  const points = [], nodes = [];
  let origin;
  if (p.walk) {
    const w = p.walk;
    origin = w.nodes[w.i - 1] ?? w.nodes[w.i];
    points.push(p.c.root.position.clone().setY(0)); nodes.push(null);
    points.push(NODES[origin].clone()); nodes.push(origin);
  } else {
    origin = p.at;
    if (origin === spot.node) { placeAt(p, spot); return arrived(p); }
    poseStand(p.c); p.c.root.position.copy(NODES[origin]);
    points.push(NODES[origin].clone()); nodes.push(origin);
  }
  for (const n of pathBetween(origin, spot.node)) { points.push(NODES[n].clone()); nodes.push(n); }
  if (points.length < 2) { placeAt(p, spot); return arrived(p); }
  // 同じ道を同時に歩いても重ならないよう、人ごとに少し横にずれた所を歩く（最後の点は席そのもの）
  const lane = LANES[p.slot % LANES.length];
  for (let k = 1; k < points.length - 1; k++) { points[k].x += lane[0]; points[k].z += lane[1]; }
  // 仕事に向かうときだけ速く歩く（マスター指定 2026-11-28）
  const speed = spot.kind === 'desk' && p.agent.working ? WALK_SPEED : STROLL_SPEED;
  p.walk = { points, nodes, i: 1, target: spot, phase: p.walk?.phase ?? 0, speed };
  p.place = 'walking'; refreshFurniture();
}
// 着いたとき: 過ごす時間を決める（どれも 最短 〜 最短 + 10 秒まで。マスター指定 2026-11-29）
function arrived(p) {
  const kind = p.place;
  if (kind === 'desk') {
    // 座るたびに（未読で座ったまま続けるときも）画面を選び直す。直前と同じものは選ばない。作業中は作業が終わるまで同じ画面
    const pool = DESK_SCREENS.filter((k) => k !== p.screen);
    p.screen = pool[Math.floor(Math.random() * pool.length)];
    if (p.headBase !== undefined) p.c.head.rotation.x = p.headBase;   // Web 会議でうなずいていた首を戻す
    p.until = p.agent.working ? Infinity : simT + rand(40, 50);
    refreshFurniture();
    return;
  }
  if (p.agent.working || kind === 'bed') { p.until = Infinity; return; }   // 寝ている人は未読が来るまでベッドに
  else if (kind === 'sofa') p.until = simT + rand(30, 40);
  else if (kind === 'coffee') p.until = simT + rand(5, 8);
  else p.until = simT;
}
function walkingTo(p, kind) { return !!p.walk && p.walk.target.kind === kind; }
// 席を空ける
function release(p) {
  const id = p.agent.id;
  held.sofa = held.sofa.map((v) => (v === id ? null : v));
  held.coffee = held.coffee.map((v) => (v === id ? null : v));
}
function weighted(options) {
  let sum = 0; for (const [, w] of options) sum += w;
  let r = Math.random() * sum;
  for (const [k, w] of options) { if ((r -= w) < 0) return k; }
  return options[options.length - 1][0];
}
// 未読があって手が空いている人の次の過ごし方を選ぶ: デスク 8 割、休む（コーヒー・ソファ）2 割。休むのは直前と同じものを選ばない
function chooseNext(p) {
  const was = p.place;
  release(p);
  p.mug = was === 'coffee';   // コーヒーを入れたら、次の過ごし方のあいだカップを持っている（デスクでは机に置く）
  const free = (list) => { const k = list.flatMap((v, i) => (v === null ? [i] : [])); return k.length ? k[Math.floor(Math.random() * k.length)] : -1; };
  const freeSofa = free(held.sofa), freeCoffee = free(held.coffee);
  const breaks = [];
  if (freeSofa >= 0 && was !== 'sofa') breaks.push('sofa');
  if (p.c.kind === 'human' && freeCoffee >= 0 && was !== 'coffee' && !p.mug) breaks.push('coffee');
  const pick = weighted([['desk', DESK_WEIGHT], ...breaks.map((k) => [k, BREAK_WEIGHT / breaks.length])]);
  if (pick === 'sofa') { held.sofa[freeSofa] = p.agent.id; goTo(p, spotSofa(freeSofa)); }
  else if (pick === 'coffee') { held.coffee[freeCoffee] = p.agent.id; goTo(p, spotCoffee(freeCoffee)); }
  else if (was === 'desk') arrived(p);   // 続けてデスク: 座ったまま
  else goTo(p, spotDesk(p.slot));
}
// 画面のコマ送り（update が進める時計。秒）
let screenClock = 0;
function paintDesk(d, i, now) {
  const t = reduced ? SCREEN_STILL_T : now - d.since;
  d.canvases.forEach((c, k) => paintScreen(c, d.mode, i, k === 1, t));
  d.paintedAt = now; dirty = true;
}
function refreshFurniture() {
  desks.forEach((d) => { d.on = false; d.mode = 'code'; }); beds.forEach((b) => (b.used = false));
  for (const p of people.values()) {
    if (p.place === 'desk') { const d = desks[p.slot]; d.on = true; d.mode = p.screen ?? 'code'; }
    if (p.place === 'bed') beds[p.slot].used = true;
  }
  desks.forEach((d, i) => {
    d.screens.forEach((s) => (s.visible = d.on));
    // 画面が替わったら、頭から描き直す（消えている画面は描かない）
    // 座った瞬間に真っ白にならないよう、少し進んだ所（[SCREEN_HEAD_START] 秒）から始める
    if (d.on && d.shown !== d.mode) { d.shown = d.mode; d.since = screenClock - SCREEN_HEAD_START; paintDesk(d, i, screenClock); }
    if (!d.on) d.shown = null;
    d.glow.intensity = d.on ? d.glow.userData.on * theme.night : 0;
  });
  beds.forEach((b) => { b.blanket.position.y = b.used ? 0.7 : 0.49; b.blanket.scale.y = b.used ? 0.12 : 0.06; });
  invalidate();
}
function setAgents(all) {
  // 止まっているあいだに届いた状態は、それまでに向かっていた所へ経った時間の分だけ進めてから当てる
  if (!running()) catchUp(true);
  const list = all.slice(0, SEATS), seen = new Set();   // タブと同じ並び・同じ 4 体
  // 机とベッドは人数分。人数が変わったら部屋を組み直し、全員を歩かせずに新しい席へ置く
  if (list.length && useRoom(list.length)) {
    const staying = new Set(list.map((a) => a.id));
    for (const [id, p] of people) {
      release(p); p.place = null; p.walk = null;   // 前の部屋の席と道は、もう無い
      if (!staying.has(id)) { disposeCharacter(p.c); people.delete(id); }
    }
  }
  list.forEach((agent, index) => {
    seen.add(agent.id);
    const preset = (Number.isInteger(agent.preset) ? agent.preset : defaultPreset(agent.id)) % PRESETS.length;
    let p = people.get(agent.id);
    if (p && p.c.presetIndex !== preset) { release(p); disposeCharacter(p.c); people.delete(agent.id); p = null; }
    if (!p) { p = { c: makeCharacter(preset), agent, slot: index, place: null, walk: null, at: null, until: 0, mug: false }; people.set(agent.id, p); }
    const slotChanged = p.slot !== index;
    p.agent = agent; p.slot = index;
    const working = !!agent.working;
    if (firstSet || reduced || p.place === null || slotChanged) {
      // 開いた最初・動きを止める設定・並びや人数が変わった: 歩かずに置く（仕事中・未読ありはデスク、それ以外はベッド）
      release(p); p.mug = false;
      placeAt(p, working || roaming(p) ? spotDesk(index) : spotBed(index));
      arrived(p);
    } else if (working) {
      if (p.place === 'desk') { p.until = Infinity; if (p.headBase !== undefined) p.c.head.rotation.x = p.headBase; }
      else if (!walkingTo(p, 'desk')) { release(p); p.mug = false; goTo(p, spotDesk(index)); }
    } else if (roaming(p)) {
      if (p.place === 'bed' || walkingTo(p, 'bed')) chooseNext(p);          // 未読が来た: 起きる
      else if (p.place === 'desk' && p.until === Infinity) arrived(p);      // 仕事が終わった: そのままメールの机へ
    } else if (p.place !== 'bed' && !walkingTo(p, 'bed')) {
      // 未読が無くなった・仕事が終わった: ベッドへ戻って寝る
      release(p); p.mug = false; goTo(p, spotBed(index));
    }
  });
  for (const [id, p] of people) if (!seen.has(id)) { release(p); disposeCharacter(p.c); people.delete(id); }
  firstSet = false; refreshFurniture();
}
/**
 * 光の時刻を決める。[mode] は 'auto'（端末の今の時刻に合わせ、1 分ごとに移り変わる）・'morning'（[MORNING_HOUR]）・
 * 'night'（[NIGHT_HOUR]）。[hour]（0〜24 の時。分は小数）を渡せばその時刻に決める（記録の再生）。前の口（dark）も受け付ける。
 * 夜らしいか（明かりが半分以上点いている）を返す。
 */
let autoTimer = 0, autoSky = false;
const clockHour = () => { const d = new Date(); return d.getHours() + d.getMinutes() / 60; };
/** 自動のとき、今の時刻の光に合わせ直す（止めていたあいだに時間が経っていても、再開したその場で追いつく）。 */
function refreshAutoSky() { if (autoSky) applySky(clockHour()); }
function setTheme({ mode, hour, dark } = {}) {
  clearInterval(autoTimer); autoTimer = 0;
  autoSky = mode === 'auto' && !Number.isFinite(hour);
  if (autoSky) {
    autoTimer = setInterval(refreshAutoSky, 60_000);
    return applySky(clockHour());
  }
  const h = Number.isFinite(hour) ? hour : mode === 'night' || dark === true ? NIGHT_HOUR : mode === 'morning' || dark === false ? MORNING_HOUR : 12;
  return applySky(h);
}
function applySky(h) {
  // 窓の外は 5 分刻みで描き直す（細かく変えても見分けられない）
  const key = String(Math.round(h * 12));
  if (key === themeKey) return theme.night >= 0.5;
  themeKey = key;
  theme = skyAt(h);
  scene.background = new THREE.Color(theme.bg);
  hemi.color.set(theme.hemiSky); hemi.groundColor.set(theme.hemiGround); hemi.intensity = theme.hemi;
  sun.intensity = theme.sun; sun.color.set(theme.sunColor); sun.position.set(theme.sunX, theme.sunY, 16);
  windowMat.map?.dispose(); windowMat.map = windowTexture(theme); windowMat.needsUpdate = true;
  mat('lampShade').emissive.set('#ffb45c'); mat('lampShade').emissiveIntensity = 0.8 * theme.night;
  nightLights.forEach((l) => (l.intensity = l.userData.on * theme.night));   // 消さずに強さで変える（数を変えると描き直しの準備で引っかかる）
  refreshFurniture();
  onSky?.(theme.night >= 0.5);
  return theme.night >= 0.5;
}
/** 夜らしさが変わるたびに呼ぶ（ページの背景を合わせる）。 */
let onSky = null;

// ============================================================
// 毎コマ
// ============================================================
const tmp = new THREE.Vector3();
const headBox = new THREE.Box3(), zzzAt = new THREE.Vector3(), screenRight = new THREE.Vector3(), screenUp = new THREE.Vector3();
const HEAD_BUBBLE_GAP = 0.2;    // 頭のてっぺんからアイコンの下端まで（マスター指定 2026-12-08: もう少し離す。以前は 0.08）
function update(dt, t) {
  simT += dt;
  screenClock = t;
  // 座っている席の画面を [SCREEN_FPS] で描き直す（動きを止める設定では描き直さない）
  if (!reduced) desks.forEach((d, i) => { if (d.on && t - d.paintedAt >= 1 / SCREEN_FPS) paintDesk(d, i, t); });
  for (const p of people.values()) {
    const c = p.c;
    if (p.walk && p.walk.wait > 0) {
      p.walk.wait -= dt;   // 歩き出す前の間（立ったまま）
    } else if (p.walk) {
      const w = p.walk, target = w.points[w.i];
      tmp.subVectors(target, c.root.position); tmp.y = 0;
      const dist = tmp.length(), step = w.speed * dt;
      if (dist <= step || reduced) {
        c.root.position.set(target.x, 0, target.z);
        if (++w.i >= w.points.length || reduced) { placeAt(p, w.target); arrived(p); continue; }
      } else {
        tmp.multiplyScalar(1 / dist);
        c.root.position.addScaledVector(tmp, step);
        c.root.rotation.y = Math.atan2(-tmp.x, -tmp.z);
        w.phase += dt * 9 * (w.speed / WALK_SPEED);   // ゆっくり歩くときは足の運びもゆっくり
        const s = Math.sin(w.phase) * 0.6;
        c.legs[0].rotation.x = s; c.legs[1].rotation.x = -s; c.arms[0].rotation.x = -s;
        c.arms[1].rotation.x = p.mug ? MUG_ARM : s;   // カップを持っている手は振らない
        c.root.position.y = Math.abs(Math.sin(w.phase)) * 0.04;
      }
    } else if (!reduced && p.place === 'desk') {
      // 仕事中は速く打つ。未読の画面は、読む間を挟みながらゆっくり打つ。Web 会議は打たずに、ときどきうなずく
      const mail = !p.agent.working, k = t * (mail ? 8 : 14) + p.slot;
      if (p.screen === 'meet') {
        c.arms[0].rotation.x = c.arms[1].rotation.x = c.typeBase;
        c.head.rotation.y = Math.sin(t * 0.3 + p.slot) * 0.08;
        c.head.rotation.x = (p.headBase ?? 0) + Math.pow(Math.max(0, Math.sin(t * 1.4 + p.slot * 2.1)), 6) * 0.2;
      } else {
        const typing = mail ? Math.max(0, Math.sin(t * 0.5 + p.slot * 1.9)) > 0.2 : true;
        const a = typing ? 0.12 : 0;
        c.arms[0].rotation.x = c.typeBase + Math.sin(k) * a; c.arms[1].rotation.x = c.typeBase + Math.sin(k + 1.7) * a;
        c.head.rotation.y = Math.sin(t * (mail ? 0.35 : 0.7) + p.slot) * (mail ? 0.2 : 0.12);
      }
    } else if (!reduced && p.place === 'bed') {
      c.body.scale.y = 1 + Math.sin(t * 2 + p.slot) * 0.015;
    } else if (!reduced && p.place === 'coffee') {
      c.arms[1].rotation.x = 1.1 + Math.sin(t * 3 + p.slot) * 0.08;   // コーヒーメーカーに手を伸ばす
    } else if (!reduced && p.place === 'sofa') {
      c.head.rotation.y = Math.sin(t * 0.5 + p.slot * 1.3) * 0.35;   // ぼんやり辺りを見回す
      if (p.mug && c.kind === 'human') c.arms[1].rotation.x = MUG_ARM + Math.max(0, Math.sin(t * 0.6 + p.slot)) * 0.5;   // ときどき飲む
    }
    // 手が空いている人は、過ごす時間が過ぎたら次へ
    if (!reduced && !p.walk && !p.agent.working && simT >= p.until) chooseNext(p);
    if (c.mug) c.mug.visible = !!p.mug && (p.walk !== null || p.place === 'sofa');
    c.head.getWorldPosition(tmp);
    const sleeping = p.place === 'bed';
    updateZzz(c, sleeping, t, p.slot);
    // 机で動いているあいだは、頭から記号（# @ $ …）がぶわーっと出る（マスター指定 2026-12-08: 吹き出しよりこちらがよい）。
    // そのあいだは吹き出しを出さない（下の bubbleState）
    // 記号は純粋なセッション稼働中だけ。ジョブ稼働中は座っていても時計のまま（マスター指定 2026-12-08）
    const grawlixOn = p.place === 'desk' && !p.walk && !!p.agent.session;
    updateGrawlix(c, grawlixOn, tmp, t, p.slot);
    // 吹き出し（マスター指定 2026-12-08）:
    //   セッションが動いていればコード、自動化（ジョブ）が動いていれば時計。どちらも机での仕事の印なので、椅子に座ってから PC の上に出す
    //   （歩いているあいだは出さない。マスター指摘: 座る前に出ていた）
    //   どちらでもなく未読があれば未読メール。本人の状態なので、頭の上に出して、コーヒーやソファへ移っても付いていく
    const desk = desks[p.slot];
    if (desk) {
      // 動き終わっても、机に残っている 20 秒（working）は、直前の仕事の吹き出しのまま。未読メールはそのあと（マスター指摘 2026-12-08:
      // 机へ歩いているあいだに終わると、座る前に未読に変わっていた）
      // セッション稼働中は吹き出しを出さない（記号で十分。マスター指定 2026-12-08: コードの吹き出しは要らない）。ジョブは時計
      const work = p.agent.session ? 'none' : p.agent.job ? 'clock' : null;
      if (work) p.lastWork = work;
      const shown = grawlixOn ? null : work ?? (p.agent.working ? (p.lastWork ?? 'none') : p.agent.roam ? 'mail' : null);
      desk.bubbleState = shown === 'none' ? null : shown;
      if (desk.bubbleState) {
        headBox.setFromObject(c.head);
        desk.bubbleAt = (desk.bubbleAt ?? new THREE.Vector3()).set((headBox.min.x + headBox.max.x) / 2, headBox.max.y + HEAD_BUBBLE_GAP, (headBox.min.z + headBox.max.z) / 2);
      }
    }
  }
  desks.forEach((d, i) => {
    const state = [...people.values()].some((p) => p.slot === i) ? d.bubbleState : null;
    if (!state && !d.bubble) return;
    const b = deskBubble(d);
    b.visible = !!state;
    if (!state) { d.hand.visible = false; return; }
    // 時計は長針を回す、封筒はときどき跳ねる。「アニメーションを削除」では止める
    const map = state === 'clock' ? iconTextures.clockFace : iconTextures.mail;
    if (b.material.map !== map) { b.material.map = map; b.material.needsUpdate = true; }
    b.position.copy(d.bubbleAt ?? d.top);
    if (state === 'mail' && !reduced) b.position.y += mailHop(t, i);
    const hand = d.hand;
    hand.visible = state === 'clock';
    if (hand.visible) {
      screenUp.set(0, 1, 0).applyQuaternion(camera.quaternion);
      hand.position.copy(b.position).addScaledVector(screenUp, iconWorld.h / 2);   // 文字盤の真ん中
      hand.material.rotation = reduced ? -1.2 : -(t / CLOCK_TURN_SECONDS) * Math.PI * 2;
    }
  });
}
// 頭の上から z を 1 文字ずつ、画面の真上へ立ちのぼらせる。昇るほど左右の揺れが大きく、文字は大きく、薄くなる（煙のように）。
// 「アニメーションを削除」では、縦に 3 文字を止めて出す
function updateZzz(c, on, t, slot) {
  if (!on) { c.zzz.forEach((s) => (s.visible = false)); return; }
  headBox.setFromObject(c.head);
  headBox.getCenter(zzzAt);
  screenRight.set(1, 0, 0).applyQuaternion(camera.quaternion); screenUp.set(0, 1, 0).applyQuaternion(camera.quaternion);
  const base = zzzAt.clone().addScaledVector(screenUp, 0.16).addScaledVector(screenRight, 0.06);
  c.zzz.forEach((s, k) => {
    let age, sway;
    if (reduced) {
      if (k >= 3) { s.visible = false; return; }
      age = 0.18 + k * 0.3; sway = 0;
    } else {
      const clock = t + slot * 0.9 + k * (ZZZ_LIFE / ZZZ_COUNT);
      age = (clock % ZZZ_LIFE) / ZZZ_LIFE;
      sway = Math.sin(clock * 1.7 + k * 2.1) * 0.1 * age;   // 昇るほど大きく揺れる
    }
    s.visible = true;
    s.position.copy(base).addScaledVector(screenUp, age * ZZZ_RISE).addScaledVector(screenRight, sway + age * 0.08);
    const size = 0.21 + age * 0.29;   // 出たときから大きめに（マスター指定 2026-12-08）
    s.scale.set(size, size, 1);
    s.material.rotation = reduced ? 0 : sway * 1.6;
    s.material.opacity = reduced ? 1 : Math.min(1, age / 0.12) * Math.min(1, (1 - age) / 0.45);
  });
}
function updateGrawlix(c, on, head, t, slot) {
  const life = GRAWLIX_SPAWN * GRAWLIX_SLOTS;
  c.grawlix.forEach((g, k) => {
    if (!on || (reduced && k > 0)) { g.s.visible = false; return; }
    if (reduced) {   // 動かさない: 1 つだけ止めて出す
      g.s.visible = true; g.s.material.map = glyphMaterial('#'); g.s.material.opacity = 1;
      g.s.scale.set(0.32, 0.32, 1); g.s.position.set(head.x + 0.32, head.y + 0.62, head.z); return;
    }
    const clock = t + slot * 0.21 + k * GRAWLIX_SPAWN, cycle = Math.floor(clock / life), age = clock - cycle * life;
    if (cycle !== g.cycle) {   // 新しく飛び出す: 記号と左右の位置を選び直す
      g.cycle = cycle;
      const r = rng(cycle * 31 + k * 7 + slot * 101);
      g.s.material.map = glyphMaterial(GRAWLIX[Math.floor(r() * GRAWLIX.length)]);
      g.s.material.rotation = (r() - 0.5) * 0.6;
      g.dx = (r() - 0.5) * 0.5;
    }
    const pop = Math.min(1, age / 0.12), fade = 1 - age / life;
    g.s.visible = true;
    g.s.material.opacity = pop * Math.min(1, fade * 2.2);
    const size = 0.22 + 0.1 * pop;
    g.s.scale.set(size, size, 1);
    g.s.position.set(head.x + 0.22 + g.dx, head.y + 0.48 + age * 0.75, head.z);
  });
}
const anyWalking = () => { for (const p of people.values()) if (p.walk) return true; return false; };
// 止まっていたあいだの時間に合わせる（マスター指定 2026-11-28）。止めた時刻を覚え、再開したとき（または止まっているあいだに
// 状態が届いたとき）に、経った秒数 × 歩く速さだけ道のりを進める。着いているはずなら行き先に置く。計算は再開の 1 回だけ
let stoppedAt = null;
function noteStopped() { if (stoppedAt === null) stoppedAt = performance.now(); }
function advanceWalk(p, seconds) {
  const wait = Math.min(p.walk.wait ?? 0, seconds); p.walk.wait = (p.walk.wait ?? 0) - wait;
  let left = p.walk.speed * (seconds - wait);
  const w = p.walk, pos = p.c.root.position;
  while (p.walk === w && left > 0) {
    const target = w.points[w.i];
    tmp.subVectors(target, pos); tmp.y = 0;
    const dist = tmp.length();
    if (dist <= left) {
      left -= dist; pos.set(target.x, 0, target.z);
      if (++w.i >= w.points.length) { placeAt(p, w.target); arrived(p); return; }
    } else {
      tmp.multiplyScalar(1 / dist);
      pos.addScaledVector(tmp, left); pos.y = 0;
      p.c.root.rotation.y = Math.atan2(-tmp.x, -tmp.z);
      left = 0;
    }
  }
}
// 止まっていたあいだの分を進める。[stillStopped] なら、続けて止まっているので数え直しの起点を今にする
function catchUp(stillStopped) {
  if (manual || stoppedAt === null) return;
  const now = performance.now(), seconds = (now - stoppedAt) / 1000;
  stoppedAt = stillStopped ? now : null;
  lastTime = now;   // 次のコマで同じ時間をもう一度進めない
  if (seconds <= 0 || reduced) return;
  for (const p of people.values()) if (p.walk) advanceWalk(p, seconds);
  simT += seconds;
  dirty = true;
}
// 次のコマは、描く必要があるときだけ予約する（CJ レビュー 2026-11-28）。止まっている（パネルが閉じている・アプリが裏・見えない）
// あいだと、動く物が無く描き直しも要らないあいだは予約しない。再開は schedule() で必ず入れ直す（setPaused(false)・
// 見えるようになった・状態が変わった＝invalidate）。止める条件にウィンドウのフォーカスは使わない（通知の欄を下ろしただけで止めない）
let rafId = 0;
// コマ送り（録画用。preview.step で 1 コマずつ進める）。このあいだは requestAnimationFrame で描かず、止めていた分も足さない
let manual = false, manualT = 0;
const running = () => !!hero && !!plan && !paused && !manual && !document.hidden;
function schedule() { if (!rafId && running()) rafId = requestAnimationFrame(frame); }
function invalidate() { dirty = true; schedule(); }
document.addEventListener('visibilitychange', () => { if (running()) { refreshAutoSky(); catchUp(false); schedule(); } else noteStopped(); });
function frame(now) {
  rafId = 0;
  if (!running()) return;
  const animating = !!shot || anyWalking() || (!reduced && people.size > 0);
  if (!animating && !dirty) return;
  // 動いている（または描き直しが要る）あいだは、次のコマを予約し続ける
  schedule();
  // 画面の更新（120Hz なら 8.3ms ごと）と少しずれても取りこぼさないよう、1.5ms の余裕を見る
  if (!dirty && FPS && now - lastTime < 1000 / FPS - 1.5) return;
  const dt = Math.min(0.1, (now - lastTime) / 1000 || 0);
  lastTime = now; update(dt, now / 1000);
  renderer.render(scene, shotCamera(now)); dirty = false;
  fpsCount++;
}
let fpsCount = 0;

// ============================================================
// 枠に合わせる（部屋が収まる大きさに寄せる。外側は壁と床で埋まる）
// ============================================================
// 寄り（1 で見せたい所がちょうど収まる。小さいほど寄る）。デスクとベッドを寄せたので、スマホでは前より約 1.3 倍大きい（マスター指定 2026-11-28）
let zoom = 1.04;
// 枠のうち、上に重なる部品（ステータスバー・閉じるボタン）がある分。部屋はその下に収める（CSS px = dp）
let insets = { top: 0, right: 0, bottom: 0, left: 0 };
function layout() {
  // 部屋ができるまでは何も描いていない黒い画面なので、隠しておく
  renderer.domElement.style.visibility = plan ? '' : 'hidden';
  if (!hero || !plan) return;
  const w = hero.clientWidth, h = hero.clientHeight;
  if (!w || !h) return;
  renderer.setSize(w, h, false);
  camera.updateMatrixWorld();
  let minX = Infinity, maxX = -Infinity, minY = Infinity, maxY = -Infinity;
  // 見せたい所（デスクとベッド）が使える所にちょうど収まる寄りを 1 とする。ラウンジ・壁・奥の棚は枠の端で切れてよい
  for (const [x0, x1, z0, z1, y1] of plan.focus) for (const x of [x0, x1]) for (const z of [z0, z1]) for (const y of [0, y1]) {
    tmp.set(x, y, z).applyMatrix4(camera.matrixWorldInverse);
    minX = Math.min(minX, tmp.x); maxX = Math.max(maxX, tmp.x); minY = Math.min(minY, tmp.y); maxY = Math.max(maxY, tmp.y);
  }
  // 部屋は、上に重なる部品を除いた所（使える所）の真ん中に、使える所に収まる大きさ × 寄りで置く。枠の残りも床と壁で埋まる
  const aw = Math.max(1, w - insets.left - insets.right), ah = Math.max(1, h - insets.top - insets.bottom);
  const cx = (minX + maxX) / 2, cy = (minY + maxY) / 2;
  const unit = (Math.max((maxX - minX) / aw, (maxY - minY) / ah) * zoom);   // 1 px あたりの長さ
  const fx = cx - ((insets.left - insets.right) / 2) * unit, fy = cy + ((insets.top - insets.bottom) / 2) * unit;
  Object.assign(camera, { left: fx - (w / 2) * unit, right: fx + (w / 2) * unit, top: fy + (h / 2) * unit, bottom: fy - (h / 2) * unit });
  camera.updateProjectionMatrix(); invalidate();
  refreshMailBubble();   // 寄りが変わったら、未読メールの吹き出しを画面の大きさで描き直す
}
const resizer = new ResizeObserver(() => layout());
// Keep the layout camera untouched: returning uses the exact current overview even after resize.
const followCam=camera.clone();
let shot=null;
function state(cam){const w=(cam.right-cam.left)/cam.zoom/2,h=(cam.top-cam.bottom)/cam.zoom/2;
 const center=new THREE.Vector3((cam.left+cam.right)/2,(cam.top+cam.bottom)/2,0).applyQuaternion(cam.quaternion).add(cam.position);
 return {pos:center,q:cam.quaternion.clone(),w,h};}
// 寄ったときの拡大率（全体の見え方に対する倍率。枠の大きさによらず同じ。マスター指定 2026-12-13。以前は写す幅を決め打ちして、スマホで約 3.5 倍）
const SHOT_ZOOM = 2;
// 寄るときも全体と同じ向きから見る（後ろへ回り込まない。こちらを向いて歩く姿もそのまま見える。マスター指定 2026-12-05）。
// 寄る先は体の真ん中（寝ているときは枕の上の頭）
function near(p){const r=p.c.root, bed=p.place==='bed';
 const target=r.position.clone().add(new THREE.Vector3(0,bed?.52:.6,bed?-.25:0));
 const q=camera.quaternion.clone(), pos=target.clone().add(camera.position);   // 全体の視点は原点を見ているので、その位置をずらす
 const aspect=hero.clientWidth/hero.clientHeight,w=state(camera).w/SHOT_ZOOM,h=w/aspect;
 pos.addScaledVector(new THREE.Vector3(0,1,0).applyQuaternion(q),(insets.top-insets.bottom)/hero.clientHeight*h);return {pos,q,w,h};}
// 寄り切ってから全体へ戻るまで（アプリのタブ・Web 版の一覧でエージェントを選んだとき。マスター指定 2026-12-13）
const SHOT_HOLD_MS = 4000;
// 押して見るとき、指を離してから全体へ戻り始めるまで（マスター指定 2026-12-13）
const PEEK_RELEASE_MS = 1000;
// 寄る・戻る動きの長さ（「アニメーションを削除」では一瞬で）
const shotDuration=()=>matchMedia('(prefers-reduced-motion: reduce)').matches?0:420;
// エージェントへ寄る（タブ・一覧で選んだとき）。hold は寄り切ってから全体へ戻るまで
function focusOn(id,hold=SHOT_HOLD_MS){if(!people.has(id))return;const now=performance.now();shot={id,from:state(shot?followCam:camera),start:now,back:false,hold};hero.dataset.focus=id;invalidate();}
// 押した所を全体の SHOT_ZOOM 倍にして見続ける（マスター指定 2026-12-13。以前は押した人へ寄って 4 秒で戻った）。
// 全体の見え方で指の下にある所を、拡大しても指の下に残す（虫眼鏡と同じ。全体の見え方からはみ出さない）。x, y は枠の左上からの CSS px
function peekPose(x,y){const W=hero.clientWidth,H=hero.clientHeight,base=state(camera),q=base.q;
 const right=new THREE.Vector3(1,0,0).applyQuaternion(q),up=new THREE.Vector3(0,1,0).applyQuaternion(q);
 const sx=THREE.MathUtils.clamp(2*x/W-1,-1,1),sy=THREE.MathUtils.clamp(1-2*y/H,-1,1),w=base.w/SHOT_ZOOM,h=base.h/SHOT_ZOOM;
 const pos=base.pos.clone().addScaledVector(right,sx*(base.w-w)).addScaledVector(up,sy*(base.h-h));
 return {pos,q:q.clone(),w,h};}
function peekAt(x,y){if(!hero||!hero.clientWidth||!hero.clientHeight)return;
 shot={peek:peekPose(x,y),from:state(shot?followCam:camera),start:performance.now(),back:false,held:true,releasedAt:0};delete hero.dataset.focus;invalidate();}
// 押したまま指を動かした。拡大する所を指に付いて動かす（寄り切ったあとは指にそのまま付く。マスター指定 2026-12-13）
function peekMove(x,y){if(!hero||!shot?.peek||!shot.held||!hero.clientWidth||!hero.clientHeight)return;shot.peek=peekPose(x,y);invalidate();}
// 指を離した（またはスワイプに変わった）。PEEK_RELEASE_MS 後に全体へ戻る
function peekEnd(){if(shot?.peek&&shot.held){shot.held=false;shot.releasedAt=performance.now();invalidate();}}
function shotCamera(now){if(!shot)return camera;
 const duration=shotDuration();
 if(!shot.back){
  const arrived=now-shot.start>=duration;
  const done=shot.peek?(!shot.held&&arrived&&now-shot.releasedAt>=PEEK_RELEASE_MS):(now-shot.start>=duration+shot.hold||!people.has(shot.id));
  if(done){shot.from=state(followCam);shot.start=now;shot.back=true;}}
 const goal=shot.back?state(camera):shot.peek??near(people.get(shot.id));let t=duration?Math.min(1,Math.max(0,(now-shot.start)/duration)):1;t=t*t*(3-2*t);
 if(shot.back&&t===1){shot=null;delete hero?.dataset.focus;return camera;}
 const a=shot.from,w=THREE.MathUtils.lerp(a.w,goal.w,t),h=THREE.MathUtils.lerp(a.h,goal.h,t);
 followCam.position.lerpVectors(a.pos,goal.pos,t);followCam.quaternion.slerpQuaternions(a.q,goal.q,t);Object.assign(followCam,{left:-w,right:w,top:h,bottom:-h,zoom:1});followCam.updateProjectionMatrix();followCam.updateMatrixWorld();return followCam;}
// Web 版はマウス・指をそのまま受ける（アプリの WebView はタッチを受けないので、アプリが peekAt / peekEnd を呼ぶ）
function onPointerDown(e){if(e.button>0)return;try{hero.setPointerCapture(e.pointerId);}catch{}const b=hero.getBoundingClientRect();peekAt(e.clientX-b.left,e.clientY-b.top);}
function onPointerMove(e){if(!e.buttons)return;const b=hero.getBoundingClientRect();peekMove(e.clientX-b.left,e.clientY-b.top);}

// ============================================================
// キャラクターの見本の絵
// ============================================================
/**
 * キャラクターの見本の絵（設定の画面のアバター。PRESETS の並び）。PNG の data URL の配列を返す。
 * オフィスと同じ組み立てで描くので、見本とオフィスの見た目が必ずそろう。顔の見える斜め前から、透明な背景で
 */
function portraits(size = 160) {
  const r = new THREE.WebGLRenderer({ antialias: true, alpha: true, preserveDrawingBuffer: true });
  r.setPixelRatio(1); r.setSize(size, size, false); r.setClearColor(0x000000, 0);
  const sc = new THREE.Scene();
  sc.add(new THREE.HemisphereLight('#ffffff', '#b8ad9a', 1.7));
  const dl = new THREE.DirectionalLight('#fff4e2', 1.3); dl.position.set(-3, 6, -5); sc.add(dl);
  const cam = new THREE.OrthographicCamera(-1, 1, 1, -1, 0.1, 50);
  const dir = new THREE.Vector3(0.68, 0.36, -1).normalize(), v = new THREE.Vector3(), out = [];
  for (let i = 0; i < PRESETS.length; i++) {
    const f = buildFigure(i); poseStand(f); sc.add(f.root); f.root.updateMatrixWorld(true);
    const bb = new THREE.Box3().setFromObject(f.root), center = bb.getCenter(new THREE.Vector3());
    cam.position.copy(center).addScaledVector(dir, 10); cam.lookAt(center); cam.updateMatrixWorld();
    let half = 0;
    for (const x of [bb.min.x, bb.max.x]) for (const y of [bb.min.y, bb.max.y]) for (const z of [bb.min.z, bb.max.z]) {
      v.set(x, y, z).applyMatrix4(cam.matrixWorldInverse); half = Math.max(half, Math.abs(v.x), Math.abs(v.y));
    }
    half *= 1.08;
    Object.assign(cam, { left: -half, right: half, top: half, bottom: -half }); cam.updateProjectionMatrix();
    r.render(sc, cam); out.push(r.domElement.toDataURL('image/png'));
    sc.remove(f.root);
  }
  r.dispose();
  return out;
}

// ============================================================
// 使う側への口
// ============================================================
/** 描く枠を付ける（別の枠に付いていれば付け替える）。枠の大きさに合わせて部屋を寄せ、見えていれば描き始める。 */
function attach(el) {
  if (hero === el) return;
  detach();
  hero = el;
  el.prepend(renderer.domElement);
  resizer.observe(el);
  el.addEventListener('pointerdown', onPointerDown);
  el.addEventListener('pointermove', onPointerMove);
  for (const t of ['pointerup', 'pointercancel', 'pointerleave']) el.addEventListener(t, peekEnd);
  layout();
  if (running()) { catchUp(false); invalidate(); }
}
/** 枠から外す。外しているあいだは描かず、次に付けたときに止まっていた分だけ進めてから描く。 */
function detach() {
  if (!hero) return;
  noteStopped();
  hero.removeEventListener('pointerdown', onPointerDown);
  hero.removeEventListener('pointermove', onPointerMove);
  for (const t of ['pointerup', 'pointercancel', 'pointerleave']) hero.removeEventListener(t, peekEnd);
  resizer.unobserve(hero);
  delete hero.dataset.focus;
  renderer.domElement.remove();
  hero = null;
}

export const office = {
  attach, detach,
  portraits,
  setAgents, setTheme,
  /** 設定の「朝」「夜」の時刻。 */
  MORNING_HOUR, NIGHT_HOUR,
  /** 夜らしさ（明かりが半分以上点いているか）が変わるたびに呼ぶ。 */
  onNight(fn) { onSky = fn; fn(theme.night >= 0.5); },
  setReducedMotion(v) { reduced = !!v; setAgents([...people.values()].sort((a, b) => a.slot - b.slot).map((p) => p.agent)); },
  setPaused(v) { paused = !!v; if (running()) { refreshAutoSky(); catchUp(false); invalidate(); } else noteStopped(); },
  setInsets(v) { insets = { top: 0, right: 0, bottom: 0, left: 0, ...v }; layout(); },
  // 押しているあいだ、押した所を全体の 2 倍にして見続け（なぞると拡大する所も付いて動く）、離して 1 秒で全体へ戻る。x, y は枠の左上からの CSS px
  // （アプリの WebView はタッチを受けないので、アプリが指の位置を渡す）
  peekAt, peekMove, peekEnd,
  /** その人へ同じ寄り方で寄る。holdMs は寄り切ってから全体へ戻るまで（省けば押したときと同じ 4 秒）。 */
  focus(id, holdMs) { focusOn(id, holdMs ?? SHOT_HOLD_MS); },
};

/** 試作の画面（index.html の操作盤）と確かめ用だけが使う口。アプリとプラグインは使わない。 */
export const preview = {
  PRESETS, SEATS, defaultPreset,
  setFps(v) { FPS = v; },
  setZoom(v) { zoom = v; layout(); },
  takeFps() { const n = fpsCount; fpsCount = 0; return n; },
  debug: { people, held, desks, SCREEN_DRAW, pathBetween, get nodes() { return NODES; }, get plan() { return plan; }, memory: renderer.info.memory, choose: chooseNext, skip(sec) { simT += sec; }, get simT() { return simT; } },
  /** 描く細かさ（CSS の 1px あたりの画素。動画は枠の大きさに関わらず決まった画素数で描く）。null で端末に合わせる。 */
  setPixelRatio(v) { renderer.setPixelRatio(v ?? Math.min(window.devicePixelRatio, 2)); layout(); },
  /** いま描いている絵（動画に写すため。描いた直後の同じ処理の中で読む）。 */
  get canvas() { return renderer.domElement; },
  /** コマ送りにする（記録からの再生と録画。office-plugin/replay）。オンのあいだは [step] で進めたときだけ描く。 */
  setManual(v) { manual = !!v; if (!manual) { lastTime = performance.now(); invalidate(); } },
  /**
   * コマ送りで [dt] 秒進めて 1 コマ描く。[speed] 倍で動かすときは、普段の 1 コマ分ずつに刻んで進め（歩きが行き過ぎない）、描くのは 1 回。
   */
  step(dt, speed = 1) {
    if (!manual || !hero || !plan) return;
    let left = dt * speed;
    while (left > 1e-6) {
      const d = Math.min(left, 1 / 30);
      left -= d; manualT += d;
      update(d, manualT);
    }
    renderer.render(scene, shotCamera(manualT * 1000));
  },
};
