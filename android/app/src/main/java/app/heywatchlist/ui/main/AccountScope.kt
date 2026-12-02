package app.heywatchlist.ui.main

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner

/**
 * Range les ViewModels des onglets (Découvrir, watchlist, pile des fiches) pour
 * un seul compte dans un seul mode : un autre compte, ou le même associé ou
 * dissocié, efface les précédents et repart d'écrans neufs. Gardé au niveau de
 * l'activité : une rotation ne perd rien.
 */
class AccountScope : ViewModel() {
    private var key: String? = null
    private var store = ViewModelStore()

    /** Propriétaire des ViewModels de `key` (compte et mode). */
    fun owner(key: String): ViewModelStoreOwner {
        if (this.key != key) {
            store.clear()
            store = ViewModelStore()
            this.key = key
        }
        val current = store
        return object : ViewModelStoreOwner {
            override val viewModelStore: ViewModelStore = current
        }
    }

    override fun onCleared() {
        store.clear()
    }
}
