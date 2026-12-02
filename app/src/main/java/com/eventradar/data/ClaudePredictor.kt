package com.eventradar.data

import com.anthropic.client.AnthropicClient
import com.anthropic.client.okhttp.AnthropicOkHttpClient
import com.anthropic.core.JsonValue
import com.anthropic.models.messages.JsonOutputFormat
import com.anthropic.models.messages.MessageCreateParams
import com.anthropic.models.messages.OutputConfig
import org.json.JSONObject
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

/** Claude's reading of a big move: one line, a category and the headlines it relied on. */
data class MoveReason(
    val reason: String,
    val category: MoveCategory,
    val keyHeadlines: List<String>,
    val inputTokens: Long,
    val outputTokens: Long,
)

data class AiGuess(
    val up: Boolean,
    val confidence: Int,
    val reasoning: String,
    val keyHeadlines: List<String>,
    /** Tokens billed for this call, for the cost display. */
    val inputTokens: Long = 0,
    val outputTokens: Long = 0,
)

/**
 * Asks Claude for an experimental up/down guess on an earnings reaction, based on recent
 * headlines, the stock's past earnings reactions and this app's own track record.
 */
class ClaudePredictor(apiKey: String) {

    private val client: AnthropicClient = AnthropicOkHttpClient.builder().apiKey(apiKey).build()

    fun predict(
        event: EarningsEvent,
        stats: MoveStats?,
        headlines: List<Headline>,
        trackRecord: List<Prediction>,
        runUp: RunUp? = null,
        daysBefore: Int = 1,
        earlier: Prediction? = null,
    ): AiGuess {
        val params = MessageCreateParams.builder()
            .model(MODEL)
            .maxTokens(8000L)
            .system(SYSTEM_PROMPT)
            .outputConfig(OutputConfig.builder().format(JsonOutputFormat.builder().schema(schema()).build()).build())
            .addUserMessage(userPrompt(event, stats, headlines, trackRecord, runUp, daysBefore, earlier))
            .build()

        val response = client.messages().create(params)
        if (response.stopReason().map { it.toString() }.orElse("") == "refusal") {
            throw IllegalStateException("Claude declined to answer")
        }
        val text = response.content().asSequence()
            .mapNotNull { block -> block.text().orElse(null)?.text() }
            .joinToString("")
        val json = JSONObject(text)
        val keys = json.optJSONArray("key_headlines")
        return AiGuess(
            up = json.getString("direction") == "UP",
            confidence = json.getInt("confidence").coerceIn(50, 95),
            reasoning = json.getString("reasoning"),
            keyHeadlines = (0 until (keys?.length() ?: 0)).map { keys!!.getString(it) },
            inputTokens = response.usage().inputTokens(),
            outputTokens = response.usage().outputTokens(),
        )
    }

    /** Why did [symbol] move [movePct]% on [day]? Only from the [headlines] given. */
    fun explainMove(
        symbol: String,
        name: String,
        day: java.time.LocalDate,
        movePct: Double,
        marketPct: Double?,
        headlines: List<Headline>,
    ): MoveReason {
        val prompt = buildString {
            appendLine("Stock: $symbol ($name)")
            appendLine("Move on ${day.format(DAY)}: " + "%+.1f%%".format(movePct) + " vs the previous close.")
            marketPct?.let { appendLine("The whole US market (S&P 500) that day: " + "%+.1f%%".format(it)) }
            appendLine()
            appendLine("Headlines from the day before until the day after the move (newest first):")
            if (headlines.isEmpty()) appendLine("- none found")
            headlines.forEach { h -> appendLine("- " + (h.published?.format(DAY_SHORT)?.let { "[$it] " } ?: "") + h.title) }
        }
        val params = MessageCreateParams.builder()
            .model(MODEL)
            .maxTokens(2000L)
            .system(EXPLAIN_PROMPT)
            .outputConfig(OutputConfig.builder().format(JsonOutputFormat.builder().schema(explainSchema()).build()).build())
            .addUserMessage(prompt)
            .build()
        val response = client.messages().create(params)
        val text = response.content().asSequence().mapNotNull { it.text().orElse(null)?.text() }.joinToString("")
        val json = JSONObject(text)
        val keys = json.optJSONArray("key_headlines")
        return MoveReason(
            reason = json.getString("reason"),
            category = MoveCategory.parse(json.optString("category")),
            keyHeadlines = (0 until (keys?.length() ?: 0)).map { keys!!.getString(it) },
            inputTokens = response.usage().inputTokens(),
            outputTokens = response.usage().outputTokens(),
        )
    }

    private fun explainSchema(): JsonOutputFormat.Schema = JsonOutputFormat.Schema.builder()
        .putAdditionalProperty("type", JsonValue.from("object"))
        .putAdditionalProperty(
            "properties",
            JsonValue.from(
                mapOf(
                    "reason" to mapOf("type" to "string", "description" to "One short sentence, plain English"),
                    "category" to mapOf("type" to "string", "enum" to MoveCategory.entries.map { it.name }),
                    "key_headlines" to mapOf(
                        "type" to "array", "items" to mapOf("type" to "string"),
                        "description" to "Up to 2 headlines that explain the move, copied verbatim",
                    ),
                )
            )
        )
        .putAdditionalProperty("required", JsonValue.from(listOf("reason", "category", "key_headlines")))
        .putAdditionalProperty("additionalProperties", JsonValue.from(false))
        .build()

