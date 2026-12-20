package com.localmusic.player.data.local

import org.junit.Assert.assertEquals
import org.junit.Test

class LrcParserTest {

    @Test
    fun `parse basic two digit fraction`() {
        val lines = LrcParser.parse("[00:12.34]第一行\n[01:02.03]第二行")
        assertEquals(2, lines.size)
        assertEquals(12_340L, lines[0].timeMs)
        assertEquals("第一行", lines[0].text)
        assertEquals(62_030L, lines[1].timeMs)
    }

    @Test
    fun `parse three digit fraction`() {
        val lines = LrcParser.parse("[00:01.234]hello")
        assertEquals(1_234L, lines[0].timeMs)
    }

    @Test
    fun `parse one digit fraction`() {
        val lines = LrcParser.parse("[00:01.5]hello")
        assertEquals(1_500L, lines[0].timeMs)
    }

    @Test
    fun `multiple timestamps on one line produce multiple entries`() {
        val lines = LrcParser.parse("[00:01.00][00:05.00]副歌")
        assertEquals(2, lines.size)
        assertEquals(1_000L, lines[0].timeMs)
        assertEquals(5_000L, lines[1].timeMs)
        assertEquals("副歌", lines[0].text)
    }

    @Test
    fun `metadata tags are filtered out`() {
        val lines = LrcParser.parse("[ti:标题]\n[ar:歌手]\n[00:01.00]正文")
        assertEquals(1, lines.size)
        assertEquals("正文", lines[0].text)
    }

    @Test
    fun `empty text lines are skipped and result sorted by time`() {
        val lines = LrcParser.parse("[00:05.00]晚的\n[00:01.00]早的\n[00:03.00]")
        assertEquals(2, lines.size)
        assertEquals("早的", lines[0].text)
        assertEquals("晚的", lines[1].text)
    }

    @Test
    fun `currentLineIndex finds last line at or before position`() {
        val lines = LrcParser.parse("[00:01.00]a\n[00:05.00]b\n[00:09.00]c")
        assertEquals(-1, LrcParser.currentLineIndex(lines, 500))
        assertEquals(0, LrcParser.currentLineIndex(lines, 1_000))
        assertEquals(0, LrcParser.currentLineIndex(lines, 4_999))
        assertEquals(1, LrcParser.currentLineIndex(lines, 5_000))
        assertEquals(2, LrcParser.currentLineIndex(lines, 999_999))
    }
}
