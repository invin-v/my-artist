package com.myartist.app.shaderlab.effects

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.RuntimeShader
import android.media.MediaPlayer
import android.media.audiofx.Visualizer
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.myartist.app.shaderlab.EffectScaffold
import com.myartist.app.shaderlab.NOISE_AGSL
import com.myartist.app.R
import com.myartist.app.shaderlab.extractColors
import com.myartist.app.shaderlab.rememberCover
import com.myartist.app.shaderlab.rememberShaderTime
import com.myartist.app.shaderlab.setColor3
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin

private const val BAND_COUNT = 16
private val COVER_SIZE = 210.dp

/**
 * 유체 배경에 소리 값을 연결한 버전.
 *  - iBeat (0~1): 저음 세기. 배경이 살짝 확대되고 밝아진다.
 *  - iBands[16]: 주파수 대역별 세기. 커버 둘레에 막대 링으로 그린다.
 */
private const val AUDIO_SRC = NOISE_AGSL + """
uniform float2 iResolution;
uniform float iTime;
uniform float iBeat;
uniform float2 iCenter;
uniform float iRadius;
uniform float iSquare;      // 1 이면 커버가 사각형 그대로, 0 이면 원형
uniform float iBars;        // 1 이면 커버 둘레에 막대를 그리고, 0 이면 배경만 반응
uniform float iBands[16];
uniform float3 c0;
uniform float3 c1;
uniform float3 c2;
uniform float3 c3;

// 사각형 테두리까지의 거리 (안쪽은 음수).
float sdBox(float2 p, float halfSize) {
    float2 q = abs(p) - float2(halfSize);
    return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0);
}

half4 main(float2 fragCoord) {
    float2 uv = fragCoord / iResolution;
    // 비트가 칠 때 화면 중심 기준으로 살짝 확대.
    float2 p = (uv - 0.5) * (1.0 - iBeat * 0.07) + 0.5;
    p.x *= iResolution.x / iResolution.y;

    float t = iTime * 0.15;
    float2 q = float2(fbm(p * 1.5 + float2(0.0, t)), fbm(p * 1.5 + float2(5.2, -t)));
    float2 r = float2(
        fbm(p * 1.2 + q * (2.0 + iBeat) + float2(1.7, 9.2) + t * 0.7),
        fbm(p * 1.2 + q * (2.0 + iBeat) + float2(8.3, 2.8) - t * 0.6));

    float3 col = mix(c0, c1, smoothstep(0.25, 0.75, r.x));
    col = mix(col, c2, smoothstep(0.35, 0.8, r.y));
    col = mix(col, c3, smoothstep(0.4, 0.8, q.x) * 0.6);
    col *= 0.62 + iBeat * 0.22;

    // ---- 커버 둘레의 막대 링 ----
    float2 d = fragCoord - iCenter;
    // 커버 테두리에서 바깥으로 얼마나 떨어져 있는지. 막대와 빛은 이 거리만 보고 그리므로
    // 커버 모양(원/사각형)이 바뀌어도 나머지 코드는 그대로다.
    float edgeDist = iSquare > 0.5 ? sdBox(d, iRadius) : length(d) - iRadius;
    // 각도를 좌우 대칭으로 0~1 로 바꿔 대역 번호를 정한다 (위쪽이 저음).
    float a01 = abs(atan(d.x, -d.y)) / 3.14159265;
    float fi = a01 * 15.999;
    float idx = floor(fi);
    float band = 0.0;
    // AGSL 은 배열을 계산된 값으로 바로 읽을 수 없어서 loop 로 찾아 읽는다.
    for (int i = 0; i < 16; i++) {
        if (float(i) == idx) { band = iBands[i]; }
    }
    float gap = smoothstep(0.10, 0.22, fract(fi)) * (1.0 - smoothstep(0.78, 0.90, fract(fi)));
    float inner = iRadius * 0.08;
    float outer = inner + iRadius * (0.06 + 0.6 * band);
    float bar = smoothstep(inner - 1.5, inner + 1.5, edgeDist) * (1.0 - smoothstep(outer - 1.5, outer + 1.5, edgeDist)) * gap;
    col = mix(col, float3(1.0), bar * 0.9 * iBars);

    // 비트에 맞춰 커버 뒤에서 번지는 빛.
    float halo = exp(-max(edgeDist, 0.0) / (iRadius * 0.6));
    col += c1 * halo * iBeat * 0.35;

    col += (hash21(fragCoord) - 0.5) * 0.025;
    return half4(col, 1.0);
}
"""

