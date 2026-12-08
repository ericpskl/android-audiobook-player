package com.cyberstoics.audiobooks.library

/**
 * Works out which loose files belong to the same book, and short chapter titles,
 * from file names such as
 * "Stanford CME295 Transformers & LLMs ｜ Autumn 2026 ｜ Lecture 3 - LLM training [S3bCDcJhz4s].webm".
 */
object ChapterNaming {
    // Separators seen in downloaded file names, including the full-width bar yt-dlp uses.
    private const val SEPARATORS = " \t|｜-–—:_.,·•"

    /** A trailing "[id]" such as a YouTube video id. */
    private val ID_SUFFIX = Regex("""\s*\[[A-Za-z0-9_-]{6,}]\s*$""")

    private val CHAPTER_WORD = Regex(
        """(?i)(?<![\p{L}])(lecture|chapter|chap|ch|part|pt|episode|ep|track|disc|cd|session|lesson|day|week|module|unit)\s*\.?\s*#?\d+""",
    )
    private val TRAILING_NUMBER = Regex("""^(.*?\D)\s*#?\d+\s*$""")

    /** "Series Book 2" or "Vol. 3" names a separate book in a series, not a chapter. */
    private val VOLUME_SUFFIX = Regex("""(?i)(?<![\p{L}])(book|volume|vol)\s*\.?\s*$""")

    /** File name without extension, "[id]" suffix or doubled spaces. */
    fun clean(fileName: String): String =
        MediaFiles.stripExtension(fileName).replace(ID_SUFFIX, "").replace(Regex("""\s+"""), " ").trim()

    /**
     * The series a loose file belongs to: the part of the name before "Lecture 3",
     * "Chapter 12", "Part 2" or a trailing number. Null when the name has no such marker.
     */
    fun seriesKey(fileName: String): String? {
        val name = clean(fileName)
        val key = CHAPTER_WORD.find(name)?.let { name.substring(0, it.range.first) }
            ?: TRAILING_NUMBER.find(name)?.groupValues?.get(1)?.takeUnless { VOLUME_SUFFIX.containsMatchIn(it) }
        return key?.trim { it in SEPARATORS }?.takeIf { it.length >= 2 }
    }

    /**
     * Groups loose files into books. Files that share a [seriesKey] with at least one other
     * file become one book titled by the key; every other file is a book on its own.
     */
    fun <T> group(files: List<T>, name: (T) -> String): List<Pair<String, List<T>>> {
        val byKey = LinkedHashMap<String, MutableList<T>>()
        val singles = ArrayList<T>()
        for (f in files) {
            val key = seriesKey(name(f))
            if (key == null) singles += f else byKey.getOrPut(key.lowercase()) { ArrayList() } += f
        }
        val out = ArrayList<Pair<String, List<T>>>()
        for ((_, members) in byKey) {
            if (members.size >= 2) out += seriesKey(name(members.first()))!! to members
            else singles += members
        }
        singles.forEach { out += clean(name(it)) to listOf(it) }
        return out
    }

    /**
     * Short chapter titles: the shared beginning of all the names is dropped, so
     * "Course ｜ Lecture 1 - Transformers" becomes "Lecture 1 - Transformers".
     * Returns null when the names share no meaningful prefix.
     */
    fun chapterTitles(fileNames: List<String>): List<String>? {
        if (fileNames.size < 2) return null
        val cleaned = fileNames.map(::clean)
        var prefix = cleaned.reduce { acc, s -> acc.commonPrefixWith(s, ignoreCase = true) }
        // Cut back to a separator so a word or number is never split ("Lecture 1" vs "Lecture 10").
        val cut = prefix.indexOfLast { it in SEPARATORS }
        prefix = if (cut >= 0) prefix.substring(0, cut + 1) else ""
        // Keep the chapter word: "Lecture 1 - Intro", not "1 - Intro".
        CHAPTER_WORD.find(cleaned.first())?.let { m -> if (m.range.first < prefix.length) prefix = prefix.substring(0, m.range.first) }
        if (prefix.trim { it in SEPARATORS }.length < 4) return null
        return cleaned.map { s ->
            s.substring(prefix.length).trim { it in SEPARATORS }.ifEmpty { s }
        }
    }
}
