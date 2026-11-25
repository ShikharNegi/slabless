package app.slabless.ui.components

import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow

/**
 * Short confirmations shown by the app shell, so they survive the screen that posted them
 * closing (e.g. "Added 5 cards" after the scan screens are gone). App-wide singleton.
 */
@Singleton
class AppMessages @Inject constructor() {
    private val channel = Channel<String>(Channel.BUFFERED)
    val messages: Flow<String> = channel.receiveAsFlow()

    fun post(message: String) {
        channel.trySend(message)
    }
}
