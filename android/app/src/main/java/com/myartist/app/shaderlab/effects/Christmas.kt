package com.myartist.app.shaderlab.effects

import android.graphics.RuntimeShader
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myartist.app.shaderlab.EffectScaffold
import com.myartist.app.shaderlab.rememberCover
import com.myartist.app.shaderlab.rememberShaderTime
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan
import kotlin.random.Random
import kotlinx.coroutines.launch

/**
 * 크리스마스.
 *
 * 배경과 전구는 Shader 로, 커버에 쌓이는 눈은 Kotlin 에서 실제로 계산해 Canvas 로 그린다.
 * 눈이 "어디에 닿았는지, 얼마나 쌓였는지"를 알아야 하는데 Shader 안의 값은 Kotlin 으로 돌아오지 않기 때문이다.
 *
 *  - 뒤 Shader (iLayer = 0): 밤하늘, 색색의 흐린 불빛(bokeh), 나무, 눈밭, 멀리 내리는 눈
 *  - 커버 (원본 그대로, 기울이기만)
 *  - 쌓인 눈 (Canvas): 윗변을 48칸으로 나눠 칸마다 높이를 기억한다 → [SnowSim]
 *  - 앞 Shader (iLayer = 1): 전구 줄
 *  - 가까이 내리는 눈송이와 떨어지는 눈 조각 (Canvas)
 */
