package com.cyberstoics.audiobooks.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChapterNamingTest {
    private val lectures = listOf(
        "Stanford CME295 Transformers & LLMs ｜ Autumn 2026 ｜ Lecture 6 - AI Agents [nU2a2lm6vDE].webm",
        "Stanford CME295 Transformers & LLMs ｜ Autumn 2026 ｜ Lecture 5 -  LLM Systems [25Klyael_Fg].webm",
        "Stanford CME295 Transformers & LLMs ｜ Autumn 2026 ｜ Lecture 4 - Reinforcement Learning with LLMs [3Vaj0Oka_t4].webm",
        "Stanford CME295 Transformers & LLMs ｜ Autumn 2026 ｜ Lecture 3 - LLM training [S3bCDcJhz4s].webm",
        "Stanford CME295 Transformers & LLMs ｜ Autumn 2026 ｜ Lecture 2 - Large Language Models [GaIeu3npx04].webm",
        "Stanford CME295 Transformers & LLMs ｜ Autumn 2026 ｜ Lecture 1 - Transformers [114i2Kz-LZA].webm",
        "Stanford CME295 Transformers & LLMs ｜ Autumn 2026 ｜ Lecture 8 - Diffusion LLMs [rkByitBwAQo].webm",
        "Stanford CME295 Transformers & LLMs ｜ Autumn 2026 ｜ Lecture 7 - LLM Evaluation [uoSynlTDyMs].webm",
    )

    @Test
    fun looseLecturesBecomeOneBookInLectureOrder() {
        val groups = ChapterNaming.group(lectures + "Dune.m4b") { it }
        assertEquals(2, groups.size)
        val (title, members) = groups.first()
        assertEquals("Stanford CME295 Transformers & LLMs ｜ Autumn 2026", title)
        assertEquals(8, members.size)
        val ordered = members.sortedWith(NaturalOrder)
        assertEquals(
            listOf(
                "Lecture 1 - Transformers", "Lecture 2 - Large Language Models", "Lecture 3 - LLM training",
                "Lecture 4 - Reinforcement Learning with LLMs", "Lecture 5 - LLM Systems", "Lecture 6 - AI Agents",
                "Lecture 7 - LLM Evaluation", "Lecture 8 - Diffusion LLMs",
            ),
            ChapterNaming.chapterTitles(ordered),
        )
        assertEquals("Dune" to listOf("Dune.m4b"), groups[1])
    }

    @Test
    fun tenSortsAfterTwoAndPrefixKeepsWholeNumbers() {
        val names = listOf("Book Ch 10.mp3", "Book Ch 2.mp3", "Book Ch 1.mp3").sortedWith(NaturalOrder)
        assertEquals(listOf("Book Ch 1.mp3", "Book Ch 2.mp3", "Book Ch 10.mp3"), names)
        assertEquals(listOf("Ch 1", "Ch 2", "Ch 10"), ChapterNaming.chapterTitles(names))
    }

    @Test
    fun trailingNumbersGroup() {
        val groups = ChapterNaming.group(listOf("Dune - 01.mp3", "Dune - 02.mp3")) { it }
        assertEquals(listOf("Dune" to listOf("Dune - 01.mp3", "Dune - 02.mp3")), groups)
    }

    @Test
    fun seriesBooksStaySeparate() {
        val groups = ChapterNaming.group(listOf("Harry Potter Book 1.m4b", "Harry Potter Book 2.m4b")) { it }
        assertEquals(2, groups.size)
    }

    @Test
    fun unrelatedNamesHaveNoSharedPrefix() {
        assertNull(ChapterNaming.chapterTitles(listOf("Intro.mp3", "Middle.mp3")))
        assertNull(ChapterNaming.seriesKey("Dune.m4b"))
    }
}
