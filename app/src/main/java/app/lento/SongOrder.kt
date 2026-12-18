package app.lento

import java.text.Collator
import java.util.Locale

enum class SongOrder(val label: String) {
    TITLE("Por nombre"),
    ARTIST("Por artista"),
    NEWEST("Últimas agregadas"),
    CUSTOM("A mi manera"),
}

/** [custom] son los ids en el orden que eligió el usuario; las canciones nuevas van al final. */
fun List<Song>.inOrder(order: SongOrder, custom: List<String>): List<Song> {
    // MediaStore no acepta orden por idioma, así que se ordena acá (Á junto a A, Ñ después de N).
    val collator = Collator.getInstance(Locale.forLanguageTag("es"))
    val byTitle = sortedWith { a, b -> collator.compare(a.title, b.title) }
    return when (order) {
        SongOrder.TITLE -> byTitle
        SongOrder.ARTIST -> byTitle.sortedWith { a, b ->
            compareValues(a.artist == UNKNOWN_ARTIST, b.artist == UNKNOWN_ARTIST).takeIf { it != 0 } ?: collator.compare(a.artist, b.artist)
        }
        SongOrder.NEWEST -> byTitle.sortedByDescending { it.addedAt }
        SongOrder.CUSTOM -> {
            val places = custom.withIndex().associate { (i, id) -> id to i }
            byTitle.sortedBy { places[it.id] ?: Int.MAX_VALUE }
        }
    }
}

/** Pone [moved] en su orden nuevo sin correr de lugar a las que no están a la vista (ocultas o borradas). */
fun mergeOrder(all: List<String>, moved: List<String>): List<String> {
    val set = moved.toSet()
    val next = moved.iterator()
    return all.map { if (it in set) next.next() else it }
}
