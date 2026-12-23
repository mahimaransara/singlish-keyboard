package lk.singlish.keyboard

import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class EngineTest {
    private val engine = SinglishEngine(File("src/main/assets/singlish_rules.json").readText())

    @Test
    fun sharedWordList() {
        val rows = File("src/test/resources/singlish_tests.tsv").readLines().drop(1).filter { it.isNotBlank() }
        val wrong = rows.mapNotNull { row ->
            val (keys, want) = row.split("\t")
            val got = keys.split(" ").joinToString(" ") { engine.convertWord(it) }
            if (got == want) null else "$keys: want $want, got $got"
        }
        assertEquals(emptyList<String>(), wrong)
    }

    @Test
    fun everyLetterKeyTypesSinhala() {
        val dead = (('a'..'z') + ('A'..'Z')).filter { key -> engine.convertWord(key.toString()).any { it.code < 0x0D80 } }
        assertEquals(emptyList<Char>(), dead)
    }
}
