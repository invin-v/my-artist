package com.myartist.app.shaderlab.effects

import android.graphics.RuntimeShader
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myartist.app.shaderlab.EffectScaffold
import com.myartist.app.shaderlab.rememberCover
import com.myartist.app.shaderlab.rememberShaderTime

/**
 * 왼쪽에서 불어 날린 비눗방울.
 *
 * 방울을 하나씩 기억해 두지 않는다. 자리(slot) 36개가 각자 주기를 돌고,
 * "몇 번째 자리의 몇 번째 주기인가"를 hash 에 넣어 그 방울의 크기·경로·터지는 시점을 뽑는다.
 * 같은 입력이면 항상 같은 값이 나오므로 시간(iTime)만 넘겨도 매 프레임 같은 방울을 다시 그릴 수 있다.
 *
 *  - 크기: 방울마다 랜덤 (작은 것이 더 많이 나오게 제곱)
 *  - 터지는 시점: 주기의 18%~95% 사이 랜덤 → 금방 터지기도, 꼭대기 근처까지 가기도 한다
 *  - 터질 때: 0.3초 동안 옅은 고리가 퍼지고 물방울 8개가 튄다
 */
private const val BUBBLES_SRC = """
uniform float2 iResolution;
uniform float iTime;
uniform float iDp;

const float TAU = 6.2831853;

// 두 숫자 → 0~1 난수 (Hoskins hash).
float rnd(float a, float b) {
    float3 p3 = fract(float3(a, b, a) * 0.1031);
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.x + p3.y) * p3.z);
}

half4 main(float2 xy) {
    float3 rgb = float3(0.0);
    float alpha = 0.0;

    for (int i = 0; i < 36; i++) {
        float fi = float(i) + 1.0;
        float period = 7.0 + 5.0 * rnd(fi, 1.0);            // 이 자리가 한 번 도는 시간(초)
        float tt = iTime / period + rnd(fi, 2.0);
        float k = floor(tt);                                 // 몇 번째 방울인지
        float ph = fract(tt);                                // 이번 방울의 진행도 0~1

        float rSize = rnd(fi, k * 7.0 + 3.0);
        float rLife = rnd(fi, k * 7.0 + 4.0);
        float rX = rnd(fi, k * 7.0 + 5.0);
        float rDrift = rnd(fi, k * 7.0 + 6.0);
        float rSeed = rnd(fi, k * 7.0 + 7.0);

        float R = mix(7.0, 44.0, rSize * rSize * rSize) * iDp;   // 작은 방울이 훨씬 많다
        float life = mix(0.18, 0.95, rLife);                 // 터지는 시점
        float m = min(ph, life);                             // 터진 뒤에는 그 자리에 멈춘다

        // 왼쪽 가장자리에서 나와 오른쪽 위로 흘러간다. 좌우로 살짝 흔들린다.
        float2 c;
        c.x = iResolution.x * (-0.04 + 0.14 * rX)
            + m * iResolution.x * (0.35 + 0.9 * rDrift)
            + sin(m * period * 1.3 + rSeed * TAU) * 14.0 * iDp;
        c.y = iResolution.y * (0.72 + 0.3 * rX) - m * iResolution.y * (0.45 + 0.6 * rSeed);

        float2 d = xy - c;
        float dist = length(d);
        if (dist > R * 2.4) { continue; }
        float ang = atan(d.y, d.x);

        float3 srcRgb = float3(0.0);
        float srcA = 0.0;

        if (ph < life) {
            // --- 떠오르는 방울 ---
            float grow = smoothstep(0.0, 0.05, ph);          // 나올 때 부풀어 오른다
            float wob = 1.0 + 0.035 * sin(ang * 2.0 + iTime * 3.0 + rSeed * TAU);
            float Rn = R * grow * wob;
            float n = dist / max(Rn, 1.0);
            if (n < 1.0) {
                float aa = 1.0 - smoothstep(Rn - 1.5 * iDp, Rn, dist);
                float rim = pow(n, 4.0);
                // 얇은 막의 무지갯빛: 위치·각도·시간에 따라 색상이 돈다.
                float3 film = 0.5 + 0.5 * cos(TAU * (n * 0.9 + ang / TAU + iTime * 0.08 + rSeed)
                    + float3(0.0, 2.1, 4.2));
                float edge = smoothstep(0.86, 0.98, n);
                float2 q1 = d / Rn - float2(-0.38, -0.42);
                float2 q2 = d / Rn - float2(0.42, 0.46);
                float spec = exp(-dot(q1, q1) * 28.0) * 0.95 + exp(-dot(q2, q2) * 60.0) * 0.35;

                srcA = clamp(0.04 + 0.55 * rim + 0.3 * edge + spec, 0.0, 1.0) * aa;
                srcRgb = mix(film, float3(1.0), clamp(0.08 + 0.22 * edge + spec, 0.0, 1.0));
            }
        } else {
            // --- 터지는 순간 ---
            float q = (ph - life) * period / 0.3;
            if (q < 1.0) {
                float fade = (1.0 - q) * (1.0 - q);
                float ringR = R * (1.0 + 0.45 * q);
                float ring = 1.0 - smoothstep(0.0, 1.2 * iDp, abs(dist - ringR));
                // 물방울 8개: 각도를 8칸으로 나눠 칸마다 하나씩.
                float seg = TAU / 8.0;
                float a0 = (floor((ang + rSeed * TAU) / seg) + 0.5) * seg - rSeed * TAU;
                float2 dp = c + float2(cos(a0), sin(a0)) * R * (1.0 + 0.9 * q) + float2(0.0, R * 0.5 * q * q);
                float drop = 1.0 - smoothstep(0.0, max(R * 0.09, 1.5 * iDp), distance(xy, dp));
                srcA = clamp(ring * 0.28 + drop * 0.9, 0.0, 1.0) * fade;
                srcRgb = float3(1.0);
            }
        }

        // 먼저 그린 방울 위에 겹쳐 올린다 (premultiplied alpha).
        rgb += srcRgb * srcA * (1.0 - alpha);
        alpha += srcA * (1.0 - alpha);
    }
    return half4(rgb, alpha);
}
"""

