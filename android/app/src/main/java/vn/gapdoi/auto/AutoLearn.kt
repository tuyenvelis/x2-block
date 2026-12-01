package vn.gapdoi.auto

/**
 * Đoán số của một màu mới gặp trong lúc chơi, để khỏi hỏi người dùng.
 *
 * 1. Theo nước vừa đi: mô phỏng nước bắn trên bàn trước đó; nếu bàn dự đoán có đúng một giá trị mới (chưa có trong
 *    bảng màu) và nó lớn hơn mọi giá trị đã biết, màu lạ là giá trị đó. Bắt được cả cú ghép nhảy cóc (64 ×3 → 256).
 * 2. Theo dãy nhân đôi: nếu các giá trị đã biết liền nhau (2, 4, …, 64), màu lạ là giá trị kế tiếp (128).
 *    Dùng cho khối mới mở xuất hiện ở ô chờ bắn / ô kế tiếp, hoặc khi mô phỏng không cho ra giá trị mới.
 */
object AutoLearn {
    /** known: các giá trị (> 0) đã có màu. predicted: bàn sau khi mô phỏng nước vừa đi (null nếu không có). */
    fun guess(known: Set<Long>, predicted: Board?): Long? {
        val max = known.maxOrNull() ?: return null
        if (predicted != null) {
            val fresh = predicted.cells.flatMap { it.toList() }.filter { it > 0 && it !in known }.toSet()
            if (fresh.size > 1) return null // không biết màu lạ ứng với giá trị nào
            if (fresh.size == 1) return fresh.first().takeIf { it > max && isPowerOfTwo(it) }
        }
        return nextInChain(known)
    }

    /** 2·max nếu các giá trị đã biết là một dãy nhân đôi liền nhau, ngược lại null. */
    fun nextInChain(known: Set<Long>): Long? {
        val vs = known.filter { it > 0 }.sorted()
        if (vs.isEmpty() || vs.any { !isPowerOfTwo(it) }) return null
        for (i in 1 until vs.size) if (vs[i] != vs[i - 1] * 2) return null
        return vs.last() * 2
    }
}
