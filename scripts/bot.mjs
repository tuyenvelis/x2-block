// Bot tự chơi Gấp Đôi bằng chính engine của game.
// Mỗi nước: thử mọi cột cho khối hiện tại, rồi mọi cột cho khối kế tiếp (đã biết),
// và (depth 3) lấy trung bình trên các giá trị khối thứ ba có thể ra. Lá được chấm bằng heuristic.
// Dùng: node scripts/bot.mjs [số ván=20] [depth=2|3] [seed đầu=1]
import { MergeGame, label } from "../games/x2/ports/web/x2.mjs";
import { chooseColumn } from "../games/x2/ports/web/bot.mjs";

const games = +(process.argv[2] ?? 20), depth = +(process.argv[3] ?? 2), seed0 = +(process.argv[4] ?? 1);

function play(seed) {
  let s = seed;
  const rng = () => ((s = (s * 16807) % 2147483647) / 2147483647);
  const g = new MergeGame({ rng });
  let moves = 0;
  while (!g.over && moves < 20000) {
    const col = chooseColumn(g, depth);
    if (col < 0) break;
    g.drop(col);
    moves++;
  }
  const max = Math.max(...g.tiles().map((t) => t.v), 0);
  return { seed, moves, score: g.score, max, maxEver: 2 ** g.maxExp };
}

const results = [];
const t0 = Date.now();
for (let i = 0; i < games; i++) {
  const r = play(seed0 + i);
  results.push(r);
  console.log(`ván ${String(r.seed).padStart(3)}: ${String(r.moves).padStart(6)} nước, ${r.score.toLocaleString("vi-VN").padStart(14)} điểm, khối lớn nhất ${label(r.maxEver)} (2^${Math.log2(r.maxEver)})`);
}
const top = results.reduce((a, b) => (b.maxEver > a.maxEver || (b.maxEver === a.maxEver && b.score > a.score) ? b : a));
const avg = (k) => Math.round(results.reduce((a, r) => a + r[k], 0) / results.length);
const dist = {};
for (const r of results) dist[label(r.maxEver)] = (dist[label(r.maxEver)] || 0) + 1;
console.log(`\n${games} ván, depth ${depth}, ${((Date.now() - t0) / 1000).toFixed(1)}s`);
console.log(`trung bình ${avg("moves")} nước, ${avg("score").toLocaleString("vi-VN")} điểm`);
console.log(`khối lớn nhất đạt được:`, dist);
console.log(`ván tốt nhất: seed ${top.seed}, ${top.moves} nước, ${top.score.toLocaleString("vi-VN")} điểm, khối ${label(top.maxEver)}`);
