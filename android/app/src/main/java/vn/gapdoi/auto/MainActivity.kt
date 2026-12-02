package vn.gapdoi.auto

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.TypedValue
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** Màn hình cấp quyền: hiển thị trên app khác, dịch vụ trợ năng (chạm), ghi màn hình; rồi bật lớp phủ. */
class MainActivity : Activity() {
    private lateinit var overlayStatus: TextView
    private lateinit var tapStatus: TextView
    private lateinit var crashBox: TextView

    private fun dp(v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()

    @SuppressLint("SetTextI18n")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"), 1)
        // Android 9 trở xuống (LDPlayer): cần quyền này để lưu nhật ký vào Download/ và Pictures/
        if (Build.VERSION.SDK_INT <= 28) requestPermissions(arrayOf("android.permission.WRITE_EXTERNAL_STORAGE"), 2)
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(28), dp(20), dp(28)) }
        fun title(t: String) = TextView(this).apply { text = t; textSize = 24f; setTextColor(Color.rgb(33, 24, 44)) }
        fun body(t: String) = TextView(this).apply { text = t; textSize = 15f; setTextColor(Color.DKGRAY); setPadding(0, dp(6), 0, dp(6)) }
        fun btn(t: String, f: () -> Unit) = Button(this).apply { text = t; isAllCaps = false; setOnClickListener { f() } }

        col.addView(title("Auto Bắn Khối"))
        crashBox = TextView(this).apply {
            textSize = 13f; setTextColor(Color.rgb(160, 30, 30)); setPadding(dp(12), dp(10), dp(12), dp(10))
            setBackgroundColor(Color.rgb(255, 228, 225)); visibility = android.view.View.GONE
        }
        col.addView(crashBox)
        col.addView(body("Bot tự chơi game bắn khối ghép số (kiểu X2 Blocks) đã cài trên máy. Nó nhìn màn hình, đọc các khối theo màu, chọn cột tốt nhất (nhìn trước 2 khối) và tự chạm. Ứng dụng không cần mạng và không gửi dữ liệu đi đâu."))

        col.addView(title("1. Hiện trên ứng dụng khác"))
        overlayStatus = body("")
        col.addView(overlayStatus)
        col.addView(btn("Mở cài đặt") {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        })

        col.addView(title("2. Bật dịch vụ trợ năng"))
        tapStatus = body("")
        col.addView(tapStatus)
        col.addView(btn("Mở cài đặt Trợ năng") { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) })

        col.addView(title("3. Bật lớp phủ"))
        col.addView(body("Khi Android hỏi quyền ghi màn hình, chọn \"Toàn bộ màn hình\" (không chọn một ứng dụng). Sau đó mở game."))
        col.addView(btn("Bắt đầu") {
            if (!Settings.canDrawOverlays(this)) { overlayStatus.text = "✗ Cần cấp quyền này trước"; return@btn }
            val mpm = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            @Suppress("DEPRECATION") startActivityForResult(mpm.createScreenCaptureIntent(), REQ_CAPTURE)
        })

        col.addView(title("Nhật ký"))
        col.addView(body("Mỗi lần bot dừng (■, ✕, thua, gặp màu lạ), nhật ký lượt chơi được lưu vào " +
            (if (Build.VERSION.SDK_INT >= 29) "Download/AutoBanKhoi." else "Download/AutoBanKhoi và Pictures/AutoBanKhoi (LDPlayer: thư mục Pictures được chia sẻ ra máy tính).") +
            " Máy này: Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})."))

        col.addView(title("Cách dùng"))
        col.addView(body(
            "• Mở game, vào bàn chơi. Kéo lớp phủ (nắm ⠿) ra chỗ không che bàn chơi.\n" +
            "• Chỉnh: chạm góc trên-trái của ô đầu tiên, góc dưới-phải của ô cuối, phần màu của khối đang chờ bắn, rồi khối kế tiếp. Lưới vàng phải khớp các ô; sửa số cột/hàng nếu cần.\n" +
            "• Màu: bot hỏi số của từng màu khối nó chưa biết (và ô trống). Làm lại mỗi khi gặp khối mới; khi đang chơi mà gặp màu lạ, bot tự dừng và nhắc.\n" +
            "• ▶ để chơi, ■ để dừng. Chậm/Vừa/Nhanh đổi thời gian chờ giữa hai lần bắn.\n" +
            "• Nếu game có cửa sổ quảng cáo hay bảng thưởng, bot sẽ đứng chờ; tự đóng chúng rồi bot chơi tiếp."))
        col.addView(body("Lưu ý: dùng bot có thể trái điều khoản của game. Chỉ dùng cho bạn chơi một mình."))
        setContentView(ScrollView(this).apply { addView(col, ViewGroup.LayoutParams(-1, -2)); setBackgroundColor(Color.rgb(251, 243, 228)) })
    }

    @SuppressLint("SetTextI18n")
    override fun onResume() {
        super.onResume()
        overlayStatus.text = if (Settings.canDrawOverlays(this)) "✓ Đã cho phép" else "✗ Chưa cho phép: bấm nút dưới, bật \"Auto Bắn Khối\""
        CrashLog.takeReport(this, isOverlayRunning())?.let {
            crashBox.text = "Lần chạy trước lớp phủ bị tắt đột ngột. Gửi đoạn này (hoặc file crash-… trong Download/AutoBanKhoi) cho người làm app:\n\n$it"
            crashBox.visibility = android.view.View.VISIBLE
        }
        tapStatus.text = if (tapEnabled()) "✓ Đã bật" else "✗ Chưa bật: vào Trợ năng → Ứng dụng đã cài → \"Auto Bắn Khối: chạm tự động\" → Bật"
    }

    private fun tapEnabled(): Boolean {
        if (TapService.instance != null) return true
        val enabled = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
        return enabled.contains("$packageName/") && enabled.contains("TapService")
    }

    @Deprecated("startActivityForResult đủ dùng cho một lần xin quyền")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION") super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_CAPTURE && resultCode == RESULT_OK && data != null) {
            OverlayService.start(this, resultCode, data)
            moveTaskToBack(true)
        }
    }

    companion object { const val REQ_CAPTURE = 7 }

    @Suppress("DEPRECATION")
    private fun isOverlayRunning(): Boolean {
        val am = getSystemService(ACTIVITY_SERVICE) as android.app.ActivityManager
        return am.getRunningServices(50).any { it.service.className == OverlayService::class.java.name }
    }
}
