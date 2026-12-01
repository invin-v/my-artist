package com.myartist.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** 영상·사진 타일 하나. yt=YouTube 영상 ID, src=보관한 사진("file:아이디"), g=예시용 그라데이션 "색1,색2" */
class Tile(
    val id: String,
    override var size: String,
    var yt: String? = null,
    var src: String? = null,
    var g: String? = null,
    var cap: String = ""
) : Sized

class Section(val id: String, var on: Boolean)
class Link(val id: String, var label: String, var url: String)

class Album(val id: String, val t: String, val type: String, val d: String, val title: List<String>, val tracks: String, val g: String)

/** 아티스트 기본 정보: 실제 서비스라면 멜론 아티스트 API 에서 내려올 부분 */
object Artist {
    const val name = "리센느"
    const val en = "RESCENE"
    const val debut = "2024.03.26"
    const val debutWork = "싱글 1집 Re:Scene"
    const val label = "더뮤즈엔터테인먼트"
    const val concept = "향기로 장면을 떠올리게 하는 그룹 (re + scene + scent)"
    val members = listOf("원이", "리브", "미나미", "메이", "제나")
    val albums = listOf(
        Album("pulse", "PULSE", "미니 4집", "2026.11.03", listOf("With"), "With · Finest Thing · 백화요란 · MEME · Dragon", "#ff8fa3,#7a5cff"),
        Album("prettygirl", "Pretty Girl", "디지털 싱글 · 리메이크", "2026.07.08", listOf("Pretty Girl"), "첫 음악방송 1위 (2026.07.14)", "#ffb86b,#ff5e8a"),
        Album("runaway", "Runaway", "디지털 싱글", "2026.04.08", listOf("Runaway"), "", "#5ee7df,#4a6cf7"),
        Album("lipbomb", "lip bomb", "미니 3집", "2025.11.25", listOf("Heart Drop", "Bloom"), "Heart Drop · Bloom · Love Echo · Hello XO · MVP", "#f857a6,#ff5858"),
        Album("dearest", "Dearest", "싱글 2집", "2025.07.02", listOf("Deja Vu"), "Deja Vu · Mood", "#a1c4fd,#c2e9fb"),
        Album("glowup", "Glow Up", "미니 2집", "2025.02.05", listOf("Glow Up"), "Glow Up · CRASH · Going on · In My Lotion · Cotton Candy", "#fddb92,#9be7d8"),
        Album("scenedrome", "SCENEDROME", "미니 1집", "2024.08.27", listOf("LOVE ATTACK", "Pinball"), "더블 타이틀", "#f093fb,#f5576c"),
        Album("rescene", "Re:Scene", "싱글 1집 · 데뷔", "2024.03.26", listOf("UhUh"), "YoYo · UhUh", "#84fab0,#8fd3f4")
    )
}

val SECTION_TITLES = mapOf(
    "about" to ("데뷔 · 소개" to "멜론 데이터"),
    "albums" to ("음반 · 타이틀곡" to "멜론 데이터"),
    "videos" to ("영상" to ""),
    "photos" to ("사진" to ""),
    "links" to ("공식 계정 · 링크" to ""),
    "memo" to ("내 메모" to "")
)

class State {
    var sections = ArrayList<Section>()
    var hero: String? = null
    var fav: String? = "pulse"
    var covers = HashMap<String, String>()
    var videos = ArrayList<Tile>()
    var photos = ArrayList<Tile>()
    var links = ArrayList<Link>()
    var memo = ""

    // 내 캐릭터 꾸미기
    var charColor = "#9ee8b8"
    var charEar = "round"
    var charDeco = "sprout"

    /** 지금 쓰이고 있는 사진 파일 표식들 */
    fun refs(): List<String> = (listOf(hero) + covers.values + photos.map { it.src }).filterNotNull()

