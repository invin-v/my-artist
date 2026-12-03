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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myartist.app.shaderlab.EffectScaffold
import com.myartist.app.shaderlab.rememberCover
import com.myartist.app.shaderlab.rememberShaderTime
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * 방울 속 앨범.
 *
 * 커버가 큰 비눗방울 안에 든 채 아래에서 떠올라 화면을 한 바퀴 반 돌아다닌다.
 * 방울이 터지면 커버가 풀려나 제자리(가운데)로 찾아가 제 크기로 커진다.
 *
 *  - 뒤 Shader (iLayer = 0): 깊은 물빛 배경과 위에서 내려오는 빛
 *  - Canvas: 커버 (원본 그대로, 크기와 각도만 바뀐다)
 *  - 앞 Shader (iLayer = 1): 큰 방울의 얇은 막·무지갯빛·반짝임, 터질 때의 고리와 물방울, 주변의 작은 방울들
 *
 * 방울이 지나가는 길과 커버의 움직임은 모두 시간 하나로 계산한다.
 */
private const val BUBBLE_RIDE_SRC = """
uniform float2 iResolution;
uniform float iTime;
uniform float iDp;
uniform float iLayer;     // 0 = 뒤, 1 = 앞
uniform float3 iBubble;   // 큰 방울: x, y, 반지름 (px)
uniform float iPop;       // 터진 뒤 흐른 시간(초). 아직이면 음수

const float TAU = 6.2831853;

float rnd(float a, float b) {
    float3 p3 = fract(float3(a, b, a) * 0.1031);
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.x + p3.y) * p3.z);
}

float hash2(float2 p) {
    p = fract(p * float2(123.34, 456.21));
    p += dot(p, p + 45.32);
    return fract(p.x * p.y);
}

float noise(float2 p) {
    float2 i = floor(p);
    float2 f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    return mix(mix(hash2(i), hash2(i + float2(1.0, 0.0)), f.x),
               mix(hash2(i + float2(0.0, 1.0)), hash2(i + float2(1.0, 1.0)), f.x), f.y);
}

// 점 p 에서 선분 a-b 까지의 거리
float segDist(float2 p, float2 a, float2 b) {
    float2 pa = p - a;
    float2 ba = b - a;
    return length(pa - ba * clamp(dot(pa, ba) / max(dot(ba, ba), 1.0), 0.0, 1.0));
}

// 방울 하나. 돌려주는 값은 (색, 덮는 정도). thin 이 클수록 막이 가장자리에만 보인다.
float4 bubble(float2 xy, float2 c, float R, float seed, float thin) {
    float2 d = xy - c;
    float dist = length(d);
    if (dist > R * 1.15) { return float4(0.0); }
    float ang = atan(d.y, d.x);
    float wob = 1.0 + 0.03 * sin(ang * 2.0 + iTime * 3.0 + seed * TAU) + 0.02 * sin(ang * 3.0 - iTime * 2.2 + seed);
    float Rn = R * wob;
    float n = dist / max(Rn, 1.0);
    if (n >= 1.0) { return float4(0.0); }
    float aa = 1.0 - smoothstep(Rn - 1.5 * iDp, Rn, dist);
    float rim = pow(n, thin);
    // 얇은 막의 무지갯빛: 위치·각도·시간에 따라 색이 돈다
    float3 film = 0.5 + 0.5 * cos(TAU * (n * 0.9 + ang / TAU + iTime * 0.08 + seed) + float3(0.0, 2.1, 4.2));
    float edge = smoothstep(0.88, 0.985, n);
    float2 q1 = d / Rn - float2(-0.40, -0.44);
    float2 q2 = d / Rn - float2(0.44, 0.48);
    float spec = exp(-dot(q1, q1) * 30.0) * 0.95 + exp(-dot(q2, q2) * 70.0) * 0.4
        + exp(-pow((length(d / Rn - float2(-0.1, -0.1)) - 0.78) * 16.0, 2.0)) * smoothstep(0.2, -0.6, d.y / Rn + d.x / Rn) * 0.25;
    float a = clamp(0.03 + 0.5 * rim + 0.3 * edge + spec, 0.0, 1.0) * aa;
    float3 col = mix(film, float3(1.0), clamp(0.10 + 0.22 * edge + spec, 0.0, 1.0));
    return float4(col, a);
}

half4 main(float2 xy) {
    float W = iResolution.x;
    float H = iResolution.y;

    if (iLayer < 0.5) {
        // ---------- 뒤: 깊은 물빛 ----------
        float2 uv = xy / iResolution;
        float3 col = mix(float3(0.05, 0.22, 0.42), float3(0.01, 0.04, 0.12), smoothstep(0.0, 1.0, uv.y));
        // 위에서 비스듬히 내려오는 빛줄기
        float ray = noise(float2((uv.x + uv.y * 0.35) * 7.0, iTime * 0.12));
        col += float3(0.25, 0.55, 0.7) * pow(ray, 3.0) * (1.0 - uv.y) * 0.55;
        // 일렁이는 물빛
        float n = noise(uv * float2(3.0, 5.0) + float2(iTime * 0.05, -iTime * 0.03));
        col += float3(0.05, 0.16, 0.22) * (n - 0.5) * 0.6;
        float2 c = uv - 0.5;
        col *= 1.0 - dot(c, c) * 0.9;
        return half4(clamp(col, 0.0, 1.0), 1.0);
    }

    // ---------- 앞: 방울들 ----------
    float3 rgb = float3(0.0);
    float alpha = 0.0;

    // 주변을 떠오르는 작은 방울
    for (int i = 0; i < 16; i++) {
        float fi = float(i) + 1.0;
        float period = 6.0 + 6.0 * rnd(fi, 1.0);
        float tt = iTime / period + rnd(fi, 2.0);
        float k = floor(tt);
        float ph = fract(tt);
        float R = mix(5.0, 20.0, pow(rnd(fi, k + 3.0), 2.0)) * iDp;
        float2 c = float2(
            W * rnd(fi, k + 5.0) + sin(ph * period * 1.2 + fi) * 16.0 * iDp,
            H * (1.08 - 1.2 * ph));
        float4 b = bubble(xy, c, R, fi * 0.37, 4.0);
        b.a *= smoothstep(0.0, 0.08, ph) * (1.0 - smoothstep(0.85, 1.0, ph));
        rgb += b.rgb * b.a * (1.0 - alpha);
        alpha += b.a * (1.0 - alpha);
    }

    if (iPop < 0.0) {
        // 커버를 품은 큰 방울: 속은 살짝 물빛, 가장자리에만 막이 보인다
        float4 b = bubble(xy, iBubble.xy, iBubble.z, 0.5, 7.0);
        float inside = 1.0 - smoothstep(iBubble.z * 0.96, iBubble.z, length(xy - iBubble.xy));
        b.a = max(b.a, inside * 0.05);
        rgb += b.rgb * b.a * (1.0 - alpha);
        alpha += b.a * (1.0 - alpha);
    } else {
        float2 d = xy - iBubble.xy;
        float dist = length(d);
        float ang = atan(d.y, d.x);
        float R = iBubble.z;
        float q = iPop / 0.7;
        if (q < 1.0) {
            float fade = (1.0 - q) * (1.0 - q);
            // 1) 섬광: 아주 짧고 밝게
            float flash = exp(-dist * dist / (R * R * 0.6)) * exp(-iPop * 14.0) * 1.2;
            // 2) 막이 한 점(오른쪽 위)에서 찢어져 반대편으로 걷힌다
            float open = iPop / 0.16;
            float away = abs(atan(sin(ang + 0.9), cos(ang + 0.9)));          // 찢어진 점에서 0, 반대편에서 PI
            float torn = step(open * 3.1416, away) * step(open, 1.0)
                * (1.0 - smoothstep(0.0, 3.0 * iDp, abs(dist - R)));
            // 3) 빠른 흰 고리와 느린 무지갯빛 고리
            float ring1 = 1.0 - smoothstep(0.0, 2.0 * iDp, abs(dist - R * (1.0 + 1.7 * q)));
            float ring2 = 1.0 - smoothstep(0.0, 5.0 * iDp, abs(dist - R * (1.0 + 0.75 * q)));
            // 4) 꼬리를 끌며 튀는 물방울 22개: 빠르기와 크기가 제각각이고, 점점 느려지며 아래로 처진다
            float seg = TAU / 22.0;
            float id = floor(ang / seg);
            float a0 = (id + 0.5) * seg + (rnd(id + 40.0, 1.0) - 0.5) * seg * 0.8;
            float speed = 0.25 + 2.3 * pow(rnd(id + 20.0, 3.0), 1.5);
            float2 dir = float2(cos(a0), sin(a0));
            float2 head = iBubble.xy + dir * R * (1.0 + speed * q * (1.6 - 0.6 * q)) + float2(0.0, R * 0.9 * q * q);
            float2 tail = head - dir * R * 0.07 * speed * (1.0 - q);      // 빠른 방울만 꼬리가 길다
            float wd = max(R * (0.03 + 0.07 * pow(rnd(id + 7.0, 2.0), 2.0)), 2.0 * iDp);
            float drop = 1.0 - smoothstep(wd * 0.5, wd, segDist(xy, tail, head));
            // 5) 옅은 물안개
            float3 tint = 0.5 + 0.5 * cos(TAU * (ang / TAU + 0.2) + float3(0.0, 2.1, 4.2));
            float mist = exp(-dist * dist / (R * R * 1.8 * (1.0 + q))) * (1.0 - q) * 0.22;
            // 6) 여기저기서 반짝였다 사라지는 별빛
            float stars = 0.0;
            for (int i = 0; i < 8; i++) {
                float fi = float(i);
                float sa = rnd(fi + 3.0, 5.0) * TAU;
                float2 sp = iBubble.xy + float2(cos(sa), sin(sa)) * R * (0.6 + 1.3 * rnd(fi + 9.0, 1.0));
                float tw = sin(3.1416 * clamp((iPop - 0.05 * fi) / 0.35, 0.0, 1.0));
                float2 sd = abs(xy - sp) / (R * 0.16);
                stars += max(exp(-sd.x * 9.0 - sd.y), exp(-sd.y * 9.0 - sd.x)) * tw;
            }
            float3 add = float3(1.0) * (flash + torn * 0.75 + ring1 * 0.5 * fade + drop * 0.95 * fade + stars)
                + tint * (mist + ring2 * 0.45 * fade);
            float a = clamp(max(add.r, max(add.g, add.b)), 0.0, 1.0);
            rgb += min(add, float3(a)) * (1.0 - alpha);
            alpha += a * (1.0 - alpha);
        }
        // 7) 터진 자리에서 흩어져 떠오르는 작은 방울들
        if (iPop < 1.8) {
            for (int i = 0; i < 10; i++) {
                float fi = float(i);
                float ma = fi * 0.628 + rnd(fi + 11.0, 2.0);
                float reach = R * (1.0 + 1.4 * rnd(fi + 13.0, 4.0) * (1.0 - exp(-iPop * 2.5)));
                float2 mc = iBubble.xy + float2(cos(ma), sin(ma)) * reach - float2(0.0, 40.0 * iDp * iPop * iPop);
                float4 mb = bubble(xy, mc, (5.0 + 9.0 * rnd(fi + 17.0, 6.0)) * iDp, fi * 0.21, 4.0);
                mb.a *= smoothstep(0.0, 0.15, iPop) * (1.0 - smoothstep(1.2, 1.8, iPop));
                rgb += mb.rgb * mb.a * (1.0 - alpha);
                alpha += mb.a * (1.0 - alpha);
            }
        }
    }
    return half4(rgb, alpha);
}
"""

