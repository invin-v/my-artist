package com.myartist.app.shaderlab.effects

import android.graphics.RuntimeShader
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myartist.app.shaderlab.EffectScaffold
import com.myartist.app.shaderlab.NOISE_AGSL
import com.myartist.app.shaderlab.rememberCover
import com.myartist.app.shaderlab.rememberShaderTime
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/**
 * 앨범 커버가 우주로 날아가 부풀다가 터지고, 조각들이 블랙홀로 빨려 들어간 뒤 다시 커버로 돌아온다.
 *
 * 역할 분담:
 *  - 배경(별·성운·블랙홀·섬광·충격파)은 shader 한 장이 그린다.
 *    블랙홀 주변에서는 "별을 읽는 좌표"를 중심 쪽으로 당겨서, 뒤의 별빛이 휘어 보이게 한다(중력 렌즈).
 *  - 커버 조각 100개는 Canvas 가 그린다. 조각마다 커버의 한 칸을 잘라 위치·회전·크기만 바꾼다.
 */
private const val SPACE_SRC = """
uniform float2 iResolution;
uniform float iTime;
uniform float iW;         // 화면 너비(px). 길이의 기준 단위
uniform float2 iCenter;   // 커버·블랙홀의 중심 (px)
uniform float iStretch;   // 별이 세로로 늘어나는 정도 (1 = 점, 클수록 빠르게 날아가는 느낌)
uniform float iScroll;    // 지금까지 날아간 거리 (px)
uniform float iHole;      // 블랙홀 반지름 (px, 0 이면 없음)
uniform float iFlash;     // 섬광 0~1
uniform float iShock;     // 충격파 고리의 반지름 (px)
uniform float iShockA;    // 충격파 세기 0~1
uniform float iGlow;      // 터지기 직전 커버 뒤의 빛 0~1
uniform float iFade;
$NOISE_AGSL

float starLayer(float2 p, float scale, float seed, float parallax) {
    float2 g = float2(p.x, (p.y - iScroll * parallax) / iStretch) / iW * scale;
    float2 cell = floor(g);
    float h = hash21(cell + seed);
    float2 jit = (float2(hash21(cell + seed + 3.1), hash21(cell + seed + 7.7)) - 0.5) * 0.7;
    float twinkle = 0.7 + 0.3 * sin(iTime * 3.0 + h * 40.0);
    return step(0.8, h) * smoothstep(0.09, 0.0, length(fract(g) - 0.5 - jit)) * twinkle;
}

half4 main(float2 xy) {
    float2 d = xy - iCenter;
    float r = length(d);
    float rs = iHole;

    // 중력 렌즈: 블랙홀에 가까울수록 더 안쪽의 배경을 읽는다.
    float2 p = xy;
    if (rs > 0.5) {
        p = xy - d * (rs * rs * 2.2) / max(r * r, 1.0);
    }

    // --- 우주: 성운 + 별 ---
    float3 col = float3(0.012, 0.014, 0.030);
    float2 np = (p - float2(0.0, iScroll * 0.15)) / iW;
    float n1 = fbm(np * 1.6);
    float n2 = fbm(np * 2.3 + 5.2);
    col += float3(0.18, 0.07, 0.30) * n1 * n1 * 0.9 + float3(0.04, 0.14, 0.28) * n2 * n2 * 0.7;
    float st = starLayer(p, 10.0, 0.0, 1.0) + 0.6 * starLayer(p, 18.0, 11.0, 0.6);
    col += float3(0.9, 0.95, 1.0) * st;

    // --- 터지기 직전 커버 뒤에서 새어 나오는 빛 ---
    float gr = r / (iW * 0.36);
    col += float3(1.0, 0.72, 0.42) * iGlow * exp(-gr * gr);

    // --- 블랙홀 ---
    if (rs > 0.5) {
        float show = clamp(rs / (0.04 * iW), 0.0, 1.0);
        float n = r / rs;
        // 기울어진 원반: 세로를 눌러 타원으로 만든다.
        float2 q = float2(d.x, d.y / 0.32) / rs;
        float qr = length(q);
        float qa = atan(q.y, q.x) + iTime * 1.4;
        float band = smoothstep(1.5, 1.9, qr) * smoothstep(4.2, 2.6, qr);
        float swirl = fbm(float2(qr * 3.0 - iTime * 0.8, 0.0) + 1.5 * float2(cos(qa), sin(qa)));
        float doppler = clamp(0.75 - 0.5 * d.x / (rs * 4.0), 0.3, 1.3);   // 다가오는 쪽이 더 밝다
        float3 diskCol = mix(float3(1.0, 0.45, 0.10), float3(1.0, 0.92, 0.75), smoothstep(3.5, 1.6, qr));
        float disk = band * (0.45 + 0.9 * swirl) * doppler * show;

        if (d.y < 0.0) { col += diskCol * disk; }                // 원반의 뒤쪽 절반
        col *= 1.0 - smoothstep(1.0, 0.94, n);                    // 사건의 지평선: 빛이 나오지 못한다
        float e1 = (n - 1.08) / 0.05;
        float e2 = (n - 1.28) / 0.13;
        col += float3(1.0, 0.9, 0.75) * exp(-e1 * e1) * 0.9 * show;                       // 광자 고리
        col += diskCol * exp(-e2 * e2) * 0.5 * (0.6 + 0.8 * swirl) * show;                // 휘어져 보이는 원반
        if (d.y >= 0.0) { col += diskCol * disk; }               // 원반의 앞쪽 절반 (구멍을 가린다)
    }

    // --- 폭발: 섬광 + 충격파 ---
    col += float3(1.0, 0.95, 0.85) * iFlash * (0.35 + exp(-r / (iW * 0.5)));
    float sk = (r - iShock) / (iW * 0.035);
    col += float3(0.7, 0.9, 1.0) * exp(-sk * sk) * iShockA;

    return half4(col * iFade, 1.0);
}
"""

