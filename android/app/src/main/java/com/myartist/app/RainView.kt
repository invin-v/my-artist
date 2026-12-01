package com.myartist.app

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.Shader
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.GLUtils
import android.os.SystemClock
import android.view.View
import android.widget.FrameLayout
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * 비 오는 효과. 방 안에서 김 서린 창문 밖을 내다보는 장면이다.
 *  · 창밖은 흐릿한 밤거리 불빛. 유리는 김이 서려 뿌옇다.
 *  · 유리에 맺힌 물방울은 작은 렌즈처럼 창밖 풍경을 또렷하게(위아래가 뒤집혀) 비춘다.
 *  · 물방울은 잠깐 머물다 흘러내린다. 가벼우면 천천히, 무거우면 빨리.
 *    만나면 합쳐져 커지고, 지나간 자리는 김이 닦여 물길이 남는다.
 *  · 아래 창틀에 닿으면 위로 튀어 오른 뒤 흩어진다.
 * 유리 부분은 그래픽 셰이더(OpenGL)로 그리고, 창틀은 그 위에 따로 그린다.
 */
class RainView(ctx: Context) : FrameLayout(ctx) {
    private val d = resources.displayMetrics.density
    private val pane = Rect()
    private val glassView = GLSurfaceView(ctx).apply {
        setEGLContextClientVersion(2)
        setRenderer(Glass(d))
        renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
    }
    private val frameView = FrameArt(ctx)

