// Trang chơi Gấp Đôi: vẽ, nhập liệu, hoạt ảnh, bot tự chơi. Luật nằm trong x2.mjs.
import { MergeGame, COLS, ROWS, label } from "./x2.mjs";
import { chooseColumn } from "./bot.mjs";
{
const KEY = "gapdoi-best";
let stored = 0;
try { stored = +localStorage.getItem(KEY) || 0; } catch {}
const game = new MergeGame({ best: stored });
const $ = (id) => document.getElementById(id);
const board = $("board"), lanes = [...board.querySelectorAll(".lane")];
const HUES = ["#ff6b6b","#ff9f43","#f7c531","#7bd389","#2ec4b6","#3a86ff","#8f6bff","#e056fd","#ff4d9d","#00b8a9","#f25f5c","#247ba0","#70c1b3","#b8336a","#ff8c42","#6a4c93"];
const color = (v) => HUES[(Math.round(Math.log2(v)) - 1) % HUES.length];
const els = new Map();
let aim = 2, busy = false, shotEl = null, auto = false, speed = 1, moves = 0;
const SPEEDS = [1, 3, 10, 40];

lanes.forEach((l, i) => (l.style.left = `calc(var(--s)*${i})`));
const pos = (el, c, r) => (el.style.transform = `translate(calc(var(--s)*${c}),calc(var(--s)*${r}))`);
function paint(el, v) {
  const t = label(v);
  el.className = "t" + (t.length >= 4 ? " l4" : t.length === 3 ? " l3" : "");
  el.firstChild.textContent = t; el.style.setProperty("--c", color(v)); el.dataset.v = v;
}
function make(v) { const el = document.createElement("div"); el.append(document.createElement("i")); paint(el, v); board.append(el); return el; }

function sync(tiles, popIds = []) {
  const seen = new Set();
  for (const t of tiles) {
    seen.add(t.id);
    let el = els.get(t.id);
    if (!el) { el = make(t.v); els.set(t.id, el); }
    if (+el.dataset.v !== t.v) paint(el, t.v);
    if (popIds.includes(t.id)) { el.classList.remove("pop"); void el.offsetWidth; el.classList.add("pop"); }
    pos(el, t.c, t.r);
  }
  for (const [id, el] of els) if (!seen.has(id)) { el.remove(); els.delete(id); }
}

const shooterRow = ROWS + 0.17;
function drawShooter() {
  if (!shotEl) shotEl = make(game.current);
  paint(shotEl, game.current);
  shotEl.classList.add("shot");
  pos(shotEl, aim, shooterRow);
  shotEl.hidden = game.over;
  const n = $("nextTile"); paint(n, game.next);
  lanes.forEach((l, i) => { l.classList.toggle("aim", i === aim && !game.over); l.classList.toggle("full", !game.canDrop(i)); });
}
function hud() {
  $("score").textContent = game.score.toLocaleString("vi-VN");
  if (game.best > stored) { stored = game.best; try { localStorage.setItem(KEY, String(stored)); } catch {} }
  $("best").textContent = game.best.toLocaleString("vi-VN");
  $("over").hidden = !game.over;
  if (game.over) $("overMsg").textContent = `${game.score.toLocaleString("vi-VN")} điểm · khối lớn nhất ${label(Math.max(...game.tiles().map((t) => t.v)))}`;
}
// Milestone banner: the new biggest tile, the value it unlocks and the one it retires.
function chip(v) { const el = document.createElement("div"); el.append(document.createElement("i")); paint(el, v); el.classList.add("chip"); return el; }
async function showMilestone(m) {
  const box = $("mile");
  $("mileTitle").textContent = m.unlocked.length ? `Mốc mới ${label(m.milestone)}!` : `Mốc đầu tiên ${label(m.milestone)}!`;
  const row = $("mileRow"); row.replaceChildren();
  if (m.unlocked.length) {
    row.append("Mở khối", ...m.unlocked.map(chip));
    if (m.removed.length) row.append(" · Loại khối", ...m.removed.map(chip));
  } else {
    // the first milestone (1024) changes nothing yet: say what the next one brings
    row.append(`Đạt ${label(m.nextMilestone)} để mở khối`, chip(m.nextMilestone / 16));
  }
  box.hidden = false; box.classList.remove("in"); void box.offsetWidth; box.classList.add("in");
  await wait(1500);
  box.hidden = true;
}
const wait = (ms) => new Promise((r) => setTimeout(r, matchMedia("(prefers-reduced-motion: reduce)").matches ? 0 : ms / speed));
function floatText(text, c, r) {
  const f = document.createElement("div"); f.className = "float"; f.textContent = text;
  f.style.left = `calc(var(--s)*${c + 0.5})`; f.style.top = `calc(var(--s)*${r})`;
  board.append(f); setTimeout(() => f.remove(), 800);
}

async function shoot(c) {
  if (busy || game.over || !game.canDrop(c)) return;
  busy = true; aim = c; moves++;
  const before = game.score;
  try {
    const steps = game.drop(c);
    // the launcher tile becomes the placed tile
    const shot = shotEl; shotEl = null;
    pos(shot, c, shooterRow);
    let combo = 0;
    for (const s of steps) {
      if (s.type === "place") {
        const t = s.tiles.find((x) => x.id === s.id);
        els.set(s.id, shot); shot.classList.remove("shot");
        await wait(16); pos(shot, t.c, t.r); await wait(140);
        sync(s.tiles);
      } else if (s.type === "merge") {
        combo++;
        if (shot.isConnected && ![...els.values()].includes(shot)) { pos(shot, c, ROWS - 1); await wait(140); shot.remove(); }
        const at = new Map(s.tiles.map((t) => [t.id, t]));
        for (const m of s.merges) {
          const tgt = at.get(m.into);
          if (!tgt) continue; // this result was itself absorbed later in the same pass
          for (const id of m.from) { const el = els.get(id); if (el) { el.style.zIndex = 1; pos(el, tgt.c, tgt.r); } }
        }
        await wait(130);
        sync(s.tiles, s.merges.map((m) => m.into));
        for (const m of s.merges) { const t = at.get(m.into); if (t) floatText("+" + label(m.v), t.c, t.r); }
        await wait(110);
      } else if (s.type === "fall") {
        sync(s.tiles); await wait(130);
      } else if (s.type === "milestone") {
        await showMilestone(s);
        for (const id of s.gone) els.get(id)?.classList.add("gone");
        await wait(s.gone.length ? 280 : 0); sync(s.tiles);
      }
    }
    if (combo >= 2) floatText(`Combo ×${combo}`, 2, 2);
  } finally {
    drawShooter(); hud(); save();
    busy = false;
  }
}

function save() { try { localStorage.setItem("gapdoi-game", JSON.stringify(game.save())); } catch {} }
function start(data) {
  let saved = data?.game;
  if (!saved) { try { saved = JSON.parse(localStorage.getItem("gapdoi-game")); } catch {} }
  if (saved && saved.grid) game.load(saved);
  sync(game.tiles()); drawShooter(); hud();
}
window.claude?.hot?.snapshot?.(() => ({ game: game.save() }));

const colAt = (e) => { const r = board.getBoundingClientRect(); return Math.max(0, Math.min(COLS - 1, Math.floor((e.clientX - r.left) / (r.width / COLS)))); };
board.addEventListener("pointermove", (e) => { if (!auto && e.pointerType === "mouse" && !busy && !game.over) { aim = colAt(e); drawShooter(); } });
board.addEventListener("pointerdown", (e) => { if (!auto && !game.over) { board.focus({ preventScroll: true }); shoot(colAt(e)); } });
addEventListener("keydown", (e) => {
  if (e.ctrlKey || e.metaKey || e.altKey || busy || auto) return;
  if (e.key === "ArrowLeft") aim = Math.max(0, aim - 1);
  else if (e.key === "ArrowRight") aim = Math.min(COLS - 1, aim + 1);
  else if (e.key === " " || e.key === "Enter" || e.key === "ArrowUp") { e.preventDefault(); return shoot(aim); }
  else if (/^[1-5]$/.test(e.key)) return shoot(+e.key - 1);
  else return;
  e.preventDefault(); drawShooter();
});
const hint = $("hint"), HINT = hint.textContent;
function setAuto(on) {
  auto = on;
  $("auto").textContent = on ? "■ Dừng" : "▶ Tự chơi";
  hint.textContent = on ? `Bot đang chơi · nước ${moves}` : HINT;
  if (on) botLoop();
}
async function botLoop() {
  while (auto && !game.over) {
    if (busy) { await wait(20); continue; }
    const c = chooseColumn(game, 2);
    if (c < 0) break;
    aim = c; drawShooter();
    await wait(speed >= 10 ? 0 : 160);
    await shoot(c);
    hint.textContent = `Bot đang chơi · nước ${moves.toLocaleString("vi-VN")}`;
    await wait(speed >= 10 ? 0 : 60);
  }
  if (game.over) { auto = false; $("auto").textContent = "▶ Tự chơi"; hint.textContent = `Bot dừng sau ${moves.toLocaleString("vi-VN")} nước`; }
}
$("auto").onclick = () => setAuto(!auto);
$("speed").onclick = () => { speed = SPEEDS[(SPEEDS.indexOf(speed) + 1) % SPEEDS.length]; $("speed").textContent = speed + "×"; };
const restart = () => { if (busy) return; if (auto) setAuto(false); moves = 0; game.restart(); sync([]); drawShooter(); hud(); save(); board.focus(); };
$("restart").onclick = restart; $("again").onclick = restart;
window.__game = game;
window.claude?.hot?.ready ? window.claude.hot.ready(start) : start(window.claude?.hot?.data ?? {});
}