private const val GRID = 10                  // 커버를 10 x 10 조각으로 나눈다
private const val T_FLY = 2.6f               // 우주로 날아가는 시간
private const val T_EXPLODE = 4.4f           // 부풀다 터지는 순간
private const val T_HOLE = 5.6f              // 블랙홀이 생기기 시작
private const val T_SUCK = 6.2f              // 조각이 빨려 들어가기 시작
private const val SUCK_SPREAD = 1.4f         // 조각마다 출발이 늦어지는 최대 시간
private const val SUCK_TIME = 1.7f           // 한 조각이 빨려 들어가는 데 걸리는 시간
private const val T_COLLAPSE = 9.3f          // 블랙홀이 줄어들기 시작
private const val T_REBORN = 9.9f            // 커버가 다시 나타나는 순간
private const val T_TOTAL = 13.2f
private const val INFLATE = 1.7f             // 터지기 직전의 크기 배율
private const val GAP = 1.14f                // 터지기 직전 조각 사이가 벌어지는 정도
private const val FINAL_SCALE = 1.5f
private const val HOLE_R = 0.11f             // 블랙홀 반지름 (화면 너비 = 1)

private fun smooth01(v: Float): Float {
    val c = v.coerceIn(0f, 1f)
    return c * c * (3 - 2 * c)
}

/** 조각 하나의 타고난 값. cx, cy 는 커버 안에서의 위치(-0.5 ~ 0.5). */
private class Tile(
    val col: Int,
    val row: Int,
    val cx: Float,
    val cy: Float,
    val dirX: Float,
    val dirY: Float,
    val speed: Float,    // 터질 때 튀어 나가는 속도 (화면 너비/초)
    val spin: Float,     // 도는 속도 (도/초)
    val delay: Float,    // 빨려 들어가기 시작이 늦어지는 시간
)

private fun makeTiles(): List<Tile> {
    val rnd = Random(7)
    return List(GRID * GRID) { i ->
        val col = i % GRID
        val row = i / GRID
        val cx = (col + 0.5f) / GRID - 0.5f
        val cy = (row + 0.5f) / GRID - 0.5f
        // 중심에서 바깥 방향으로, 조금씩 다른 각도로 튀어 나간다.
        val ang = atan2(cy, cx) + (rnd.nextFloat() - 0.5f) * 0.9f
        Tile(
            col, row, cx, cy, cos(ang), sin(ang),
            speed = 0.3f + 0.75f * rnd.nextFloat(),
            spin = (rnd.nextFloat() - 0.5f) * 720f,
            delay = rnd.nextFloat() * SUCK_SPREAD,
        )
    }
}

