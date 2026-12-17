package app.slabless.data.cards

import app.slabless.data.db.SlablessDatabase
import app.slabless.data.db.entity.CardLanguage
import app.slabless.data.db.entity.CardNameEntity
import app.slabless.data.remote.TcgdexLanguages
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import retrofit2.HttpException

/** Cards' names as printed in other languages (`card_names`): fetched once per card and language, then kept. */
@Singleton
class CardNames @Inject constructor(
    private val db: SlablessDatabase,
    private val languages: TcgdexLanguages,
) {
    private val dao = db.cardNameDao()

    /** Stores [cardId]'s name in [language] if it isn't known yet. False when it couldn't be asked (offline). */
    suspend fun ensure(cardId: String, language: CardLanguage): Boolean {
        if (language == CardLanguage.ENGLISH || dao.get(cardId, language) != null) return true
        val name = try {
            languages.of(language).card(cardId).name
        } catch (e: IOException) {
            return false
        } catch (e: HttpException) {
            if (e.code() != 404) return false
            "" // not listed in that language
        }
        remember(language, mapOf(cardId to name))
        return true
    }

    suspend fun remember(language: CardLanguage, names: Map<String, String>) =
        dao.upsertAll(names.map { (id, name) -> CardNameEntity(id, language, name) })

    /** Names of owned copies added while offline; stops at the first one that can't be asked. */
    suspend fun fillMissing(limit: Int = MAX_PER_RUN) {
        for (m in dao.missing(limit)) if (!ensure(m.cardId, m.language)) return
    }

    private companion object {
        const val MAX_PER_RUN = 50
    }
}
