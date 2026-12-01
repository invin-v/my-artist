package com.myartist.app

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.IdentityHashMap
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * 크기가 다른 타일(소 1x1 · 중 2x2 · 대 가로 3칸)을 3칸 격자에 놓는 묶음.
 * 편집 모드에서는 타일을 끌어 이 묶음 안에서 자리를 바꾼다.
 *  · ⋮⋮ 손잡이를 잡으면 바로, 타일을 길게 누르면 끌기가 시작된다.
 *  · 끄는 동안 손이 잠깐 머물면 "여기 놓으면 이렇게 된다"를 나머지 타일이 움직여 보여 준다.
 *  · 놓으면 그 배치로 확정된다. 위·아래 테두리 밖으로 밀어붙이면 맨 앞 / 맨 끝.
 * 자리 계산은 전부 GridRule(웹 시안과 같은 규칙)이 한다.
 */
@SuppressLint("ViewConstructor")
class TileGridView(
    ctx: Context,
    private val items: MutableList<Tile>,
    private val edit: Boolean,
    private val pal: Palette,
    private val store: Store,
    private val onReordered: () -> Unit,
    private val onStructure: () -> Unit,
    private val onOpen: (Tile) -> Unit
) : ViewGroup(ctx) {

    private val gap = ctx.dp(6f).toDouble()
    private val tol = ctx.dp(2f).toDouble()
    private var order: List<Tile> = items.toList()
    private val views = IdentityHashMap<Tile, View>()
    private var geo: GridRule.Geo? = null

    // 자리가 바뀔 때 미끄러지듯 옮기기 위한 "바뀌기 전 화면 위치"
    private var flipFrom: IdentityHashMap<View, FloatArray>? = null

    // 끌기 상태
    private var drag: Tile? = null
    private var dragView: View? = null
    private var ox = 0f
    private var oy = 0f
    private var base: List<Tile> = emptyList()
    private var h0 = 0
    private var held: DoubleArray? = null
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var lastRawY = 0f
    private val preview = Runnable { showPreview() }
    private val scroller = object : Runnable {
        override fun run() {
            if (drag == null) return
            autoScroll()
            postOnAnimation(this)
        }
    }

    init {
        clipChildren = false
        clipToPadding = false
        for (t in items) {
            val v = tileView(t)
            views[t] = v
            addView(v)
        }
    }

    // ── 배치 ──
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val g = GridRule.pixels(order, w.toDouble(), gap)
        geo = g
        for (t in order) {
            val s = GridRule.boxSize(t, g.placed.pos[t]!!, w.toDouble(), gap)
            views[t]!!.measure(
                MeasureSpec.makeMeasureSpec(s[0].roundToInt(), MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(s[1].roundToInt(), MeasureSpec.EXACTLY)
            )
        }
        setMeasuredDimension(w, ceil(g.height).toInt())
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val g = geo ?: return
        for (tile in order) {
            val v = views[tile]!!
            val p = g.xy[tile]!!
            val x = p[0].roundToInt()
            val y = p[1].roundToInt()
            v.layout(x, y, x + v.measuredWidth, y + v.measuredHeight)
        }
        flipFrom?.let { from ->
            for ((v, old) in from) {
                val dx = old[0] - v.left
                val dy = old[1] - v.top
                v.translationX = dx
                v.translationY = dy
                if (dx != 0f || dy != 0f) v.animate().translationX(0f).translationY(0f).setDuration(180).setInterpolator(DecelerateInterpolator(1.6f)).start()
            }
        }
        flipFrom = null
        if (drag != null) follow(lastX, lastY)
    }

    private fun relayout(next: List<Tile>, includeDragged: Boolean) {
        val from = IdentityHashMap<View, FloatArray>()
        for (v in views.values) {
            if (v === dragView && !includeDragged) continue
            v.animate().cancel()
            from[v] = floatArrayOf(v.left + v.translationX, v.top + v.translationY)
        }
        flipFrom = from
        order = next
        requestLayout()
    }

    // ── 끌기 ──
    private fun startDrag(tile: Tile) {
        if (!edit || drag != null) return
        val v = views[tile] ?: return
        drag = tile
        dragView = v
        v.animate().cancel()
        ox = downX - (v.left + v.translationX)
        oy = downY - (v.top + v.translationY)
        lastX = downX
        lastY = downY
        base = order.toList()
        h0 = height
        held = null
        parent?.requestDisallowInterceptTouchEvent(true)
        v.translationZ = context.dp(10f)
        v.alpha = 0.92f
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        postOnAnimation(scroller)
    }

    /** 잡은 타일을 손가락 아래에 둔다. 묶음 테두리 안에서만 따라다닌다. */
    private fun follow(x: Float, y: Float) {
        val v = dragView ?: return
        val maxY = max(0, h0 - v.height).toFloat()
        val vx = (x - ox).coerceIn(0f, max(0, width - v.width).toFloat())
        val vy = (y - oy).coerceIn(0f, maxY)
        v.translationX = vx - v.left
        v.translationY = vy - v.top
        // 위·아래 테두리 밖으로 밀어붙였는지: 맨 앞 / 맨 끝으로 보내라는 뜻으로 받는다
        val ry = y - oy
        val push = context.dp(8f)
        val edge = if (ry < -push) -1.0 else if (ry > maxY + push) 1.0 else 0.0
        held = doubleArrayOf(vx.toDouble(), vy.toDouble(), edge)
    }

    /** 지금 들고 있는 위치에 놓으면 될 배치. 항상 시작 배치(base)에서 계산하므로 끌고 온 길과 상관없다. */
    private fun target(): List<Tile> {
        val item = drag ?: return order
        val h = held ?: return base
        val rest = base.filter { it !== item }
        return when {
            h[2] > 0 -> rest + item
            h[2] < 0 -> listOf(item) + rest
            else -> GridRule.bestOrder(base, item, h[0], h[1], width.toDouble(), gap, tol).map { it as Tile }
        }
    }

    private fun sameOrder(a: List<Tile>, b: List<Tile>) = a.size == b.size && a.indices.all { a[it] === b[it] }

    private fun showPreview() {
        if (drag == null) return
        val next = target()
        if (!sameOrder(next, order)) relayout(next, false)
    }

    private fun moved(ev: MotionEvent) {
        lastX = ev.x
        lastY = ev.y
        lastRawY = ev.rawY
        follow(lastX, lastY)
        removeCallbacks(preview)
        postDelayed(preview, 120)
    }

    private fun finish() {
        if (drag == null) return
        val v = dragView!!
        removeCallbacks(preview)
        removeCallbacks(scroller)
        val next = target()
        relayout(next, true)
        drag = null
        dragView = null
        v.animate().translationZ(0f).alpha(1f).setDuration(180).start()
        parent?.requestDisallowInterceptTouchEvent(false)
        if (!sameOrder(next, items)) {
            items.clear()
            items.addAll(next)
            onReordered()
        }
    }

    /** 화면 위·아래 가장자리 근처로 끌면 화면을 따라 굴린다. */
    private fun autoScroll() {
        var p = parent
        while (p != null && p !is ScrollView) p = p.parent
        val sv = p as? ScrollView ?: return
        val loc = IntArray(2)
        sv.getLocationOnScreen(loc)
        val rel = lastRawY - loc[1]
        val zone = context.dp(64f)
        val step = context.dp(9f).roundToInt()
        val dy = if (rel < zone) -step else if (rel > sv.height - zone) step else 0
        if (dy == 0) return
        val before = sv.scrollY
        sv.scrollBy(0, dy)
        val d = sv.scrollY - before
        if (d != 0) {
            lastY += d
            follow(lastX, lastY)
            removeCallbacks(preview)
            postDelayed(preview, 120)
        }
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
            downX = ev.x
            downY = ev.y
            lastRawY = ev.rawY
        }
        if (drag == null) return false
        // 끌기가 시작된 뒤의 첫 신호가 '손 뗌'이면 여기서 바로 마무리한다(이 신호는 onTouchEvent 로 오지 않는다)
        when (ev.actionMasked) {
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> finish()
            MotionEvent.ACTION_MOVE -> moved(ev)
        }
        return true
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(ev: MotionEvent): Boolean {
        if (drag == null) return false
        when (ev.actionMasked) {
            MotionEvent.ACTION_MOVE -> moved(ev)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> finish()
        }
        return true
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(preview)
        removeCallbacks(scroller)
        super.onDetachedFromWindow()
    }

    // ── 타일 하나 ──
    @SuppressLint("ClickableViewAccessibility")
    private fun tileView(t: Tile): View {
        val c = context
        val f = FrameLayout(c)
        f.clipRound(c.dp(10f))
        f.background = if (t.yt == null && t.src == null && t.g != null) gradient(t.g!!) else rounded(pal.soft, 0f)
        if (t.yt != null || t.src != null) {
            val iv = ImageView(c)
            iv.scaleType = ImageView.ScaleType.CENTER_CROP
            f.addView(iv, FrameLayout.LayoutParams(-1, -1))
            if (t.yt != null) Img.into(iv, "https://i.ytimg.com/vi/${t.yt}/hqdefault.jpg")
            else Img.into(iv, t.src!!, store.imgFile(t.src!!))
        } else if (edit) {
            f.addView(label("사진을 추가하고\n이 예시는 지워 보세요", 12f, Color.WHITE, true).apply { gravity = Gravity.CENTER; alpha = 0.92f }, FrameLayout.LayoutParams(-1, -1))
        }
        if (t.yt != null) {
            val s = c.dpi(38)
            f.addView(label("▶", 14f, Color.WHITE, false).apply { gravity = Gravity.CENTER; background = rounded(Color.argb(140, 0, 0, 0), s / 2f) }, FrameLayout.LayoutParams(s, s, Gravity.CENTER))
        }
        if (t.cap.isNotEmpty()) {
            f.addView(label(t.cap, 12f, Color.WHITE, true).apply {
                setSingleLine(); ellipsize = TextUtils.TruncateAt.END
                background = shade(178)
                setPadding(c.dpi(8), c.dpi(16), c.dpi(8), c.dpi(6))
            }, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        }
        if (edit) {
            val bar = LinearLayout(c)
            val box = c.dpi(30)
            fun chip(text: String, desc: String) = label(text, 13f, Color.WHITE, true).apply {
                gravity = Gravity.CENTER
                minWidth = box
                background = rounded(Color.argb(158, 0, 0, 0), c.dp(8f))
                contentDescription = desc
            }
            val handle = chip("⋮⋮", "끌어서 순서 바꾸기")
            val size = chip(mapOf("s" to "소", "m" to "중", "l" to "대")[t.size] ?: "소", "크기 바꾸기")
            val del = chip("✕", "삭제")
            bar.addView(handle, LinearLayout.LayoutParams(box, box))
            bar.addView(View(c), LinearLayout.LayoutParams(0, 1, 1f))
            bar.addView(size, LinearLayout.LayoutParams(box, box).apply { rightMargin = c.dpi(4) })
            bar.addView(del, LinearLayout.LayoutParams(box, box))
            f.addView(bar, FrameLayout.LayoutParams(-1, -2, Gravity.TOP).apply { setMargins(c.dpi(5), c.dpi(5), c.dpi(5), 0) })
            handle.setOnTouchListener { _, ev ->
                if (ev.actionMasked == MotionEvent.ACTION_DOWN) startDrag(t)
                true
            }
            size.setOnClickListener {
                t.size = mapOf("s" to "m", "m" to "l", "l" to "s")[t.size] ?: "s"
                onStructure()
            }
            del.setOnClickListener {
                items.remove(t)
                onStructure()
            }
            f.setOnLongClickListener { startDrag(t); true }
        } else {
            f.setOnClickListener { onOpen(t) }
        }
        return f
    }

    private fun label(text: String, sp: Float, color: Int, bold: Boolean) = TextView(context).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        setTextColor(color)
        if (bold) typeface = Typeface.DEFAULT_BOLD
        includeFontPadding = false
    }
}