    private fun schema(): JsonOutputFormat.Schema = JsonOutputFormat.Schema.builder()
        .putAdditionalProperty("type", JsonValue.from("object"))
        .putAdditionalProperty(
            "properties",
            JsonValue.from(
                mapOf(
                    "direction" to mapOf("type" to "string", "enum" to listOf("UP", "DOWN")),
                    "confidence" to mapOf(
                        "type" to "integer",
                        "description" to "Probability in percent (50-95) that the direction is right",
                    ),
                    "reasoning" to mapOf("type" to "string", "description" to "2-4 short sentences"),
                    "key_headlines" to mapOf(
                        "type" to "array",
                        "items" to mapOf("type" to "string"),
                        "description" to "Up to 3 headlines that influenced the guess most, copied verbatim",
                    ),
                )
            )
        )
        .putAdditionalProperty("required", JsonValue.from(listOf("direction", "confidence", "reasoning", "key_headlines")))
        .putAdditionalProperty("additionalProperties", JsonValue.from(false))
        .build()

    internal fun userPrompt(
        e: EarningsEvent,
        stats: MoveStats?,
        headlines: List<Headline>,
        record: List<Prediction>,
        runUp: RunUp?,
        daysBefore: Int,
        earlier: Prediction?,
    ): String = buildString {
        appendLine("Stock: ${e.symbol} (${e.name})")
        if (!e.exchange.isUs) {
            appendLine(
                "European company, listed on ${e.exchange.label} (prices in ${e.exchange.currency}). " +
                    "The base rates below come from US companies; use them as a rough guide."
            )
        }
        appendLine("Earnings report: ${e.date.format(DAY)}, ${e.timing.label}. The market reacts on ${e.reactionDay.format(DAY)}.")
        val now = runUp?.let { e.exchange.price(it.price) + if (it.live) " (live)" else " (last close)" } ?: "the current price"
        appendLine(
            "QUESTION: will the close on ${e.reactionDay.format(DAY)} be above $now? " +
                "Everything until then counts: moves in the days before the report as well as the reaction to it."
        )
        if (earlier == null && daysBefore >= 2) {
            appendLine("This is an EARLY guess, $daysBefore days before the report. You will make an updated guess the day before.")
        }
        e.epsForecast?.let { appendLine("Analyst consensus EPS: $it") }
        e.marketCap?.let { appendLine("Market cap: $it") }
        appendLine()

        appendLine("Past earnings-day price reactions (newest first):")
        if (stats == null || stats.history.isEmpty()) appendLine("- unknown")
        stats?.history?.forEach { m ->
            val before = m.runUpPct?.let { " (the ${MoveCalculator.RUN_UP_DAYS} trading days before: %+.1f%%)".format(it) } ?: ""
            // Format the move on its own: [before] already contains "%" and must not be formatted again.
            appendLine("- ${m.reportDate.format(MONTH)}: " + "%+.1f%%".format(m.changePct) + before)
        }
        appendLine()

        append(BaseRates.promptText(runUp))
        appendLine()

        runUp?.let {
            appendLine(
                "Price change in the last ${MoveCalculator.RUN_UP_DAYS} trading days (since the ${it.fromDate.format(DAY_SHORT)} close): %+.1f%%"
                    .format(it.pct) + if (it.live) " (live, market still open)" else ""
            )
            appendLine()
        }

        earlier?.let {
            val made = java.time.Instant.ofEpochMilli(it.createdAtMillis)
                .atZone(java.time.ZoneId.of("America/New_York")).format(DAY_SHORT)
            appendLine(
                "Your early guess for this report (made $made): " +
                    "${if (it.up) "UP" else "DOWN"} (${it.confidence}%). Your reasoning then: ${it.reasoning}"
            )
            appendLine("Update it with what changed since (news, run-up). Changing your mind is fine.")
            appendLine()
        }

        appendLine("Headlines from the last 7 days (newest first):")
        if (headlines.isEmpty()) appendLine("- none found")
        headlines.forEach { h ->
            val date = h.published?.format(DAY_SHORT)?.let { "[$it] " } ?: ""
            appendLine("- $date${h.title}")
        }
        appendLine()

        // Direction balance over all guesses: always saying UP is just the base rate repeated.
        if (record.size >= 10) {
            val ups = record.count { it.up }
            val share = 100.0 * ups / record.size
            if (share >= 75 || share <= 25) {
                appendLine(
                    "Your guesses so far: $ups of ${record.size} were UP. Repeating one direction is just the base " +
                        "rate, and when the market turns, all those guesses fail together. Decide this stock on its " +
                        "own evidence (news, run-up, past reactions); DOWN is a normal answer when that points down."
                )
                appendLine()
            }
        }

        val resolved = record.filter { it.resolved }.sortedByDescending { it.reportDate }
        if (resolved.isEmpty()) {
            appendLine("Your track record in this app: no scored guesses yet.")
        } else {
            val reports = Calibration.perReport(resolved)
            val correct = reports.count { it.correct == true }
            appendLine(
                "Your track record in this app: $correct of ${reports.size} reports correct " +
                    "(final guess counted when there were two). Recent guesses:"
            )
            resolved.take(20).forEach { p ->
                val mark = if (p.correct == true) "correct" else "wrong"
                val context = listOfNotNull(
                    "early guess".takeIf { p.early },
                    p.runUpPct?.let { "run-up before %+.1f%%".format(it) },
                ).joinToString(", ").let { if (it.isEmpty()) "" else " [$it]" }
                val guessed = "guessed ${if (p.up) "UP" else "DOWN"} (${p.confidence}%)"
                // Formatted piece by piece: the texts above already contain '%'.
                val outcome = if (p.sinceGuessPct != null && p.beforeReportPct != null) {
                    "%+.1f%%".format(p.beforeReportPct) + " before the report, then " + "%+.1f%%".format(p.actualPct) +
                        " on the reaction day = " + "%+.1f%%".format(p.sinceGuessPct) + " overall ($mark)"
                } else if (p.sinceGuessPct != null) {
                    "%+.1f%%".format(p.sinceGuessPct) + " from your guess to the reaction close ($mark); " +
                        "the report day alone " + "%+.1f%%".format(p.actualPct)
                } else {
                    "reaction day " + "%+.1f%%".format(p.actualPct) + " ($mark)"
                }
                appendLine("- ${p.symbol} ${p.reportDate.format(MONTH)}$context: $guessed -> $outcome")
            }
            // Early vs final guess on the same report: did updating help?
            val pairs = resolved.groupBy { it.eventKey }.values.filter { g -> g.any { it.early } && g.any { !it.early } }
            if (pairs.isNotEmpty()) {
                val changedMind = pairs.filter { g -> g.first { it.early }.up != g.first { !it.early }.up }
                val betterAfter = changedMind.count { g -> g.first { !it.early }.correct == true }
                appendLine(
                    "Early vs final guesses: ${pairs.size} report(s) had both; you changed direction on " +
                        "${changedMind.size}, and the change was right $betterAfter time(s)."
                )
            }
            val missedMoves = resolved.count {
                it.sinceGuessPct != null && it.actualPct != null && it.correct == false && (it.actualPct >= 0) == it.up
            }
            if (missedMoves > 0) {
                appendLine(
                    "$missedMoves of these were right about the report day but wrong overall: the price moved " +
                        "against you before the report. Weigh the run-up into the report, not only the report itself."
                )
            }
            val avgConf = reports.map { it.confidence }.average()
            val hit = 100.0 * correct / reports.size
            if (resolved.size >= 5 && abs(avgConf - hit) > 10) {
                appendLine(
                    "Calibration: your average confidence was %.0f%% but your hit rate was %.0f%%. Adjust accordingly."
                        .format(avgConf, hit)
                )
            }
        }
    }

