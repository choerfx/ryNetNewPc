package dev.yzewe.rynet.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.math.abs
import kotlin.math.sqrt

internal class DotGrid {
    private var key: List<Any>? = null
    var count = 0
        private set
    var pitch = 0f
        private set
    var xs = FloatArray(0)
        private set
    var ys = FloatArray(0)
        private set
    var radius = FloatArray(0)
        private set
    var alpha = FloatArray(0)
        private set
    var red = FloatArray(0)
        private set
    var green = FloatArray(0)
        private set
    var blue = FloatArray(0)
        private set
    var seed = FloatArray(0)
        private set

    fun build(
        width: Float,
        height: Float,
        density: Float,
        base: Color,
        dark: Boolean,
        sourceSize: IntSize,
        destinationOffset: IntOffset,
        destinationSize: IntSize,
        version: Any,
        colorAt: (x: Int, y: Int) -> Color,
    ) {
        val k = listOf(width, height, density, base, dark, version)
        if (k == key) return
        key = k
        if (sourceSize.width <= 0 || sourceSize.height <= 0 || destinationSize.width <= 0 || destinationSize.height <= 0) {
            count = 0
            return
        }
        pitch = 5.2f * density
        val columns = (width / pitch).toInt()
        val rows = (height / pitch).toInt()
        val start = (width - (columns - 1) * pitch) / 2f
        val n = columns * rows
        val samples = arrayOfNulls<Color>(n)
        val diffs = FloatArray(n)
        var top = 0f
        for (row in 0 until rows) {
            val y = (row + 0.5f) * pitch
            val sy = ((y - destinationOffset.y) * sourceSize.height / destinationSize.height).toInt().coerceIn(0, sourceSize.height - 1)
            for (column in 0 until columns) {
                val x = start + column * pitch
                val sx = ((x - destinationOffset.x) * sourceSize.width / destinationSize.width).toInt().coerceIn(0, sourceSize.width - 1)
                val s = colorAt(sx, sy)
                val i = row * columns + column
                samples[i] = s
                diffs[i] = maxOf(abs(s.red - base.red), abs(s.green - base.green), abs(s.blue - base.blue))
                if (diffs[i] > top) top = diffs[i]
            }
        }
        top = top.coerceAtLeast(0.02f)
        val gain = (if (dark) 0.62f else 0.72f) / top
        val nx = FloatArray(n)
        val ny = FloatArray(n)
        val nr = FloatArray(n)
        val na = FloatArray(n)
        val cr = FloatArray(n)
        val cg = FloatArray(n)
        val cb = FloatArray(n)
        val js = FloatArray(n)
        for (row in 0 until rows) {
            for (column in 0 until columns) {
                val i = row * columns + column
                val s = samples[i]!!
                val strength = ((diffs[i] / top - 0.12f) / 0.78f).coerceIn(0f, 1f)
                nx[i] = start + column * pitch
                ny[i] = (row + 0.5f) * pitch
                nr[i] = if (strength > 0.04f) pitch * (0.1f + 0.36f * strength) else 0f
                na[i] = if (strength > 0.04f) 0.3f + 0.6f * strength else 0f
                cr[i] = (base.red + (s.red - base.red) * gain).coerceIn(0f, 1f)
                cg[i] = (base.green + (s.green - base.green) * gain).coerceIn(0f, 1f)
                cb[i] = (base.blue + (s.blue - base.blue) * gain).coerceIn(0f, 1f)
                js[i] = jitter(i)
            }
        }
        if (count > 0) (old ?: DotGrid().also { old = it }).adopt(this)
        xs = nx
        ys = ny
        radius = nr
        alpha = na
        red = cr
        green = cg
        blue = cb
        seed = js
        count = n
        distFrom = Offset.Unspecified
    }

    var old: DotGrid? = null
        private set

    private fun adopt(o: DotGrid) {
        count = o.count
        pitch = o.pitch
        xs = o.xs
        ys = o.ys
        radius = o.radius
        alpha = o.alpha
        red = o.red
        green = o.green
        blue = o.blue
        seed = o.seed
        distFrom = Offset.Unspecified
    }

    private var distFrom = Offset.Unspecified
    private var dist = FloatArray(0)
    var near = 0f
        private set
    var far = 1f
        private set

    fun distances(from: Offset): FloatArray {
        if (from == distFrom && dist.size == count) return dist
        distFrom = from
        val out = FloatArray(count)
        var lo = Float.MAX_VALUE
        var hi = 0f
        for (i in 0 until count) {
            val dx = xs[i] - from.x
            val dy = ys[i] - from.y
            val d = sqrt(dx * dx + dy * dy)
            out[i] = d
            if (radius[i] > 0f) {
                if (d < lo) lo = d
                if (d > hi) hi = d
            }
        }
        dist = out
        near = if (lo == Float.MAX_VALUE) 0f else lo
        far = maxOf(hi, near + 1f)
        return out
    }
}

