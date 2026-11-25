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

    fun headlines(companyName: String, symbol: String, days: Int = 7, max: Int = 25): List<Headline> {
        val name = companyName.replace(suffix, "").trim()
        val ticker = if (Exchange.of(symbol).isUs) symbol else symbol.substringBeforeLast('.') // RHM.DE -> RHM
        val query = "\"$name\" OR \"$ticker stock\" when:${days}d"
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
