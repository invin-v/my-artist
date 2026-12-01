package com.myartist.app.shaderlab.effects

import android.graphics.RuntimeShader
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myartist.app.shaderlab.EffectScaffold
import com.myartist.app.shaderlab.NOISE_AGSL
import com.myartist.app.shaderlab.extractColors
import com.myartist.app.shaderlab.rememberCover
import com.myartist.app.shaderlab.rememberShaderTime
import com.myartist.app.shaderlab.setColor3

/**
 * 색 4개를 noise 로 섞는 배경.
 * 핵심은 "domain warping": noise 로 좌표를 한 번 비틀고(q), 그 좌표로 다시 noise 를 읽어(r)
 * 물감이 번지는 듯한 모양을 만든다. iTime 을 조금씩 더해 천천히 흐르게 한다.
 */
private const val FLUID_SRC = NOISE_AGSL + """
uniform float2 iResolution;
uniform float iTime;
uniform float3 c0;
uniform float3 c1;
uniform float3 c2;
uniform float3 c3;

half4 main(float2 fragCoord) {
    float2 uv = fragCoord / iResolution;
    float2 p = uv;
    p.x *= iResolution.x / iResolution.y;

    float t = iTime * 0.12;
    float2 q = float2(fbm(p * 1.5 + float2(0.0, t)), fbm(p * 1.5 + float2(5.2, -t)));
    float2 r = float2(
        fbm(p * 1.2 + q * 2.0 + float2(1.7, 9.2) + t * 0.7),
        fbm(p * 1.2 + q * 2.0 + float2(8.3, 2.8) - t * 0.6));

    float3 col = mix(c0, c1, smoothstep(0.25, 0.75, r.x));
    col = mix(col, c2, smoothstep(0.35, 0.8, r.y));
    col = mix(col, c3, smoothstep(0.4, 0.8, q.x) * 0.6);

    // 가장자리를 살짝 어둡게 해서 가운데 콘텐츠에 시선이 가게 한다.
    float vignette = smoothstep(1.1, 0.25, distance(uv, float2(0.5, 0.45)));
    col *= mix(0.7, 1.0, vignette);

    // 아주 약한 grain 으로 색 띠(banding)를 가린다.
    col += (hash21(fragCoord) - 0.5) * 0.025;
    return half4(col, 1.0);
}
"""

@Composable
fun FluidGradientScreen(onBack: () -> Unit) {
    val cover = rememberCover()
    val colors = remember(cover) { extractColors(cover) }
    val time by rememberShaderTime()
    val shader = remember { RuntimeShader(FLUID_SRC) }

    EffectScaffold(title = "유체 Gradient 배경", onBack = onBack) {
        Box(
            Modifier
                .fillMaxSize()
                .drawBehind {
                    // time 을 여기서 읽으므로 매 프레임 "그리기 단계"만 다시 실행된다 (recomposition 없음).
                    shader.setFloatUniform("iResolution", size.width, size.height)
                    shader.setFloatUniform("iTime", time)
                    colors.forEachIndexed { i, c -> shader.setColor3("c$i", c) }
                    drawRect(ShaderBrush(shader))
                },
        )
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

            Row(
                modifier = Modifier.padding(top = 28.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("추출한 색", color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp)
                colors.forEach { c ->
                    Box(
                        Modifier
                            .size(22.dp)
                            .clip(CircleShape)
                            .background(c)
                            .border(1.dp, Color.White.copy(alpha = 0.6f), CircleShape),
                    )
                }
            }
        }
    }
}
