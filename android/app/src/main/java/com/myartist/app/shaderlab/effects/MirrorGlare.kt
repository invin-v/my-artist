package com.myartist.app.shaderlab.effects

import android.graphics.BitmapShader
import android.graphics.RuntimeShader
import android.graphics.Shader
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myartist.app.shaderlab.EffectScaffold
import com.myartist.app.shaderlab.rememberCover
import com.myartist.app.shaderlab.rememberShaderTime
import kotlin.math.cos
import kotlin.math.sin

/**
 * 거울에 비친 앨범과 햇빛.
 *
 * 벽에 걸린 거울 안에 선반 위의 앨범이 비친다 (거울이라 좌우가 뒤집힌다).
 * 해가 비치는 자리(iSun)가 거울 안으로 들어오면 그 점을 중심으로 눈부심을 얹는다.
 *
 *  - 중심의 흰 점 + 넓게 번지는 빛
 *  - 여섯 갈래 빛줄기와 가로로 긴 빛줄기
 *  - 거울 중심 반대편에 생기는 옅은 고리 (lens flare)
 *  - 빛이 닿은 곳에서만 보이는 유리의 먼지·얼룩
 *
 * 해가 거울 밖에 있으면 벽에 따뜻한 빛만 살짝 남는다.
 */
private const val MIRROR_SRC = """
uniform float2 iResolution;
uniform float iTime;
uniform float iDp;
uniform float2 iSun;        // 해가 비치는 자리 (px)
uniform float4 iMirror;     // 거울: 왼쪽, 위, 너비, 높이 (px)
uniform float3 iCoverRect;  // 거울 속 커버: 왼쪽, 위, 한 변 (px)
uniform float2 iCoverSize;  // 커버 bitmap 크기 (px)
uniform shader iCover;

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

// 모서리가 둥근 사각형까지의 거리. 안쪽은 음수.
float sdBox(float2 p, float2 c, float2 hs, float r) {
    float2 q = abs(p - c) - hs + r;
    return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
}

half4 main(float2 xy) {
    float W = iResolution.x;
    float2 uv = xy / iResolution;
    float2 c = iMirror.xy + iMirror.zw * 0.5;
    float2 hs = iMirror.zw * 0.5;
    float rad = 22.0 * iDp;
    float fw = 9.0 * iDp;                       // 테두리 두께
    float sd = sdBox(xy, c, hs, rad);

    float2 d = (xy - iSun) / W;
    float r = length(d);
    // 해가 거울 안에 있을 때만 1
    float sunIn = 1.0 - smoothstep(-30.0 * iDp, 10.0 * iDp, sdBox(iSun, c, hs, rad));

    // --- 벽 ---
    float3 col = mix(float3(0.17, 0.14, 0.13), float3(0.09, 0.075, 0.075), uv.y);
    col *= 1.0 - 0.35 * length(uv - 0.5);
    col += float3(1.0, 0.8, 0.55) * exp(-r * r * 3.0) * 0.13;              // 벽에 드는 햇빛
    float sh = sdBox(xy - float2(0.0, 10.0 * iDp), c, hs + fw, rad + fw);
    col *= 1.0 - 0.45 * (1.0 - smoothstep(0.0, 26.0 * iDp, sh));           // 거울 그림자

    if (sd < fw) {
        if (sd > 0.0) {
            // --- 테두리 ---
            float t = sd / fw;
            col = mix(float3(0.80, 0.64, 0.38), float3(0.33, 0.24, 0.13), abs(t - 0.4) * 1.6);
            col *= 0.8 + 0.5 * exp(-r * r * 6.0);
        } else {
            // --- 거울 속 ---
            float2 m = (xy - iMirror.xy) / iMirror.zw;
            float3 room = mix(float3(0.50, 0.49, 0.50), float3(0.30, 0.30, 0.34), m.y);
            float shelf = iCoverRect.y + iCoverRect.z;
            if (xy.y > shelf) {
                room = mix(float3(0.25, 0.18, 0.12), float3(0.13, 0.09, 0.06),
                    (xy.y - shelf) / max(iMirror.y + iMirror.w - shelf, 1.0));
            }
            float2 cc = iCoverRect.xy + iCoverRect.z * 0.5;
            float2 ch = float2(iCoverRect.z * 0.5);
            float cs = sdBox(xy - float2(8.0, 6.0) * iDp, cc, ch, 4.0 * iDp);
            room *= 1.0 - 0.4 * (1.0 - smoothstep(0.0, 18.0 * iDp, cs));    // 커버 그림자
            // 거울에 비친 커버: 좌우만 뒤집는다
            float2 rc = (xy - iCoverRect.xy) / iCoverRect.z;
            float3 cov = iCover.eval(float2(1.0 - clamp(rc.x, 0.0, 1.0), clamp(rc.y, 0.0, 1.0)) * iCoverSize).rgb;
            float inCover = 1.0 - smoothstep(-1.0, 1.0, sdBox(xy, cc, ch, 4.0 * iDp));
            col = mix(room, cov, inCover);
            col *= 0.85 + 0.15 * smoothstep(0.0, 14.0 * iDp, -sd);          // 유리 가장자리

            // 유리에 비스듬히 지나가는 빛의 띠
            float band = dot(d, float2(0.7071, 0.7071)) * 5.0;
            col += float3(1.0, 0.95, 0.85) * exp(-band * band) * 0.07 * sunIn;
            // 빛이 닿은 곳에서만 보이는 먼지·얼룩
            float dust = noise(xy / (3.0 * iDp)) * noise(xy / (40.0 * iDp) + 3.0);
            col += float3(1.0, 0.93, 0.8) * dust * exp(-r * r * 10.0) * 0.35 * sunIn;
        }
    }

    // --- 눈부심: 거울 밖까지 번진다 ---
    float a = atan(d.y, d.x);
    float flick = 1.0 + 0.03 * sin(iTime * 6.0);
    float core = exp(-r * r * 700.0) * 3.0;
    float halo = exp(-r * r * 18.0) * 0.75;
    float star = pow(0.5 + 0.5 * cos(a * 6.0 + 0.4), 24.0) * exp(-r * 4.5) * 0.9
        + pow(0.5 + 0.5 * cos(a * 14.0 + 1.0), 10.0) * exp(-r * 9.0) * 0.35;
    float streak = exp(-abs(d.y) * 70.0) * exp(-abs(d.x) * 2.2) * 0.8;
    col += float3(1.0, 0.9, 0.72) * (core + halo + star + streak) * sunIn * flick;

    // 거울 중심 반대편의 옅은 고리
    float2 mc = (c - iSun) / W;
    float g1 = 1.0 - smoothstep(0.05, 0.07, length(d - mc * 1.5));
    float ring = (length(d - mc * 2.3) - 0.11) * 60.0;
    col += float3(0.5, 1.0, 0.7) * g1 * 0.07 * sunIn;
    col += float3(0.8, 0.6, 1.0) * exp(-ring * ring) * 0.10 * sunIn;

    return half4(clamp(col, 0.0, 1.0), 1.0);
}
"""

