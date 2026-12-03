package com.myartist.app.shaderlab.effects

import android.graphics.RuntimeShader
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myartist.app.shaderlab.EffectScaffold
import com.myartist.app.shaderlab.rememberCover
import com.myartist.app.shaderlab.rememberShaderTime
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/**
 * 제비와 박씨 (흥부전).
 *
 * 제비가 씨를 물고 날아와 하늘에서 떨어뜨린다 → 씨가 떨어지며 박으로 자란다 → 부풀다가 금이 가고 터진다
 * → 꽃잎과 꽃가루가 흩날리며 그 자리에서 커버가 나온다.
 *
 * 배경(봄 하늘, 구름, 언덕, 터질 때의 섬광)만 Shader 이고, 움직이는 것은 모두 Canvas 로 그린다.
 * 제비·박·꽃잎의 위치는 전부 시간 하나로 계산하므로 기억해 둘 상태가 없다.
 */
private const val SWALLOW_BG_SRC = """
uniform float2 iResolution;
uniform float iTime;
uniform float2 iCenter;   // 박이 터지는 자리 (px)
uniform float iFlash;     // 터질 때의 섬광 0~1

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

float fbm(float2 p) {
    return 0.5 * noise(p) + 0.25 * noise(p * 2.1 + 3.7) + 0.125 * noise(p * 4.3 + 9.1);
}

half4 main(float2 xy) {
    float2 uv = xy / iResolution;
    float W = iResolution.x;

    // 봄 하늘과 해
    float3 col = mix(float3(0.22, 0.48, 0.84), float3(1.0, 0.90, 0.78), smoothstep(0.0, 0.8, uv.y));
    float2 ds = (xy - float2(0.80 * W, 0.20 * W)) / W;
    col += float3(1.0, 0.9, 0.6) * (exp(-dot(ds, ds) * 9.0) * 0.5 + exp(-dot(ds, ds) * 400.0));

    // 천천히 흐르는 구름
    float cloud = smoothstep(0.42, 0.62, fbm(float2(uv.x * 3.0 + iTime * 0.02, uv.y * 7.0)));
    col = mix(col, float3(1.0), cloud * 0.75 * (1.0 - smoothstep(0.25, 0.55, uv.y)));

    // 먼 언덕과 가까운 언덕
    float far = 0.72 + 0.03 * sin(uv.x * 5.0 + 1.0) + 0.015 * sin(uv.x * 13.0);
    col = mix(col, float3(0.56, 0.76, 0.58), step(far, uv.y));
    float near = 0.80 + 0.04 * sin(uv.x * 3.2 + 2.0) + 0.01 * sin(uv.x * 17.0);
    if (uv.y > near) {
        col = mix(float3(0.40, 0.66, 0.34), float3(0.20, 0.44, 0.24), (uv.y - near) / (1.0 - near));
        // 언덕에 핀 작은 꽃
        float2 g = xy / (W * 0.035);
        float2 id = floor(g);
        float h = hash(id + 7.0);
        float d = length(fract(g) - 0.5 - (float2(hash(id + 1.3), hash(id + 5.1)) - 0.5) * 0.5);
        float3 fc = h > 0.85 ? float3(1.0, 0.86, 0.3) : float3(1.0, 0.62, 0.78);
        col = mix(col, fc, (1.0 - smoothstep(0.08, 0.16, d)) * step(0.62, h));
    }

    // 터질 때의 섬광
    float2 dc = (xy - iCenter) / W;
    col += float3(1.0, 0.95, 0.8) * iFlash * exp(-dot(dc, dc) * 2.5);
    return half4(clamp(col, 0.0, 1.0), 1.0);
}
"""

private const val FLY_TIME = 4.0f        // 제비가 화면을 가로지르는 시간
private const val T_DROP = 2.0f          // 씨를 놓는 시각
private const val T_LAND = 4.6f          // 씨(박)가 자리에 닿는 시각
private const val T_BURST = 7.0f         // 터지는 시각
private const val T_TOTAL = 13.5f

private class Petal(
    val angle: Float, val speed: Float, val size: Float, val color: Color,
    val spin: Float, val phase: Float, val pollen: Boolean,
)

private val PETAL_COLORS = listOf(
    Color(0xFFFFB7D0), Color(0xFFFF8FB1), Color(0xFFFFE0EC), Color(0xFFFFFFFF), Color(0xFFFFD27A),
)

