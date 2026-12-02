package app.heywatchlist.admin

import java.text.Normalizer
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import uniffi.heywatchlist_core.Download
import uniffi.heywatchlist_core.MediaType

/** Filtre Tout / Films / Séries du suivi. */
enum class DownloadKind { All, Movies, Series }

/** Groupes des téléchargements terminés, du plus récent au plus ancien. */
enum class DownloadPeriod { Today, ThisWeek, Older }

/** Un groupe de terminés : ses lignes, leur nombre et leur taille totale. */
data class DownloadGroup(val period: DownloadPeriod, val downloads: List<Download>) {
    val totalBytes: Long get() = downloads.sumOf { it.sizeBytes.toLong() }
}

/** Fin du téléchargement, ou à défaut son ajout (qBittorrent ancien), en secondes Unix. */
val Download.finishedAt: Long get() = completedAt ?: addedAt

/** Forme comparable : minuscules, sans accents. */
private fun String.folded(): String =
    Normalizer.normalize(this, Normalizer.Form.NFD).replace(DIACRITICS, "").lowercase()

private val DIACRITICS = Regex("\\p{Mn}+")

/** Le téléchargement passe la recherche (titre ou nom du fichier) et le filtre. */
fun Download.matches(query: String, kind: DownloadKind): Boolean {
    val kindOk = when (kind) {
        DownloadKind.All -> true
        DownloadKind.Movies -> mediaType == MediaType.MOVIE
        DownloadKind.Series -> mediaType == MediaType.TV
    }
    if (!kindOk) return false
    val needle = query.trim().folded()
    return needle.isEmpty() || needle in title.folded() || needle in name.folded()
}

/**
 * Range les terminés par jour de fin, dans le fuseau du téléphone :
 * aujourd'hui, les 6 jours d'avant, puis le reste. Groupes vides omis.
 */
fun groupCompleted(completed: List<Download>, today: LocalDate, zone: ZoneId): List<DownloadGroup> {
    val weekStart = today.minusDays(6)
    return completed
        .sortedByDescending { it.finishedAt }
        .groupBy { download ->
            val day = Instant.ofEpochSecond(download.finishedAt).atZone(zone).toLocalDate()
            when {
                !day.isBefore(today) -> DownloadPeriod.Today
                !day.isBefore(weekStart) -> DownloadPeriod.ThisWeek
                else -> DownloadPeriod.Older
            }
        }
        .map { (period, list) -> DownloadGroup(period, list) }
        .sortedBy { it.period.ordinal }
}

/** Lignes montrées d'un groupe replié : au-delà, « Afficher les N autres ». */
const val GROUP_PREVIEW = 10

/** Lignes visibles d'un groupe : tout aujourd'hui, sinon un aperçu tant qu'il n'est pas déplié. */
fun DownloadGroup.visible(expanded: Boolean): List<Download> =
    if (expanded || period == DownloadPeriod.Today) downloads else downloads.take(GROUP_PREVIEW)
