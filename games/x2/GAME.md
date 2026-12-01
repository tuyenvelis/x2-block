# x2: behavior spec

Original: trò "bắn khối nhân đôi" trên mobile (kiểu *X2 Blocks* của Inspired Square trên Google Play). Bản gốc là
ứng dụng Android đóng mã nguồn, **không có giấy phép cho phép sao chép**, nên không có gì của nó được vendor vào repo:
không mã, không hình, không âm thanh, không tên. Bản này là một bản làm lại *clean-room* chỉ từ cơ chế chơi quan sát
được, theo quy trình của [rea-games](https://github.com/erkamyaman/rea-games) (spec → port thuần logic → runner → trang web).

## What was recorded

Chưa có. Quy trình rea-games yêu cầu ghi lại trace từ bản gốc (input + mọi số ngẫu nhiên + trạng thái sau mỗi bước).
Bản gốc là app Android đóng nên chưa thể bọc nó trong harness tất định như rea-games làm với game web. Vì vậy port
**chưa được verify** theo nghĩa của rea-games; các con số dưới đây là lựa chọn thiết kế, không phải số đo từ bản gốc.
Thay cho trace, `test/x2.test.mjs` kiểm các luật trong file này bằng các tình huống dựng tay và 50 ván ngẫu nhiên.

## State that is compared

Sau mỗi input, `snapshot()` trả về: `grid[c][r]` (5 cột × 7 hàng, 0 = trống, `r = 0` là hàng trên cùng), `current`
(khối đang chờ bắn), `next` (khối kế tiếp), `score`, `best`, `over`. Runner `ports/web/run.mjs` dùng đúng giao thức của
rea-games: đọc `{tape, inputs}` từ stdin, in `{trace, tapeUsed}`.

## Constants

- Lưới: 5 cột × 7 hàng. Khối dính lên trần (trọng lực hướng lên), bệ bắn ở dưới.
- Khối sinh ra là lũy thừa của 2, từ `2^lo` đến `2^hi`, chọn đều.
  - `hi = clamp(maxExp − 3, 3, 6)` (tối đa 64), và luôn `hi ≥ lo + 2` (ít nhất ba giá trị).
  - `lo = max(1, maxExp − 10)`: khi khối lớn nhất đạt 4096 thì không sinh 2 nữa, 8192 thì không sinh 4, ...
  - `maxExp` là số mũ của khối lớn nhất từng có trên bàn (bắt đầu = 1).

## Randomness (the tape order)

Mỗi khối mới tốn đúng một số ngẫu nhiên `r ∈ [0,1)`: số mũ = `lo + floor(r · (hi − lo + 1))`.
`restart` rút hai số (khối hiện tại, rồi khối kế). Mỗi lần bắn hợp lệ rút một số (khối kế mới). Khi `lo` tăng và khối
`next` đang chờ nhỏ hơn `2^lo`, nó được rút lại (thêm một số) trước khi rút khối kế mới.

## Order of operations in one step

Một bước là một input: `drop(c)` hoặc `restart`.

1. **Hợp lệ?** Cột `c` còn chỗ, hoặc đã đầy nhưng khối dưới cùng bằng `current`. Không hợp lệ thì bỏ qua, không rút số.
2. **Đặt.** Khối bay lên và dừng ngay dưới khối thấp nhất của cột (`r = height(c)`). Nếu cột đầy (trường hợp bằng
   nhau), khối dưới cùng nhân đôi tại chỗ, điểm cộng giá trị mới.
3. **Ghép (lặp).** Danh sách "khối đang hoạt động" bắt đầu là khối vừa đặt. Mỗi lượt, lần lượt từng khối hoạt động
   (trên trước, rồi trái sang phải) hút **mọi** khối kề 4 hướng (trên, trái, phải, dưới) có cùng giá trị. Hút `k` khối
   thì giá trị nhân `2^k` (1 khối → ×2, 2 khối → ×4, 3 khối → ×8). Điểm cộng giá trị mới. Kết quả nằm ở vị trí khối hoạt động.
4. **Trọng lực.** Mỗi cột dồn lên trần, không còn lỗ hổng.
5. Khối hoạt động của lượt sau = các khối vừa ghép + các khối vừa di chuyển. Lặp từ bước 3 tới khi không còn ghép
   (phản ứng dây chuyền / combo).
6. **Dọn khối nhỏ.** Nếu khối lớn nhất mới làm `lo` tăng, mọi khối nhỏ hơn `2^lo` biến mất, trọng lực, rồi giải ghép
   tiếp với các khối đã di chuyển.
7. `current ← next`, rút `next` mới, `best = max(best, score)`.
8. `over` khi không cột nào nhận được `current`.

## Quirks

- Khối ghép nằm ở chỗ khối hoạt động, không ở chỗ khối bị hút; nhưng vì trọng lực hướng lên, khi khối phía trên bị hút
  thì kết quả vẫn trồi lên chỗ đó, giống cảm giác "bay lên nhập vào" của bản gốc.
- Cột đầy vẫn bắn được nếu khối cuối bằng khối đang cầm; đây là cách duy nhất cứu một cột đầy.

- `score` là số JavaScript thường: trên 2^53 (≈ 9 triệu tỷ điểm) các bit thấp bị làm tròn. Người chơi không chạm tới;
  bot nhìn trước 3 nước thì có (xem README). Giá trị khối là lũy thừa của 2 nên vẫn chính xác tới 2^1023.

## Not modelled, and why that is safe

Quảng cáo, vật phẩm hỗ trợ (búa, đổi khối), tiền xu, nhiệm vụ, âm thanh: không thay đổi luật lưới ở trên.
Hoạt ảnh chỉ ở trang web; engine trả về danh sách bước (`place`, `merge`, `fall`, `clear`) để trang vẽ lại, không ảnh
hưởng trạng thái.

## Coverage

`node --test test/*.test.mjs`: đặt khối, ghép ×2 và ×4, phản ứng dây chuyền, ghép sau trọng lực, cột đầy, hết lượt,
khoảng sinh khối, dọn khối 2 khi đạt 4096, 50 ván ngẫu nhiên × tối đa 400 nước (không lỗ hổng, chỉ lũy thừa của 2,
điểm không giảm), runner đọc tape.

## Not covered

So khớp với bản gốc (chưa có trace), số hàng/cột chính xác của bản gốc, tỉ lệ sinh khối thật của bản gốc, cách bản
gốc chọn vị trí khối ghép khi nhiều nhóm cùng ghép một lúc.
