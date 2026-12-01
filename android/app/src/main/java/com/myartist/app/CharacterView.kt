package com.myartist.app

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import android.os.SystemClock
import android.view.MotionEvent
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.ShortBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * 내 캐릭터(3D). 외부 3D 파일 없이, 공 하나를 늘이고 줄여 붙여서 만든다:
 * 둥근 몸 · 배 · 귀 · 눈 · 볼터치 · 팔다리 · 꼬리 · 머리 위 새싹.
 *  · 가만히 두면 천천히 돈다.
 *  · 좌우로 끌면 손을 따라 돌고, 톡 누르면 폴짝 뛴다.
 */
@SuppressLint("ViewConstructor")
class CharacterView(ctx: Context, bg: Int) : GLSurfaceView(ctx) {
    private val renderer = Scene(bg)

    /** 꾸미기: 몸 색 · 귀 모양(round/cat/bunny) · 머리 장식(sprout/ribbon/hat/none). 바로 반영된다. */
    fun setLook(bodyColor: Int, ear: String, deco: String) {
        renderer.look = Look(floatArrayOf(Color.red(bodyColor) / 255f, Color.green(bodyColor) / 255f, Color.blue(bodyColor) / 255f), ear, deco)
    }

    private class Look(val body: FloatArray, val ear: String, val deco: String)
    private var lastX = 0f
    private var downX = 0f
    private var downT = 0L

