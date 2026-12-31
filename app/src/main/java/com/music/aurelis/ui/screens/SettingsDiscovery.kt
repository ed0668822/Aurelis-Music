package com.music.aurelis.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import com.music.aurelis.data.stats.ListeningStats
import com.music.aurelis.data.stats.ReplayPeriod
import java.text.Normalizer
import java.time.LocalDate
import kotlinx.coroutines.delay

private val marks = Regex("\\p{M}+")
private val spaces = Regex("[^\\p{L}\\p{N}]+")
internal fun settingsKey(text: String) = Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD)
    .replace(marks, "").replace(spaces, " ").trim()

private val equivalents = listOf(
    "volumen sonido audio loudness volume normalizacion normalization",
    "idioma lenguaje language locale",
    "letras lyrics subtitulos",
    "fuente fuentes tipografia font fonts",
    "tema oscuro dark apariencia appearance theme",
    "almacenamiento cache storage espacio",
    "descarga descargas download downloads offline",
    "reproduccion playback reproducir",
    "ecualizador equalizer eq",
    "bateria battery rendimiento performance",
    "bloqueo lock lockscreen",
    "calidad quality bitrate"
).map { it.split(' ').toSet() }

private fun near(a: String, b: String): Boolean {
    if (a.length < 4 || kotlin.math.abs(a.length - b.length) > 1) return false
    val i = a.indices.firstOrNull { it >= b.length || a[it] != b[it] } ?: return true
    return when {
        a.length > b.length -> a.drop(i + 1) == b.drop(i)
        b.length > a.length -> b.drop(i + 1) == a.drop(i)
        else -> a.drop(i + 1) == b.drop(i + 1) ||
            (i + 1 < a.length && a[i] == b[i + 1] && a[i + 1] == b[i] && a.drop(i + 2) == b.drop(i + 2))
    }
}

internal fun settingsScore(query: String, fields: List<String>): Int {
    if (query.isBlank()) return Int.MAX_VALUE
    val keys = fields.map(::settingsKey)
    if (keys.firstOrNull() == query) return 0
    if (query in keys) return 1
    if (keys.any { query in it }) return 2
    val words = keys.flatMap { it.split(' ') }
    return query.split(' ').maxOf { token ->
        when {
            words.any { it.startsWith(token) } -> 3
            equivalents.any { token in it && words.any(it::contains) } -> 4
            words.any { near(token, it) } -> 5
            else -> Int.MAX_VALUE
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun SettingsSpotlight(label: String, content: @Composable () -> Unit) {
    val requester = remember(label) { BringIntoViewRequester() }
    var lit by remember(label) { mutableStateOf(true) }
    LaunchedEffect(label) {
        withFrameNanos { }
        requester.bringIntoView()
        delay(1600)
        lit = false
    }
    Box(Modifier.fillMaxWidth().bringIntoViewRequester(requester)
        .background(MaterialTheme.colorScheme.primary.copy(alpha = if (lit) 0.14f else 0f))) {
        androidx.compose.foundation.layout.Column { content() }
    }
}

@Composable
internal fun settingsDistinctions(): String? {
    val locale = LocalConfiguration.current.locales[0]
    val labels = androidx.compose.ui.res.stringArrayResource(com.music.aurelis.R.array.settings_listening_badges)
    val today = LocalDate.now()
    val label by produceState<String?>(null, locale, today) {
        try {
            val all = ListeningStats.summary(ReplayPeriod.ALL_TIME, resolveMissingArtistFacts = false)
            val month = ListeningStats.summary(ReplayPeriod.THIS_MONTH, resolveMissingArtistFacts = false)
            val active = (0L..29L).count { (all.dailyMs[today.minusDays(it).toString()] ?: 0L) > 0L }
            val night = all.hourOfDay.filterIndexed { hour, _ -> hour < 5 || hour >= 22 }.sum()
            value = buildList {
                if (active >= 20) add(labels[0])
                if (month.distinctArtists >= 50) add(labels[1])
                if (all.totalMs >= 360_000_000L) add(labels[2])
                if (active >= 7 && night > all.totalMs / 2) add(labels[3])
            }.take(2).joinToString(" · ").ifBlank { null }
        } catch (cancel: kotlinx.coroutines.CancellationException) {
            throw cancel
        } catch (_: Exception) {
            value = null
        }
    }
    return label
}
