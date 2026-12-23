package se.pontus.glimt

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedReader
import java.io.StringReader

/** Körs vid varje bygge: fel i spellistan eller undertexterna stoppar bygget innan det når TV:n. */
class ParsingTest {

    @Test
    fun languagePrefixInTitle() {
        assertEquals("AR", titlePrefix("AR - Film"))
        assertEquals("TR", titlePrefix("|TR| Film"))
        assertEquals("SE", titlePrefix("SE: Jordskott"))
        assertNull(titlePrefix("Alien (1979)"))
        assertNull(titlePrefix("The Matrix"))
    }

    @Test
    fun yearFromTitle() {
        assertEquals(1979, yearOf("Alien (1979)"))
        assertEquals(0, yearOf("Alien"))
    }

    @Test
    fun m3uSortsMoviesSeriesAndLive() {
        val m3u = """
            #EXTM3U
            #EXTINF:-1 tvg-logo="http://x/a.jpg" group-title="VOD | Action",Alien (1979)
            http://host/movie/u/p/1.mkv
            #EXTINF:-1 group-title="Serier | Drama",Silo S01 E02
            http://host/series/u/p/2.mkv
            #EXTINF:-1 group-title="Serier | Drama",Silo S01 E01
            http://host/series/u/p/3.mkv
            #EXTINF:-1 group-title="SE | Sport",SVT1 HD
            http://host/live/u/p/4.ts
        """.trimIndent()
        val lib = M3u.parse(BufferedReader(StringReader(m3u)))
        assertEquals(1, lib.allMovies.size)
        assertEquals("Alien (1979)", lib.allMovies.first().title)
        assertEquals(1, lib.allSeries.size)
        val eps = lib.allSeries.first().episodes
        assertEquals(2, eps.size)
        assertTrue(eps.all { it.season == 1 })
        assertEquals(1, lib.live.values.sumOf { it.size })
    }

    @Test
    fun srtWithCommaAndDot() {
        val srt = "1\r\n00:00:01,500 --> 00:00:03,000\r\nHej!\r\n\r\n2\n00:01:00.000 --> 00:01:02.250\nRad ett\nRad två\n"
        val cues = Srt.parse(srt)
        assertEquals(2, cues.size)
        assertEquals(1_500L, cues[0].start)
        assertEquals(3_000L, cues[0].end)
        assertEquals("Hej!", cues[0].text)
        assertEquals(62_250L, cues[1].end)
        assertTrue(cues[1].text.contains("Rad två"))
    }

    @Test
    fun subtitleQueryCleansTitle() {
        val (title, year) = Subtitles.clean("SE - Alien (1979) 4K")
        assertTrue(title, title.contains("Alien"))
        assertEquals(1979, year)
    }
}
