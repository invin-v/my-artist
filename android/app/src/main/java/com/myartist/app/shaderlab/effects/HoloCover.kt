package com.myartist.app.shaderlab.effects

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myartist.app.shaderlab.EffectScaffold
import com.myartist.app.shaderlab.rememberCover
import com.myartist.app.shaderlab.rememberShaderTime
import kotlinx.coroutines.launch
import kotlin.math.cos
import kotlin.math.sin

/**
 * 커버 위에 홀로그램 반사를 얹는다. iTilt(-1~1)가 바뀌면 무지개 띠와 빛 반사 위치가 함께 움직인다.
 *  - rainbow: 위치 + 기울기를 cos 에 넣어 만든 무지개색
 *  - stripes: 가는 대각선 줄무늬. 홀로그램 필름의 결처럼 보이게 한다
 *  - glare: 기울기 방향으로 움직이는 둥근 빛
 * 밝은 부분일수록 반사가 강하게 보이도록 원본 밝기(lum)를 곱한다.
 */
private const val HOLO_SRC = """
uniform shader content;
uniform float2 iSize;
uniform float2 iTilt;

half4 main(float2 xy) {
    half4 c = content.eval(xy);
    float2 uv = xy / iSize;

    float phase = (uv.x + uv.y) * 1.6 + iTilt.x * 1.8 + iTilt.y * 1.3;
    float3 rainbow = 0.5 + 0.5 * cos(6.2832 * (phase + float3(0.0, 0.33, 0.67)));

    float stripes = 0.5 + 0.5 * sin((uv.x - uv.y) * 110.0 + iTilt.x * 9.0 - iTilt.y * 6.0);
    float lum = dot(c.rgb, half3(0.299, 0.587, 0.114));
    float mask = 0.35 + 0.65 * smoothstep(0.2, 0.9, lum);

    float3 col = c.rgb;
    col += rainbow * (0.16 + 0.22 * stripes) * mask * (1.0 - col * 0.55);

    float2 lightPos = float2(0.5) + iTilt * 0.55;
    float glare = smoothstep(0.65, 0.0, distance(uv, lightPos));
    col += glare * glare * 0.4;

    return half4(clamp(col, 0.0, 1.0) * c.a, c.a);
}
"""

@Composable
fun HoloCoverScreen(onBack: () -> Unit) {
    val cover = rememberCover()
    val shader = remember { RuntimeShader(HOLO_SRC) }
    val time by rememberShaderTime()
    val scope = rememberCoroutineScope()

    // 기울기 입력 3가지: 손가락 drag, 기기 센서, 아무것도 안 할 때의 자동 흔들림.
    val dragTilt = remember { Animatable(Offset.Zero, Offset.VectorConverter) }
    var dragging by remember { mutableStateOf(false) }
    var sensorTilt by remember { mutableStateOf(Offset.Zero) }

    val context = LocalContext.current
    DisposableEffect(Unit) {
        val manager = context.getSystemService(SensorManager::class.java)
        val sensor = manager?.getDefaultSensor(Sensor.TYPE_GRAVITY)
        var base: FloatArray? = null
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                // 화면을 연 순간의 자세를 기준으로 얼마나 기울였는지만 본다.
                val b = base ?: event.values.clone().also { base = it }
                sensorTilt = Offset(
                    ((b[0] - event.values[0]) / 4f).coerceIn(-1f, 1f),
                    ((event.values[1] - b[1]) / 4f).coerceIn(-1f, 1f),
                )
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        if (sensor != null) manager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_GAME)
        onDispose { manager?.unregisterListener(listener) }
    }

    EffectScaffold(title = "홀로그램 커버", onBack = onBack) {
        Column(
            modifier = Modifier.align(Alignment.Center),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Image(
                bitmap = cover.asImageBitmap(),
                contentDescription = null,
                modifier = Modifier
                    .size(300.dp)
                    .pointerInput(Unit) {
                        detectDragGestures(
                            onDragStart = { dragging = true },
                            onDragEnd = {
                                dragging = false
                                scope.launch { dragTilt.animateTo(Offset.Zero, spring(dampingRatio = 0.5f)) }
                            },
                            onDragCancel = {
                                dragging = false
                                scope.launch { dragTilt.animateTo(Offset.Zero) }
                            },
                        ) { change, drag ->
                            change.consume()
                            val next = dragTilt.value + Offset(drag.x / size.width, drag.y / size.height) * 2f
                            scope.launch {
                                dragTilt.snapTo(Offset(next.x.coerceIn(-1f, 1f), next.y.coerceIn(-1f, 1f)))
                            }
                        }
                    }
                    .graphicsLayer {
                        val sway = if (dragging) Offset.Zero else Offset(sin(time * 0.9f) * 0.35f, cos(time * 0.7f) * 0.25f)
                        val raw = dragTilt.value + sensorTilt + sway
                        val tilt = Offset(raw.x.coerceIn(-1f, 1f), raw.y.coerceIn(-1f, 1f))

                        shader.setFloatUniform("iSize", size.width, size.height)
                        shader.setFloatUniform("iTilt", tilt.x, tilt.y)
                        renderEffect = RenderEffect
                            .createRuntimeShaderEffect(shader, "content")
                            .asComposeRenderEffect()

                        // 카드 자체도 3D 로 기울인다.
                        rotationY = tilt.x * 14f
                        rotationX = -tilt.y * 14f
                        cameraDistance = 14f * density
                        shape = RoundedCornerShape(22.dp)
                        clip = true
                    },
            )
            Text(
                "카드를 끌거나 기기를 기울여 보세요",
                color = Color.White.copy(alpha = 0.7f),
                fontSize = 13.sp,
                modifier = Modifier.padding(top = 36.dp),
            )
        }
    }
}
