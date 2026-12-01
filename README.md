# Gấp Đôi ×2

Game ghép số kiểu "bắn khối nhân đôi" chạy trên trình duyệt. Bắn khối số lên một trong 5 cột; khối dính lên trần,
chạm khối cùng giá trị thì gộp lại và nhân đôi (chạm 2 khối → ×4, 3 khối → ×8), kéo theo phản ứng dây chuyền.
Hết chỗ là thua.

**Mở mốc:** đầu game khối bắn ra từ 2 đến 64. Mốc được tính từ lần đầu ghép ra 1024; từ đó mỗi khi khối lớn nhất lập
mốc mới thì mở thêm một khối cao hơn và loại khối thấp nhất (2048 → mở 128, loại 2; 4096 → mở 256, loại 4; ...).
Khối bị loại không ra nữa, mọi khối đó trên bàn bị xóa và các khối cùng cột dồn lên lấp chỗ (có thể ghép tiếp).
Bảng mốc trong `games/x2/GAME.md`.

## Chơi

```bash
npm start
```

Rồi mở http://localhost:8000. Không cần cài gì (chỉ cần một web server tĩnh vì trang dùng ES module).

Điều khiển: chạm/bấm vào cột · `←`/`→` để ngắm, `Space`/`Enter` để bắn · phím `1`–`5`.

## Tiện ích Chrome

Thư mục `extension/` là tiện ích Chrome (Manifest V3) đã build sẵn, không xin quyền nào, chạy offline (font đóng gói kèm).

1. Mở `chrome://extensions`, bật **Developer mode** (góc phải trên).
2. Bấm **Load unpacked**, chọn thư mục `extension/` (hoặc giải nén `dist/gap-doi-extension.zip`).
3. Ghim icon ×2 lên thanh công cụ, bấm vào để chơi trong popup; link "Mở toàn trang" mở game trong tab lớn.

Sửa game trong `games/x2/ports/web/` rồi build lại:

```bash
node scripts/build-extension.mjs
```

## Bot tự chơi

Trong game bấm **▶ Tự chơi** để xem bot chơi, nút `1×/3×/10×/40×` đổi tốc độ. Bot (`games/x2/ports/web/bot.mjs`) dùng chính
engine để thử trước: mọi cột cho khối hiện tại rồi khối kế tiếp, chấm thế bàn bằng heuristic (ô trống, độ cao cột,
khối nhỏ bị kẹt dưới khối to, chênh lệch giữa hai khối cạnh nhau).

```bash
node scripts/bot.mjs 20 2     # 20 ván, nhìn trước 2 nước
node scripts/bot.mjs 6 3      # nhìn trước 3 nước (lấy trung bình trên khối thứ ba chưa biết), chậm hơn nhiều
```

Kết quả đo được với luật mở mốc hiện tại (seed 1–20, bot nhìn 2 nước, giới hạn 20.000 nước/ván): cả 20 ván đều
thua trước giới hạn, trung bình khoảng 7.500 nước (ngắn nhất 3.892, dài nhất 18.232). Khối lớn nhất từ 256P (2^58)
đến 2^227. Từ khoảng 9 triệu tỷ điểm (2^53) trở lên, điểm số chỉ còn gần đúng vì là số JavaScript thường.

## Cấu trúc (theo rea-games)

Repo làm theo quy trình của [erkamyaman/rea-games](https://github.com/erkamyaman/rea-games): viết đặc tả hành vi trước,
rồi viết engine thuần logic từ đặc tả, có runner đọc tape ngẫu nhiên, và trang web chỉ lo vẽ.

| File | Vai trò |
|---|---|
| `games/x2/GAME.md` | Đặc tả: hằng số, thứ tự rút số ngẫu nhiên, thứ tự xử lý một nước, quirks, phần chưa phủ |
| `games/x2/ports/web/x2.mjs` | Engine: không DOM, không đồng hồ, `rng` tiêm vào |
| `games/x2/ports/web/run.mjs` | Runner: `{tape, inputs}` từ stdin → `{trace, tapeUsed}` |
| `games/x2/ports/web/index.html`, `main.js` | Trang chơi: hoạt ảnh, điểm, kỷ lục, ván đang chơi (localStorage) |
| `games/x2/ports/web/bot.mjs` | Bot tự chơi (dùng chung cho trang web và `scripts/bot.mjs`) |
| `extension-src/`, `scripts/build-extension.mjs` | Nguồn và script dựng tiện ích Chrome vào `extension/` |
| `test/x2.test.mjs` | Test luật chơi |

```bash
npm test
```

## Về bản gốc

Cơ chế lấy cảm hứng từ các game "drop/shoot merge" trên mobile như X2 Blocks. Bản gốc là app đóng, nên không có mã,
hình, âm thanh hay tên nào của nó trong repo; luật và con số ở đây là thiết kế riêng, ghi trong `GAME.md`. Khác với các
game trong rea-games, bản này **chưa được verify** bằng trace ghi từ bản gốc.
