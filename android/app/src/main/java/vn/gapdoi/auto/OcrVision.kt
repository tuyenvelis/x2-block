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
    private val recognizer by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }
    private val colorMemory = Palette() // màu → số, tự học từ OCR
    private val conflicted = ArrayList<Int>() // màu từng ứng với 2 số khác nhau: không tin

    class Found(val value: Long?, val words: Boolean, val box: Rect, val text: String)

    // thống kê để hiện khi Kiểm: OCR hỏng thì mọi ô thành "?", cần biết là hỏng chứ không phải đọc sai
    @Volatile var calls = 0; private set
    @Volatile var timeouts = 0; private set
    @Volatile var failures = 0; private set
    @Volatile var lastError: String? = null; private set
    @Volatile var ready = false; private set

    // thống kê một chu kỳ (từ lúc bắt đầu đọc tới lúc quyết định một nước), để ghi nhật ký tốc độ
    var cycleCalls = 0; private set
    var cycleMs = 0L; private set
    var cycleMaxMs = 0L; private set
    var cycleTimeouts = 0; private set
    var enhancedHits = 0; private set // số ô đọc được nhờ tăng tương phản
    var predictedFills = 0; private set // số ô không đọc được, lấy theo dự đoán
    fun resetCycle() { cycleCalls = 0; cycleMs = 0; cycleMaxMs = 0; cycleTimeouts = 0 }

    fun stats() = "Bộ đọc chữ: ${if (ready) "sẵn sàng" else "chưa sẵn sàng"} · $calls lượt đọc, $timeouts quá hạn, $failures lỗi, " +
        "$enhancedHits ô đọc nhờ tăng tương phản, $predictedFills ô lấy theo dự đoán" +
        (lastError?.let { " · lỗi gần nhất: $it" } ?: "")

    /** Nạp mô hình ngay khi bật (lần đọc đầu có thể mất nhiều giây trên giả lập). true nếu nạp xong. */
    fun warmUp(): Boolean {
        val img = Bitmap.createBitmap(96, 48, Bitmap.Config.ARGB_8888).apply {
            val c = android.graphics.Canvas(this)
            c.drawColor(Color.BLACK)
            c.drawText("64", 20f, 32f, android.graphics.Paint().apply { color = Color.WHITE; textSize = 28f })
        }
        return try {
            synchronized(this) { Tasks.await(recognizer.process(InputImage.fromBitmap(img, 0)), 20, TimeUnit.SECONDS) }
            ready = true; true
        } catch (e: Throwable) {
            lastError = "nạp bộ đọc chữ: " + describe(e)
            false
        }
    }

    private fun describe(e: Throwable) = (e.cause ?: e).let { "${it.javaClass.simpleName}: ${it.message}" }.take(160)

    /**
     * Ảnh đen trắng làm nổi chữ, dùng khi đọc lần đầu thất bại. Nền = độ sáng trung vị của ô; chữ là phía lệch xa hơn
     * (sáng hơn: chữ trắng trên khối đậm; tối hơn: chữ xám đậm trên khối nhạt như 16M xanh da trời). Chữ thành đen,
     * nền thành trắng.
     */
    private fun binarizeText(src: Bitmap): Bitmap {
        val w = src.width; val h = src.height
        val px = IntArray(w * h)
        src.getPixels(px, 0, w, 0, 0, w, h)
        val lum = IntArray(px.size) { val c = px[it]; (Color.red(c) * 30 + Color.green(c) * 59 + Color.blue(c) * 11) / 100 }
        val sorted = lum.sortedArray()
        val med = sorted[sorted.size / 2]
        val lo = sorted[sorted.size / 100]
        val hi = sorted[sorted.size - 1 - sorted.size / 100]
        val lightText = hi - med >= med - lo
        val t = if (lightText) (med + hi) / 2 else (med + lo) / 2
        for (i in px.indices) px[i] = if (if (lightText) lum[i] >= t else lum[i] <= t) Color.BLACK else Color.WHITE
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun ocr(bmp: Bitmap, crop: Rect, scale: Float = 1f, enhance: Boolean = false): List<Found> {
        val r = Rect(crop).apply { intersect(0, 0, bmp.width, bmp.height) }
        if (r.width() < 8 || r.height() < 8) return emptyList()
        var img = Bitmap.createBitmap(bmp, r.left, r.top, r.width(), r.height())
        if (scale != 1f) img = Bitmap.createScaledBitmap(img, (r.width() * scale).toInt().coerceAtLeast(8), (r.height() * scale).toInt().coerceAtLeast(8), true)
        if (enhance) img = binarizeText(img)
        calls++; cycleCalls++
        val t0 = System.currentTimeMillis()
        // bắt cả Error (thiếu thư viện, hết bộ nhớ…): để lọt ra là app tắt, lớp phủ biến mất
        val text = try {
            // Chờ tới 15 s: bỏ ngang một lượt không huỷ được việc ML Kit đang làm, lượt sau phải xếp hàng sau nó,
            // nên timeout ngắn làm các lượt dồn ứ rồi lượt nào cũng quá hạn (bot đứng im).
            synchronized(this) { Tasks.await(recognizer.process(InputImage.fromBitmap(img, 0)), 15, TimeUnit.SECONDS) }
        } catch (e: java.util.concurrent.TimeoutException) {
            timeouts++; cycleTimeouts++; lastError = "quá 15 giây"; return emptyList()
        } catch (e: Throwable) {
            failures++; lastError = describe(e); return emptyList()
        } finally {
            val dt = System.currentTimeMillis() - t0
            cycleMs += dt; if (dt > cycleMaxMs) cycleMaxMs = dt
        }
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

    /**
     * Tỉ lệ thu/phóng ảnh trước khi OCR: đưa một ô về cao ~72 px (chữ số ~30 px, đủ cho ML Kit). Ảnh nhỏ thì OCR
     * nhanh hơn nhiều; trước đây ảnh bị phóng to 1,2–2,5 lần, mỗi lượt đọc chậm tới vài giây trên giả lập.
     */
    private fun cellScale(cal: Calib) = (72f / cal.cellH.coerceAtLeast(1f)).coerceIn(0.3f, 2f)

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

    private fun readCell(bmp: Bitmap, cal: Calib, c: Int, r: Int, found: List<Found>?, minPlausible: Long): Long? {
        val (rgb, isBlock) = cellColor(bmp, cal, c, r)
        if (!isBlock) return 0
        val cell = cellRect(cal, c, r)
        var f = found?.filter { f ->
            f.value != null && cell.contains(f.box.exactCenterX().toInt(), f.box.exactCenterY().toInt())
        }?.maxByOrNull { it.box.width() * it.box.height() }
        if (f == null) {
            // đọc riêng ô này, phóng to (chữ số đơn lẻ hay bị bỏ sót khi đọc cả bàn)
            lastOcrCalls++
            f = ocr(bmp, cell, scale = cellScale(cal)).filter { it.value != null }.maxByOrNull { it.box.width() * it.box.height() }
        }
        if (f == null) {
            // vẫn không ra: tăng tương phản (chữ trắng trên nền nhạt) rồi đọc lại
            lastOcrCalls++
            f = ocr(bmp, cell, scale = cellScale(cal), enhance = true).filter { it.value != null }.maxByOrNull { it.box.width() * it.box.height() }
            if (f != null) enhancedHits++
        }
        var v = f?.value
        // ô vừa đổi không thể nhỏ hơn khối nhỏ nhất game đang ra: OCR đã đánh rơi đơn vị ("8M" → "8")
        if (v != null && v < minPlausible) v = Numbers.recoverUnit(f!!.text, minPlausible)
        if (v != null) remember(rgb, v) else if (f == null) v = fromColor(rgb)?.takeIf { it >= minPlausible }
        return v
    }

    /** Quên số đã nhớ của một ô (vd khi bàn đọc được lệch với dự đoán), để lần đọc sau chạy OCR lại. */
    fun forget(c: Int, r: Int) {
        if (c in cellVal.indices && r in cellVal[c].indices) { cellVal[c][r] = -1; cellSig[c][r] = null }
    }

    private val slotText = arrayOf("", "")

    private fun readSlot(bmp: Bitmap, cal: Calib, i: Int): Long {
        slotText[i] = ""
        val x = if (i == 0) cal.currentX else cal.nextX
        val y = if (i == 0) cal.currentY else cal.nextY
        val rgb = Vision.patch(bmp, x, y)
        if (!bright(rgb)) return 0
        val rect = slotRect(cal, i)
        lastOcrCalls++
        // khối chờ to bằng một ô; khối kế tiếp nhỏ khoảng nửa ô nên cần phóng to gấp đôi để chữ đủ cỡ
        val f = ocr(bmp, rect, scale = if (i == 0) cellScale(cal) else (cellScale(cal) * 2f).coerceAtMost(2.5f))
            .filter { it.value != null }.maxByOrNull { it.box.width() * it.box.height() }
        val v = f?.value
        if (v != null) { slotText[i] = f.text; remember(rgb, v); return v }
        return fromColor(rgb) ?: 0
    }

    /**
     * minPlausible: khối nhỏ nhất game đang ra, từ các khối đã thấy (0 nếu chưa biết). Ngưỡng dùng thật là số lớn hơn
     * giữa nó và (khối chờ lớn nhất / 32); ô đọc ra nhỏ hơn ngưỡng là đọc sai.
     */
    /** predicted: bàn bot dự đoán sau nước vừa đi (null nếu chưa có); ô không đọc được mà dự đoán có khối thì lấy số dự đoán. */
    fun read(bmp: Bitmap, cal: Calib, minPlausible: Long = 0, predicted: Board? = null): Reading {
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
            found = ocr(bmp, Rect(cal.left.toInt() - pad, cal.top.toInt() - pad, cal.right.toInt() + pad, cal.bottom.toInt() + pad), scale = cellScale(cal))
            popup = found.any { it.words }
            words = found.filter { it.words }.map { it.text }.distinct()
        }

        // Khối chờ/kế tiếp đọc trước: game luôn ra 6 mức khối liền nhau, nên khối nhỏ nhất còn trên bàn ≥ khối lớn
        // nhất trong hai khối chờ / 32 (mức thấp hơn đã bị loại và xoá khỏi bàn). Ô đọc ra nhỏ hơn = OCR đánh rơi đơn vị.
        val slots = LongArray(2)
        if (!popup) for (i in 0..1) {
            val sig = signature(bmp, slotRect(cal, i))
            slots[i] = if (same(sig, slotSig[i]) && slotVal[i] > 0) slotVal[i] else readSlot(bmp, cal, i)
            slotSig[i] = sig; slotVal[i] = slots[i]
        }
        var bound = maxOf(minPlausible, maxOf(slots[0], slots[1]) / 32)
        // một khối chờ đọc ra nhỏ hơn ngưỡng (khối kia lớn): nó bị rơi đơn vị, vd "8" bên cạnh 4M là 8M
        for (i in 0..1) if (slots[i] in 1 until bound) {
            Numbers.recoverUnit(slotText[i], bound)?.let { slots[i] = it; slotVal[i] = it }
        }
        bound = maxOf(minPlausible, maxOf(slots[0], slots[1]) / 32)

        val unknown = ArrayList<Unknown>()
        val grid = Array(cal.cols) { LongArray(cal.rows) }
        for (c in 0 until cal.cols) for (r in 0 until cal.rows) {
            val v: Long? = when {
                popup -> cellColor(bmp, cal, c, r).let { if (!it.second) 0L else null }
                // số đã nhớ vẫn dùng nếu ô không đổi, trừ khi nó dưới ngưỡng (khối đó đã bị loại: số nhớ là sai)
                same(sigs[c][r], cellSig[c][r]) && (cellVal[c][r] == 0L || cellVal[c][r] >= maxOf(bound, 1)) -> cellVal[c][r]
                else -> readCell(bmp, cal, c, r, found, bound)
                    ?: predicted?.cells?.getOrNull(c)?.getOrNull(if (cal.stickTop) r else cal.rows - 1 - r)
                        ?.takeIf { it > 0 && cellColor(bmp, cal, c, r).second }?.also { predictedFills++ }
            }
            grid[c][r] = v ?: -1
            if (!popup) { cellSig[c][r] = sigs[c][r]; cellVal[c][r] = v ?: -1 }
            if (v == null && !popup) unknown.add(Unknown(cellColor(bmp, cal, c, r).first, cal.columnX(c), cal.top + (r + 0.5f) * cal.cellH))
        }
        if (!cal.stickTop) for (col in grid) col.reverse()

        if (popup) unknown.add(Unknown(Color.BLACK, (cal.left + cal.right) / 2, (cal.top + cal.bottom) / 2))
        return Reading(grid, slots[0], slots[1], unknown, popup, words)
    }

    fun close() { runCatching { recognizer.close() } }
}
