package com.myartist.app

import android.app.Activity
import android.app.AlertDialog
import android.app.Dialog
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** 프로필 안의 "나만의 아티스트" 화면. 웹 시안(index.html)과 같은 구성·같은 편집 기능. */
class MainActivity : Activity() {
    private lateinit var pal: Palette
    private lateinit var store: Store
    private lateinit var state: State
    private var edit = false
    private lateinit var content: LinearLayout
    private lateinit var editBtn: TextView
    private var onPicked: ((String) -> Unit)? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pal = Palette(this)
        store = Store(this)
        state = store.load()
        edit = savedInstanceState?.getBoolean("edit") ?: false
        buildShell()
        render()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean("edit", edit)
    }

    // ── 작은 도우미 ──
    private fun text(s: String, sp: Float, color: Int = pal.ink, bold: Boolean = false) = TextView(this).apply {
        text = s
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        setTextColor(color)
        if (bold) typeface = Typeface.DEFAULT_BOLD
    }

    private fun row() = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    private fun col() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    private fun lp(w: Int, h: Int, weight: Float = 0f) = LinearLayout.LayoutParams(w, h, weight)
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
    private fun uid(p: String) = p + java.lang.Long.toString(System.currentTimeMillis(), 36) + (100..999).random()
    private fun save() = store.save(state)

    // ── 바깥 틀: 위 막대 · 스크롤 내용 · 아래 탭 ──
    private fun buildShell() {
        window.statusBarColor = pal.page
        window.navigationBarColor = pal.page
        if (!pal.dark) window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
        val root = col().apply { setBackgroundColor(pal.page) }
        // 시스템 막대(상태 표시줄·내비게이션)와 키보드에 가리지 않게 안쪽 여백을 준다
        root.setOnApplyWindowInsetsListener { v, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val i = insets.getInsets(android.view.WindowInsets.Type.systemBars() or android.view.WindowInsets.Type.ime())
                v.setPadding(i.left, i.top, i.right, i.bottom)
            } else {
                @Suppress("DEPRECATION")
                v.setPadding(insets.systemWindowInsetLeft, insets.systemWindowInsetTop, insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
            }
            insets
        }

        val top = row().apply { setPadding(dpi(16), dpi(10), dpi(16), dpi(10)) }
        top.addView(text("‹", 24f).apply {
            setPadding(0, 0, dpi(12), dpi(3))
            contentDescription = "메뉴로 돌아가기"
            setOnClickListener { finish() }
        })
        top.addView(text("프로필", 17f, bold = true), lp(0, -2, 1f))
        editBtn = text("편집", 14f, bold = true).apply {
            setPadding(dpi(14), dpi(6), dpi(14), dpi(6))
            setOnClickListener {
                edit = !edit
                render()
                if (!edit) toast("저장했습니다.")
            }
        }
        top.addView(editBtn)
        root.addView(top)
        root.addView(View(this).apply { setBackgroundColor(pal.line) }, lp(-1, max(1, dpi(1) / 2)))

        val scroll = ScrollView(this).apply { isFillViewport = true }
        content = col().apply { setPadding(0, 0, 0, dpi(28)) }
        scroll.addView(content, FrameLayout.LayoutParams(-1, -2))
        root.addView(scroll, lp(-1, 0, 1f))

        root.addView(View(this).apply { setBackgroundColor(pal.line) }, lp(-1, max(1, dpi(1) / 2)))
        val tabs = row().apply { setPadding(0, dpi(8), 0, dpi(8)) }
        listOf("홈", "탐색", "검색", "프로필").forEach { name ->
            val on = name == "프로필"
            val c = col().apply { gravity = Gravity.CENTER_HORIZONTAL }
            c.addView(View(this).apply { background = rounded(if (on) pal.green else pal.line, dp(7f)) }, lp(dpi(22), dpi(22)))
            c.addView(text(name, 11f, if (on) pal.greenInk else pal.sub, true).apply { setPadding(0, dpi(3), 0, 0); gravity = Gravity.CENTER }, lp(-1, -2))
            tabs.addView(c, lp(0, -2, 1f))
        }
        root.addView(tabs)
        setContentView(root)
    }

    // ── 그리기 ──
    private fun render() {
        editBtn.text = if (edit) "완료" else "편집"
        editBtn.setTextColor(if (edit) Color.WHITE else pal.ink)
        editBtn.background = if (edit) rounded(pal.green, dp(999f))
        else rounded(pal.page, dp(999f)).apply { setStroke(max(1, dpi(1)), pal.line) }

        content.removeAllViews()
        // 내 프로필
        val me = row().apply { setPadding(dpi(16), dpi(18), dpi(16), dpi(6)) }
        me.addView(text("향", 22f, Color.WHITE, true).apply {
            gravity = Gravity.CENTER; background = gradient("#9be7b4,#00b140", dp(30f))
            contentDescription = "내 캐릭터 보기"
            setOnClickListener { showCharacter() }
        }, lp(dpi(60), dpi(60)))
        val who = col().apply { setPadding(dpi(14), 0, 0, 0) }
        who.addView(text("향기수집가", 19f, bold = true))
        who.addView(text("리센느와 함께 걷는 중 · 예시 프로필", 13f, pal.sub))
        me.addView(who)
        content.addView(me)
        val stats = row().apply { setPadding(dpi(16), dpi(8), dpi(16), dpi(14)) }
        listOf("128" to "좋아요", "7" to "플레이리스트", "12" to "팬 맺기").forEach { (n, l) ->
            stats.addView(text(n, 15f, bold = true))
            stats.addView(text(" $l", 13f, pal.sub).apply { setPadding(0, 0, dpi(18), 0) })
        }
        content.addView(stats)
        val tabs = row().apply { setPadding(dpi(8), 0, dpi(8), 0) }
        listOf("나만의 아티스트", "플레이리스트", "좋아요").forEachIndexed { i, n ->
            // 선택된 탭은 아래에 초록 줄: 초록 바탕 위에 화면색을 아래 2dp 만 남기고 덮는다
            val under = android.graphics.drawable.LayerDrawable(arrayOf(
                android.graphics.drawable.ColorDrawable(if (i == 0) pal.green else pal.page),
                android.graphics.drawable.ColorDrawable(pal.page)
            )).apply { setLayerInset(1, 0, 0, 0, dpi(2)) }
            tabs.addView(text(n, 14f, if (i == 0) pal.ink else pal.sub, true).apply {
                setPadding(dpi(12), dpi(10), dpi(12), dpi(10))
                background = under
            }, lp(-2, -2))
        }
        content.addView(tabs)
        content.addView(View(this).apply { setBackgroundColor(pal.line) }, lp(-1, max(1, dpi(1) / 2)))

        content.addView(hero(), lp(-1, dpi(190)).apply { setMargins(dpi(16), dpi(14), dpi(16), 0) })

        state.sections.forEachIndexed { i, sc ->
            if (!sc.on && !edit) return@forEachIndexed
            val sec = col().apply { setPadding(dpi(16), dpi(20), dpi(16), 0); alpha = if (sc.on) 1f else 0.42f }
            val head = row().apply { setPadding(0, 0, 0, dpi(10)) }
            val title = SECTION_TITLES[sc.id]!!
            head.addView(text(title.first, 17f, bold = true), lp(0, -2, 1f))
            if (title.second.isNotEmpty()) head.addView(text(title.second, 11f, pal.sub, true).apply {
                setPadding(dpi(6), dpi(1), dpi(6), dpi(1))
                background = rounded(Color.TRANSPARENT, dp(4f)).apply { setStroke(max(1, dpi(1)), pal.line) }
            })
            if (edit) {
                fun ctl(label: String, enabled: Boolean, wide: Boolean, act: () -> Unit) = text(label, if (wide) 12f else 14f).apply {
                    gravity = Gravity.CENTER
                    background = rounded(pal.soft, dp(8f))
                    alpha = if (enabled) 1f else 0.3f
                    if (wide) setPadding(dpi(8), 0, dpi(8), 0)
                    if (enabled) setOnClickListener { act() }
                }
                val m = lp(dpi(30), dpi(30)).apply { leftMargin = dpi(4) }
                head.addView(ctl("↑", i > 0, false) { state.sections.add(i - 1, state.sections.removeAt(i)); save(); render() }.apply { contentDescription = "위로" }, m)
                head.addView(ctl("↓", i < state.sections.size - 1, false) { state.sections.add(i + 1, state.sections.removeAt(i)); save(); render() }.apply { contentDescription = "아래로" }, lp(dpi(30), dpi(30)).apply { leftMargin = dpi(4) })
                head.addView(ctl(if (sc.on) "숨김" else "표시", true, true) { sc.on = !sc.on; save(); render() }, lp(-2, dpi(30)).apply { leftMargin = dpi(4) })
            }
            sec.addView(head)
            when (sc.id) {
                "about" -> about(sec)
                "albums" -> albums(sec)
                "videos" -> grid(sec, state.videos, "+ 영상 추가") { addVideo() }
                "photos" -> grid(sec, state.photos, "+ 사진 추가") {
                    pickImage { ref -> state.photos.add(Tile(uid("p"), "s", src = ref)); save(); render() }
                }
                "links" -> links(sec)
                "memo" -> memo(sec)
            }
            content.addView(sec)
        }
        if (edit) content.addView(text("처음 상태로 되돌리기", 13f, pal.sub).apply {
            paint.isUnderlineText = true
            setPadding(dpi(16), dpi(26), dpi(16), 0)
            setOnClickListener {
                AlertDialog.Builder(this@MainActivity)
                    .setMessage("편집한 내용과 넣은 사진이 모두 지워집니다. 처음 상태로 되돌릴까요?")
                    .setPositiveButton("되돌리기") { _, _ -> store.reset(); state = State.default(); save(); render() }
                    .setNegativeButton("취소", null).show()
            }
        })
    }

    // ── 내 캐릭터: "향" 버튼을 누르면 3D 캐릭터가 나오고, 아래에서 꾸민다 ──
    private fun showCharacter() {
        val d = Dialog(this)
        d.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
        val card = col().apply { background = rounded(pal.page, dp(22f)); setPadding(dpi(18), dpi(16), dpi(18), dpi(18)) }
        val head = row()
        head.addView(text("내 캐릭터", 17f, bold = true), lp(0, -2, 1f))
        head.addView(text("닫기", 14f, pal.sub, true).apply { setPadding(dpi(10), dpi(6), 0, dpi(6)); setOnClickListener { d.dismiss() } })
        card.addView(head)
        val stage = CharacterView(this, pal.soft)
        val apply = { stage.setLook(Color.parseColor(state.charColor), state.charEar, state.charDeco) }
        apply()
        card.addView(stage, lp(-1, dpi(300)).apply { topMargin = dpi(10) })
        card.addView(text("좌우로 끌면 돌고, 톡 누르면 폴짝 뜁니다.", 12f, pal.sub).apply { gravity = Gravity.CENTER; setPadding(0, dpi(8), 0, dpi(4)) }, lp(-1, -2))

        val options = col()
        card.addView(options)
        lateinit var draw: () -> Unit
        fun group(title: String, body: LinearLayout) {
            options.addView(text(title, 12f, pal.sub, true).apply { setPadding(0, dpi(12), 0, dpi(6)) })
            options.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(body) })
        }
        fun chips(title: String, current: String, items: List<Pair<String, String>>, pick: (String) -> Unit) {
            val line = row()
            items.forEach { (key, label) ->
                val on = key == current
                line.addView(text(label, 13f, if (on) Color.WHITE else pal.ink, true).apply {
                    setPadding(dpi(14), dpi(7), dpi(14), dpi(7))
                    background = rounded(if (on) pal.green else pal.soft, dp(999f))
                    setOnClickListener { pick(key); save(); apply(); draw() }
                }, lp(-2, -2).apply { rightMargin = dpi(6) })
            }
            group(title, line)
        }
        draw = {
            options.removeAllViews()
            val colors = row()
            listOf("#9ee8b8" to "민트", "#ffb3c7" to "핑크", "#c9b6ff" to "라벤더", "#a6dcff" to "하늘", "#ffe08a" to "레몬", "#ffffff" to "하양").forEach { (hex, name) ->
                val on = hex == state.charColor
                colors.addView(View(this).apply {
                    contentDescription = name
                    background = rounded(Color.parseColor(hex), dp(18f)).apply { setStroke(dpi(if (on) 3 else 1), if (on) pal.green else pal.line) }
                    setOnClickListener { state.charColor = hex; save(); apply(); draw() }
                }, lp(dpi(36), dpi(36)).apply { rightMargin = dpi(10) })
            }
            group("몸 색", colors)
            chips("귀", state.charEar, listOf("round" to "둥근 귀", "cat" to "뾰족 귀", "bunny" to "긴 귀")) { state.charEar = it }
            chips("머리 장식", state.charDeco, listOf("sprout" to "새싹", "ribbon" to "리본", "hat" to "털모자", "none" to "없음")) { state.charDeco = it }
        }
        draw()
        d.setContentView(card)
        d.window?.apply {
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
            setLayout((resources.displayMetrics.widthPixels * 0.92f).toInt(), ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        d.setOnDismissListener { stage.onPause() }
        d.show()
    }

    private fun hero(): View {
        val f = FrameLayout(this)
        f.clipRound(dp(18f))
        f.background = gradient("#f6a6c1,#c9a4f2,#8fd3f4")
        state.hero?.let { ref ->
            val iv = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
            f.addView(iv, FrameLayout.LayoutParams(-1, -1))
            Img.into(iv, ref, store.imgFile(ref))
        }
        f.addView(View(this).apply { background = shade(158) }, FrameLayout.LayoutParams(-1, -1))
        val box = col().apply { setPadding(dpi(16), dpi(16), dpi(16), dpi(16)) }
        box.addView(text("나만의 아티스트", 12f, Color.WHITE, true).apply {
            setPadding(dpi(10), dpi(3), dpi(10), dpi(3))
            background = rounded(Color.argb(56, 255, 255, 255), dp(999f))
        }, lp(-2, -2).apply { bottomMargin = dpi(6) })
        val name = row().apply { gravity = Gravity.BOTTOM }
        name.addView(text(Artist.name, 28f, Color.WHITE, true))
        name.addView(text(Artist.en, 15f, Color.WHITE, true).apply { setPadding(dpi(6), 0, 0, dpi(4)); alpha = 0.9f })
        box.addView(name)
        box.addView(text("데뷔 ${Artist.debut} · ${Artist.label}", 13f, Color.WHITE).apply { alpha = 0.92f })
        f.addView(box, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        if (edit) f.addView(text(if (state.hero != null) "대표 사진 바꾸기" else "대표 사진 넣기", 12f, Color.WHITE, true).apply {
            setPadding(dpi(12), dpi(6), dpi(12), dpi(6))
            background = rounded(Color.argb(140, 0, 0, 0), dp(999f))
            setOnClickListener { pickImage { ref -> state.hero = ref; save(); render() } }
        }, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END).apply { setMargins(0, dpi(10), dpi(10), 0) })
        return f
    }

    private fun about(sec: LinearLayout) {
        val facts = listOf("데뷔" to Artist.debut, "데뷔작" to Artist.debutWork, "소속" to Artist.label, "활동" to "2024 ~ 현재")
        facts.chunked(2).forEachIndexed { r, pair ->
            val line = row()
            pair.forEachIndexed { i, (k, v) ->
                val c = col().apply { background = rounded(pal.soft, dp(12f)); setPadding(dpi(12), dpi(10), dpi(12), dpi(10)) }
                c.addView(text(k, 12f, pal.sub))
                c.addView(text(v, 15f, bold = true).apply { setSingleLine(); ellipsize = TextUtils.TruncateAt.END })
                line.addView(c, lp(0, -2, 1f).apply { if (i == 0) rightMargin = dpi(8) })
            }
            sec.addView(line, lp(-1, -2).apply { if (r > 0) topMargin = dpi(8) })
        }
        val chips = row()
        Artist.members.forEach { m ->
            chips.addView(text(m, 13f, bold = true).apply { setPadding(dpi(12), dpi(4), dpi(12), dpi(4)); background = rounded(pal.soft, dp(999f)) }, lp(-2, -2).apply { rightMargin = dpi(6) })
        }
        sec.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(chips) }, lp(-1, -2).apply { topMargin = dpi(8) })
        sec.addView(text(Artist.concept, 13f, pal.sub), lp(-1, -2).apply { topMargin = dpi(10) })
    }

    private fun albums(sec: LinearLayout) {
        val line = row().apply { gravity = Gravity.TOP; setPadding(dpi(16), dpi(2), dpi(4), dpi(6)) }
        Artist.albums.sortedByDescending { it.id == state.fav }.forEach { a ->
            val el = col()
            val cov = FrameLayout(this)
            cov.clipRound(dp(12f))
            val ref = state.covers[a.id]
            if (ref != null) {
                val iv = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
                cov.addView(iv, FrameLayout.LayoutParams(-1, -1))
                Img.into(iv, ref, store.imgFile(ref))
            } else {
                cov.background = gradient(a.g)
                cov.addView(text(a.t, 15f, Color.WHITE, true).apply { setPadding(dpi(10), dpi(10), dpi(10), dpi(10)) }, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
            }
            if (edit || state.fav == a.id) cov.addView(text("♥", 15f, Color.WHITE).apply {
                gravity = Gravity.CENTER
                contentDescription = "최애 음반으로 고정"
                background = rounded(if (state.fav == a.id) pal.green else Color.argb(90, 0, 0, 0), dp(15f))
                setOnClickListener { state.fav = if (state.fav == a.id) null else a.id; save(); render() }
            }, FrameLayout.LayoutParams(dpi(30), dpi(30), Gravity.TOP or Gravity.END).apply { setMargins(0, dpi(6), dpi(6), 0) })
            if (edit) cov.addView(text(if (ref != null) "표지 바꾸기" else "표지 넣기", 11f, Color.WHITE, true).apply {
                setPadding(dpi(8), dpi(3), dpi(8), dpi(3))
                background = rounded(Color.argb(140, 0, 0, 0), dp(999f))
                setOnClickListener { pickImage { r -> state.covers[a.id] = r; save(); render() } }
            }, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START).apply { setMargins(dpi(6), dpi(6), 0, 0) })
            el.addView(cov, lp(dpi(136), dpi(136)))
            el.addView(text(a.t, 14f, bold = true).apply { setSingleLine(); ellipsize = TextUtils.TruncateAt.END; setPadding(0, dpi(7), 0, 0) })
            el.addView(text("${a.type} · ${a.d}", 12f, pal.sub))
            val tt = row().apply { setPadding(0, dpi(3), 0, 0); gravity = Gravity.TOP }
            tt.addView(text("타이틀", 10f, pal.greenInk, true).apply {
                setPadding(dpi(3), 0, dpi(3), 0)
                background = rounded(Color.TRANSPARENT, dp(3f)).apply { setStroke(max(1, dpi(1)), pal.greenInk) }
            }, lp(-2, -2).apply { rightMargin = dpi(4); topMargin = dpi(1) })
            tt.addView(text(a.title.joinToString(", "), 12f), lp(0, -2, 1f))
            el.addView(tt)
            if (a.tracks.isNotEmpty()) el.addView(text(a.tracks, 12f, pal.sub).apply { setPadding(0, dpi(2), 0, 0) })
            line.addView(el, lp(dpi(136), -2).apply { rightMargin = dpi(12) })
        }
        // 화면 양끝까지 흘러가도록 묶음의 좌우 여백(16)을 상쇄한다
        sec.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; clipToPadding = false; addView(line) },
            lp(-1, -2).apply { leftMargin = -dpi(16); rightMargin = -dpi(16) })
    }

    private fun grid(sec: LinearLayout, items: MutableList<Tile>, addLabel: String, onAdd: () -> Unit) {
        sec.clipChildren = false
        sec.addView(TileGridView(this, items, edit, pal, store, onReordered = { save() }, onStructure = { save(); render() }, onOpen = { open(it) }), lp(-1, -2))
        if (edit) sec.addView(addButton(addLabel, onAdd))
    }

    private fun addButton(label: String, act: () -> Unit) = text(label, 14f, pal.greenInk, true).apply {
        setPadding(dpi(2), dpi(12), dpi(2), dpi(4))
        setOnClickListener { act() }
    }

    private fun open(t: Tile) {
        if (t.yt != null) browse("https://www.youtube.com/watch?v=${t.yt}")
        else if (t.src != null) {
            // 사진 크게 보기
            val d = Dialog(this, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
            val iv = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_CENTER; setBackgroundColor(Color.BLACK); setOnClickListener { d.dismiss() } }
            Img.into(iv, t.src!!, store.imgFile(t.src!!))
            d.setContentView(iv)
            d.show()
        }
    }

    private fun browse(url: String) = try {
        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    } catch (e: Exception) {
        toast("이 주소를 열 수 있는 앱이 없습니다.")
    }

    private fun linkStyle(u: String): Pair<String, String> = when {
        "instagram.com" in u -> "IG" to "#f9ce34,#ee2a7b,#6228d7"
        "youtube.com" in u || "youtu.be" in u -> "YT" to "#ff0033,#ff0033"
        Regex("(^|//)(www\\.)?(x|twitter)\\.com").containsMatchIn(u) -> "X" to "#111111,#111111"
        "tiktok.com" in u -> "TT" to "#111111,#111111"
        "melon.com" in u -> "M" to "#00b140,#00b140"
        else -> "↗" to "#6b7480,#6b7480"
    }

    private fun links(sec: LinearLayout) {
        state.links.forEachIndexed { i, l ->
            val st = linkStyle(l.url)
            val a = row().apply { background = rounded(pal.soft, dp(12f)); setPadding(dpi(12), dpi(10), dpi(12), dpi(10)) }
            a.addView(text(st.first, 13f, Color.WHITE, true).apply { gravity = Gravity.CENTER; background = gradient(st.second, dp(10f)) }, lp(dpi(36), dpi(36)))
            val tx = col().apply { setPadding(dpi(12), 0, dpi(8), 0) }
            tx.addView(text(l.label, 14f, bold = true))
            tx.addView(text(l.url.replace(Regex("^https?://(www\\.)?"), ""), 12f, pal.sub).apply { setSingleLine(); ellipsize = TextUtils.TruncateAt.END })
            a.addView(tx, lp(0, -2, 1f))
            a.addView(text(if (edit) "수정" else "›", 14f, pal.sub))
            a.setOnClickListener { if (edit) linkSheet(l) else browse(l.url) }
            sec.addView(a, lp(-1, -2).apply { if (i > 0) topMargin = dpi(8) })
        }
        if (edit) sec.addView(addButton("+ 링크 추가") { linkSheet(null) })
    }

    private fun memo(sec: LinearLayout) {
        if (edit) {
            sec.addView(EditText(this).apply {
                setText(state.memo)
                hint = "입덕 계기, 최애곡, 다녀온 공연 등을 적어 보세요."
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setTextColor(pal.ink); setHintTextColor(pal.sub)
                gravity = Gravity.TOP
                minLines = 4
                background = rounded(pal.soft, dp(12f)).apply { setStroke(max(1, dpi(1)), pal.line) }
                setPadding(dpi(12), dpi(12), dpi(12), dpi(12))
                addTextChangedListener(object : TextWatcher {
                    override fun afterTextChanged(s: Editable?) { state.memo = s.toString(); save() }
                    override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                    override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                })
            }, lp(-1, -2))
        } else {
            sec.addView(text(state.memo.ifEmpty { "아직 메모가 없습니다." }, 14f).apply {
                background = rounded(pal.soft, dp(12f)); setPadding(dpi(12), dpi(12), dpi(12), dpi(12))
            }, lp(-1, -2))
        }
    }

    // ── 입력 창 ──
    private fun sheet(title: String, fields: List<Triple<String, String, String>>, onDelete: (() -> Unit)?, onOk: (List<String>) -> Boolean) {
        val box = col().apply { setPadding(dpi(20), dpi(8), dpi(20), 0) }
        val inputs = fields.map { (label, value, hint) ->
            box.addView(text(label, 12f, Color.GRAY).apply { setPadding(0, dpi(10), 0, 0) })
            EditText(this).apply { setText(value); this.hint = hint; setSingleLine(); box.addView(this) }
        }
        val b = AlertDialog.Builder(this).setTitle(title).setView(box).setPositiveButton("확인", null).setNegativeButton("취소", null)
        if (onDelete != null) b.setNeutralButton("삭제") { _, _ -> onDelete() }
        val d = b.create()
        d.setOnShowListener {
            // '확인'은 입력이 올바를 때만 창을 닫는다
            d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener { if (onOk(inputs.map { it.text.toString().trim() })) d.dismiss() }
        }
        d.show()
    }

    private fun ytId(u: String): String? =
        Regex("(?:v=|youtu\\.be/|shorts/|embed/)([\\w-]{11})").find(u)?.groupValues?.get(1) ?: u.takeIf { Regex("^[\\w-]{11}$").matches(it) }

    private fun addVideo() = sheet("영상 추가", listOf(Triple("YouTube 주소", "", "https://youtu.be/..."), Triple("제목", "", "예: With 무대")), null) { v ->
        val id = ytId(v[0])
        if (id == null) { toast("YouTube 주소를 확인해 주세요."); false }
        else { state.videos.add(Tile(uid("v"), "s", yt = id, cap = v[1])); save(); render(); true }
    }

    private fun linkSheet(l: Link?) = sheet(
        if (l != null) "링크 수정" else "링크 추가",
        listOf(Triple("이름", l?.label ?: "", "예: 팬카페"), Triple("주소", l?.url ?: "", "https://")),
        if (l != null) ({ state.links.remove(l); save(); render() }) else null
    ) { v ->
        if (!Regex("^https?://").containsMatchIn(v[1])) { toast("주소는 https:// 로 시작해야 합니다."); false }
        else {
            if (l != null) { if (v[0].isNotEmpty()) l.label = v[0]; l.url = v[1] }
            else state.links.add(Link(uid("l"), v[0].ifEmpty { "링크" }, v[1]))
            save(); render(); true
        }
    }

    // ── 사진 고르기: 긴 변 1280px 로 줄여 앱 내부 저장소에 보관 ──
    private fun pickImage(cb: (String) -> Unit) {
        onPicked = cb
        val intent = if (Build.VERSION.SDK_INT >= 33) Intent(MediaStore.ACTION_PICK_IMAGES)
        else Intent(Intent.ACTION_GET_CONTENT).apply { type = "image/*"; addCategory(Intent.CATEGORY_OPENABLE) }
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(intent, 1)
        } catch (e: Exception) {
            toast("사진을 고를 수 있는 앱이 없습니다.")
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        val cb = onPicked
        onPicked = null
        val uri = data?.data
        if (requestCode != 1 || resultCode != RESULT_OK || uri == null || cb == null) return
        try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            contentResolver.openInputStream(uri).use { BitmapFactory.decodeStream(it, null, bounds) }
            val longSide = max(bounds.outWidth, bounds.outHeight)
            var sample = 1
            while (longSide / (sample * 2) >= 1280) sample *= 2
            var bmp = contentResolver.openInputStream(uri).use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }
                ?: throw IllegalStateException("decode")
            val k = min(1f, 1280f / max(bmp.width, bmp.height))
            if (k < 1f) bmp = Bitmap.createScaledBitmap(bmp, (bmp.width * k).roundToInt(), (bmp.height * k).roundToInt(), true)
            val ref = "file:" + uid("i")
            FileOutputStream(store.imgFile(ref)).use { bmp.compress(Bitmap.CompressFormat.JPEG, 85, it) }
            cb(ref)
        } catch (e: Exception) {
            toast("이 파일은 사진으로 열 수 없습니다.")
        }
    }
}