private const val CHRISTMAS_SRC = """
uniform float2 iResolution;
uniform float iTime;
uniform float iDp;
uniform float iLayer;       // 0 = 뒤, 1 = 앞
uniform float3 iCoverRect;  // 커버: 왼쪽, 위, 한 변 (px)

float hash(float2 p) {
    p = fract(p * float2(123.34, 456.21));
    p += dot(p, p + 45.32);
    return fract(p.x * p.y);
}

// 빨강, 금색, 초록, 파랑
float3 pal(float k) {
    if (k < 1.0) { return float3(1.0, 0.22, 0.2); }
    if (k < 2.0) { return float3(1.0, 0.78, 0.3); }
    if (k < 3.0) { return float3(0.25, 0.95, 0.45); }
    return float3(0.35, 0.65, 1.0);
}

// 눈 한 겹. cell = 눈송이 사이 간격(px), speed = 떨어지는 빠르기(px/초).
float snow(float2 xy, float cell, float speed, float seed) {
    float sway = sin(xy.y / (cell * 3.0) + iTime * 0.6 + seed) * cell * 0.3;
    float2 g = float2(xy.x + sway, xy.y - iTime * speed) / cell;
    float2 id = floor(g) + seed;
    if (hash(id) < 0.45) { return 0.0; }
    float2 f = fract(g) - 0.5 - (float2(hash(id + 3.1), hash(id + 7.7)) - 0.5) * 0.6;
    float r = 0.06 + 0.10 * hash(id + 11.3);
    return 1.0 - smoothstep(r * 0.4, r, length(f));
}

// 흐린 불빛 한 겹.
float3 bokeh(float2 xy, float cell, float seed) {
    float2 g = xy / cell + seed;
    float2 id = floor(g);
    float h = hash(id + seed);
    if (h < 0.45) { return float3(0.0); }
    float2 f = fract(g) - 0.5 - (float2(hash(id + 3.1), hash(id + 7.7)) - 0.5) * 0.4;
    float rr = 0.14 + 0.14 * hash(id + 11.3);
    float d = length(f);
    float disc = (1.0 - smoothstep(rr * 0.9, rr, d)) * (0.6 + 0.4 * smoothstep(rr * 0.5, rr, d));
    float tw = 0.6 + 0.4 * sin(iTime * (0.5 + hash(id + 5.5)) + h * 40.0);
    return pal(floor(hash(id + 9.9) * 4.0)) * disc * tw * 0.22;
}

// 세 단으로 된 나무. 안쪽이면 1.
float tree(float2 p, float2 base, float hgt) {
    float y = (base.y - p.y) / hgt;
    if (y < 0.0 || y > 1.0) { return 0.0; }
    float tier = fract(y * 3.0);
    float wid = (1.0 - y) * 0.38 * hgt * (0.55 + 0.45 * (1.0 - tier));
    return 1.0 - step(wid, abs(p.x - base.x));
}

half4 main(float2 xy) {
    float W = iResolution.x;
    float H = iResolution.y;
    float xn = xy.x / W;
    float2 cc = iCoverRect.xy + iCoverRect.z * 0.5;

    if (iLayer < 0.5) {
        // ---------- 뒤 ----------
        float3 col = mix(float3(0.02, 0.05, 0.13), float3(0.12, 0.06, 0.12), xy.y / H);
        float2 dc = (xy - cc) / W;
        col += float3(1.0, 0.55, 0.22) * exp(-dot(dc, dc) * 4.0) * 0.28;      // 커버 뒤의 따뜻한 빛
        col += bokeh(xy, 92.0 * iDp, 1.7) + bokeh(xy, 150.0 * iDp, 6.3);
        col += float3(0.9, 0.95, 1.0) * snow(xy, 26.0 * iDp, 40.0 * iDp, 2.0) * 0.5;

        float ground = H - (78.0 + 18.0 * sin(xn * 5.0 + 1.0) + 9.0 * sin(xn * 11.0)) * iDp;
        float2 b1 = float2(0.13 * W, ground + 14.0 * iDp);
        float2 b2 = float2(0.89 * W, ground + 14.0 * iDp);
        float tr = max(tree(xy, b1, 170.0 * iDp), tree(xy, b2, 230.0 * iDp));
        col = mix(col, float3(0.03, 0.13, 0.09), tr);
        // 나무에 달린 작은 불빛
        float2 tg = xy / (22.0 * iDp);
        float2 tid = floor(tg);
        float th = hash(tid + 21.0);
        float td = length(fract(tg) - 0.5);
        float lamp = (1.0 - smoothstep(0.08, 0.22, td)) * step(0.55, th)
            * (0.5 + 0.5 * sin(iTime * 3.0 + th * 50.0));
        col += pal(floor(hash(tid + 4.0) * 4.0)) * lamp * tr;

        if (xy.y > ground) {
            float depth = (xy.y - ground) / (H - ground);
            col = mix(float3(0.62, 0.70, 0.86), float3(0.30, 0.36, 0.55), depth);
            float2 sg = xy / (7.0 * iDp);
            float sh = hash(floor(sg) + 13.0);
            col += float3(1.0) * step(0.93, sh) * (1.0 - smoothstep(0.08, 0.3, length(fract(sg) - 0.5)))
                * (0.5 + 0.5 * sin(iTime * 2.0 + sh * 90.0)) * 0.7;                 // 눈밭의 반짝임
        }
        col += float3(0.9, 0.95, 1.0) * snow(xy, 44.0 * iDp, 70.0 * iDp, 5.0) * 0.7;
        return half4(clamp(col, 0.0, 1.0), 1.0);
    }

    // ---------- 앞 ----------
    float3 rgb = float3(0.0);
    float al = 0.0;

    // 전구 줄 두 가닥
    for (int s = 0; s < 2; s++) {
        float fs = float(s);
        float y0 = (100.0 + fs * 22.0) * iDp;
        float sag = (34.0 + fs * 40.0) * iDp;
        float k = 2.0 * xn - 1.0;
        float wy = y0 + sag * (1.0 - k * k);
        float wire = (1.0 - smoothstep(0.6 * iDp, 1.6 * iDp, abs(xy.y - wy))) * 0.7;
        rgb += float3(0.05, 0.07, 0.05) * wire * (1.0 - al);
        al += wire * (1.0 - al);
        for (int i = 0; i < 9; i++) {
            float fi = float(i);
            float bxn = (fi + 0.25 + 0.5 * fs) / 9.0;
            float bk = 2.0 * bxn - 1.0;
            float2 b = float2(bxn * W, y0 + sag * (1.0 - bk * bk) + 7.0 * iDp);
            float d = length(xy - b) / iDp;
            float idx = fi + fs * 5.0;
            float3 c = pal(mod(idx, 4.0));
            float tw = 0.6 + 0.4 * sin(iTime * 2.2 + idx * 2.4);
            float glow = exp(-d * d / 324.0) * 0.55 * tw;
            rgb += c * glow;
            float core = 1.0 - smoothstep(4.0, 6.0, d);
            rgb = mix(rgb, mix(c, float3(1.0), 0.5 * tw), core);
            al = max(al, core);
        }
    }

    al = clamp(max(al, max(rgb.r, max(rgb.g, rgb.b))), 0.0, 1.0);
    return half4(min(rgb, float3(al)), al);
}
"""

