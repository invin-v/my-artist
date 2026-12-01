package com.myartist.app.shaderlab.effects

import android.graphics.RuntimeShader
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myartist.app.shaderlab.EffectScaffold
import com.myartist.app.shaderlab.NOISE_AGSL
import com.myartist.app.shaderlab.rememberCover
import com.myartist.app.shaderlab.rememberShaderTime
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 앨범 커버가 밤 활주로를 달려 높은 ramp 를 타고 솟구쳐 한 바퀴 돈 뒤,
 * 아래로 불을 뿜으며 천천히 내려왔다가 다시 떠오르며 커진다.
 *
 * 역할 분담:
 *  - 커버가 "어디에, 얼마나 기울어져" 있는지는 Kotlin 이 간단한 물리(달리기 → 원호 → 포물선 + 한 바퀴 회전 → 역추진 → 떠오르며 확대)로 계산한다.
 *    커버 그림 자체는 건드리지 않고 위치·기울기만 바꾼다.
 *  - 밤하늘·활주로·ramp·불꽃·연기는 전부 shader 한 장이 그린다.
 *
 * 좌표는 "world": 원점은 ramp 가 시작되는 바닥 지점, x 는 오른쪽, y 는 아래(바닥 위는 음수).
 * 카메라가 커버를 따라가므로 shader 에는 화면 좌표에 더할 값(iCam)만 넘긴다.
 */