    init {
        setEGLContextClientVersion(2)
        setRenderer(renderer)
        renderMode = RENDERMODE_CONTINUOUSLY
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastX = e.x; downX = e.x; downT = SystemClock.uptimeMillis()
                parent?.requestDisallowInterceptTouchEvent(true)
                renderer.grab(true)
            }
            MotionEvent.ACTION_MOVE -> {
                renderer.spin((e.x - lastX) / width * 360f)
                lastX = e.x
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                renderer.grab(false)
                // 거의 움직이지 않고 짧게 눌렀으면 '톡'으로 본다
                if (e.actionMasked == MotionEvent.ACTION_UP && abs(e.x - downX) < width * 0.03f && SystemClock.uptimeMillis() - downT < 300) renderer.hop()
            }
        }
        return true
    }

    /** 몸의 한 조각: 공을 옮기고(t) 기울이고(rotZ) 늘여서(s) 색을 입힌다. */
    private class Part(val t: FloatArray, val s: FloatArray, val color: FloatArray, val spec: Float = 0.15f, val rotZ: Float = 0f)

    private class Scene(bg: Int) : Renderer {
        private val clear = floatArrayOf(Color.red(bg) / 255f, Color.green(bg) / 255f, Color.blue(bg) / 255f)
        private lateinit var verts: FloatBuffer
        private lateinit var idx: ShortBuffer
        private var idxCount = 0
        private var prog = 0
        private var aPos = 0
        private var uMvp = 0
        private var uModel = 0
        private var uNormal = 0
        private var uColor = 0
        private var uSpec = 0
        private var uFlat = 0
        private var uEye = 0
        private val proj = FloatArray(16)
        private val view = FloatArray(16)
        private val eye = floatArrayOf(0f, 0.85f, 7.4f)

        // 움직임 상태 (화면 스레드에서 바꾸고 그리기 스레드에서 읽는다)
        @Volatile private var angle = -20f
        @Volatile private var grabbed = false
        @Volatile private var hopStart = -1L
        private var resumeAt = 0L
        private var last = 0L

        fun spin(deg: Float) { angle += deg }
        fun grab(on: Boolean) { grabbed = on; if (!on) resumeAt = SystemClock.uptimeMillis() + 900 }
        fun hop() { hopStart = SystemClock.uptimeMillis() }

        @Volatile var look = Look(floatArrayOf(0.62f, 0.91f, 0.72f), "round", "sprout")
        private var built: Look? = null
        private var parts: List<Part> = emptyList()

        private val cream = floatArrayOf(0.96f, 1.0f, 0.97f)
        private val pink = floatArrayOf(1.0f, 0.66f, 0.74f)
        private val ink = floatArrayOf(0.10f, 0.12f, 0.14f)
        private val white = floatArrayOf(1f, 1f, 1f)
        private val leaf = floatArrayOf(0.10f, 0.72f, 0.33f)
        private val ribbon = floatArrayOf(1.0f, 0.42f, 0.58f)
        private val hat = floatArrayOf(0.42f, 0.45f, 0.96f)

        /** 고른 겉모습대로 몸의 조각들을 다시 빚는다. */
        private fun build(l: Look): List<Part> = ArrayList<Part>().apply {
            val body = l.body
            val deep = floatArrayOf(body[0] * 0.74f, body[1] * 0.80f, body[2] * 0.78f)
            fun v(x: Float, y: Float, z: Float) = floatArrayOf(x, y, z)
            add(Part(v(0f, 0f, 0f), v(1.0f, 0.94f, 0.96f), body, 0.25f))                          // 몸
            add(Part(v(0f, -0.18f, 0.50f), v(0.62f, 0.58f, 0.49f), cream))                        // 배
            add(Part(v(0f, -0.42f, -0.93f), v(0.20f, 0.20f, 0.20f), cream))                       // 꼬리
            add(Part(v(0f, 0.045f, 0.955f), v(0.05f, 0.032f, 0.03f), ink, 0f))                    // 입
            for (sx in listOf(-1f, 1f)) {
                when (l.ear) {
                    "cat" -> {   // 뾰족 귀
                        add(Part(v(sx * 0.52f, 0.84f, 0f), v(0.20f, 0.36f, 0.17f), body, 0.2f, -sx * 22f))
                        add(Part(v(sx * 0.52f, 0.84f, 0.10f), v(0.11f, 0.24f, 0.10f), pink, 0.1f, -sx * 22f))
                    }
                    "bunny" -> { // 긴 귀
                        add(Part(v(sx * 0.33f, 1.22f, 0f), v(0.16f, 0.52f, 0.13f), body, 0.2f, -sx * 9f))
                        add(Part(v(sx * 0.33f, 1.22f, 0.08f), v(0.085f, 0.40f, 0.08f), pink, 0.1f, -sx * 9f))
                    }
                    else -> {    // 둥근 귀
                        add(Part(v(sx * 0.60f, 0.74f, 0f), v(0.27f, 0.30f, 0.22f), body, 0.2f))
                        add(Part(v(sx * 0.60f, 0.74f, 0.13f), v(0.15f, 0.18f, 0.12f), pink))
                    }
                }
                add(Part(v(sx * 0.31f, 0.20f, 0.87f), v(0.095f, 0.125f, 0.06f), ink, 0.6f))        // 눈
                add(Part(v(sx * 0.31f + 0.035f, 0.255f, 0.925f), v(0.032f, 0.036f, 0.02f), white, 0f)) // 눈 반짝임
                add(Part(v(sx * 0.53f, 0.0f, 0.77f), v(0.14f, 0.085f, 0.05f), pink, 0f))           // 볼터치
                add(Part(v(sx * 0.96f, -0.12f, 0.12f), v(0.17f, 0.27f, 0.17f), body, 0.2f, sx * 18f)) // 팔
                add(Part(v(sx * 0.38f, -0.90f, 0.16f), v(0.27f, 0.14f, 0.35f), deep))              // 발
                when (l.deco) {
                    "sprout" -> add(Part(v(sx * 0.17f, 1.22f, 0f), v(0.21f, 0.085f, 0.12f), leaf, 0.3f, sx * 28f))   // 새싹 잎
                    "ribbon" -> add(Part(v(sx * 0.22f, 1.0f, 0.12f), v(0.24f, 0.16f, 0.10f), ribbon, 0.35f, sx * 22f)) // 리본 날개
                }
            }
            when (l.deco) {
                "sprout" -> add(Part(v(0f, 1.04f, 0f), v(0.04f, 0.17f, 0.04f), leaf))              // 새싹 줄기
                "ribbon" -> add(Part(v(0f, 0.98f, 0.16f), v(0.085f, 0.085f, 0.07f), ribbon, 0.35f)) // 리본 매듭
                "hat" -> {       // 털모자
                    add(Part(v(0f, 0.74f, 0f), v(0.66f, 0.40f, 0.64f), hat, 0.1f))
                    add(Part(v(0f, 0.62f, 0f), v(0.74f, 0.10f, 0.72f), white, 0.05f))
                    add(Part(v(0f, 1.17f, 0f), v(0.15f, 0.15f, 0.15f), white, 0.05f))
                }
            }
        }

        override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
            // 공 하나(위도·경도로 나눈 그물)
            val lat = 28
            val lon = 40
            val v = FloatArray((lat + 1) * (lon + 1) * 3)
            var k = 0
            for (i in 0..lat) {
                val th = PI * i / lat
                for (j in 0..lon) {
                    val ph = 2 * PI * j / lon
                    v[k++] = (sin(th) * cos(ph)).toFloat()
                    v[k++] = cos(th).toFloat()
                    v[k++] = (sin(th) * sin(ph)).toFloat()
                }
            }
            val ind = ShortArray(lat * lon * 6)
            k = 0
            for (i in 0 until lat) for (j in 0 until lon) {
                val a = (i * (lon + 1) + j).toShort()
                val b = (a + lon + 1).toShort()
                ind[k++] = a; ind[k++] = (a + 1).toShort(); ind[k++] = b
                ind[k++] = (a + 1).toShort(); ind[k++] = (b + 1).toShort(); ind[k++] = b
            }
            idxCount = ind.size
            verts = ByteBuffer.allocateDirect(v.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(v); position(0) }
            idx = ByteBuffer.allocateDirect(ind.size * 2).order(ByteOrder.nativeOrder()).asShortBuffer().apply { put(ind); position(0) }

            val vs = """
                attribute vec3 aPos;
                uniform mat4 uMvp; uniform mat4 uModel; uniform mat4 uNormal;
                varying vec3 vN; varying vec3 vP;
                void main() {
                    vN = mat3(uNormal) * aPos;
                    vP = (uModel * vec4(aPos, 1.0)).xyz;
                    gl_Position = uMvp * vec4(aPos, 1.0);
                }"""
            // 부드러운 장난감 느낌: 그늘을 반쯤만 지게 하고(half-lambert), 가장자리를 살짝 밝힌다
            val fs = """
                precision mediump float;
                uniform vec3 uColor; uniform float uSpec; uniform float uFlat; uniform vec3 uEye;
                varying vec3 vN; varying vec3 vP;
                void main() {
                    if (uFlat > 0.0) { gl_FragColor = vec4(uColor, uFlat); return; }
                    vec3 N = normalize(vN);
                    vec3 L = normalize(vec3(0.45, 0.85, 0.65));
                    vec3 V = normalize(uEye - vP);
                    float nl = dot(N, L) * 0.5 + 0.5;
                    float rim = pow(1.0 - max(dot(N, V), 0.0), 3.0) * 0.22;
                    float sp = pow(max(dot(N, normalize(L + V)), 0.0), 48.0) * uSpec;
                    vec3 c = uColor * (0.52 + 0.56 * nl) + rim + sp;
                    gl_FragColor = vec4(c, 1.0);
                }"""
            prog = GLES20.glCreateProgram()
            for ((type, srcCode) in listOf(GLES20.GL_VERTEX_SHADER to vs, GLES20.GL_FRAGMENT_SHADER to fs)) {
                val s = GLES20.glCreateShader(type)
                GLES20.glShaderSource(s, srcCode)
                GLES20.glCompileShader(s)
                GLES20.glAttachShader(prog, s)
            }
            GLES20.glLinkProgram(prog)
            aPos = GLES20.glGetAttribLocation(prog, "aPos")
            uMvp = GLES20.glGetUniformLocation(prog, "uMvp")
            uModel = GLES20.glGetUniformLocation(prog, "uModel")
            uNormal = GLES20.glGetUniformLocation(prog, "uNormal")
            uColor = GLES20.glGetUniformLocation(prog, "uColor")
            uSpec = GLES20.glGetUniformLocation(prog, "uSpec")
            uFlat = GLES20.glGetUniformLocation(prog, "uFlat")
            uEye = GLES20.glGetUniformLocation(prog, "uEye")
            GLES20.glEnable(GLES20.GL_DEPTH_TEST)
            last = SystemClock.uptimeMillis()
        }

        override fun onSurfaceChanged(gl: GL10?, w: Int, h: Int) {
            GLES20.glViewport(0, 0, w, h)
            val aspect = w.toFloat() / max(1, h)
            // 세로로 긴 화면에서도 캐릭터가 잘리지 않게 시야를 넓힌다
            Matrix.perspectiveM(proj, 0, if (aspect < 1f) 30f / aspect else 30f, aspect, 0.5f, 30f)
            // 긴 귀·모자·폴짝 뛰기까지 화면에 들어오도록 조금 위를 보고 멀리서 잡는다
            Matrix.setLookAtM(view, 0, eye[0], eye[1], eye[2], 0f, 0.42f, 0f, 0f, 1f, 0f)
        }

        override fun onDrawFrame(gl: GL10?) {
            val now = SystemClock.uptimeMillis()
            val dt = (now - last).coerceAtMost(50) / 1000f
            last = now
            if (!grabbed && now >= resumeAt) angle += 38f * dt
            val t = now / 1000f
            // 숨 쉬듯 살짝 오르내리고 통통 눌린다. 톡 누르면 0.6초 동안 폴짝.
            var y = sin(t * 2.2f) * 0.035f
            var squash = 1f + sin(t * 2.2f) * 0.018f
            val hs = hopStart
            if (hs >= 0) {
                val p = (now - hs) / 600f
                if (p >= 1f) hopStart = -1 else {
                    y += 4f * p * (1f - p) * 0.55f
                    squash *= 1f + sin(p * PI.toFloat() * 2f) * 0.07f
                }
            }
            GLES20.glClearColor(clear[0], clear[1], clear[2], 1f)
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
            GLES20.glUseProgram(prog)
            GLES20.glEnableVertexAttribArray(aPos)
            GLES20.glVertexAttribPointer(aPos, 3, GLES20.GL_FLOAT, false, 0, verts)
            GLES20.glUniform3fv(uEye, 1, eye, 0)

            val world = FloatArray(16)
            Matrix.setIdentityM(world, 0)
            Matrix.translateM(world, 0, 0f, y, 0f)
            Matrix.rotateM(world, 0, angle, 0f, 1f, 0f)
            Matrix.scaleM(world, 0, 2f - squash, squash, 2f - squash)
            GLES20.glUniform1f(uFlat, 0f)
            val l = look
            if (l !== built) { parts = build(l); built = l }
            for (p in parts) draw(world, p.t, p.s, p.rotZ, p.color, p.spec)

            // 바닥 그림자: 뛰어오르면 작고 옅어진다
            val lift = (y.coerceAtLeast(0f)) / 0.55f
            val sh = FloatArray(16)
            Matrix.setIdentityM(sh, 0)
            GLES20.glEnable(GLES20.GL_BLEND)
            // 색만 섞고 화면의 투명도 값은 건드리지 않는다(건드리면 그림자 자리가 뒤 화면과 섞여 시커멓게 보인다)
            GLES20.glBlendFuncSeparate(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA, GLES20.GL_ZERO, GLES20.GL_ONE)
            GLES20.glDepthMask(false)
            GLES20.glUniform1f(uFlat, 0.16f * (1f - 0.5f * lift))
            val r = 0.95f * (1f - 0.25f * lift)
            draw(sh, floatArrayOf(0f, -1.06f, 0f), floatArrayOf(r, 0.012f, r * 0.9f), 0f, floatArrayOf(0f, 0f, 0f), 0f)
            GLES20.glDepthMask(true)
            GLES20.glDisable(GLES20.GL_BLEND)
        }

        private val model = FloatArray(16)
        private val mv = FloatArray(16)
        private val mvp = FloatArray(16)
        private val inv = FloatArray(16)
        private val nrm = FloatArray(16)

        private fun draw(world: FloatArray, t: FloatArray, s: FloatArray, rotZ: Float, color: FloatArray, spec: Float) {
            System.arraycopy(world, 0, model, 0, 16)
            Matrix.translateM(model, 0, t[0], t[1], t[2])
            if (rotZ != 0f) Matrix.rotateM(model, 0, rotZ, 0f, 0f, 1f)
            Matrix.scaleM(model, 0, s[0], s[1], s[2])
            Matrix.multiplyMM(mv, 0, view, 0, model, 0)
            Matrix.multiplyMM(mvp, 0, proj, 0, mv, 0)
            // 늘이고 줄인 공에서도 빛이 바르게 지도록: 법선은 모델 행렬의 역전치로 옮긴다
            Matrix.invertM(inv, 0, model, 0)
            Matrix.transposeM(nrm, 0, inv, 0)
            GLES20.glUniformMatrix4fv(uMvp, 1, false, mvp, 0)
            GLES20.glUniformMatrix4fv(uModel, 1, false, model, 0)
            GLES20.glUniformMatrix4fv(uNormal, 1, false, nrm, 0)
            GLES20.glUniform3fv(uColor, 1, color, 0)
            GLES20.glUniform1f(uSpec, spec)
            GLES20.glDrawElements(GLES20.GL_TRIANGLES, idxCount, GLES20.GL_UNSIGNED_SHORT, idx)
        }
    }
}
