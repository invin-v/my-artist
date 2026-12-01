package com.myartist.app.shaderlab.effects

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myartist.app.shaderlab.EffectScaffold
import com.myartist.app.shaderlab.hueMatrixValues
import com.myartist.app.shaderlab.rememberCover

/**
 * y 위치에 따라 blur 반경이 달라지는 blur. 플랫폼 blur 는 반경이 화면 전체에 하나뿐이라 shader 로 직접 만든다.
 * 한 방향으로만 17번 읽는 shader 를 가로·세로 두 번 적용해서(총 34번) 2차원 blur 를 싸게 만든다.
 */
private const val PROGRESSIVE_BLUR_SRC = """
uniform shader content;
uniform float2 iDir;        // (1,0) 가로 또는 (0,1) 세로
uniform float iHeight;      // blur 가 걸리는 상단 영역 높이(px)
uniform float iMaxRadius;   // 맨 위에서의 blur 반경(px)

half4 main(float2 xy) {
    float k = 1.0 - smoothstep(0.0, iHeight, xy.y);
    float radius = k * k * iMaxRadius;
    if (radius < 0.5) {
        return content.eval(xy);
    }
    half4 acc = half4(0.0);
    float wsum = 0.0;
    for (int i = -8; i <= 8; i++) {
        float f = float(i) / 8.0;
        float w = exp(-f * f * 2.5);
        acc += content.eval(xy + iDir * f * radius) * w;
        wsum += w;
    }
    half4 col = acc / wsum;
    // 위쪽을 조금 어둡게 눌러 제목이 잘 읽히게 한다.
    col.rgb *= 1.0 - 0.35 * k;
    return col;
}
"""

@Composable
fun ProgressiveBlurScreen(onBack: () -> Unit) {
    val cover = rememberCover()
    val image = remember(cover) { cover.asImageBitmap() }
    val horizontal = remember { RuntimeShader(PROGRESSIVE_BLUR_SRC) }
    val vertical = remember { RuntimeShader(PROGRESSIVE_BLUR_SRC) }

    EffectScaffold(title = "Progressive blur", onBack = onBack) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val height = 190.dp.toPx()
                    val radius = 26.dp.toPx()
                    horizontal.setFloatUniform("iDir", 1f, 0f)
                    horizontal.setFloatUniform("iHeight", height)
                    horizontal.setFloatUniform("iMaxRadius", radius)
                    vertical.setFloatUniform("iDir", 0f, 1f)
                    vertical.setFloatUniform("iHeight", height)
                    vertical.setFloatUniform("iMaxRadius", radius)
                    renderEffect = RenderEffect
                        .createChainEffect(
                            RenderEffect.createRuntimeShaderEffect(vertical, "content"),
                            RenderEffect.createRuntimeShaderEffect(horizontal, "content"),
                        )
                        .asComposeRenderEffect()
                    clip = true
                },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(top = 64.dp, start = 16.dp, end = 16.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(
                    "스크롤하면 콘텐츠가 위로 올라가며 점점 흐려집니다",
                    color = Color.White.copy(alpha = 0.7f),
                    fontSize = 13.sp,
                )
                listOf(0f, 300f, 220f, 150f, 70f).forEachIndexed { i, hue ->
                    Box {
                        Image(
                            bitmap = image,
                            contentDescription = null,
                            colorFilter = ColorFilter.colorMatrix(ColorMatrix(hueMatrixValues(hue))),
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(1f)
                                .clip(RoundedCornerShape(20.dp)),
                        )
                        Text(
                            "Track ${i + 1}",
                            color = Color.White,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(16.dp),
                        )
                    }
                }
            }
        }
    }
}
