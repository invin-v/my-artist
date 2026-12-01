package com.myartist.app

import org.junit.Assert.assertEquals
import org.junit.Test

/** 웹 시안의 규칙 코드로 뽑은 정답(rule-cases.txt)과 Kotlin 규칙의 결과가 같은지 확인한다. */
class GridRuleTest {
    private class T(val id: Int, override val size: String) : Sized

    @Test
    fun sameAsWeb() {
        val lines = javaClass.getResourceAsStream("/rule-cases.txt")!!.bufferedReader().readLines().filter { it.isNotBlank() }
        var n = 0
        for (line in lines) {
            val f = line.split(" ")
            val list = f[0].mapIndexed { i, ch -> T(i, ch.toString()) }
            val item = list[f[1].toInt()]
            val w = f[4].toDouble()
            val out = GridRule.bestOrder(list, item, f[2].toDouble(), f[3].toDouble(), w, 6.0, 2.0)
            assertEquals("order: $line", f[5], out.joinToString(",") { (it as T).id.toString() })
            val xy = GridRule.pixels(out, w, 6.0).xy
            val pos = out.joinToString(",") { o -> xy[o]!!.joinToString(":") { String.format(java.util.Locale.US, "%.3f", it) } }
            assertEquals("positions: $line", f[6], pos)
            n++
        }
        assertEquals(3000, n)
    }
}