private const val JUMP_SRC = """
uniform float2 iResolution;
uniform float iTime;
uniform float2 iCam;      // world = 화면 좌표 + iCam (px)
uniform float iW;         // 화면 너비(px). 모든 길이의 기준 단위
uniform float2 iPos;      // 커버 바닥 가운데 (world px)
uniform float iSize;      // 커버 한 변(px)
uniform float iThrust;    // 역추진 세기 0~1
uniform float iSmoke;     // 연기 양 0~1
uniform float iSpread;    // 연기가 퍼진 정도 0~1
uniform float iRampR;     // ramp 원호 반지름 (W 단위)
uniform float iRampMax;   // ramp 원호가 끝나는 각도(rad)
uniform float iLayer;     // 0 = 배경 전체, 1 = 커버 앞을 지나는 연기만
uniform float iFade;      // 반복할 때 암전
$NOISE_AGSL

// 바닥에 부딪혀 양옆으로 퍼지는 연기.
float smokeDensity(float2 u) {
    float dx = u.x - iPos.x / iW;
    float sx = 0.12 + 0.75 * iSpread;                    // 옆으로 퍼진 폭
    float hy = 0.06 + 0.24 * iSpread;                    // 피어오른 높이
    float flow = iTime * 0.55;
    // 가운데에서 바깥으로 흐른다. 가운데에서 방향이 부드럽게 바뀌어 이음매가 보이지 않는다.
    float2 np = float2(dx * 4.0 - flow * clamp(dx * 5.0, -1.0, 1.0), u.y * 5.0 + flow * 0.4);
    float n = fbm(np);
    // 윗면이 반듯하지 않게 높이를 noise 로 흔든다.
    float top = hy * (0.7 + 0.5 * vnoise(float2(dx * 2.0, flow * 0.6)));
    float vy = u.y / top;
    float env = exp(-(dx * dx) / (sx * sx)) * exp(-vy * vy * 1.6) * step(u.y, 0.0);
    return clamp(env * smoothstep(0.18, 0.62, n + env * 0.3) * 1.25, 0.0, 1.0) * iSmoke;
}

float3 smokeColor(float2 u) {
    float dx = u.x - iPos.x / iW;
    float lit = clamp(iThrust * exp(-abs(dx) * 3.5) * 0.8, 0.0, 1.0);   // 불꽃 근처는 주황빛
    return mix(float3(0.60, 0.62, 0.67), float3(1.0, 0.62, 0.32), lit);
}

// 노즐 하나의 불꽃. q 는 커버 크기를 1 로 본 좌표 (커버 바닥이 y = 0, 아래가 +).
float flame(float2 q, float ox) {
    float dx = q.x - ox;
    float len = (0.95 + 0.4 * vnoise(float2(iTime * 18.0, ox * 10.0))) * iThrust * 1.35;
    if (q.y < 0.0 || len < 0.01) { return 0.0; }
    float w = 0.045 + 0.17 * q.y;                        // 아래로 갈수록 넓어진다
    float core = exp(-(dx * dx) / (w * w));
    float along = clamp(1.0 - q.y / len, 0.0, 1.0);
    float flick = vnoise(float2(dx * 14.0, q.y * 7.0 - iTime * 16.0));
    return core * along * (0.6 + 0.6 * flick);
}

half4 main(float2 xy) {
    float2 p = xy + iCam;
    float2 u = p / iW;

    if (iLayer > 0.5) {
        float a = smokeDensity(u) * 0.5 * iFade;
        return half4(smokeColor(u) * a, a);
    }

    // --- 밤하늘 ---
    float3 col = mix(float3(0.035, 0.04, 0.07), float3(0.008, 0.009, 0.016), clamp(-u.y / 1.6, 0.0, 1.0));
    float2 sp = (xy + iCam * 0.08) / iW * 14.0;           // 별은 멀리 있으니 천천히 움직인다
    float2 cell = floor(sp);
    float2 jit = (float2(hash21(cell + 3.1), hash21(cell + 7.7)) - 0.5) * 0.7;
    float star = step(0.86, hash21(cell)) * smoothstep(0.07, 0.0, length(fract(sp) - 0.5 - jit));
    col += star * 0.6 * step(u.y, -0.05);
    col += float3(0.25, 0.05, 0.04) * exp(-abs(u.y) * 9.0) * 0.35;   // 지평선의 붉은 기운

    // --- 활주로 바닥 ---
    if (u.y > 0.0) {
        col = float3(0.020, 0.021, 0.026) + float3(0.10, 0.02, 0.015) * exp(-u.y * 7.0);
        float dash = step(0.5, fract(u.x / 0.6)) * smoothstep(0.012, 0.005, abs(u.y - 0.24));
        col += float3(0.45) * dash;
    }
    // 유도등: 일정 간격의 붉은 점 + 번짐
    float lx = (fract(u.x / 0.5 + 0.5) - 0.5) * 0.5;
    float2 ld = float2(lx, u.y - 0.03);
    float l2 = dot(ld, ld);
    col += float3(1.0, 0.12, 0.08) * (exp(-l2 * 2500.0) + 0.25 * exp(-l2 * 120.0));

    // --- ramp: 원의 바깥쪽을 채운 모양 ---
    float2 d = u - float2(0.0, -iRampR);
    float r = length(d);
    float th = atan(d.x, d.y);
    float xEnd = iRampR * sin(iRampMax);
    float yEnd = -iRampR * (1.0 - cos(iRampMax));         // ramp 끝의 높이
    if (u.y < 0.0 && u.y > yEnd && u.x > 0.0 && u.x < xEnd && r > iRampR) {
        col = mix(float3(0.08, 0.085, 0.10), float3(0.20, 0.21, 0.25), smoothstep(0.22, 0.0, r - iRampR));
        col += 0.03 * step(0.88, fract((u.x + u.y) * 16.0));       // 받침 구조물 느낌의 빗금
        col *= 0.75 + 0.25 * smoothstep(xEnd, xEnd - 0.02, u.x);
    }
    float onArc = step(0.0, th) * step(th, iRampMax);
    col += float3(0.85, 0.90, 1.0) * smoothstep(0.012, 0.0, abs(r - iRampR)) * onArc * 0.8;

    // --- 역추진 불꽃 ---
    float alt = -iPos.y / iW;                              // 커버가 바닥에서 떠 있는 높이
    float dxc = u.x - iPos.x / iW;
    float pw = 0.22 + alt * 0.6;
    float pool = iThrust * exp(-(dxc * dxc) / (pw * pw)) * exp(-alt * 2.2);
    float3 fire = float3(1.0, 0.45, 0.12);
    col += fire * pool * (u.y > 0.0 ? exp(-u.y * 6.0) * 0.9 : exp(u.y * 9.0) * 0.35);   // 바닥에 비친 불빛

    float2 q = (p - iPos) / iSize;
    float k = (flame(q, -0.3) + flame(q, 0.3)) * step(u.y, 0.01);
    col += mix(float3(1.0, 0.35, 0.05), float3(1.0, 0.95, 0.8), clamp(k * 1.3 - 0.3, 0.0, 1.0)) * k * 1.5;

    // --- 연기 ---
    col = mix(col, smokeColor(u), smokeDensity(u) * 0.85);

    return half4(col * iFade, 1.0);
}
"""

// 길이 단위는 모두 "화면 너비 = 1".
private const val RAMP_R = 1.0f
private const val RAMP_MAX = 1.4835f         // 85°: 거의 수직으로 솟구친다
private const val SPEED = 2.2f               // 달리는 속도
private const val GRAVITY = 1.5f
private const val FLIP_TIME = 1.5f           // 공중에서 한 바퀴 도는 데 걸리는 시간
private const val THRUST_ALT = 1.3f          // 이 높이 아래로 내려오면 불을 켠다 (높을수록 천천히 내려온다)
private const val LAND_SPEED = 0.15f         // 바닥에 닿을 때의 내려오는 속도
private const val REST_TIME = 0.7f           // 착지 후 잠시 머무는 시간
private const val RISE_TIME = 1.7f           // 다시 떠오르며 커지는 시간
private const val HOLD_TIME = 2.2f           // 커진 채로 보여 주는 시간
private const val STEP = 1f / 120f
private const val TWO_PI = 6.2831855f