@Composable
fun SpaceBlackHoleScreen(onBack: () -> Unit) {
    val cover = rememberCover()
    val image = remember(cover) { cover.asImageBitmap() }
    val timeState = rememberShaderTime()
    val shader = remember { RuntimeShader(SPACE_SRC) }
    val tiles = remember { makeTiles() }
    val density = LocalDensity.current
    val coverDp = 150.dp

    EffectScaffold(title = "우주 · 블랙홀", onBack = onBack) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val w = with(density) { maxWidth.toPx() }
            val h = with(density) { maxHeight.toPx() }
            val coverPx = with(density) { coverDp.toPx() }
            val centerX = w / 2
            val centerY = h * 0.45f

            fun local(time: Float) = time % T_TOTAL
            fun fade(t: Float) = min(1f, t / 0.3f) * min(1f, (T_TOTAL - t) / 0.35f)
            /** 부푸는 정도 0~1 */
            fun inflate(t: Float) = smooth01((t - T_FLY) / (T_EXPLODE - T_FLY))

            /** 터진 뒤 조각의 위치 (중심 기준, px). 처음엔 빠르고 점점 느려진다. */
            fun explodedPos(tile: Tile, t: Float): Offset {
                val tau = (t - T_EXPLODE).coerceAtLeast(0f)
                val dist = tile.speed * (1 - exp(-1.6f * tau)) / 1.6f * w
                val base = INFLATE * GAP * coverPx
                return Offset(tile.cx * base + tile.dirX * dist, tile.cy * base + tile.dirY * dist)
            }

            // 배경
            Box(
                Modifier
                    .fillMaxSize()
                    .drawBehind {
                        val time = timeState.value
                        val t = local(time)
                        val warp = (1 - t / T_FLY).coerceIn(0f, 1f)
                        val flown = if (t < T_FLY) t - t * t / (2 * T_FLY) else T_FLY / 2
                        val u = inflate(t)
                        val reborn = t >= T_REBORN
                        val since = if (reborn) t - T_REBORN else t - T_EXPLODE
                        val hole = HOLE_R * w * smooth01((t - T_HOLE) / 0.8f) *
                            (1 - smooth01((t - T_COLLAPSE) / (T_REBORN - T_COLLAPSE))) * (1 + 0.04f * sin(time * 9f))

                        shader.setFloatUniform("iResolution", size.width, size.height)
                        shader.setFloatUniform("iTime", time)
                        shader.setFloatUniform("iW", w)
                        shader.setFloatUniform("iCenter", centerX, centerY)
                        shader.setFloatUniform("iStretch", 1 + 14 * warp)
                        shader.setFloatUniform("iScroll", (2.2f * flown + 0.015f * t) * w)
                        shader.setFloatUniform("iHole", hole)
                        shader.setFloatUniform("iFlash", if (since >= 0f) exp(-since * 3.5f) * (if (reborn) 0.8f else 1f) else 0f)
                        shader.setFloatUniform("iShock", if (since >= 0f) since * 1.6f * w else -w)
                        shader.setFloatUniform("iShockA", if (since >= 0f) exp(-since * 2.2f) else 0f)
                        shader.setFloatUniform("iGlow", if (t < T_EXPLODE) u * u else 0f)
                        shader.setFloatUniform("iFade", fade(t))
                        drawRect(ShaderBrush(shader))
                    },
            )

            // 커버와 조각
            Canvas(Modifier.fillMaxSize()) {
                val time = timeState.value
                val t = local(time)
                val alphaAll = fade(t)
                val srcW = image.width / GRID
                val srcH = image.height / GRID

                fun drawWhole(scale: Float, degrees: Float, dx: Float, dy: Float) {
                    val size = coverPx.roundToInt()
                    withTransform({
                        translate(centerX + dx, centerY + dy)
                        rotate(degrees, Offset.Zero)
                        scale(scale, scale, Offset.Zero)
                    }) {
                        drawImage(
                            image,
                            dstOffset = IntOffset(-size / 2, -size / 2),
                            dstSize = IntSize(size, size),
                            alpha = alphaAll,
                        )
                    }
                }

                if (t < T_FLY) {
                    // 1) 우주로: 아래에서 올라와 가운데에 자리 잡는다.
                    val rise = (1 - smooth01(t / 1.3f)) * h * 0.5f
                    drawWhole(1f, sin(time * 1.7f) * 3f, 0f, rise + sin(time * 2.1f) * 5.dp.toPx())
                } else if (t >= T_REBORN) {
                    // 5) 다시 커버로: 한 점에서 튀어나오며 살짝 넘쳤다가 제 크기로.
                    val k = ((t - T_REBORN) / 0.9f).coerceIn(0f, 1f)
                    val back = 1 + 2.70158f * (k - 1) * (k - 1) * (k - 1) + 1.70158f * (k - 1) * (k - 1)
                    drawWhole(FINAL_SCALE * back, -180f * (1 - k) * (1 - k) * (1 - k), 0f, 0f)
                } else {
                    val u = inflate(t)
                    val tileSize = (coverPx / GRID).roundToInt() + 1
                    // 2) 부풀기: 전체가 커지고, 조각 사이가 벌어지고, 점점 심하게 떤다.
                    val shake = u * u * 4.dp.toPx()
                    val jx = sin(time * 91f) * shake
                    val jy = cos(time * 77f) * shake

                    for (tile in tiles) {
                        var px: Float
                        var py: Float
                        var scale: Float
                        var degrees = 0f
                        var alpha = 1f
                        if (t < T_EXPLODE) {
                            val s = 1 + (INFLATE - 1) * u * u
                            val gap = 1 + (GAP - 1) * u * u
                            px = tile.cx * s * gap * coverPx + jx
                            py = tile.cy * s * gap * coverPx + jy
                            scale = s
                        } else {
                            // 3) 터짐: 바깥으로 튀며 돈다.
                            val tau = t - T_EXPLODE
                            val start = T_SUCK + tile.delay
                            val p = explodedPos(tile, min(t, start))
                            px = p.x
                            py = p.y
                            scale = INFLATE * (1 - 0.3f * min(1f, tau))
                            degrees = tile.spin * (1 - exp(-1.2f * min(tau, start - T_EXPLODE))) / 1.2f
                            if (t > start) {
                                // 4) 블랙홀로: 돌면서 안쪽으로, 갈수록 빠르고 작아진다.
                                val e = ((t - start) / SUCK_TIME).coerceIn(0f, 1f)
                                val r = hypot(p.x, p.y) * (1 - e * e)
                                val a = atan2(p.y, p.x) + 1.0f * e + 5.5f * e * e * e
                                px = r * cos(a)
                                py = r * sin(a)
                                scale *= 0.12f + 0.88f * (1 - e * e)
                                degrees += 540f * e * e
                                alpha = 1 - smooth01((e - 0.85f) / 0.15f)
                            }
                        }
                        if (alpha <= 0f) continue
                        withTransform({
                            translate(centerX + px, centerY + py)
                            rotate(degrees, Offset.Zero)
                            scale(scale, scale, Offset.Zero)
                        }) {
                            drawImage(
                                image,
                                srcOffset = IntOffset(tile.col * srcW, tile.row * srcH),
                                srcSize = IntSize(srcW, srcH),
                                dstOffset = IntOffset(-tileSize / 2, -tileSize / 2),
                                dstSize = IntSize(tileSize, tileSize),
                                alpha = alpha * alphaAll,
                            )
                        }
                    }
                }
            }

            // 커버가 돌아오면 제목이 나타난다
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .offset { IntOffset(0, (centerY + coverPx * FINAL_SCALE / 2 + 22.dp.toPx()).roundToInt()) }
                    .graphicsLayer {
                        val t = local(timeState.value)
                        alpha = fade(t) * smooth01((t - T_REBORN - 0.8f) / 0.5f)
                    },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("SCENEDROME", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Text("RESCENE", color = Color.White.copy(alpha = 0.75f), fontSize = 15.sp)
            }
            Text(
                "우주로 → 팽창 → 폭발 → 블랙홀 → 다시 커버",
                color = Color.White.copy(alpha = 0.7f),
                fontSize = 13.sp,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 20.dp),
            )
        }
    }
}
