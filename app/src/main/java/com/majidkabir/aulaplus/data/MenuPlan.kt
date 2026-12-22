package com.majidkabir.aulaplus.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.majidkabir.aulaplus.AulaApp
import com.majidkabir.aulaplus.core.AppJson
import com.majidkabir.aulaplus.core.AulaDate
import com.majidkabir.aulaplus.core.Html
import com.majidkabir.aulaplus.ui.components.TranslateTarget
import com.majidkabir.aulaplus.ui.components.Translator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.intOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.IsoFields
import java.time.temporal.TemporalAdjusters
import kotlin.math.abs

/** One day of the institution's food menu ("Madplan"). [weekday]: 1 = Monday … 5 = Friday. */
@Serializable
data class DayMenu(val weekday: Int, val lunch: String, val lunchExtra: String? = null, val afternoon: String? = null)

/** A week's menu, read from a PDF attached to a post. */
@Serializable
data class WeekMenu(
    val year: Int,
    val week: Int,
    val days: List<DayMenu>,
    val postId: Int,
    val postTitle: String,
    val fileName: String,
    val fileUrl: String? = null,
) {
    val id: String get() = "$year-$week"

    fun date(weekday: Int): LocalDate =
        LocalDate.of(year, 1, 4).with(IsoFields.WEEK_OF_WEEK_BASED_YEAR, week.toLong())
            .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).plusDays((weekday - 1).toLong())

    val attachment: Attachment get() = Attachment(fileName, fileUrl)
}

/** Reads "Menu uge 51" and Monday–Friday with "Frokost:" and "Eftermiddag:" (same rules as iOS). */
object MenuParser {
    private val weekdays = listOf("mandag", "tirsdag", "onsdag", "torsdag", "fredag")

    data class Parsed(val week: Int?, val days: List<DayMenu>)

    fun parse(raw: String): Parsed? {
        // PDF text can carry the dash in "Dish - more" as a soft hyphen (invisible); make every dash a plain one.
        val text = raw.replace(Regex("[\u00AD\u2010-\u2015\u2212]"), "-")
        val lines = text.replace("\r", "\n").split("\n").map { it.trim() }.filter { it.length > 2 }
        val lower = text.lowercase()
        val week = Regex("""(?:menu|madplan|mad)[^\n\d]{0,12}uge\s*(\d{1,2})""").find(lower)?.groupValues?.get(1)?.toIntOrNull()
            ?: Regex("""\buge\s*(\d{1,2})\b""").find(lower)?.groupValues?.get(1)?.toIntOrNull()
        val days = sortedMapOf<Int, MutableList<String>>()
        var current: Int? = null
        for (line in lines) {
            val letters = line.lowercase().filter { it.isLetter() }
            val i = weekdays.indexOfFirst { letters.startsWith(it) && letters.length <= it.length + 2 }
            if (line.length <= 24 && i >= 0) { current = i + 1; days[i + 1] = mutableListOf(); continue }
            current?.let { days.getOrPut(it) { mutableListOf() }.add(line) }
        }
        val parsed = days.mapNotNull { (wd, ls) ->
            val body = ls.joinToString(" ").replace(Regex("""\s+"""), " ")
            if (body.isBlank()) return@mapNotNull null
            var lunchPart = body
            var afternoon: String? = null
            Regex("""(?i)eftermiddag\s*:""").find(body)?.let { lunchPart = body.substring(0, it.range.first); afternoon = clean(body.substring(it.range.last + 1)) }
            Regex("""(?i)frokost\s*:""").find(lunchPart)?.let { lunchPart = lunchPart.substring(it.range.last + 1) }
            val (main, extra) = split(clean(lunchPart))
            if (main.isEmpty()) null else DayMenu(wd, main, extra, afternoon?.takeIf { it.isNotBlank() })
        }
        val looksLikeMenu = "frokost" in lower || "menu" in lower || "madplan" in lower
        if (parsed.size < 3 || !looksLikeMenu) return null
        return Parsed(week, parsed)
    }

