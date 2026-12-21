package app.printfit.layout

import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** Builds the saved PDF's file name from the user's template. Pure Kotlin, unit tested. */
object FileNames {
    const val DEFAULT = "PrintFit_{date}_{time}"
    private val DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd")
    private val TIME = DateTimeFormatter.ofPattern("HHmmss")

    /**
     * Tokens: {date} 2026-12-20, {time} 231045, {n} number of images, {pages}, {paper}.
     * Anything that is not a letter, digit, space, dot, dash or underscore becomes "_". ".pdf" is added.
     */
    fun build(template: String, now: LocalDateTime, images: Int, pages: Int, paper: String): String {
        fun fill(t: String) = t
            .replace("{date}", now.format(DATE))
            .replace("{time}", now.format(TIME))
            .replace("{n}", images.toString())
            .replace("{pages}", pages.toString())
            .replace("{paper}", paper)
        var name = clean(fill(template))
        if (name.isEmpty()) name = clean(fill(DEFAULT))
        return "$name.pdf"
    }

    private fun clean(raw: String): String {
        val sb = StringBuilder()
        for (ch in raw) sb.append(if (ch.isLetterOrDigit() || ch == ' ' || ch == '.' || ch == '-' || ch == '_') ch else '_')
        var s = sb.toString().trim().trim('.')
        if (s.endsWith(".pdf", ignoreCase = true)) s = s.dropLast(4).trim().trim('.')
        return s.take(100)
    }
}
