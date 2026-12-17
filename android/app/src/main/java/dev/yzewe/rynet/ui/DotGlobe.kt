package dev.yzewe.rynet.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

private const val REST_PITCH = -0.32f
private const val COUNT = 4200

private const val LAND =
    "000021210928084e0260431389999e48cd7b77cb7adedeffdea7b73dbda9addf6f6a7f735313999c94cce627a73b3919" +
    "f9cccece767273b79d9cbcece5e7273b3979c9cace4e7662b3b39598acece56727313179c9c8cc5662623315989c8ce4" +
    "e4672b3919198bc84e4e6232b3159088bcc465262b2119598bca4c5652329395949caca5652729291949ca4a4c525292" +
    "9394948ca8a5250728295951ca4a06565292809494a824a52503292959404aca06121292a08494282025650108295040" +
    "42ca12101290808514242025010108294840424a1210129080851524202121410a0a485042028a101490a08005042829" +
    "0541000a0950500282045400a080051428a80145022a0050500282145402a0a1050028288541420a0051510280841400" +
    "a0a3050128280140460a0250510280841400a2a0050128280140420a0050510280841400a0a0051428280144420a2050" +
    "51028a141440a220051428088144400a205111038a105440a222151028888145042a2051010288144440a20215102880" +
    "814406222051010288044040a20211102880814002202050010888040040200100000800800002002010000000040800" +
    "000100000000800002000000008100000000000100000000400000000000008000000000000100000000400002000000" +
    "0000000000000000000000000000000000000000000000020291109484a5e52d2f69694bcfde7efbf3d79fbfff"

private class GlobePoints(val x: FloatArray, val y: FloatArray, val z: FloatArray, val land: BooleanArray)

private fun globePoints(): GlobePoints {
    val x = FloatArray(COUNT)
    val y = FloatArray(COUNT)
    val z = FloatArray(COUNT)
    val land = BooleanArray(COUNT)
    val golden = PI * (3 - sqrt(5.0))
    for (k in 0 until COUNT) {
        val lat = asin(1 - 2 * (k + 0.5) / COUNT)
        val lon = k * golden
        x[k] = (cos(lat) * sin(lon)).toFloat()
        y[k] = (-sin(lat)).toFloat()
        z[k] = (cos(lat) * cos(lon)).toFloat()
        land[k] = LAND[k / 4].digitToInt(16) shr (3 - k % 4) and 1 == 1
    }
    return GlobePoints(x, y, z, land)
}

private class Ripple(val x: Float, val y: Float, val z: Float, val start: Float, val strength: Float)

