package com.myartist.app.shaderlab.effects

import android.graphics.RuntimeShader
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myartist.app.shaderlab.EffectScaffold
import com.myartist.app.shaderlab.rememberCover
import com.myartist.app.shaderlab.rememberShaderTime
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/**
 * 방패.
 *
 * 드론 세 대가 레이저를 쏘고, 커버가 그려진 둥근 방패가 쏘는 쪽으로 움직이며 막는다.
 * 다 막아낸 뒤 방패를 던져 드론을 차례로 맞히고, 돌면서 떨어지는 동안 둥근 방패가 네모난 커버로 바뀐다.
 *
 *  - 뒤 Shader (iLayer = 0): 밤하늘, 도시
 *  - Canvas: 드론, 방패(커버), 파편
 *  - 앞 Shader (iLayer = 1): 레이저, 막는 순간의 섬광, 폭발, 착지 충격파 — 빛은 Shader 가 잘하는 일
 *  - Canvas: 튀는 불꽃
 *
 * 누가 언제 쏘는지는 표([SHOTS])로 정해 두고, 모든 위치를 시간 하나로 계산한다.
 */
private const val SHIELD_SRC = """
uniform float2 iResolution;
uniform float iTime;
uniform float iDp;
uniform float iLayer;      // 0 = 뒤, 1 = 앞
uniform float4 iBeam0;     // 레이저: 시작 x,y → 끝 x,y (px)
uniform float4 iBeam1;
uniform float4 iBeam2;
uniform float3 iBeamI;     // 레이저 세기 0~1
uniform float3 iImpact;    // 막는 자리 x,y 와 세기
uniform float2 iBoom0;     // 드론 자리
uniform float2 iBoom1;
uniform float2 iBoom2;
uniform float3 iBoomT;     // 폭발 뒤 흐른 시간(초). 아직이면 음수
uniform float3 iRing;      // 착지 충격파: x,y 와 흐른 시간

float hash(float2 p) {
    p = fract(p * float2(123.34, 456.21));
    p += dot(p, p + 45.32);
    return fract(p.x * p.y);
}

// 점 p 에서 선분 a-b 까지의 거리
float segDist(float2 p, float2 a, float2 b) {
    float2 pa = p - a;
    float2 ba = b - a;
    return length(pa - ba * clamp(dot(pa, ba) / max(dot(ba, ba), 1.0), 0.0, 1.0));
}

float3 beam(float2 p, float4 b, float power) {
    if (power <= 0.0) { return float3(0.0); }
    float d = segDist(p, b.xy, b.zw) / iDp;
    float flick = 0.85 + 0.15 * sin(iTime * 90.0 + d * 0.3);
    float core = exp(-d * d / 2.5);
    float glow = exp(-d * d / 80.0) * 0.6 + exp(-d / 40.0) * 0.12;
    return (float3(1.0, 0.16, 0.10) * glow + float3(1.0, 0.86, 0.8) * core) * power * flick;
}

float3 boom(float2 p, float2 c, float age) {
    if (age < 0.0 || age > 0.8) { return float3(0.0); }
    float r = length(p - c) / iDp;
    float k = 1.0 - age / 0.8;
    float size = 30.0 + 230.0 * age;
    float fire = exp(-r * r / (size * size)) * k * k;
    float ring = exp(-pow((r - 320.0 * age) / 7.0, 2.0)) * k * 0.6;
    return float3(1.0, 0.55, 0.15) * fire * 1.6 + float3(1.0, 0.9, 0.6) * (fire * fire + ring);
}

half4 main(float2 xy) {
    float W = iResolution.x;
    float H = iResolution.y;

    if (iLayer < 0.5) {
        // ---------- 뒤: 밤하늘과 도시 ----------
        float3 col = mix(float3(0.03, 0.04, 0.10), float3(0.22, 0.10, 0.22), smoothstep(0.2, 0.9, xy.y / H));
        float2 sg = xy / (5.0 * iDp);
        col += float3(0.9) * step(0.992, hash(floor(sg))) * (0.5 + 0.5 * sin(iTime * 2.0 + hash(floor(sg) + 3.0) * 40.0));
        col += float3(0.5, 0.05, 0.05) * exp(-xy.y / (H * 0.25)) * 0.5;               // 드론 쪽의 붉은 기운

        float base = 0.88 * H;
        // 먼 건물
        float fx = xy.x / (24.0 * iDp);
        float fTop = base - (0.06 + 0.12 * hash(float2(floor(fx), 5.0))) * H;
        if (xy.y > fTop) { col = float3(0.10, 0.08, 0.16); }
        // 가까운 건물과 창
        float bx = xy.x / (38.0 * iDp);
        float id = floor(bx);
        float top = base - (0.04 + 0.13 * hash(float2(id, 1.0))) * H;
        if (xy.y > top) {
            col = float3(0.045, 0.05, 0.09);
            float2 wc = float2(fract(bx) * 4.0, (xy.y - top) / (10.0 * iDp));
            float2 wf = fract(wc);
            float lit = step(0.78, hash(float2(id * 7.0 + floor(wc.x), floor(wc.y))));
            col += float3(0.9, 0.72, 0.4) * lit * step(0.25, wf.x) * step(wf.x, 0.75) * step(0.3, wf.y) * step(wf.y, 0.8) * 0.55;
        }
        if (xy.y > base) { col = mix(float3(0.05, 0.05, 0.08), float3(0.02, 0.02, 0.03), (xy.y - base) / (H - base)); }
        // 레이저가 켜지면 주변이 붉게 물든다
        col += float3(0.35, 0.04, 0.03) * (iBeamI.x + iBeamI.y + iBeamI.z) * 0.18;
        return half4(clamp(col, 0.0, 1.0), 1.0);
    }

    // ---------- 앞: 빛 ----------
    float3 rgb = beam(xy, iBeam0, iBeamI.x) + beam(xy, iBeam1, iBeamI.y) + beam(xy, iBeam2, iBeamI.z);

    // 막는 순간의 섬광과 사방으로 뻗는 빛줄기
    float2 di = (xy - iImpact.xy) / iDp;
    float ri = length(di);
    float rays = pow(0.5 + 0.5 * cos(atan(di.y, di.x) * 7.0 + iTime * 30.0), 6.0);
    rgb += (float3(1.0, 0.95, 0.85) * exp(-ri * ri / 420.0) * 1.3
        + float3(1.0, 0.45, 0.15) * (exp(-ri / 60.0) * 0.5 + rays * exp(-ri / 45.0) * 0.7)) * iImpact.z;

    rgb += boom(xy, iBoom0, iBoomT.x) + boom(xy, iBoom1, iBoomT.y) + boom(xy, iBoom2, iBoomT.z);

    // 착지 충격파
    if (iRing.z >= 0.0 && iRing.z < 0.6) {
        float rr = length(xy - iRing.xy) / iDp;
        float k = 1.0 - iRing.z / 0.6;
        rgb += float3(1.0, 0.95, 0.85) * exp(-pow((rr - 90.0 - 520.0 * iRing.z) / 9.0, 2.0)) * k * 0.8;
    }

    float a = clamp(max(rgb.r, max(rgb.g, rgb.b)), 0.0, 1.0);
    return half4(min(rgb, float3(a)), a);
}
"""

