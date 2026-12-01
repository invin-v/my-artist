package com.myartist.app.shaderlab.effects

import android.graphics.BitmapShader
import android.graphics.RuntimeShader
import android.graphics.Shader
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myartist.app.shaderlab.EffectScaffold
import com.myartist.app.shaderlab.rememberCover
import com.myartist.app.shaderlab.rememberShaderTime

/**
 * 윤슬: 전망대에서 내려다본 바다에 햇빛이 부서지는 모습.
 *
 * 점을 찍는 것이 아니라 실제 원리대로 계산한다.
 *
 *  1. 화면의 한 점이 바다 위 어디인지 구한다 (눈높이가 높아 내려다보는 각도).
 *  2. 그 자리의 물결 기울기를 구한다. 크기가 다른 물결 11개를 방향을 달리해 겹친다.
 *  3. "해 → 물 → 눈"으로 빛이 정확히 튀려면 물이 얼마나 기울어야 하는지 구한다.
 *  4. 실제 기울기가 그 값과 거의 같으면 빛난다. 그래서 반짝임이 물결의 능선을 따라 길게 이어진다.
 *
 * 멀리 있는 잔물결은 한 점(pixel)보다 작아 그릴 수 없으므로, 그만큼은 넓고 옅은 빛으로 바꿔 더한다.
 * 바위는 해를 등져 어둡게 서서 뒤의 반짝임을 가리고, 아래 물에는 그림자를 드리운다.
 *
 * 커버는 바다 위에 크게 떠 있다. 물결 기울기만큼 어긋난 자리를 읽어 오므로 물결을 따라 일렁이고,
 * 그 위에서 부서지는 윤슬은 커버 빛깔을 띤다. (커버 원본을 변형하는 화면이다.)
 */