@Composable
fun BubblesScreen(onBack: () -> Unit) {
    val cover = rememberCover()
    val time by rememberShaderTime()
    val shader = remember { RuntimeShader(BUBBLES_SRC) }

    EffectScaffold(title = "비눗방울", onBack = onBack) {
        Image(
            bitmap = cover.asImageBitmap(),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxSize()
                .blur(40.dp),
        )
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.45f)),
        )
        // 앨범 커버는 손대지 않고 그대로 보여 준다. 방울은 그 위를 지나간다.
        Column(
            modifier = Modifier.align(Alignment.Center),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Image(
                bitmap = cover.asImageBitmap(),
                contentDescription = null,
                modifier = Modifier
                    .size(260.dp)
                    .shadow(24.dp, RoundedCornerShape(18.dp))
                    .clip(RoundedCornerShape(18.dp)),
            )
            Text(
                "SCENEDROME",
                color = Color.White,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 24.dp),
            )
            Text("RESCENE", color = Color.White.copy(alpha = 0.75f), fontSize = 15.sp)
        }
        Box(
            Modifier
                .fillMaxSize()
                .drawBehind {
                    shader.setFloatUniform("iResolution", size.width, size.height)
                    shader.setFloatUniform("iTime", time)
                    shader.setFloatUniform("iDp", density)
                    drawRect(ShaderBrush(shader))
                },
        )
        Text(
            "크기와 터지는 시점이 방울마다 다릅니다",
            color = Color.White.copy(alpha = 0.7f),
            fontSize = 13.sp,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 20.dp),
        )
    }
}
