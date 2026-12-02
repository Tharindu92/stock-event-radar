package com.eventradar.data

import java.net.URLEncoder
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

data class Headline(val title: String, val published: ZonedDateTime?)

/** Recent headlines from Google News RSS (free, no key). */
object NewsApi {
    private val itemRegex = Regex("<item>(.*?)</item>", RegexOption.DOT_MATCHES_ALL)
    private val titleRegex = Regex("<title>(.*?)</title>", RegexOption.DOT_MATCHES_ALL)
    private val dateRegex = Regex("<pubDate>(.*?)</pubDate>")
    private val suffix = Regex("(,?\\s+(Inc\\.?|Corp\\.?|Corporation|Ltd\\.?|plc|Co\\.?|Holdings|N\\.V\\.|S\\.A\\.))+$", RegexOption.IGNORE_CASE)

    /**
     * Headlines of the last [days] days, or, with [around], of the days around that date
     * (the day before until the day after), e.g. to explain a move that happened last week.
     */
    fun headlines(
        companyName: String,
        symbol: String,
        days: Int = 7,
        max: Int = 25,
        around: java.time.LocalDate? = null,
    ): List<Headline> {
        val name = companyName.replace(suffix, "").trim()
        val ticker = if (Exchange.of(symbol).isUs) symbol else symbol.substringBeforeLast('.') // RHM.DE -> RHM
        val window = around?.let { "after:${it.minusDays(1)} before:${it.plusDays(2)}" } ?: "when:${days}d"
        val query = "\"$name\" OR \"$ticker stock\" $window"
        val url = "https://news.google.com/rss/search?q=" + URLEncoder.encode(query, "UTF-8") +
            "&hl=en-US&gl=US&ceid=US:en"
        return parse(Http.get(url, mapOf("Accept" to "application/rss+xml"))).take(max)
    }

    /** Parses RSS items; kept free of Android classes so it can be unit-tested. */
    fun parse(xml: String): List<Headline> =
        itemRegex.findAll(xml).mapNotNull { m ->
            val item = m.groupValues[1]
            val title = titleRegex.find(item)?.groupValues?.get(1)?.let(::unescape) ?: return@mapNotNull null
            val date = dateRegex.find(item)?.groupValues?.get(1)?.let {
                runCatching { ZonedDateTime.parse(it.trim(), DateTimeFormatter.RFC_1123_DATE_TIME) }.getOrNull()
            }
            Headline(title.trim(), date)
        }.distinctBy { it.title }
            .sortedByDescending { it.published }
            .toList()

    private fun unescape(s: String) = s
        .removePrefix("<![CDATA[").removeSuffix("]]>")
        .replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'")
        .replace("&apos;", "'").replace("&lt;", "<").replace("&gt;", ">")
}
