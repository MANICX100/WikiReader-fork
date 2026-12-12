package org.nsh07.wikireader

import android.os.Debug
import android.os.SystemClock
import android.util.Log
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import org.junit.Assert.assertEquals
import org.junit.Test
import org.nsh07.wikireader.parser.buildRefList
import org.nsh07.wikireader.parser.cleanUpWikitext
import org.nsh07.wikireader.parser.parseArticleSection

class ArticleParserTest {
    @Test
    fun articleSections() {
        val colors = lightColorScheme()
        val typography = Typography()
        val prose = "The [[Earth|planet]] orbits the '''Sun''' in the [[Solar System]]. " +
            "Surface water and the atmosphere support life. 地球 is its Japanese name.\n"
        val markup = "<ref name=\"source\">Example</ref> A [[link]]<ref name=\"source\"/> " +
            "<small>note</small> and <sup>2</sup>\n* [[Example|item]]\n"
        val samples = mapOf(
            "short" to prose,
            "prose" to prose.repeat(100),
            "markup" to markup.repeat(100),
            "blocks" to ("{{Infobox planet|name=Earth}}\n" + prose +
                "[[File:Earth.jpg|thumb|Earth]]\n{|\n|-\n| cell\n|}\n" +
                "<gallery>Earth.png</gallery>\n<math display=\"block\">x</math>\n").repeat(25)
        )
        for ((name, source) in samples) {
            val times = LongArray(9)
            val bytes = LongArray(9)
            var expected = emptyList<String>()
            repeat(3 + times.size) { iteration ->
                val before = allocated()
                val start = SystemClock.elapsedRealtimeNanos()
                val text = cleanUpWikitext(source)
                val result = text.parseArticleSection(colors, typography, {}, 16, text.buildRefList(), {})
                val duration = SystemClock.elapsedRealtimeNanos() - start
                val delta = allocated() - before
                val output = result.map { it.text }
                if (iteration == 0) expected = output
                assertEquals(expected, output)
                if (iteration >= 3) {
                    times[iteration - 3] = duration
                    bytes[iteration - 3] = delta
                }
            }
            Log.i("WikiPerf", "$name digest=${expected.hashCode()} ns=${times.sorted()[4]} " +
                "allocated=${bytes.sorted()[4]} pssKiB=${Debug.getPss()}")
        }
    }

    private fun allocated() = Debug.getRuntimeStat("art.gc.bytes-allocated").toLong()
}
