package vn.gapdoi.auto

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.roundToInt

/**
 * Luật bắn-ghép, chép từ games/x2/ports/web/x2.mjs (đã được đối chiếu: bản Python chạy giống hệt bản JS, và bot
 * Kotlin được test so với lựa chọn của bot JS trong EngineTest). cells[c][r] = giá trị (0 = trống), r = 0 sát trần.
 * Chỉ mô phỏng phần bot cần: đặt khối, ghép (k khối bằng nhau kề bên → ×2^k), trọng lực, phản ứng dây chuyền.
 */
class Board(val cols: Int, val rows: Int, val cells: Array<LongArray>) {
    var score = 0L

    fun copy() = Board(cols, rows, Array(cols) { cells[it].copyOf() }).also { it.score = score }

    fun height(c: Int): Int {
        var h = 0
        while (h < rows && cells[c][h] != 0L) h++
        return h
    }

    fun canDrop(c: Int, v: Long): Boolean = height(c) < rows || cells[c][rows - 1] == v

    /** Bắn v vào cột c. Trả false nếu không được. */
    fun drop(c: Int, v: Long): Boolean {
        if (!canDrop(c, v)) return false
        val h = height(c)
        val active: List<Pair<Int, Int>>
        if (h < rows) {
            cells[c][h] = v
            active = listOf(c to h)
        } else {
            cells[c][rows - 1] *= 2
            score += cells[c][rows - 1]
            active = listOf(c to rows - 1)
        }
        resolve(active)
        return true
    }

    private val neighbours = arrayOf(intArrayOf(0, -1), intArrayOf(-1, 0), intArrayOf(1, 0), intArrayOf(0, 1))

    private fun resolve(start: List<Pair<Int, Int>>) {
        var active = start
        while (active.isNotEmpty()) {
            val merged = ArrayList<Pair<Int, Int>>()
            for ((c, r) in active) {
                var v = cells[c][r]
                if (v == 0L) continue
                var k = 0
                for (d in neighbours) {
                    val cc = c + d[0]
                    val rr = r + d[1]
                    if (cc in 0 until cols && rr in 0 until rows && cells[cc][rr] == v) {
                        cells[cc][rr] = 0
                        k++
                    }
                }
                if (k == 0) continue
                v = v shl k
                cells[c][r] = v
                score += v
                merged.add(c to r)
            }
            if (merged.isEmpty()) break
            val where = HashMap<Pair<Int, Int>, Pair<Int, Int>>()
            val moved = settle(where)
            val ids = LinkedHashSet<Pair<Int, Int>>()
            for (p in merged) where[p]?.let { ids.add(it) }
            ids.addAll(moved)
            active = ids.sortedWith(compareBy({ it.second }, { it.first }))
        }
    }

    /** Trọng lực về phía trần. Trả vị trí mới của các khối đã di chuyển; where: vị trí cũ → mới. */
    private fun settle(where: MutableMap<Pair<Int, Int>, Pair<Int, Int>>): List<Pair<Int, Int>> {
        val moved = ArrayList<Pair<Int, Int>>()
        for (c in 0 until cols) {
            val col = LongArray(rows)
            var n = 0
            for (r in 0 until rows) {
                val v = cells[c][r]
                if (v == 0L) continue
                col[n] = v
                where[c to r] = c to n
                if (n != r) moved.add(c to n)
                n++
            }
            cells[c] = col
        }
        return moved
    }
}

object Bot {
    // Lũy thừa của 2: lấy số mũ chính xác (Math.log2 của JS cũng chính xác ở đây); giá trị khác thì dùng log.
    private fun log2(v: Long): Double = if (isPowerOfTwo(v)) (63 - java.lang.Long.numberOfLeadingZeros(v)).toDouble() else ln(v.toDouble()) / ln(2.0)

    fun evaluate(b: Board): Double {
        var v = 0.0
        var empty = 0
        for (c in 0 until b.cols) {
            var h = 0
            for (r in 0 until b.rows) {
                val x = b.cells[c][r]
                if (x == 0L) { empty++; continue }
                h = r + 1
                val e = log2(x)
                val below = if (r + 1 < b.rows) b.cells[c][r + 1] else 0L
                if (below != 0L) {
                    val d = e - log2(below)
                    v += if (d >= 0) -d * 1.5 else d * 6
                }
                val right = if (c + 1 < b.cols) b.cells[c + 1][r] else 0L
                if (right != 0L) v -= abs(e - log2(right)) * 0.8
            }
            v -= if (h >= b.rows - 1) 40.0 * (h - b.rows + 2) else 0.0
            v -= h * h * 0.6
        }
        return v + empty * 12
    }

    /**
     * values: các khối đã biết theo thứ tự. Hết khối đã biết mà còn depth thì lấy trung bình có trọng số trên spawn
     * (tần suất các giá trị khối game vừa ra), như bot depth 3 của bản web.
     */
    private fun search(b: Board, values: List<Long>, depth: Int, spawn: Map<Long, Double>): Pair<Double, Int> {
        var bestVal = Double.NEGATIVE_INFINITY
        var bestCol = -1
        for (c in 0 until b.cols) {
            val h = b.copy()
            if (!h.canDrop(c, values[0])) continue
            val before = h.score
            h.drop(c, values[0])
            val gain = (h.score - before).toDouble()
            val v = when {
                depth <= 1 -> gain + evaluate(h)
                values.size > 1 -> gain + search(h, values.drop(1), depth - 1, spawn).first
                spawn.isEmpty() -> gain + evaluate(h)
                else -> {
                    var sum = 0.0
                    var w = 0.0
                    for ((value, p) in spawn) { sum += p * search(h, listOf(value), depth - 1, spawn).first; w += p }
                    gain + sum / w
                }
            }
            if (v > bestVal) { bestVal = v; bestCol = c }
        }
        return (if (bestCol < 0) -1e9 else bestVal) to bestCol
    }

    /** Cột nên bắn cho khối hiện tại, biết trước khối kế tiếp. -1 nếu không cột nào nhận. */
    fun choose(b: Board, current: Long, next: Long?): Int = choose(b, current, next, 2, emptyMap())

    /** depth 3: nhìn thêm một khối chưa biết, giá trị theo phân bố spawn (giá trị → trọng số). */
    fun choose(b: Board, current: Long, next: Long?, depth: Int, spawn: Map<Long, Double>): Int {
        val known = if (next != null && next > 0) listOf(current, next) else listOf(current)
        return search(b, known, depth, spawn).second
    }
}

fun isPowerOfTwo(v: Long) = v > 0 && (v and (v - 1)) == 0L
fun exponent(v: Long) = (ln(v.toDouble()) / ln(2.0)).roundToInt()
