package ru.oneklass.products.feature.picking.impl.navigation

import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import ru.oneklass.products.feature.picking.api.navigation.PickingNavKey

class PickingFeatureEntryImplTest {
    @Test
    fun `when the same taskId occurs in two stores then their saved state keys are different`() {
        val entry = PickingFeatureEntryImpl(access = { null }, denied = {}, queue = {}, task = {})
        val provider = entryProvider<NavKey> { entry.register(this) }

        val keys = listOf(
            PickingNavKey.Queue("a"),
            PickingNavKey.Queue("b"),
            PickingNavKey.Task("a", "1"),
            PickingNavKey.Task("b", "1"),
            PickingNavKey.Task("a", "2")
        )

        assertEquals(keys.size, keys.map { provider(it).contentKey }.distinct().size)
    }
}
