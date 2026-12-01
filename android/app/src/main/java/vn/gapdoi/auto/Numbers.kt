package vn.gapdoi.auto

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.roundToLong

/** Đổi chữ OCR đọc trên khối ("64", "4096", "16K", "1.5M") thành giá trị lũy thừa của 2. Thuần Kotlin, có test. */
object Numbers {
    private val units = mapOf('K' to 1, 'M' to 2, 'B' to 3, 'G' to 3, 'T' to 4)

    /** Sửa lỗi OCR hay gặp trên chữ số trắng: O→0, I/l/|→1, S→5, Z→2, khoảng trắng và dấu phân cách. */
    fun clean(raw: String): String = raw.trim().uppercase()
        .replace(" ", "").replace(",", "").replace("'", "")
        .map { when (it) { 'O', 'D', 'Q' -> '0'; 'I', 'L', '|', '!' -> '1'; 'S' -> '5'; 'Z' -> '2'; else -> it } }
        .joinToString("")

    /** Giá trị khối, hoặc null nếu chữ không phải số khối hợp lệ. */
    fun parse(raw: String): Long? {
        val t = clean(raw)
        val m = Regex("^(\\d{1,7})(?:\\.(\\d{1,2}))?([KMBGT]?)$").find(t) ?: return null
        val (intPart, frac, unit) = m.destructured
        if (unit.isEmpty()) {
            if (frac.isNotEmpty()) return null
            val v = intPart.toLong()
            return v.takeIf { isPowerOfTwo(it) && it >= 2 }
        }
        val x = (intPart + if (frac.isNotEmpty()) ".$frac" else "").toDouble()
        val k = units[unit[0]] ?: return null
        // game có thể dùng K = 1024 hoặc K = 1000: thử cả hai, lấy lũy thừa của 2 gần nhất nếu lệch ≤ 3%
        for (base in doubleArrayOf(1024.0, 1000.0)) {
            val approx = x * Math.pow(base, k.toDouble())
            if (approx < 2) continue
            val e = (ln(approx) / ln(2.0)).roundToLong()
            if (e !in 1..62) continue
            val p = 1L shl e.toInt()
            if (abs(p - approx) / p <= 0.03) return p
        }
        return null
    }

    /** Chữ có chứa chữ cái không phải đơn vị (vd "LEVEL", "2X", "UNLOCK"): dấu hiệu đang có bảng che bàn chơi. */
    fun isWords(raw: String): Boolean {
        val t = raw.trim().uppercase().replace(" ", "")
        if (t.isEmpty() || parse(t) != null) return false
        return t.count { it.isLetter() } >= 2 || Regex("\\d+X").containsMatchIn(t)
    }
}