private interface DotSink {
    fun add(x: Float, y: Float, r: Float, color: Int)
}

private class CircleSink(var canvas: android.graphics.Canvas?) : DotSink {
    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    override fun add(x: Float, y: Float, r: Float, color: Int) {
        paint.color = color
        canvas?.drawCircle(x, y, r, paint)
    }
}

private class VertexSink : DotSink {
    private var xy = FloatArray(0)
    private var uv = FloatArray(0)
    private var colors = IntArray(0)
    private var size = 0
    private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG or android.graphics.Paint.FILTER_BITMAP_FLAG).apply {
        shader = android.graphics.BitmapShader(sprite, android.graphics.Shader.TileMode.CLAMP, android.graphics.Shader.TileMode.CLAMP)
    }

    fun begin(capacity: Int) {
        if (xy.size < capacity * 8) {
            xy = FloatArray(capacity * 8)
            colors = IntArray(capacity * 8)
            uv = FloatArray(capacity * 8)
            val s = SPRITE.toFloat()
            for (i in 0 until capacity) {
                val o = i * 8
                uv[o + 2] = s
                uv[o + 4] = s
                uv[o + 5] = s
                uv[o + 7] = s
            }
        }
        size = 0
    }

    override fun add(x: Float, y: Float, r: Float, color: Int) {
        val o = size * 8
        val a = xy
        a[o] = x - r
        a[o + 1] = y - r
        a[o + 2] = x + r
        a[o + 3] = y - r
        a[o + 4] = x + r
        a[o + 5] = y + r
        a[o + 6] = x - r
        a[o + 7] = y + r
        val c = size * 4
        colors[c] = color
        colors[c + 1] = color
        colors[c + 2] = color
        colors[c + 3] = color
        size++
    }

    fun flush(canvas: android.graphics.Canvas) {
        var start = 0
        while (start < size) {
            val m = minOf(size - start, CHUNK)
            canvas.drawVertices(android.graphics.Canvas.VertexMode.TRIANGLES, m * 8, xy, start * 8, uv, start * 8, colors, start * 4, quads, 0, m * 6, paint)
            start += m
        }
        size = 0
    }

    companion object {
        const val SPRITE = 64
        const val CHUNK = 8000
        val sprite: android.graphics.Bitmap by lazy {
            android.graphics.Bitmap.createBitmap(SPRITE, SPRITE, android.graphics.Bitmap.Config.ARGB_8888).also {
                android.graphics.Canvas(it).drawCircle(SPRITE / 2f, SPRITE / 2f, SPRITE / 2f - 1f, android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.WHITE })
            }
        }
        val quads: ShortArray by lazy {
            ShortArray(CHUNK * 6).also {
                for (q in 0 until CHUNK) {
                    val v = q * 4
                    val o = q * 6
                    it[o] = v.toShort()
                    it[o + 1] = (v + 1).toShort()
                    it[o + 2] = (v + 2).toShort()
                    it[o + 3] = v.toShort()
                    it[o + 4] = (v + 2).toShort()
                    it[o + 5] = (v + 3).toShort()
                }
            }
        }
    }
}

private val batched = android.os.Build.VERSION.SDK_INT >= 29
private val vertexSink by lazy { VertexSink() }
private val circleSink = CircleSink(null)

internal fun DotGrid.warm(from: Offset, core: Float, density: Float) {
    val sink = VertexSink()
    val canvas = android.graphics.Canvas(android.graphics.Bitmap.createBitmap(1, 1, android.graphics.Bitmap.Config.ARGB_8888))
    var t = 0.05f
    while (t < 1.1f) {
        sink.begin(count)
        dotFrame(this, sink, from, t.coerceAtMost(1f), Color.Black, core, density, 1f)
        sink.flush(canvas)
        t += 0.15f
    }
}

private fun argb(a: Float, r: Float, g: Float, b: Float): Int =
    ((a.coerceIn(0f, 1f) * 255f + 0.5f).toInt() shl 24) or
        ((r.coerceIn(0f, 1f) * 255f + 0.5f).toInt() shl 16) or
        ((g.coerceIn(0f, 1f) * 255f + 0.5f).toInt() shl 8) or
        (b.coerceIn(0f, 1f) * 255f + 0.5f).toInt()

