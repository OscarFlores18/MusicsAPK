package app.lento

import org.junit.Assert.assertEquals
import org.junit.Test

class OrderTest {
    @Test
    fun hiddenSongsKeepTheirPlace() {
        assertEquals(listOf("c", "oculta", "a", "b"), mergeOrder(listOf("a", "oculta", "b", "c"), listOf("c", "a", "b")))
    }
}

class UpdatesTest {
    @org.junit.Test
    fun comparesVersions() {
        org.junit.Assert.assertTrue(Updates.isNewer("0.15", "0.14"))
        org.junit.Assert.assertTrue(Updates.isNewer("1.0", "0.14"))
        org.junit.Assert.assertTrue(Updates.isNewer("0.14.1", "0.14"))
        org.junit.Assert.assertFalse(Updates.isNewer("0.14", "0.14"))
        org.junit.Assert.assertFalse(Updates.isNewer("0.9", "0.14"))
    }
}