private fun smooth(v: Float): Float {
    val c = v.coerceIn(0f, 1f)
    return c * c * (3 - 2 * c)
}

/** 한 순간의 상태. x, h(바닥에서의 높이)는 world 단위. */
private class Frame(
    val x: Float,
    val h: Float,
    val rot: Float,      // 앞이 들린 각도(rad). 한 바퀴 돌면 2π
    val thrust: Float,
    val smoke: Float,
    val spread: Float,
    val bump: Float,     // 착지 충격 0~1 (눌림·흔들림에 쓴다)
    val grow: Float,     // 마지막에 떠오르며 커지는 정도 0~1
)

/**
 * 한 바퀴(달리기 → ramp → 비행·회전 → 역추진 → 착지 → 떠오르며 확대)를 1/120초 간격으로 미리 계산해 둔다.
 * 그릴 때는 시간에 맞는 칸을 꺼내 쓰기만 하면 된다.
 */
private fun simulate(): List<Frame> {
    val out = ArrayList<Frame>()
    var spread = 0f

    // 1) 달리기
    var x = -1.9f
    while (x < 0f) {
        out += Frame(x, 0f, 0f, 0f, 0f, 0f, 0f, 0f)
        x += SPEED * STEP
    }
    // 2) ramp: 원호를 따라 오른다. 높이 올라갈수록 느려진다 (v² = v0² - 2gh).
    var th = 0f
    var v = SPEED
    while (th < RAMP_MAX) {
        val h = RAMP_R * (1 - cos(th))
        v = sqrt(SPEED * SPEED - 2 * GRAVITY * h)
        out += Frame(RAMP_R * sin(th), h, th, 0f, 0f, 0f, 0f, 0f)
        th += v / RAMP_R * STEP
    }
    // 3) 비행: 포물선으로 솟구치며 한 바퀴 돈다. 충분히 내려오면 역추진으로 감속한다.
    x = RAMP_R * sin(RAMP_MAX)
    var h = RAMP_R * (1 - cos(RAMP_MAX))
    var vx = v * cos(RAMP_MAX)
    var vh = v * sin(RAMP_MAX)
    var t = 0f
    var thrustT = -1f
    var brake = 0f
    while (h > 0f) {
        if (thrustT < 0f && vh < 0f && h < THRUST_ALT) {
            thrustT = 0f
            // 남은 높이 안에서 LAND_SPEED 까지 줄이려면 필요한 감속도
            brake = (vh * vh - LAND_SPEED * LAND_SPEED) / (2 * h)
        }
        val thrust: Float
        if (thrustT >= 0f) {
            thrustT += STEP
            thrust = min(1f, thrustT / 0.15f)
            vh = min(-LAND_SPEED, vh + brake * STEP)
            spread = min(1f, spread + STEP * 0.3f)
        } else {
            thrust = 0f
            vh -= GRAVITY * STEP
        }
        val rot = RAMP_MAX + (TWO_PI - RAMP_MAX) * smooth(t / FLIP_TIME)
        val smoke = thrust * (1 - h / (THRUST_ALT * 0.6f)).coerceIn(0f, 1f)
        out += Frame(x, h, rot, thrust, smoke, spread, 0f, 0f)
        x += vx * STEP
        h += vh * STEP
        t += STEP
    }
    // 4) 착지 → 잠시 머무름 → 다시 불을 켜고 떠오르며 커진다 → 커진 채로 머무름
    var tl = 0f
    while (tl < REST_TIME + RISE_TIME + HOLD_TIME) {
        val rise = tl - REST_TIME
        val grow = smooth(rise / RISE_TIME)
        val thrust = if (rise < 0f) max(0f, 1 - tl / 0.18f) else min(1f, rise / 0.15f) * 0.8f * (1 - grow)
        val smoke = max(exp(-tl / 1.0f), thrust * 0.8f) * (1 - grow)
        spread = min(1f, spread + STEP * 0.3f)
        out += Frame(x, 0f, 0f, thrust, smoke, spread, exp(-tl * 7f), grow)
        tl += STEP
    }
    return out
}

/** 그리기에 필요한 값 묶음 (px). */
private class Pose(
    val f: Frame,
    val camX: Float,
    val camY: Float,
    val fade: Float,
    val bottomX: Float,   // 커버 바닥 가운데의 화면 좌표
    val bottomY: Float,
    val scale: Float,
)

