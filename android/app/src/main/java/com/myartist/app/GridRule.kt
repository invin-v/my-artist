package com.myartist.app

import java.util.IdentityHashMap
import kotlin.math.abs
import kotlin.math.hypot

/** 격자에 놓이는 것. size 는 "s"(1x1) · "m"(2x2) · "l"(가로 3칸, 16:9) */
interface Sized {
    val size: String
}

/**
 * 타일 배치와 끌어 옮기기 규칙.
 * 웹 시안(index.html)의 place / pixels / bestOrder 를 그대로 옮긴 것으로, 화면 코드와 분리된 순수 계산이다.
 * 웹과 결과가 같다는 것은 GridRuleTest 가 웹 코드로 뽑은 정답과 비교해 확인한다.
 */
object GridRule {
    class Pos(val r: Int, val c: Int, val w: Int, val h: Int)
    class Placed(val pos: IdentityHashMap<Sized, Pos>, val occ: ArrayList<Array<Sized?>>)
    class Geo(val xy: IdentityHashMap<Sized, DoubleArray>, val placed: Placed, val height: Double)

    private fun span(size: String): IntArray = when (size) {
        "m" -> intArrayOf(2, 2)
        "l" -> intArrayOf(3, 1)
        else -> intArrayOf(1, 1)
    }

    /** 순서대로 왼쪽→오른쪽, 위→아래로 채운다(지나간 칸으로는 되돌아가지 않는다). */
    fun place(list: List<Sized>): Placed {
        val occ = ArrayList<Array<Sized?>>()
        val pos = IdentityHashMap<Sized, Pos>()
        var r = 0
        var c = 0
        fun free(r: Int, c: Int, w: Int, h: Int): Boolean {
            for (i in r until r + h) for (j in c until c + w) if (i < occ.size && occ[i][j] != null) return false
            return true
        }
        for (it in list) {
            val sp = span(it.size)
            val w = sp[0]
            val h = sp[1]
            while (true) {
                if (c + w > 3) { r++; c = 0; continue }
                if (free(r, c, w, h)) break
                c++
            }
            for (i in r until r + h) {
                while (occ.size <= i) occ.add(arrayOfNulls(3))
                for (j in c until c + w) occ[i][j] = it
            }
            pos[it] = Pos(r, c, w, h)
        }
        return Placed(pos, occ)
    }

    /** 칸 위치를 묶음 왼쪽 위 기준 좌표로 바꾼다. '대' 타일이 있는 줄만 높이가 다르다(16:9). */
    fun pixels(list: List<Sized>, W: Double, gap: Double): Geo {
        val p = place(list)
        val cell = (W - 2 * gap) / 3
        val tops = DoubleArray(p.occ.size)
        var y = 0.0
        for (i in p.occ.indices) {
            tops[i] = y
            val a = p.occ[i].firstOrNull { it != null }
            y += (if (a != null && a.size == "l") W * 9 / 16 else cell) + gap
        }
        val xy = IdentityHashMap<Sized, DoubleArray>()
        for (it in list) {
            val q = p.pos[it]!!
            xy[it] = doubleArrayOf(q.c * (cell + gap), tops[q.r])
        }
        return Geo(xy, p, if (p.occ.isEmpty()) 0.0 else y - gap)
    }

    fun boxSize(it: Sized, q: Pos, W: Double, gap: Double): DoubleArray {
        val cell = (W - 2 * gap) / 3
        return doubleArrayOf(
            q.w * cell + (q.w - 1) * gap,
            if (it.size == "l") W * 9 / 16 else q.h * cell + (q.h - 1) * gap
        )
    }

    private class Scored(val c: List<Sized>, val d: Double, val off: Int, val move: Double)

    /**
     * 끌어 옮기기 규칙. 후보는 끌던 타일을 어느 자리에든 끼워 넣은 배치와, 다른 타일 하나와 맞바꾼 배치 전부.
     * ① 놓은 위치에 가장 가깝게 ② 같으면 놓은 곳의 앞뒤 관계에 맞게 ③ 그래도 같으면 나머지가 가장 덜 움직이게.
     * @param tol 거리가 "같다"고 볼 허용 오차(웹에서는 2px)
     */
    fun bestOrder(base: List<Sized>, item: Sized, heldX: Double, heldY: Double, W: Double, gap: Double, tol: Double): List<Sized> {
        val rest = base.filter { it !== item }
        val at = base.indexOfFirst { it === item }
        val g0 = pixels(base, W, gap)
        val me = boxSize(item, g0.placed.pos[item]!!, W, gap)
        val px = heldX + me[0] / 2
        val py = heldY + me[1] / 2
        // 놓은 타일의 가운데가 다른 타일보다 "읽는 순서로 뒤"인지
        val after = IdentityHashMap<Sized, Boolean>()
        for (o in rest) {
            val xy = g0.xy[o]!!
            val sz = boxSize(o, g0.placed.pos[o]!!, W, gap)
            val cx = xy[0] + sz[0] / 2
            val cy = xy[1] + sz[1] / 2
            after[o] = if (abs(py - cy) > sz[1] / 2) py > cy else px > cx
        }
        fun score(c: List<Sized>): Scored {
            val xy = pixels(c, W, gap).xy
            val p = xy[item]!!
            val k = c.indexOfFirst { it === item }
            var move = 0.0
            var off = 0
            for ((i, o) in c.withIndex()) {
                if (o === item) continue
                val u = g0.xy[o]!!
                val v = xy[o]!!
                move += abs(u[0] - v[0]) + abs(u[1] - v[1])
                if ((i < k) != after[o]) off++
            }
            return Scored(c, hypot(p[0] - heldX, p[1] - heldY), off, move)
        }
        val all = ArrayList<Scored>()
        for (i in 0..rest.size) all.add(score(rest.subList(0, i) + item + rest.subList(i, rest.size)))
        for (j in base.indices) if (j != at) {
            val c = base.toMutableList()
            c[at] = base[j]
            c[j] = item
            all.add(score(c))
        }
        val m = all.minOf { it.d }
        return all.filter { it.d <= m + tol }.sortedWith(compareBy<Scored> { it.off }.thenBy { it.move }).first().c
    }
}
