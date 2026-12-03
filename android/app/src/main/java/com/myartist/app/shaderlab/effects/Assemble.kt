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
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myartist.app.shaderlab.EffectScaffold
import com.myartist.app.shaderlab.extractColors
import com.myartist.app.shaderlab.rememberCover
import com.myartist.app.shaderlab.rememberShaderTime
import com.myartist.app.shaderlab.setColor3
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/**
 * 조립.
 *
 * 커버를 8x8 칸으로 나누고, 이웃한 칸 3~5개씩을 묶어 제각각인 조각을 만든다.
 * 조각은 하나씩, 돌아가 있던 몸을 높은 곳에서 바로 세운 뒤 똑바로 내려와 제자리에 맞물린다.
 * 어느 조각도 이미 놓인 조각 밑으로 파고들지 않도록, 그렇게 쌓을 수 있는 나눔과 순서만 쓴다.
 * 다 맞춰지면 이음매가 사라지고 빛이 커버를 한 번 훑고 지나간다.
 *
 *  - Shader: 커버에서 뽑은 색이 천천히 흐르는 어두운 무대, 조각이 닿을 때마다 번지는 빛
 *  - Canvas: 조각(커버의 일부를 조각 모양으로 오려 그린다), 그림자, 테두리의 빛
 *
 * 조각의 모양·순서·출발 각도는 고정된 seed 로 한 번만 정하고, 위치는 시간 하나로 계산한다.
 */
private const val ASSEMBLE_SRC = """
uniform float2 iResolution;
uniform float iTime;
uniform float2 iCenter;   // 커버 가운데 (px)
uniform float iPulse;     // 조각이 닿는 순간 1, 곧 0 으로
uniform float iGlow;      // 완성된 뒤의 빛
uniform float3 iColA;
uniform float3 iColB;
uniform float3 iColC;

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

half4 main(float2 xy) {
    float W = iResolution.x;
    float2 uv = xy / W;
    float t = iTime * 0.06;

    // 커버 색이 연기처럼 천천히 섞이는 어두운 바탕
    float n1 = noise(uv * 1.6 + float2(t, -t * 0.7));
    float n2 = noise(uv * 2.3 + float2(-t * 0.8, t * 0.5) + n1 * 1.5);
    float3 smoke = mix(mix(iColA, iColB, n1), iColC, n2 * 0.7);
    float3 col = float3(0.022, 0.026, 0.045) + smoke * (0.10 + 0.10 * n2);

    // 커버 뒤에서 퍼지는 빛과 바닥에 깔린 빛
    float2 d = (xy - iCenter) / W;
    float halo = exp(-dot(d, d) * 3.2);
    col += mix(iColA, float3(1.0), 0.35) * halo * (0.14 + 0.30 * iPulse + 0.55 * iGlow);
    float2 fl = (xy - iCenter - float2(0.0, 0.47 * W)) / W;
    col += mix(iColB, float3(1.0), 0.5) * exp(-fl.x * fl.x * 5.0 - fl.y * fl.y * 180.0) * (0.10 + 0.25 * iPulse + 0.35 * iGlow);

    // 가장자리는 어둡게, 띠가 지지 않게 고운 입자를 얹는다
    float2 c = xy / iResolution - 0.5;
    col *= 1.0 - dot(c, c) * 1.3;
    col += (hash(xy + fract(iTime) * 71.0) - 0.5) * 0.018;
    return half4(clamp(col, 0.0, 1.0), 1.0);
}
"""

private const val GRID = 8
private const val FIRST_DROP = 0.7f      // 첫 조각이 출발하는 시각
private const val DROP_GAP = 0.40f       // 조각 사이 간격
private const val FALL_TIME = 0.72f      // 한 조각이 내려오는 시간

private class Piece(
    val cells: List<Pair<Int, Int>>,     // (열, 행)
    val startShift: Float,               // 출발할 때 옆으로 비켜난 정도 (dp)
    val startTurn: Float,                // 출발할 때 돌아가 있는 각도
)