internal fun DrawScope.drawBackgroundDots(
    grid: DotGrid,
    from: Offset,
    reveal: Float,
    background: Color,
    core: Float = 0f,
    blend: Float = 1f,
    wave: Float = 0f,
) {
    val canvas = drawContext.canvas.nativeCanvas
    val old = grid.old
    val mixing = blend < 1f && old != null && old.count > 0
    val sink: DotSink = if (batched) vertexSink.also { it.begin(grid.count + (if (mixing) old!!.count else 0)) } else circleSink.also { it.canvas = canvas }
    if (mixing) dotFrame(old!!, sink, from, reveal, background, core, density, 1f - blend, wave)
    if (grid.count > 0) dotFrame(grid, sink, from, reveal, background, core, density, if (mixing) blend else 1f, wave)
    if (batched) vertexSink.flush(canvas) else circleSink.canvas = null
}

private fun dotFrame(
    grid: DotGrid,
    sink: DotSink,
    from: Offset,
    reveal: Float,
    background: Color,
    core: Float,
    density: Float,
    fade: Float,
    wave: Float = 0f,
) {
    val pitch = grid.pitch
    val xs = grid.xs
    val ys = grid.ys
    val rs = grid.radius
    val alphas = grid.alpha
    val cr = grid.red
    val cg = grid.green
    val cb = grid.blue
    val seed = grid.seed
    val dist = grid.distances(from)
    if (reveal >= 1f && wave > 0f && wave < 1f) {
        val width = 56f * density
        val front = wave * (grid.far + 3f * width)
        val amp = 1f - 0.6f * wave
        val lift = 2f * density
        val br = background.red
        val bgn = background.green
        val bb = background.blue
        for (i in 0 until grid.count) {
            if (rs[i] <= 0f) continue
            val d = dist[i]
            val t = (d - front) / width
            if (t < -3f || t > 3f) {
                sink.add(xs[i], ys[i], rs[i], argb(alphas[i] * fade, cr[i], cg[i], cb[i]))
                continue
            }
            val g = amp * kotlin.math.exp(-t * t)
            val k = if (d > 0f) g * lift / d else 0f
            sink.add(
                xs[i] + (xs[i] - from.x) * k,
                ys[i] + (ys[i] - from.y) * k,
                minOf(rs[i] * (1f + 0.4f * g), pitch * 0.5f),
                argb(
                    (alphas[i] + 0.18f * g) * fade,
                    cr[i] + (cr[i] - br) * 0.35f * g,
                    cg[i] + (cg[i] - bgn) * 0.35f * g,
                    cb[i] + (cb[i] - bb) * 0.35f * g
                )
            )
        }
        return
    }
    if (reveal >= 1f) {
        for (i in 0 until grid.count) {
            if (rs[i] <= 0f) continue
            sink.add(xs[i], ys[i], rs[i], argb(alphas[i] * fade, cr[i], cg[i], cb[i]))
        }
        return
    }
    if (reveal <= 0f) return
    val near = grid.near
    val span = (grid.far - near).coerceAtLeast(1f)
    val lift = 10f * density
    val br = background.red
    val bgn = background.green
    val bb = background.blue
    for (i in 0 until grid.count) {
        if (rs[i] <= 0f) continue
        val d = dist[i]
        val n = ((d - near) / span).coerceIn(0f, 1f)
        val p = ((reveal - seed[i] * 0.18f) / (0.32f + 0.5f * n)).coerceIn(0f, 1f)
        if (p <= 0f) continue
        val q = p - 1f
        val pop = 1f + 3.4f * q * q * q + 2.4f * q * q
        val settle = 1f - (1f - p) * (1f - p) * (1f - p)
        val shine = (1f - p) * (1f - p) * 0.95f
        val r = minOf(rs[i] * pop * (1f + 0.35f * shine), pitch * 0.5f)
        if (r < 0.4f) continue
        val start = if (core > 0f) minOf(core * 0.85f, d) else maxOf(d - lift, 0f)
        val k = if (d > 0f) (1f - settle) * (d - start) / d else 0f
        sink.add(
            xs[i] - (xs[i] - from.x) * k,
            ys[i] - (ys[i] - from.y) * k,
            r,
            argb(
                (alphas[i] * (0.4f + 0.6f * settle) + 0.5f * shine) * fade,
                cr[i] + (cr[i] - br) * shine,
                cg[i] + (cg[i] - bgn) * shine,
                cb[i] + (cb[i] - bb) * shine
            )
        )
    }
}

private fun jitter(i: Int): Float {
    var x = i * 374761393 + 668265263
    x = (x xor (x ushr 13)) * 1274126177
    return ((x xor (x ushr 16)) and 0xFFFF) / 65535f
}
