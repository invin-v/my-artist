package com.myartist.app.shaderlab.effects

import android.graphics.BitmapShader
import android.graphics.RuntimeShader
import android.graphics.Shader
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myartist.app.shaderlab.EffectScaffold
import com.myartist.app.shaderlab.rememberCover
import com.myartist.app.shaderlab.rememberShaderTime
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 물수제비.
 *
 * 화면 아래쪽을 "멀어질수록 납작해 보이는 수면"으로 본다.
 * 화면의 한 점을 수면 위 좌표(P = 좌우, 거리)로 바꾼 뒤, 돌이 튄 자리마다 퍼지는 원형 물결의 높이를 더한다.
 * 수면 위에서는 동그란 원이지만 화면에서는 멀수록 납작한 타원으로 보인다.
 *
 *  - 돌: 왼쪽 앞에서 날아와 6번 닿는다. 튈 때마다 간격·높이·시간이 0.8배로 줄고, 마지막에 가라앉는다.
 *  - 물결: 닿은 자리에서 고리 서너 겹이 퍼지며 옅어진다.
 *  - 커버: 원본은 그대로 두고, 수면에 비친 모습만 물결의 기울기만큼 일렁인다.
 *
 * 돌이 닿는 자리와 시각은 공식으로 계산하므로 시간(iTime)만 넘기면 된다.
 */
private const val STONE_SKIP_SRC = """
uniform float2 iResolution;
uniform float iTime;        // 한 바퀴 안에서의 시간(초)
uniform float iHorizon;     // 수평선의 y (px)
uniform float3 iCoverRect;  // 화면 위 커버: 왼쪽, 위, 한 변 길이 (px)
uniform float2 iCoverSize;  // 커버 bitmap 크기 (px)
uniform shader iCover;

const float CAM = 0.35;     // 눈높이. 작을수록 수면이 납작하게 보인다
const float T0 = 0.9;       // 처음 닿는 시각
const float HOP = 0.62;     // 첫 번째 튐의 시간(초)
const float GAP = 0.48;     // 첫 번째 튐의 거리
const float Q = 0.8;        // 튈 때마다 줄어드는 비율
const float2 B0 = float2(-0.20, 0.50);   // 처음 닿는 자리 (좌우, 거리)
const float2 DIR = float2(0.16, 1.0);    // 날아가는 방향

// 수면 위 한 점의 물 높이.
float height(float2 P, float t) {
    // 잔물결: 방향이 서로 다른 물결 셋을 겹쳐 무늬가 반복돼 보이지 않게 한다
    float h = 0.0007 * (sin(dot(P, float2(31.0, 17.0)) + t * 1.1)
        + sin(dot(P, float2(-13.0, 43.0)) - t * 1.4)
        + sin(dot(P, float2(7.0, -29.0)) + t * 0.9));
    float sum = 0.0;
    float ti = T0;
    float2 B = B0;
    float hop = HOP;
    float gap = GAP;
    float amp = 0.021;
    for (int i = 0; i < 6; i++) {
        float age = t - ti;
        if (age > 0.0) {
            float R = 0.3 * age;                 // 물결 맨 앞의 반지름
            float u = R - distance(P, B);        // 맨 앞에서 안쪽으로 얼마나 들어왔나
            float a = (i == 5) ? amp * 1.8 : amp;    // 마지막은 풍덩
            sum += a * sin(45.0 * u)
                * smoothstep(-0.03, 0.0, u) * exp(-max(u, 0.0) * 2.8)
                * exp(-age * 0.3) / sqrt(1.0 + R * 3.0);
        }
        ti += hop;
        B += DIR * gap;
        hop *= Q;
        gap *= Q;
        amp *= 0.9;
    }
    return h + sum * (1.0 - smoothstep(7.5, 9.3, t));
}

float3 sky(float2 p) {
    float W = iResolution.x;
    float s = clamp(p.y / iHorizon, 0.0, 1.0);          // 0 = 맨 위, 1 = 수평선
    float3 c = mix(float3(0.03, 0.04, 0.13), float3(0.26, 0.16, 0.38), smoothstep(0.0, 0.75, s));
    c = mix(c, float3(0.96, 0.52, 0.42), smoothstep(0.6, 1.0, s) * 0.85);
    float2 d = (p - float2(0.5 * W, iHorizon)) / W * float2(1.0, 2.4);
    c += float3(1.0, 0.72, 0.45) * exp(-dot(d, d) * 7.0) * 0.5;     // 수평선의 노을빛
    return c;
}

half4 main(float2 xy) {
    float W = iResolution.x;
    float yH = iHorizon;
    float t = iTime;
    float3 col;

    if (xy.y < yH) {
        col = sky(xy);
    } else {
        // 화면 → 수면 좌표
        float dy = (xy.y - yH) / W;
        float z = CAM / max(dy, 0.0001);
        float2 P = float2((xy.x - 0.5 * W) / W * z, z);

        // 물결의 기울기
        float e = 0.004;
        float h0 = height(P, t);
        float2 g = float2(height(P + float2(e, 0.0), t) - h0, height(P + float2(0.0, e), t) - h0) / e;
        g = clamp(g, -1.5, 1.5) * smoothstep(0.0, 0.10, dy);     // 아주 먼 곳은 잔잔하게

        // 수면에 비친 하늘과 커버: 기울기만큼 어긋난 자리를 본다
        float2 src = float2(xy.x + g.x * W * 0.06, 2.0 * yH - xy.y + g.y * W * 0.06);
        float near = exp(-dy * 1.7);                       // 수평선에 가까울수록 잘 비친다
        col = mix(float3(0.03, 0.07, 0.15), sky(src) * 0.9, mix(0.5, 0.95, near));

        float2 rc = (src - iCoverRect.xy) / iCoverRect.z;
        float2 edge = smoothstep(float2(0.0), float2(0.03), rc) * smoothstep(float2(0.0), float2(0.03), 1.0 - rc);
        float3 cov = iCover.eval(clamp(rc, 0.0, 1.0) * iCoverSize).rgb;
        col = mix(col, cov, edge.x * edge.y * mix(0.25, 0.7, near));

        // 물결 비탈의 빛과 그늘
        float lit = clamp(-g.y * 2.0, 0.0, 1.0);
        float shade = clamp(g.y * 2.0, 0.0, 1.0);
        col *= 1.0 - 0.5 * shade;
        col += float3(1.0, 0.84, 0.7) * lit * 0.8;
    }

    // --- 돌과 물보라 ---
    float2 SP = float2(0.0);
    float SH = 0.0;
    float vis = 0.0;
    if (t < T0) {
        float s = t / T0;
        SP = B0 - DIR * 0.45 * (1.0 - s);
        SH = 0.13 * (1.0 - s);
        vis = 1.0;
    }
    float ti = T0;
    float2 B = B0;
    float hop = HOP;
    float gap = GAP;
    float peak = 0.11;
    for (int i = 0; i < 6; i++) {
        float age = t - ti;
        if (i < 5 && age >= 0.0 && age < hop) {
            float s = age / hop;
            SP = B + DIR * gap * s;
            SH = peak * 4.0 * s * (1.0 - s);
            vis = 1.0;
        }
        if (age > 0.0 && age < 0.4) {
            float k = age / 0.4;
            float big = (i == 5) ? 1.7 : 1.0;
            float2 bs = float2(0.5 * W + W * B.x / B.y, yH + W * CAM / B.y);
            float2 q = (xy - (bs - float2(0.0, W * 0.05 * k * big / B.y)))
                / (W * (0.012 + 0.035 * k) * big / B.y * float2(1.0, 1.3));
            col += float3(1.0, 0.95, 0.9) * exp(-dot(q, q) * 2.0) * (1.0 - k) * 0.8;
        }
        ti += hop;
        B += DIR * gap;
        hop *= Q;
        gap *= Q;
        peak *= Q;
    }
    if (vis > 0.5) {
        float z = SP.y;
        float2 base = float2(0.5 * W + W * SP.x / z, yH + W * CAM / z);    // 돌 바로 아래 수면
        float2 sp = base - float2(0.0, W * SH / z);
        float rs = 0.028 * W / z;
        float2 q = (xy - base) / float2(rs * 1.1, rs * 0.35);
        col *= 1.0 - (1.0 - smoothstep(0.6, 1.0, length(q))) * 0.4 / (1.0 + SH * 12.0);   // 그림자
        q = (xy - sp) / float2(rs, rs * 0.5);
        float m = 1.0 - smoothstep(0.85, 1.0, length(q));
        float3 stone = mix(float3(0.34, 0.32, 0.36), float3(0.93, 0.9, 0.87), clamp(0.5 - q.y * 0.6, 0.0, 1.0));
        col = mix(col, stone, m);
    }
    return half4(col, 1.0);
}
"""