    /** "Dish. More words" or "Dish - more words" → ("Dish", "More words"). */
    fun split(s: String): Pair<String, String?> {
        val cut = listOf(Regex("""\.\s+"""), Regex("""\s+-\s*"""), Regex("""\s+\((?=[^)]{25,})""")).mapNotNull { it.find(s) }.minByOrNull { it.range.first }
            ?: return clean(s) to null
        val main = clean(s.substring(0, cut.range.first))
        var rest = s.substring(cut.range.first).trim(' ', '.', '-', '(')
        if (rest.endsWith(")") && "(" !in rest) rest = rest.dropLast(1)
        rest = clean(rest)
        return main to rest.takeIf { it.isNotEmpty() }?.replaceFirstChar { it.uppercase() }
    }

    fun clean(s: String): String =
        s.trim().replace(Regex("""\b(\p{L}+) \1\b"""), "$1").trimEnd('.', ',', ' ')

    /** The year of week [week] closest to [near] (a menu sent in late December can be for week 1). */
    fun year(week: Int, near: LocalDate): Int {
        val y = near.get(IsoFields.WEEK_BASED_YEAR)
        return listOf(y - 1, y, y + 1).minBy { yy ->
            abs(WeekMenu(yy, week, emptyList(), 0, "", "").date(1).toEpochDay() - near.toEpochDay())
        }
    }
}

/** Finds food menus in recent posts' PDFs and keeps them on the phone. */
object MenuStore {
    @Serializable
    private data class Saved(val menus: List<WeekMenu> = emptyList(), val checked: List<String> = emptyList())

    var menus by mutableStateOf<List<WeekMenu>>(emptyList())
        private set
    private var checked = mutableSetOf<String>()
    private var busy = false
    private var loaded = false

    private val file: File get() = File(AulaApp.context.filesDir, if (Demo.isOn) "menus-demo.json" else "menus.json")

    fun load() {
        loaded = true
        if (Demo.isOn) { menus = Demo.menus(); checked = mutableSetOf(); return }
        val s = runCatching { AppJson.decodeFromString(Saved.serializer(), file.readText()) }.getOrNull()
        menus = s?.menus.orEmpty().sortedWith(compareBy({ it.year }, { it.week }))
        checked = s?.checked.orEmpty().toMutableSet()
    }

    private fun ensureLoaded() { if (!loaded && AulaApp.isReady) load() }

    private fun save() {
        if (Demo.isOn) return
        runCatching { file.writeText(AppJson.encodeToString(Saved.serializer(), Saved(menus, checked.toList()))) }
    }

    fun didLogOut() {
        if (!Demo.isOn) runCatching { file.delete() }
        menus = emptyList(); checked = mutableSetOf(); loaded = false
    }

    /** Reads the PDFs of posts from the last 6 weeks that haven't been read before. */
    suspend fun refresh(posts: List<Post>) {
        ensureLoaded()
        if (Demo.isOn || busy) return
        busy = true
        try {
            val since = System.currentTimeMillis() - 42L * 86_400_000
            for (post in posts.filter { (it.dateMs ?: 0) > since }) {
                for (a in post.attachments) {
                    if (a.media != null || a.isLink || !a.name.lowercase().endsWith(".pdf")) continue
                    val key = "${post.id}:${a.name}"
                    val url = a.url ?: continue
                    if (key in checked) continue
                    val local = runCatching { AulaApi.download(url, a.name) }.getOrNull() ?: continue
                    val text = pdfText(local)
                    local.delete()
                    checked += key
                    MenuParser.parse(text)?.let { p ->
                        val sent = post.dateMs?.let { java.time.Instant.ofEpochMilli(it).atZone(AulaDate.copenhagen).toLocalDate() } ?: AulaDate.today()
                        val w = p.week ?: sent.plusDays(4).get(IsoFields.WEEK_OF_WEEK_BASED_YEAR)
                        val menu = WeekMenu(MenuParser.year(w, sent), w, p.days, post.id, post.title, a.name, url)
                        menus = (menus.filterNot { it.id == menu.id } + menu).sortedWith(compareBy({ it.year }, { it.week }))
                    }
                    save()
                }
            }
        } finally { busy = false }
    }

    private suspend fun pdfText(f: File): String = withContext(Dispatchers.IO) {
        runCatching {
            com.tom_roush.pdfbox.android.PDFBoxResourceLoader.init(AulaApp.context)
            com.tom_roush.pdfbox.pdmodel.PDDocument.load(f).use { doc ->
                com.tom_roush.pdfbox.text.PDFTextStripper().apply { sortByPosition = true }.getText(doc)
            }
        }.getOrDefault("")
    }

