package com.myartist.app.shaderlab.effects

import android.graphics.BitmapShader
import android.graphics.RuntimeShader
import android.graphics.Shader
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myartist.app.shaderlab.EffectScaffold
import com.myartist.app.shaderlab.extractColors
import com.myartist.app.shaderlab.rememberCover
import com.myartist.app.shaderlab.rememberShaderTime
import com.myartist.app.shaderlab.setColor3
import kotlin.math.PI
import kotlin.math.sin

/**
 * 소용돌이.
 *
 * 돌고 있는 소용돌이에서 시작한다. 나선 무늬가 한 방향으로 풀리면서 그 안에서 커버가 드러난다.
 *
 * 화면의 점마다 "이 자리에는 원래 어디에 있던 물이 와 있는가"를 거꾸로 계산해 그 자리의 색을 읽는다.
 *  - 돌리기: 가운데에 가까울수록 많이 돈다. 실제 소용돌이처럼 바깥은 느리고 안쪽은 빠르다.
 *  - 끌어당기기: 가운데로 갈수록 그림이 안쪽으로 빨려 든다.
 * 여기에 깔때기처럼 패인 수면의 명암, 흐름을 따라 도는 흰 물결, 가운데의 어두운 구멍을 얹는다.
 * 움직이는 물체가 없고 화면 전체가 한 덩어리로 휘는 일이라 전부 Shader 로 한다.
 */
private const val WHIRLPOOL_SRC = """
uniform float2 iResolution;
uniform float iTime;
uniform float2 iCenter;     // 소용돌이 가운데 (px)
uniform float iSide;        // 커버 한 변 (px)
uniform float iTwist;       // 가운데가 돈 각도 (radian)
uniform float iPull;        // 안쪽으로 끌어당기는 세기 0~1
uniform float iAmount;      // 소용돌이 세기 0~1 (명암·물결·구멍)
uniform float2 iCoverSize;  // 커버 bitmap 크기 (px)
uniform float3 iColA;
uniform shader iCover;

float hash(float2 p) {
    p = fract(p * float2(123.34, 456.21));
    p += dot(p, p + 45.32);
    return fract(p.x * p.y);
}

float noise(float2 p) {
    float2 i = floor(p);
    float2 f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    return mix(mix(hash(i), hash(i + float2(1.0, 0.0)), f.x),
               mix(hash(i + float2(0.0, 1.0)), hash(i + float2(1.0, 1.0)), f.x), f.y);
}

float fbm(float2 p) {
    return 0.5 * noise(p) + 0.25 * noise(p * 2.1 + 3.7) + 0.125 * noise(p * 4.3 + 9.1);
}

half4 main(float2 xy) {
    float W = iResolution.x;
    float2 p = (xy - iCenter) / W;
    float r = length(p);
    float th = atan(p.y, p.x);
    float rc = 0.20;                                    // 소용돌이 중심부의 크기

    // 이 점에 와 있는 물이 원래 있던 자리 q 를 구한다
    float fall = 1.0 / (1.0 + (r / rc) * (r / rc));     // 가운데 1, 멀어질수록 0
    float ths = th + iTwist * fall;
    float rs = r * (1.0 + iPull * 1.6 * exp(-r / 0.28));
    // 물결의 일렁임은 소용돌이가 돌 때만. 가만히 있을 때 커버는 원본 그대로 반듯해야 한다.
    float2 wob = 0.004 * iAmount * float2(sin(p.y * 18.0 + iTime * 1.3), cos(p.x * 16.0 - iTime * 1.1));
    float2 q = float2(cos(ths), sin(ths)) * rs + wob;

    // 커버 (모서리가 둥근 네모)
    float hs = iSide / W * 0.5;
    float2 b = abs(q) - hs + 0.03;
    float sd = length(max(b, 0.0)) + min(max(b.x, b.y), 0.0) - 0.03;
    float onCover = 1.0 - smoothstep(-0.002, 0.002, sd);
    float3 cov = iCover.eval(clamp(q / (2.0 * hs) + 0.5, 0.0, 1.0) * iCoverSize).rgb;

    // 물
    float n = fbm(q * 3.0 + float2(iTime * 0.05, -iTime * 0.04));
    float3 water = mix(float3(0.01, 0.07, 0.12), mix(float3(0.03, 0.30, 0.38), iColA * 0.6, 0.35), n);
    water *= 1.0 - 0.4 * exp(-max(sd, 0.0) / 0.03);     // 커버가 물에 드리운 그림자
    float3 col = mix(water, cov, onCover);

    float a = iAmount;
    // 깔때기처럼 패인 수면: 빛을 향한 비탈은 밝고 등진 비탈은 어둡다
    float steep = a * r / (rc * rc) * exp(-(r * r) / (rc * rc)) * 0.72;
    float2 dir = p / max(r, 0.0001);
    float lit = dot(dir, normalize(float2(-0.6, -0.8)));
    col *= 1.0 + lit * steep;

    // 흐름을 따라 도는 흰 물결
    float2 pc = float2(cos(ths * 2.0), sin(ths * 2.0));
    float streak = noise(pc * 1.5 + float2(log(r + 0.02) * 5.0 - iTime * 0.8, 3.0));
    streak = smoothstep(0.62, 0.9, streak);
    col += float3(0.9, 1.0, 1.0) * streak * a * 0.45 * smoothstep(0.02, 0.1, r) * (1.0 - smoothstep(0.3, 0.55, r));

    // 가운데의 구멍과 그 둘레의 빛
    float holeR = 0.09 * a + 0.0001;
    float hole = (1.0 - smoothstep(0.35, 1.0, r / holeR)) * smoothstep(0.0, 0.3, a);
    col = mix(col, float3(0.0, 0.02, 0.04), hole * 0.92);
    float rim = (r - 0.1 * a) / 0.012;
    col += float3(1.0) * exp(-rim * rim) * a * 0.35 * (0.5 + 0.5 * lit);

    float2 c = xy / iResolution - 0.5;
    col *= 1.0 - dot(c, c) * 0.9;
    return half4(clamp(col, 0.0, 1.0), 1.0);
}
"""

