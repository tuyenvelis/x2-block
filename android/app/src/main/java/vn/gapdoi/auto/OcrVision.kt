package vn.gapdoi.auto

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.util.concurrent.TimeUnit
import kotlin.math.abs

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

    // ---------- nhớ theo ô: ô trông y hệt lần trước thì dùng lại số cũ, không chạy OCR ----------

    private var cacheCal: Calib? = null
    private var cellSig: Array<Array<IntArray?>> = emptyArray()
    private var cellVal: Array<LongArray> = emptyArray()
    private val slotSig = arrayOfNulls<IntArray>(2)
    private val slotVal = LongArray(2)

    private fun cellRect(cal: Calib, c: Int, r: Int): Rect {
        val x0 = cal.left + c * cal.cellW; val y0 = cal.top + r * cal.cellH
        return Rect(x0.toInt(), y0.toInt(), (x0 + cal.cellW).toInt(), (y0 + cal.cellH).toInt())
    }

    // điểm đã chỉnh của khối chờ/kế tiếp nằm ở phần màu gần góc khối: vùng vuông quanh nó chứa cả khối
    private fun slotRect(cal: Calib, i: Int): Rect {
        val (x, y, half) = if (i == 0) Triple(cal.currentX, cal.currentY, cal.cellW * 0.9f) else Triple(cal.nextX, cal.nextY, cal.cellW * 0.55f)
        return Rect((x - half).toInt(), (y - half).toInt(), (x + half).toInt(), (y + half).toInt())
    }

    /** "Chữ ký" một vùng: màu 6x6 điểm (mỗi kênh lượng tử hoá còn 32 mức). */
    private fun signature(bmp: Bitmap, r: Rect): IntArray = IntArray(36) { i ->
        val fx = 0.15f + 0.14f * (i % 6); val fy = 0.15f + 0.14f * (i / 6)
        val rgb = Vision.patch(bmp, r.left + fx * r.width(), r.top + fy * r.height())
        (Color.red(rgb) shr 3 shl 10) or (Color.green(rgb) shr 3 shl 5) or (Color.blue(rgb) shr 3)
    }

    private fun same(a: IntArray?, b: IntArray?): Boolean {
        if (a == null || b == null || a.size != b.size) return false
        var ok = 0
        for (i in a.indices) {
            val x = a[i]; val y = b[i]
            if (abs((x shr 10) - (y shr 10)) <= 1 && abs(((x shr 5) and 31) - ((y shr 5) and 31)) <= 1 && abs((x and 31) - (y and 31)) <= 1) ok++
        }
        return ok >= 33
    }

    /** Chữ ký cả màn chơi (mọi ô + hai khối chờ), để biết màn đã đứng yên chưa mà không cần OCR. */
    fun frameKey(bmp: Bitmap, cal: Calib): List<IntArray> =
        (0 until cal.cols).flatMap { c -> (0 until cal.rows).map { r -> signature(bmp, cellRect(cal, c, r)) } } +
            listOf(signature(bmp, slotRect(cal, 0)), signature(bmp, slotRect(cal, 1)))

    fun sameFrame(a: List<IntArray>?, b: List<IntArray>): Boolean = a != null && a.size == b.size && a.indices.all { same(a[it], b[it]) }

    /** Số OCR lần gần nhất (để ghi nhật ký tốc độ). */
    var lastOcrCalls = 0
        private set

    private fun readCell(bmp: Bitmap, cal: Calib, c: Int, r: Int, found: List<Found>?): Long? {
        val (rgb, isBlock) = cellColor(bmp, cal, c, r)
        if (!isBlock) return 0
        val cell = cellRect(cal, c, r)
        var v = found?.filter { f ->
            f.value != null && cell.contains(f.box.exactCenterX().toInt(), f.box.exactCenterY().toInt())
        }?.maxByOrNull { it.box.width() * it.box.height() }?.value
        if (v == null) {
            // đọc riêng ô này, phóng to (chữ số đơn lẻ hay bị bỏ sót khi đọc cả bàn)
            lastOcrCalls++
            v = ocr(bmp, cell, scale = 160f / cal.cellH.coerceAtLeast(1f)).mapNotNull { it.value }.firstOrNull()
        }
        if (v != null) remember(rgb, v) else v = fromColor(rgb)
        return v
    }

    private fun readSlot(bmp: Bitmap, cal: Calib, i: Int): Long {
        val x = if (i == 0) cal.currentX else cal.nextX
        val y = if (i == 0) cal.currentY else cal.nextY
        val rgb = Vision.patch(bmp, x, y)
        if (!bright(rgb)) return 0
        val rect = slotRect(cal, i)
        lastOcrCalls++
        val v = ocr(bmp, rect, scale = (2.2f * 160f / rect.width()).coerceIn(1f, 4f))
            .filter { it.value != null }.maxByOrNull { it.box.width() * it.box.height() }?.value
        if (v != null) { remember(rgb, v); return v }
        return fromColor(rgb) ?: 0
    }

    fun read(bmp: Bitmap, cal: Calib): Reading {
        lastOcrCalls = 0
        if (cal != cacheCal) {
            cacheCal = cal
            cellSig = Array(cal.cols) { arrayOfNulls<IntArray>(cal.rows) }
            cellVal = Array(cal.cols) { LongArray(cal.rows) { -1 } }
            slotSig.fill(null); slotVal.fill(0)
        }
        val sigs = Array(cal.cols) { c -> Array(cal.rows) { r -> signature(bmp, cellRect(cal, c, r)) } }
        val changed = (0 until cal.cols).sumOf { c -> (0 until cal.rows).count { r -> !(same(sigs[c][r], cellSig[c][r]) && cellVal[c][r] >= 0) } }

        // Nhiều ô đổi một lúc (ván mới, bảng che bàn…): đọc chữ cả bàn, cũng để tìm chữ của bảng (LEVEL UP, 2X)
        var found: List<Found>? = null
        var popup = false
        var words = emptyList<String>()
        if (changed > 8) {
            val pad = (cal.cellW * 0.1f).toInt()
            lastOcrCalls++
            found = ocr(bmp, Rect(cal.left.toInt() - pad, cal.top.toInt() - pad, cal.right.toInt() + pad, cal.bottom.toInt() + pad))
            popup = found.any { it.words }
            words = found.filter { it.words }.map { it.text }.distinct()
        }

        val unknown = ArrayList<Unknown>()
        val grid = Array(cal.cols) { LongArray(cal.rows) }
        for (c in 0 until cal.cols) for (r in 0 until cal.rows) {
            val v: Long? = when {
                popup -> cellColor(bmp, cal, c, r).let { if (!it.second) 0L else null }
                same(sigs[c][r], cellSig[c][r]) && cellVal[c][r] >= 0 -> cellVal[c][r]
                else -> readCell(bmp, cal, c, r, found)
            }
            grid[c][r] = v ?: -1
            if (!popup) { cellSig[c][r] = sigs[c][r]; cellVal[c][r] = v ?: -1 }
            if (v == null && !popup) unknown.add(Unknown(cellColor(bmp, cal, c, r).first, cal.columnX(c), cal.top + (r + 0.5f) * cal.cellH))
        }
        if (!cal.stickTop) for (col in grid) col.reverse()

        val slots = LongArray(2)
        if (!popup) for (i in 0..1) {
            val sig = signature(bmp, slotRect(cal, i))
            slots[i] = if (same(sig, slotSig[i]) && slotVal[i] > 0) slotVal[i] else readSlot(bmp, cal, i)
            slotSig[i] = sig; slotVal[i] = slots[i]
        }
        if (popup) unknown.add(Unknown(Color.BLACK, (cal.left + cal.right) / 2, (cal.top + cal.bottom) / 2))
        return Reading(grid, slots[0], slots[1], unknown, popup, words)
    }

    fun close() = recognizer.close()
}
