package com.cyberstoics.audiobooks.library

import com.cyberstoics.audiobooks.playback.MediaIds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NaturalOrderTest {
    @Test
    fun numbersSortByValue() {
        val input = listOf("Chapter 10.mp3", "Chapter 2.mp3", "Chapter 1.mp3", "chapter 01b.mp3")
        assertEquals(
            listOf("Chapter 1.mp3", "chapter 01b.mp3", "Chapter 2.mp3", "Chapter 10.mp3"),
            input.sortedWith(NaturalOrder),
        )
    }

    @Test
    fun nestedDiscFolders() {
        val input = listOf("CD2/01.mp3", "CD1/10.mp3", "CD1/02.mp3")
        assertEquals(listOf("CD1/02.mp3", "CD1/10.mp3", "CD2/01.mp3"), input.sortedWith(NaturalOrder))
    }

    @Test
    fun safeFileNameStripsSeparators() {
        assertEquals("a_b_c", MediaFiles.safeFileName("a/b\\c"))
        assertEquals("untitled", MediaFiles.safeFileName(".."))
    }

    @Test
    fun audioDetection() {
        assertTrue(MediaFiles.isAudio("Book.m4b", null))
        assertTrue(MediaFiles.isAudio("x.bin", "audio/mpeg"))
    }

    @Test
    fun videoFilesArePlayable() {
        assertTrue(MediaFiles.isPlayable("Lecture 01.mkv", null))
        assertTrue(MediaFiles.isPlayable("talk.webm", null))
        assertTrue(MediaFiles.isPlayable("clip.bin", "video/mp4"))
        assertTrue(MediaFiles.isVideo("movie.MP4", null))
        assertTrue(!MediaFiles.isPlayable("notes.txt", "text/plain"))
    }

    @Test
    fun mediaIdsRoundTrip() {
        val id = MediaFiles.bookId("Dune")
        assertEquals(MediaIds.Track(id, 3), MediaIds.parse(MediaIds.track(id, 3)))
        assertEquals(MediaIds.Chapter(id, 0), MediaIds.parse(MediaIds.chapter(id, 0)))
        assertEquals(MediaIds.Book(id), MediaIds.parse(MediaIds.book(id)))
    }
}
