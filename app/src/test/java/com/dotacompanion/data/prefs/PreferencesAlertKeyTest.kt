package com.dotacompanion.data.prefs

import org.junit.Assert.assertEquals
import org.junit.Test

class PreferencesAlertKeyTest {

    @Test
    fun `mergeAlertKeys evicts oldest entries in FIFO order`() {
        val existing = listOf("k1", "k2", "k3")
        val merged = PreferencesRepositoryImpl.mergeAlertKeys(
            existing = existing,
            incoming = listOf("k4", "k5"),
            maxSize = 3,
        )
        assertEquals(listOf("k3", "k4", "k5"), merged)
    }

    @Test
    fun `encode and decode preserve insertion order`() {
        val keys = listOf("live-1", "result-2", "up-3")
        val encoded = PreferencesRepositoryImpl.encodeOrderedKeys(keys)
        val decoded = PreferencesRepositoryImpl.decodeOrderedKeys(encoded)
        assertEquals(keys, decoded)
    }
}
