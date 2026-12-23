package app.heywatchlist.core

import kotlinx.coroutines.CompletableDeferred

/**
 * Watchlist simulée pour les tests, comme le cœur : une liste en mémoire dont
 * [add], [remove] et [setWatched] écrivent sans réseau (entrée en attente) et
 * que [refresh] « envoie » (plus en attente). [failure] fait échouer
 * l'opération suivante ; [offline] : le serveur ne répond pas, les changements
 * attendent ; [rejectOnSync] : le serveur refuse les changements en attente à
 * la prochaine synchronisation ; [syncGate] : la synchronisation attend qu'on
 * le libère (un envoi lent).
 */
class FakeWatchlistGateway : WatchlistGateway {
    var stored = mutableListOf<WatchlistEntry>()
    var offline = false
    var rejectOnSync = false
    var syncGate: CompletableDeferred<Unit>? = null
    var failure: WatchlistFailure? = null
    val calls = mutableListOf<String>()

    private fun snapshot(rejected: Boolean = false) = WatchlistSnapshot(stored.toList(), offline, rejected)

    private fun failIfAsked() {
        failure?.let {
            failure = null
            throw WatchlistFailureException(it)
        }
    }

    override suspend fun entries(): List<WatchlistEntry> {
        calls += "entries"
        return stored.toList()
    }

    override suspend fun refresh(): WatchlistSnapshot {
        calls += "refresh"
        syncGate?.await()
        failIfAsked()
        if (rejectOnSync) {
            rejectOnSync = false
            stored.removeAll { it.pending }
            return snapshot(rejected = true)
        }
        if (!offline) stored.replaceAll { it.copy(pending = false) }
        return snapshot()
    }

    override suspend fun add(title: Title, seasons: List<Int>?): WatchlistSnapshot {
        calls += "add ${title.key} $seasons"
        failIfAsked()
        stored.removeAll { it.key == title.key }
        stored.add(0, entryOf(title.id, title.kind, seasons = seasons, pending = true))
        return snapshot()
    }

    override suspend fun remove(kind: MediaKind, id: Long): WatchlistSnapshot {
        calls += "remove ${kind.name}-$id"
        failIfAsked()
        stored.removeAll { it.kind == kind && it.id == id }
        return snapshot()
    }

    override suspend fun setWatched(title: Title, watched: Boolean): WatchlistSnapshot {
        calls += "watched ${title.key} $watched"
        failIfAsked()
        val known = stored.firstOrNull { it.key == title.key }
        stored.removeAll { it.key == title.key }
        val entry = known ?: entryOf(title.id, title.kind, state = null)
        stored.add(entry.copy(watchedAt = if (watched) 1_800_000_100L else null, pending = true))
        return snapshot()
    }

    override suspend fun markSeasonsSeen(id: Long): WatchlistSnapshot {
        calls += "seen Tv-$id"
        failIfAsked()
        stored.replaceAll { entry ->
            val progress = entry.seasonProgress
            if (entry.kind != MediaKind.Tv || entry.id != id || progress == null) entry else entry.copy(seasonProgress = progress.copy(seen = progress.onPlex))
        }
        return snapshot()
    }
}

fun entryOf(
    id: Long,
    kind: MediaKind = MediaKind.Movie,
    state: RequestState? = RequestState.Requested,
    seasons: List<Int>? = null,
    pending: Boolean = false,
    refusalReason: String? = null,
    watchedAt: Long? = null,
) = WatchlistEntry(
    kind = kind,
    id = id,
    title = "Titre $id",
    year = 2024,
    posterUrl = null,
    seasons = seasons,
    addedAt = 1_800_000_000L,
    state = state,
    refusalReason = refusalReason,
    pending = pending,
    watchedAt = watchedAt,
)