    companion object {
        const val MODEL = "claude-haiku-5-5"

        private val DAY = DateTimeFormatter.ofPattern("EEE d MMM yyyy", Locale.ENGLISH)
        private val DAY_SHORT = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
        private val MONTH = DateTimeFormatter.ofPattern("MMM yyyy", Locale.ENGLISH)

        private val EXPLAIN_PROMPT = """
            You explain why a stock made a big one-day move, for a personal learning app. Use only the
            headlines given; do not invent news. Name the concrete event (who, what) in one short sentence.
            If several stocks in the same industry or the whole market moved for one reason (rates,
            a sector report, a big tech selloff), use MARKET. If no headline explains the move, say so and
            use NO_CLEAR_NEWS. RESULTS is for the company's own results or guidance.
        """.trimIndent()

        private val SYSTEM_PROMPT = """
            You make experimental forecasts for a personal learning app that tests whether news and rumours
            predict how a stock reacts to its earnings report. The user knows these guesses are not advice
            and are scored honestly against what actually happens.

            Given recent headlines, past earnings reactions and your own track record, guess whether the
            stock's close on the reaction day will be UP or DOWN versus the price now (given in the question).
            The guess is scored on that whole stretch: a rally or drop in the days before the report counts
            just as much as the reaction to the report. About half of the move usually happens before the report.

            Guidelines:
            - Start from the measured base rates you are given, not from a feeling. The direction is close to a
              coin flip: about 52-54% up. Most news is already priced in before the report.
            - A strong run-up into earnings raises the bar (after a 10%+ week only ~49% rose); a sharp fall
              lowers it (~55% rose). Good results can still produce a drop.
            - Distinguish confirmed facts from rumours ("reportedly", "sources say") and opinion pieces.
            - Keep confidence between 50 and 60. Even knowing the actual results gives only ~61%, so go above
              60 only for unusually one-sided, confirmed news.
            - Learn from your track record: if you were often wrong or overconfident, lower your confidence.
            - Base the guess only on the information given; do not invent news.
        """.trimIndent()
    }
}
