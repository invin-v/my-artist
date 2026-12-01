package com.myartist.app.shaderlab.effects

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.graphics.Shader
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myartist.app.shaderlab.EffectScaffold
import com.myartist.app.shaderlab.NOISE_AGSL
import com.myartist.app.shaderlab.hueMatrixValues
import com.myartist.app.shaderlab.rememberCover
import kotlinx.coroutines.launch

/**
 * 두 이미지(fromImg → toImg)를 iProgress(0~1)에 따라 섞는다. iMode 로 방식을 고른다.
 *  0 ripple  : 터치 지점에서 원이 퍼지고, 원 경계에서 물결처럼 좌표가 흔들린다
 *  1 dissolve: noise 값이 작은 곳부터 먼저 바뀌어 얼룩지듯 번진다
 *  2 melt    : 세로 줄마다 출발 시간이 달라 이전 화면이 아래로 녹아내린다
 */
private const val TRANSITION_SRC = NOISE_AGSL + """
uniform shader fromImg;
uniform shader toImg;
uniform float2 iRes;
uniform float2 iOrigin;
uniform float iProgress;
uniform float iMode;

half4 main(float2 xy) {
    float2 uv = xy / iRes;

    if (iMode < 0.5) {
        float maxR = length(max(iOrigin, iRes - iOrigin));
        float w = maxR * 0.14;
        float R = iProgress * (maxR + w * 2.0);
        float d = distance(xy, iOrigin);
        float2 dir = normalize(xy - iOrigin + float2(0.0001));
        float band = exp(-pow((d - R) / w, 2.0) * 4.0);
        float2 disp = dir * band * sin((d - R) / w * 6.0) * w * 0.35;
        float mask = 1.0 - smoothstep(R - w * 0.5, R, d);
        half4 col = mix(fromImg.eval(xy + disp), toImg.eval(xy + disp), mask);
        col.rgb += band * 0.18;
        return col;
    } else if (iMode < 1.5) {
        float n = fbm(uv * 5.0 + iOrigin / iRes);
        float th = iProgress * 1.3 - 0.15;
        float mask = smoothstep(n - 0.06, n + 0.06, th);
        half4 col = mix(fromImg.eval(xy), toImg.eval(xy), mask);
        // 바뀌는 경계선에 밝은 테두리.
        float rim = 1.0 - smoothstep(0.0, 0.07, abs(n - th));
        col.rgb += rim * half3(1.0, 0.75, 0.85) * 0.5 * step(0.001, iProgress) * step(iProgress, 0.999);
        return col;
    } else {
        float column = floor(uv.x * 48.0);
        float delay = hash21(float2(column, 3.0)) * 0.45;
        float fall = max(0.0, iProgress * 1.5 - delay);
        float offset = fall * fall * iRes.y * 1.1;
        if (xy.y < offset) {
            return toImg.eval(xy);
        }
        return fromImg.eval(float2(xy.x, xy.y - offset));
    }
}
"""

private val modes = listOf("Ripple", "Dissolve", "Melt")

/** 같은 커버의 색조만 돌려 "다음 곡 커버" 역할을 할 두 번째 이미지를 만든다. */
private fun hueShifted(src: Bitmap, degrees: Float): Bitmap {
    val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
    val paint = Paint().apply { colorFilter = ColorMatrixColorFilter(ColorMatrix(hueMatrixValues(degrees))) }
    Canvas(out).drawBitmap(src, 0f, 0f, paint)
    return out
}

@Composable
fun TransitionScreen(onBack: () -> Unit) {
    val cover = rememberCover()
    val second = remember(cover) { hueShifted(cover, 150f) }
    val shaderA = remember(cover) { BitmapShader(cover, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) }
    val shaderB = remember(second) { BitmapShader(second, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) }
    val runtime = remember { RuntimeShader(TRANSITION_SRC) }
    val matrix = remember { Matrix() }

    val progress = remember { Animatable(0f) }
    var flipped by remember { mutableStateOf(false) }
    var origin by remember { mutableStateOf(Offset.Zero) }
    var mode by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()

    EffectScaffold(title = "화면 전환", onBack = onBack) {
        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .padding(horizontal = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                modes.forEachIndexed { i, name ->
                    FilterChip(selected = mode == i, onClick = { mode = i }, label = { Text(name) })
                }
            }
            Box(
                Modifier
                    .padding(top = 16.dp)
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .clip(RoundedCornerShape(22.dp))
                    .pointerInput(Unit) {
                        detectTapGestures { tap ->
                            if (progress.isRunning) return@detectTapGestures
                            origin = tap
                            scope.launch {
                                progress.snapTo(0f)
                                progress.animateTo(1f, tween(1100, easing = LinearEasing))
                                // 전환이 끝나면 도착 이미지를 새 출발 이미지로 바꾼다.
                                flipped = !flipped
                                progress.snapTo(0f)
                            }
                        }
                    }
                    .drawBehind {
                        // bitmap 을 그리는 영역 크기에 맞게 늘린다.
                        matrix.setScale(size.width / cover.width, size.height / cover.height)
                        shaderA.setLocalMatrix(matrix)
                        shaderB.setLocalMatrix(matrix)
                        runtime.setInputShader("fromImg", if (flipped) shaderB else shaderA)
                        runtime.setInputShader("toImg", if (flipped) shaderA else shaderB)
                        runtime.setFloatUniform("iRes", size.width, size.height)
                        runtime.setFloatUniform("iOrigin", origin.x, origin.y)
                        runtime.setFloatUniform("iProgress", progress.value)
                        runtime.setFloatUniform("iMode", mode.toFloat())
                        drawRect(ShaderBrush(runtime))
                    },
            )
            Text(
                "이미지를 탭하면 그 지점에서 전환이 시작됩니다",
                color = Color.White.copy(alpha = 0.7f),
                fontSize = 13.sp,
                modifier = Modifier.padding(top = 20.dp),
            )
        }
    }
}
