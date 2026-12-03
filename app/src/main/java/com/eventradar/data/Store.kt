package com.eventradar.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

data class T212Settings(val apiKey: String, val apiSecret: String, val practice: Boolean) {
    val configured get() = apiKey.isNotBlank()
}

/** Local persistence: plain prefs for app data, encrypted prefs for the API key. */
class Store(context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("radar", Context.MODE_PRIVATE)

    private val secure: SharedPreferences = EncryptedSharedPreferences.create(
        context,
        "radar_secure",
        MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
    )

    // --- Trading 212 credentials (encrypted) ---
    var t212: T212Settings
        get() = T212Settings(
            secure.getString("t212_key", "") ?: "",
            secure.getString("t212_secret", "") ?: "",
            secure.getBoolean("t212_practice", false),
        )
        set(value) {
            secure.edit()
                .putString("t212_key", value.apiKey.trim())
                .putString("t212_secret", value.apiSecret.trim())
                .putBoolean("t212_practice", value.practice)
                .apply()
        }

    // --- Claude API key (encrypted) ---
    var claudeKey: String
        get() = secure.getString("claude_key", "") ?: ""
        set(value) = secure.edit().putString("claude_key", value.trim()).apply()

    // --- AI predictions (kept forever; they are the track record) ---
    var predictions: List<Prediction>
        get() = runCatching {
            val arr = JSONArray(prefs.getString("predictions", "[]"))
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                val h = o.getJSONArray("headlines")
                Prediction(
                    symbol = o.getString("symbol"),
                    name = o.getString("name"),
                    reportDate = LocalDate.parse(o.getString("reportDate")),
                    timing = Timing.valueOf(o.getString("timing")),
                    reactionDay = LocalDate.parse(o.getString("reactionDay")),
                    up = o.getBoolean("up"),
                    confidence = o.getInt("confidence"),
                    reasoning = o.getString("reasoning"),
                    headlines = (0 until h.length()).map { h.getString(it) },
                    createdAtMillis = o.getLong("createdAt"),
                    actualPct = if (o.has("actualPct")) o.getDouble("actualPct") else null,
                    early = o.optBoolean("early"),
                    runUpPct = if (o.has("runUp")) o.getDouble("runUp") else null,
                    background = o.optBoolean("bg"),
                    priceAtGuess = if (o.has("pg")) o.getDouble("pg") else null,
                    sinceGuessPct = if (o.has("sg")) o.getDouble("sg") else null,
                    beforeReportPct = if (o.has("bp")) o.getDouble("bp") else null,
                )
            }.distinctBy { it.key } // older versions could save the same guess twice
        }.getOrDefault(emptyList())
        set(value) {
            val arr = JSONArray()
            value.distinctBy { it.key }.forEach { p ->
                val o = JSONObject()
                    .put("symbol", p.symbol).put("name", p.name)
                    .put("reportDate", p.reportDate.toString()).put("timing", p.timing.name)
                    .put("reactionDay", p.reactionDay.toString()).put("up", p.up)
                    .put("confidence", p.confidence).put("reasoning", p.reasoning)
                    .put("headlines", JSONArray(p.headlines)).put("createdAt", p.createdAtMillis)
                p.actualPct?.let { o.put("actualPct", it) }
                p.runUpPct?.let { o.put("runUp", it) }
                if (p.early) o.put("early", true)
                if (p.background) o.put("bg", true)
                p.priceAtGuess?.let { o.put("pg", it) }
                p.sinceGuessPct?.let { o.put("sg", it) }
                p.beforeReportPct?.let { o.put("bp", it) }
                arr.put(o)
            }
            prefs.edit().putString("predictions", arr.toString()).apply()
        }

    // --- Claude usage per month (newest first) ---
    var usage: List<MonthUsage>
        get() = runCatching {
            val arr = JSONArray(prefs.getString("usage", "[]"))
            (0 until arr.length()).map {
                val o = arr.getJSONObject(it)
                MonthUsage(
                    java.time.YearMonth.parse(o.getString("m")), o.getInt("c"), o.getInt("bg"),
                    o.getLong("in"), o.getLong("out"),
                )
            }
        }.getOrDefault(emptyList())
        set(value) {
            val arr = JSONArray()
            value.forEach {
                arr.put(
                    JSONObject().put("m", it.month.toString()).put("c", it.calls).put("bg", it.backgroundCalls)
                        .put("in", it.inputTokens).put("out", it.outputTokens)
                )
            }
            prefs.edit().putString("usage", arr.toString()).apply()
        }

    @Synchronized
    fun recordUsage(background: Boolean, inputTokens: Long, outputTokens: Long) {
        usage = Usage.add(usage, java.time.YearMonth.now(), background, inputTokens, outputTokens)
    }

    // --- Big moves of your stocks (newest first) ---
    var bigMoves: List<BigMove>
        get() = runCatching {
            val arr = JSONArray(prefs.getString("big_moves_v2", "[]"))
            (0 until arr.length()).map {
                val o = arr.getJSONObject(it)
                val h = o.optJSONArray("h") ?: JSONArray()
                fun d(k: String) = if (o.has(k)) o.getDouble(k) else null
                BigMove(
                    symbol = o.getString("s"), name = o.getString("n"), date = LocalDate.parse(o.getString("d")),
                    movePct = o.getDouble("m"), price = o.getDouble("p"),
                    reason = o.optString("r").ifBlank { null },
                    category = o.optString("c").ifBlank { null }?.let { MoveCategory.parse(it) },
                    headlines = (0 until h.length()).map { h.getString(it) },
                    marketPct = d("mk"), after1 = d("a1"), after5 = d("a5"), after20 = d("a20"),
                    strength = o.optString("st").ifBlank { null }?.let { ReasonStrength.parse(it) },
                    theme = o.optString("th").ifBlank { null },
                )
            }
        }.getOrDefault(emptyList())
        set(value) {
            val arr = JSONArray()
            value.forEach { m ->
                val o = JSONObject().put("s", m.symbol).put("n", m.name).put("d", m.date.toString())
                    .put("m", m.movePct).put("p", m.price).put("r", m.reason ?: "").put("c", m.category?.name ?: "")
                    .put("h", JSONArray(m.headlines))
                    .put("st", m.strength?.name ?: "").put("th", m.theme ?: "")
                m.marketPct?.let { o.put("mk", it) }
                m.after1?.let { o.put("a1", it) }
                m.after5?.let { o.put("a5", it) }
                m.after20?.let { o.put("a20", it) }
                arr.put(o)
            }
            prefs.edit().putString("big_moves_v2", arr.toString()).remove("big_moves").apply()
        }

    // --- Themes: several of your stocks moving on one cause ---
    var moveThemes: List<MoveTheme>
        get() = runCatching {
            val arr = JSONArray(prefs.getString("move_themes", "[]"))
            (0 until arr.length()).map {
                val o = arr.getJSONObject(it)
                val s = o.getJSONArray("s")
                val p = o.getJSONArray("p")
                MoveTheme(
                    LocalDate.parse(o.getString("d")), o.getString("n"), o.getString("x"),
                    (0 until s.length()).map { i -> s.getString(i) },
                    (0 until p.length()).map { i ->
                        val q = p.getJSONObject(i)
                        q.getString("s") to (if (q.has("m")) q.getDouble("m") else null)
                    },
                )
            }
        }.getOrDefault(emptyList())
        set(value) {
            val arr = JSONArray()
            value.forEach { t ->
                val peers = JSONArray()
                t.peers.forEach { (s, m) -> peers.put(JSONObject().put("s", s).apply { m?.let { put("m", it) } }) }
                arr.put(
                    JSONObject().put("d", t.date.toString()).put("n", t.name).put("x", t.summary)
                        .put("s", JSONArray(t.symbols)).put("p", peers)
                )
            }
            prefs.edit().putString("move_themes", arr.toString()).apply()
        }

    // --- Notification inbox (newest first) ---
    var inbox: List<InboxEntry>
        get() = runCatching {
            val arr = JSONArray(prefs.getString("inbox", "[]"))
            (0 until arr.length()).map {
                val o = arr.getJSONObject(it)
                InboxEntry(o.getString("k"), o.getString("t"), o.getString("x"), o.getLong("at"), o.optBoolean("r"))
            }
        }.getOrDefault(emptyList())
        set(value) {
            val arr = JSONArray()
            value.forEach {
                arr.put(
                    JSONObject().put("k", it.key).put("t", it.title).put("x", it.text)
                        .put("at", it.timeMillis).put("r", it.read)
                )
            }
            prefs.edit().putString("inbox", arr.toString()).apply()
        }

    @Synchronized
    fun addToInbox(entries: List<InboxEntry>) {
        if (entries.isNotEmpty()) inbox = Inbox.add(inbox, entries)
    }

    /** The one-time repair of stale guess prices has run (see Repository.repairGuessPrices). */
    var guessPricesRepaired: Boolean
        get() = prefs.getBoolean("pg_repair_1", false)
        set(value) = prefs.edit().putBoolean("pg_repair_1", value).apply()

    /** Short summary of the last background-guess run, shown in Settings (logs don't survive long). */
    var lastBackgroundRun: String
        get() = prefs.getString("bg_last_run", "") ?: ""
        set(value) = prefs.edit().putString("bg_last_run", value).apply()

    /** Background guesses on big companies you don't follow (on by default once a key is set). */
    var backgroundGuesses: Boolean
        get() = prefs.getBoolean("bg_guesses", true)
        set(value) = prefs.edit().putBoolean("bg_guesses", value).apply()

    // --- Watchlist and portfolio symbols ---
    var watchlist: Set<String>
        get() = prefs.getStringSet("watchlist", emptySet())!!.toSortedSet()
        set(value) = prefs.edit().putStringSet("watchlist", value.toSet()).apply()

    var portfolioHoldings: List<Holding>
        get() = runCatching {
            val arr = JSONArray(prefs.getString("holdings", "[]"))
            (0 until arr.length()).map {
                val o = arr.getJSONObject(it)
                Holding(o.getString("t"), o.optString("s").ifBlank { null }, o.optString("n"), o.optString("i"))
            }
        }.getOrDefault(emptyList())
        set(value) {
            val arr = JSONArray()
            value.forEach {
                arr.put(JSONObject().put("t", it.t212Ticker).put("s", it.symbol ?: "").put("n", it.name).put("i", it.isin))
            }
            prefs.edit().putString("holdings", arr.toString()).apply()
        }

    // --- ISIN -> US ticker cache ("" = looked up, no US listing) ---
    fun cachedUsTicker(isin: String): String? = prefs.getString("figi_$isin", null)

    fun saveUsTickers(map: Map<String, String?>) {
        val e = prefs.edit()
        map.forEach { (isin, ticker) -> e.putString("figi_$isin", ticker ?: "") }
        e.apply()
    }

    // --- ISIN -> home listing on a European exchange, e.g. "RHM.DE" ("" = looked up, none found) ---
    fun cachedHomeTicker(isin: String): String? = prefs.getString("home_$isin", null)

    fun saveHomeTicker(isin: String, symbol: String?) {
        prefs.edit().putString("home_$isin", symbol ?: "").apply()
    }

    // --- Report dates seen in the calendar, kept forever (Yahoo lists few past European reports) ---
    fun reportDates(symbol: String): List<LocalDate> =
        prefs.getString("rdates_$symbol", "")!!.split(',').filter { it.isNotBlank() }.map { LocalDate.parse(it) }

    /** Remembers a past report date; a new one clears the saved history so it is recomputed. */
    fun rememberReportDate(symbol: String, date: LocalDate) {
        val known = reportDates(symbol)
        if (date in known) return
        prefs.edit()
            .putString("rdates_$symbol", (known + date).sorted().joinToString(","))
            .remove("stats_$symbol")
            .apply()
    }

    // --- Cached move statistics (recomputed at most every 30 days per symbol) ---
    /**
     * Fresh cached stats (under 30 days old, current format). With [anyAge] = true it returns
     * whatever is saved: better than nothing when the download fails.
     */
    fun cachedStats(symbol: String, today: LocalDate, anyAge: Boolean = false): MoveStats? {
        val raw = prefs.getString("stats_$symbol", null) ?: return null
        return runCatching {
            val o = JSONObject(raw)
            if (!anyAge && today.toEpochDay() - o.getLong("day") > 30) return null
            if (!anyAge && o.optInt("v") < 2) return null // cached before run-ups were stored
            statsFromJson(o)
        }.getOrNull()
    }

    fun saveStats(symbol: String, stats: MoveStats, today: LocalDate) {
        val o = statsToJson(stats, JSONObject()).put("day", today.toEpochDay()).put("v", 2)
        prefs.edit().putString("stats_$symbol", o.toString()).apply()
    }

    private fun statsToJson(s: MoveStats, o: JSONObject): JSONObject {
        val h = JSONArray()
        s.history.forEach { m ->
            val j = JSONObject().put("d", m.reportDate.toString()).put("c", m.changePct)
            m.runUpPct?.let { j.put("r", it) }
            h.put(j)
        }
        return o.put("avg", s.avgMovePct).put("max", s.maxMovePct).put("n", s.samples).put("h", h)
    }

    private fun statsFromJson(o: JSONObject): MoveStats {
        val h = o.optJSONArray("h") ?: JSONArray()
        val history = (0 until h.length()).map {
            val m = h.getJSONObject(it)
            PastMove(LocalDate.parse(m.getString("d")), m.getDouble("c"), if (m.has("r")) m.getDouble("r") else null)
        }
        return MoveStats(o.getDouble("avg"), o.getDouble("max"), o.getInt("n"), history)
    }

    // --- Last radar result (shown instantly on app start) ---
    var lastItems: List<RadarItem>
        get() = runCatching { decodeItems(prefs.getString("last_items", "[]")!!) }.getOrDefault(emptyList())
        set(value) = prefs.edit().putString("last_items", encodeItems(value)).apply()

    /** Explore tab: big companies you don't follow that report soon. */
    var exploreItems: List<RadarItem>
        get() = runCatching { decodeItems(prefs.getString("explore_items", "[]")!!) }.getOrDefault(emptyList())
        set(value) = prefs.edit().putString("explore_items", encodeItems(value)).apply()

    var exploreRefreshMillis: Long
        get() = prefs.getLong("explore_refresh", 0L)
        set(value) = prefs.edit().putLong("explore_refresh", value).apply()

    var lastRefreshMillis: Long
        get() = prefs.getLong("last_refresh", 0L)
        set(value) = prefs.edit().putLong("last_refresh", value).apply()

    // --- Notification de-duplication ---
    /** Keys of AI-guess / after-hours / result notifications already sent. */
    var alertKeys: Set<String>
        get() = prefs.getStringSet("alert_keys", emptySet())!!.toSet()
        set(value) = prefs.edit().putStringSet("alert_keys", value.toSet()).apply()

    var notifiedKeys: Set<String>
        get() = prefs.getStringSet("notified", emptySet())!!.toSet()
        set(value) = prefs.edit().putStringSet("notified", value.toSet()).apply()

    private fun encodeItems(items: List<RadarItem>): String {
        val arr = JSONArray()
        items.forEach { item ->
            val e = item.event
            val o = JSONObject()
                .put("sym", e.symbol).put("name", e.name).put("date", e.date.toString())
                .put("timing", e.timing.name).put("eps", e.epsForecast ?: "").put("cap", e.marketCap ?: "")
                .put("days", item.daysUntil).put("owned", item.inPortfolio)
            item.stats?.let { statsToJson(it, o) }
            item.runUp?.let {
                o.put("ru_pct", it.pct).put("ru_from", it.fromDate.toString()).put("ru_price", it.price)
                    .put("ru_at", it.asOf.toString()).put("ru_live", it.live)
            }
            item.earlyMove?.let {
                o.put("em_pct", it.pct).put("em_price", it.price).put("em_pre", it.preMarket)
                    .put("em_at", it.asOf.toString()).put("em_on", it.overnight)
            }
            item.reactionPct?.let { o.put("rx", it) }
            arr.put(o)
        }
        return arr.toString()
    }

    private fun decodeItems(json: String): List<RadarItem> {
        val arr = JSONArray(json)
        return (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            RadarItem(
                event = EarningsEvent(
                    symbol = o.getString("sym"),
                    name = o.getString("name"),
                    date = LocalDate.parse(o.getString("date")),
                    timing = Timing.valueOf(o.getString("timing")),
                    epsForecast = o.optString("eps").ifBlank { null },
                    marketCap = o.optString("cap").ifBlank { null },
                ),
                stats = if (o.has("avg")) statsFromJson(o) else null,
                daysUntil = o.getInt("days"),
                inPortfolio = o.getBoolean("owned"),
                earlyMove = if (o.has("em_pct")) EarlyMove(
                    o.getDouble("em_pct"), o.getDouble("em_price"), o.getBoolean("em_pre"),
                    java.time.LocalDateTime.parse(o.getString("em_at")), o.optBoolean("em_on"),
                ) else null,
                runUp = if (o.has("ru_pct")) RunUp(
                    o.getDouble("ru_pct"), LocalDate.parse(o.getString("ru_from")), o.getDouble("ru_price"),
                    java.time.LocalDateTime.parse(o.getString("ru_at")), o.getBoolean("ru_live"),
                ) else null,
                reactionPct = if (o.has("rx")) o.getDouble("rx") else null,
            )
        }
    }
}
