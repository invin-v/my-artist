package com.myartist.app.shaderlab.effects

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myartist.app.shaderlab.EffectScaffold
import com.myartist.app.shaderlab.NOISE_AGSL
import com.myartist.app.shaderlab.rememberCover
import com.myartist.app.shaderlab.rememberShaderTime
import kotlin.math.floor

/**
 * 픽셀마다 무작위 값을 더하고 빼는 가장 단순한 shader.
 * 화면 오른쪽 절반(iSplit 오른쪽)에만 적용해 원본과 바로 비교할 수 있게 했다.
 * iSeed 를 프레임마다 바꾸면 필름처럼 입자가 계속 움직인다.
 */
private const val GRAIN_SRC = NOISE_AGSL + """
uniform shader content;
uniform float iSplit;
uniform float iAmount;
uniform float iSeed;

half4 main(float2 xy) {
    half4 c = content.eval(xy);
    if (xy.x < iSplit) {
        return c;
    }
    float n = hash21(xy + float2(iSeed * 37.0, iSeed * 91.0)) - 0.5;
    c.rgb = clamp(c.rgb + n * iAmount, 0.0, 1.0) * c.a;
    return c;
}
"""

@Composable
fun FilmGrainScreen(onBack: () -> Unit) {
    val cover = rememberCover()
    val shader = remember { RuntimeShader(GRAIN_SRC) }
    val time by rememberShaderTime()
    var amount by remember { mutableFloatStateOf(0.14f) }

    EffectScaffold(title = "Film grain", onBack = onBack) {
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(top = 60.dp),
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .graphicsLayer {
                        shader.setFloatUniform("iSplit", size.width / 2f)
                        shader.setFloatUniform("iAmount", amount)
                        // 초당 24번만 입자를 바꿔 필름 느낌을 낸다.
                        shader.setFloatUniform("iSeed", floor(time * 24f) % 64f)
                        renderEffect = RenderEffect
                            .createRuntimeShaderEffect(shader, "content")
                            .asComposeRenderEffect()
                        // clip 을 안 걸면 shader 결과가 layer 밖까지 번져 그려진다.
                        clip = true
                    },
            ) {
                Column(Modifier.fillMaxSize()) {
                    // 어두운 gradient: 원본 쪽은 색 띠(banding)가 보이기 쉬운 조건.
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .background(
                                Brush.verticalGradient(listOf(Color(0xFF0E1020), Color(0xFF1B2B55), Color(0xFF3B2A4A))),
                            ),
                    )
                    Image(
                        bitmap = cover.asImageBitmap(),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                    )
                }
                // 가운데 구분선과 라벨 (이 Box 안이라 오른쪽 라벨에도 grain 이 걸린다).
                Box(
                    Modifier
                        .align(Alignment.Center)
                        .width(1.dp)
                        .fillMaxHeight()
                        .background(Color.White.copy(alpha = 0.7f)),
                )
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                ) {
                    Text("원본", color = Color.White, fontSize = 13.sp, modifier = Modifier.weight(1f))
                    Text("Grain", color = Color.White, fontSize = 13.sp, modifier = Modifier.weight(1f).padding(start = 12.dp))
                }
            }
            Row(
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("세기", color = Color.White, fontSize = 13.sp, modifier = Modifier.padding(end = 12.dp))
                Slider(value = amount, onValueChange = { amount = it }, valueRange = 0f..0.4f)
            }
        }
    }
}
