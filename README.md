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

## App Android tự chơi game thật (Auto Bắn Khối)

`android/` là một app riêng chơi giúp game bắn khối ghép số **đã cài trên điện thoại** (kiểu X2 Blocks). Nó không sửa
hay đọc dữ liệu game; nó làm như người chơi:

1. **Nhìn**: chụp màn hình bằng MediaProjection (quyền ghi màn hình), đọc từng ô của bàn chơi theo **màu** khối.
2. **Nghĩ**: bot nhìn trước 2 khối (khối đang chờ và khối kế tiếp), cùng thuật toán với bot của Gấp Đôi.
3. **Chạm**: dịch vụ trợ năng chạm vào cột đã chọn, chờ bàn đứng yên rồi lặp lại.

Cài: chép `auto-ban-khoi.apk` vào điện thoại, mở để cài (cho phép "cài ứng dụng không rõ nguồn gốc"). Trong app làm theo
3 bước: cho phép hiện trên ứng dụng khác, bật dịch vụ trợ năng "Auto Bắn Khối: chạm tự động", bấm Bắt đầu (chọn
ghi **toàn bộ màn hình**). Rồi mở game:

- **Chỉnh**: chạm góc trên-trái ô đầu tiên, góc dưới-phải ô cuối cùng, phần màu của khối đang chờ bắn, phần màu
  của khối kế tiếp. Lưới vàng hiện lên phải khớp các ô; sửa số cột/hàng nếu game khác 5×7.
- **Màu**: bot hỏi số của từng màu nó chưa biết (cả ô trống). Xong, bot vẽ lên từng ô số nó đọc được để bạn kiểm;
  "Xoá màu, dạy lại" để làm lại từ đầu.
- **Tự học khối mới** khi đang chơi: gặp đúng một màu lạ ở 1–2 chỗ, bot đoán số của nó bằng cách mô phỏng nước vừa
  bắn (bắt được cả cú ghép nhảy cóc 64 ×3 → 256), không được thì lấy giá trị kế tiếp của dãy nhân đôi đã học
  (2…64 → 128). Nhiều màu lạ cùng lúc (bảng Level up, quảng cáo) thì bot đứng chờ, không học.
- **Nút**: khi một bảng che bàn chơi (Level up, mở khối mới), bấm Nút rồi chạm vào nút cần bấm (vd nút Play xanh).
  Nút được nhận bằng "dấu vân tay" 3×3 điểm quanh chỗ chạm (cách nhau 12dp), không phải một điểm màu: nút ✕ trắng
  và nút Play xanh không bị nhầm với nút xanh tốn kim cương. Khi bàn không đọc được mà cả 9 điểm khớp, bot tự bấm
  rồi chơi tiếp (bấm 5 lần không đóng thì dừng). Đừng dạy nút tốn kim cương.
- **Nhật ký**: mỗi lần bot dừng (kể cả khi thua, lúc bảng thua đã che bàn chơi), app lưu nhật ký lượt chơi vào
  `Download/AutoBanKhoi/log-….txt` (Android 9 trở xuống, vd LDPlayer: cả `Pictures/AutoBanKhoi`, cần cấp quyền bộ nhớ): mỗi nước có bàn bot đọc, khối đang/kế tiếp, cột chọn, bàn bot dự đoán, và dòng
  `check` cho biết bàn thật ở nước sau có khớp dự đoán không (lệch = luật ghép của game khác luật bot đang dùng).
- **Nhìn 3 nước**: sau 12 nước, bot ước lượng khối thứ ba theo tần suất các khối game vừa ra (60 khối gần nhất).
  Trên Gấp Đôi, bot nhìn 3 nước chơi hết 20.000 nước ở cả 2 ván đo, cùng ván đó bot nhìn 2 nước thua ở nước 7.061 và 9.726.
- **▶ / ■** chơi / dừng; **Chậm/Vừa/Nhanh** đổi thời gian chờ giữa hai lần bắn.

Build lại (cần JDK 17+ và Android SDK 34):

```bash
cd android && ./gradlew testDebugUnitTest assembleRelease
```

APK ra ở `android/app/build/outputs/apk/release/app-release.apk` (ký bằng khoá debug, chỉ để cài tay).
`EngineTest` kiểm bot Kotlin chọn đúng cột như bot JS ở 3.600 thế bàn (`node android/make_test_cases.mjs` sinh lại bộ test).

Giới hạn: luật ghép trong bot là luật của Gấp Đôi; nếu game thật ghép khác (vị trí khối kết quả, luật mở mốc) bot vẫn
chơi được nhưng không tối ưu. Phần chụp màn hình/chạm chưa được chạy thử trên máy thật. Dùng bot có thể trái điều
khoản của game.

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