private fun makePetals(): List<Petal> {
    val rnd = Random(17)
    return List(230) { i ->
        val pollen = i >= 150                                    // 뒤의 80개는 노란 꽃가루
        Petal(
            angle = rnd.nextFloat() * 2f * PI.toFloat(),
            speed = 120f + 500f * rnd.nextFloat().pow(0.7f),     // dp/초
            size = if (pollen) 1.5f + 2f * rnd.nextFloat() else 6f + 8f * rnd.nextFloat(),
            color = if (pollen) Color(0xFFFFE27A) else PETAL_COLORS[rnd.nextInt(PETAL_COLORS.size)],
            spin = (rnd.nextFloat() - 0.5f) * 500f,
            phase = rnd.nextFloat() * 6.28f,
            pollen = pollen,
        )
    }
}

private fun smooth(a: Float, b: Float, x: Float): Float {
    val t = ((x - a) / (b - a)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

private fun easeOutBack(x: Float): Float {
    val t = x.coerceIn(0f, 1f) - 1f
    return 1f + 2.70158f * t * t * t + 1.70158f * t * t
}

/** 제비. 오른쪽을 보고, 몸 가운데가 원점. len = 몸 길이의 절반. flap = 날개 -1(아래)~1(위). */
private fun DrawScope.drawSwallow(len: Float, flap: Float) {
    val navy = Color(0xFF1B2A4A)
    // 두 갈래 꼬리
    for (sign in listOf(-1f, 1f)) {
        val tail = Path().apply {
            moveTo(-0.7f * len, 0f)
            lineTo(-2.0f * len, sign * 0.42f * len)
            lineTo(-0.9f * len, sign * 0.16f * len)
            close()
        }
        drawPath(tail, navy)
    }
    // 뒤쪽 날개
    val tipY = -1.5f * len * flap
    val farWing = Path().apply {
        moveTo(0.35f * len, -0.05f * len)
        lineTo(-0.75f * len, tipY * 0.85f)
        lineTo(-0.35f * len, 0f)
        close()
    }
    drawPath(farWing, Color(0xFF2B3D63))
    // 몸과 배
    drawOval(navy, Offset(-len, -0.3f * len), Size(2f * len, 0.6f * len))
    drawOval(Color(0xFFF3EFE6), Offset(-0.7f * len, 0f), Size(1.4f * len, 0.3f * len))
    // 머리, 붉은 목, 부리
    drawCircle(navy, 0.3f * len, Offset(0.85f * len, -0.06f * len))
    drawCircle(Color(0xFFB5452C), 0.13f * len, Offset(0.98f * len, 0.08f * len))
    val beak = Path().apply {
        moveTo(1.1f * len, -0.12f * len)
        lineTo(1.42f * len, 0f)
        lineTo(1.1f * len, 0.04f * len)
        close()
    }
    drawPath(beak, Color(0xFF30303A))
    drawCircle(Color.White, 0.05f * len, Offset(0.95f * len, -0.12f * len))
    // 앞쪽 날개
    val nearWing = Path().apply {
        moveTo(0.45f * len, 0f)
        lineTo(-0.55f * len, tipY)
        lineTo(-0.3f * len, 0.05f * len)
        close()
    }
    drawPath(nearWing, navy)
}

/**
 * 씨에서 박으로. grown = 0(갈색 씨)~1(연둣빛 박), crack = 금이 간 정도 0~1.
 */
private fun DrawScope.drawGourd(center: Offset, r: Float, grown: Float, crack: Float) {
    val base = lerp(Color(0xFFB98A52), Color(0xFFDDEBC3), grown)
    val light = lerp(Color(0xFFE2BC86), Color(0xFFFAFFF0), grown)
    val dark = lerp(Color(0xFF7A5327), Color(0xFF9DB87E), grown)

    if (crack > 0f) {
        drawCircle(
            Brush.radialGradient(
                listOf(Color(0xFFFFF2B0).copy(alpha = 0.7f * crack), Color.Transparent),
                center = center, radius = r * 1.7f,
            ),
            r * 1.7f, center,
        )
    }
    val w = r * 1.08f
    val h = r * 0.96f
    drawOval(
        Brush.radialGradient(
            listOf(light, base, dark),
            center = Offset(center.x - r * 0.3f, center.y - r * 0.35f), radius = r * 1.6f,
        ),
        Offset(center.x - w, center.y - h), Size(2f * w, 2f * h),
    )
    // 세로 골
    for (k in listOf(-0.5f, 0f, 0.5f)) {
        val rib = Path().apply {
            moveTo(center.x + k * w * 0.35f, center.y - h * 0.95f)
            quadraticBezierTo(center.x + k * w * 1.7f, center.y, center.x + k * w * 0.35f, center.y + h * 0.95f)
        }
        drawPath(rib, dark.copy(alpha = 0.3f * grown), style = Stroke(r * 0.03f))
    }
    // 꼭지
    val stem = Path().apply {
        moveTo(center.x, center.y - h * 0.96f)
        quadraticBezierTo(center.x + r * 0.05f, center.y - h * 1.2f, center.x + r * 0.22f, center.y - h * 1.22f)
    }
    drawPath(stem, Color(0xFF6B8E3A).copy(alpha = grown), style = Stroke(r * 0.09f, cap = StrokeCap.Round))
    drawOval(
        Color.White.copy(alpha = 0.35f),
        Offset(center.x - w * 0.62f, center.y - h * 0.7f), Size(w * 0.5f, h * 0.32f),
    )
    // 금: 가운데에서 바깥으로 지그재그
    if (crack > 0f) {
        for (i in 0 until 6) {
            val a = i * 1.047f + 0.4f
            val line = Path().apply {
                moveTo(center.x, center.y)
                for (s in 1..4) {
                    val d = r * 0.24f * s * crack
                    val bend = a + (if (s % 2 == 0) 0.22f else -0.22f)
                    lineTo(center.x + cos(bend) * d, center.y + sin(bend) * d)
                }
            }
            drawPath(line, Color(0xFFFFF7C8).copy(alpha = crack), style = Stroke(r * 0.045f * crack + 1f))
        }
    }
}

@Composable
fun SwallowSeedScreen(onBack: () -> Unit) {
    val cover = rememberCover()
    val coverImage = remember(cover) { cover.asImageBitmap() }
    val time by rememberShaderTime()
    val shader = remember { RuntimeShader(SWALLOW_BG_SRC) }
    val petals = remember { makePetals() }
    val coverSide = 240.dp

    EffectScaffold(title = "제비와 박씨", onBack = onBack) {
        Box(
            Modifier
                .fillMaxSize()
                .drawBehind {
                    val t = time % T_TOTAL
                    val w = size.width
                    val h = size.height
                    val dp = density
                    val center = Offset(w / 2f, h * 0.46f)
                    val sinceBurst = t - T_BURST

                    shader.setFloatUniform("iResolution", w, h)
                    shader.setFloatUniform("iTime", time)
                    shader.setFloatUniform("iCenter", center.x, center.y)
                    shader.setFloatUniform("iFlash", if (sinceBurst > 0f) exp(-sinceBurst * 3f) else 0f)
                    drawRect(ShaderBrush(shader))

                    // --- 제비: 왼쪽에서 날아와 가운데 위에서 씨를 놓고 오른쪽으로 나간다 ---
                    fun swallowAt(time: Float): Offset {
                        val u = time / FLY_TIME
                        return Offset(w * (-0.2f + 1.4f * u), h * 0.20f - h * 0.05f * sin(u * PI.toFloat()))
                    }
                    val bird = swallowAt(t)
                    val ahead = swallowAt(t + 0.05f)
                    val heading = atan2(ahead.y - bird.y, ahead.x - bird.x) * (180f / PI.toFloat())
                    val birdLen = 20f * dp
                    val dropPos = swallowAt(T_DROP).let { Offset(it.x + birdLen * 1.4f, it.y + birdLen * 0.2f) }

                    // --- 씨 → 박 ---
                    if (t < T_BURST) {
                        val pos: Offset
                        val r: Float
                        val grown: Float
                        var crack = 0f
                        if (t < T_DROP) {
                            // 부리에 물려 있다
                            pos = Offset(bird.x + birdLen * 1.4f, bird.y + birdLen * 0.2f)
                            r = 5f * dp
                            grown = 0f
                        } else if (t < T_LAND) {
                            // 떨어지면서 자란다
                            val f = (t - T_DROP) / (T_LAND - T_DROP)
                            val e = f * f * (3f - 2f * f)
                            pos = Offset(
                                dropPos.x + (center.x - dropPos.x) * e + sin(f * 7f) * 12f * dp * (1f - f),
                                dropPos.y + (center.y - dropPos.y) * e,
                            )
                            r = (5f + 37f * f.pow(1.5f)) * dp
                            grown = smooth(0.2f, 0.9f, f)
                        } else {
                            // 자리에서 부풀다가 금이 간다
                            val s = (t - T_LAND) / (T_BURST - T_LAND)
                            val shake = s * s * 5f * dp
                            pos = Offset(
                                center.x + sin(t * 47f) * shake,
                                center.y + cos(t * 53f) * shake,
                            )
                            r = (42f + 66f * s.pow(1.3f) + sin(t * 12f) * 3f * s) * dp
                            grown = 1f
                            crack = smooth(0.45f, 1f, s)
                        }
                        translate(pos.x, pos.y) {
                            rotate(if (t < T_LAND) t * 140f * (1f - smooth(T_DROP, T_LAND, t)) else 0f, pivot = Offset.Zero) {
                                drawGourd(Offset.Zero, r, grown, crack)
                            }
                        }
                    }

                    if (t < FLY_TIME) {
                        translate(bird.x, bird.y) {
                            rotate(heading, pivot = Offset.Zero) {
                                drawSwallow(birdLen, sin(t * 18f))
                            }
                        }
                    }

                    // --- 터진 뒤: 커버가 나오고 꽃잎과 꽃가루가 흩날린다 ---
                    if (sinceBurst > 0f) {
                        val pop = easeOutBack(sinceBurst / 0.8f)
                        val side = coverSide.toPx()
                        drawCircle(
                            Brush.radialGradient(
                                listOf(Color.White.copy(alpha = 0.55f * exp(-sinceBurst * 1.2f)), Color.Transparent),
                                center = center, radius = side,
                            ),
                            side, center,
                        )
                        scale(pop.coerceAtLeast(0.01f), pivot = center) {
                            rotate((1f - pop) * -14f, pivot = center) {
                                val left = center.x - side / 2f
                                val top = center.y - side / 2f
                                val path = Path().apply {
                                    addRoundRect(
                                        RoundRect(Rect(left, top, left + side, top + side), CornerRadius(16.dp.toPx())),
                                    )
                                }
                                clipPath(path) {
                                    drawImage(
                                        coverImage,
                                        dstOffset = IntOffset(left.roundToInt(), top.roundToInt()),
                                        dstSize = IntSize(side.roundToInt(), side.roundToInt()),
                                        alpha = (sinceBurst * 5f).coerceAtMost(1f),
                                    )
                                }
                            }
                        }

                        val fade = 1f - smooth(3.6f, 5.4f, sinceBurst)
                        for (p in petals) {
                            // 처음엔 빠르게 퍼지다가 공기에 막혀 느려지고, 천천히 가라앉으며 흔들린다
                            val dist = p.speed * dp * (1f - exp(-2.2f * sinceBurst)) / 2.2f
                            val x = center.x + cos(p.angle) * dist + sin(sinceBurst * 2f + p.phase) * 14f * dp
                            val y = center.y + sin(p.angle) * dist + 28f * dp * sinceBurst * sinceBurst
                            if (p.pollen) {
                                drawCircle(p.color.copy(alpha = 0.9f * fade), p.size * dp, Offset(x, y))
                            } else {
                                val flutter = abs(cos(sinceBurst * 5f + p.phase)).coerceAtLeast(0.25f)
                                val pw = p.size * dp
                                rotate(p.spin * sinceBurst + p.phase * 57f, pivot = Offset(x, y)) {
                                    drawOval(
                                        p.color.copy(alpha = 0.92f * fade),
                                        Offset(x - pw / 2f, y - pw * 0.3f * flutter),
                                        Size(pw, pw * 0.6f * flutter),
                                    )
                                }
                            }
                        }
                    }

                    // 한 바퀴의 처음과 끝을 부드럽게 잇는다
                    val veil = (1f - smooth(0f, 0.5f, t)) + smooth(T_TOTAL - 0.7f, T_TOTAL, t)
                    if (veil > 0f) drawRect(Color(0xFFFFF4E4).copy(alpha = veil.coerceAtMost(1f)))
                },
        )
        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .offset(y = coverSide / 2 + 34.dp)
                .graphicsLayer {
                    val t = time % T_TOTAL
                    alpha = smooth(T_BURST + 1.0f, T_BURST + 1.8f, t) * (1f - smooth(T_TOTAL - 0.9f, T_TOTAL - 0.3f, t))
                },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("SCENEDROME", color = Color(0xFF23324F), fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Text("RESCENE", color = Color(0xFF23324F).copy(alpha = 0.75f), fontSize = 15.sp)
        }
    }
}
