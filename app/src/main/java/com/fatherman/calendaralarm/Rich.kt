package com.fatherman.calendaralarm

import android.content.ClipboardManager
import android.content.Context
import android.graphics.Typeface
import android.text.SpannableString
import android.text.Spanned
import android.text.style.StyleSpan
import android.text.style.UnderlineSpan

/**
 * Bold, italics and underlining in reminders and notes. They stay plain strings: a mark that is no letter switches one of
 * the three on, and the same mark switches it off again. What compares words goes by letters, so it never sees the marks.
 */
object Rich {
    const val BOLD = 1
    const val ITALIC = 2
    const val LINE = 4
    private val marks = mapOf('\uF8E1' to BOLD, '\uF8E2' to ITALIC, '\uF8E3' to LINE)

    fun has(s: String) = s.any { it in marks }

    fun clean(s: String) = if (has(s)) s.filter { it !in marks } else s

    /** The words of [s], and the styles of each letter. */
    fun styles(s: String): Pair<String, IntArray> {
        val out = StringBuilder()
        val how = ArrayList<Int>()
        var now = 0
        for (c in s) {
            val m = marks[c]
            if (m != null) now = now xor m else {
                out.append(c)
                how.add(now)
            }
        }
        return out.toString() to how.toIntArray()
    }

    /** The other way round. Every line stands on its own, so lines can be taken apart. */
    fun write(words: String, how: IntArray): String {
        val out = StringBuilder()
        var now = 0
        fun turn(to: Int) {
            for ((c, m) in marks) if ((now xor to) and m != 0) out.append(c)
            now = to
        }
        words.forEachIndexed { i, c ->
            turn(if (c == '\n' || c == '\r') 0 else how[i])
            out.append(c)
        }
        turn(0)
        return out.toString()
    }

    /** Each of [parts], which stand in [words] in this order, with its styles. */
    fun cut(words: String, how: IntArray, parts: List<String>): List<String> {
        var at = 0
        return parts.map { p ->
            val i = words.indexOf(p, at)
            if (i < 0) return@map p
            at = i + p.length
            write(p, how.copyOfRange(i, at))
        }
    }

    private class Tag(val name: String, val before: Int)