/**
 * 음원이 연결되지 않았을 때 쓰는 가짜 값: 120 BPM 킥 + 대역마다 다르게 흔들리는 sin.
 */
private fun fakeBands(t: Float, out: FloatArray) {
    val beatPhase = (t * 2f) % 1f
    val kick = exp(-beatPhase * 6f)
    val hat = exp(-((t * 4f) % 1f) * 10f)
    for (i in 0 until BAND_COUNT) {
        val x = i / (BAND_COUNT - 1f)
        val wobble = 0.5f + 0.5f * sin(t * (2.1f + i * 0.63f) + i * 1.7f)
        val low = kick * (1f - x) * (1f - x)
        val mid = wobble * (0.25f + 0.25f * kick) * (1f - 0.5f * x)
        val high = hat * x * x * 0.7f
        out[i] = (low + mid + high).coerceIn(0f, 1f)
    }
}

/**
 * 샘플 음원을 재생하면서 Visualizer 로 주파수 분석(FFT) 결과를 받아 16개 대역 값으로 바꾼다.
 * 결과는 [target] 에 0~1 로 들어가고, 화면 쪽에서 매 프레임 부드럽게 따라간다.
 */
private class TrackAnalyzer(context: android.content.Context, private val target: FloatArray) {
    val player: MediaPlayer = MediaPlayer.create(context, R.raw.sample_track).apply { isLooping = true }
    private val visualizer = Visualizer(player.audioSessionId)

    init {
        val captureSize = Visualizer.getCaptureSizeRange()[1]
        visualizer.captureSize = captureSize
        // bin 하나가 담당하는 주파수 폭(Hz). samplingRate 는 mHz 단위로 온다.
        val hzPerBin = visualizer.samplingRate / 1000f / captureSize
        val bins = captureSize / 2
        // 40Hz ~ 12kHz 를 log 간격으로 16칸으로 나눈다 (사람 귀가 느끼는 간격에 가깝다).
        val edges = IntArray(BAND_COUNT + 1)
        for (i in edges.indices) {
            val bin = (40f * 300f.pow(i / BAND_COUNT.toFloat()) / hzPerBin).toInt()
            // 저음 쪽은 bin 이 굵어서 여러 대역이 같은 bin 에 몰린다. 대역마다 최소 한 칸씩은 다르게 잡는다.
            edges[i] = maxOf(bin, if (i == 0) 1 else edges[i - 1] + 1).coerceAtMost(bins - 1)
        }
        visualizer.setDataCaptureListener(
            object : Visualizer.OnDataCaptureListener {
                override fun onWaveFormDataCapture(v: Visualizer, waveform: ByteArray, rate: Int) = Unit

                override fun onFftDataCapture(v: Visualizer, fft: ByteArray, rate: Int) {
                    for (b in 0 until BAND_COUNT) {
                        var peak = 0f
                        val from = edges[b]
                        val to = maxOf(edges[b + 1], from + 1)
                        for (k in from until to) {
                            // fft 는 [실수, 허수] 쌍의 나열. 크기 = 두 값의 hypot.
                            val mag = hypot(fft[2 * k].toFloat(), fft[2 * k + 1].toFloat())
                            if (mag > peak) peak = mag
                        }
                        // dB 로 바꾼 뒤 FFT_FLOOR_DB ~ FFT_CEIL_DB 구간을 0~1 로 편다.
                        val db = 20f * log10(peak + 1f)
                        val level = ((db - FFT_FLOOR_DB) / (FFT_CEIL_DB - FFT_FLOOR_DB)).coerceIn(0f, 1f)
                        // 1.5 제곱으로 작은 소리와 큰 소리의 차이를 벌린다.
                        target[b] = level.pow(1.5f)
                    }
                    if (DEBUG_LOG) Log.d("ShaderLab", target.joinToString(" ") { "%.2f".format(it) })
                }
            },
            Visualizer.getMaxCaptureRate(),
            false,
            true,
        )
        visualizer.enabled = true
    }

    fun release() {
        visualizer.enabled = false
        visualizer.release()
        player.release()
    }
}

private const val FFT_FLOOR_DB = 15f
private const val FFT_CEIL_DB = 45f
private const val DEBUG_LOG = false

