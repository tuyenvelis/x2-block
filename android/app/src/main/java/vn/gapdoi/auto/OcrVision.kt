package vn.gapdoi.auto

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.util.concurrent.TimeUnit

/**
 * Đọc bàn chơi bằng chữ số trên khối (ML Kit, chạy trên máy). Thay cho đọc theo màu: nhật ký ván thật cho thấy
 * màu khối X2 Blocks nhiều cặp gần trùng nhau, đọc theo màu chỉ đúng khoảng nửa số nước.
 *
 * - Ô trống: 4 điểm mẫu đều tối (nền bàn rất tối, khối nào cũng sáng màu). Không cần dạy.
 * - Ô có khối: số OCR đọc được trong ô. Không đọc được thì phóng to riêng ô đó đọc lại; vẫn không được thì dùng màu
 *   đã tự học từ các ô OCR đọc chắc chắn (chỉ khi màu đó chưa từng ứng với hai số khác nhau); không nữa thì "?".
 * - Chữ cái trong vùng bàn chơi (LEVEL UP, 2X…) = có bảng che: không đọc bàn.
 * Phải gọi trên luồng nền (chờ ML Kit đồng bộ).
 */
class OcrVision {
    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    private val colorMemory = Palette() // màu → số, tự học từ OCR
    private val conflicted = ArrayList<Int>() // màu từng ứng với 2 số khác nhau: không tin

    class Found(val value: Long?, val words: Boolean, val box: Rect, val text: String)

    private fun ocr(bmp: Bitmap, crop: Rect, scale: Float = 1f): List<Found> {
        val r = Rect(crop).apply { intersect(0, 0, bmp.width, bmp.height) }
        if (r.width() < 8 || r.height() < 8) return emptyList()
        var img = Bitmap.createBitmap(bmp, r.left, r.top, r.width(), r.height())
        if (scale != 1f) img = Bitmap.createScaledBitmap(img, (r.width() * scale).toInt(), (r.height() * scale).toInt(), true)
        val text = runCatching { Tasks.await(recognizer.process(InputImage.fromBitmap(img, 0)), 3, TimeUnit.SECONDS) }.getOrNull() ?: return emptyList()
        val out = ArrayList<Found>()
        fun toScreen(b: Rect) = Rect((r.left + b.left / scale).toInt(), (r.top + b.top / scale).toInt(), (r.left + b.right / scale).toInt(), (r.top + b.bottom / scale).toInt())
        for (block in text.textBlocks) for (line in block.lines) {
            // cả dòng trước: ML Kit hay tách "131K" thành "131" và "K"
            val lb = line.boundingBox
            val whole = Numbers.parse(line.text)
            if (lb != null && whole != null) { out.add(Found(whole, false, toScreen(lb), line.text)); continue }
            for (el in line.elements) {
                val b = el.boundingBox ?: continue
                out.add(Found(Numbers.parse(el.text), Numbers.isWords(el.text), toScreen(b), el.text))
            }
            if (lb != null && Numbers.isWords(line.text)) out.add(Found(null, true, toScreen(lb), line.text))
        }
        return out
    }

    private fun bright(rgb: Int) = maxOf(Color.red(rgb), Color.green(rgb), Color.blue(rgb)) >= 95

    private fun remember(rgb: Int, v: Long) {
        if (conflicted.any { Palette.dist(it, rgb) < 20 }) return
        val same = colorMemory.entries.firstOrNull { Palette.dist(it.rgb, rgb) < 20 }
        when {
            same == null -> colorMemory.entries.add(Swatch(rgb, v))
            same.value != v -> { colorMemory.entries.remove(same); conflicted.add(rgb) }
        }
    }

    private fun fromColor(rgb: Int): Long? =
        if (conflicted.any { Palette.dist(it, rgb) < 20 }) null
        else colorMemory.entries.filter { Palette.dist(it.rgb, rgb) < 20 }.minByOrNull { Palette.dist(it.rgb, rgb) }?.value