    companion object {
        fun default() = State().apply {
            sections = arrayListOf(Section("about", true), Section("albums", true), Section("videos", true), Section("photos", true), Section("links", true), Section("memo", true))
            videos = arrayListOf(
                Tile("v1", "l", yt = "pey3E47eSc8", cap = "With"),
                Tile("v2", "s", yt = "rsZwrTNklos", cap = "Runaway"),
                Tile("v3", "s", yt = "9XttLI0oH0I", cap = "LOVE ATTACK"),
                Tile("v4", "s", yt = "h0xUtrb_JBc", cap = "Glow Up"),
                Tile("v5", "m", yt = "ByX8EZq8500", cap = "Heart Drop"),
                Tile("v6", "s", yt = "MC6-82GRK5I", cap = "Bloom"),
                Tile("v7", "s", yt = "zpSejlkSXLA", cap = "UhUh")
            )
            photos = arrayListOf(
                Tile("p1", "m", g = "#f6a6c1,#c9a4f2", cap = "예시 1"),
                Tile("p2", "s", g = "#8fd3f4,#84fab0", cap = "예시 2"),
                Tile("p3", "s", g = "#fddb92,#ff9a9e", cap = "예시 3"),
                Tile("p4", "s", g = "#a18cd1,#fbc2eb", cap = "예시 4"),
                Tile("p5", "s", g = "#5ee7df,#b490ca", cap = "예시 5"),
                Tile("p6", "s", g = "#ffb86b,#f857a6", cap = "예시 6")
            )
            links = arrayListOf(
                Link("l1", "Instagram", "https://www.instagram.com/rescene_official/"),
                Link("l2", "YouTube", "https://www.youtube.com/channel/UCtKtCiaWRz-d3EZn2xd1mdA"),
                Link("l3", "X", "https://x.com/RESCENEofficial"),
                Link("l4", "TikTok", "https://www.tiktok.com/@rescene_official"),
                Link("l5", "멜론 아티스트 채널", "https://www.melon.com/artist/timeline.htm?artistId=3709231")
            )
            memo = "입덕 계기: LOVE ATTACK 무대 영상.\n최애 수록곡은 아직 고르는 중."
        }
    }
}

/** 편집 상태는 앱 내부 저장소의 state.json 에, 사진은 img 폴더에 둔다. */
class Store(ctx: Context) {
    private val file = File(ctx.filesDir, "state.json")
    val imgDir = File(ctx.filesDir, "img").apply { mkdirs() }

    fun imgFile(ref: String) = File(imgDir, ref.removePrefix("file:") + ".jpg")

    fun load(): State = try {
        val o = JSONObject(file.readText())
        State().apply {
            val s = o.getJSONArray("sections")
            for (i in 0 until s.length()) s.getJSONObject(i).let { sections.add(Section(it.getString("id"), it.getBoolean("on"))) }
            hero = o.optString("hero").ifEmpty { null }
            fav = o.optString("fav").ifEmpty { null }
            o.optJSONObject("covers")?.let { c -> c.keys().forEach { k -> covers[k] = c.getString(k) } }
            videos = tiles(o.getJSONArray("videos"))
            photos = tiles(o.getJSONArray("photos"))
            val l = o.getJSONArray("links")
            for (i in 0 until l.length()) l.getJSONObject(i).let { links.add(Link(it.getString("id"), it.getString("label"), it.getString("url"))) }
            memo = o.optString("memo")
            charColor = o.optString("charColor").ifEmpty { charColor }
            charEar = o.optString("charEar").ifEmpty { charEar }
            charDeco = o.optString("charDeco").ifEmpty { charDeco }
        }
    } catch (e: Exception) {
        State.default()
    }

    private fun tiles(a: JSONArray) = ArrayList<Tile>().apply {
        for (i in 0 until a.length()) a.getJSONObject(i).let {
            add(Tile(it.getString("id"), it.getString("size"), it.optString("yt").ifEmpty { null }, it.optString("src").ifEmpty { null }, it.optString("g").ifEmpty { null }, it.optString("cap")))
        }
    }

    fun save(s: State) {
        val o = JSONObject()
        o.put("sections", JSONArray().apply { s.sections.forEach { put(JSONObject().put("id", it.id).put("on", it.on)) } })
        o.put("hero", s.hero ?: "")
        o.put("fav", s.fav ?: "")
        o.put("covers", JSONObject().apply { s.covers.forEach { (k, v) -> put(k, v) } })
        fun arr(l: List<Tile>) = JSONArray().apply {
            l.forEach { put(JSONObject().put("id", it.id).put("size", it.size).put("yt", it.yt ?: "").put("src", it.src ?: "").put("g", it.g ?: "").put("cap", it.cap)) }
        }
        o.put("videos", arr(s.videos))
        o.put("photos", arr(s.photos))
        o.put("links", JSONArray().apply { s.links.forEach { put(JSONObject().put("id", it.id).put("label", it.label).put("url", it.url)) } })
        o.put("memo", s.memo)
        o.put("charColor", s.charColor).put("charEar", s.charEar).put("charDeco", s.charDeco)
        file.writeText(o.toString())
        // 더는 쓰이지 않는 사진 파일을 치운다
        val used = s.refs().map { imgFile(it).name }.toSet()
        imgDir.listFiles()?.forEach { if (it.name !in used) it.delete() }
    }

    fun reset() {
        file.delete()
    }
}