@Composable
fun DotGlobe(busy: Boolean, done: Boolean, error: String?, modifier: Modifier = Modifier) {
    val c = MaterialTheme.colorScheme
    val points = remember { globePoints() }
    var yaw by remember { mutableFloatStateOf(-0.7f) }
    var pitch by remember { mutableFloatStateOf(REST_PITCH) }
    var speed by remember { mutableFloatStateOf(0.4f) }
    var held by remember { mutableStateOf(false) }
    var clock by remember { mutableFloatStateOf(0f) }
    var ripples by remember { mutableStateOf(listOf<Ripple>()) }
    val shake = remember { Animatable(0f) }
    val fast by rememberUpdatedState(busy)
    fun ripple(vx: Float, vy: Float, vz: Float, strength: Float) {
        val cy = cos(yaw)
        val sy = sin(yaw)
        val cp = cos(pitch)
        val sp = sin(pitch)
        val y1 = vy * cp + vz * sp
        val z1 = -vy * sp + vz * cp
        val mx = vx * cy - z1 * sy
        val mz = vx * sy + z1 * cy
        ripples = (ripples.filter { clock - it.start < 1.6f } + Ripple(mx, y1, mz, clock, strength)).takeLast(4)
    }
    LaunchedEffect(Unit) {
        var last = 0L
        while (true) withFrameNanos { t ->
            if (last != 0L) {
                val dt = ((t - last) / 1e9f).coerceAtMost(0.05f)
                clock += dt
                if (!held) {
                    val target = if (fast) 3f else 0.4f
                    speed += (target - speed) * (1f - exp(-dt * 1.4f))
                    yaw += speed * dt
                    pitch += (REST_PITCH - pitch) * (1f - exp(-dt * 1.8f))
                }
            }
            last = t
        }
    }
    LaunchedEffect(done) { if (done) ripple(0f, 0f, 1f, 1.6f) }
    LaunchedEffect(error) {
        if (error == null) return@LaunchedEffect
        shake.snapTo(1f)
        shake.animateTo(0f, tween(520))
    }
    val front = c.primary
    val back = c.outlineVariant
    val glow = lerp(c.primary, c.onSurface, 0.35f)
    Canvas(
        modifier
            .graphicsLayer { translationX = shake.value * 18f * sin(shake.value * 28f) }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val tracker = VelocityTracker()
                    tracker.addPosition(down.uptimeMillis, down.position)
                    held = true
                    val r = size.width / 2f * 0.94f
                    var moved = 0f
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        val d = change.positionChange()
                        moved += kotlin.math.abs(d.x) + kotlin.math.abs(d.y)
                        yaw += d.x / r
                        pitch = (pitch - d.y / r).coerceIn(-1.1f, 1.1f)
                        tracker.addPosition(change.uptimeMillis, change.position)
                        change.consume()
                    }
                    held = false
                    if (moved < viewConfiguration.touchSlop) {
                        val u = (down.position.x - size.width / 2f) / r
                        val v = (down.position.y - size.height / 2f) / r
                        val q = 1f - u * u - v * v
                        if (q > 0f) ripple(u, v, sqrt(q), 1f)
                    } else {
                        speed = (tracker.calculateVelocity().x / r).coerceIn(-14f, 14f)
                    }
                }
            }
    ) {
        val r = size.minDimension / 2f * 0.94f
        val dot = size.minDimension / 96f
        val cy = cos(yaw)
        val sy = sin(yaw)
        val cp = cos(pitch)
        val sp = sin(pitch)
        val xs = points.x
        val ys = points.y
        val zs = points.z
        val ground = points.land
        val now = clock
        val live = ripples.filter { now - it.start < 1.6f }
        val breath = if (busy) 0.8f + 0.2f * sin(now * 5f) else 1f
        for (i in xs.indices) {
            val x1 = xs[i] * cy + zs[i] * sy
            val z1 = -xs[i] * sy + zs[i] * cy
            val y2 = ys[i] * cp - z1 * sp
            val z2 = ys[i] * sp + z1 * cp
            val depth = (z2 + 1f) / 2f
            var wave = 0f
            for (w in live) {
                val angle = acos((xs[i] * w.x + ys[i] * w.y + zs[i] * w.z).coerceIn(-1f, 1f))
                val age = now - w.start
                val t = (angle - age * 2.4f) / 0.28f
                wave += w.strength * exp(-t * t) * (1f - age / 1.6f)
            }
            wave = wave.coerceAtMost(1.4f)
            val at = Offset(center.x + x1 * r, center.y + y2 * r)
            if (ground[i]) {
                val base = lerp(back, front, depth)
                val color = lerp(base, glow, (wave * 0.6f).coerceAtMost(1f))
                val alpha = ((0.1f + 0.9f * depth * depth) * breath + 0.5f * wave * depth).coerceIn(0f, 1f)
                drawCircle(color.copy(alpha = alpha), dot * (0.5f + 0.7f * depth) * (1f + 0.8f * wave), at)
            } else if (i % 3 == 0 && z2 > -0.25f) {
                val alpha = (0.08f + 0.18f * depth + 0.45f * wave * depth).coerceIn(0f, 1f)
                drawCircle(lerp(back, front, (wave * 0.8f).coerceAtMost(1f)).copy(alpha = alpha), dot * 0.45f * (1f + 0.9f * wave), at)
            }
        }
    }
}