private const val T_UNWIND = 1.6f      // 풀리기 시작
private const val T_CALM = 5.4f        // 다 풀려 커버가 드러난 때
private const val WHIRL_TOTAL = 10.5f

private fun step01(a: Float, b: Float, x: Float): Float {
    val t = ((x - a) / (b - a)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

@Composable
fun WhirlpoolScreen(onBack: () -> Unit) {
    val cover = rememberCover()
    val coverShader = remember(cover) { BitmapShader(cover, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) }
    val colors = remember(cover) { extractColors(cover) }
    val time by rememberShaderTime()
    val shader = remember { RuntimeShader(WHIRLPOOL_SRC) }
    val coverSide = 250.dp

    EffectScaffold(title = "소용돌이", onBack = onBack) {
        Box(
            Modifier
                .fillMaxSize()
                .drawBehind {
                    val t = time % WHIRL_TOTAL
                    // 세기: 처음부터 세게 돌고 있다가 서서히 잦아든다
                    val amount = 1f - step01(T_UNWIND, T_CALM, t)
                    // 감긴 각도: 처음부터 끝까지 한 방향으로만 풀린다
                    var twist = 24f * amount * amount + 3.5f * (1f - (t / T_UNWIND).coerceAtMost(1f))
                    // 다 풀린 뒤 반대쪽으로 살짝 넘어갔다가 돌아온다
                    if (t > T_CALM - 0.6f && t < T_CALM + 1.2f) {
                        twist -= 0.25f * sin((t - (T_CALM - 0.6f)) / 1.8f * PI.toFloat())
                    }

                    shader.setFloatUniform("iResolution", size.width, size.height)
                    shader.setFloatUniform("iTime", time)
                    shader.setFloatUniform("iCenter", size.width / 2f, size.height * 0.45f)
                    shader.setFloatUniform("iSide", coverSide.toPx())
                    shader.setFloatUniform("iTwist", twist)
                    shader.setFloatUniform("iPull", 0.85f * amount)
                    shader.setFloatUniform("iAmount", amount)
                    shader.setFloatUniform("iCoverSize", cover.width.toFloat(), cover.height.toFloat())
                    shader.setColor3("iColA", colors[0])
                    shader.setInputShader("iCover", coverShader)
                    drawRect(ShaderBrush(shader))

                    // 한 바퀴의 처음과 끝을 어둠으로 잇는다
                    val veil = (1f - step01(0f, 0.6f, t)) + step01(WHIRL_TOTAL - 0.7f, WHIRL_TOTAL, t)
                    if (veil > 0f) drawRect(Color(0xFF02080D).copy(alpha = veil.coerceAtMost(1f)))
                },
        )
        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .offset(y = coverSide / 2 + 14.dp)
                .graphicsLayer {
                    val t = time % WHIRL_TOTAL
                    alpha = step01(T_CALM, T_CALM + 1.0f, t) * (1f - step01(WHIRL_TOTAL - 1.0f, WHIRL_TOTAL - 0.5f, t))
                },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("SCENEDROME", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Text("RESCENE", color = Color.White.copy(alpha = 0.7f), fontSize = 15.sp)
        }
    }
}
