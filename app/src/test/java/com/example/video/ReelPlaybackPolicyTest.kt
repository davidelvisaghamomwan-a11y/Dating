package com.example.video

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReelPlaybackPolicyTest {
    @Test
    fun createsPlayersOnlyForCurrentAndNextPage() {
        assertTrue(ReelPlaybackPolicy.shouldCreatePlayer(pageIndex = 4, currentPage = 4))
        assertTrue(ReelPlaybackPolicy.shouldCreatePlayer(pageIndex = 5, currentPage = 4))
        assertFalse(ReelPlaybackPolicy.shouldCreatePlayer(pageIndex = 3, currentPage = 4))
        assertFalse(ReelPlaybackPolicy.shouldCreatePlayer(pageIndex = 6, currentPage = 4))
    }

    @Test
    fun handlesFirstAndLastPageBoundaries() {
        assertTrue(ReelPlaybackPolicy.shouldCreatePlayer(pageIndex = 0, currentPage = 0))
        assertTrue(ReelPlaybackPolicy.shouldCreatePlayer(pageIndex = 1, currentPage = 0))
        assertFalse(ReelPlaybackPolicy.shouldCreatePlayer(pageIndex = 0, currentPage = 1))
    }
}