private const val COLUMNS = 48           // 커버 윗변을 나눈 칸 수
private const val FLAKES = 80
private const val REPOSE = 0.20f         // 안식각(radian, 약 11도): 눈 더미가 버틸 수 있는 가장 가파른 비탈

private class Flake(var x: Float, var y: Float, var vy: Float, var r: Float, var phase: Float)
private class Debris(var x: Float, var y: Float, var vx: Float, var vy: Float, var r: Float, var age: Float = 0f)

/**
 * 커버 위의 눈. 단위는 모두 px.
 *
 *  - 눈송이가 커버 윗변(이미 쌓인 눈 위)에 닿으면 그 칸과 양옆 칸의 높이가 올라간다. 커버 밖의 눈송이는 그냥 지나간다.
 *  - 더미는 안식각(약 11도)보다 가파르게 서 있지 못한다. 그보다 가파른 곳은 옆으로 무너진다.
 *    그래서 가운데가 높은 더미가 되고, 다 차면 새로 내린 만큼 양 끝에서 넘쳐 떨어진다.
 *  - 커버가 기울면 같은 법칙으로 낮은 쪽이 먼저 무너진다. 안식각보다 더 기울면 통째로 흘러내린다.
 *  - 빠르게 흔들면 그 순간 눈이 튕겨 나간다.
 */
private class SnowSim {
    val heights = FloatArray(COLUMNS)
    val flakes = ArrayList<Flake>()
    val debris = ArrayList<Debris>()
    private val rnd = Random(24)
    private val spill = FloatArray(2)      // 왼쪽·오른쪽 모서리에서 떨어지려고 모인 눈
    private var lastTime = -1f
    private var lastTilt = 0f