private class Shot(val start: Float, val length: Float, val drone: Int)

/** 누가 언제 얼마나 길게 쏘는가. 뒤로 갈수록 빨라지고, 마지막엔 셋이 한꺼번에 쏜다. */
private val SHOTS = listOf(
    Shot(1.2f, 0.3f, 0), Shot(1.9f, 0.3f, 2), Shot(2.6f, 0.3f, 1),
    Shot(3.2f, 0.3f, 0), Shot(3.7f, 0.3f, 2), Shot(4.2f, 0.3f, 1),
    Shot(4.6f, 0.25f, 0), Shot(4.95f, 0.25f, 2), Shot(5.3f, 0.25f, 1),
    Shot(5.9f, 0.7f, 0), Shot(5.9f, 0.7f, 1), Shot(5.9f, 0.7f, 2),
)

private const val T_READY = 1.0f      // 방패가 자리를 잡는 시각
private const val T_WINDUP = 6.7f     // 던지려고 뒤로 당기기 시작
private const val T_THROW = 7.3f      // 던진다
private val T_HIT = floatArrayOf(7.85f, 8.15f, 8.45f)    // 드론을 차례로 맞히는 시각
private const val T_LAND = 10.0f      // 커버가 되어 내려앉는 시각
private const val T_TOTAL = 13.5f

