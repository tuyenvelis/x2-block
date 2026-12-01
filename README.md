# Gấp Đôi ×2

Game ghép số kiểu "bắn khối nhân đôi" chạy trên trình duyệt. Bắn khối số lên một trong 5 cột; khối dính lên trần,
chạm khối cùng giá trị thì gộp lại và nhân đôi (chạm 2 khối → ×4, 3 khối → ×8), kéo theo phản ứng dây chuyền.
Hết chỗ là thua.

## Chơi

```bash
npm start
```

Rồi mở http://localhost:8000. Không cần cài gì (chỉ cần một web server tĩnh vì trang dùng ES module).

Điều khiển: chạm/bấm vào cột · `←`/`→` để ngắm, `Space`/`Enter` để bắn · phím `1`–`5`.

## Cấu trúc (theo rea-games)

Repo làm theo quy trình của [erkamyaman/rea-games](https://github.com/erkamyaman/rea-games): viết đặc tả hành vi trước,
rồi viết engine thuần logic từ đặc tả, có runner đọc tape ngẫu nhiên, và trang web chỉ lo vẽ.

| File | Vai trò |
|---|---|
| `games/x2/GAME.md` | Đặc tả: hằng số, thứ tự rút số ngẫu nhiên, thứ tự xử lý một nước, quirks, phần chưa phủ |
| `games/x2/ports/web/x2.mjs` | Engine: không DOM, không đồng hồ, `rng` tiêm vào |
| `games/x2/ports/web/run.mjs` | Runner: `{tape, inputs}` từ stdin → `{trace, tapeUsed}` |
| `games/x2/ports/web/index.html` | Trang chơi: hoạt ảnh, điểm, kỷ lục (localStorage) |
| `test/x2.test.mjs` | Test luật chơi |

```bash
npm test
```

## Về bản gốc

Cơ chế lấy cảm hứng từ các game "drop/shoot merge" trên mobile như X2 Blocks. Bản gốc là app đóng, nên không có mã,
hình, âm thanh hay tên nào của nó trong repo; luật và con số ở đây là thiết kế riêng, ghi trong `GAME.md`. Khác với các
game trong rea-games, bản này **chưa được verify** bằng trace ghi từ bản gốc.
