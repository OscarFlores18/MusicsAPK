package app.lento

import org.junit.Assert.assertEquals
import org.junit.Test

class OrderTest {
    @Test
    fun hiddenSongsKeepTheirPlace() {
        assertEquals(listOf("c", "oculta", "a", "b"), mergeOrder(listOf("a", "oculta", "b", "c"), listOf("c", "a", "b")))
    }
}