private const val YUNSEUL_SRC = """
uniform float2 iResolution;
uniform float iTime;
uniform float iDp;
uniform float iHorizon;   // 수평선의 y (px)
uniform float iGround;    // 전망대 바닥이 시작되는 y (px)
uniform float2 iCoverSize; // 커버 bitmap 크기 (px)
uniform shader iCover;

const float TAU = 6.2831853;
const float CAM = 1.0;                             // 눈높이. 높을수록 내려다본다
const float3 SUN = float3(1.0, 0.93, 0.78);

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

// 바위 하나. c = 바다 위 위치(좌우, 거리), r = 크기. 돌려주는 값은 (색, 덮는 정도).
float4 rock(float2 xy, float2 c, float r, float seed) {
    float W = iResolution.x;
    float2 foot = float2(0.5 * W + c.x / c.y * W, iHorizon + CAM / c.y * W);   // 물에 닿는 자리
    float rs = r * 1.35 / c.y * W;
    float2 q = (xy - foot) / float2(rs, rs * 1.0);
    float ang = atan(q.y, q.x);
    float edge = 1.0 + 0.13 * sin(ang * 3.0 + seed) + 0.05 * sin(ang * 7.0 + seed * 2.3)
        - 0.25 * abs(cos(ang));   // 옆으로 퍼지지 않고 위로 솟게
    if (q.y <= 0.0) {
        // 물 위로 솟은 부분: 해를 등져 어둡고, 윗선만 빛난다
        float d = length(q) / edge;
        float n = noise(q * 3.5 + seed * 7.0);                      // 큰 덩어리의 명암
        float n2 = noise(q * 11.0 + seed * 3.0);                    // 잔 요철
        float strata = 0.5 + 0.5 * sin(q.y * 10.0 + q.x * 3.0 + n * 4.0);   // 비스듬한 결
        float3 c3 = float3(0.20, 0.17, 0.15) * (0.35 + 0.5 * n + 0.25 * strata * n2);
        float wet = 1.0 - smoothstep(0.0, 0.35, -q.y);              // 물에 젖은 밑동
        c3 *= mix(1.0, 0.45, wet);
        c3 += SUN * pow(n2, 6.0) * 0.5 * wet;                       // 젖은 면의 반짝임
        c3 += SUN * smoothstep(0.78, 0.97, d) * smoothstep(0.2, 0.8, -q.y) * 0.6;   // 윗선의 역광
        return float4(c3, 1.0 - smoothstep(0.97, 1.0, d));
    }
    // 물에 드리운 그림자와 밑동의 흰 물결
    float d2 = length(float2(q.x, q.y * 1.8)) / edge;
    float shade = (1.0 - smoothstep(0.6, 1.0, d2)) * 0.75;
    float foam = (1.0 - smoothstep(0.0, 0.10, q.y)) * (1.0 - smoothstep(0.9, 1.1, abs(q.x))) * 0.6;
    return float4(mix(float3(0.02, 0.08, 0.11), float3(0.9, 0.95, 1.0), foam), max(shade, foam));
}

half4 main(float2 xy) {
    float W = iResolution.x;
    float H = iResolution.y;
    float yH = iHorizon;
    float xn = xy.x / W;
    float t = iTime;
    float3 L = normalize(float3(0.0, 0.5774, 1.0));    // 해: 정면, 30도 높이 (화면 위쪽 밖)
    float3 haze = float3(0.86, 0.90, 0.92);
    float3 col;

    if (xy.y < yH) {
        // --- 하늘과 먼 섬 ---
        col = mix(float3(0.16, 0.38, 0.72), haze, smoothstep(0.0, 1.0, xy.y / yH));
        float2 ds = (xy - float2(0.5 * W, -0.2 * W)) / W;
        col += SUN * exp(-dot(ds, ds) * 1.5) * 0.35;
        float isle = (10.0 + 8.0 * sin(xn * 7.0 + 1.0) + 5.0 * sin(xn * 17.0)) * iDp
            * (smoothstep(0.55, 0.9, xn) + 1.0 - smoothstep(0.05, 0.3, xn));
        col = mix(col, float3(0.52, 0.62, 0.72), step(yH - isle, xy.y) * 0.8);
    } else {
        // --- 바다 ---
        float dy = (xy.y - yH) / W;
        float z = CAM / dy;                              // 거리
        float X = (xy.x - 0.5 * W) / W * z;              // 좌우
        float2 P = float2(X, z);
        float fp = z * z / (CAM * W);                    // 이 점(pixel) 하나가 덮는 바다의 크기

        // 물결이 줄 맞춰 보이지 않게 자리를 살짝 비튼다
        float2 Pw = P + 0.06 * float2(noise(P * 2.3 + t * 0.07), noise(P * 2.3 + 5.2 - t * 0.05));

        float2 slope = float2(0.0);
        float2 swell = float2(0.0);                      // 큰 물결만 모은 기울기 (명암용)
        float lost = 0.0;                                // 너무 잘아서 그리지 못한 물결의 몫
        float f = 8.0;
        for (int i = 0; i < 11; i++) {
            float fi = float(i);
            float a = (fract(fi * 0.618 + 0.31) * 2.0 - 1.0) * 1.2;   // 좌우로 고르게 퍼진 방향
            float2 dir = float2(sin(a), cos(a));
            float lod = 1.0 - smoothstep(0.06, 0.16, fp * f / TAU);   // 물결 하나가 6~16점보다 작아지면 뺀다
            slope += dir * 0.068 * lod * cos(dot(dir, Pw) * f + t * (0.9 + 0.35 * fi) + fi * 1.7);
            lost += (1.0 - lod * lod) * 0.00116;
            if (i == 5) { swell = slope; }
            f *= 1.62;
        }

        // 해가 눈에 튀려면 필요한 기울기
        float3 V = normalize(float3(-X, CAM, -z));
        float3 Hv = normalize(L + V);
        float2 need = -float2(Hv.x, Hv.z) / Hv.y;
        float2 dS = slope - need;
        float tight = 0.0009;                            // 얼마나 정확히 맞아야 빛나는가
        float v = tight + lost;
        float g = (tight / v) * exp(-dot(dS, dS) / (2.0 * v));
        // 먼 곳의 잘디잔 깜빡임
        float tw = hash(floor(xy / (1.2 * iDp)) + floor(t * 8.0));
        g *= mix(1.0, 0.55 + 1.2 * tw * tw, clamp(lost / 0.0127, 0.0, 1.0));

        // 물빛: 내려다보는 곳은 깊은 청록, 멀리는 하늘빛
        float fres = pow(1.0 - V.y, 3.0);
        col = mix(float3(0.02, 0.20, 0.30), float3(0.62, 0.76, 0.88), clamp(0.08 + 0.9 * fres, 0.0, 1.0));
        // 바다에 떠 있는 커버: 물결 기울기만큼 어긋난 자리를 읽어 일렁이게 한다
        // 가까운 변은 거리 0.95, 먼 변은 2.4. 세로는 화면에서 고르게 보이도록 1/거리 로 나눈다.
        float2 cp = P + swell * 0.14;
        float2 uv = float2(cp.x / 1.0 + 0.5, (1.0 / 0.95 - 1.0 / cp.y) / (1.0 / 0.95 - 1.0 / 2.4));
        uv.y = 1.0 - uv.y;
        float2 em = smoothstep(float2(0.0), float2(0.05), uv) * smoothstep(float2(0.0), float2(0.05), 1.0 - uv);
        float onCover = em.x * em.y;
        float3 cov = iCover.eval(clamp(uv, 0.0, 1.0) * iCoverSize).rgb;
        col = mix(col, cov * 0.9 + float3(0.0, 0.02, 0.04), onCover * 0.88);

        col *= 1.0 + clamp(swell.y * 1.8, -0.35, 0.5);   // 잔물결까지 명암에 쓰면 그물 무늬가 생긴다
        col += mix(SUN, cov + 0.45, onCover * 0.4) * g * 5.0;        // 커버 위의 윤슬은 커버 빛깔을 띤다
        col = mix(col, haze, exp(-dy * 30.0) * 0.7);

        // 바위: 먼 것부터
        float4 r1 = rock(xy, float2(0.80, 2.5), 0.12, 1.0);
        col = mix(col, r1.rgb, r1.a);
        float4 r2 = rock(xy, float2(-0.85, 2.3), 0.10, 2.7);
        col = mix(col, r2.rgb, r2.a);
        float4 r3 = rock(xy, float2(0.74, 1.5), 0.11, 4.1);
        col = mix(col, r3.rgb, r3.a);
        float4 r4 = rock(xy, float2(-0.52, 1.2), 0.08, 5.9);
        col = mix(col, r4.rgb, r4.a);
        float4 r5 = rock(xy, float2(0.42, 0.82), 0.06, 7.3);
        col = mix(col, r5.rgb, r5.a);
    }

    // --- 전망대: 난간과 바닥 ---
    float railTop = iGround - 64.0 * iDp;
    float rail = max(1.0 - smoothstep(2.5 * iDp, 3.5 * iDp, abs(xy.y - railTop)),
                     1.0 - smoothstep(1.5 * iDp, 2.5 * iDp, abs(xy.y - (iGround - 34.0 * iDp))));
    float px = abs(fract(xn * 4.0 + 0.5) - 0.5) * W / 4.0;
    float post = (1.0 - smoothstep(3.0 * iDp, 4.0 * iDp, px)) * step(iGround - 70.0 * iDp, xy.y);
    col = mix(col, float3(0.05, 0.05, 0.06), max(rail, post));
    col += SUN * 0.5 * (1.0 - smoothstep(0.0, 1.5 * iDp, abs(xy.y - (railTop - 2.5 * iDp))));   // 난간 윗면의 빛

    float tuft = 12.0 * iDp * pow(noise(float2(xy.x / (4.0 * iDp), 3.0)), 2.0);
    if (xy.y > iGround - tuft) {
        col = mix(float3(0.07, 0.09, 0.06), float3(0.02, 0.03, 0.03),
            clamp((xy.y - iGround) / (H - iGround), 0.0, 1.0));
    }
    return half4(clamp(col, 0.0, 1.0), 1.0);
}
"""

