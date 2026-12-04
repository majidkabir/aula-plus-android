package com.majidkabir.aulaplus.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.majidkabir.aulaplus.AulaApp
import com.majidkabir.aulaplus.core.AppJson
import com.majidkabir.aulaplus.core.AulaDate
import com.majidkabir.aulaplus.core.Html
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import java.io.File
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

/** Something a parent has to do, found in a message or post: bring something, reply, sign up, pay … */
@Serializable
data class ParentTask(
    val id: String,
    val title: String,
    /** ISO date (yyyy-MM-dd) or null. */
    val due: String? = null,
    /** "t<threadId>" or "p<postId>". */
    val source: String,
    val sourceTitle: String,
    val sourceMs: Long? = null,
    /** Found by Gemini Nano on the phone (else by keywords). */
    val byAI: Boolean = false,
) {
    val dueDate: LocalDate? get() = due?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
    val threadId: String? get() = source.takeIf { it.startsWith("t") }?.drop(1)
    val postId: Int? get() = source.takeIf { it.startsWith("p") }?.drop(1)?.toIntOrNull()
}

/**
 * Reads messages and posts on the phone and lists what the parent must do.
 * Nothing leaves the phone: Danish keyword rules. (Gemini Nano needs Kotlin 2.3; it can come with that upgrade.)
 */
object ParentTaskFinder {
    @Serializable
    private data class Store(
        val tasks: List<ParentTask> = emptyList(),
        val read: Map<String, Long> = emptyMap(),
        val done: Set<String> = emptySet(),
        /** Bumped when the reading rules change: old tasks go and everything is read again. */
        val version: Int = 1,
    )
    private const val VERSION = 2

    private val file get() = File(AulaApp.context.filesDir, "parent-tasks.json")
    private var store by mutableStateOf(load())
    var progress by mutableStateOf<Pair<Int, Int>?>(null)
        private set
    var usesAI by mutableStateOf(false)
        private set
    private var running: Job? = null

    var isEnabled: Boolean
        get() = switchedOn
        set(v) { switchedOn = v; if (AulaApp.isReady) AulaApp.prefs.edit().putBoolean("parentTasksOff", !v).apply() }
    private var switchedOn by mutableStateOf(!AulaApp.isReady || !AulaApp.prefs.getBoolean("parentTasksOff", false))

    val tasks get() = store.tasks
    val done get() = store.done

    private fun load(): Store = if (!AulaApp.isReady) Store() else
        runCatching { AppJson.decodeFromString(Store.serializer(), file.readText()) }.getOrDefault(Store(version = VERSION))
            .let { if (it.version == VERSION) it else Store(tasks = it.tasks.filter { t -> t.id in it.done }, done = it.done, version = VERSION) }

    private fun save() {
        if (AulaApp.isReady) runCatching { file.writeText(AppJson.encodeToString(Store.serializer(), store)) }
    }

    /** Open tasks, soonest first (undated ones by when they were sent). */
    val open: List<ParentTask>
        get() {
            val yesterday = LocalDate.now(AulaDate.copenhagen).minusDays(1)
            val fortnight = System.currentTimeMillis() - 14 * 86_400_000L
            return store.tasks.filter { t ->
                t.id !in store.done && (t.dueDate?.let { it >= yesterday } ?: ((t.sourceMs ?: Long.MAX_VALUE) >= fortnight))
            }.sortedWith(compareBy<ParentTask> { it.dueDate == null }.thenBy { it.dueDate }.thenByDescending { it.sourceMs ?: 0L })
        }

    val finished get() = store.tasks.filter { it.id in store.done }

    fun forSource(key: String) = store.tasks.filter { it.source == key }

    fun toggle(t: ParentTask) {
        store = store.copy(done = if (t.id in store.done) store.done - t.id else store.done + t.id)
        save()
    }

    fun eraseAll() { store = Store(); save() }

    /** FNV-1a, the same on every launch. */
    fun stableHash(s: String): Long {
        var h = -0x340d631b7bdddcdbL
        for (b in s.toByteArray()) { h = (h xor (b.toLong() and 0xff)) * 0x100000001b3L }
        return h
    }