@Composable
fun AudioReactiveScreen(onBack: () -> Unit, coverIntact: Boolean = false) {
    val context = LocalContext.current
    val cover = rememberCover()
    val colors = remember(cover) { extractColors(cover) }
    val time by rememberShaderTime()
    val shader = remember { RuntimeShader(AUDIO_SRC) }

    val target = remember { FloatArray(BAND_COUNT) }   // 분석 결과 (초당 약 20번 갱신)
    val bands = remember { FloatArray(BAND_COUNT) }    // 화면에 쓰는 값 (매 프레임 target 을 따라감)
    val beat = remember { FloatArray(1) }

    var hasPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        hasPermission = it
    }
    var analyzer by remember { mutableStateOf<TrackAnalyzer?>(null) }
    var playing by remember { mutableStateOf(false) }

    DisposableEffect(hasPermission) {
        val created = if (hasPermission) {
            runCatching { TrackAnalyzer(context, target) }
                .onFailure { Log.e("ShaderLab", "음원 분석을 시작하지 못함", it) }
                .getOrNull()
        } else {
            null
        }
        created?.player?.start()
        analyzer = created
        playing = created != null
        onDispose {
            created?.release()
            analyzer = null
        }
    }
    // 앱이 화면에서 사라지면 멈추고, 돌아오면 이어서 재생.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { analyzer?.player?.pause() }
    LifecycleEventEffect(Lifecycle.Event.ON_START) { if (playing) analyzer?.player?.start() }

    val title = if (coverIntact) "Audio-reactive (커버 원본 유지)" else "Audio-reactive 배경"
    EffectScaffold(title = title, onBack = onBack) {
        Box(
            Modifier
                .fillMaxSize()
                .drawBehind {
                    if (analyzer == null) {
                        fakeBands(time, bands)
                    } else {
                        // 올라갈 때는 빠르게, 내려올 때는 천천히 따라가 움직임을 부드럽게 한다.
                        for (i in 0 until BAND_COUNT) {
                            val t = if (playing) target[i] else 0f
                            bands[i] += (t - bands[i]) * (if (t > bands[i]) 0.55f else 0.14f)
                        }
                    }
                    // 저음 3개 대역 평균을 비트 값으로 쓴다.
                    val low = (bands[0] + bands[1] + bands[2]) / 3f
                    beat[0] = low * low

                    shader.setFloatUniform("iResolution", size.width, size.height)
                    shader.setFloatUniform("iTime", time)
                    shader.setFloatUniform("iBeat", beat[0])
                    shader.setFloatUniform("iCenter", size.width / 2f, size.height / 2f)
                    shader.setFloatUniform("iRadius", COVER_SIZE.toPx() / 2f)
                    shader.setFloatUniform("iSquare", if (coverIntact) 1f else 0f)
                    shader.setFloatUniform("iBars", if (coverIntact) 0f else 1f)
                    shader.setFloatUniform("iBands", bands)
                    colors.forEachIndexed { i, c -> shader.setColor3("c$i", c) }
                    drawRect(ShaderBrush(shader))
                },
        )
        Image(
            bitmap = cover.asImageBitmap(),
            contentDescription = null,
            modifier = Modifier
                .align(Alignment.Center)
                .size(COVER_SIZE)
                .then(
                    if (coverIntact) {
                        // 커버는 자르지도, 키우지도, 위에 얹지도 않는다. 반응하는 것은 배경뿐.
                        Modifier
                    } else {
                        Modifier
                            .graphicsLayer {
                                // time 을 읽어 매 프레임 다시 계산되게 하고, 커버도 비트에 맞춰 살짝 키운다.
                                val scale = 1f + beat[0] * 0.05f + time * 0f
                                scaleX = scale
                                scaleY = scale
                            }
                            .clip(CircleShape)
                    },
                )
                .clickable(enabled = analyzer != null) {
                    val player = analyzer?.player ?: return@clickable
                    if (playing) player.pause() else player.start()
                    playing = !playing
                },
        )
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (analyzer != null) {
                Text(
                    if (playing) "실제 음원에 반응 중 · 커버를 탭하면 일시정지" else "일시정지 · 커버를 탭하면 재생",
                    color = Color.White.copy(alpha = 0.75f),
                    fontSize = 12.sp,
                )
            } else {
                Text("지금은 120 BPM 가짜 비트로 동작 중", color = Color.White.copy(alpha = 0.75f), fontSize = 12.sp)
                Text(
                    "실제 음원 연결",
                    color = Color.White,
                    fontSize = 14.sp,
                    modifier = Modifier
                        .padding(top = 10.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(Color.White.copy(alpha = 0.2f))
                        .clickable { permissionLauncher.launch(Manifest.permission.RECORD_AUDIO) }
                        .padding(horizontal = 18.dp, vertical = 9.dp),
                )
                Text(
                    "재생 소리를 분석하려면 오디오 녹음 권한이 필요합니다 (마이크는 쓰지 않음)",
                    color = Color.White.copy(alpha = 0.55f),
                    fontSize = 11.sp,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }
    }
}
