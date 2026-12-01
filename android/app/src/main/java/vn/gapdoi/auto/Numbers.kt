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
        val k = units[unit[0]] ?: return null
        val shown = (intPart + if (frac.isNotEmpty()) ".$frac" else "").toDouble()
        val step = if (frac.isNotEmpty()) Math.pow(10.0, -frac.length.toDouble()) else 1.0
        // X2 Blocks dùng K = 1000 và cắt phần lẻ: "131K" = khối trong [131000, 132000) → 131072.
        // Khoảng đó (rộng hơn 1 đơn vị hiển thị, nhỏ hơn 2 lần) chứa tối đa một lũy thừa của 2.
        val lo = shown * Math.pow(1000.0, k.toDouble())
        val hi = (shown + step) * Math.pow(1000.0, k.toDouble())
        for (e in 1..62) {
            val p = 1L shl e
            if (p >= lo && p < hi) return p
        }
        // game khác có thể dùng K = 1024 không cắt: lấy lũy thừa của 2 lệch ≤ 3%
        val approx = shown * Math.pow(1024.0, k.toDouble())
        val e = (ln(approx) / ln(2.0)).roundToLong()
        if (e !in 1..62) return null
        val p = 1L shl e.toInt()
        return p.takeIf { abs(p - approx) / p <= 0.03 }
    }

    /**
     * Chữ của một bảng che bàn chơi: có một từ từ 3 chữ cái trở lên (LEVEL, UNLOCK, BLOCK) hoặc đúng dạng "2X".
     * Một hai chữ cái lẻ tẻ (OCR đọc nhầm vương miện, lấp lánh trên khối) không tính.
     */
    fun isWords(raw: String): Boolean {
        val t = raw.trim().uppercase()
        if (t.isEmpty() || parse(t) != null) return false
        return Regex("[A-Z]{3,}").containsMatchIn(t) || Regex("^\\d+X$").matches(t.replace(" ", ""))
    }
}