    fun step(
        time: Float, w: Float, h: Float, dp: Float,
        left: Float, top: Float, side: Float,
        tiltDeg: Float,       // 화면에서 커버가 기운 각도
        slopeDeg: Float,      // 눈이 느끼는 기울기 (커버 각도 + 휴대폰 기울기)
    ) {
        val dt = if (lastTime < 0f) 0f else (time - lastTime).coerceIn(0f, 0.05f)
        lastTime = time
        if (flakes.isEmpty()) {
            repeat(FLAKES) { flakes += newFlake(w, dp, rnd.nextFloat() * h) }
        }
        if (dt == 0f) return

        val theta = tiltDeg * (PI.toFloat() / 180f)
        val cs = cos(theta)
        val sn = sin(theta)
        val cx = left + side / 2f
        val cy = top + side / 2f
        val colW = side / COLUMNS
        val maxH = 70f * dp        // 안전장치일 뿐, 실제 높이는 아래 2)의 비탈 법칙이 정한다

        // 커버 기준 좌표(윗변 위의 한 점) → 화면 좌표
        fun screenX(lx: Float, ly: Float) = cx + (lx - side / 2f) * cs - (ly - side / 2f) * sn
        fun screenY(lx: Float, ly: Float) = cy + (lx - side / 2f) * sn + (ly - side / 2f) * cs
        // 커버에서 떨어져 나온 눈을 잔 가루 여러 개로 내보낸다
        fun throwOff(lx: Float, area: Float, vx: Float, vy: Float, scatter: Float) {
            val col = (lx / colW).toInt().coerceIn(0, COLUMNS - 1)
            val count = (area / 28f).toInt().coerceIn(1, 10)
            repeat(count) {
                if (debris.size > 500) return
                val ly = -heights[col] * rnd.nextFloat()
                val jx = lx + (rnd.nextFloat() - 0.5f) * colW * 2f
                debris += Debris(
                    screenX(jx, ly), screenY(jx, ly),
                    vx + (rnd.nextFloat() - 0.5f) * scatter,
                    vy + (rnd.nextFloat() - 0.5f) * scatter,
                    (1.4f + 2.2f * rnd.nextFloat()) * dp,
                )
            }
        }

        // 1) 눈송이: 떨어지다가 커버 윗변에 닿으면 쌓인다
        for (f in flakes) {
            f.y += f.vy * dt
            f.x += sin(time * 1.1f + f.phase) * 18f * dp * dt
            val rx = f.x - cx
            val ry = f.y - cy
            val lx = rx * cs + ry * sn + side / 2f
            val ly = -rx * sn + ry * cs + side / 2f
            var landed = false
            if (lx > 0f && lx < side) {
                val col = (lx / colW).toInt().coerceIn(0, COLUMNS - 1)
                val surface = -heights[col]
                if (ly >= surface - f.r * 0.3f && ly <= surface + 16f * dp) {
                    // 눈송이 하나가 보태는 양. 실제 넓이보다 크게 잡아야 20초쯤에 도톰해진다.
                    val area = PI.toFloat() * f.r * f.r * 0.9f
                    var sum = 0f
                    for (k in -3..3) if (col + k in 0 until COLUMNS) sum += exp(-k * k / 3f)
                    for (k in -3..3) {
                        val j = col + k
                        if (j in 0 until COLUMNS) {
                            heights[j] = (heights[j] + area * exp(-k * k / 3f) / sum / colW).coerceAtMost(maxH)
                        }
                    }
                    landed = true
                }
            }
            if (landed || f.y > h + 20f * dp) {
                val n = newFlake(w, dp, -rnd.nextFloat() * 120f * dp)
                f.x = n.x; f.y = n.y; f.vy = n.vy; f.r = n.r; f.phase = n.phase
            }
        }

        // 2) 눈 더미는 일정한 비탈(안식각)보다 가파르게 서 있지 못한다.
        //    옆 칸보다 그 이상 높으면 넘치는 만큼 옆으로 무너지고, 끝 칸에서는 밖으로 떨어진다.
        //    커버가 기울면 낮은 쪽으로는 덜 버티고 높은 쪽으로는 더 버틴다. 안식각보다 더 기울면 통째로 흘러내린다.
        val slopeRad = slopeDeg * (PI.toFloat() / 180f)
        val dropRight = colW * tan((REPOSE - slopeRad).coerceIn(-1.2f, 1.2f))   // 오른쪽 칸보다 이만큼까지만 높을 수 있다
        val dropLeft = colW * tan((REPOSE + slopeRad).coerceIn(-1.2f, 1.2f))
        // 눈은 서로 뭉치므로 가장자리에서도 어느 높이까지는 벽처럼 버틴다. 그쪽으로 기울수록 덜 버틴다.
        val holdRight = 10f * dp * (1f - slopeRad / REPOSE).coerceIn(0f, 1.5f)
        val holdLeft = 10f * dp * (1f + slopeRad / REPOSE).coerceIn(0f, 1.5f)
        val rate = (14f * dt).coerceAtMost(0.5f)
        repeat(3) {
            for (i in 0 until COLUMNS) {
                val right = if (i < COLUMNS - 1) heights[i + 1] else 0f
                val overR = heights[i] - right - if (i < COLUMNS - 1) dropRight else holdRight
                if (overR > 0f) {
                    val move = minOf(overR * rate, heights[i])
                    heights[i] -= move
                    if (i < COLUMNS - 1) heights[i + 1] += move else spill[1] += move * colW
                }
                val leftH = if (i > 0) heights[i - 1] else 0f
                val overL = heights[i] - leftH - if (i > 0) dropLeft else holdLeft
                if (overL > 0f) {
                    val move = minOf(overL * rate, heights[i])
                    heights[i] -= move
                    if (i > 0) heights[i - 1] += move else spill[0] += move * colW
                }
            }
        }
        // 뾰족한 꼭대기만 살짝 둥글린다
        val d = (4f * dt).coerceAtMost(0.25f)
        var prev = heights[0]
        for (i in 0 until COLUMNS) {
            val cur = heights[i]
            val next = if (i < COLUMNS - 1) heights[i + 1] else cur
            heights[i] = cur + d * (prev + next - 2f * cur)
            prev = cur
        }

        // 3) 끝에서 넘친 눈은 가루가 되어 떨어진다. 기운 쪽으로는 미끄러지던 힘만큼 더 멀리 나간다.
        //    가만히 있을 때는 조금씩 모였다가 한 번씩 덩어리로 떨어지고, 기울었을 때는 줄줄 흐른다.
        val release = if (abs(slopeDeg) < 3f) 220f else 24f
        for (edge in 0..1) {
            if (spill[edge] > release) {
                val dir = if (edge == 0) -1f else 1f
                val push = (25f + 260f * (dir * sin(slopeRad)).coerceAtLeast(0f)) * dp
                throwOff(if (edge == 0) 1f else side - 1f, spill[edge], dir * push * cs, dir * push * sn, 14f * dp)
                spill[edge] = 0f
            }
        }

        // 4) 빠르게 흔들면 그 순간 눈이 튕겨 나간다
        val omega = (slopeDeg - lastTilt) / dt                  // 초당 몇 도 도는가
        lastTilt = slopeDeg
        val loosen = ((abs(omega) - 140f) / 500f).coerceIn(0f, 1f)
        if (loosen > 0f) {
            val omegaRad = omega * (PI.toFloat() / 180f)
            var bucket = 0f
            for (i in 0 until COLUMNS) {
                val lost = heights[i] * (loosen * 9f * dt).coerceAtMost(1f)
                heights[i] -= lost
                bucket += lost * colW
                if (bucket > 70f) {
                    val lx = (i + 0.5f) * colW
                    val sx = screenX(lx, -heights[i]) - cx
                    val sy = screenY(lx, -heights[i]) - cy
                    throwOff(
                        lx, bucket,
                        -sy * omegaRad * 0.35f,
                        sx * omegaRad * 0.35f - (20f + 50f * rnd.nextFloat()) * dp,
                        50f * dp,
                    )
                    bucket = 0f
                }
            }
        }

        // 5) 떨어지는 눈 조각
        val it = debris.iterator()
        while (it.hasNext()) {
            val p = it.next()
            p.age += dt
            p.vy += 420f * dp * dt
            p.vx *= 1f - (1.5f * dt).coerceAtMost(1f)           // 가루라 옆으로는 금방 힘이 빠진다
            p.x += p.vx * dt
            p.y += p.vy * dt
            if (p.age > 1.6f || p.y > h + 40f * dp) it.remove()
        }
    }