@Composable
fun YunseulScreen(onBack: () -> Unit) {
    val cover = rememberCover()
    val coverShader = remember(cover) { BitmapShader(cover, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) }
    val time by rememberShaderTime()
    val shader = remember { RuntimeShader(YUNSEUL_SRC) }

    EffectScaffold(title = "윤슬", onBack = onBack) {
        Box(
            Modifier
                .fillMaxSize()
                .drawBehind {
                    shader.setFloatUniform("iResolution", size.width, size.height)
                    shader.setFloatUniform("iTime", time)
                    shader.setFloatUniform("iDp", density)
                    shader.setFloatUniform("iHorizon", size.height * 0.24f)
                    shader.setFloatUniform("iGround", size.height - 120.dp.toPx())
                    shader.setFloatUniform("iCoverSize", cover.width.toFloat(), cover.height.toFloat())
                    shader.setInputShader("iCover", coverShader)
                    drawRect(ShaderBrush(shader))
                },
        )
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .navigationBarsPadding()
                .padding(start = 24.dp, bottom = 20.dp),
        ) {
            Text("SCENEDROME", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Text("RESCENE", color = Color.White.copy(alpha = 0.75f), fontSize = 14.sp)
            Text(
                "커버가 바다에 떠서 물결에 일렁이고, 그 위로 윤슬이 부서집니다",
                color = Color.White.copy(alpha = 0.55f),
                fontSize = 12.sp,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
    }
}
