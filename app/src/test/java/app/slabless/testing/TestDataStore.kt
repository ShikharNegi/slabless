package app.slabless.testing

import androidx.datastore.core.DataStore
import androidx.datastore.core.okio.OkioStorage
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.PreferencesSerializer
import java.io.File
import kotlinx.coroutines.CoroutineScope
import okio.FileSystem
import okio.Path.Companion.toOkioPath

/**
 * A real file-backed DataStore in a temp folder, bound to the test's coroutine scope. Okio's storage, because in
 * JVM tests the usual one can't replace its file on Windows.
 */
fun testPreferencesDataStore(dir: File, scope: CoroutineScope): DataStore<Preferences> =
    PreferenceDataStoreFactory.create(
        storage = OkioStorage(FileSystem.SYSTEM, PreferencesSerializer) { File(dir, "test.preferences_pb").toOkioPath() },
        scope = scope,
    )