@Composable
fun JumpLandingScreen(onBack: () -> Unit) {
    val cover = rememberCover()
    val timeState = rememberShaderTime()
    val back = remember { RuntimeShader(JUMP_SRC) }
    val front = remember { RuntimeShader(JUMP_SRC) }
    val frames = remember { simulate() }
    val coverSize = 92.dp
    val finalSize = 250.dp
    val density = LocalDensity.current

    EffectScaffold(title = "점프 착륙", onBack = onBack) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val w = with(density) { maxWidth.toPx() }
            val hPx = with(density) { maxHeight.toPx() }
            val groundY = hPx * 0.76f
            val sizePx = with(density) { coverSize.toPx() }
            val finalPx = with(density) { finalSize.toPx() }
            // 마지막에 커버가 자리 잡는 곳 (바닥 가운데 기준)
            val finalBottomY = hPx * 0.40f + finalPx / 2

            fun poseAt(time: Float): Pose {
                val total = frames.size * STEP
                val local = time % total
                val f = frames[min(frames.size - 1, (local / STEP).toInt())]
                // 착지 충격만큼 화면을 흔든다
                val shake = f.bump * 10f * density.density
                // 카메라: 가로로는 커버를 따라가고, 커버가 높이 올라가면 위로도 따라간다.
                val lift = max(0f, hPx * 0.45f - (groundY - f.h * w))
                val camX = f.x * w - w * 0.42f + sin(time * 71f) * shake
                val camY = -groundY - lift + cos(time * 83f) * shake
                val fade = min(1f, local / 0.3f) * min(1f, (total - local) / 0.35f)
                val worldX = f.x * w - camX
                val worldY = -f.h * w - camY
                return Pose(
                    f, camX, camY, fade,
                    bottomX = worldX + (w / 2 - worldX) * f.grow,
                    bottomY = worldY + (finalBottomY - worldY) * f.grow,
                    scale = 1 + (finalPx / sizePx - 1) * f.grow,
                )
            }

            fun RuntimeShader.bind(time: Float, width: Float, height: Float, layer: Float) {
                val p = poseAt(time)
                setFloatUniform("iResolution", width, height)
                setFloatUniform("iTime", time)
                setFloatUniform("iCam", p.camX, p.camY)
                setFloatUniform("iW", w)
                setFloatUniform("iPos", p.bottomX + p.camX, p.bottomY + p.camY)
                setFloatUniform("iSize", sizePx * p.scale)
                setFloatUniform("iThrust", p.f.thrust)
                setFloatUniform("iSmoke", p.f.smoke)
                setFloatUniform("iSpread", p.f.spread)
                setFloatUniform("iRampR", RAMP_R)
                setFloatUniform("iRampMax", RAMP_MAX)
                setFloatUniform("iLayer", layer)
                // 커버가 커지는 동안 배경은 조금 어두워져 커버에 시선이 간다
                setFloatUniform("iFade", p.fade * (1 - 0.45f * p.f.grow))
            }

            // 배경: 하늘·활주로·ramp·불꽃·연기
            Box(
                Modifier
                    .fillMaxSize()
                    .drawBehind {
                        back.bind(timeState.value, size.width, size.height, 0f)
                        drawRect(ShaderBrush(back))
                    },
            )
            // 커버: 그림은 그대로, 위치·기울기·크기만 바뀐다. 바닥 가운데를 축으로 돌린다.
            Image(
                bitmap = cover.asImageBitmap(),
                contentDescription = null,
                modifier = Modifier
                    .size(coverSize)
                    .graphicsLayer {
                        val p = poseAt(timeState.value)
                        transformOrigin = TransformOrigin(0.5f, 1f)
                        translationX = p.bottomX - sizePx / 2
                        translationY = p.bottomY - sizePx
                        rotationZ = -Math.toDegrees(p.f.rot.toDouble()).toFloat()
                        scaleY = p.scale * (1 - 0.10f * p.f.bump)
                        scaleX = p.scale * (1 + 0.05f * p.f.bump)
                        alpha = p.fade
                    }
                    .clip(RoundedCornerShape(8.dp)),
            )
            // 커버 앞을 지나는 옅은 연기
            Box(
                Modifier
                    .fillMaxSize()
                    .drawBehind {
                        front.bind(timeState.value, size.width, size.height, 1f)
                        drawRect(ShaderBrush(front))
                    },
            )
            // 커버가 다 커지면 제목이 나타난다
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .offset { IntOffset(0, (finalBottomY + 22.dp.toPx()).roundToInt()) }
                    .graphicsLayer {
                        val p = poseAt(timeState.value)
                        alpha = p.fade * ((p.f.grow - 0.75f) / 0.25f).coerceIn(0f, 1f)
                    },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("SCENEDROME", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Text("RESCENE", color = Color.White.copy(alpha = 0.75f), fontSize = 15.sp)
            }
            Text(
                "달리기 → ramp → 한 바퀴 → 불 쏘며 착륙 → 떠오르며 확대",
                color = Color.White.copy(alpha = 0.7f),
                fontSize = 13.sp,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 20.dp),
            )
        }
    }
}
