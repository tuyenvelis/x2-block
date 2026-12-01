package vn.gapdoi.auto

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Lưu hiệu chỉnh và bảng màu trong SharedPreferences (JSON). */
class Store(ctx: Context) {
    private val prefs = ctx.getSharedPreferences("auto", Context.MODE_PRIVATE)

    var calib: Calib?
        get() = prefs.getString("calib", null)?.let {
            val o = JSONObject(it)
            Calib(
                o.getDouble("left").toFloat(), o.getDouble("top").toFloat(), o.getDouble("right").toFloat(), o.getDouble("bottom").toFloat(),
                o.getInt("cols"), o.getInt("rows"),
                o.getDouble("currentX").toFloat(), o.getDouble("currentY").toFloat(),
                o.getDouble("nextX").toFloat(), o.getDouble("nextY").toFloat(),
                o.optBoolean("stickTop", true),
            )
        }
        set(c) {
            if (c == null) { prefs.edit().remove("calib").apply(); return }
            val o = JSONObject()
                .put("left", c.left.toDouble()).put("top", c.top.toDouble()).put("right", c.right.toDouble()).put("bottom", c.bottom.toDouble())
                .put("cols", c.cols).put("rows", c.rows)
                .put("currentX", c.currentX.toDouble()).put("currentY", c.currentY.toDouble())
                .put("nextX", c.nextX.toDouble()).put("nextY", c.nextY.toDouble())
                .put("stickTop", c.stickTop)
            prefs.edit().putString("calib", o.toString()).apply()
        }

    var palette: Palette
        get() {
            val a = JSONArray(prefs.getString("palette", "[]"))
            return Palette(MutableList(a.length()) { val o = a.getJSONObject(it); Swatch(o.getInt("rgb"), o.getLong("value")) })
        }
        set(p) {
            val a = JSONArray()
            p.entries.forEach { a.put(JSONObject().put("rgb", it.rgb).put("value", it.value)) }
            prefs.edit().putString("palette", a.toString()).apply()
        }

    /**
     * Nút đóng bảng (Level up, mở khối mới…): bot bấm khi bàn không đọc được mà cả lưới 3x3 điểm quanh nút khớp màu
     * đã lưu ("dấu vân tay"). Nút lưu kiểu cũ (một điểm) bị bỏ qua: một điểm màu dễ trùng nút tốn kim cương.
     */
    var buttons: List<ScreenButton>
        get() {
            val a = JSONArray(prefs.getString("buttons", "[]"))
            return (0 until a.length()).mapNotNull { i ->
                val o = a.getJSONObject(i)
                val arr = o.optJSONArray("rgbs") ?: return@mapNotNull null
                ScreenButton(o.getDouble("x").toFloat(), o.getDouble("y").toFloat(), o.getDouble("step").toFloat(), IntArray(arr.length()) { arr.getInt(it) })
            }
        }
        set(v) {
            val a = JSONArray()
            v.forEach { b ->
                a.put(JSONObject().put("x", b.x.toDouble()).put("y", b.y.toDouble()).put("step", b.step.toDouble())
                    .put("rgbs", JSONArray().apply { b.rgbs.forEach { put(it) } }))
            }
            prefs.edit().putString("buttons", a.toString()).apply()
        }

    /** Số nút lưu kiểu cũ (một điểm) đang bị bỏ qua. */
    val legacyButtons: Int
        get() {
            val a = JSONArray(prefs.getString("buttons", "[]"))
            return (0 until a.length()).count { !a.getJSONObject(it).has("rgbs") }
        }

    var tapDelayMs: Long
        get() = prefs.getLong("tapDelay", 700)
        set(v) = prefs.edit().putLong("tapDelay", v).apply()
}

/** Nút trên màn hình: tâm (x, y) và màu của lưới 3x3 điểm cách nhau step pixel, hàng trên trước. */
class ScreenButton(val x: Float, val y: Float, val step: Float, val rgbs: IntArray) {
    fun points() = (-1..1).flatMap { dy -> (-1..1).map { dx -> (x + dx * step) to (y + dy * step) } }
}
