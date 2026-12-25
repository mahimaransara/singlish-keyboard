package lk.singlish.keyboard

import android.app.AlertDialog
import android.os.Bundle

/** Shows how to type each Sinhala letter, read from the same rules the keyboard uses. */
class GuideActivity : Screen() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val engine = KeyboardService.loadEngine(this)
        fun lines(pairs: List<Pair<String, String>>) = pairs.groupBy({ it.first }, { it.second })
            .map { (letter, keys) -> "$letter    ${keys.joinToString(",  ")}" }.joinToString("\n")
        page(R.string.guide) {
            for ((title, body) in listOf(
                R.string.examples_title to getString(R.string.examples),
                R.string.vowels to lines(engine.vowels.map { (k, v) -> v.letter to k }),
                R.string.consonants to lines(engine.consonants.map { (k, c) -> c to k + "a" }),
                R.string.marks to lines(engine.marks.map { (k, m) -> m to k }),
            )) {
                heading(title)
                card { add(text(body, 18f).apply { setLineSpacing(0f, 1.3f); setPadding(px(16), px(10), px(16), px(10)) }) }
            }
        }
    }
}

class AboutActivity : Screen() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        page(R.string.about) {
            card {
                add(text(getString(R.string.app_name), 20f, bold = true).apply { setPadding(px(16), px(10), px(16), 0) })
                val version = packageManager.getPackageInfo(packageName, 0).versionName
                add(text("${getString(R.string.version)} $version", 14f, faint = true).apply { setPadding(px(16), 0, px(16), px(10)) })
                link(getString(R.string.copyright), MAKER.removePrefix("https://")) { openMaker() }
                link(R.string.source_code, R.string.source_note) { browse(SOURCE) }
            }
            heading(R.string.privacy_title)
            card {
                add(text(getString(R.string.privacy)).apply { setPadding(px(16), px(10), px(16), px(10)) })
                link(getString(R.string.privacy_policy), PRIVACY.removePrefix("https://")) { browse(PRIVACY) }
            }
            heading(R.string.licences)
            card {
                for ((name, file) in listOf("Yaldevi" to "yaldevi", "Abhaya Libre" to "abhayalibre", "Gemunu Libre" to "gemunulibre", "Unicode emoji list" to "unicode")) {
                    link(name, if (file == "unicode") "Unicode License 3.0" else "SIL Open Font License 1.1") {
                        val licence = assets.open("licences/$file.txt").use { it.readBytes().decodeToString() }
                        AlertDialog.Builder(this@AboutActivity).setTitle(name).setMessage(licence).setPositiveButton(R.string.close, null).show()
                    }
                }
            }
        }
    }
}
