package com.myartist.app

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Outline
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.ImageView
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import kotlin.math.roundToInt

/** 화면 색. 기기의 밝은/어두운 모드를 따른다. */
class Palette(ctx: Context) {
    val dark = (ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    val page = Color.parseColor(if (dark) "#16181b" else "#ffffff")
    val ink = Color.parseColor(if (dark) "#f1f3f5" else "#15181c")
    val sub = Color.parseColor(if (dark) "#9aa3ad" else "#6b7480")
    val line = Color.parseColor(if (dark) "#272b30" else "#e6e9ed")
    val soft = Color.parseColor(if (dark) "#1e2125" else "#f4f6f8")
    val green = Color.parseColor(if (dark) "#1ed760" else "#00b140")
    val greenInk = Color.parseColor(if (dark) "#4be585" else "#00892f")
    val danger = Color.parseColor("#e5484d")
}

fun Context.dp(v: Float): Float = v * resources.displayMetrics.density
fun Context.dpi(v: Int): Int = dp(v.toFloat()).roundToInt()

fun rounded(color: Int, radius: Float) = GradientDrawable().apply { setColor(color); cornerRadius = radius }

/** "색1,색2(,색3)" 을 왼쪽 위→오른쪽 아래 그라데이션으로 */
fun gradient(spec: String, radius: Float = 0f) =
    GradientDrawable(GradientDrawable.Orientation.TL_BR, spec.split(",").map { Color.parseColor(it.trim()) }.toIntArray()).apply { cornerRadius = radius }

/** 위는 투명, 아래로 갈수록 어두워지는 덮개(글자가 보이게) */
fun shade(alpha: Int) = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(Color.TRANSPARENT, Color.argb(alpha, 0, 0, 0)))

fun View.clipRound(radius: Float) {
    outlineProvider = object : ViewOutlineProvider() {
        override fun getOutline(v: View, o: Outline) = o.setRoundRect(0, 0, v.width, v.height, radius)
    }
    clipToOutline = true
}

/** 이미지 불러오기: 주소(https://…)나 보관한 파일을 백그라운드에서 읽어 ImageView 에 넣는다. */
object Img {
    private val cache = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 8).toInt()) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    private val pool = Executors.newFixedThreadPool(4)
    private val main = Handler(Looper.getMainLooper())

    fun into(view: ImageView, key: String, file: File? = null) {
        view.tag = key
        cache.get(key)?.let { view.setImageBitmap(it); return }
        pool.execute {
            val bmp = try {
                if (file != null) BitmapFactory.decodeFile(file.path)
                else (URL(key).openConnection() as HttpURLConnection).run {
                    connectTimeout = 8000; readTimeout = 8000
                    inputStream.use { BitmapFactory.decodeStream(it) }
                }
            } catch (e: Exception) {
                null
            }
            if (bmp != null) {
                cache.put(key, bmp)
                main.post { if (view.tag == key) view.setImageBitmap(bmp) }
            }
        }
    }

    fun forget(key: String) {
        cache.remove(key)
    }
}
