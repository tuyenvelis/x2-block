package vn.gapdoi.auto

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Nhật ký một lượt chơi: mỗi dòng một sự kiện, dạng JSON. Lưu vào Download/AutoBanKhoi khi bot dừng, để xem lại các
 * nước trước khi thua (lúc đó bảng thua đã che bàn chơi). Mỗi nước ghi bàn bot đọc, khối đang/kế tiếp, cột chọn, và
 * bàn mà bot dự đoán sau nước đó; dòng "check" so dự đoán với bàn đọc được thật ở nước sau.
 */
class MoveLog {
    private val lines = ArrayList<String>()
    private val started = Date()

    private fun grid(g: Array<LongArray>) = g.joinToString(",", "[", "]") { col -> col.joinToString(",", "[", "]") }

    fun header(cal: Calib, palette: Palette) {
        lines.add("""{"t":"start","time":"${stamp(started)}","cols":${cal.cols},"rows":${cal.rows},"stickTop":${cal.stickTop},"palette":[${palette.entries.joinToString(",") { "[${it.rgb},${it.value}]" }}]}""")
    }

    fun move(n: Int, rd: Reading, col: Int, predicted: Board, depth: Int, spawn: Map<Long, Double>) {
        lines.add("""{"t":"move","n":$n,"grid":${grid(rd.grid)},"current":${rd.current},"next":${rd.next},"col":$col,"depth":$depth,"spawn":{${spawn.entries.joinToString(",") { "\"${it.key}\":${"%.3f".format(Locale.US, it.value)}" }}},"predicted":${grid(predicted.cells)}}""")
    }

    /** So bàn dự đoán với bàn đọc thật sau nước đó. */
    fun check(n: Int, predicted: Board, actual: Reading) {
        val same = predicted.cells.indices.all { predicted.cells[it].contentEquals(actual.grid[it]) }
        lines.add("""{"t":"check","n":$n,"match":$same${if (same) "" else ""","actual":${grid(actual.grid)}"""}}""")
    }

    fun note(text: String, rd: Reading? = null) {
        val esc = text.replace("\\", "\\\\").replace("\"", "\\\"")
        lines.add("""{"t":"note","text":"$esc"${if (rd != null) ""","grid":${grid(rd.grid)},"current":${rd.current},"next":${rd.next},"unknown":${rd.unknown.size}""" else ""}}""")
    }

    val moves get() = lines.count { it.startsWith("{\"t\":\"move\"") }
    val mismatches get() = lines.count { it.contains("\"match\":false") }

    /** Ghi ra Download/AutoBanKhoi/; trả tên file, hoặc null nếu lỗi. */
    fun export(ctx: Context): String? = runCatching {
        val name = "log-${stamp(started).replace(":", "").replace(" ", "-")}.txt"
        val bytes = (lines.joinToString("\n") + "\n").toByteArray()
        if (Build.VERSION.SDK_INT >= 29) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, name)
                put(MediaStore.Downloads.MIME_TYPE, "text/plain")
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/AutoBanKhoi")
            }
            val uri = ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return null
            ctx.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
            "Download/AutoBanKhoi/$name"
        } else {
            val dir = File(ctx.getExternalFilesDir(null), "logs").apply { mkdirs() }
            File(dir, name).writeBytes(bytes)
            "${dir.absolutePath}/$name"
        }
    }.getOrNull()

    private fun stamp(d: Date) = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(d)
}
