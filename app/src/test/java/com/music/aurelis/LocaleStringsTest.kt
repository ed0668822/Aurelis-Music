// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis

import com.music.aurelis.ui.components.SUPPORTED_LANGUAGES
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import org.w3c.dom.Document
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Every language the app offers must translate every key in values/strings.xml. A missing key
 * doesn't crash, it silently falls back to English mid-screen, so this catches it at test time.
 */
@RunWith(Parameterized::class)
class LocaleStringsTest(private val tag: String) {

    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun locales(): List<String> = SUPPORTED_LANGUAGES.map { it.tag }.filter { it != "en" }

        private val resDir: File by lazy {
            val projectRoot = File(".").canonicalFile
            if (File(projectRoot, "app/src/main/res").exists()) {
                File(projectRoot, "app/src/main/res")
            } else {
                File(projectRoot, "src/main/res")
            }
        }

        private fun parse(file: File): Document =
            DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)

        /** Keys that need translating: `translatable="false"` entries are excluded. */
        private fun translatableKeys(doc: Document): Set<String> {
            val keys = mutableSetOf<String>()
            for (tagName in listOf("string", "plurals", "string-array")) {
                val nodes = doc.getElementsByTagName(tagName)
                for (i in 0 until nodes.length) {
                    val element = nodes.item(i) as Element
                    if (element.getAttribute("translatable") == "false") continue
                    val name = element.getAttribute("name")
                    if (name.isNotEmpty()) keys.add(name)
                }
            }
            return keys
        }

        private val baseKeys: Set<String> by lazy {
            translatableKeys(parse(File(resDir, "values/strings.xml")))
        }

        /**
         * App language tags are BCP-47 (`zh-CN` / `zh-TW`) while Android
         * resource directories use `-r` regions (`values-zh`, `values-zh-rTW`).
         * Mirrors what Android resolves at runtime: Simplified is the bare
         * `zh` catalogue, Traditional is `zh-rTW`.
         */
        internal fun tagToQualifier(tag: String): String = when (tag) {
            "zh-CN" -> "zh"
            "zh-TW" -> "zh-rTW"
            else -> tag
        }
    }

    @Test
    fun strings_haveNoDuplicateDefinitionsAcrossFiles() {
        val qualifier = tagToQualifier(tag)
        val directory = File(resDir, "values-$qualifier")
        val definitions = mutableMapOf<String, MutableList<String>>()
        directory.listFiles { file -> file.isFile && file.extension == "xml" }.orEmpty().forEach { file ->
            val doc = parse(file)
            for (type in listOf("string", "plurals", "string-array")) {
                val nodes = doc.getElementsByTagName(type)
                for (i in 0 until nodes.length) {
                    val element = nodes.item(i) as Element
                    val name = element.getAttribute("name")
                    if (name.isNotEmpty()) {
                        val resourceType = if (type == "string-array") "array" else type
                        definitions.getOrPut("$resourceType/$name") { mutableListOf() }.add(file.name)
                    }
                }
            }
        }
        val duplicates = definitions.filterValues { it.size > 1 }
        assertTrue("values-$qualifier contains duplicate resource definitions: $duplicates", duplicates.isEmpty())
    }

    @Test
    fun intelligenceStudio_isTranslatedWithMatchingFormats() {
        val files = listOf("strings_intelligence_studio.xml", "strings_intelligence_studio_v2.xml",
            "strings_intelligence_bundled.xml", "studio_memory.xml", "studio_model.xml",
            "studio_mix_model.xml", "studio_live_resources.xml", "studio_refinement.xml", "connection_diagnostics.xml")
        val qualifier = tagToQualifier(tag)
        val qualifiers = setOf(qualifier) +
            if (qualifier == "zh-rTW") setOf("zh-rHK", "b+zh+Hant") else emptySet()
        val placeholders = Regex("%[0-9]+\\$[a-z]")
        fun formats(document: Document, keys: Set<String>): Map<String, Set<String>> {
            val nodes = document.getElementsByTagName("string")
            return (0 until nodes.length).map { index -> nodes.item(index) as Element }
                .filter { it.getAttribute("name") in keys }
                .associate { element ->
                    element.getAttribute("name") to placeholders.findAll(element.textContent).map { it.value }.toSet()
                }
        }
        for (file in files) {
            val base = parse(File(resDir, "values/$file"))
            val keys = translatableKeys(base)
            for (locale in qualifiers) {
                val localeFile = File(resDir, "values-$locale/$file")
                assertTrue("Missing Intelligence translations for $locale/$file", localeFile.isFile)
                val localized = parse(localeFile)
                val missing = keys - translatableKeys(localized)
                assertTrue("Intelligence keys missing for $locale/$file: $missing", missing.isEmpty())
                assertTrue("Intelligence placeholders differ for $locale/$file",
                    formats(base, keys) == formats(localized, keys))
            }
        }
    }

    @Test
    fun localMusic_hasRequiredResourcesInEveryPackagedLocale() {
        val required = setOf(
            "local_music", "song_count_plural", "storage_required_read",
            "local_music_allow_access", "local_music_loading", "play", "shuffle",
            "sort_music", "songs", "artists", "albums", "playlists", "folders",
            "new_playlist", "no_local_albums", "no_local_folders", "no_tracks_here",
            "sort_title_ascending", "sort_title_descending", "sort_date_added",
            "sort_date_modified", "nothing_matches",
        )
        // Include additional Android locale aliases even when the language picker
        // uses the canonical qualifier, especially the Traditional Chinese variants.
        val qualifiers = setOf(tagToQualifier(tag)) +
            if (tagToQualifier(tag) == "zh-rTW") setOf("zh-rHK", "b+zh+Hant") else emptySet()
        for (qualifier in qualifiers) {
            val localeFile = File(resDir, "values-$qualifier/strings.xml")
            assertTrue("Missing Local Music catalogue for $qualifier", localeFile.isFile)
            val missing = required - translatableKeys(parse(localeFile))
            assertTrue("Local Music missing keys for $qualifier: $missing", missing.isEmpty())
        }
    }

    @Test
    fun strings_containsAllBaseKeys() {
        val qualifier = tagToQualifier(tag)
        val localeFile = File(resDir, "values-$qualifier/strings.xml")
        assertTrue("values-$qualifier/strings.xml must exist (for language tag $tag)", localeFile.exists())

        val missingKeys = baseKeys - translatableKeys(parse(localeFile))
        assertTrue(
            "values-$qualifier/strings.xml (language $tag) is missing ${missingKeys.size} keys from values/strings.xml: $missingKeys",
            missingKeys.isEmpty(),
        )
    }
}