@Composable
fun MirrorGlareScreen(onBack: () -> Unit) {
    val cover = rememberCover()
    val coverShader = remember(cover) { BitmapShader(cover, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) }
    val time by rememberShaderTime()
    val shader = remember { RuntimeShader(MIRROR_SRC) }
    // 손가락으로 끄는 동안에는 그 자리가 해. 떼면 다시 저절로 움직인다.
    var manualSun by remember { mutableStateOf<Offset?>(null) }

    EffectScaffold(title = "거울 · 햇빛", onBack = onBack) {
        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectDragGestures(
                        onDragStart = { manualSun = it },
                        onDrag = { change, _ -> manualSun = change.position },
                        onDragEnd = { manualSun = null },
                        onDragCancel = { manualSun = null },
                    )
                }
                .drawBehind {
                    val w = size.width
                    val h = size.height
                    val mLeft = w * 0.1f
                    val mTop = h * 0.15f
                    val mWidth = w * 0.8f
                    val mHeight = h * 0.62f
                    val side = w * 0.56f
                    val shelf = mTop + mHeight * 0.74f

                    // 해는 좌우로 천천히 오가며 거울 안팎을 드나든다.
                    val sun = manualSun ?: Offset(
                        w * (0.5f + 0.55f * sin(time * 0.5f)),
                        mTop + mHeight * (0.36f + 0.24f * cos(time * 0.37f)),
                    )

                    shader.setFloatUniform("iResolution", w, h)
                    shader.setFloatUniform("iTime", time)
                    shader.setFloatUniform("iDp", density)
                    shader.setFloatUniform("iSun", sun.x, sun.y)
                    shader.setFloatUniform("iMirror", mLeft, mTop, mWidth, mHeight)
                    shader.setFloatUniform("iCoverRect", (w - side) / 2f, shelf - side, side)
                    shader.setFloatUniform("iCoverSize", cover.width.toFloat(), cover.height.toFloat())
                    shader.setInputShader("iCover", coverShader)
                    drawRect(ShaderBrush(shader))
                },
        )
        Text(
            "햇빛이 거울에 닿으면 눈이 부십니다 · 드래그해서 해를 옮겨 보세요",
            color = Color.White.copy(alpha = 0.7f),
            fontSize = 13.sp,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 20.dp),
        )
    }
}
