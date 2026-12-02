package vn.gapdoi.auto

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.text.InputType
import android.util.DisplayMetrics
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Dịch vụ chạy nền: chụp màn hình (MediaProjection), hiện lớp phủ điều khiển, và vòng lặp tự chơi:
 * chụp → đọc bàn bằng màu → bot chọn cột → chạm qua TapService → chờ bàn đứng yên → lặp.
 */
class OverlayService : Service() {
    private lateinit var wm: WindowManager
    private lateinit var store: Store
    private val main = Handler(Looper.getMainLooper())

    private var projection: MediaProjection? = null
    private var reader: ImageReader? = null
    private var vdisplay: VirtualDisplay? = null
    private var screenW = 0
    private var screenH = 0
    @Volatile private var lastFrame: Bitmap? = null

    private var panel: LinearLayout? = null
    private lateinit var status: TextView
    private lateinit var playBtn: TextView
    private lateinit var speedBtn: TextView
    private var calibView: View? = null
    private var dialog: View? = null
    private val checkViews = ArrayList<View>()

    @Volatile private var playing = false
    @Volatile private var log: MoveLog? = null
    private val ocr by lazy { OcrVision() } // đọc chữ số trên khối; chỉ gọi từ một luồng nền mỗi lúc
    private var worker: Thread? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        CrashLog.install(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) { stopSelf(); return START_NOT_STICKY }
        if (projection != null) return START_NOT_STICKY
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        store = Store(this)
        startInForeground()
        val code = intent?.getIntExtra(EXTRA_CODE, 0) ?: 0
        @Suppress("DEPRECATION")
        val data: Intent? = if (Build.VERSION.SDK_INT >= 33) intent?.getParcelableExtra(EXTRA_DATA, Intent::class.java) else intent?.getParcelableExtra(EXTRA_DATA)
        if (data == null) { stopSelf(); return START_NOT_STICKY }
        val mpm = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        projection = mpm.getMediaProjection(code, data).also {
            it.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() { main.post { stopSelf() } }
            }, main)
        }
        startCapture()
        showPanel()
        setStatus("Đang nạp bộ đọc chữ…")
        CrashLog.running(this, true)
        Thread {
            val ok = runCatching { ocr.warmUp() }.getOrDefault(false)
            setStatus(if (!ok) "Bộ đọc chữ chưa nạp được: ${ocr.lastError}" else if (store.calib == null) "Mở game, bấm Chỉnh" else "Sẵn sàng: bấm ▶")
        }.start()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        CrashLog.running(this, false)
        stopPlaying("Đã tắt") // lưu nhật ký nếu đang chơi
        runCatching { ocr.close() }
        (listOfNotNull(panel, calibView, dialog) + checkViews).forEach { runCatching { wm.removeView(it) } }
        vdisplay?.release()
        reader?.close()
        projection?.stop()
        projection = null
        super.onDestroy()
    }

    // ---------- foreground + chụp màn hình ----------

    private fun startInForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel("auto", "Lớp phủ tự chơi", NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(this, 0, Intent(this, OverlayService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(this, "auto")
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle("Auto Bắn Khối đang chạy")
            .setContentText("Lớp phủ đang hiện. Chạm để tắt.")
            .setContentIntent(stop)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 29) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION) else startForeground(1, n)
    }

    private fun startCapture() {
        val dm = DisplayMetrics()
        if (Build.VERSION.SDK_INT >= 30) {
            val b = wm.currentWindowMetrics.bounds
            screenW = b.width(); screenH = b.height()
        } else {
            @Suppress("DEPRECATION") wm.defaultDisplay.getRealMetrics(dm)
            screenW = dm.widthPixels; screenH = dm.heightPixels
        }
        val dpi = resources.displayMetrics.densityDpi
        reader = ImageReader.newInstance(screenW, screenH, PixelFormat.RGBA_8888, 2)
        vdisplay = projection!!.createVirtualDisplay("auto-ban-khoi", screenW, screenH, dpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader!!.surface, null, null)
    }

    /** Ảnh màn hình mới nhất (hoặc ảnh trước nếu màn hình chưa đổi). */
    @Synchronized
    private fun grab(): Bitmap? {
        val img = reader?.acquireLatestImage()
        if (img != null) {
            try {
                val plane = img.planes[0]
                val pixelStride = plane.pixelStride
                val rowPadding = plane.rowStride - pixelStride * img.width
                val bmp = Bitmap.createBitmap(img.width + rowPadding / pixelStride, img.height, Bitmap.Config.ARGB_8888)
                bmp.copyPixelsFromBuffer(plane.buffer)
                lastFrame = if (rowPadding == 0) bmp else Bitmap.createBitmap(bmp, 0, 0, img.width, img.height)
            } finally { img.close() }
        }
        return lastFrame
    }

    private fun grabFresh(): Bitmap? {
        repeat(20) { grab()?.let { return it }; Thread.sleep(50) }
        return null
    }

    // ---------- lớp phủ điều khiển ----------

    private fun dp(v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()

    private fun overlayParams(w: Int, h: Int, focusable: Boolean = false) = WindowManager.LayoutParams(
        w, h,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        (if (focusable) 0 else WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE) or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
        PixelFormat.TRANSLUCENT,
    ).apply { gravity = Gravity.TOP or Gravity.START }

    private fun button(text: String, onClick: () -> Unit) = Button(this).apply {
        this.text = text
        isAllCaps = false
        minWidth = 0; minimumWidth = 0
        setPadding(dp(10), 0, dp(10), 0)
        setOnClickListener { onClick() }
    }

    /** Nút nhỏ cho thanh điều khiển. */
    private fun chip(text: String, onClick: () -> Unit) = TextView(this).apply {
        this.text = text
        textSize = 13f
        setTextColor(Color.rgb(42, 29, 16))
        gravity = Gravity.CENTER
        setPadding(dp(9), dp(5), dp(9), dp(5))
        background = GradientDrawable().apply { setColor(Color.rgb(255, 228, 92)); cornerRadius = dp(8).toFloat() }
        layoutParams = LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(3) }
        setOnClickListener { onClick() }
    }

    @SuppressLint("ClickableViewAccessibility", "SetTextI18n")
    private fun showPanel() {
        val bg = GradientDrawable().apply { setColor(Color.argb(235, 33, 24, 44)); cornerRadius = dp(14).toFloat() }
        val handle = TextView(this).apply {
            text = "⠿"; setTextColor(Color.WHITE); textSize = 18f; setPadding(dp(4), 0, dp(6), 0)
        }
        playBtn = chip("▶") { if (playing) stopPlaying() else startPlaying() }
        speedBtn = chip(speedLabel()) { cycleSpeed() }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(handle)
            addView(playBtn)
            addView(chip("Chỉnh") { startCalibration() })
            addView(chip("Kiểm") { inspect() })
            addView(chip("Nút") { teachButton() })
            addView(speedBtn)
            addView(chip("✕") { stopSelf() })
        }
        status = TextView(this).apply {
            setTextColor(Color.WHITE); textSize = 11f; setPadding(dp(6), dp(3), dp(6), dp(2))
            maxWidth = dp(230); maxLines = 3; ellipsize = android.text.TextUtils.TruncateAt.END
            text = if (store.calib == null) "Mở game, bấm Chỉnh" else "Sẵn sàng: bấm ▶"
        }
        val p = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = bg
            setPadding(dp(3), dp(3), dp(3), dp(3))
            addView(row); addView(status)
        }
        val params = overlayParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { x = dp(8); y = dp(80) }
        var downX = 0f; var downY = 0f; var startX = 0; var startY = 0
        handle.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> { downX = e.rawX; downY = e.rawY; startX = params.x; startY = params.y }
                MotionEvent.ACTION_MOVE -> {
                    params.x = startX + (e.rawX - downX).toInt(); params.y = startY + (e.rawY - downY).toInt()
                    wm.updateViewLayout(p, params)
                }
            }
            true
        }
        wm.addView(p, params)
        panel = p
    }

    private fun setStatus(s: String) {
        CrashLog.step(this, s) // nhớ bước cuối, để biết app tắt đột ngột ở đâu
        main.post { if (::status.isInitialized) status.text = s }
    }

    private fun speedLabel() = when (store.tapDelayMs) { 1100L -> "Chậm"; 300L, 450L -> "Nhanh"; else -> "Vừa" }
    private fun cycleSpeed() {
        store.tapDelayMs = when (store.tapDelayMs) { 1100L -> 700L; 700L -> 300L; else -> 1100L }
        speedBtn.text = speedLabel()
    }

    // ---------- tự chơi ----------

    private fun startPlaying() {
        val cal = store.calib ?: return run { setStatus("Chưa hiệu chỉnh: bấm Chỉnh trước") }
        if (TapService.instance == null) { setStatus("Chưa bật dịch vụ trợ năng (mở app Auto Bắn Khối để bật)"); return }
        if (panelCovers(cal)) { setStatus("Lớp phủ che bàn chơi: kéo ⠿ ra chỗ khác"); return }
        if (!ocr.ready) { setStatus("Bộ đọc chữ chưa sẵn sàng, chờ vài giây rồi ▶ lại" + (ocr.lastError?.let { " ($it)" } ?: "")); return }
        if (store.legacyButtons > 0 && store.buttons.isEmpty()) setStatus("Nút dạy kiểu cũ bị bỏ qua: bấm Nút → Xoá hết nút → dạy lại")
        closeCheck()
        playing = true
        playBtn.text = "■"
        worker = Thread {
            try { playLoop(cal) } catch (e: Throwable) {
                log?.note("lỗi: ${e.javaClass.simpleName}: ${e.message}")
                stopPlaying("Bot gặp lỗi và đã dừng: ${e.javaClass.simpleName}: ${e.message?.take(80)}")
            }
        }.apply { isDaemon = true; start() }
    }

    private fun stopPlaying(msg: String? = null) {
        playing = false
        main.post { if (::playBtn.isInitialized) { playBtn.text = "▶"; if (msg != null) status.text = msg } }
        // lưu nhật ký lượt chơi vào Download/AutoBanKhoi để xem lại các nước trước khi dừng/thua
        val l = log ?: return
        log = null
        if (l.moves == 0) return
        Thread {
            val name = l.export(applicationContext)
            main.post {
                if (::status.isInitialized) status.text = (msg ?: "Đã dừng") + if (name != null) " · nhật ký: $name" else " · không lưu được nhật ký"
            }
        }.start()
    }

    private fun playLoop(cal: Calib) {
        val log = MoveLog().also { it.header(cal, Palette()); this.log = it }
        var moves = 0
        var lastKey: String? = null
        var waits = 0
        var before: Board? = null // bàn trước nước vừa bắn, để đoán số khi gặp màu mới
        var shotValue = 0L
        var shotCol = -1
        var predicted: Board? = null // bàn bot dự đoán sau nước vừa bắn (so với bàn thật ở nước sau)
        val spawned = ArrayDeque<Long>() // các khối game vừa ra gần đây, để ước lượng khối thứ ba
        var buttonTaps = 0 // số lần bấm nút liên tiếp mà bàn chưa đọc lại được
        var lastFrame: List<IntArray>? = null
        var shotFrame: List<IntArray>? = null // màn lúc vừa chạm: phải thấy màn đổi rồi mới đọc bàn tiếp
        var shotAt = 0L
        var readStart = 0L
        var movingSince = 0L // màn chuyển động liên tục từ lúc nào
        var reads = 0 // số lần đọc bàn trong một chu kỳ quyết định
        val notReady = LinkedHashMap<String, Int>() // lý do bàn chưa sẵn sàng, đếm theo chu kỳ
        while (playing) {
            val bmp = grabFresh() ?: run { Thread.sleep(200); null } ?: continue
            if (shotFrame != null) {
                val f = ocr.frameKey(bmp, cal)
                if (ocr.sameFrame(shotFrame, f) && System.currentTimeMillis() - shotAt < 2500) { Thread.sleep(60); continue }
                shotFrame = null // game đã phản ứng (hoặc quá 2,5 s): đọc bàn như thường
            }
            if (readStart == 0L) { readStart = System.currentTimeMillis(); ocr.resetCycle(); reads = 0; notReady.clear() }
            // màn còn đang chuyển động (hoạt ảnh bắn/ghép): chờ, không tốn OCR. So chữ ký màu, gần như tức thì.
            // Màn có thể chuyển động mãi (bảng Level up có luồng sáng xoay): quá 1,5 s thì thôi chờ, đọc luôn để
            // nhận ra bảng che và bấm nút đã dạy.
            val frame = ocr.frameKey(bmp, cal)
            if (!ocr.sameFrame(lastFrame, frame)) {
                lastFrame = frame
                if (movingSince == 0L) movingSince = System.currentTimeMillis()
                val moving = System.currentTimeMillis() - movingSince
                if (moving < 700) { Thread.sleep(110); continue }
                if (moving > 4000) setStatus("Màn hình chuyển động liên tục ${moving / 1000}s: đang tìm nút đã dạy…")
            } else movingSince = 0L
            // khối nhỏ nhất game đang ra (sau vài nước): ô vừa đổi không thể nhỏ hơn
            val minPlausible = if (spawned.size >= 6) spawned.min() else 0L
            var rd = ocr.read(bmp, cal, minPlausible, predicted)
            reads++
            if (!rd.ready) {
                val why = when {
                    rd.popup -> "bảng che"
                    rd.unknown.isNotEmpty() -> "ô chưa đọc được"
                    rd.current <= 0 -> "chưa đọc được khối chờ"
                    else -> "cột có lỗ hổng"
                }
                notReady[why] = (notReady[why] ?: 0) + 1
                // chưa quyết được nước sau 3 s: nói rõ đang kẹt vì gì
                val waited = System.currentTimeMillis() - readStart
                if (waited > 3000 && reads % 3 == 0) setStatus("Chưa đi được ${waited / 1000}s: $why · đọc chữ ${ocr.cycleCalls} lần %.1fs".format(ocr.cycleMs / 1000.0) +
                    (if (ocr.cycleTimeouts > 0) ", ${ocr.cycleTimeouts} quá hạn" else "") + (ocr.lastError?.let { " · lỗi: $it" } ?: ""))
            }
            if (rd.unknown.isNotEmpty() && waits > 6) {
                // ô không đọc được kéo dài, hoặc có bảng che (LEVEL UP, 2X…): thử bấm nút đã dạy
                if (pressButton(bmp)) {
                    log.note("bấm nút đóng bảng", rd)
                    if (++buttonTaps > 5) { stopPlaying("Bấm nút 5 lần mà bảng không đóng"); return }
                    waits = 0; lastKey = null; continue
                }
                if (waits < 24) { waits++; Thread.sleep(250); continue } // chờ thêm: bảng có thể đang hiện dần
                // không đọc được bàn: bảng chưa dạy nút, màn thua, hoặc ô không đọc ra số
                log.note(if (rd.popup) "dừng: có bảng che" else "dừng: ô không đọc được", rd)
                stopPlaying(if (rd.popup) "Có bảng che bàn chơi: bấm Nút để dạy nút đóng" else "Có ô không đọc ra số (dấu ?)")
                main.post { showCheck(rd, cal, if (rd.popup) "Bot dừng vì có bảng che bàn chơi. Nếu bảng có nút đóng, bấm Nút để dạy." else "Bot dừng vì có ô không đọc ra số (dấu ?):") }
                return
            }
            if (!rd.ready) {
                if (waits > 6 && pressButton(bmp)) {
                    log.note("bấm nút đóng bảng", rd)
                    if (++buttonTaps > 5) { stopPlaying("Bấm nút 5 lần mà bảng không đóng"); return }
                    waits = 0; lastKey = null; continue
                }
                waits++
                if (rd.popup && waits % 6 == 0) {
                    val n = store.buttons.size
                    setStatus("Có bảng che (${rd.words.take(2).joinToString(" ")}): chưa khớp nút nào trong $n nút đã dạy" +
                        if (n == 0 || store.legacyButtons > 0) ". Bấm Nút để dạy nút đóng bảng này" else "")
                } else if (waits % 10 == 0) setStatus("Đang chờ bàn chơi đứng yên… (${waits / 4}s)")
                Thread.sleep(250)
                continue
            }
            waits = 0
            buttonTaps = 0
            predicted?.let { p ->
                // ô lệch dự đoán: quên số đã nhớ và đọc lại ngay một lần (số đọc sai không bị dùng lại mãi)
                val off = (0 until cal.cols).flatMap { c -> (0 until cal.rows).filter { r -> p.cells[c][r] != rd.grid[c][r] }.map { c to it } }
                if (off.isNotEmpty()) {
                    off.forEach { (c, r) -> ocr.forget(c, if (cal.stickTop) r else cal.rows - 1 - r) }
                    val again = ocr.read(bmp, cal, minPlausible, null)
                    if (again.ready) rd = again
                }
                log.check(moves, p, rd)
            }
            // khối mới game vừa ra là khối "tiếp" (hoặc khối đang chờ nếu game không cho xem trước)
            spawned.addLast(if (rd.next > 0) rd.next else rd.current)
            while (spawned.size > 60) spawned.removeFirst()
            val spawn = spawned.groupingBy { it }.eachCount().mapValues { it.value.toDouble() / spawned.size }
            val depth = if (spawned.size >= 12) 3 else 2
            val board = Board(cal.cols, cal.rows, Array(cal.cols) { rd.grid[it].copyOf() })
            val col = Bot.choose(board, rd.current, rd.next.takeIf { it > 0 }, depth, spawn)
            if (col < 0) {
                log.note("hết nước đi", rd)
                stopPlaying("Hết nước đi sau $moves nước")
                main.post { showCheck(rd, cal, "Bot thấy không cột nào bắn được. Số dưới đây là bot đọc được, so với màn hình:") }
                return
            }
            val tap = TapService.instance ?: run { stopPlaying("Dịch vụ trợ năng bị tắt"); return }
            before = board.copy(); shotValue = rd.current; shotCol = col
            predicted = board.copy().also { it.drop(col, rd.current) }
            moves++
            val ms = System.currentTimeMillis() - readStart
            val why = notReady.entries.joinToString(",") { "\"${it.key}\":${it.value}" }
            log.move(moves, rd, col, predicted, depth, spawn,
                "\"ms\":$ms,\"reads\":$reads,\"ocr\":${ocr.cycleCalls},\"ocrMs\":${ocr.cycleMs},\"ocrMaxMs\":${ocr.cycleMaxMs},\"timeouts\":${ocr.cycleTimeouts},\"notReady\":{$why}")
            shotFrame = frame; shotAt = System.currentTimeMillis(); readStart = 0L
            tap.tap(cal.columnX(col), cal.tapY())
            setStatus("Nước $moves: bắn ${label(rd.current)} vào cột ${col + 1}" + (if (rd.next > 0) " · tiếp ${label(rd.next)}" else "") +
                " · %.1fs (đọc bàn $reads lần, đọc chữ ${ocr.cycleCalls} lần %.1fs".format(ms / 1000.0, ocr.cycleMs / 1000.0) +
                (if (ocr.cycleTimeouts > 0) ", ${ocr.cycleTimeouts} quá hạn" else "") + ")")
            lastKey = null
            lastFrame = null
            movingSince = 0L
            Thread.sleep(store.tapDelayMs)
        }
    }

    /**
     * Tự học một màu mới khi chỉ có một màu lạ, nằm ở tối đa 2 chỗ (ô bàn / ô chờ bắn / ô kế tiếp). Nhiều màu lạ trải
     * rộng (bảng Level up, quảng cáo) thì không học. Thêm màu vào pal và trả giá trị đã học, hoặc null.
     */
    private fun tryAutoLearn(rd: Reading, cal: Calib, pal: Palette, predicted: Board?): Long? {
        val clusters = Vision.cluster(rd.unknown)
        val main = clusters.first()
        // mẫu lạ lẻ tẻ (dính chữ số) được bỏ qua nếu nhóm chính áp đảo
        if (clusters.drop(1).sumOf { it.second } * 2 > main.second) return null
        val spots = rd.unknown.filter { Palette.dist(it.rgb, main.first.rgb) < Palette.MATCH_DIST }.map {
            if (it.x in cal.left..cal.right && it.y in cal.top..cal.bottom)
                "${cal.columnAt(it.x)},${((it.y - cal.top) / cal.cellH).toInt()}" else "slot:${it.y.toInt() / 8}"
        }.toSet()
        if (spots.size > 2) return null
        // khối thật nằm liền dưới chồng khối của cột: mọi ô phía trần phía trên nó phải có khối
        for (sp in spots) {
            if (sp.startsWith("slot")) continue
            val (c, r) = sp.split(",").map { it.toInt() }
            val re = if (cal.stickTop) r else cal.rows - 1 - r
            if ((0 until re).any { rd.grid[c][it] <= 0 }) return null
        }
        val known = pal.entries.map { it.value }.filter { it > 0 }.toSet()
        val v = AutoLearn.guess(known, predicted) ?: return null
        pal.entries.add(Swatch(main.first.rgb, v))
        return v
    }

    /** Bàn không đọc được: nếu một nút đã dạy đang hiện (đúng màu, đúng chỗ) thì bấm nó và chờ bảng đóng. */
    private fun pressButton(bmp: Bitmap): Boolean {
        val b = store.buttons.firstOrNull { btn ->
            btn.points().withIndex().all { (i, p) -> Palette.dist(Vision.patch(bmp, p.first, p.second), btn.rgbs[i]) < 40 }
        } ?: return false
        val tap = TapService.instance ?: return false
        tap.tap(b.x, b.y)
        setStatus("Bấm nút đóng bảng…")
        Thread.sleep(1600)
        return true
    }

    // ---------- dạy nút đóng bảng ----------

    @SuppressLint("ClickableViewAccessibility", "SetTextI18n")
    private fun teachButton() {
        stopPlaying()
        closeCheck()
        panel?.visibility = View.INVISIBLE
        main.postDelayed({
            Thread {
                val bmp = grabFresh() // chụp trước khi hiện lớp chạm, để lấy đúng màu nút
                main.post {
                    if (bmp == null) { panel?.visibility = View.VISIBLE; setStatus("Chưa chụp được màn hình"); return@post }
                    val root = FrameLayout(this)
                    val text = TextView(this).apply {
                        setTextColor(Color.WHITE); textSize = 15f; setBackgroundColor(Color.argb(225, 33, 24, 44)); setPadding(dp(14), dp(10), dp(14), dp(10))
                        text = "Chạm vào GIỮA nút bot cần tự bấm khi bảng này hiện (nút Play xanh của Level up, nút ✕ của bảng mua 2X). " +
                            "Đừng dạy nút tốn kim cương.\nĐã dạy ${store.buttons.size} nút" +
                            (if (store.legacyButtons > 0) " (${store.legacyButtons} nút kiểu cũ bị bỏ qua: bấm Xoá hết nút rồi dạy lại)" else "") + "."
                    }
                    val bar = LinearLayout(this).apply {
                        setBackgroundColor(Color.argb(225, 33, 24, 44)); setPadding(dp(8), dp(4), dp(8), dp(4))
                        addView(button("Huỷ") { closeTeach(root) })
                        addView(button("Xoá hết nút") { store.buttons = emptyList(); setStatus("Đã xoá các nút"); closeTeach(root) })
                    }
                    val touch = View(this)
                    touch.setOnTouchListener { _, e ->
                        if (e.action == MotionEvent.ACTION_UP) {
                            val step = dp(12).toFloat()
                            val probe = ScreenButton(e.rawX, e.rawY, step, IntArray(9))
                            val rgbs = probe.points().map { (x, y) -> Vision.patch(bmp, x, y) }.toIntArray()
                            store.buttons = store.buttons + ScreenButton(e.rawX, e.rawY, step, rgbs)
                            closeTeach(root)
                            setStatus("Đã lưu nút (${store.buttons.size}). Tự bấm nút đó, rồi ▶")
                        }
                        true
                    }
                    root.addView(touch, FrameLayout.LayoutParams(-1, -1))
                    root.addView(text, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))
                    root.addView(bar, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
                    wm.addView(root, overlayParams(-1, -1).apply { flags = flags or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS })
                    calibView = root
                }
            }.start()
        }, 250)
    }

    private fun closeTeach(root: View) {
        runCatching { wm.removeView(root) }
        if (calibView === root) calibView = null
        panel?.visibility = View.VISIBLE
    }

    /** Viết số như X2 Blocks: dưới 10000 viết đủ, trên đó K/M/B/T = 1000 và cắt phần lẻ (131072 → 131K). */
    private fun label(v: Long): String = Numbers.label(v)

    // ---------- hiệu chỉnh ----------

    @SuppressLint("ClickableViewAccessibility", "SetTextI18n")
    private fun startCalibration() {
        stopPlaying()
        closeCheck()
        panel?.visibility = View.GONE
        val pts = ArrayList<Pair<Float, Float>>()
        var cols = store.calib?.cols ?: 5
        var rows = store.calib?.rows ?: 7
        var stickTop = store.calib?.stickTop ?: true
        val steps = arrayOf(
            "1/4  Chạm vào GÓC TRÊN-TRÁI của ô trên cùng bên trái trong bàn chơi",
            "2/4  Chạm vào GÓC DƯỚI-PHẢI của ô dưới cùng bên phải",
            "3/4  Chạm vào PHẦN MÀU (tránh chữ số) của khối đang chờ bắn",
            "4/4  Chạm vào phần màu của khối KẾ TIẾP (khối nhỏ xem trước)",
        )
        val root = FrameLayout(this)
        val loc = IntArray(2)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val text = TextView(this).apply {
            setTextColor(Color.WHITE); textSize = 16f; setBackgroundColor(Color.argb(220, 33, 24, 44)); setPadding(dp(14), dp(10), dp(14), dp(10))
        }
        val controls = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.argb(230, 33, 24, 44)); visibility = View.GONE }
        val drawing = object : View(this) {
            override fun onDraw(c: Canvas) {
                getLocationOnScreen(loc)
                val ox = loc[0].toFloat(); val oy = loc[1].toFloat()
                paint.style = Paint.Style.STROKE; paint.strokeWidth = dp(2).toFloat(); paint.color = Color.YELLOW
                if (pts.size >= 2) {
                    val (l, t) = pts[0]; val (r, b) = pts[1]
                    val cw = (r - l) / cols; val ch = (b - t) / rows
                    for (i in 0..cols) c.drawLine(l + i * cw - ox, t - oy, l + i * cw - ox, b - oy, paint)
                    for (j in 0..rows) c.drawLine(l - ox, t + j * ch - oy, r - ox, t + j * ch - oy, paint)
                    // điểm lấy mẫu màu trong mỗi ô
                    paint.style = Paint.Style.FILL; paint.color = Color.CYAN
                    for (i in 0 until cols) for (j in 0 until rows) for (f in arrayOf(0.22f to 0.22f, 0.78f to 0.22f, 0.22f to 0.78f, 0.78f to 0.78f))
                        c.drawCircle(l + (i + f.first) * cw - ox, t + (j + f.second) * ch - oy, dp(2).toFloat(), paint)
                }
                paint.style = Paint.Style.STROKE; paint.color = Color.MAGENTA; paint.strokeWidth = dp(3).toFloat()
                pts.forEachIndexed { i, (x, y) -> c.drawCircle(x - ox, y - oy, dp(if (i < 2) 6 else 10).toFloat(), paint) }
            }
        }
        fun refresh() {
            text.text = if (pts.size < 4) steps[pts.size] else
                "Lưới vàng phải khớp từng ô khối, chấm xanh nằm trên phần màu của khối. Chỉnh số cột/hàng nếu cần rồi bấm Lưu."
            controls.visibility = if (pts.size >= 4) View.VISIBLE else View.GONE
            drawing.invalidate()
        }
        drawing.setOnTouchListener { _, e ->
            if (e.action == MotionEvent.ACTION_UP && pts.size < 4) { pts.add(e.rawX to e.rawY); refresh() }
            true
        }
        val info = TextView(this).apply { setTextColor(Color.WHITE); textSize = 14f; setPadding(dp(12), dp(6), dp(12), 0) }
        fun updateInfo() { info.text = "Cột: $cols   Hàng: $rows   Khối dính: ${if (stickTop) "trần (bắn từ dưới lên)" else "đáy"}"; drawing.invalidate() }
        updateInfo()
        val r1 = LinearLayout(this).apply {
            addView(button("Cột −") { if (cols > 3) cols--; updateInfo() })
            addView(button("Cột +") { if (cols < 9) cols++; updateInfo() })
            addView(button("Hàng −") { if (rows > 4) rows--; updateInfo() })
            addView(button("Hàng +") { if (rows < 12) rows++; updateInfo() })
        }
        val r2 = LinearLayout(this).apply {
            addView(button("Đổi chiều dính") { stickTop = !stickTop; updateInfo() })
            addView(button("Làm lại") { pts.clear(); refresh() })
            addView(button("Huỷ") { closeCalibration() })
            addView(button("Lưu") {
                val (l, t) = pts[0]; val (r, b) = pts[1]
                store.calib = Calib(minOf(l, r), minOf(t, b), maxOf(l, r), maxOf(t, b), cols, rows, pts[2].first, pts[2].second, pts[3].first, pts[3].second, stickTop)
                closeCalibration()
                setStatus(if (store.palette.entries.isEmpty()) "Đã lưu. Giờ bấm Màu để dạy màu khối" else "Đã lưu hiệu chỉnh. Bấm ▶ để chơi")
            })
        }
        controls.addView(info); controls.addView(r1); controls.addView(r2)
        root.addView(drawing, FrameLayout.LayoutParams(-1, -1))
        root.addView(text, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))
        root.addView(controls, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        refresh()
        val params = overlayParams(-1, -1).apply { flags = flags or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS }
        wm.addView(root, params)
        calibView = root
    }

    private fun closeCalibration() {
        calibView?.let { runCatching { wm.removeView(it) } }
        calibView = null
        panel?.visibility = View.VISIBLE
    }

    // ---------- dạy màu ----------

    /** Kiểm: chụp, đọc bàn bằng chữ số rồi vẽ kết quả lên từng ô. */
    private fun inspect() {
        stopPlaying()
        val cal = store.calib ?: return run { setStatus("Bấm Chỉnh trước") }
        closeCheck()
        panel?.visibility = View.INVISIBLE
        main.postDelayed({
            Thread {
                if (!ocr.ready) { setStatus("Đang nạp bộ đọc chữ…"); runCatching { ocr.warmUp() } }
                val bmp = grabFresh()
                val rd = bmp?.let { runCatching { ocr.read(it, cal) }.onFailure { e -> setStatus("Lỗi khi đọc bàn: ${e.javaClass.simpleName}: ${e.message?.take(80)}") }.getOrNull() }
                main.post {
                    panel?.visibility = View.VISIBLE
                    if (rd == null) { setStatus("Chưa chụp được màn hình"); return@post }
                    setStatus(if (rd.ready) "Đọc được hết bàn. Bấm ▶" else if (rd.popup) "Có bảng che bàn chơi" else "Còn ô chưa đọc được (?)")
                    showCheck(rd, cal, "Bot đọc bàn như sau (đọc chữ số). Ô trống ghi \"trống\", khối phải đúng số:")
                }
            }.start()
        }, 250)
    }

    private fun learn() {
        stopPlaying()
        val cal = store.calib ?: return run { setStatus("Bấm Chỉnh trước") }
        closeCheck()
        panel?.visibility = View.INVISIBLE // không để lớp phủ lọt vào ảnh chụp
        main.postDelayed({
            Thread {
                val bmp = grabFresh()
                main.post {
                    panel?.visibility = View.VISIBLE
                    if (bmp == null) { setStatus("Chưa chụp được màn hình"); return@post }
                    val pal = store.palette
                    val rd = Vision.read(bmp, cal, pal)
                    val todo = Vision.cluster(rd.unknown)
                    if (todo.isEmpty()) {
                        setStatus(if (rd.ready) "Đọc được hết bàn (${pal.entries.size} màu). Kiểm số trên bàn rồi bấm ▶" else "Không có màu lạ, nhưng bàn chưa đọc đủ: thử lại khi bàn đứng yên")
                        showCheck(rd, cal, "Bot đọc bàn như sau. Ô trống phải là \"trống\", khối phải đúng số:")
                    } else askColor(bmp, cal, pal, todo, 0)
                }
            }.start()
        }, 250)
    }

    @SuppressLint("SetTextI18n")
    private fun askColor(bmp: Bitmap, cal: Calib, pal: Palette, todo: List<Pair<Unknown, Int>>, i: Int) {
        dialog?.let { runCatching { wm.removeView(it) } }; dialog = null
        if (i >= todo.size) {
            store.palette = pal
            setStatus("Đã học ${pal.entries.size} màu")
            showCheck(Vision.read(bmp, cal, pal), cal, "Đã học xong. Bot đọc bàn như sau, so với màn hình:")
            return
        }
        val u = todo[i].first
        val count = todo[i].second
        // cắt vùng quanh điểm lạ, đánh dấu điểm lấy mẫu
        val half = (maxOf(cal.cellW, cal.cellH) * 0.9f).toInt().coerceAtLeast(dp(30))
        val x0 = (u.x.toInt() - half).coerceIn(0, bmp.width - 1)
        val y0 = (u.y.toInt() - half).coerceIn(0, bmp.height - 1)
        val crop = Bitmap.createBitmap(bmp, x0, y0, minOf(2 * half, bmp.width - x0), minOf(2 * half, bmp.height - y0)).copy(Bitmap.Config.ARGB_8888, true)
        Canvas(crop).drawCircle(u.x - x0, u.y - y0, dp(6).toFloat(), Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = dp(2).toFloat(); color = Color.MAGENTA })

        val input = EditText(this).apply {
            hint = "Số trên khối, vd 64 hoặc 2048"
            inputType = InputType.TYPE_CLASS_NUMBER
            setTextColor(Color.WHITE); setHintTextColor(Color.LTGRAY)
        }
        val err = TextView(this).apply { setTextColor(Color.rgb(255, 140, 140)) }
        fun save(v: Long) { pal.entries.add(Swatch(u.rgb, v)); askColor(bmp, cal, pal, todo, i + 1) }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(10))
            background = GradientDrawable().apply { setColor(Color.rgb(33, 24, 44)); cornerRadius = dp(16).toFloat() }
            addView(TextView(context).apply { text = "Màu lạ ${i + 1}/${todo.size}: đây là khối số mấy?"; setTextColor(Color.WHITE); textSize = 17f })
            addView(LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(ImageView(context).apply { setImageBitmap(crop) }, LinearLayout.LayoutParams(dp(120), dp(120)))
                addView(View(context).apply { setBackgroundColor(u.rgb) }, LinearLayout.LayoutParams(dp(48), dp(48)).apply { leftMargin = dp(12) })
            })
            addView(TextView(context).apply {
                text = (if (count >= 8) "Màu này có ở $count điểm trên bàn, thường là NỀN Ô TRỐNG.\n" else "") +
                    "Vòng hồng là chỗ lấy màu. Nếu vòng nằm trên nền (không trên khối) thì bấm \"Ô trống\"."
                setTextColor(if (count >= 8) Color.rgb(255, 228, 92) else Color.LTGRAY); textSize = 14f
            })
            addView(input); addView(err)
            addView(LinearLayout(context).apply {
                addView(button("Lưu") {
                    val v = input.text.toString().toLongOrNull()
                    if (v == null || !isPowerOfTwo(v) || v < 2) err.text = "Nhập lũy thừa của 2 (2, 4, 8, …)" else save(v)
                })
                addView(button("Ô trống") { save(0) })
                addView(button("Bỏ qua") { askColor(bmp, cal, pal, todo, i + 1) })
                addView(button("Xong") { askColor(bmp, cal, pal, todo, todo.size) })
            })
        }
        val params = overlayParams(-1, -2, focusable = true).apply { gravity = Gravity.CENTER; x = 0; y = 0; horizontalMargin = 0.04f }
        params.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE
        wm.addView(box, params)
        dialog = box
        input.requestFocus()
    }

    // ---------- kiểm tra: vẽ lên từng ô số bot đọc được ----------

    private fun panelCovers(cal: Calib): Boolean {
        val p = panel ?: return false
        if (p.visibility != View.VISIBLE || p.width == 0) return false
        val loc = IntArray(2)
        p.getLocationOnScreen(loc)
        val r = RectF(loc[0].toFloat(), loc[1].toFloat(), (loc[0] + p.width).toFloat(), (loc[1] + p.height).toFloat())
        return RectF.intersects(r, RectF(cal.left, cal.top, cal.right, cal.bottom)) ||
            r.contains(cal.currentX, cal.currentY) || r.contains(cal.nextX, cal.nextY)
    }

    private fun closeCheck() {
        checkViews.forEach { runCatching { wm.removeView(it) } }
        checkViews.clear()
    }

    @SuppressLint("SetTextI18n")
    private fun showCheck(rd: Reading, cal: Calib, title: String) {
        closeCheck()
        val loc = IntArray(2)
        val box = Paint(Paint.ANTI_ALIAS_FLAG)
        val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; isFakeBoldText = true }
        fun tag(c: Canvas, x: Float, y: Float, s: String, color: Int) {
            txt.textSize = minOf(cal.cellW, cal.cellH) * 0.26f
            val w = txt.measureText(s) / 2 + dp(6)
            val h = txt.textSize * 0.75f + dp(4)
            box.color = Color.argb(215, 0, 0, 0)
            c.drawRoundRect(x - w, y - h, x + w, y + h, dp(6).toFloat(), dp(6).toFloat(), box)
            txt.color = color
            c.drawText(s, x, y + txt.textSize * 0.35f, txt)
        }
        val drawing = object : View(this) {
            override fun onDraw(c: Canvas) {
                getLocationOnScreen(loc)
                val ox = loc[0].toFloat(); val oy = loc[1].toFloat()
                for (col in 0 until cal.cols) for (r in 0 until cal.rows) {
                    val v = rd.grid[col][if (cal.stickTop) r else cal.rows - 1 - r]
                    val (s, color) = when {
                        v < 0 -> "?" to Color.rgb(255, 110, 110)
                        v == 0L -> "trống" to Color.rgb(150, 160, 180)
                        else -> label(v) to Color.rgb(255, 228, 92)
                    }
                    tag(c, cal.columnX(col) - ox, cal.top + (r + 0.5f) * cal.cellH - oy, s, color)
                }
                tag(c, cal.currentX - ox, cal.currentY - oy, "đang: " + (if (rd.current > 0) label(rd.current) else "?"), Color.rgb(120, 230, 140))
                tag(c, cal.nextX - ox, cal.nextY - oy + cal.cellH * 0.45f, "tiếp: " + (if (rd.next > 0) label(rd.next) else "—"), Color.rgb(120, 230, 140))
            }
        }
        val dp0 = overlayParams(-1, -1).apply { flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS }
        wm.addView(drawing, dp0)
        checkViews.add(drawing)

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(10), dp(14), dp(8))
            background = GradientDrawable().apply { setColor(Color.argb(240, 33, 24, 44)); cornerRadius = dp(14).toFloat() }
            addView(TextView(context).apply { text = title; setTextColor(Color.WHITE); textSize = 14f })
            addView(TextView(context).apply { text = ocr.stats(); setTextColor(Color.LTGRAY); textSize = 11f })
            if (rd.words.isNotEmpty()) addView(TextView(context).apply {
                text = "Chữ thấy trên bàn: " + rd.words.joinToString(" · ") { "\"$it\"" }
                setTextColor(Color.rgb(255, 228, 92)); textSize = 12f
            })
            addView(LinearLayout(context).apply {
                addView(button("Đóng") { closeCheck() })
                addView(button("Đọc lại") { closeCheck(); inspect() })
            })
        }
        val bp = overlayParams(-1, -2).apply { gravity = Gravity.BOTTOM; horizontalMargin = 0.03f; y = dp(8) }
        wm.addView(bar, bp)
        checkViews.add(bar)
    }

    companion object {
        const val ACTION_STOP = "stop"
        const val EXTRA_CODE = "code"
        const val EXTRA_DATA = "data"

        fun start(ctx: Context, code: Int, data: Intent) {
            val i = Intent(ctx, OverlayService::class.java).putExtra(EXTRA_CODE, code).putExtra(EXTRA_DATA, data)
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i)
        }
    }
}