    private fun thisWeek(): Pair<Int, Int> = AulaDate.today().let { it.get(IsoFields.WEEK_BASED_YEAR) to it.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR) }

    /** This week's menu; else the next one; else the latest. */
    val current: WeekMenu?
        get() {
            ensureLoaded()
            val (y, w) = thisWeek()
            return menus.firstOrNull { it.year == y && it.week == w }
                ?: menus.firstOrNull { it.year > y || (it.year == y && it.week > w) }
                ?: menus.lastOrNull()
        }

    /** Today's lunch, when today is in a menu. */
    val today: Pair<WeekMenu, DayMenu>?
        get() {
            ensureLoaded()
            val t = AulaDate.today()
            for (m in menus) for (d in m.days) if (m.date(d.weekday) == t) return m to d
            return null
        }

    fun forPost(id: Int): WeekMenu? { ensureLoaded(); return menus.lastOrNull { it.postId == id } }
}

/** An example photo of a dish from Wikimedia Commons (free to reuse with credit). */
@Serializable
data class FoodPhoto(val url: String, val credit: String)

object FoodPhotos {
    const val USER_AGENT = "AulaPlus/1.0 (https://github.com/majidkabir/aula-plus-android)"
    private val http = OkHttpClient()
    private val cache = mutableMapOf<String, FoodPhoto?>()
    private val serializer = MapSerializer(String.serializer(), FoodPhoto.serializer())

    init {
        if (AulaApp.isReady) runCatching {
            AppJson.decodeFromString(serializer, AulaApp.prefs.getString("foodPhotos", "{}") ?: "{}").forEach { (k, v) -> cache[k] = v }
        }
    }

    /** Dishes whose photo the user said is wrong ("Forkert billede"). */
    private val hidden: MutableSet<String> by lazy {
        (if (AulaApp.isReady) AulaApp.prefs.getStringSet("foodPhotosHidden", emptySet()).orEmpty() else emptySet()).toMutableSet()
    }

    fun hide(dish: String) {
        hidden += dish.lowercase()
        if (AulaApp.isReady) AulaApp.prefs.edit().putStringSet("foodPhotosHidden", hidden.toSet()).apply()
    }

    suspend fun photo(dish: String): FoodPhoto? {
        val key = dish.lowercase()
        if (key in hidden) return null
        if (cache.containsKey(key)) return cache[key]
        val english = runCatching { Translator.translate(dish, TranslateTarget.EN) }.getOrDefault("")
        // The words a photo must name; the Danish ones when the translation isn't there (no photo rather than a wrong one).
        val dishWords = words(english.ifBlank { dish }).filter { it.length >= 3 && it !in stop && it !in skip }
        val p = queries(english, dish).firstNotNullOfOrNull { search(it, dishWords) }
        cache[key] = p
        if (p != null && AulaApp.isReady) {
            AulaApp.prefs.edit().putString("foodPhotos",
                AppJson.encodeToString(serializer, cache.filterValues { it != null }.mapValues { it.value!! })).apply()
        }
        return p
    }

    private val stop = setOf("and", "a", "an", "the", "of", "in", "on", "side", "with", "og", "i", "med", "til", "på", "af", "siden", "hertil")
    private val skip = setOf("sauce", "short", "small", "baked", "fried", "mixed", "fresh", "served", "homemade", "oven", "roasted", "boiled")

    private fun words(s: String) = s.lowercase().split(Regex("""[^\p{L}]+""")).filter { it.length > 1 }
    private fun stem(w: String) = if (w.length >= 6) w.dropLast(2) else w