    /** Reads messages and posts from the last three weeks that changed since last time. */
    fun update(threads: List<ThreadSummary>, posts: List<Post>, myName: String) {
        if (!isEnabled || running?.isActive == true || !AulaApp.isReady) return
        val since = System.currentTimeMillis() - 21 * 86_400_000L
        data class Item(val key: String, val title: String, val text: String, val ms: Long?)
        val todo = (threads.filter { (it.dateMs ?: 0) >= since && (myName.isBlank() || !it.sender.equals(myName, true)) }
            .map { Item("t${it.id}", it.subject, it.subject + "\n" + it.preview, it.dateMs) } +
            posts.filter { (it.dateMs ?: 0) >= since }.map { Item("p${it.id}", it.title, it.title + "\n" + Html.plain(it.html), it.dateMs) })
            .filter { store.read[it.key] != stableHash(it.text) }
        if (todo.isEmpty()) return
        running = AppScope.launch {
            try {
                todo.forEachIndexed { i, item ->
                    progress = i to todo.size
                    val sent = item.ms?.let { Instant.ofEpochMilli(it).atZone(AulaDate.copenhagen).toLocalDate() } ?: LocalDate.now()
                    val found = KeywordReader.read(item.text, sent)
                    val made = found.take(3).map { f ->
                        ParentTask("${item.key}-${stableHash(f.title.lowercase())}", f.title, f.due?.toString(), item.key, item.title, item.ms, f.byAI)
                    }
                    store = store.copy(tasks = store.tasks.filterNot { it.source == item.key } + made,
                        read = store.read + (item.key to stableHash(item.text)))
                }
                val old = LocalDate.now().minusDays(60)
                val kept = store.tasks.filterNot { t ->
                    (t.dueDate ?: t.sourceMs?.let { Instant.ofEpochMilli(it).atZone(AulaDate.copenhagen).toLocalDate() } ?: LocalDate.now()) < old
                }
                store = store.copy(tasks = kept, done = store.done intersect kept.map { it.id }.toSet())
                save()
            } finally {
                progress = null
            }
        }
    }
}

data class FoundTask(val title: String, val due: LocalDate?, val byAI: Boolean)

/** Danish rules: sentences that ask the parents to do something, with the day they mention.
 *  Precision first: news, staff plans and what the children did are never tasks. Same rules as iOS. */
object KeywordReader {
    /** Sentence starts with an instruction: "Husk …", "Medbring …", "Tilmeld …". */
    private val imperativeStart =
        Regex("""^(så )?(husk|medbring|tag|tilmeld|afmeld|svar|giv|meld|betal|underskriv|udfyld|aflever|send|kryds|pak|book|vælg)\b""")
    /** A request anywhere in the sentence. */
    private val requests = listOf(
        """\b(i|du|forældre|alle forældre|jeres barn|jeres børn|børnene|dit barn)\s+(skal|bedes|må meget gerne|må gerne|bør|skal huske|kan med fordel)\s+(huske|medbringe|have|tilmelde|afmelde|svare|give|melde|betale|underskrive|udfylde|aflevere|sende|hente|pakke|tage)""",
        """\b(skal|skal gerne|må gerne) have\b.{0,60}\bmed\b""",
        """\b(i|du) (medbringer|tilmelder|husker|svarer|betaler|udfylder|underskriver|afleverer|giver besked|melder)\b""",
        """\bbedes\b""", """\bvenligst\b""",
        """\bvi (beder|vil bede|vil gerne bede) (jer|dig)\b""",
        """\b(husk|medbring|tilmeld dig|tilmeld jer|underskriv|udfyld)\b""",
        """\b(meld|giv) (os |jeres barn )?(til|fra|tilbage|besked)\b""",
        """\b(tilmelding|svar|betaling|aflevering)\b.{0,30}\bsenest\b""",
        """\bsenest\b.{0,30}\b(i dag|i morgen|mandag|tirsdag|onsdag|torsdag|fredag|\d{1,2}[./-]\d{1,2}|\d{1,2}\.?\s+(jan|feb|mar|apr|maj|jun|jul|aug|sep|okt|nov|dec))""",
        """\b(vi|institutionen|børnehaven|vuggestuen|sfo'?en|klubben|skolen) (holder|har) lukket\b""",
    ).map { Regex(it) }
    /** Things that look like a request but are not one. */
    private val notRequests = listOf(
        """^(vi|børnene|de|han|hun|jeres børn|alle børn)\s+(har|havde|var|fik|lavede|legede|så|hørte)\b""",
        """\btak (for|til)\b""", """\bhvis i har spørgsmål\b""", """\bkan i huske\b""",
    ).map { Regex(it) }
    private val strong = Regex("""\b(husk|medbring|tilmeld|afmeld|senest|bedes|underskriv|udfyld)""")