    private fun newFlake(w: Float, dp: Float, y: Float) = Flake(
        x = (rnd.nextFloat() * 1.2f - 0.1f) * w,
        y = y,
        vy = (90f + 80f * rnd.nextFloat()) * dp,
        r = (2.8f + 3.7f * rnd.nextFloat()) * dp,
        phase = rnd.nextFloat() * 6.28f,
    )
}

@Composable
fun ChristmasScreen(onBack: () -> Unit) {
    val cover = rememberCover()
    val coverImage = remember(cover) { cover.asImageBitmap() }
    val time by rememberShaderTime()
    val back = remember { RuntimeShader(CHRISTMAS_SRC) }
    val front = remember { RuntimeShader(CHRISTMAS_SRC) }
    val sim = remember { SnowSim() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val coverSide = 230.dp
    val coverLift = 40.dp      // 화면 가운데보다 이만큼 위에 둔다

    val tilt = remember { Animatable(0f) }                      // 손가락으로 기울인 각도(도)
    var deviceRoll by remember { mutableFloatStateOf(0f) }      // 휴대폰이 좌우로 기운 각도(도)

    DisposableEffect(Unit) {
        val manager = context.getSystemService(SensorManager::class.java)
        val sensor = manager?.getDefaultSensor(Sensor.TYPE_GRAVITY)
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                // 중력 가운데 화면 가로 방향으로 걸리는 몫만 본다. 오른쪽이 내려가면 +.
                // 세워 들었든 책상에 눕혔든, 좌우로 기울지 않았으면 0 이다.
                val along = (-event.values[0] / SensorManager.GRAVITY_EARTH).coerceIn(-1f, 1f)
                deviceRoll = (asin(along) * (180f / PI.toFloat())).coerceIn(-45f, 45f)
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        if (sensor != null) manager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_GAME)
        onDispose { manager?.unregisterListener(listener) }
    }

    EffectScaffold(title = "크리스마스", onBack = onBack) {
        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectDragGestures(
                        onDrag = { _, drag ->
                            scope.launch { tilt.snapTo((tilt.value + drag.x * 0.08f).coerceIn(-28f, 28f)) }
                        },
                        onDragEnd = {
                            scope.launch { tilt.animateTo(0f, spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessLow)) }
                        },
                        onDragCancel = { scope.launch { tilt.animateTo(0f) } },
                    )
                }
                .drawBehind {
                    val side = coverSide.toPx()
                    val left = (size.width - side) / 2f
                    val top = size.height / 2f - coverLift.toPx() - side / 2f
                    val degrees = tilt.value
                    val pivot = Offset(left + side / 2f, top + side / 2f)

                    sim.step(time, size.width, size.height, density, left, top, side, degrees, degrees + deviceRoll)

                    back.setFloatUniform("iResolution", size.width, size.height)
                    back.setFloatUniform("iTime", time)
                    back.setFloatUniform("iDp", density)
                    back.setFloatUniform("iLayer", 0f)
                    back.setFloatUniform("iCoverRect", left, top, side)
                    drawRect(ShaderBrush(back))

                    rotate(degrees, pivot = pivot) {
                        // 커버 원본은 그대로. 기울이기만 한다.
                        val coverPath = Path().apply {
                            addRoundRect(
                                RoundRect(Rect(left, top, left + side, top + side), CornerRadius(14.dp.toPx())),
                            )
                        }
                        clipPath(coverPath) {
                            drawImage(
                                coverImage,
                                dstOffset = IntOffset(left.roundToInt(), top.roundToInt()),
                                dstSize = IntSize(side.roundToInt(), side.roundToInt()),
                            )
                        }

                        // 쌓인 눈: 칸마다의 높이를 부드러운 곡선으로 이어 채운다
                        val hs = sim.heights
                        if (hs.max() > 0.5f) {
                            val colW = side / COLUMNS
                            val base = top + 2.dp.toPx()
                            val snowPath = Path().apply {
                                moveTo(left, base)
                                var px = left
                                var py = top
                                lineTo(px, py)
                                for (i in 0 until COLUMNS) {
                                    val x = left + (i + 0.5f) * colW
                                    val y = top - hs[i]
                                    quadraticBezierTo(px, py, (px + x) / 2f, (py + y) / 2f)
                                    px = x
                                    py = y
                                }
                                quadraticBezierTo(px, py, left + side, top)
                                lineTo(left + side, base)
                                close()
                            }
                            drawPath(
                                snowPath,
                                Brush.verticalGradient(
                                    listOf(Color.White, Color(0xFFC7D6F3)),
                                    startY = top - 30.dp.toPx(),
                                    endY = base,
                                ),
                            )
                        }
                    }

                    front.setFloatUniform("iResolution", size.width, size.height)
                    front.setFloatUniform("iTime", time)
                    front.setFloatUniform("iDp", density)
                    front.setFloatUniform("iLayer", 1f)
                    front.setFloatUniform("iCoverRect", left, top, side)
                    drawRect(ShaderBrush(front))

                    for (f in sim.flakes) drawCircle(Color.White.copy(alpha = 0.9f), f.r, Offset(f.x, f.y))
                    for (p in sim.debris) {
                        val fade = (1f - p.age / 1.6f).coerceIn(0f, 1f)
                        drawCircle(Color.White.copy(alpha = 0.85f * fade), p.r, Offset(p.x, p.y))
                    }
                },
        )
        Text(
            "Merry Christmas",
            color = Color(0xFFFFE9B8),
            fontSize = 34.sp,
            fontFamily = FontFamily.Cursive,
            fontWeight = FontWeight.Bold,
            modifier = Modifier
                .align(Alignment.Center)
                .offset(y = coverSide / 2 - coverLift + 54.dp),
        )
        Text(
            "SCENEDROME · RESCENE",
            color = Color.White.copy(alpha = 0.8f),
            fontSize = 14.sp,
            modifier = Modifier
                .align(Alignment.Center)
                .offset(y = coverSide / 2 - coverLift + 92.dp),
        )
        Text(
            "커버에 닿은 눈만 쌓이고, 다 차면 넘칩니다 · 기울이거나 흔들어 보세요",
            color = Color.White.copy(alpha = 0.6f),
            fontSize = 12.sp,
            modifier = Modifier
                .align(Alignment.Center)
                .offset(y = coverSide / 2 - coverLift + 118.dp),
        )
    }
}
