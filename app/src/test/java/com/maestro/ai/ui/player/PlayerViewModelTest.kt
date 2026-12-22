package com.maestro.ai.ui.player

import org.junit.Assert.assertEquals
import org.junit.Test

class PlayerViewModelTest {

    @Test
    fun seekPositionScalesAndClamps() {
        assertEquals(0L, PlayerViewModel.seekPositionMs(0f, 30_000L))
        assertEquals(15_000L, PlayerViewModel.seekPositionMs(0.5f, 30_000L))
        assertEquals(30_000L, PlayerViewModel.seekPositionMs(1f, 30_000L))
        assertEquals(30_000L, PlayerViewModel.seekPositionMs(1.5f, 30_000L))
        assertEquals(0L, PlayerViewModel.seekPositionMs(-0.5f, 30_000L))
        assertEquals(0L, PlayerViewModel.seekPositionMs(0.5f, 0L))
    }
}
