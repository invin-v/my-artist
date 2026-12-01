package com.myartist.app.shaderlab.effects

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myartist.app.shaderlab.EffectScaffold
import com.myartist.app.shaderlab.hueMatrixValues
import com.myartist.app.shaderlab.rememberCover
import kotlin.math.roundToInt

/**
 * 유리 패널. 입력(content)은 "패널 뒤에 있는 화면"이고, 이 shader 는 그걸 두고
 *  1) 가장자리에서 안쪽으로 당겨 읽어 굴절처럼 보이게 하고
 *  2) R/G/B 를 조금씩 다른 위치에서 읽어 색이 갈라지게 하고
 *  3) 테두리에 빛을 얹는다.
 * blur 는 플랫폼 RenderEffect 로 먼저 적용하고, 그 결과를 이 shader 가 받는다.
 */
private const val GLASS_SRC = """
uniform shader content;
uniform float2 iSize;
uniform float iRadius;
uniform float iEdge;        // 굴절이 일어나는 가장자리 폭(px)
uniform float iRefraction;  // 굴절 세기(px)

float sdRoundRect(float2 p, float2 halfSize, float r) {
    float2 q = abs(p) - halfSize + r;
    return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
}

half4 main(float2 xy) {
    float2 halfSize = iSize * 0.5;
    float2 p = xy - halfSize;
    float d = sdRoundRect(p, halfSize, iRadius);   // 안쪽은 음수, 테두리가 0

    float edge = smoothstep(-iEdge, 0.0, d);       // 가운데 0 → 테두리 1
    float bend = edge * edge;
    float2 dir = normalize(p + float2(0.0001));
    float2 uv = xy - dir * bend * iRefraction;

    float split = bend * iRefraction * 0.12;
    half4 col;
    col.r = content.eval(uv - dir * split).r;
    col.g = content.eval(uv).g;
    col.b = content.eval(uv + dir * split).b;
    col.a = 1.0;

    // 유리 자체의 옅은 흰 기운.
    col.rgb = mix(col.rgb, half3(1.0), 0.10);

    // 왼쪽 위에서 빛이 온다고 보고 테두리에 하이라이트.
    float rim = smoothstep(-3.0, -0.5, d);
    float light = clamp(dot(dir, float2(-0.7071, -0.7071)) * 0.5 + 0.5, 0.0, 1.0);
    col.rgb += rim * (0.10 + 0.45 * light * light);
    return col;
}
"""

@Composable
fun GlassScreen(onBack: () -> Unit) {
    val cover = rememberCover()
    val image = remember(cover) { cover.asImageBitmap() }
    // 뒤 배경을 한 번 기록해 두고, 유리 패널들이 같은 그림을 다시 가져다 그린다.
    val backdrop = rememberGraphicsLayer()
    var lensOffset by remember { mutableStateOf(Offset(60f, 700f)) }

    EffectScaffold(title = "Glass 미니 플레이어", onBack = onBack) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .drawWithContent {
                    backdrop.record { this@drawWithContent.drawContent() }
                    drawLayer(backdrop)
                }
                .verticalScroll(rememberScrollState())
                .statusBarsPadding()
                .padding(top = 60.dp, start = 16.dp, end = 16.dp, bottom = 140.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("스크롤하거나 동그란 렌즈를 끌어 보세요", color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp)
            listOf(0f, 70f, 150f, 220f, 300f).forEachIndexed { i, hue ->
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

        // 끌 수 있는 렌즈: blur 없이 굴절만 강하게.
        GlassSurface(
            backdrop = backdrop,
            cornerRadius = 55.dp,
            blur = 0.dp,
            edge = 55.dp,
            refraction = 38.dp,
            modifier = Modifier
                .offset { IntOffset(lensOffset.x.roundToInt(), lensOffset.y.roundToInt()) }
                .size(110.dp)
                .pointerInput(Unit) {
                    detectDragGestures { change, drag ->
                        change.consume()
                        lensOffset += drag
                    }
                },
        ) {}

        // 미니 플레이어: blur 를 주고 가장자리만 살짝 굴절.
        GlassSurface(
            backdrop = backdrop,
            cornerRadius = 26.dp,
            blur = 14.dp,
            edge = 22.dp,
            refraction = 18.dp,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(16.dp)
                .fillMaxWidth()
                .height(76.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Image(
                    bitmap = image,
                    contentDescription = null,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(10.dp)),
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("SCENEDROME", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Text("RESCENE", color = Color.White.copy(alpha = 0.75f), fontSize = 12.sp)
                }
                Text("❚❚", color = Color.White, fontSize = 18.sp)
            }
        }
    }
}

@Composable
private fun GlassSurface(
    backdrop: GraphicsLayer,
    cornerRadius: Dp,
    blur: Dp,
    edge: Dp,
    refraction: Dp,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val shader = remember { RuntimeShader(GLASS_SRC) }
    var position by remember { mutableStateOf(Offset.Zero) }

    Box(modifier) {
        Box(
            Modifier
                .matchParentSize()
                .onGloballyPositioned { position = it.positionInRoot() }
                .graphicsLayer {
                    shader.setFloatUniform("iSize", size.width, size.height)
                    shader.setFloatUniform("iRadius", cornerRadius.toPx())
                    shader.setFloatUniform("iEdge", edge.toPx())
                    shader.setFloatUniform("iRefraction", refraction.toPx())
                    val glass = RenderEffect.createRuntimeShaderEffect(shader, "content")
                    val blurPx = blur.toPx()
                    val effect = if (blurPx > 0f) {
                        // chain(바깥, 안쪽): 안쪽(blur)이 먼저, 그 결과에 유리 shader.
                        RenderEffect.createChainEffect(
                            glass,
                            RenderEffect.createBlurEffect(blurPx, blurPx, Shader.TileMode.CLAMP),
                        )
                    } else {
                        glass
                    }
                    renderEffect = effect.asComposeRenderEffect()
                    shape = RoundedCornerShape(cornerRadius)
                    clip = true
                }
                .drawBehind {
                    // 패널이 화면에서 차지하는 위치만큼 배경을 반대로 밀어, 정확히 "뒤에 있는 부분"을 그린다.
                    translate(-position.x, -position.y) { drawLayer(backdrop) }
                },
        )
        content()
    }
}