/** 8x8 칸을 이웃한 3~5칸짜리 묶음으로 나눈다. */
private fun splitGrid(rnd: Random): List<List<Pair<Int, Int>>> {
    val owner = Array(GRID) { IntArray(GRID) { -1 } }      // owner[행][열]
    val groups = ArrayList<MutableList<Pair<Int, Int>>>()
    val steps = listOf(1 to 0, -1 to 0, 0 to 1, 0 to -1)
    for (row in 0 until GRID) for (col in 0 until GRID) {
        if (owner[row][col] != -1) continue
        val id = groups.size
        val cells = mutableListOf(col to row)
        owner[row][col] = id
        val want = 3 + rnd.nextInt(3)
        while (cells.size < want) {
            val free = cells.flatMap { (c, r) -> steps.map { (dc, dr) -> (c + dc) to (r + dr) } }
                .filter { (c, r) -> c in 0 until GRID && r in 0 until GRID && owner[r][c] == -1 }
            if (free.isEmpty()) break
            val pick = free[rnd.nextInt(free.size)]
            owner[pick.second][pick.first] = id
            cells += pick
        }
        groups += cells
    }
    // 한 칸짜리로 남은 것은 옆 조각에 붙인다
    for (g in groups) {
        if (g.size != 1) continue
        val (c, r) = g[0]
        val near = steps.map { (dc, dr) -> (c + dc) to (r + dr) }
            .firstOrNull { (nc, nr) -> nc in 0 until GRID && nr in 0 until GRID && owner[nr][nc] != owner[r][c] }
            ?: continue
        groups[owner[near.second][near.first]] += g[0]
        owner[r][c] = owner[near.second][near.first]
        g.clear()
    }
    return groups.filter { it.isNotEmpty() }
}

/**
 * 위에서 똑바로 내려와 끼워질 수 있는 순서를 찾는다. 없으면 null.
 *
 * 조각 B 의 어떤 칸 바로 아래쪽(같은 열)에 조각 A 의 칸이 있으면 A 가 먼저 놓여야 한다.
 * 그래야 B 가 내려올 때 길이 막히지 않고, A 가 B 밑으로 파고들 일도 없다.
 * 두 조각이 서로 위아래로 맞물려 있으면(A 가 B 위에도, B 가 A 위에도 있으면) 어떤 순서로도 불가능하다.
 */
private fun dropOrder(groups: List<List<Pair<Int, Int>>>): List<Int>? {
    val owner = Array(GRID) { IntArray(GRID) }
    groups.forEachIndexed { id, g -> for ((c, r) in g) owner[r][c] = id }
    val before = List(groups.size) { HashSet<Int>() }      // before[b] = b 보다 먼저 놓여야 하는 조각들
    for (c in 0 until GRID) for (r in 0 until GRID) for (below in r + 1 until GRID) {
        if (owner[below][c] != owner[r][c]) before[owner[r][c]] += owner[below][c]
    }
    val placed = BooleanArray(groups.size)
    val order = ArrayList<Int>()
    while (order.size < groups.size) {
        // 지금 놓을 수 있는 조각 가운데 가장 아래, 그다음 가장 왼쪽 것부터
        val next = groups.indices
            .filter { !placed[it] && before[it].all { need -> placed[need] } }
            .minWithOrNull(compareByDescending<Int> { i -> groups[i].maxOf { it.second } }.thenBy { i -> groups[i].minOf { it.first } })
            ?: return null
        placed[next] = true
        order += next
    }
    return order
}

/** 끼워질 수 있는 나눔이 나올 때까지 seed 를 바꿔 가며 나눈다. */
private fun makePieces(): List<Piece> {
    for (seed in 5 until 5000) {
        val groups = splitGrid(Random(seed))
        val order = dropOrder(groups) ?: continue
        val rnd = Random(seed + 100)
        return order.map { i ->
            Piece(
                cells = groups[i],
                startShift = (rnd.nextFloat() - 0.5f) * 150f,
                startTurn = listOf(-90f, 90f, 180f, -180f)[rnd.nextInt(4)],
            )
        }
    }
    // 여기까지 올 일은 없지만, 가로줄로 나누면 언제나 아래부터 쌓을 수 있다
    return (GRID - 1 downTo 0).map { r -> Piece((0 until GRID).map { it to r }, 0f, 180f) }
}

private val PIECES = makePieces()
private val T_DONE = FIRST_DROP + (PIECES.size - 1) * DROP_GAP + FALL_TIME + 0.35f     // 다 맞춰진 시각
private val T_TOTAL = T_DONE + 5.6f

/** 조각 모양(화면 좌표의 Path). 크기가 바뀔 때만 다시 만든다. */
private class PieceShapes {
    private var key = Rect.Zero
    var paths: List<Path> = emptyList()
    var pivots: List<Offset> = emptyList()

    fun ensure(left: Float, top: Float, side: Float) {
        val now = Rect(left, top, left + side, top + side)
        if (now == key) return
        key = now
        val cell = side / GRID
        paths = PIECES.map { piece ->
            var shape = Path()
            for ((c, r) in piece.cells) {
                // 조각 사이에 실금이 비치지 않도록 반 점씩 넓힌다
                val one = Path().apply {
                    addRect(Rect(left + c * cell - 0.5f, top + r * cell - 0.5f, left + (c + 1) * cell + 0.5f, top + (r + 1) * cell + 0.5f))
                }
                shape = Path.combine(PathOperation.Union, shape, one)
            }
            shape
        }
        pivots = PIECES.map { piece ->
            Offset(
                left + (piece.cells.map { it.first + 0.5f }.average().toFloat()) * cell,
                top + (piece.cells.map { it.second + 0.5f }.average().toFloat()) * cell,
            )
        }
    }
}

