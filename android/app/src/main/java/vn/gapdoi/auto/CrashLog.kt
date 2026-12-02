package vn.gapdoi.auto

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Ghi lại lần app bị tắt đột ngột: lỗi Java/Kotlin (kèm stack trace) và bước cuối cùng đang làm. Lỗi trong thư viện
 * gốc (native) không bắt được, nhưng cờ "đang chạy" còn bật khi mở app lại cho biết lớp phủ đã chết giữa chừng.
 * Màn hình chính hiện lại thông tin này; chi tiết lưu vào Download/AutoBanKhoi (và Pictures/ trên Android 9-).
 */
object CrashLog {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("crash", Context.MODE_PRIVATE)

    fun install(ctx: Context) {
        val app = ctx.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            runCatching {
                val sw = StringWriter().also { e.printStackTrace(PrintWriter(it)) }
                val text = "Thời điểm: ${SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())}\n" +
                    "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}), ${Build.MANUFACTURER} ${Build.MODEL}, ABI ${Build.SUPPORTED_ABIS.joinToString()}\n" +
                    "Luồng: ${t.name}\nBước cuối: ${prefs(app).getString("step", "?")}\n\n$sw"
                prefs(app).edit().putString("crash", text).commit()
                save(app, text)
            }
            previous?.uncaughtException(t, e)
        }
    }

    fun step(ctx: Context, s: String) = prefs(ctx).edit().putString("step", s).apply()
    fun running(ctx: Context, on: Boolean) = prefs(ctx).edit().putBoolean("running", on).commit()

    /** Thông tin lần tắt đột ngột gần nhất (null nếu không có), và xoá nó. */
    fun takeReport(ctx: Context, serviceAlive: Boolean): String? {
        val p = prefs(ctx)
        val crash = p.getString("crash", null)
        val diedSilently = p.getBoolean("running", false) && !serviceAlive
        p.edit().remove("crash").putBoolean("running", serviceAlive).apply()
        return when {
            crash != null -> crash.lines().take(14).joinToString("\n")
            diedSilently -> "Lớp phủ bị tắt đột ngột mà không để lại lỗi Java (thường là lỗi trong thư viện đọc chữ hoặc hết bộ nhớ).\n" +
                "Bước cuối: ${p.getString("step", "?")}\nABI máy: ${Build.SUPPORTED_ABIS.joinToString()}"
            else -> null
        }
    }

    private fun save(ctx: Context, text: String) {
        val name = "crash-${SimpleDateFormat("yyyy-MM-dd-HHmmss", Locale.US).format(Date())}.txt"
        if (Build.VERSION.SDK_INT >= 29) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, name)
                put(MediaStore.Downloads.MIME_TYPE, "text/plain")
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/AutoBanKhoi")
            }
            ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)?.let { uri ->
                ctx.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray()) }
            }
        } else {
            for (type in arrayOf(Environment.DIRECTORY_DOWNLOADS, Environment.DIRECTORY_PICTURES)) runCatching {
                @Suppress("DEPRECATION")
                val dir = File(Environment.getExternalStoragePublicDirectory(type), "AutoBanKhoi").apply { mkdirs() }
                File(dir, name).writeText(text)
            }
        }
    }
}
