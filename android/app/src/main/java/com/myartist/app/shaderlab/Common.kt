package com.myartist.app.shaderlab


import android.graphics.Bitmap
import com.myartist.app.R
import android.graphics.BitmapFactory
import android.graphics.RuntimeShader
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.palette.graphics.Palette
import kotlin.math.cos
import kotlin.math.sin

/** 여러 shader 가 같이 쓰는 noise 함수. 각 shader 소스 앞에 붙여서 쓴다. */
const val NOISE_AGSL = """
float hash21(float2 p) {
    // 픽셀 좌표를 그대로 넣어도 줄무늬가 생기지 않는 hash.
    float3 p3 = fract(float3(p.x, p.y, p.x) * 0.1031);
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.x + p3.y) * p3.z);
}
float vnoise(float2 p) {
    float2 i = floor(p);
    float2 f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    float a = hash21(i);
    float b = hash21(i + float2(1.0, 0.0));
    float c = hash21(i + float2(0.0, 1.0));
    float d = hash21(i + float2(1.0, 1.0));
    return mix(mix(a, b, f.x), mix(c, d, f.x), f.y);
}
float fbm(float2 p) {
    float v = 0.0;
    float amp = 0.5;
    for (int i = 0; i < 4; i++) {
        v += amp * vnoise(p);
        p = p * 2.02 + float2(13.1, 7.7);
        amp *= 0.5;
    }
    return v;
}
"""

/** 화면이 그려지는 동안 계속 증가하는 초 단위 시간. shader 의 iTime 으로 넘긴다. */
@Composable
fun rememberShaderTime(): State<Float> = produceState(0f) {
    val start = withFrameNanos { it }
    while (true) {
        withFrameNanos { value = (it - start) / 1_000_000_000f }
    }
}

@Composable
fun rememberCover(): Bitmap {
    val context = LocalContext.current
    return remember { BitmapFactory.decodeResource(context.resources, R.drawable.album_cover) }
}

/**
 * 커버에서 색 4개를 뽑는다. [0] 은 가장 넓게 쓰인 색이고,
 * 나머지는 이미 고른 색들과 가장 멀리 떨어진 색을 차례로 고른다 (비슷한 색만 뽑히는 것 방지).
 */
fun extractColors(cover: Bitmap): List<Color> {
    val palette = Palette.from(cover).maximumColorCount(24).generate()
    val total = palette.swatches.sumOf { it.population }.coerceAtLeast(1)
    val candidates = palette.swatches
        .filter { it.population > total * 0.01 }
        .sortedByDescending { it.population }
        .map { Color(it.rgb) }
    if (candidates.isEmpty()) {
        return listOf(Color(0xFF2A6FDB), Color(0xFFFF8FB1), Color(0xFF7FD6F2), Color(0xFF123A6B))
    }
    val picked = mutableListOf(candidates.first())
    while (picked.size < 4) {
        val next = candidates.maxByOrNull { c -> picked.minOf { colorDistance(it, c) } } ?: break
        picked += next
    }
    return picked
}

private fun colorDistance(a: Color, b: Color): Float {
    val dr = a.red - b.red
    val dg = a.green - b.green
    val db = a.blue - b.blue
    return dr * dr + dg * dg + db * db
}

fun RuntimeShader.setColor3(name: String, color: Color) =
    setFloatUniform(name, color.red, color.green, color.blue)

/** 색조(hue)를 [degrees] 만큼 돌리는 4x5 color matrix 값. 같은 커버로 다른 느낌의 이미지를 만들 때 쓴다. */
fun hueMatrixValues(degrees: Float): FloatArray {
    val rad = Math.toRadians(degrees.toDouble())
    val c = cos(rad).toFloat()
    val s = sin(rad).toFloat()
    return floatArrayOf(
        0.213f + c * 0.787f - s * 0.213f, 0.715f - c * 0.715f - s * 0.715f, 0.072f - c * 0.072f + s * 0.928f, 0f, 0f,
        0.213f - c * 0.213f + s * 0.143f, 0.715f + c * 0.285f + s * 0.140f, 0.072f - c * 0.072f - s * 0.283f, 0f, 0f,
        0.213f - c * 0.213f - s * 0.787f, 0.715f - c * 0.715f + s * 0.715f, 0.072f + c * 0.928f + s * 0.072f, 0f, 0f,
        0f, 0f, 0f, 1f, 0f,
    )
}

/** 모든 효과 화면의 공통 틀: 전체 화면 콘텐츠 위에 뒤로가기와 제목을 얹는다. */
@Composable
fun EffectScaffold(
    title: String,
    onBack: () -> Unit,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0xFF0B0B10)),
    ) {
        content()
        Row(
            modifier = Modifier
                .statusBarsPadding()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onBack),
                contentAlignment = Alignment.Center,
            ) {
                Text("←", color = Color.White, fontSize = 22.sp)
            }
            Text(
                title,
                color = Color.White,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(start = 4.dp),
            )
        }
    }
}