private fun ease(a: Float, b: Float, x: Float): Float {
    val t = ((x - a) / (b - a)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

@Composable
fun AssembleScreen(onBack: () -> Unit) {
    val cover = rememberCover()
    val coverImage = remember(cover) { cover.asImageBitmap() }
    val colors = remember(cover) { extractColors(cover) }
    val time by rememberShaderTime()
    val shader = remember { RuntimeShader(ASSEMBLE_SRC) }
    val shapes = remember { PieceShapes() }
    val coverSide = 264.dp

    EffectScaffold(title = "조립", onBack = onBack) {
        Box(
            Modifier
                .fillMaxSize()
                .drawBehind {
                    val t = time % T_TOTAL
                    val w = size.width
                    val h = size.height
                    val dp = density
                    val side = coverSide.toPx()
                    val left = (w - side) / 2f
                    val done = t - T_DONE

                    // 조각이 닿을 때마다 전체가 아주 살짝 눌렸다 돌아온다
                    var pulse = 0f
                    for (i in PIECES.indices) {
                        val since = t - (FIRST_DROP + i * DROP_GAP + FALL_TIME)
                        if (since >= 0f) pulse += exp(-since * 7f)
                    }
                    pulse = pulse.coerceAtMost(1f)
                    val settle = if (done > 0f) 1f + 0.035f * exp(-done * 5f) * sin(done * 16f) else 1f
                    val top = h * 0.44f - side / 2f + 3f * dp * pulse
                    val center = Offset(w / 2f, top + side / 2f)
                    shapes.ensure(left, top, side)

                    shader.setFloatUniform("iResolution", w, h)
                    shader.setFloatUniform("iTime", time)
                    shader.setFloatUniform("iCenter", center.x, center.y)
                    shader.setFloatUniform("iPulse", pulse)
                    shader.setFloatUniform("iGlow", if (done > 0f) exp(-done * 0.9f) else 0f)
                    shader.setColor3("iColA", colors[0])
                    shader.setColor3("iColB", colors[1 % colors.size])
                    shader.setColor3("iColC", colors[2 % colors.size])
                    drawRect(ShaderBrush(shader))

                    val coverRect = Rect(left, top, left + side, top + side)
                    val coverPath = Path().apply { addRoundRect(RoundRect(coverRect, CornerRadius(14f * dp))) }
                    fun drawCoverImage(alpha: Float = 1f) = drawImage(
                        coverImage,
                        dstOffset = IntOffset(left.roundToInt(), top.roundToInt()),
                        dstSize = IntSize(side.roundToInt(), side.roundToInt()),
                        alpha = alpha,
                    )

                    // 아직 비어 있는 자리의 희미한 윤곽
                    val guide = 1f - ease(T_DONE - 0.6f, T_DONE, t)
                    if (guide > 0f) {
                        drawPath(coverPath, Color.White.copy(alpha = 0.035f * guide))
                        drawPath(coverPath, Color.White.copy(alpha = 0.16f * guide), style = Stroke(1f * dp))
                    }

                    withTransform({ scale(settle, settle, center) }) {
                        // --- 이미 자리 잡은 조각 ---
                        val seam = 1f - ease(T_DONE, T_DONE + 0.7f, t)
                        clipPath(coverPath) {
                            for (i in PIECES.indices) {
                                val since = t - (FIRST_DROP + i * DROP_GAP + FALL_TIME)
                                if (since < 0f) continue
                                val bounce = -5f * dp * exp(-since * 11f) * abs(sin(since * 24f))
                                withTransform({ translate(0f, bounce) }) {
                                    clipPath(shapes.paths[i]) {
                                        drawCoverImage()
                                        // 닿는 순간 조각이 하얗게 빛났다가 가라앉는다
                                        val flash = exp(-since * 7f) * 0.6f
                                        if (flash > 0.01f) drawRect(Color.White.copy(alpha = flash), coverRect.topLeft, coverRect.size)
                                    }
                                    if (seam > 0f) {
                                        drawPath(shapes.paths[i], Color.Black.copy(alpha = 0.30f * seam), style = Stroke(1f * dp))
                                    }
                                    val glow = exp(-since * 3.2f)
                                    if (glow > 0.02f) {
                                        drawPath(shapes.paths[i], Color.White.copy(alpha = 0.22f * glow), style = Stroke(5f * dp))
                                        drawPath(shapes.paths[i], Color.White.copy(alpha = 0.85f * glow), style = Stroke(1.5f * dp))
                                    }
                                }
                            }
                        }

                        // --- 내려오는 조각 ---
                        for (i in PIECES.indices) {
                            val start = FIRST_DROP + i * DROP_GAP
                            if (t < start || t >= start + FALL_TIME) continue
                            val piece = PIECES[i]
                            val pivot = shapes.pivots[i]
                            val dropHeight = pivot.y + side * 0.5f
                            // 잔상 둘과 본체: 조금 전의 위치를 옅게 먼저 그린다
                            for ((lag, alpha) in listOf(0.07f to 0.10f, 0.035f to 0.22f, 0f to 1f)) {
                                val p = ((t - lag - start) / FALL_TIME).coerceIn(0f, 1f)
                                val dy = -dropHeight * (1f - p * p)                     // 갈수록 빨라진다
                                // 옆으로 비켜난 것과 돌아간 것은 커버보다 높은 곳에서 다 바로잡고, 그 뒤로는 똑바로 내려온다
                                val dx = piece.startShift * dp * (1f - ease(0f, 0.45f, p))
                                val turn = piece.startTurn * (1f - ease(0f, 0.5f, p))
                                val zoom = 1.14f - 0.14f * ease(0.45f, 1f, p)           // 앞쪽에 떠 있다가 내려앉는다
                                if (alpha == 1f) {
                                    // 그림자: 높이 떠 있을수록 멀리, 옅게
                                    val lift = 1f - ease(0.4f, 1f, p)
                                    withTransform({
                                        translate(dx + (4f + 14f * lift) * dp, dy + (8f + 22f * lift) * dp)
                                        rotate(turn, pivot)
                                        scale(zoom, zoom, pivot)
                                    }) {
                                        drawPath(shapes.paths[i], Color.Black.copy(alpha = 0.35f - 0.2f * lift))
                                    }
                                }
                                withTransform({
                                    translate(dx, dy)
                                    rotate(turn, pivot)
                                    scale(zoom, zoom, pivot)
                                }) {
                                    clipPath(shapes.paths[i]) {
                                        drawCoverImage(alpha)
                                        if (alpha == 1f) {
                                            // 유리 같은 비스듬한 윤기
                                            drawRect(
                                                Brush.linearGradient(
                                                    listOf(Color.White.copy(alpha = 0.30f), Color.Transparent, Color.White.copy(alpha = 0.10f)),
                                                    start = Offset(pivot.x - side * 0.3f, pivot.y - side * 0.3f),
                                                    end = Offset(pivot.x + side * 0.3f, pivot.y + side * 0.3f),
                                                ),
                                                coverRect.topLeft, coverRect.size,
                                            )
                                        }
                                    }
                                    if (alpha == 1f) {
                                        drawPath(shapes.paths[i], Color.White.copy(alpha = 0.7f), style = Stroke(1.2f * dp))
                                    }
                                }
                            }
                        }

                        // --- 완성: 빛이 한 번 훑고 지나간다 ---
                        if (done > 0f && done < 1.3f) {
                            val x = left - side * 0.6f + side * 2.2f * ease(0f, 1.1f, done)
                            clipPath(coverPath) {
                                drawRect(
                                    Brush.linearGradient(
                                        listOf(Color.Transparent, Color.White.copy(alpha = 0.55f), Color.Transparent),
                                        start = Offset(x - side * 0.22f, top),
                                        end = Offset(x + side * 0.22f, top + side * 0.5f),
                                    ),
                                    coverRect.topLeft, coverRect.size,
                                )
                            }
                        }
                    }

                    // 한 바퀴의 처음과 끝을 잇는다
                    val veil = (1f - ease(0f, 0.5f, t)) + ease(T_TOTAL - 0.7f, T_TOTAL, t)
                    if (veil > 0f) drawRect(Color(0xFF05060B).copy(alpha = veil.coerceAtMost(1f)))
                },
        )
        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .offset(y = coverSide / 2 + 20.dp)
                .graphicsLayer {
                    val t = time % T_TOTAL
                    alpha = ease(T_DONE + 0.6f, T_DONE + 1.4f, t) * (1f - ease(T_TOTAL - 1.0f, T_TOTAL - 0.5f, t))
                    translationY = (1f - ease(T_DONE + 0.6f, T_DONE + 1.4f, t)) * 12.dp.toPx()
                },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("SCENEDROME", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Text("RESCENE", color = Color.White.copy(alpha = 0.7f), fontSize = 15.sp)
        }
    }
}
