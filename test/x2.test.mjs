import { test } from "node:test";
import assert from "node:assert/strict";
import { spawnSync } from "node:child_process";
import { MergeGame, COLS, ROWS, label } from "../games/x2/ports/web/x2.mjs";

const empty = () => Array.from({ length: COLS }, () => Array(ROWS).fill(0));
// Build a game from columns written top to bottom, e.g. {0: [8, 4]}.
function game(cols, current, extra = {}) {
  const g = new MergeGame({ rng: () => 0 });
  const grid = empty();
  for (const [c, vals] of Object.entries(cols)) vals.forEach((v, r) => (grid[c][r] = v));
  g.load({ grid, current, next: 2, score: 0, best: 0, over: false, maxExp: 6, ...extra });
  return g;
}

test("a shot sticks under the lowest tile of its column", () => {
  const g = game({ 0: [8] }, 2);
  g.drop(0);
  assert.deepEqual(g.snapshot().grid[0].slice(0, 3), [8, 2, 0]);
});

test("one equal neighbour doubles", () => {
  const g = game({ 2: [4] }, 4);
  g.drop(2);
  assert.deepEqual(g.snapshot().grid[2].slice(0, 2), [8, 0]);
  assert.equal(g.score, 8);
});

test("two equal neighbours: value x 2^2, kept where the shot landed", () => {
  const g = game({ 1: [2, 16], 2: [32], 3: [2, 16] }, 16);
  g.drop(2); // shot lands at (2,1) between two 16s, under 32
  const s = g.snapshot();
  assert.equal(s.grid[2][1], 64);
  assert.equal(s.grid[1][1], 0);
  assert.equal(s.grid[3][1], 0);
  assert.equal(g.score, 64);
});

test("chain reaction: a merge result that meets its twin merges again", () => {
  const g = game({ 0: [8, 4] }, 4);
  g.drop(0); // 4+4 -> 8 at row 1, then 8 meets 8 above -> 16
  assert.deepEqual(g.snapshot().grid[0].slice(0, 2), [16, 0]);
  assert.equal(g.score, 8 + 16);
});

test("gravity pulls tiles up after a side merge, then they can merge too", () => {
  // col0: 2, 8 ; col1: 2 . Shooting 2 into col1 lands at (1,1)? no: col1 height 1 -> lands at (1,1)
  const g = game({ 0: [4, 8], 1: [2] }, 2);
  g.drop(1); // 2 joins 2 above -> 4 at (1,0); 4 then meets 4 at (0,0) -> 8 at (1,0); col0 8 rises to (0,0), meets 8 -> 16
  const s = g.snapshot();
  assert.equal(s.grid[1][0] + s.grid[0][0], 16);
  assert.equal(s.grid.flat().filter(Boolean).length, 1);
});

test("a full column only takes a shot equal to its last tile", () => {
  const col = [2, 4, 8, 16, 32, 64, 128];
  const g = game({ 0: col }, 4);
  assert.equal(g.drop(0), null);
  const h = game({ 0: col }, 128);
  assert.ok(h.drop(0));
  assert.equal(h.snapshot().grid[0][6], 256); // 128 doubled in place; 64 above does not match
});

test("game over when no column can take the next value", () => {
  const cols = {};
  // exponents 3 + (5r + c) mod 9: neighbours always differ, so nothing merges
  for (let c = 0; c < COLS; c++) cols[c] = Array.from({ length: ROWS }, (_, r) => 2 ** (3 + ((5 * r + c) % 9)));
  cols[4][ROWS - 1] = 2; // only column 4 accepts a 2
  const g = game(cols, 2, { maxExp: 11 }); // board already holds 2048: no milestone on this drop
  g.next = 16; // bottoms are now 64, 128, 256, 8, 4: no column takes 16
  g.drop(4);
  assert.equal(g.over, true);
});

