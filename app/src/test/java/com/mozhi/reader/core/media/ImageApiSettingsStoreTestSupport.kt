package com.mozhi.reader.core.media

import androidx.datastore.core.okio.OkioStorage
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.PreferencesSerializer
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okio.FileSystem
import okio.Path.Companion.toPath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import com.mozhi.reader.core.security.ApiKeyStore
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify

internal fun inMemoryKeyStore(initial: Map<String, String> = emptyMap()): ApiKeyStore {
    val values = initial.toMutableMap()
    val keys = mockk<ApiKeyStore>(relaxed = true)
    every { keys.get(any()) } answers { values[firstArg()] }
    every { keys.put(any(), any()) } answers { values[firstArg()] = secondArg() }
    every { keys.remove(any()) } answers { values.remove(firstArg()) }
    every { keys.copyAlias(any(), any()) } answers {
        val oldAlias = firstArg<String>()
        val newAlias = secondArg<String>()
        val existing = values[newAlias]
        if (existing != null) existing else values[oldAlias]?.also { values[newAlias] = it }
    }
    every { keys.migrateAlias(any(), any()) } answers {
        val oldAlias = firstArg<String>()
        val newAlias = secondArg<String>()
        val current = values[newAlias]
        val legacy = values[oldAlias]
        if (legacy != null) {
            if (current == null) values[newAlias] = legacy
            values.remove(oldAlias)
        }
        current ?: legacy
    }
    return keys
}
