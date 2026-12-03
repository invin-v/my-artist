package com.myartist.app.shaderlab

import android.graphics.Color as AndroidColor
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myartist.app.shaderlab.effects.AssembleScreen
import com.myartist.app.shaderlab.effects.AudioReactiveScreen
import com.myartist.app.shaderlab.effects.BubbleRideScreen
import com.myartist.app.shaderlab.effects.BubblesScreen
import com.myartist.app.shaderlab.effects.ChristmasScreen
import com.myartist.app.shaderlab.effects.FilmGrainScreen
import com.myartist.app.shaderlab.effects.FluidGradientScreen
import com.myartist.app.shaderlab.effects.GlassScreen
import com.myartist.app.shaderlab.effects.HoloCoverScreen
import com.myartist.app.shaderlab.effects.JumpLandingScreen
import com.myartist.app.shaderlab.effects.LyricGlowScreen
import com.myartist.app.shaderlab.effects.MirrorGlareScreen
import com.myartist.app.shaderlab.effects.ProgressiveBlurScreen
import com.myartist.app.shaderlab.effects.ShieldScreen
import com.myartist.app.shaderlab.effects.SpaceBlackHoleScreen
import com.myartist.app.shaderlab.effects.StoneSkipScreen
import com.myartist.app.shaderlab.effects.SwallowSeedScreen
import com.myartist.app.shaderlab.effects.TransitionScreen
import com.myartist.app.shaderlab.effects.WhirlpoolScreen
import com.myartist.app.shaderlab.effects.YunseulScreen

class ShaderLabActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                App()
            }
        }
    }
}

private class Effect(
    val id: String,
    val title: String,
    val desc: String,
    val screen: @Composable (onBack: () -> Unit) -> Unit,
)

private val albumEffects = listOf(
    Effect("fluid", "유체 Gradient 배경", "커버에서 뽑은 색이 noise 로 섞이며 흐르는 배경") { FluidGradientScreen(it) },
    Effect("audio", "Audio-reactive 배경", "재생 중인 곡에 맞춰 배경·링·커버가 반응") { AudioReactiveScreen(it) },
    Effect("audioIntact", "Audio-reactive (커버 원본 유지)", "커버는 그대로 두고 배경만 비트에 반응") {
        AudioReactiveScreen(it, coverIntact = true)
    },
    Effect("glass", "Glass 미니 플레이어", "뒤 콘텐츠를 blur·굴절시키는 유리 패널") { GlassScreen(it) },
    Effect("blur", "Progressive blur", "위로 갈수록 점점 흐려지는 상단 영역") { ProgressiveBlurScreen(it) },
    Effect("lyric", "가사 Glow", "현재 줄이 채워지며 빛나고 나머지는 흐려짐") { LyricGlowScreen(it) },
    Effect("holo", "홀로그램 커버", "기울기에 따라 무지갯빛 반사가 움직이는 카드") { HoloCoverScreen(it) },
    Effect("transition", "화면 전환", "터치한 곳에서 퍼지는 ripple·dissolve·melt") { TransitionScreen(it) },
    Effect("grain", "Film grain", "미세한 입자를 얹어 질감을 더하고 banding 을 가림") { FilmGrainScreen(it) },
    Effect("bubbles", "비눗방울", "크기도 터지는 시점도 제각각인 방울이 떠오름") { BubblesScreen(it) },
    Effect("skip", "물수제비", "돌이 튄 자리마다 물결이 퍼지고 비친 커버가 일렁임") { StoneSkipScreen(it) },
    Effect("jump", "점프 착륙", "ramp 로 솟구쳐 한 바퀴 돌고 불을 쏘며 착륙한 뒤 커짐") { JumpLandingScreen(it) },
    Effect("space", "우주 · 블랙홀", "커버가 부풀어 터지고 조각이 블랙홀로 빨려 들어가 다시 모임") { SpaceBlackHoleScreen(it) },
    Effect("mirror", "거울 · 햇빛", "거울에 비친 커버에 햇빛이 닿으면 눈이 부심") { MirrorGlareScreen(it) },
    Effect("yunseul", "윤슬", "바다에 뜬 커버가 물결에 일렁이고 그 위로 햇빛이 부서짐") { YunseulScreen(it) },
    Effect("christmas", "크리스마스", "눈 내리는 밤, 전구 줄과 불빛 사이에 눈 쌓인 커버") { ChristmasScreen(it) },
    Effect("swallow", "제비와 박씨", "제비가 떨어뜨린 씨가 박으로 자라 터지며 커버가 나옴") { SwallowSeedScreen(it) },
    Effect("shield", "방패", "커버 방패로 레이저를 막고, 던진 뒤 떨어지며 커버가 됨") { ShieldScreen(it) },
    Effect("assemble", "조립", "커버 조각이 하나씩 내려와 맞물리고, 완성되면 빛이 훑고 지나감") { AssembleScreen(it) },
    Effect("whirlpool", "소용돌이", "돌던 소용돌이가 풀리면서 그 안에서 커버가 드러남") { WhirlpoolScreen(it) },
    Effect("bubbleRide", "방울 속 앨범", "방울에 든 커버가 떠다니다가 터지면 제자리로 찾아감") { BubbleRideScreen(it) },
)

