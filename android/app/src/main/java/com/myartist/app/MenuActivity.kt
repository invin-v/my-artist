package com.myartist.app

import android.app.Activity
import android.app.Dialog
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.myartist.app.shaderlab.ShaderLabActivity
import kotlin.math.max

/** 앱의 첫 화면: 메뉴 목록. 항목을 누르면 그 화면을 보여 준다. */
class MenuActivity : Activity() {
    private lateinit var pal: Palette

    /** 메뉴 항목: 아이콘 글자 · 아이콘 색 · 이름 · 설명 · 여는 동작 */
    private class Item(val mark: String, val colors: String, val name: String, val desc: String, val open: () -> Unit)

    /** 새 화면을 늘리려면 여기에 한 줄 더한다. */
    private val items by lazy {
        listOf(
            Item("비", "#6f9bf5,#22344f", "비 오는 효과", "창밖에 비가 내리고 빗방울이 유리에 튑니다.") { showEffect(RainView(this), "비 오는 효과") },
            Item("눈", "#bfe3ff,#6b8fd6", "눈 오는 효과", "눈송이가 흩날리며 내립니다.") { showEffect(SnowView(this), "눈 오는 효과") },
            Item("향", "#9be7b4,#00b140", "나만의 아티스트", "리센느로 꾸민 내 프로필 화면입니다.") { startActivity(Intent(this, MainActivity::class.java)) },
            Item("S", "#ff8fb1,#7a5cff", "Shader", "앨범 커버 한 장으로 만드는 Shader UI 모음입니다.") { openShaderLab() }
        )
    }

    private fun text(s: String, sp: Float, color: Int = pal.ink, bold: Boolean = false) = TextView(this).apply {
        text = s
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        setTextColor(color)
        if (bold) typeface = Typeface.DEFAULT_BOLD
    }

    private fun lp(w: Int, h: Int, weight: Float = 0f) = LinearLayout.LayoutParams(w, h, weight)

    /** 시스템 막대·카메라 구멍에 가리지 않게 안쪽 여백을 준다 */
    private fun View.padForSystemBars() = setOnApplyWindowInsetsListener { v, insets ->
        if (Build.VERSION.SDK_INT >= 30) {
            val i = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            v.setPadding(i.left, i.top, i.right, i.bottom)
        } else {
            @Suppress("DEPRECATION")
            v.setPadding(insets.systemWindowInsetLeft, insets.systemWindowInsetTop, insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
        }
        insets
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pal = Palette(this)
        window.statusBarColor = pal.page
        window.navigationBarColor = pal.page
        if (!pal.dark) window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR

        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(pal.page) }
        root.padForSystemBars()
        root.addView(text("메뉴", 17f, bold = true).apply { setPadding(dpi(16), dpi(14), dpi(16), dpi(14)) })
        val hair = max(1, dpi(1) / 2)
        root.addView(View(this).apply { setBackgroundColor(pal.line) }, lp(-1, hair))

        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        items.forEach { item ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dpi(16), dpi(14), dpi(16), dpi(14))
                setOnClickListener { item.open() }
            }
            row.addView(text(item.mark, 16f, Color.WHITE, true).apply {
                gravity = Gravity.CENTER
                background = gradient(item.colors, dp(12f))
            }, lp(dpi(44), dpi(44)))
            val tx = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dpi(14), 0, dpi(8), 0) }
            tx.addView(text(item.name, 16f, bold = true))
            tx.addView(text(item.desc, 13f, pal.sub))
            row.addView(tx, lp(0, -2, 1f))
            row.addView(text("›", 18f, pal.sub))
            list.addView(row, lp(-1, -2))
            // 항목 사이 줄: 글자 시작 위치에 맞춘다
            list.addView(View(this).apply { setBackgroundColor(pal.line) }, lp(-1, hair).apply { leftMargin = dpi(74) })
        }
        root.addView(ScrollView(this).apply { addView(list, FrameLayout.LayoutParams(-1, -2)) }, lp(-1, 0, 1f))
        setContentView(root)
    }

    /** Shader 화면은 AGSL(RuntimeShader)을 쓰므로 Android 13(API 33) 이상에서만 연다. */
    private fun openShaderLab() {
        if (Build.VERSION.SDK_INT >= 33) startActivity(Intent(this, ShaderLabActivity::class.java))
        else Toast.makeText(this, "Shader 화면은 Android 13 이상에서 볼 수 있습니다.", Toast.LENGTH_SHORT).show()
    }

    /** 효과 화면(비·눈)을 화면 가득 보여 준다. 닫으면 메뉴로 돌아온다. */
    private fun showEffect(effect: View, caption: String) {
        val d = Dialog(this, android.R.style.Theme_Black_NoTitleBar)
        // 상태 표시줄·내비게이션 막대 뒤까지 화면 끝에서 끝까지 그리게 한다
        d.window?.apply {
            addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
            statusBarColor = Color.TRANSPARENT
            navigationBarColor = Color.TRANSPARENT
            if (Build.VERSION.SDK_INT >= 29) isNavigationBarContrastEnforced = false
            if (Build.VERSION.SDK_INT >= 28) attributes = attributes.apply {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
            if (Build.VERSION.SDK_INT >= 30) setDecorFitsSystemWindows(false)
            else @Suppress("DEPRECATION") {
                decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            }
        }
        val f = FrameLayout(this)
        f.addView(effect, FrameLayout.LayoutParams(-1, -1))
        val over = FrameLayout(this)
        over.padForSystemBars()
        over.addView(text("‹ 메뉴", 14f, Color.WHITE, true).apply {
            setPadding(dpi(14), dpi(7), dpi(14), dpi(7))
            background = rounded(Color.argb(70, 255, 255, 255), dp(999f))
            contentDescription = "메뉴로 돌아가기"
            setOnClickListener { d.dismiss() }
        }, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START).apply { setMargins(dpi(16), dpi(14), 0, 0) })
        over.addView(text(caption, 13f, Color.WHITE).apply { alpha = 0.7f },
            FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = dpi(20) })
        f.addView(over, FrameLayout.LayoutParams(-1, -1))
        d.setContentView(f)
        d.show()
    }
}
