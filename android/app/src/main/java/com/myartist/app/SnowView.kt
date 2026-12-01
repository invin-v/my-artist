package com.myartist.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.view.View
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

/**
 * 눈 오는 효과. 밤하늘에 눈이 내리는 모습을 카메라로 찍은 것처럼 그린다.
 *  · 눈송이는 테두리가 또렷한 점이 아니라 가장자리가 번지는 부드러운 빛덩이다.
 *  · 먼 눈은 작고 많고 느리며, 가까운 눈은 크고 드물고 빠르고 초점이 나가 흐릿하다.
 *  · 바람이 세졌다 약해졌다 하며 눈 전체를 옆으로 밀고, 눈송이마다 따로 살랑인다.
 *  · 떨어지면서 뒤집히는 것처럼 폭이 넓어졌다 좁아졌다 한다.
 *  · 화면에 보이는 동안만 스스로 다시 그린다(창을 닫으면 멈춘다).
 */
class SnowView(ctx: Context) : View(ctx) {
    /** z: 0 = 멀다, 1 = 가깝다 */
    private class Flake(var x: Float, var y: Float, var z: Float, var phase: Float)

    private val d = resources.displayMetrics.density
    private val flakes = ArrayList<Flake>()
    private val sky = Paint()
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val dst = RectF()
    /** 또렷한 눈송이(먼 눈)와 흐릿한 눈송이(가까운 눈) */
    private val crisp = sprite(floatArrayOf(0f, 0.45f, 1f), intArrayOf(255, 235, 0))
    private val soft = sprite(floatArrayOf(0f, 0.3f, 0.65f, 1f), intArrayOf(210, 150, 55, 0))
    private var last = 0L
    private var clock = 0f

    /** 가운데가 밝고 가장자리로 갈수록 투명해지는 동그란 빛 */
    private fun sprite(stops: FloatArray, alphas: IntArray): Bitmap {
        val size = 64
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = RadialGradient(size / 2f, size / 2f, size / 2f,
            IntArray(alphas.size) { Color.argb(alphas[it], 255, 255, 255) }, stops, Shader.TileMode.CLAMP)
        Canvas(bmp).drawCircle(size / 2f, size / 2f, size / 2f, p)
        return bmp
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        sky.shader = LinearGradient(0f, 0f, 0f, h.toFloat(),
            intArrayOf(Color.parseColor("#0a1120"), Color.parseColor("#18243c"), Color.parseColor("#2c3a56")),
            null, Shader.TileMode.CLAMP)
        flakes.clear()
        val count = (w / d * 0.6f).toInt().coerceIn(120, 400)
        repeat(count) { flakes.add(Flake(0f, 0f, 0f, 0f).also { place(it, anywhere = true) }) }
        // 먼 것부터 그려야 가까운 눈이 위에 겹친다
        flakes.sortBy { it.z }
    }

    private fun radius(z: Float) = (0.9f + 7.5f * z.pow(2.2f)) * d

    private fun place(p: Flake, anywhere: Boolean) {
        if (anywhere) p.z = Random.nextFloat().pow(1.8f)   // 먼 눈이 훨씬 많다 (다시 놓을 때는 깊이를 그대로 둔다)
        p.phase = Random.nextFloat() * 2f * PI.toFloat()
        p.x = Random.nextFloat() * width
        p.y = if (anywhere) Random.nextFloat() * height else -radius(p.z) * 2f - Random.nextFloat() * height * 0.1f
    }

    override fun onDraw(canvas: Canvas) {
        val now = SystemClock.uptimeMillis()
        val dt = if (last == 0L) 0f else min((now - last) / 1000f, 0.05f)
        last = now
        clock += dt
        canvas.drawPaint(sky)
        // 바람: 느린 물결 둘을 겹쳐 세졌다 약해졌다 하게 한다
        val wind = sin(clock * 0.23f) * 0.6f + sin(clock * 0.71f + 1.3f) * 0.4f
        val w = width.toFloat()
        for (p in flakes) {
            val r = radius(p.z)
            p.y += (28f + 95f * p.z) * d * dt
            p.x += wind * (14f + 40f * p.z) * d * dt
            val margin = r * 2f + 24f * d
            if (p.y - margin > height) { place(p, anywhere = false); continue }
            if (p.x < -margin) p.x += w + margin * 2f else if (p.x > w + margin) p.x -= w + margin * 2f
            // 눈송이마다 박자와 폭이 다른 살랑임
            val x = p.x + sin(clock * (0.8f + p.z) + p.phase) * (4f + 10f * p.z) * d
            val near = p.z > 0.6f
            // 가까운 눈은 초점이 나가 넓게 번지고 옅다
            val half = if (near) r * 1.7f else r * 1.25f
            // 떨어지며 뒤집히는 느낌: 폭이 넓어졌다 좁아졌다 한다(먼 눈은 거의 티가 안 난다)
            val flip = 1f - 0.3f * p.z * (0.5f + 0.5f * sin(clock * (1.5f + 2f * p.z) + p.phase * 2f))
            paint.alpha = (235 - 115 * p.z).toInt()
            dst.set(x - half * flip, p.y - half, x + half * flip, p.y + half)
            canvas.drawBitmap(if (near) soft else crisp, null, dst, paint)
        }
        postInvalidateOnAnimation()
    }
}