    /** From the most telling to the widest (same as iOS): "spaghetti pumpkin", "spaghetti", …;
     *  "chicken curry" for "chicken and celery in coconut curry with rice"; a bracketed plain name first. */
    fun queries(english: String, danish: String): List<String> {
        val out = mutableListOf<String>()
        Regex("""\(([^)]*)\)""").find(english)?.let { m -> words(m.groupValues[1]).filterNot { it in stop }.takeIf { it.isNotEmpty() }?.let { out += it.joinToString(" ") } }
        val e = words(english.replace(Regex("""\([^)]*\)"""), " "))
        val w = e.indexOf("with")
        val before = if (w > 0) e.subList(0, w) else if (w == 0) emptyList() else e
        val after = if (w >= 0) e.subList(w + 1, e.size).filterNot { it in stop || it in skip } else emptyList()
        val core = before.filterNot { it in stop || it in skip }
        core.firstOrNull()?.let { head ->
            val tail = core.last()
            val withSide = after.firstOrNull()?.let { "$head $it" }
            val headTail = if (head != tail) "$head $tail" else null
            val coreQ = core.take(4).joinToString(" ")
            out += (if (core.size >= 3) listOf(coreQ, headTail, withSide, head) else listOf(withSide, coreQ, headTail, head)).filterNotNull()
        }
        val d = words(danish)
        val m = d.indexOf("med")
        if (m > 0) out += d.subList(0, m).joinToString(" ") else if (d.isNotEmpty()) out += d.filterNot { it in stop }.take(3).joinToString(" ")
        return out.filter { it.isNotBlank() }.distinct()
    }

    /** The file name has the query's first food word, the dish itself ("chili con beans" must not take "Coffee_beans.jpg"). */
    fun relevant(title: String, q: String): Boolean {
        val head = words(q).firstOrNull { it.length >= 4 && it !in skip && it !in stop } ?: return false
        return title.lowercase().contains(stem(head))   // "spaghettier" ~ "spaghetti"
    }

    /** JPEG photos in Commons' food categories first, then any photo; the one naming most of the dish wins. */
    private suspend fun search(q: String, dishWords: List<String>): FoodPhoto? = withContext(Dispatchers.IO) {
        for (scope in listOf(" deepcategory:Food filemime:image/jpeg", " filemime:image/jpeg")) {
            val found = runCatching {
                val url = "https://commons.wikimedia.org/w/api.php".toHttpUrl().newBuilder()
                    .addQueryParameter("action", "query").addQueryParameter("format", "json")
                    .addQueryParameter("generator", "search").addQueryParameter("gsrnamespace", "6")
                    .addQueryParameter("gsrlimit", "8").addQueryParameter("gsrsearch", q + scope)
                    .addQueryParameter("prop", "imageinfo").addQueryParameter("iiprop", "url|extmetadata")
                    .addQueryParameter("iiurlwidth", "800").build()
                val body = http.newCall(Request.Builder().url(url).header("User-Agent", USER_AGENT).build()).execute()
                    .use { it.body?.string() } ?: return@runCatching null
                val pages = Json.parseToJsonElement(body).jsonObject["query"]?.jsonObject?.get("pages")?.jsonObject ?: return@runCatching null
                fun title(p: kotlinx.serialization.json.JsonObject) = p["title"]?.jsonPrimitive?.content.orEmpty()
                fun index(p: kotlinx.serialization.json.JsonObject) = p["index"]?.jsonPrimitive?.intOrNull ?: 0
                fun score(p: kotlinx.serialization.json.JsonObject) = dishWords.count { title(p).lowercase().contains(stem(it)) }
                // Only a photo of the same food: the file name must have the dish and, for a dish of several
                // words, at least two of them. No photo is better than a wrong one.
                val needed = minOf(2, maxOf(1, dishWords.size))
                val page = pages.values.map { it.jsonObject }.filter { relevant(title(it), q) && score(it) >= needed }
                    .sortedWith(compareByDescending<kotlinx.serialization.json.JsonObject> { score(it) }.thenBy { index(it) })
                    .firstOrNull() ?: return@runCatching null
                val info = page["imageinfo"]?.jsonArray?.firstOrNull()?.jsonObject ?: return@runCatching null
                val thumb = info["thumburl"]?.jsonPrimitive?.content ?: return@runCatching null
                val meta = info["extmetadata"]?.jsonObject
                fun meta(k: String) = meta?.get(k)?.jsonObject?.get("value")?.jsonPrimitive?.content.orEmpty()
                val artist = Html.plain(meta("Artist")).substringBefore(" from ").trim().take(40)
                FoodPhoto(thumb, listOf(artist, meta("LicenseShortName"), "Wikimedia Commons").filter { it.isNotBlank() }.joinToString(" · "))
            }.getOrNull()
            if (found != null) return@withContext found
        }
        null
    }
}