test("spawn pool: 2..64 from the start; from 2048 each milestone unlocks one value and retires the lowest", () => {
  const g = new MergeGame({ rng: () => 0.999 });
  assert.deepEqual(g.spawnRange(), [1, 6]); // 2..64
  assert.deepEqual(g.spawnRange(9), [1, 6]);
  assert.deepEqual(g.spawnRange(10), [1, 6]); // 1024: first milestone, nothing changes
  assert.deepEqual(g.spawnRange(11), [2, 7]); // 2048 unlocks 128, retires 2
  assert.deepEqual(g.spawnRange(12), [3, 8]); // 4096 unlocks 256, retires 4
});

test("below 1024 a new biggest tile is not a milestone", () => {
  const g = game({ 0: [256], 3: [2] }, 256, { maxExp: 8 });
  assert.ok(!g.drop(0).some((s) => s.type === "milestone"));
});

test("the first 1024 is a milestone that unlocks and retires nothing", () => {
  const g = game({ 0: [512], 3: [2] }, 512, { maxExp: 9 });
  const m = g.drop(0).find((s) => s.type === "milestone");
  assert.deepEqual([m.milestone, m.nextMilestone, m.unlocked, m.removed, m.gone], [1024, 2048, [], [], []]);
  assert.equal(g.snapshot().grid[3][0], 2);
});

test("reaching 2048 unlocks 128, retires 2, clears every 2 and the column closes the gap", () => {
  const g = game({ 0: [1024], 2: [16, 2, 8], 4: [2] }, 1024, { maxExp: 10 });
  g.next = 2; // a queued 2 is redrawn from the new pool
  const steps = g.drop(0);
  const m = steps.find((s) => s.type === "milestone");
  assert.deepEqual([m.milestone, m.unlocked, m.removed, m.gone.length], [2048, [128], [2], 2]);
  assert.ok(steps.some((x) => x.type === "fall"));
  const s = g.snapshot();
  assert.deepEqual(s.grid[2].slice(0, 3), [16, 8, 0]); // the 2 is gone and 8 moved up into its place
  assert.equal(s.grid[4][0], 0);
  assert.ok(s.current >= 4 && s.next >= 4);
  assert.deepEqual(g.spawnRange(), [2, 7]);
});

test("random games never break the rules", () => {
  let seed = 7;
  const rng = () => ((seed = (seed * 16807) % 2147483647) / 2147483647);
  for (let n = 0; n < 50; n++) {
    const g = new MergeGame({ rng });
    for (let i = 0; i < 400 && !g.over; i++) {
      const legal = [...Array(COLS).keys()].filter((c) => g.canDrop(c));
      assert.ok(legal.length);
      const before = g.score;
      assert.ok(g.drop(legal[Math.floor(rng() * legal.length)]));
      assert.ok(g.score >= before);
      for (const col of g.snapshot().grid) {
        const h = col.findIndex((v) => !v);
        if (h >= 0) assert.ok(col.slice(h).every((v) => !v), "column has a gap");
        for (const v of col) if (v) assert.equal(Math.log2(v) % 1, 0);
      }
    }
  }
});

test("runner replays a tape", () => {
  const tape = Array.from({ length: 40 }, (_, i) => (i * 0.37) % 1);
  const inputs = [0, 1, 2, 3, 4, 0, 0, 2].map((c) => ({ t: "drop", c }));
  const out = spawnSync("node", ["games/x2/ports/web/run.mjs"], { input: JSON.stringify({ tape, inputs }) });
  const { trace, tapeUsed } = JSON.parse(out.stdout);
  assert.equal(trace.length, inputs.length + 1);
  assert.equal(tapeUsed, 2 + inputs.length);
});

test("labels shorten big numbers", () => {
  assert.equal(label(512), "512");
  assert.equal(label(16384), "16K");
  assert.equal(label(2097152), "2M");
  assert.equal(label(8192), "8192");
  assert.equal(label(524288), "512K");
  assert.equal(label(2 ** 30), "1B");
  assert.equal(label(2 ** 51), "2P");
  assert.equal(label(2 ** 95), "2^95");
});