    init {
        addView(glassView)
        addView(frameView)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val w = r - l
        val h = b - t
        pane.set((w * 0.08f).toInt(), (h * 0.13f).toInt(), (w * 0.92f).toInt(), (h * 0.80f).toInt())
        glassView.measure(MeasureSpec.makeMeasureSpec(pane.width(), MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(pane.height(), MeasureSpec.EXACTLY))
        glassView.layout(pane.left, pane.top, pane.right, pane.bottom)
        frameView.layout(0, 0, w, h)
    }

    /** 방 안 벽과 창틀: 유리 자리만 비워 두고 그린다. */
    @SuppressLint("ViewConstructor")
    private inner class FrameArt(ctx: Context) : View(ctx) {
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

        override fun onDraw(canvas: Canvas) {
            val gl = pane.left.toFloat(); val gt = pane.top.toFloat(); val gr = pane.right.toFloat(); val gb = pane.bottom.toFloat()
            val wood = Color.parseColor("#3a312a")
            val edge = Color.parseColor("#5a4d42")
            fill.color = Color.parseColor("#14100d")   // 방 안 벽
            canvas.drawRect(0f, 0f, width.toFloat(), gt, fill)
            canvas.drawRect(0f, gb, width.toFloat(), height.toFloat(), fill)
            canvas.drawRect(0f, gt, gl, gb, fill)
            canvas.drawRect(gr, gt, width.toFloat(), gb, fill)
            ring.color = wood
            ring.strokeWidth = 10f * d
            canvas.drawRect(gl - 5f * d, gt - 5f * d, gr + 5f * d, gb + 5f * d, ring)
            ring.color = edge
            ring.strokeWidth = 1f * d
            canvas.drawRect(gl, gt, gr, gb, ring)
            // 창턱
            fill.color = Color.parseColor("#463b32")
            canvas.drawRect(gl - 18f * d, gb + 10f * d, gr + 18f * d, gb + 24f * d, fill)
            fill.color = edge
            canvas.drawRect(gl - 18f * d, gb + 10f * d, gr + 18f * d, gb + 11.5f * d, fill)
        }
    }

    /**
     * 유리 한 장을 그린다. 한 장면을 두 번에 나눠 그린다.
     *  1) 물 지도: 물방울과 물길을 화면 밖 그림판에 그린다. 색 대신 "빛을 어느 쪽으로 얼마나 꺾는지"를 적는다.
     *  2) 합성: 물 지도를 보고, 물이 없는 곳은 뿌연 배경을, 물이 있는 곳은 꺾인 위치의 또렷한 배경을 칠한다.
     */
    private class Glass(private val d: Float) : GLSurfaceView.Renderer {
        // ── 물방울 움직임 ──
        private class Trail(val x1: Float, val y1: Float, val x2: Float, val y2: Float, val w: Float) { var age = 0f }
        private class Spray(var x: Float, var y: Float, var vx: Float, var vy: Float, val r: Float, val floor: Float) { var age = 0f }
        private class Bead(var x: Float, var y: Float, var r: Float, val residue: Boolean = false) {
            val seed = Random.nextFloat() * 6.28f   // 물방울마다 조금씩 다른 찌그러진 모양
            var wait = 0f       // 흘러내리기 전에 머무는 남은 시간(초)
            var pulse = 0f      // 방금 생겼거나 합쳐졌으면 1 → 0 으로 줄며 잠깐 불룩해진다
            var sliding = false
            var vx = 0f
            var vy = 0f
            var stall = 0f      // 멈칫하는 남은 시간(초)
            var toResidue = 0f  // 다음 잔물방울을 남길 때까지 남은 거리
            var lastX = x
            var lastY = y
            var dead = false
        }

        private var w = 1f
        private var h = 1f
        private val beads = ArrayList<Bead>()
        private val born = ArrayList<Bead>()
        private val trails = ArrayList<Trail>()
        private val sprays = ArrayList<Spray>()
        private var last = 0L
        private var pending = 0f

        private val trailLife = 2.2f
        /** 1초에 유리에 부딪히는 빗방울 수 */
        private val hitsPerSec = 12f
        /** 빗방울 하나가 유리에 부딪힌다: 가까운 물방울에 합쳐지거나 새로 맺힌다. */
        private fun hit() {
            val x = Random.nextFloat() * w
            val y = Random.nextFloat() * h
            // 크기를 고르게 섞는다: 대부분은 잘고, 가끔 굵다
            val pick = Random.nextFloat()
            val r = (1.0f + 4.3f * pick * pick * pick) * d
            val near = beads.firstOrNull { !it.dead && hypot(it.x - x, it.y - y) < it.r + r * 0.5f }
            if (near != null) { near.r = sqrt(near.r * near.r + r * r); near.pulse = 1f }
            // 작은 물방울일수록 유리에 오래 붙어 있다가 흘러내린다
            else beads.add(Bead(x, y, r).apply { pulse = 1f; wait = (0.5f + 2.5f * Random.nextFloat()) * (1f + 3f * d / r) })
        }

        /** 흘러내리던 물방울이 창틀에 닿았다: 잔물방울이 위로 튀어 오른다. 클수록 많이, 높이 튄다. */
        private fun burst(x: Float, floor: Float, r: Float) {
            val power = min(1f, 0.35f + r / d / 9f)
            repeat((r / d * 1.2f).toInt().coerceIn(2, 10)) {
                sprays.add(Spray(x, floor - 1f * d,
                    (Random.nextFloat() - 0.5f) * 2f * 150f * d * power,
                    -(150f + 210f * Random.nextFloat()) * d * power,
                    (0.7f + 1.2f * Random.nextFloat() * power) * d, floor))
            }
        }

        private fun slide(b: Bead, dt: Float) {
            if (b.stall > 0f) { b.stall -= dt; return }   // 멈칫: 그 자리에 잠깐 머문다
            // 속도·멈칫·잔물방울을 정할 때 쓰는 무게. 물방울을 0.72배로 줄였으므로 그만큼 되돌려 움직임은 전과 같게 한다.
            val size = b.r / d / 0.72f
            // 가벼우면 천천히 기어가고, 무거우면 빠르게 흐른다(크기에 따라 속도 차이가 크게 난다).
            //  크기 1.5 → 약 12, 3 → 35, 5 → 96, 7 → 194, 10 → 420 (dp/초)
            val terminal = min(6f + 2.6f * Math.pow(size.toDouble(), 2.2).toFloat(), 560f) * d
            b.vy += (terminal - b.vy) * min(1f, 6f * dt)
            // 좌우로는 규칙 없이 조금씩 비틀거린다
            b.vx += (Random.nextFloat() - 0.5f) * 2f * 260f * d * dt
            b.vx *= 1f - min(1f, 4f * dt)
            b.vx = b.vx.coerceIn(-b.vy * 0.25f, b.vy * 0.25f)
            b.y += b.vy * dt
            b.x += b.vx * dt
            b.x = b.x.coerceIn(b.r, w - b.r)   // 유리 밖으로는 나가지 않는다
            // 물길을 남기는 만큼 작아진다
            val moved = b.vy * dt
            b.r -= 0.002f * moved
            // 닿은 물방울과 합쳐져 커진다(넓이를 더한 만큼). 흐르는 것끼리 만나면 큰 쪽이 작은 쪽을 삼킨다.
            for (o in beads) {
                if (o === b || o.dead || (o.sliding && o.r > b.r)) continue
                if (hypot(o.x - b.x, o.y - b.y) < b.r + o.r) {
                    b.r = sqrt(b.r * b.r + o.r * o.r)
                    if (!o.residue) b.pulse = 1f
                    o.dead = true
                }
            }
            if (hypot(b.x - b.lastX, b.y - b.lastY) >= 4f * d) {
                trails.add(Trail(b.lastX, b.lastY, b.x, b.y, b.r * 0.55f))
                b.lastX = b.x; b.lastY = b.y
            }
            // 굵은 물방울은 물길 위에 띄엄띄엄 잔물방울을 남긴다
            b.toResidue -= moved
            if (b.toResidue <= 0f) {
                b.toResidue = (14f + 18f * Random.nextFloat()) * d
                if (size > 3.5f) born.add(Bead(b.x + (Random.nextFloat() - 0.5f) * b.r * 0.6f, b.y - b.r * 1.6f, (0.6f + 0.5f * Random.nextFloat()) * d, residue = true))
            }
            // 아래 창틀에 닿으면 더 내려가지 않고 위로 튄다
            if (b.y + b.r >= h) { b.dead = true; burst(b.x, h, b.r); return }
            if (b.r < 0.6f * d) { b.dead = true; return }   // 물길로 다 흘려보냈다
            // 작을수록 자주 멈칫한다
            if (Random.nextFloat() < (if (size < 6f) 0.9f else 0.25f) * dt) { b.stall = 0.15f + 0.6f * Random.nextFloat(); b.vy = 0f; b.vx = 0f }
        }

        private fun step(dt: Float) {
            pending += dt * hitsPerSec
            while (pending >= 1f) { pending -= 1f; hit() }
            for (b in beads) {
                if (b.dead) continue
                if (b.pulse > 0f) b.pulse = (b.pulse - 4f * dt).coerceAtLeast(0f)
                if (b.sliding) { slide(b, dt); continue }
                if (b.residue) {
                    // 물길에 남은 잔물방울만 제자리에서 마른다
                    b.r -= 0.3f * d * dt
                    if (b.r < 0.5f * d) b.dead = true
                    continue
                }
                // 맺힌 물방울은 잠깐 머물다 흘러내린다. 합쳐져 충분히 커지면 바로 떠난다.
                b.wait -= dt
                if (b.wait <= 0f || b.r > 4.3f * d) { b.sliding = true; b.lastX = b.x; b.lastY = b.y }
            }
            beads.removeAll { it.dead }
            beads.addAll(born); born.clear()
            for (s in sprays) {
                s.age += dt
                s.vy += 900f * d * dt
                s.x += s.vx * dt
                s.y += s.vy * dt
            }
            sprays.removeAll { it.age > 0.9f || (it.vy > 0f && it.y >= it.floor) }
            trails.forEach { it.age += dt }
            trails.removeAll { it.age >= trailLife }
        }

        // ── 그리기 ──
        private val maxQuads = 4000
        private val stride = 7   // 위치(2) · 물방울 안에서의 위치(2) · 값 3개
        private val verts = FloatArray(maxQuads * 6 * stride)
        private var n = 0
        private val vbuf: FloatBuffer = ByteBuffer.allocateDirect(verts.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        private val full: FloatBuffer = ByteBuffer.allocateDirect(8 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
            .apply { put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)); position(0) }
        private var dropProg = 0
        private var compProg = 0
        private var texBg = 0
        private var texFog = 0
        private var texWater = 0
        private var fbo = 0

        private fun put(x: Float, y: Float, lx: Float, ly: Float, a: Float, b: Float, c: Float) {
            verts[n++] = x; verts[n++] = y; verts[n++] = lx; verts[n++] = ly; verts[n++] = a; verts[n++] = b; verts[n++] = c
        }

        /** 물방울 하나를 네모 한 장으로 올린다. tail 은 중심에서 꼬리 끝까지(반지름의 몇 배). 1 이면 둥글다. */
        private fun drop(x: Float, y: Float, r: Float, tail: Float, seed: Float) {
            if (n + 6 * stride > verts.size) return
            val s = 1f
            val x0 = x - r * 1.1f; val x1 = x + r * 1.1f
            val y0 = y - r * (tail + 0.1f); val y1 = y + r * 1.1f
            val t0 = -(tail + 0.1f)
            put(x0, y0, -1.1f, t0, s, tail, seed); put(x1, y0, 1.1f, t0, s, tail, seed); put(x0, y1, -1.1f, 1.1f, s, tail, seed)
            put(x1, y0, 1.1f, t0, s, tail, seed); put(x1, y1, 1.1f, 1.1f, s, tail, seed); put(x0, y1, -1.1f, 1.1f, s, tail, seed)
        }

        /** 물길 한 마디: 양옆이 부드럽게 흐려지는 띠. 첫 값이 0 이면 셰이더가 물길로 그린다. */
        private fun streak(t: Trail) {
            if (n + 6 * stride > verts.size) return
            val dx = t.x2 - t.x1; val dy = t.y2 - t.y1
            val len = hypot(dx, dy)
            if (len < 0.01f) return
            val k = 1f - t.age / trailLife
            val hw = t.w * (0.45f + 0.55f * k)
            val px = -dy / len * hw; val py = dx / len * hw
            val a = 0.5f * k
            put(t.x1 - px, t.y1 - py, -1f, 0f, 0f, a, 0f); put(t.x1 + px, t.y1 + py, 1f, 0f, 0f, a, 0f); put(t.x2 - px, t.y2 - py, -1f, 0f, 0f, a, 0f)
            put(t.x1 + px, t.y1 + py, 1f, 0f, 0f, a, 0f); put(t.x2 + px, t.y2 + py, 1f, 0f, 0f, a, 0f); put(t.x2 - px, t.y2 - py, -1f, 0f, 0f, a, 0f)
        }

        override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
            // 그래픽 장치가 새로 만들어졌으므로 예전 번호는 모두 버린다
            texBg = 0; texFog = 0; texWater = 0; fbo = 0
            dropProg = program(DROP_VS, DROP_FS)
            compProg = program(COMP_VS, COMP_FS)
            GLES20.glDisable(GLES20.GL_DEPTH_TEST)
        }

        override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
            w = width.toFloat(); h = height.toFloat()
            GLES20.glViewport(0, 0, width, height)
            // 창밖 풍경(또렷한 것 · 김 서린 것)
            val scene = paintScene(width / 2, height / 2)
            // 김 서린 풍경: 절반으로 줄이기를 거듭했다가 다시 두 배씩 키우면 모난 데 없이 고르게 번진다
            var fog = scene
            val sizes = ArrayList<Pair<Int, Int>>()
            repeat(4) {
                sizes.add(fog.width to fog.height)
                fog = Bitmap.createScaledBitmap(fog, (fog.width / 2).coerceAtLeast(2), (fog.height / 2).coerceAtLeast(2), true)
            }
            for ((sw, sh) in sizes.reversed()) fog = Bitmap.createScaledBitmap(fog, sw, sh, true)
            fog = fog.copy(Bitmap.Config.ARGB_8888, true)
            Canvas(fog).drawColor(Color.argb(34, 120, 135, 165))   // 김: 살짝 뿌옇고 푸르스름하게
            texBg = texture(texBg, scene, 0, 0)
            texFog = texture(texFog, fog, 0, 0)
            // 물 지도를 그릴 화면 밖 그림판
            texWater = texture(texWater, null, width, height)
            val ids = IntArray(1)
            if (fbo == 0) { GLES20.glGenFramebuffers(1, ids, 0); fbo = ids[0] }
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fbo)
            GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, texWater, 0)
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
            // 처음부터 물방울이 어느 정도 맺혀 있게 한다
            beads.clear(); trails.clear(); sprays.clear()
            repeat(120) { hit() }
            beads.forEach { it.pulse = 0f }
            last = 0L
        }

        override fun onDrawFrame(gl: GL10?) {
            val now = SystemClock.uptimeMillis()
            val dt = if (last == 0L) 0f else min((now - last) / 1000f, 0.05f)
            last = now
            step(dt)

            // 1) 물 지도: 물길 → 물방울 → 튀어 오른 잔물방울 순서로 쌓는다
            n = 0
            for (t in trails) streak(t)
            for (b in beads) {
                val r = b.r * (1f + 0.22f * b.pulse)
                val tail = if (b.sliding) 1.15f + min(b.vy / (220f * d), 1.5f) else 1f
                drop(b.x, b.y, r, tail, b.seed)
            }
            for (s in sprays) drop(s.x, s.y, s.r * (1f - s.age / 0.9f * 0.5f), 1f, 0f)
            vbuf.position(0); vbuf.put(verts, 0, n)

            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fbo)
            GLES20.glClearColor(0.5f, 0.5f, 0f, 0f)   // 꺾임 없음 · 물 없음
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
            GLES20.glEnable(GLES20.GL_BLEND)
            GLES20.glBlendFuncSeparate(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA, GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA)
            GLES20.glUseProgram(dropProg)
            GLES20.glUniform2f(GLES20.glGetUniformLocation(dropProg, "uSize"), w, h)
            val aPos = GLES20.glGetAttribLocation(dropProg, "aPos")
            val aLocal = GLES20.glGetAttribLocation(dropProg, "aLocal")
            val aParam = GLES20.glGetAttribLocation(dropProg, "aParam")
            vbuf.position(0); GLES20.glVertexAttribPointer(aPos, 2, GLES20.GL_FLOAT, false, stride * 4, vbuf)
            vbuf.position(2); GLES20.glVertexAttribPointer(aLocal, 2, GLES20.GL_FLOAT, false, stride * 4, vbuf)
            vbuf.position(4); GLES20.glVertexAttribPointer(aParam, 3, GLES20.GL_FLOAT, false, stride * 4, vbuf)
            GLES20.glEnableVertexAttribArray(aPos); GLES20.glEnableVertexAttribArray(aLocal); GLES20.glEnableVertexAttribArray(aParam)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, n / stride)
            GLES20.glDisableVertexAttribArray(aPos); GLES20.glDisableVertexAttribArray(aLocal); GLES20.glDisableVertexAttribArray(aParam)
            GLES20.glDisable(GLES20.GL_BLEND)

            // 2) 합성
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
            GLES20.glUseProgram(compProg)
            bind(0, texWater, "uWater"); bind(1, texBg, "uBg"); bind(2, texFog, "uFog")
            GLES20.glUniform2f(GLES20.glGetUniformLocation(compProg, "uRefr"), 0.30f * h / w, 0.30f)
            val cPos = GLES20.glGetAttribLocation(compProg, "aPos")
            full.position(0)
            GLES20.glVertexAttribPointer(cPos, 2, GLES20.GL_FLOAT, false, 0, full)
            GLES20.glEnableVertexAttribArray(cPos)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            GLES20.glDisableVertexAttribArray(cPos)
        }

        private fun bind(unit: Int, tex: Int, name: String) {
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + unit)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex)
            GLES20.glUniform1i(GLES20.glGetUniformLocation(compProg, name), unit)
        }

        /** 그림(bmp)을 올리거나, bmp 가 없으면 빈 그림판(tw×th)을 만든다. */
        private fun texture(old: Int, bmp: Bitmap?, tw: Int, th: Int): Int {
            val ids = intArrayOf(old)
            if (old == 0) GLES20.glGenTextures(1, ids, 0)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, ids[0])
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
            if (bmp != null) GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0)
            else GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, tw, th, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null)
            return ids[0]
        }

        /** 창밖 밤거리: 어두운 하늘 아래 초점이 나가 동그랗게 번진 가로등·차·신호등 불빛 */
        private fun paintScene(bw: Int, bh: Int): Bitmap {
            val bmp = Bitmap.createBitmap(bw.coerceAtLeast(2), bh.coerceAtLeast(2), Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp)
            val p = Paint(Paint.ANTI_ALIAS_FLAG)
            p.shader = LinearGradient(0f, 0f, 0f, bh.toFloat(),
                intArrayOf(Color.parseColor("#070b16"), Color.parseColor("#0e1629"), Color.parseColor("#1a2036")), null, Shader.TileMode.CLAMP)
            c.drawPaint(p)
            p.shader = null
            p.xfermode = PorterDuffXfermode(PorterDuff.Mode.ADD)   // 겹치면 더 밝아진다
            val colors = listOf("#ffcf70", "#ffcf70", "#ff9a4d", "#fff1cc", "#ff5a4a", "#7fd0ff", "#9effd0")
            val unit = bw / 100f
            repeat(38) {
                val col = Color.parseColor(colors.random())
                val r = unit * (1.6f + 4.4f * Random.nextFloat())
                p.color = Color.argb(60 + Random.nextInt(90), Color.red(col), Color.green(col), Color.blue(col))
                p.maskFilter = BlurMaskFilter(r * 0.35f, BlurMaskFilter.Blur.NORMAL)
                // 불빛은 아래쪽(거리)에 몰려 있다
                val y = bh * (0.42f + 0.56f * sqrt(Random.nextFloat()))
                c.drawCircle(Random.nextFloat() * bw, y, r, p)
            }
            return bmp
        }

        private fun program(vs: String, fs: String): Int {
            fun compile(type: Int, src: String) = GLES20.glCreateShader(type).also {
                GLES20.glShaderSource(it, src); GLES20.glCompileShader(it)
                val ok = IntArray(1)
                GLES20.glGetShaderiv(it, GLES20.GL_COMPILE_STATUS, ok, 0)
                if (ok[0] == 0) android.util.Log.e("RainView", "shader: " + GLES20.glGetShaderInfoLog(it))
            }
            return GLES20.glCreateProgram().also {
                GLES20.glAttachShader(it, compile(GLES20.GL_VERTEX_SHADER, vs))
                GLES20.glAttachShader(it, compile(GLES20.GL_FRAGMENT_SHADER, fs))
                GLES20.glLinkProgram(it)
            }
        }

        private companion object {
            const val DROP_VS = """
                attribute vec2 aPos; attribute vec2 aLocal; attribute vec3 aParam;
                uniform vec2 uSize;
                varying vec2 vL; varying vec3 vP;
                void main() {
                    vL = aLocal; vP = aParam;
                    gl_Position = vec4(aPos.x / uSize.x * 2.0 - 1.0, 1.0 - aPos.y / uSize.y * 2.0, 0.0, 1.0);
                }"""

            /**
             * 물 지도에 적는 값: 빨강·초록 = 빛을 꺾는 방향과 세기(0.5 가 '안 꺾음'),
             * 파랑 = 물방울 중심에서 가장자리까지의 거리(0~1), 알파 = 물이 있는 정도.
             */
            const val DROP_FS = """
                precision mediump float;
                varying vec2 vL; varying vec3 vP;
                void main() {
                    if (vP.x <= 0.0) {                       // 물길: 가운데가 진하고 양옆이 흐린 띠
                        gl_FragColor = vec4(0.5, 0.5, 0.0, (1.0 - vL.x * vL.x) * vP.y);
                        return;
                    }
                    float wide = 1.0;                        // 위쪽(꼬리)으로 갈수록 좁아지는 정도
                    float ny = vL.y;
                    if (vL.y < 0.0) {
                        float t = clamp(-vL.y / vP.y, 0.0, 1.0);
                        wide = mix(1.0, pow(1.0 - t, 0.6), clamp((vP.y - 1.0) / 0.6, 0.0, 1.0));
                        ny = -t;
                    }
                    vec2 q = vec2(vL.x / max(wide, 0.001), ny);
                    float ang = atan(q.y, q.x);
                    float dist = length(q) * (1.0 + 0.06 * sin(3.0 * ang + vP.z) + 0.04 * sin(5.0 * ang + vP.z * 1.7));
                    if (dist >= 1.0) discard;
                    float a = 1.0 - smoothstep(0.84, 1.0, dist);
                    vec2 bend = q * (0.35 + 0.65 * dist) * vP.x;   // 가장자리로 갈수록, 큰 물방울일수록 많이 꺾는다
                    gl_FragColor = vec4(0.5 + 0.5 * bend, dist, a);
                }"""

            const val COMP_VS = """
                attribute vec2 aPos;
                varying vec2 vUv;
                void main() { vUv = aPos * 0.5 + 0.5; gl_Position = vec4(aPos, 0.0, 1.0); }"""

            const val COMP_FS = """
                precision mediump float;
                varying vec2 vUv;
                uniform sampler2D uWater; uniform sampler2D uBg; uniform sampler2D uFog;
                uniform vec2 uRefr;
                void main() {
                    vec4 wtr = texture2D(uWater, vUv);
                    vec2 bend = wtr.rg * 2.0 - 1.0;
                    vec2 uv = vec2(vUv.x, 1.0 - vUv.y);
                    float wet = smoothstep(0.05, 0.55, wtr.a);
                    vec3 fog = texture2D(uFog, uv).rgb;
                    // 물방울은 넓은 풍경을 뒤집어 담는 작은 렌즈다. 물길(꺾임 없음)은 김만 닦인 자리다.
                    float lens = step(0.02, wtr.b);
                    vec2 look = uv - bend * uRefr + vec2(0.0, 0.10) * lens;
                    vec3 clear = texture2D(uBg, clamp(look, 0.0, 1.0)).rgb * (1.0 + 0.3 * lens) + 0.02 * lens;
                    vec3 col = mix(fog, clear, wet);
                    float rim = wtr.b * wtr.b; rim *= rim;
                    col *= 1.0 - 0.38 * rim * wet;                               // 가장자리는 어둡다
                    vec2 dir = bend / (length(bend) + 0.0001);
                    float light = dot(dir, normalize(vec2(-0.55, -0.83)));
                    float glint = smoothstep(0.86, 1.0, light) * smoothstep(0.45, 0.62, wtr.b) * (1.0 - smoothstep(0.66, 0.82, wtr.b));
                    float glow = smoothstep(0.75, 1.0, -light) * smoothstep(0.6, 0.8, wtr.b) * (1.0 - smoothstep(0.86, 0.97, wtr.b));
                    col += (glint * 0.6 + glow * 0.28) * wet;                   // 왼쪽 위의 반짝임, 맞은편 아래의 은은한 빛
                    gl_FragColor = vec4(col, 1.0);
                }"""
        }
    }
}
