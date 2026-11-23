package app.slabless.data.collection

import app.slabless.data.db.entity.CollectionItemEntity
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class RemovedCopy(val item: CollectionItemEntity, val cardName: String)

/**
 * Remembers the last removed copy so the Collection screen can offer "Undo" after the user
 * removed it on the detail screen. App-wide singleton; nothing is persisted.
 */
@Singleton
class RecentlyRemoved @Inject constructor() {
    private val _removed = MutableStateFlow<RemovedCopy?>(null)
    val removed: StateFlow<RemovedCopy?> = _removed.asStateFlow()

    fun set(copy: RemovedCopy) { _removed.value = copy }

    /** Clears only if [copy] is still the latest (a newer removal must keep its Undo). */
    fun clear(copy: RemovedCopy) { _removed.compareAndSet(copy, null) }
}
