// Merge-shot engine, written from games/x2/GAME.md. Pure logic: no DOM, no clock, injected rng.
// cells[c][r] holds a tile {id, v} or null. r = 0 is the top row; tiles stick to the top.
export const COLS = 5;
export const ROWS = 7;
export const MAX_SPAWN_EXP = 6; // 64
export const MIN_SPAWN_SPAN = 3; // at least three values in the spawn pool
export const CLEAR_AFTER = 10; // values more than 10 doublings below the biggest tile stop spawning

const log2 = (v) => Math.round(Math.log2(v));

export class MergeGame {
  constructor({ rng = Math.random, best = 0 } = {}) {
    this.rng = rng;
    this.best = best;
    this.restart();
  }

  restart() {
    this.cells = Array.from({ length: COLS }, () => Array(ROWS).fill(null));
    this.nextId = 1;
    this.score = 0;
    this.maxExp = 1;
    this.minExp = 1;
    this.over = false;
    this.current = this.spawn();
    this.next = this.spawn();
  }

  // Spawn pool: exponents minExp..hi, hi = clamp(maxExp - 3, 3, 6) and at least minExp + 2.
  spawnRange() {
    const hi = Math.max(Math.min(Math.max(this.maxExp - 3, MIN_SPAWN_SPAN), MAX_SPAWN_EXP), this.minExp + MIN_SPAWN_SPAN - 1);
    return [this.minExp, hi];
  }

  spawn() {
    const [lo, hi] = this.spawnRange();
    return 2 ** (lo + Math.floor(this.rng() * (hi - lo + 1)));
  }

  height(c) {
    let h = 0;
    while (h < ROWS && this.cells[c][h]) h++;
    return h;
  }

  canDrop(c, v = this.current) {
    if (this.over || c < 0 || c >= COLS) return false;
    return this.height(c) < ROWS || this.cells[c][ROWS - 1].v === v;
  }

  tiles() {
    const out = [];
    for (let c = 0; c < COLS; c++) for (let r = 0; r < ROWS; r++) {
      const t = this.cells[c][r];
      if (t) out.push({ id: t.id, v: t.v, c, r });
    }
    return out;
  }

  // Shoot the current value into column c. Returns the animation steps, or null when the move is illegal.
  drop(c) {
    if (!this.canDrop(c)) return null;
    const steps = [];
    const h = this.height(c);
    let active;
    if (h < ROWS) {
      const t = { id: this.nextId++, v: this.current };
      this.cells[c][h] = t;
      active = [[c, h]];
      steps.push({ type: "place", id: t.id, tiles: this.tiles() });
    } else {
      // Column full, but its last tile equals the shot: the shot joins it straight away.
      const t = this.cells[c][ROWS - 1];
      t.v *= 2;
      this.score += t.v;
      active = [[c, ROWS - 1]];
      steps.push({ type: "merge", merges: [{ into: t.id, from: [], v: t.v }], tiles: this.tiles() });
    }
    this.resolve(active, steps);

    // Progression: a new biggest tile can push small values out of the spawn pool and off the board.
    const top = Math.max(1, ...this.tiles().map((t) => log2(t.v)));
    if (top > this.maxExp) this.maxExp = top;
    const minExp = Math.max(1, this.maxExp - CLEAR_AFTER);
    if (minExp > this.minExp) {
      this.minExp = minExp;
      const gone = [];
      for (let cc = 0; cc < COLS; cc++) for (let r = 0; r < ROWS; r++) {
        const t = this.cells[cc][r];
        if (t && log2(t.v) < minExp) { gone.push(t.id); this.cells[cc][r] = null; }
      }
      if (gone.length) {
        steps.push({ type: "clear", gone, tiles: this.tiles() });
        this.resolve(this.settle(), steps);
      }
      if (log2(this.next) < minExp) this.next = this.spawn();
    }

    this.current = this.next;
    this.next = this.spawn();
    this.best = Math.max(this.best, this.score);
    this.over = ![...Array(COLS).keys()].some((cc) => this.canDrop(cc));
    return steps;
  }

  // Merge pass: each active tile, in order, absorbs every 4-neighbour of the same value.
  // k neighbours absorbed => value * 2^k. Then gravity; every tile that moved or merged is active next pass.
  resolve(active, steps) {
    while (active.length) {
      const merges = [];
      const merged = [];
      for (const [c, r] of active) {
        const t = this.cells[c][r];
        if (!t) continue;
        const from = [];
        for (const [dc, dr] of [[0, -1], [-1, 0], [1, 0], [0, 1]]) {
          const n = this.cells[c + dc]?.[r + dr];
          if (n && n.v === t.v) { from.push(n.id); this.cells[c + dc][r + dr] = null; }
        }
        if (!from.length) continue;
        t.v *= 2 ** from.length;
        this.score += t.v;
        merges.push({ into: t.id, from, v: t.v });
        merged.push(t);
      }
      if (!merges.length) break;
      steps.push({ type: "merge", merges, tiles: this.tiles() });
      const moved = this.settle();
      if (moved.length) steps.push({ type: "fall", tiles: this.tiles() });
      // merged tiles stay active even if they did not move
      const pos = new Map(this.tiles().map((t) => [t.id, [t.c, t.r]]));
      const ids = new Set([...merged.map((t) => t.id), ...moved.map(([c, r]) => this.cells[c][r].id)]);
      active = [...ids].map((id) => pos.get(id)).filter(Boolean)
        .sort((a, b) => a[1] - b[1] || a[0] - b[0]); // top first, then left to right
    }
  }

  // Gravity toward the top. Returns the positions of tiles that moved.
  settle() {
    const moved = [];
    for (let c = 0; c < COLS; c++) {
      const col = this.cells[c].filter(Boolean);
      for (let r = 0; r < ROWS; r++) {
        const t = col[r] ?? null;
        if (t && this.cells[c][r] !== t) moved.push([c, r]);
        this.cells[c][r] = t;
      }
    }
    return moved;
  }

  snapshot() {
    return {
      grid: this.cells.map((col) => col.map((t) => (t ? t.v : 0))),
      current: this.current, next: this.next, score: this.score, best: this.best, over: this.over,
    };
  }

  save() {
    return { ...this.snapshot(), maxExp: this.maxExp, minExp: this.minExp };
  }

  load(s) {
    this.cells = s.grid.map((col) => col.map((v) => (v ? { id: this.nextId++, v } : null)));
    Object.assign(this, { current: s.current, next: s.next, score: s.score, best: Math.max(this.best, s.best || 0), over: s.over, maxExp: s.maxExp ?? 1, minExp: s.minExp ?? 1 });
    this.nextId = this.nextId || 1;
  }
}

// 8192, 16K ... 512K, 1M ... 512M, 1B, 1T, 1P ...: at most three digits plus a unit (steps of 1024).
const UNITS = ["", "K", "M", "B", "T", "P", "E", "Z", "Y"];
export const label = (v) => {
  const e = Math.round(Math.log2(v));
  const k = e < 14 ? 0 : Math.min(Math.floor(e / 10), UNITS.length - 1);
  return 2 ** (e - 10 * k) + UNITS[k];
};
