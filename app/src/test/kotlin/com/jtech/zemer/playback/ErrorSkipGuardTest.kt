package com.jtech.zemer.playback

import org.junit.Assert.assertEquals
import org.junit.Test

class ErrorSkipGuardTest {
    private fun ErrorSkipGuard.run(vararg played: Boolean) = played.map { shouldSkip(it) }

    @Test
    fun `tracks that fail before playing stop on the third in a row`() {
        assertEquals(listOf(true, true, false), ErrorSkipGuard().run(false, false, false))
    }

    @Test
    fun `a queue that fails forever keeps stopping instead of cycling`() {
        assertEquals(List(3) { listOf(true, true, false) }.flatten(), ErrorSkipGuard().run(*BooleanArray(9)))
    }

    @Test
    fun `a failure after the track played ends the streak`() {
        assertEquals(listOf(true, true, true, true), ErrorSkipGuard().run(false, false, true, false))
    }

    @Test
    fun `a track played through ends the streak`() {
        val guard = ErrorSkipGuard()
        guard.run(false, false)
        guard.reset()
        assertEquals(listOf(true, true, false), guard.run(false, false, false))
    }
}
