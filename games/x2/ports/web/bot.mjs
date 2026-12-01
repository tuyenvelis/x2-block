// Bot cho Gấp Đôi: dùng chính engine để thử trước các nước.
// depth 2: thử mọi cột cho khối hiện tại rồi khối kế tiếp (cả hai đã biết).
// depth 3: thêm một nước, lấy trung bình trên các giá trị khối thứ ba có thể ra.
import { MergeGame, COLS, ROWS } from "./x2.mjs";

function clone(g) {
  const h = new MergeGame({ rng: () => 0 });
  h.load(g.save());
  return h;
}

// Heuristic: nhiều ô trống, cột thấp, khối cạnh nhau gần giá trị (dễ ghép), khối nhỏ không bị kẹt trên khối to.
export function evaluate(g) {
  if (g.over) return -1e9;
  const s = g.snapshot().grid;
  let v = 0, empty = 0;
  for (let c = 0; c < COLS; c++) {
    let h = 0;
    for (let r = 0; r < ROWS; r++) {
      const x = s[c][r];
      if (!x) { empty++; continue; }
      h = r + 1;
      const e = Math.log2(x);
      const below = s[c][r + 1];
      if (below) {
        const d = e - Math.log2(below);
        v += d >= 0 ? -d * 1.5 : d * 6;
      }
      const right = s[c + 1]?.[r];
      if (right) v -= Math.abs(e - Math.log2(right)) * 0.8;
    }
    v -= h >= ROWS - 1 ? 40 * (h - ROWS + 2) : 0;
    v -= h * h * 0.6;
  }
  return v + empty * 12;
}

function search(g, values, depthLeft) {
  let bestVal = -Infinity, bestCol = -1;
  for (let c = 0; c < COLS; c++) {
    const h = clone(g);
    h.current = values[0];
    if (!h.canDrop(c)) continue;
    const before = h.score;
    h.drop(c);
    h.over = false;
    const gain = h.score - before;
    let val;
    if (depthLeft <= 1) val = gain + evaluate(h);
    else if (values.length > 1) val = gain + search(h, values.slice(1), depthLeft - 1).val;
    else {
      const [lo, hi] = h.spawnRange();
      let sum = 0;
      for (let e = lo; e <= hi; e++) sum += search(h, [2 ** e], depthLeft - 1).val;
      val = gain + sum / (hi - lo + 1);
    }
    if (val > bestVal) { bestVal = val; bestCol = c; }
  }
  return { val: bestCol < 0 ? -1e9 : bestVal, col: bestCol };
}

export function chooseColumn(game, depth = 2) {
  return search(game, [game.current, game.next], depth).col;
}