private const val CYCLE = 9.5f

@Composable
fun StoneSkipScreen(onBack: () -> Unit) {
    val cover = rememberCover()
    val coverImage = remember(cover) { cover.asImageBitmap() }
    val coverShader = remember(cover) { BitmapShader(cover, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) }
    val time by rememberShaderTime()
    val shader = remember { RuntimeShader(STONE_SKIP_SRC) }

    EffectScaffold(title = "물수제비", onBack = onBack) {
        Box(
            Modifier
                .fillMaxSize()
                .drawBehind {
                    val horizon = size.height * 0.42f
                    val side = min(220.dp.toPx(), size.width * 0.6f)
                    val left = (size.width - side) / 2f
                    val top = horizon - 14.dp.toPx() - side

                    shader.setFloatUniform("iResolution", size.width, size.height)
                    shader.setFloatUniform("iTime", time % CYCLE)
                    shader.setFloatUniform("iHorizon", horizon)
                    shader.setFloatUniform("iCoverRect", left, top, side)
                    shader.setFloatUniform("iCoverSize", cover.width.toFloat(), cover.height.toFloat())
                    shader.setInputShader("iCover", coverShader)
                    drawRect(ShaderBrush(shader))

                    // 커버 원본은 손대지 않고 수평선 위에 그대로 그린다.
                    val radius = 16.dp.toPx()
                    val path = Path().apply {
                        addRoundRect(RoundRect(Rect(left, top, left + side, top + side), CornerRadius(radius)))
                    }
                    clipPath(path) {
                        drawImage(
                            coverImage,
                            dstOffset = IntOffset(left.roundToInt(), top.roundToInt()),
                            dstSize = IntSize(side.roundToInt(), side.roundToInt()),
                        )
                    }
                },
        )
        Text(
            "돌이 닿은 자리마다 물결이 퍼지고, 비친 커버가 일렁입니다",
            color = Color.White.copy(alpha = 0.7f),
            fontSize = 13.sp,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 20.dp),
        )
    }
}
