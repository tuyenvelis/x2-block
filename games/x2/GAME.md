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
- Khối sinh ra là lũy thừa của 2, luôn 6 giá trị `2^lo`..`2^hi`, chọn đều. `maxExp` là số mũ của khối lớn nhất
  từng có trên bàn (bắt đầu = 1).
  - `hi = max(6, maxExp − 4)`; `lo = hi − 5`. Đầu game: 2–64.
- **Mở mốc.** Mốc được tính từ khối 1024 đầu tiên: mỗi lần khối lớn nhất lập kỷ lục mới từ 1024 trở lên là một mốc.
  Mốc 1024 chưa đổi gì; từ 2048, mỗi mốc mở một khối cao hơn và loại khối thấp nhất. Bảng mốc:

  | Khối lớn nhất đạt | Mở khối | Loại khối | Khối được bắn ra |
  |---|---|---|---|
  | (bắt đầu) | | | 2–64 |
  | 1024 (mốc đầu tiên) | | | 2–64 |
  | 2048 | 128 | 2 | 4–128 |
  | 4096 | 256 | 4 | 8–256 |
  | mỗi lần nhân đôi sau đó | +1 bậc | −1 bậc | cao nhất = 1/16 khối lớn nhất |

## Randomness (the tape order)

Mỗi khối mới tốn đúng một số ngẫu nhiên `r ∈ [0,1)`: số mũ = `lo + floor(r · (hi − lo + 1))`.
`restart` rút hai số (khối hiện tại, rồi khối kế). Mỗi lần bắn hợp lệ rút một số (khối kế mới). Khi một mốc loại khối và
khối `next` đang chờ bằng khối bị loại, nó được rút lại (thêm một số) trước khi rút khối kế mới.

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
6. **Mốc.** Nếu khối lớn nhất lập kỷ lục mới từ 1024 trở lên: đó là một mốc; nếu nó làm `hi` tăng thì mở khối mới, và mọi khối nhỏ hơn `2^lo` (khối bị loại) biến mất
   khỏi bàn, các khối bên dưới trong cùng cột dồn lên lấp chỗ (trọng lực), rồi giải ghép tiếp với các khối đã dồn.
   Ghép tiếp có thể lập mốc nữa, nên lặp lại bước này. Engine trả bước `milestone` (`milestone`, `unlocked`,
   `removed`, `gone`, `nextMilestone`) để trang hiện bảng "Mốc mới".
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
bảng mốc, dưới 1024 không có mốc, mốc 1024 (không đổi gì), mốc 2048 (mở 128, loại 2, cột dồn lên), 50 ván ngẫu nhiên × tối đa 400 nước (không lỗ hổng, chỉ lũy thừa của 2,
điểm không giảm), runner đọc tape.

## Not covered

So khớp với bản gốc (chưa có trace), số hàng/cột chính xác của bản gốc, tỉ lệ sinh khối thật của bản gốc, cách bản
gốc chọn vị trí khối ghép khi nhiều nhóm cùng ghép một lúc.