private fun smooth01(a: Float, b: Float, x: Float): Float {
    val t = ((x - a) / (b - a)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

private fun mix(a: Float, b: Float, t: Float) = a + (b - a) * t
private fun mix(a: Offset, b: Offset, t: Float) = Offset(mix(a.x, b.x, t), mix(a.y, b.y, t))

/** 드론. 가운데가 원점. charge = 쏘기 직전 눈이 달아오른 정도. */
private fun DrawScope.drawDrone(c: Offset, s: Float, charge: Float) {
    val body = Path().apply {
        moveTo(c.x - 1.0f * s, c.y)
        lineTo(c.x - 0.55f * s, c.y - 0.55f * s)
        lineTo(c.x + 0.55f * s, c.y - 0.55f * s)
        lineTo(c.x + 1.0f * s, c.y)
        lineTo(c.x + 0.5f * s, c.y + 0.6f * s)
        lineTo(c.x - 0.5f * s, c.y + 0.6f * s)
        close()
    }
    for (sign in listOf(-1f, 1f)) {
        val fin = Path().apply {
            moveTo(c.x + sign * 0.9f * s, c.y - 0.1f * s)
            lineTo(c.x + sign * 1.9f * s, c.y - 0.5f * s)
            lineTo(c.x + sign * 1.6f * s, c.y + 0.25f * s)
            close()
        }
        drawPath(fin, Color(0xFF2A2F3D))
    }
    drawPath(body, Color(0xFF3A4152))
    drawPath(body, Color(0xFF8A93A8), style = Stroke(s * 0.07f))
    val eye = Offset(c.x, c.y + 0.12f * s)
    drawCircle(
        Brush.radialGradient(
            listOf(Color(0xFFFF4A3A).copy(alpha = 0.35f + 0.65f * charge), Color.Transparent),
            center = eye, radius = s * (0.9f + 1.6f * charge),
        ),
        s * (0.9f + 1.6f * charge), eye,
    )
    drawCircle(Color(0xFFFF3B2F), s * 0.24f, eye)
    drawCircle(Color(0xFFFFD0C0), s * (0.09f + 0.1f * charge), eye)
}

/**
 * 방패 = 커버. morph 0 이면 금속 테를 두른 둥근 방패, 1 이면 모서리만 둥근 네모난 커버.
 * hit = 레이저를 막는 중이면 1 (표면이 달아오른다).
 */
private fun DrawScope.drawShield(
    image: ImageBitmap, center: Offset, diameter: Float, degrees: Float, morph: Float, hit: Float, dp: Float,
) {
    rotate(degrees, pivot = center) {
        val r = diameter / 2f
        val corner = CornerRadius(mix(r, 16f * dp, morph))
        val topLeft = Offset(center.x - r, center.y - r)
        val path = Path().apply { addRoundRect(RoundRect(Rect(topLeft, Size(diameter, diameter)), corner)) }
        clipPath(path) {
            drawImage(
                image,
                dstOffset = IntOffset(topLeft.x.roundToInt(), topLeft.y.roundToInt()),
                dstSize = IntSize(diameter.roundToInt(), diameter.roundToInt()),
            )
            if (hit > 0f) {
                drawCircle(
                    Brush.radialGradient(
                        listOf(Color.White.copy(alpha = 0.75f * hit), Color(0xFFFF6A3A).copy(alpha = 0.25f * hit), Color.Transparent),
                        center = center, radius = r,
                    ),
                    r, center,
                )
            }
        }
        val rim = 1f - morph
        if (rim > 0.01f) {
            drawRoundRect(
                Brush.sweepGradient(
                    listOf(
                        Color(0xFFE8ECF4), Color(0xFF6C7689), Color(0xFFF7F9FC),
                        Color(0xFF596274), Color(0xFFCBD2DF), Color(0xFFE8ECF4),
                    ),
                    center,
                ),
                topLeft, Size(diameter, diameter), corner, alpha = rim, style = Stroke(9f * dp),
            )
            val inset = 6f * dp
            drawRoundRect(
                Color.Black.copy(alpha = 0.4f * rim),
                Offset(topLeft.x + inset, topLeft.y + inset),
                Size(diameter - 2f * inset, diameter - 2f * inset),
                CornerRadius((corner.x - inset).coerceAtLeast(0f)),
                style = Stroke(1.5f * dp),
            )
        }
    }
}

@Composable
fun ShieldScreen(onBack: () -> Unit) {
    val cover = rememberCover()
    val coverImage = remember(cover) { cover.asImageBitmap() }
    val time by rememberShaderTime()
    val back = remember { RuntimeShader(SHIELD_SRC) }
    val front = remember { RuntimeShader(SHIELD_SRC) }
    val coverSide = 240.dp
    // 파편과 불꽃에 쓸 난수표. 매번 같은 값이라 시간만으로 같은 장면이 다시 나온다.
    val rnd = remember { Random(31).let { r -> FloatArray(256) { r.nextFloat() } } }

    EffectScaffold(title = "방패", onBack = onBack) {
        Box(
            Modifier
                .fillMaxSize()
                .drawBehind {
                    val t = time % T_TOTAL
                    val w = size.width
                    val h = size.height
                    val dp = density
                    val guard = Offset(w / 2f, h * 0.62f)          // 막을 때의 방패 자리
                    val rest = Offset(w / 2f, h * 0.46f)           // 커버가 내려앉는 자리
                    val droneBase = listOf(Offset(w * 0.2f, h * 0.17f), Offset(w * 0.5f, h * 0.12f), Offset(w * 0.8f, h * 0.17f))
                    val drones = droneBase.mapIndexed { k, p ->
                        Offset(p.x + sin(t * 1.3f + k * 2f) * 8f * dp, p.y + cos(t * 1.7f + k * 3f) * 6f * dp)
                    }

                    // --- 드론별 레이저 세기와 달아오른 정도 ---
                    val power = FloatArray(3)
                    val charge = FloatArray(3)
                    for (s in SHOTS) {
                        if (t >= s.start && t < s.start + s.length) power[s.drone] = 1f
                        if (t < s.start) charge[s.drone] = maxOf(charge[s.drone], smooth01(s.start - 0.3f, s.start, t))
                        else if (t < s.start + s.length) charge[s.drone] = 1f
                    }

                    // --- 방패의 위치·크기·각도·모양 ---
                    var pos: Offset
                    var diameter = 200f * dp
                    var degrees = 0f
                    var morph = 0f
                    if (t < T_THROW) {
                        // 쏘는 드론 쪽으로 몸을 틀어 막고, 맞는 순간 뒤로 밀린다
                        var dx = 0f
                        var dy = 0f
                        var lean = 0f
                        for (s in SHOTS) {
                            val wgt = smooth01(s.start - 0.25f, s.start, t) * (1f - smooth01(s.start + s.length, s.start + s.length + 0.25f, t))
                            val side = droneBase[s.drone].x - guard.x
                            dx += wgt * side * 0.22f
                            dy -= wgt * 14f * dp
                            lean += wgt * (side / w) * 30f
                            if (t > s.start) dy += 9f * dp * exp(-(t - s.start) * 8f)
                        }
                        val rise = 1f - (1f - (t / T_READY).coerceIn(0f, 1f)).let { it * it * it }
                        val wind = smooth01(T_WINDUP, T_THROW, t)
                        pos = Offset(
                            guard.x + dx - 34f * dp * wind,
                            mix(h * 1.15f, guard.y, rise) + dy + 40f * dp * wind,
                        )
                        degrees = lean - 50f * wind
                        diameter *= 1f + 0.06f * power.max()
                    } else if (t < T_HIT[2]) {
                        // 던진 방패가 드론을 차례로 맞힌다
                        val from = Offset(guard.x - 34f * dp, guard.y + 40f * dp)
                        val stops = listOf(from, droneBase[0], droneBase[1], droneBase[2])
                        val times = floatArrayOf(T_THROW, T_HIT[0], T_HIT[1], T_HIT[2])
                        var i = 0
                        while (i < 2 && t >= times[i + 1]) i++
                        pos = mix(stops[i], stops[i + 1], (t - times[i]) / (times[i + 1] - times[i]))
                        diameter = mix(200f, 95f, smooth01(T_THROW, T_HIT[0], t)) * dp
                        degrees = -50f + (t - T_THROW) * 1500f
                    } else if (t < T_LAND) {
                        // 돌면서 떨어지는 동안 방패가 커버로 바뀐다
                        val u = (t - T_HIT[2]) / (T_LAND - T_HIT[2])
                        val ctrl = Offset(w * 0.95f, h * 0.0f)
                        val a = mix(droneBase[2], ctrl, u)
                        val b = mix(ctrl, rest, u)
                        pos = mix(a, b, u)
                        diameter = mix(95f * dp, coverSide.toPx(), smooth01(0f, 1f, u))
                        degrees = 1080f * (1f - u) * (1f - u)
                        morph = smooth01(0.4f, 0.95f, u)
                    } else {
                        val since = t - T_LAND
                        pos = rest
                        diameter = coverSide.toPx() * (1f + 0.06f * exp(-since * 6f) * sin(since * 22f))
                        morph = 1f
                    }

                    // --- 뒤 Shader ---
                    fun setCommon(sh: RuntimeShader, layer: Float) {
                        sh.setFloatUniform("iResolution", w, h)
                        sh.setFloatUniform("iTime", time)
                        sh.setFloatUniform("iDp", dp)
                        sh.setFloatUniform("iLayer", layer)
                        for (k in 0..2) {
                            sh.setFloatUniform("iBeam$k", drones[k].x, drones[k].y + 4f * dp, pos.x, pos.y)
                            sh.setFloatUniform("iBoom$k", droneBase[k].x, droneBase[k].y)
                        }
                        sh.setFloatUniform("iBeamI", power[0], power[1], power[2])
                        sh.setFloatUniform("iImpact", pos.x, pos.y, power.max())
                        sh.setFloatUniform(
                            "iBoomT",
                            if (t >= T_HIT[0]) t - T_HIT[0] else -1f,
                            if (t >= T_HIT[1]) t - T_HIT[1] else -1f,
                            if (t >= T_HIT[2]) t - T_HIT[2] else -1f,
                        )
                        sh.setFloatUniform("iRing", rest.x, rest.y, if (t >= T_LAND) t - T_LAND else -1f)
                    }
                    setCommon(back, 0f)
                    drawRect(ShaderBrush(back))

                    // --- 드론과 파편 ---
                    for (k in 0..2) {
                        if (t < T_HIT[k]) {
                            drawDrone(drones[k], 20f * dp, charge[k])
                        } else {
                            val age = t - T_HIT[k]
                            if (age < 1.1f) {
                                for (j in 0 until 12) {
                                    val ang = rnd[k * 40 + j] * 2f * PI.toFloat()
                                    val speed = (120f + 380f * rnd[k * 40 + j + 14]) * dp
                                    val px = droneBase[k].x + cos(ang) * speed * age
                                    val py = droneBase[k].y + sin(ang) * speed * age + 380f * dp * age * age
                                    val sz = (3f + 6f * rnd[k * 40 + j + 28]) * dp
                                    rotate(age * 600f * (rnd[k * 40 + j] - 0.5f), pivot = Offset(px, py)) {
                                        drawRect(
                                            Color(0xFF596274).copy(alpha = 1f - age / 1.1f),
                                            Offset(px - sz / 2f, py - sz / 2f), Size(sz, sz * 0.6f),
                                        )
                                    }
                                }
                            }
                        }
                    }

                    drawShield(coverImage, pos, diameter, degrees, morph, power.max(), dp)

                    // --- 앞 Shader: 레이저·섬광·폭발·충격파 ---
                    setCommon(front, 1f)
                    drawRect(ShaderBrush(front))

                    // --- 막을 때 튀는 불꽃 ---
                    for ((si, s) in SHOTS.withIndex()) {
                        val count = (s.length / 0.025f).toInt()
                        for (j in 0 until count) {
                            val age = t - (s.start + j * 0.025f)
                            if (age < 0f || age > 0.45f) continue
                            val seed = (si * 37 + j * 3) % 250
                            val toward = droneBase[s.drone] - guard
                            val baseAng = kotlin.math.atan2(toward.y, toward.x)
                            val ang = baseAng + (rnd[seed] - 0.5f) * 2.6f
                            val speed = (160f + 330f * rnd[seed + 1]) * dp
                            val x = guard.x + (pos.x - guard.x) + cos(ang) * speed * age
                            val y = pos.y + sin(ang) * speed * age + 500f * dp * age * age
                            val tail = 0.03f
                            val x0 = x - cos(ang) * speed * tail
                            val y0 = y - (sin(ang) * speed + 1000f * dp * age) * tail
                            drawLine(
                                Color(0xFFFFE0A0).copy(alpha = 1f - age / 0.45f),
                                Offset(x0, y0), Offset(x, y), 2f * dp, StrokeCap.Round,
                            )
                        }
                    }

                    // 한 바퀴의 처음과 끝을 잇는다
                    val veil = (1f - smooth01(0f, 0.4f, t)) + smooth01(T_TOTAL - 0.6f, T_TOTAL, t)
                    if (veil > 0f) drawRect(Color.Black.copy(alpha = veil.coerceAtMost(1f)))
                },
        )
        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .offset(y = coverSide / 2 + 34.dp)
                .graphicsLayer {
                    val t = time % T_TOTAL
                    alpha = smooth01(T_LAND + 0.5f, T_LAND + 1.2f, t) * (1f - smooth01(T_TOTAL - 0.9f, T_TOTAL - 0.4f, t))
                },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("SCENEDROME", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Text("RESCENE", color = Color.White.copy(alpha = 0.75f), fontSize = 15.sp)
        }
    }
}
