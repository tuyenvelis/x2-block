// Sinh bộ test cho EngineTest.kt: thế bàn lấy từ các ván bot JS chơi, kèm cột bot JS chọn.
// maxExp đặt rất cao để luật mở mốc (app không mô phỏng) không bao giờ kích hoạt trong lúc tìm kiếm.
// Chạy từ gốc repo: node android/make_test_cases.mjs
import { writeFileSync } from "node:fs";
import { MergeGame, COLS, ROWS } from "../games/x2/ports/web/x2.mjs";
import { chooseColumn } from "../games/x2/ports/web/bot.mjs";

let seed = 12345;
const rng = () => ((seed = (seed * 16807) % 2147483647) / 2147483647);
const lines = [`# cols rows current next | grid theo cột (trên xuống) | cột bot JS chọn`];
for (let game = 0; game < 12; game++) {
  const g = new MergeGame({ rng });
  for (let move = 0; move < 1500 && !g.over; move++) {
    const probe = new MergeGame({ rng: () => 0 });
    probe.load({ ...g.save(), maxExp: 60 });
    if (move % 5 === 0 && Math.max(0, ...g.tiles().map((t) => t.v)) < 2 ** 50) {
      const grid = g.snapshot().grid.map((col) => col.join(",")).join(";");
      lines.push(`${COLS} ${ROWS} ${g.current} ${g.next} | ${grid} | ${chooseColumn(probe, 2)}`);
    }
    g.drop(chooseColumn(g, 2));
  }
}
writeFileSync("android/app/src/test/resources/bot_cases.txt", lines.join("\n") + "\n");
console.log(lines.length - 1, "thế bàn");
