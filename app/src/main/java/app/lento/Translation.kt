package app.lento

import android.content.Context
import com.google.android.gms.tasks.Task
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.languageid.LanguageIdentification
import com.google.mlkit.nl.languageid.LanguageIdentificationOptions
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import org.json.JSONArray
import java.io.File
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

sealed interface TranslationState {
    data object Off : TranslationState
    data object Working : TranslationState

    /** Bajando el traductor de ese idioma: pasa una sola vez. */
    data class Downloading(val language: String) : TranslationState

    /** Una traducción por línea de la letra; null en las que no hace falta (vacías o ya en tu idioma). */
    data class Ready(val lines: List<String?>, val from: String) : TranslationState

    /** La letra ya está en tu idioma. */
    data class Same(val language: String) : TranslationState
    data class Failed(val message: String) : TranslationState
}

/**
 * Traduce letras con el traductor de Google que corre en el mismo celular (ML Kit): la letra no se
 * manda a ningún lado. Cada idioma se baja una vez (unos 30 MB) y después funciona sin internet.
 */
class LyricsTranslator(context: Context) {
    private val dir = File(context.filesDir, "traducciones").apply { mkdirs() }
    private val identifier = LanguageIdentification.getClient(
        LanguageIdentificationOptions.Builder().setConfidenceThreshold(0.4f).build(),
    )

    /** Siempre al español, como el resto de la app, aunque el celular esté en otro idioma. */
    val target: String = TranslateLanguage.SPANISH

    private fun fileOf(song: Song, lyrics: Lyrics) = File(dir, "${song.uri.lastPathSegment}_${lyrics.text.hashCode()}_$target.json")

    suspend fun translate(song: Song, lyrics: Lyrics, onState: (TranslationState) -> Unit): TranslationState {
        val texts = lyrics.lines.map { it.text.trim() }
        fileOf(song, lyrics).takeIf { it.exists() }?.let { file ->
            runCatching {
                val array = JSONArray(file.readText())
                val lines = List(array.length() - 1) { if (array.isNull(it + 1)) null else array.getString(it + 1) }
                if (lines.size == texts.size) return TranslationState.Ready(lines, array.getString(0))
            }
        }
        onState(TranslationState.Working)

        // Se averigua el idioma de cada línea: hay canciones que mezclan, como el spanglish.
        val languages = texts.map { if (it.length < 3) null else identifier.identifyLanguage(it).await().takeIf { l -> l != "und" } }
        val counts = languages.filterNotNull().groupingBy { TranslateLanguage.fromLanguageTag(it) ?: it }.eachCount()
        val main = counts.maxByOrNull { it.value }?.key
            ?: identifier.identifyLanguage(texts.joinToString("\n")).await().takeIf { it != "und" }
            ?: return TranslationState.Failed("No pude darme cuenta en qué idioma está la letra.")
        val source = TranslateLanguage.fromLanguageTag(main)
            ?: return TranslationState.Failed("Todavía no se puede traducir desde ${languageName(main)}.")
        if (source == target) return TranslationState.Same(languageName(target))

        val translator = Translation.getClient(TranslatorOptions.Builder().setSourceLanguage(source).setTargetLanguage(target).build())
        try {
            onState(TranslationState.Downloading(languageName(source)))
            try {
                translator.downloadModelIfNeeded(DownloadConditions.Builder().build()).await()
            } catch (e: Exception) {
                return TranslationState.Failed("No se pudo bajar el traductor. Fijate si tenés internet y probá de nuevo.")
            }
            onState(TranslationState.Working)
            val done = HashMap<String, String>()
            val lines = texts.mapIndexed { i, text ->
                val language = languages[i]?.let { TranslateLanguage.fromLanguageTag(it) ?: it }
                when {
                    text.isEmpty() || language == target -> null
                    // Las repetidas (los estribillos) se traducen una vez.
                    else -> done.getOrPut(text) { translator.translate(text).await() }
                        .takeIf { !it.equals(text, ignoreCase = true) }
                }
            }
            runCatching {
                fileOf(song, lyrics).writeText(JSONArray(listOf(languageName(source)) + lines).toString())
            }
            return TranslationState.Ready(lines, languageName(source))
        } catch (e: Exception) {
            return TranslationState.Failed("No se pudo traducir la letra.")
        } finally {
            translator.close()
        }
    }

    private fun languageName(code: String): String =
        Locale.forLanguageTag(code).getDisplayLanguage(SPANISH).ifEmpty { code }.lowercase()
}

private val SPANISH: Locale = Locale.forLanguageTag("es")

private suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { cont ->
    addOnSuccessListener { cont.resume(it) }
    addOnFailureListener { cont.resumeWithException(it) }
    addOnCanceledListener { cont.cancel() }
}
