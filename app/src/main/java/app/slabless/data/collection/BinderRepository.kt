package app.slabless.data.collection

import androidx.room.withTransaction
import app.slabless.data.db.SlablessDatabase
import app.slabless.data.db.entity.BinderColors
import app.slabless.data.db.entity.BinderEntity
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow

/** Why a binder name was refused. */
enum class BinderNameProblem { BLANK, TOO_LONG, TAKEN }

class BinderNameException(val problem: BinderNameProblem) : Exception(problem.name)

@Singleton
class BinderRepository @Inject constructor(
    private val db: SlablessDatabase,
    private val clock: Clock,
) {
    private val dao = db.binderDao()

    fun observe(): Flow<List<BinderEntity>> = dao.observeAll()

    suspend fun all(): List<BinderEntity> = dao.getAll()

    /** Problem with [name] for a binder (other than [exceptId]), or null if it's fine. */
    suspend fun validate(name: String, exceptId: Long? = null): BinderNameProblem? {
        val trimmed = name.trim()
        return when {
            trimmed.isEmpty() -> BinderNameProblem.BLANK
            trimmed.length > MAX_NAME -> BinderNameProblem.TOO_LONG
            dao.findByName(trimmed)?.takeIf { it.id != exceptId } != null -> BinderNameProblem.TAKEN
            else -> null
        }
    }

    suspend fun create(name: String, color: String): Long = db.withTransaction {
        validate(name)?.let { throw BinderNameException(it) }
        dao.insert(
            BinderEntity(
                name = name.trim(),
                color = color.takeIf(BinderColors::isValid) ?: BinderColors.DEFAULT,
                sortOrder = dao.maxSortOrder() + 1,
                createdAt = clock.millis(),
            ),
        )
    }

    suspend fun update(id: Long, name: String, color: String) = db.withTransaction {
        val binder = dao.getById(id) ?: return@withTransaction
        validate(name, exceptId = id)?.let { throw BinderNameException(it) }
        dao.update(binder.copy(name = name.trim(), color = color.takeIf(BinderColors::isValid) ?: binder.color))
    }

    /** Shows [cardId] on the binder's tile; null = automatic (its most valuable card). */
    suspend fun setCover(id: Long, cardId: String?) = dao.setCover(id, cardId)

    /** Deletes the binder; its copies become Unsorted. */
    suspend fun delete(id: Long) = dao.delete(id)

    /** Moves a binder one place up (-1) or down (+1) in the list. */
    suspend fun move(id: Long, direction: Int) = db.withTransaction {
        val list = dao.getAll().toMutableList()
        val from = list.indexOfFirst { it.id == id }
        val to = from + direction
        if (from < 0 || to !in list.indices) return@withTransaction
        list.add(to, list.removeAt(from))
        dao.updateAll(list.mapIndexed { index, b -> b.copy(sortOrder = index) })
    }

    companion object {
        const val MAX_NAME = 40
    }
}
