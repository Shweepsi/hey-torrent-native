package app.heywatchlist.ui.discover

import app.heywatchlist.core.CatalogFailure
import app.heywatchlist.core.PlexLinks
import app.heywatchlist.core.SeasonDetail
import app.heywatchlist.core.Title
import app.heywatchlist.core.TitleDetail

/** État de la fiche d'un titre. [preview] vient de la liste d'où on arrive : elle s'affiche tout de suite. */
sealed interface DetailUiState {
    val preview: Title

    /**
     * Titre dont la fiche montre les images, du début à la fin de la visite : celui de la liste.
     * Passer aux images plus grandes de la fiche les rechargeait et les faisait clignoter.
     */
    val artwork: Title get() = preview

    data class Loading(override val preview: Title) : DetailUiState

    data class Failed(override val preview: Title, val failure: CatalogFailure) : DetailUiState

    /**
     * [expandedSeason] : saison dont on voit les épisodes. [seasons] garde les
     * épisodes déjà lus, par numéro de saison. [plexLink] : lien qui ouvre le
     * titre dans Plex, lu avec la fiche pour un titre présent sur Plex.
     * [opened] : le titre de la liste d'où on arrive.
     */
    data class Loaded(
        val detail: TitleDetail,
        val expandedSeason: Int? = null,
        val seasons: Map<Int, SeasonState> = emptyMap(),
        val plexLink: PlexLinks? = null,
        val opened: Title = detail.summary,
    ) : DetailUiState {
        override val preview: Title get() = detail.summary
        override val artwork: Title get() = opened
    }
}

/** État des épisodes d'une saison. */
sealed interface SeasonState {
    data object Loading : SeasonState

    data class Loaded(val season: SeasonDetail) : SeasonState

    data class Failed(val failure: CatalogFailure) : SeasonState
}
