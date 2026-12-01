// Dựng tiện ích Chrome (Manifest V3) vào extension/ từ trang web trong games/x2/ports/web.
// Dùng: node scripts/build-extension.mjs   (cần Playwright để vẽ icon PNG; không có thì giữ icon cũ)
// Sau đó: chrome://extensions → bật Developer mode → Load unpacked → chọn thư mục extension/
import { readFileSync, writeFileSync, mkdirSync, copyFileSync, existsSync, rmSync, readdirSync } from "node:fs";
import { execFileSync } from "node:child_process";
import { createRequire } from "node:module";

const WEB = "games/x2/ports/web", SRC = "extension-src", OUT = "extension";
const keepIcons = existsSync(`${OUT}/icons`) ? readdirSync(`${OUT}/icons`).map((f) => [f, readFileSync(`${OUT}/icons/${f}`)]) : [];
rmSync(OUT, { recursive: true, force: true });
mkdirSync(`${OUT}/icons`, { recursive: true });
mkdirSync(`${OUT}/fonts`, { recursive: true });

// Chrome nhận .js chắc chắn hơn .mjs trong tiện ích, nên đổi đuôi và sửa import.
const js = (s) => s.replaceAll('"./x2.mjs"', '"./x2.js"').replaceAll('"./bot.mjs"', '"./bot.js"');
for (const [from, to] of [["x2.mjs", "x2.js"], ["bot.mjs", "bot.js"], ["main.js", "main.js"]])
  writeFileSync(`${OUT}/${to}`, js(readFileSync(`${WEB}/${from}`, "utf8")));

// Không tải font từ Google: dùng bản đóng gói (tiện ích chạy offline, không gọi ra ngoài).
let page = readFileSync(`${WEB}/index.html`, "utf8")
  .replace(/<link rel="preconnect"[^>]*>\n/, "")
  .replace(/<link href="https:\/\/fonts\.googleapis\.com[^>]*>/, '<link rel="stylesheet" href="fonts.css">');
if (page.includes("fonts.googleapis")) throw new Error("vẫn còn link Google Fonts");
writeFileSync(`${OUT}/game.html`, page);

// Popup: tối đa 800×600 nên khóa kích thước và thêm link mở toàn trang.
const popup = page
  .replace('<html lang="vi">', '<html lang="vi" class="popup">')
  .replace("</style>", `html.popup,html.popup body{width:400px;height:600px}
html.popup main{--s:min(64px,calc((600px - 242px)/(var(--rows) + 1.25)))}
.tab{color:var(--muted);font-size:13px;text-align:center}
.tab:hover{color:var(--ink)}
</style>`)
  .replace("</footer>", '</footer>\n  <a class="tab" href="game.html" target="_blank">Mở toàn trang ↗</a>');
writeFileSync(`${OUT}/popup.html`, popup);

copyFileSync(`${SRC}/manifest.json`, `${OUT}/manifest.json`);
copyFileSync(`${SRC}/fonts.css`, `${OUT}/fonts.css`);
for (const f of readdirSync(`${SRC}/fonts`)) copyFileSync(`${SRC}/fonts/${f}`, `${OUT}/fonts/${f}`);

// Icon PNG từ icon.svg
let pw = null;
try { pw = createRequire(import.meta.url)("playwright"); } catch {}
if (pw) {
  const svg = readFileSync(`${SRC}/icon.svg`, "utf8");
  const b = await pw.chromium.launch();
  for (const size of [16, 32, 48, 128]) {
    const p = await b.newPage({ viewport: { width: size, height: size } });
    await p.setContent(`<style>*{margin:0}svg{display:block;width:${size}px;height:${size}px}</style>${svg}`);
    await p.screenshot({ path: `${OUT}/icons/${size}.png`, omitBackground: true });
    await p.close();
  }
  await b.close();
} else {
  if (!keepIcons.length) throw new Error("cần Playwright để vẽ icon lần đầu");
  for (const [f, d] of keepIcons) writeFileSync(`${OUT}/icons/${f}`, d);
}

// Gói .zip để cài hoặc đưa lên Chrome Web Store
mkdirSync("dist", { recursive: true });
rmSync("dist/gap-doi-extension.zip", { force: true });
try { execFileSync("zip", ["-qr", "../dist/gap-doi-extension.zip", "."], { cwd: OUT }); console.log("dist/gap-doi-extension.zip"); }
catch { console.log("(không có lệnh zip, bỏ qua bước nén)"); }
console.log(`xong: ${OUT}/ (${readdirSync(OUT).length} mục)`);