    fun isRequest(sentence: String): Boolean {
        val lower = sentence.trim().lowercase()
        if (lower.length < 8 || lower.endsWith("?")) return false
        if (!strong.containsMatchIn(lower) && notRequests.any { it.containsMatchIn(lower) }) return false
        if (imperativeStart.containsMatchIn(lower)) return true
        if (requests.none { it.containsMatchIn(lower) }) return false
        // "Lukket" is only a task with a day.
        if ("lukket" in lower && "husk" !in lower && date(lower, LocalDate.now()) == null) return false
        return true
    }

    /** Splits on sentence ends, but not "kl. 8", "20. nov" or "d. 3/12". */
    fun sentences(text: String): List<String> {
        val marked = text.replace("\r", "\n")
            .replace(Regex("""(?<=[!?])\s+"""), "\u001E")
            .replace(Regex("""(?<=[\p{L})])\.(?<!\b(kl|d|ca|bl|fx|evt|inkl|nr|tlf|pga|mht|osv)\.)\s+(?=[\p{Lu}0-9"“])"""), ".\u001E")
        return marked.split('\u001E', '\n', '•').map { it.trim() }.filter { it.isNotEmpty() }
    }

    fun read(text: String, sent: LocalDate): List<FoundTask> {
        val out = mutableListOf<FoundTask>()
        val seen = mutableSetOf<String>()
        for (sentence in sentences(text)) {
            if (!isRequest(sentence)) continue
            val title = cleanTitle(sentence)
            if (!seen.add(title.lowercase())) continue
            out += FoundTask(title, date(sentence.lowercase(), sent), false)
            if (out.size >= 3) break
        }
        return out
    }

    private fun cleanTitle(s: String): String {
        var t = s.trim(' ', '.', '!')
        for (p in listOf("vi vil gerne minde jer om at ", "vi minder om at ", "så husk at ", "husk lige at ", "husk at ", "så husk ", "husk ")) {
            if (t.lowercase().startsWith(p)) { t = t.drop(p.length); break }
        }
        t = t.replaceFirstChar { it.uppercase() }
        if (t.length > 90) t = t.take(90).substringBeforeLast(' ') + "…"
        return t
    }

    private val weekdays = mapOf("mandag" to DayOfWeek.MONDAY, "tirsdag" to DayOfWeek.TUESDAY, "onsdag" to DayOfWeek.WEDNESDAY,
        "torsdag" to DayOfWeek.THURSDAY, "fredag" to DayOfWeek.FRIDAY, "lørdag" to DayOfWeek.SATURDAY, "søndag" to DayOfWeek.SUNDAY)
    private val months = listOf("jan", "feb", "mar", "apr", "maj", "jun", "jul", "aug", "sep", "okt", "nov", "dec")

    fun date(lower: String, sent: LocalDate): LocalDate? {
        if ("i overmorgen" in lower) return sent.plusDays(2)
        if ("i morgen" in lower) return sent.plusDays(1)
        if ("i dag" in lower) return sent
        val noTimes = lower.replace(Regex("""\b(kl\.?|klokken)\s*\d{1,2}([.:]\d{2})?"""), " ")
        Regex("""\b(\d{1,2})[./-](\d{1,2})(?:[./-](\d{2,4}))?\b""").find(noTimes)?.let { m ->
            val d = m.groupValues[1].toInt(); val mo = m.groupValues[2].toInt()
            if (d in 1..31 && mo in 1..12) return make(d, mo, m.groupValues[3].toIntOrNull(), sent)
        }
        Regex("""\b(\d{1,2})\.?\s+(jan|feb|mar|apr|maj|jun|jul|aug|sep|okt|nov|dec)[a-zæøå]*""").find(lower)?.let { m ->
            return make(m.groupValues[1].toInt(), months.indexOf(m.groupValues[2]) + 1, null, sent)
        }
        for ((name, wd) in weekdays) if (Regex("""\b$name""").containsMatchIn(lower)) return sent.with(TemporalAdjusters.next(wd))
        return null
    }

    private fun make(day: Int, month: Int, year: Int?, sent: LocalDate): LocalDate? {
        val y = year?.let { if (it < 100) 2000 + it else it } ?: sent.year
        var d = runCatching { LocalDate.of(y, month, day) }.getOrNull() ?: return null
        if (year == null && d < sent.minusDays(60)) d = d.plusYears(1)
        return d
    }
}
