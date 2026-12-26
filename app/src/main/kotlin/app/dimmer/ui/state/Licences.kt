package app.dimmer.ui.state

import android.content.res.AssetManager

/** A licence text that has to come with the app, as paragraphs. */
data class Licence(val covers: String, val paragraphs: List<String>)

/** Everything built into the app whose licence asks for its text to be passed on. The files are the originals. */
enum class LicenceFile(val covers: String, val file: String) {
    FONT("Google Sans Flex", "google-sans-flex.txt"),
    APACHE("AndroidX, Kotlin, JetBrains annotations, Okio, Guava, JSpecify and Material icons", "apache-2.0.txt"),
    PROTOBUF("Protocol Buffers", "protobuf.txt"),
    THREETEN("ThreeTen, part of Kotlin", "threetenbp.txt"),
}

fun readLicences(assets: AssetManager): List<Licence> = LicenceFile.entries.map { licence ->
    val text = assets.open("licenses/${licence.file}").bufferedReader().use { it.readText() }
    Licence(licence.covers, paragraphsOf(text))
}

/** The originals break their lines for a wide window. This joins them again, and leaves out ruled lines. */
fun paragraphsOf(text: String): List<String> {
    val paragraphs = mutableListOf<String>()
    var before: String? = null
    for (line in text.lines().map(String::trim)) {
        if (line.all { it == '-' }) {
            before = null
            continue
        }
        // A line with room left for the next word was ended on purpose.
        val newParagraph = before == null || line.startsWith("* ") ||
            before.length + 1 + line.substringBefore(' ').length <= FULL_LINE
        if (newParagraph) paragraphs += line else paragraphs[paragraphs.lastIndex] += " $line"
        before = line
    }
    return paragraphs
}

private const val FULL_LINE = 55
