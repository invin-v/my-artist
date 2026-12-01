package com.myartist.app.shaderlab.effects

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myartist.app.shaderlab.EffectScaffold
import com.myartist.app.shaderlab.extractColors
import com.myartist.app.shaderlab.rememberCover
import com.myartist.app.shaderlab.rememberShaderTime
import com.myartist.app.shaderlab.setColor3
import kotlin.math.roundToInt

/**
 * 흰 글자로 그려진 가사(content)를 받아 줄 위치에 따라 다르게 처리한다.
 *  - 현재 줄 (iTop~iBottom): 왼쪽부터 iProgress 만큼 밝게 채우고, 채워진 부분 둘레에 glow.
 *  - 나머지 줄: 현재 줄에서 멀수록 어둡고 흐리게.
 * glow 는 글자의 alpha 를 주변 원 위에서 여러 번 읽어 평균 낸 값(= 간단한 blur)이다.
 */
private const val LYRIC_SRC = """
uniform shader content;
uniform float iTop;
uniform float iBottom;
uniform float iLeft;
uniform float iWidth;
uniform float iProgress;
uniform float iTime;
uniform float iDp;
uniform float3 iAccent;

half4 main(float2 xy) {
    float h = iBottom - iTop;
    float mid = (iTop + iBottom) * 0.5;
    // 현재 줄에서 몇 줄 떨어져 있는지 (0 = 현재 줄 안).
    float dist = max(abs(xy.y - mid) - h * 0.5, 0.0) / h;
    float active = 1.0 - smoothstep(0.0, 0.5, dist);

    // 멀리 있는 줄일수록 넓게 읽어 흐리게 만든다.
    float r = min(dist, 4.0) * 1.6 * iDp;
    float a = content.eval(xy).a;
    for (int i = 0; i < 8; i++) {
        float an = float(i) * 0.7854;
        a += content.eval(xy + float2(cos(an), sin(an)) * r).a;
    }
    a /= 9.0;

    float edge = iLeft + iProgress * iWidth;
    float fill = (1.0 - smoothstep(edge - 10.0 * iDp, edge + 10.0 * iDp, xy.x)) * active;
    float textAlpha = mix(0.36 * (1.0 - 0.12 * min(dist, 4.0)), mix(0.55, 1.0, fill), active);

    // glow: 두 겹의 원 위에서 alpha 를 읽는다.
    float g = 0.0;
    float R = (10.0 + 2.0 * sin(iTime * 3.0)) * iDp;
    for (int i = 0; i < 12; i++) {
        float an = float(i) * 0.5236;
        float2 o = float2(cos(an), sin(an));
        g += content.eval(xy + o * R).a + content.eval(xy + o * R * 0.5).a;
    }
    g /= 24.0;
    float glowFill = (1.0 - smoothstep(edge - 10.0 * iDp, edge + 30.0 * iDp, xy.x)) * active;
    float glow = g * glowFill * 2.6;

    // 채워진 글자는 강조색을 살짝 머금게 한다.
    float3 textColor = mix(float3(1.0), mix(float3(1.0), iAccent, 0.3), fill);
    float3 rgb = textColor * a * textAlpha + iAccent * glow;
    float alpha = clamp(a * textAlpha + glow, 0.0, 1.0);
    return half4(min(rgb, float3(alpha)), alpha);
}
"""

// 화면 확인용으로 직접 쓴 샘플 문장 (실제 곡 가사 아님).
private val sampleLines = listOf(
    "푸른 물결 위로 빛이 번지고",
    "투명한 방울이 천천히 떠올라",
    "화면 속 장면이 다시 시작돼",
    "분홍빛 글자가 하늘에 걸리면",
    "우리는 조용히 숨을 고르고",
    "다음 장면으로 걸어 들어가",
    "여름 한 조각을 꺼내어 본다",
)

private const val SECONDS_PER_LINE = 3.2f

@Composable
fun LyricGlowScreen(onBack: () -> Unit) {
    val cover = rememberCover()
    val accent = remember(cover) {
        // 커버의 주된 색과 가장 다른 색을 강조색으로 쓰고, 조금 밝게 올린다.
        lerp(extractColors(cover).getOrElse(1) { Color(0xFFFF8FB1) }, Color.White, 0.15f)
    }
    val timeState = rememberShaderTime()
    val shader = remember { RuntimeShader(LYRIC_SRC) }

    val density = LocalDensity.current
    val textStyle = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Color.White)
    val measurer = rememberTextMeasurer()
    val lineWidths = remember(density) {
        sampleLines.map { measurer.measure(it, textStyle, maxLines = 1).size.width.toFloat() }
    }

    // 줄 번호는 3.2초에 한 번만 바뀌므로 derivedStateOf 로 감싸 recomposition 을 줄인다.
    val index by remember {
        derivedStateOf { (timeState.value / SECONDS_PER_LINE).toInt() % sampleLines.size }
    }
    val scroll by animateFloatAsState(index.toFloat(), tween(500), label = "lyricScroll")

    val lineHeight = 58.dp
    val leftPadding = 28.dp

    EffectScaffold(title = "가사 Glow", onBack = onBack) {
        Image(
            bitmap = cover.asImageBitmap(),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxSize()
                .blur(48.dp),
        )
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.55f)),
        )

        BoxWithConstraints(Modifier.fillMaxSize()) {
            val lineHeightPx = with(density) { lineHeight.toPx() }
            val anchorY = with(density) { maxHeight.toPx() } * 0.38f

            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val time = timeState.value
                        val inLine = (time / SECONDS_PER_LINE) % 1f
                        // 줄이 바뀌기 조금 전에 끝까지 채워지도록 1.2배 빠르게.
                        val progress = (inLine * 1.2f).coerceIn(0f, 1f)
                        shader.setFloatUniform("iTop", anchorY)
                        shader.setFloatUniform("iBottom", anchorY + lineHeightPx)
                        shader.setFloatUniform("iLeft", leftPadding.toPx())
                        shader.setFloatUniform("iWidth", lineWidths[index])
                        shader.setFloatUniform("iProgress", progress)
                        shader.setFloatUniform("iTime", time)
                        shader.setFloatUniform("iDp", this.density)
                        shader.setColor3("iAccent", accent)
                        // uniform 을 바꾼 뒤에는 RenderEffect 를 새로 만들어야 반영된다.
                        renderEffect = RenderEffect
                            .createRuntimeShaderEffect(shader, "content")
                            .asComposeRenderEffect()
                        clip = true
                    },
            ) {
                Column(
                    Modifier
                        .offset { IntOffset(0, (anchorY - scroll * lineHeightPx).roundToInt()) }
                        .padding(start = leftPadding),
                ) {
                    sampleLines.forEach { line ->
                        Box(Modifier.height(lineHeight), contentAlignment = Alignment.CenterStart) {
                            Text(line, style = textStyle, maxLines = 1, softWrap = false)
                        }
                    }
                }
            }
        }
    }
}