    private val blocks = setOf("p", "div", "li", "br", "ul", "ol", "tr", "table", "blockquote", "h1", "h2", "h3", "h4", "h5", "h6", "pre", "section", "article", "hr")
    private val alone = setOf("br", "hr", "img", "input", "meta", "link", "wbr", "col", "source")
    private val signs = mapOf("amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to " ", "bull" to "\u2022", "ndash" to "\u2013", "mdash" to "\u2014", "rsquo" to "\u2019", "lsquo" to "\u2018", "ldquo" to "\u201C", "rdquo" to "\u201D", "hellip" to "\u2026")

    private fun decode(s: String) = Regex("&(#x?[0-9a-fA-F]+|\\w+);").replace(s) { m ->
        val n = m.groupValues[1]
        val code = if (n.startsWith("#x") || n.startsWith("#X")) n.drop(2).toIntOrNull(16) else if (n.startsWith("#")) n.drop(1).toIntOrNull() else null
        if (code != null && Character.isValidCodePoint(code)) String(Character.toChars(code)) else signs[n] ?: m.value
    }

    /** What a page copies: tags like <strong>, and styles like "font-weight:600", which Notion and Google Docs use. With [outline], bullets keep a dot before them and headings a "#". */
    fun fromHtml(html: String, outline: Boolean = false): String {
        val text = html.replace(Regex("(?is)<!--.*?-->|<(style|script|head|title)\\b.*?</\\1>"), "")
        val out = StringBuilder()
        val how = ArrayList<Int>()
        val open = ArrayList<Tag>()
        var now = 0
        var mark = ""
        fun line() {
            while (out.isNotEmpty() && out.last() == ' ') {
                out.setLength(out.length - 1)
                how.removeAt(how.size - 1)
            }
            if (out.isNotEmpty() && out.last() != '\n') {
                out.append('\n')
                how.add(0)
            }
        }
        for (m in Regex("(?s)<(/?)([a-zA-Z][a-zA-Z0-9]*)([^>]*)>|[^<]+|<").findAll(text)) {
            val name = m.groupValues[2].lowercase()
            if (name.isEmpty()) {
                for (c in decode(m.value.replace(Regex("[ \\t\\r\\n]+"), " "))) {
                    val letter = if (c == '\u00A0') ' ' else c
                    if (letter == ' ' && (out.isEmpty() || out.last() == ' ' || out.last() == '\n')) continue
                    if (letter != ' ') {
                        for (x in mark) {
                            out.append(x)
                            how.add(0)
                        }
                        mark = ""
                    }
                    out.append(letter)
                    how.add(now)
                }
                continue
            }
            if (name in blocks) line()
            if (m.groupValues[1].isNotEmpty()) {
                val i = open.indexOfLast { it.name == name }
                if (i >= 0) {
                    now = open[i].before
                    while (open.size > i) open.removeAt(open.size - 1)
                }
                continue
            }
            if (outline && name == "li") mark = "\u2022 "
            else if (outline && Regex("h[1-6]").matches(name) && open.none { it.name == "li" }) mark = "# "
            if (name in alone || m.groupValues[3].endsWith("/")) continue
            open.add(Tag(name, now))
            when (name) {
                "b", "strong" -> now = now or BOLD
                "i", "em" -> now = now or ITALIC
                "u", "ins" -> now = now or LINE
            }
            val style = Regex("(?i)style\\s*=\\s*(\"([^\"]*)\"|'([^']*)')").find(m.groupValues[3])?.let { it.groupValues[2] + it.groupValues[3] }?.lowercase()?.replace(" ", "") ?: continue
            Regex("font-weight:(\\w+)").find(style)?.let { w ->
                val heavy = w.groupValues[1].let { it.startsWith("bold") || (it.toIntOrNull() ?: 0) >= 600 }
                now = if (heavy) now or BOLD else now and BOLD.inv()
            }
            Regex("font-style:(\\w+)").find(style)?.let { now = if (it.groupValues[1] == "italic" || it.groupValues[1] == "oblique") now or ITALIC else now and ITALIC.inv() }
            Regex("text-decoration(?:-line)?:([^;]*)").find(style)?.let { if ("underline" in it.groupValues[1]) now = now or LINE else if ("none" in it.groupValues[1]) now = now and LINE.inv() }
            // Notion draws its underlining as a border.
            if (Regex("border-bottom:[^;]*solid").containsMatchIn(style) && name == "span") now = now or LINE
        }
        while (out.isNotEmpty() && out.last().isWhitespace()) {
            out.setLength(out.length - 1)
            how.removeAt(how.size - 1)
        }
        return write(out.toString(), how.toIntArray())
    }

    private val tags = mapOf("b" to BOLD, "strong" to BOLD, "i" to ITALIC, "em" to ITALIC, "u" to LINE, "ins" to LINE)
    private val tag = Regex("(?i)</?(b|strong|i|em|u|ins)>")
    private val lows = listOf(
        Regex("(?<!\\w)__(?=\\S)([^\\n]+?)(?<=\\S)__(?!\\w)") to BOLD,
        Regex("(?<!\\w)_(?=[^\\s_])([^_\\n]+?)(?<=\\S)_(?!\\w)") to ITALIC
    )

    private fun sign(how: Int) = marks.filterValues { it and how != 0 }.keys.joinToString("")

    /** Styles written with signs, as Claude and Notion copy them: **bold**, *italic*, <u>underlined</u>, also inside each other. */
    fun fromSigns(s: String): String {
        if (s.none { it == '*' || it == '_' || it == '<' }) return s
        return s.split('\n').joinToString("\n") { raw ->
            var t = raw
            // Only tags that are closed again on their line.
            val found = tag.findAll(raw).toList()
            for (how in listOf(BOLD, ITALIC, LINE)) {
                val of = found.filter { tags[it.groupValues[1].lowercase()] == how }
                if (of.isNotEmpty() && of.count { it.value.startsWith("</") } * 2 == of.size) t = tag.replace(t) { m -> if (tags[m.groupValues[1].lowercase()] == how) sign(how) else m.value }
            }
            t = stars(t)
            for ((r, how) in lows) t = r.replace(t) { m -> sign(how) + m.groupValues[1] + sign(how) }
            t
        }
    }

    /** One line's stars. Each group of them switches styles on or off; if some are left open, they are just stars. */
    private fun stars(line: String): String {
        if ('*' !in line) return line
        val out = StringBuilder()
        var now = 0
        var i = 0
        while (i < line.length) {
            if (line[i] == '\\' && i + 1 < line.length && line[i + 1] == '*') {
                out.append('*')
                i += 2
                continue
            }
            if (line[i] != '*') {
                out.append(line[i++])
                continue
            }
            var end = i
            while (end < line.length && line[end] == '*') end++
            val before = line.getOrNull(i - 1)
            val after = line.getOrNull(end)
            val turn = when (end - i) {
                1 -> ITALIC
                2 -> BOLD
                3 -> BOLD or ITALIC
                // Two styles that touch: "*one****two***".
                4 -> if (now == BOLD) 0 else BOLD
                5 -> ITALIC
                else -> 0
            }
            val free = (before == null || before.isWhitespace()) && (after == null || after.isWhitespace())
            val sum = before?.isDigit() == true && after?.isDigit() == true
            if ((free || sum) && now and turn == 0) out.append(line, i, end) else {
                out.append(sign(turn))
                now = now xor turn
            }
            i = end
        }
        return if (now == 0) out.toString() else line
    }

    /** More letters than this are not taken from the clipboard; what switches styles does not count. */
    private const val MOST = 200_000

    private fun most(s: String): String {
        if (s.length <= MOST) return s
        val (words, how) = styles(s)
        return if (words.length <= MOST) s else write(words.take(MOST), how.copyOf(MOST))
    }

    /** What was copied last, with its styles, or null. [outline] as in [fromHtml]. */
    fun clipboard(ctx: Context, outline: Boolean = false): String? = try {
        val item = (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)
        val words = item?.text?.let { of(it) } ?: item?.coerceToText(ctx)?.toString()
        // The page's own version only where it really says more.
        val page = item?.htmlText?.let { fromHtml(it.take(8_000_000), outline) }?.takeIf { has(it) }
        (page ?: words?.let { if (has(it)) it else fromSigns(it) })?.let(::most)
    } catch (_: Throwable) {
        null
    }

    /** The words of a text box or a clip with their styles. The line a keyboard draws under the word being typed is none. */
    fun of(s: CharSequence): String {
        if (s !is Spanned) return s.toString()
        val how = IntArray(s.length)
        fun add(span: Any, m: Int) {
            if (s.getSpanFlags(span) and Spanned.SPAN_COMPOSING != 0) return
            for (i in s.getSpanStart(span).coerceAtLeast(0) until s.getSpanEnd(span)) how[i] = how[i] or m
        }
        for (x in s.getSpans(0, s.length, StyleSpan::class.java)) add(x, (if (x.style and Typeface.BOLD != 0) BOLD else 0) or if (x.style and Typeface.ITALIC != 0) ITALIC else 0)
        for (x in s.getSpans(0, s.length, UnderlineSpan::class.java)) add(x, LINE)
        return if (how.all { it == 0 }) s.toString() else write(s.toString(), how)
    }

    /** To put on the screen or into a text box. */
    fun show(s: String): CharSequence {
        if (!has(s)) return s
        val (words, how) = styles(s)
        val out = SpannableString(words)
        for (m in listOf(BOLD, ITALIC, LINE)) {
            var i = 0
            while (i < how.size) {
                if (how[i] and m == 0) { i++; continue }
                var end = i
                while (end < how.size && how[end] and m != 0) end++
                val span: Any = if (m == LINE) UnderlineSpan() else StyleSpan(if (m == BOLD) Typeface.BOLD else Typeface.ITALIC)
                out.setSpan(span, i, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                i = end
            }
        }
        return out
    }

    /** The same with a bullet before it, for lists. */
    fun dotted(s: String, gap: Int, color: Int): CharSequence =
        SpannableString(show(s)).also { it.setSpan(android.text.style.BulletSpan(gap, color), 0, it.length, Spanned.SPAN_INCLUSIVE_EXCLUSIVE) }

    /** Changes what is in a box to [new] without touching the styles of what stays. */
    fun swap(box: android.text.Editable, new: String) {
        val old = box.toString()
        val same = old.commonPrefixWith(new).length
        val tail = old.drop(same).commonSuffixWith(new.drop(same)).length
        box.replace(same, old.length - tail, new.substring(same, new.length - tail))
    }
}

/** A text box in which "Paste" keeps bold, italics and underlining. */
class RichText(ctx: Context) : android.widget.EditText(ctx) {
    /** Set where a whole list is pasted: makes the copied page into what the box shows. */
    var listed: ((String) -> String)? = null

    override fun onTextContextMenuItem(id: Int): Boolean {
        val clip = if (id == android.R.id.paste) Rich.clipboard(context, listed != null) else null
        if (clip.isNullOrEmpty()) return super.onTextContextMenuItem(id)
        val a = minOf(selectionStart, selectionEnd).coerceAtLeast(0)
        val b = maxOf(selectionStart, selectionEnd).coerceAtLeast(0)
        text.replace(a, b, Rich.show(listed?.invoke(clip) ?: clip))
        return true
    }
}
