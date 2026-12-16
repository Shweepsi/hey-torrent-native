package app.heywatchlist.ui.watchlist

/**
 * Saisons cochées à l'ouverture du choix : celles de l'entrée, ou toutes quand
 * l'entrée n'en a pas encore (ancienne « série entière », pas encore figée par
 * le serveur).
 */
internal fun initialSeasons(initial: List<Int>?, choices: List<Int>): Set<Int> = initial?.toSet() ?: choices.toSet()

/** « Tout cocher » / « Tout décocher » : vide si tout est coché, sinon tout. */
internal fun toggleAll(chosen: Set<Int>, choices: List<Int>): Set<Int> =
    if (allChosen(chosen, choices)) emptySet() else choices.toSet()

/** Toutes les saisons proposées sont cochées. */
internal fun allChosen(chosen: Set<Int>, choices: List<Int>): Boolean = choices.isNotEmpty() && chosen.containsAll(choices)
