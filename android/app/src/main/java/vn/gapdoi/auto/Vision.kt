package vn.gapdoi.auto

import android.graphics.Bitmap
import android.graphics.Color
import kotlin.math.sqrt

/** Toạ độ màn hình (pixel thật) của bàn chơi và các khối, do người dùng chạm để hiệu chỉnh. */
data class Calib(
    val left: Float, val top: Float, val right: Float, val bottom: Float,
    val cols: Int = 5, val rows: Int = 7,
    val currentX: Float, val currentY: Float,
    val nextX: Float, val nextY: Float,
    val stickTop: Boolean = true, // true: khối dính lên trần (bắn từ dưới lên)
) {
    val cellW get() = (right - left) / cols
    val cellH get() = (bottom - top) / rows
    fun columnX(c: Int) = left + (c + 0.5f) * cellW
    fun tapY() = (top + bottom) / 2
    fun columnAt(x: Float) = ((x - left) / cellW).toInt().coerceIn(0, cols - 1)
}

data class Swatch(val rgb: Int, val value: Long)

class Palette(val entries: MutableList<Swatch> = mutableListOf()) {
    fun match(rgb: Int): Long? {
        var best: Long? = null
        var bestD = MATCH_DIST
        for (e in entries) {
            val d = dist(rgb, e.rgb)
            if (d < bestD) { best = e.value; bestD = d }
        }
        return best
    }

    companion object {
        const val MATCH_DIST = 38.0
        fun dist(a: Int, b: Int): Double {
            val dr = (Color.red(a) - Color.red(b)).toDouble()
            val dg = (Color.green(a) - Color.green(b)).toDouble()
            val db = (Color.blue(a) - Color.blue(b)).toDouble()
            return sqrt(dr * dr + dg * dg + db * db)
        }
    }
}

class Unknown(val rgb: Int, val x: Float, val y: Float)

class Reading(
    val grid: Array<LongArray>, // grid[c][r], r = 0 sát trần; 0 = trống; -1 = chưa biết
    val current: Long, // 0 = không đọc được
    val next: Long,
    val unknown: List<Unknown>,
    val popup: Boolean = false, // có chữ (LEVEL UP, 2X…) trong vùng bàn chơi: đang có bảng che
    val words: List<String> = emptyList(), // các chữ làm bot nghĩ có bảng che (để hiện khi Kiểm)
) {
    /** Đọc đủ, không có ô lạ và không có lỗ hổng giữa cột (lỗ hổng = đang chụp giữa hoạt ảnh). */
    val ready: Boolean
        get() {
            if (popup || unknown.isNotEmpty() || current <= 0) return false
            for (col in grid) {
                var empty = false
                for (v in col) {
                    if (v < 0) return false
                    if (v == 0L) empty = true else if (empty) return false
                }
            }
            return true
        }

    fun key() = grid.joinToString(";") { it.joinToString(",") } + "|$current|$next"
}

object Vision {
    private val samplePoints = arrayOf(floatArrayOf(0.22f, 0.22f), floatArrayOf(0.78f, 0.22f), floatArrayOf(0.22f, 0.78f), floatArrayOf(0.78f, 0.78f))
    private const val PATCH = 2

    /** Màu trung vị của ô vuông 5x5 quanh (x, y). */
    fun patch(bmp: Bitmap, x: Float, y: Float): Int {
        val cx = x.toInt().coerceIn(PATCH, bmp.width - PATCH - 1)
        val cy = y.toInt().coerceIn(PATCH, bmp.height - PATCH - 1)
        val n = (2 * PATCH + 1) * (2 * PATCH + 1)
        val px = IntArray(n)
        bmp.getPixels(px, 0, 2 * PATCH + 1, cx - PATCH, cy - PATCH, 2 * PATCH + 1, 2 * PATCH + 1)
        val r = px.map { Color.red(it) }.sorted()[n / 2]
        val g = px.map { Color.green(it) }.sorted()[n / 2]
        val b = px.map { Color.blue(it) }.sorted()[n / 2]
        return Color.rgb(r, g, b)
    }

    private fun classify(bmp: Bitmap, pal: Palette, pts: List<Pair<Float, Float>>, unknown: MutableList<Unknown>): Long? {
        val votes = HashMap<Long, Int>()
        for ((x, y) in pts) {
            val rgb = patch(bmp, x, y)
            val v = pal.match(rgb)
            if (v == null) unknown.add(Unknown(rgb, x, y)) else votes[v] = (votes[v] ?: 0) + 1
        }
        return votes.maxByOrNull { it.value }?.key
    }

    fun read(bmp: Bitmap, cal: Calib, pal: Palette): Reading {
        val unknown = ArrayList<Unknown>()
        val grid = Array(cal.cols) { c ->
            val col = LongArray(cal.rows) { r ->
                val x0 = cal.left + c * cal.cellW
                val y0 = cal.top + r * cal.cellH
                val pts = samplePoints.map { (x0 + it[0] * cal.cellW) to (y0 + it[1] * cal.cellH) }
                val u = ArrayList<Unknown>()
                val v = classify(bmp, pal, pts, u)
                // một điểm lạ trong ô đã nhận ra (dính chữ số, hiệu ứng) không tính là màu chưa biết
                if (v == null) { unknown.addAll(u); -1L } else v
            }
            if (!cal.stickTop) col.reverse()
            col
        }

        // Khối hiện tại: thử điểm đã chạm, rồi cùng độ lệch đó ở mọi cột (phòng khi khối chờ bắn đi theo cột đã chọn)
        val offset = cal.currentX - cal.columnX(cal.columnAt(cal.currentX))
        val currentPts = listOf(cal.currentX) + (0 until cal.cols).map { cal.columnX(it) + offset }
        var current = 0L
        for (x in currentPts) {
            val v = pal.match(patch(bmp, x, cal.currentY))
            if (v != null && v > 0) { current = v; break }
        }
        val next = pal.match(patch(bmp, cal.nextX, cal.nextY))?.takeIf { it > 0 } ?: 0L
        if (current == 0L) {
            val rgb = patch(bmp, cal.currentX, cal.currentY)
            if (pal.match(rgb) == null) unknown.add(Unknown(rgb, cal.currentX, cal.currentY))
        }
        if (next == 0L) {
            val rgb = patch(bmp, cal.nextX, cal.nextY)
            if (pal.match(rgb) == null) unknown.add(Unknown(rgb, cal.nextX, cal.nextY))
        }
        return Reading(grid, current, next, unknown)
    }

    /** Gom màu lạ thành nhóm (mỗi nhóm hỏi người dùng một lần), kèm số điểm mẫu; nhóm nhiều mẫu nhất trước. */
    fun cluster(unknown: List<Unknown>): List<Pair<Unknown, Int>> {
        val groups = ArrayList<Pair<Unknown, Int>>()
        for (u in unknown) {
            val i = groups.indexOfFirst { Palette.dist(it.first.rgb, u.rgb) < Palette.MATCH_DIST }
            if (i >= 0) groups[i] = groups[i].first to groups[i].second + 1 else groups.add(u to 1)
        }
        return groups.sortedByDescending { it.second }
    }
}
