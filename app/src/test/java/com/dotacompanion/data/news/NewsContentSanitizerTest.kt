package com.dotacompanion.data.news

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NewsContentSanitizerTest {

    @Test
    fun `toHtml expands Steam image placeholders and converts BBCode`() {
        val raw = "[img]{STEAM_CLAN_IMAGE}/3703047/banner.png[/img]\n[b]Patch 7.38[/b]"
        val html = NewsContentSanitizer.toHtml(raw)
        assertTrue(html.contains("https://clan.akamai.steamstatic.com/images/3703047/banner.png"))
        assertTrue(html.contains("<b>Patch 7.38</b>"))
    }

    @Test
    fun `extractFirstImageUrl finds BBCode or HTML image`() {
        val bb = "[img]{STEAM_CLAN_IMAGE}/1/a.jpg[/img] hello"
        assertEquals(
            "https://clan.akamai.steamstatic.com/images/1/a.jpg",
            NewsContentSanitizer.extractFirstImageUrl(bb),
        )
        val html = """<p><img src="https://cdn.example.com/pic.webp" /></p>"""
        assertEquals(
            "https://cdn.example.com/pic.webp",
            NewsContentSanitizer.extractFirstImageUrl(html),
        )
    }
}