private const val T_RISE = 1.6f        // 아래에서 떠올라 도는 길에 올라서는 시각
private const val T_POP = 7.2f         // 방울이 터지는 시각
private const val RIDE_TOTAL = 13.0f

private fun ramp(a: Float, b: Float, x: Float): Float {
    val t = ((x - a) / (b - a)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

private fun backOut(x: Float): Float {
    val t = x.coerceIn(0f, 1f) - 1f
    return 1f + 2.70158f * t * t * t + 1.70158f * t * t
}

@Composable
fun BubbleRideScreen(onBack: () -> Unit) {
    val cover = rememberCover()
    val coverImage = remember(cover) { cover.asImageBitmap() }
    val time by rememberShaderTime()
    val back = remember { RuntimeShader(BUBBLE_RIDE_SRC) }
    val front = remember { RuntimeShader(BUBBLE_RIDE_SRC) }
    val coverSide = 250.dp

    EffectScaffold(title = "방울 속 앨범", onBack = onBack) {
        Box(
            Modifier
                .fillMaxSize()
                .drawBehind {
                    val t = time % RIDE_TOTAL
                    val w = size.width
                    val h = size.height
                    val dp = density
                    val rest = Offset(w / 2f, h * 0.45f)            // 커버의 제자리
                    val radius = 92f * dp                            // 큰 방울의 반지름

                    // 방울이 지나가는 길: 가운데를 중심으로 한 바퀴 반. 돌면서 살짝 출렁인다.
                    fun orbit(time: Float): Offset {
                        val u = (time - T_RISE) / (T_POP - T_RISE)
                        val ang = PI.toFloat() / 2f + u * 3f * PI.toFloat()      // 아래에서 시작해 시계 방향
                        val swell = 1f + 0.08f * sin(ang * 3f)
                        return Offset(
                            rest.x + w * 0.27f * cos(ang) * swell,
                            rest.y + h * 0.22f * sin(ang) * swell + 10f * dp * sin(time * 2.3f),
                        )
                    }
                    val ride = t.coerceAtMost(T_POP)
                    val bubble = if (ride < T_RISE) {
                        val e = 1f - (1f - ride / T_RISE).let { it * it * it }
                        val join = orbit(T_RISE)
                        Offset(join.x + sin(ride * 3f) * 14f * dp * (1f - e), h * 1.18f + (join.y - h * 1.18f) * e)
                    } else {
                        orbit(ride)
                    }
                    val sincePop = t - T_POP

                    // 커버: 방울 안에서는 작게 기울어 흔들리고, 풀려나면 제자리로 가며 커진다
                    val small = radius * 1.12f
                    var center = bubble
                    var side = small
                    var degrees = 13f * sin(t * 1.5f) + 4f * sin(t * 3.1f)
                    if (sincePop > 0f) {
                        val go = 1f - (1f - (sincePop / 0.9f).coerceAtMost(1f)).let { it * it * it }
                        center = Offset(bubble.x + (rest.x - bubble.x) * go, bubble.y + (rest.y - bubble.y) * go)
                        // 터지는 힘에 한 번 움찔했다가 커진다
                        side = small * (1f + 0.10f * exp(-sincePop * 12f)) + (coverSide.toPx() - small) * backOut(sincePop / 0.8f)
                        degrees *= exp(-sincePop * 5f) * cos(sincePop * 9f)
                    } else {
                        // 방울 속에서 살짝 늦게 따라오며 떠 있는 느낌
                        center = Offset(bubble.x + 5f * dp * sin(t * 1.9f), bubble.y + 6f * dp * cos(t * 1.4f))
                    }

                    fun setCommon(sh: RuntimeShader, layer: Float) {
                        sh.setFloatUniform("iResolution", w, h)
                        sh.setFloatUniform("iTime", time)
                        sh.setFloatUniform("iDp", dp)
                        sh.setFloatUniform("iLayer", layer)
                        sh.setFloatUniform("iBubble", bubble.x, bubble.y, radius)
                        sh.setFloatUniform("iPop", if (sincePop > 0f) sincePop else -1f)
                    }
                    setCommon(back, 0f)
                    drawRect(ShaderBrush(back))

                    rotate(degrees, pivot = center) {
                        val left = center.x - side / 2f
                        val top = center.y - side / 2f
                        val corner = CornerRadius(16f * dp * side / coverSide.toPx())
                        val path = Path().apply { addRoundRect(RoundRect(Rect(left, top, left + side, top + side), corner)) }
                        clipPath(path) {
                            drawImage(
                                coverImage,
                                dstOffset = IntOffset(left.roundToInt(), top.roundToInt()),
                                dstSize = IntSize(side.roundToInt(), side.roundToInt()),
                            )
                        }
                    }

                    setCommon(front, 1f)
                    drawRect(ShaderBrush(front))
                    // 터지는 순간 화면 전체가 아주 잠깐 밝아진다
                    if (sincePop > 0f && sincePop < 0.4f) {
                        drawRect(Color.White.copy(alpha = 0.22f * exp(-sincePop * 14f)))
                    }

                    // 한 바퀴의 처음과 끝을 잇는다
                    val veil = (1f - ramp(0f, 0.5f, t)) + ramp(RIDE_TOTAL - 0.7f, RIDE_TOTAL, t)
                    if (veil > 0f) drawRect(Color(0xFF020814).copy(alpha = veil.coerceAtMost(1f)))
                },
        )
        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .offset(y = coverSide / 2 + 14.dp)
                .graphicsLayer {
                    val t = time % RIDE_TOTAL
                    alpha = ramp(T_POP + 1.0f, T_POP + 1.8f, t) * (1f - ramp(RIDE_TOTAL - 1.0f, RIDE_TOTAL - 0.5f, t))
                },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("SCENEDROME", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Text("RESCENE", color = Color.White.copy(alpha = 0.7f), fontSize = 15.sp)
        }
    }
}