private const val ROUTE_HOME = "home"
private const val ROUTE_ALBUM = "album"

@Composable
private fun App() {
    var route by rememberSaveable { mutableStateOf(ROUTE_HOME) }

    BackHandler(enabled = route != ROUTE_HOME) {
        route = if (route == ROUTE_ALBUM) ROUTE_HOME else ROUTE_ALBUM
    }

    when (route) {
        ROUTE_HOME -> HomeScreen(onOpenAlbum = { route = ROUTE_ALBUM })
        ROUTE_ALBUM -> AlbumMenuScreen(
            onBack = { route = ROUTE_HOME },
            onOpen = { route = it },
        )
        else -> {
            val effect = albumEffects.firstOrNull { it.id == route }
            if (effect == null) route = ROUTE_ALBUM else effect.screen { route = ROUTE_ALBUM }
        }
    }
}

@Composable
private fun HomeScreen(onOpenAlbum: () -> Unit) {
    val cover = rememberCover()
    Column(
        Modifier
            .fillMaxSize()
            .background(Color(0xFF0B0B10))
            .statusBarsPadding()
            .padding(20.dp),
    ) {
        Text("Shader Lab", color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Bold)
        Text(
            "AGSL 로 만드는 UI 실험",
            color = Color.White.copy(alpha = 0.6f),
            modifier = Modifier.padding(top = 4.dp, bottom = 24.dp),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(Color(0xFF1A1A22))
                .clickable(onClick = onOpenAlbum)
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Image(
                bitmap = cover.asImageBitmap(),
                contentDescription = null,
                modifier = Modifier
                    .size(72.dp)
                    .clip(RoundedCornerShape(12.dp)),
            )
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text("앨범 이미지", color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    "커버 한 장으로 만드는 Shader UI ${albumEffects.size}가지",
                    color = Color.White.copy(alpha = 0.6f),
                    fontSize = 13.sp,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            Text("›", color = Color.White.copy(alpha = 0.5f), fontSize = 26.sp)
        }
    }
}

@Composable
private fun AlbumMenuScreen(onBack: () -> Unit, onOpen: (String) -> Unit) {
    EffectScaffold(title = "앨범 이미지", onBack = onBack) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(top = 60.dp)
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            albumEffects.forEachIndexed { index, effect ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color(0xFF1A1A22))
                        .clickable { onOpen(effect.id) }
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "${index + 1}",
                        color = Color(0xFFFF8FB1),
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.width(30.dp),
                    )
                    Column(Modifier.weight(1f)) {
                        Text(effect.title, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            effect.desc,
                            color = Color.White.copy(alpha = 0.6f),
                            fontSize = 12.sp,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                    Text("›", color = Color.White.copy(alpha = 0.5f), fontSize = 22.sp)
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}
