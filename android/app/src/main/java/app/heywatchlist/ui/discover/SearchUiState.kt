package app.heywatchlist.ui.discover

import app.heywatchlist.core.CatalogFailure
import app.heywatchlist.core.Genre
import app.heywatchlist.core.Title

/** Ce que montre la liste de résultats. */
sealed interface SearchState {
    /** Rien de saisi. */
    data object Idle : SearchState

    /** Première page en cours de lecture (squelettes). */
    data object Loading : SearchState

    /**
     * [nextPage] : page à lire au défilement, `null` à la dernière. [moreFailure] :
     * la lecture de la page suivante a échoué (on propose de réessayer).
     * [byAssistant] : titres proposés par Claude (recherche avec l'IA, une page).
     */
    data class Results(
        val titles: List<Title>,
        val nextPage: Int?,
        val loadingMore: Boolean = false,
        val moreFailure: CatalogFailure? = null,
        val byAssistant: Boolean = false,
    ) : SearchState

    data class Failed(val failure: CatalogFailure) : SearchState
}

/** Genres de films, proposés tant que rien n'est saisi. */
sealed interface GenresState {
    data object Loading : GenresState

    data class Loaded(val genres: List<Genre>) : GenresState

    data class Failed(val failure: CatalogFailure) : GenresState
}

/** [query] : la requête en cours, telle que saisie. [asked] : elle est partie chez Claude (recherche avec l'IA). */
data class SearchUiState(
    val query: String = "",
    val state: SearchState = SearchState.Idle,
    val asked: Boolean = false,
    val genres: GenresState = GenresState.Loading,
)