    /** Màu đại diện của một ô: trung vị 4 điểm mẫu. */
    private fun cellColor(bmp: Bitmap, cal: Calib, c: Int, r: Int): Pair<Int, Boolean> {
        val x0 = cal.left + c * cal.cellW
        val y0 = cal.top + r * cal.cellH
        val cols = listOf(0.22f to 0.22f, 0.78f to 0.22f, 0.22f to 0.78f, 0.78f to 0.78f).map { (fx, fy) -> Vision.patch(bmp, x0 + fx * cal.cellW, y0 + fy * cal.cellH) }
        val brightN = cols.count { bright(it) }
        val med = Color.rgb(cols.map { Color.red(it) }.sorted()[2], cols.map { Color.green(it) }.sorted()[2], cols.map { Color.blue(it) }.sorted()[2])
        return med to (brightN >= 3)
    }

    fun read(bmp: Bitmap, cal: Calib): Reading {
        val unknown = ArrayList<Unknown>()
        val pad = (cal.cellW * 0.1f).toInt()
        val boardRect = Rect(cal.left.toInt() - pad, cal.top.toInt() - pad, cal.right.toInt() + pad, cal.bottom.toInt() + pad)
        val found = ocr(bmp, boardRect)
        val popup = found.any { it.words }
        val words = found.filter { it.words }.map { it.text }.distinct()

        val grid = Array(cal.cols) { LongArray(cal.rows) }
        for (c in 0 until cal.cols) for (r in 0 until cal.rows) {
            val (rgb, isBlock) = cellColor(bmp, cal, c, r)
            if (!isBlock) { grid[c][r] = 0; continue }
            val cx0 = cal.left + c * cal.cellW; val cy0 = cal.top + r * cal.cellH
            val inCell = found.filter { f ->
                val x = f.box.exactCenterX(); val y = f.box.exactCenterY()
                f.value != null && x in cx0..cx0 + cal.cellW && y in cy0..cy0 + cal.cellH
            }
            var v = inCell.maxByOrNull { it.box.width() * it.box.height() }?.value
            if (v == null && !popup) {
                // đọc lại riêng ô này, phóng to (chữ số đơn lẻ hay bị bỏ sót khi đọc cả bàn)
                val cell = Rect(cx0.toInt(), cy0.toInt(), (cx0 + cal.cellW).toInt(), (cy0 + cal.cellH).toInt())
                v = ocr(bmp, cell, scale = 160f / cal.cellH.coerceAtLeast(1f)).mapNotNull { it.value }.firstOrNull()
            }
            if (v != null) remember(rgb, v) else v = fromColor(rgb)
            grid[c][r] = v ?: -1
            if (v == null) unknown.add(Unknown(rgb, cx0 + cal.cellW / 2, cy0 + cal.cellH / 2))
        }
        if (!cal.stickTop) for (col in grid) col.reverse()

        fun slot(x: Float, y: Float, size: Float): Long {
            // điểm đã chỉnh nằm ở phần màu gần góc khối: lấy vùng vuông quanh nó đủ chứa cả khối
            val half = size
            val rect = Rect((x - half).toInt(), (y - half).toInt(), (x + half).toInt(), (y + half).toInt())
            val rgb = Vision.patch(bmp, x, y)
            if (!bright(rgb)) return 0
            val v = ocr(bmp, rect, scale = (2.2f * 160f / (2 * half)).coerceIn(1f, 4f))
                .filter { it.value != null }.maxByOrNull { it.box.width() * it.box.height() }?.value
            if (v != null) { remember(rgb, v); return v }
            return fromColor(rgb) ?: 0
        }
        val current = if (popup) 0 else slot(cal.currentX, cal.currentY, cal.cellW * 0.9f)
        val next = if (popup) 0 else slot(cal.nextX, cal.nextY, cal.cellW * 0.55f)
        if (popup) unknown.add(Unknown(Color.BLACK, (cal.left + cal.right) / 2, (cal.top + cal.bottom) / 2))
        return Reading(grid, current, next, unknown, popup, words)
    }

    fun close() = recognizer.close()
}
