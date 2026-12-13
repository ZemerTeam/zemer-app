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

    @Test
    fun `a track that loops under repeat-one ends the streak like one that moves on`() {
        val guard = ErrorSkipGuard()
        guard.run(false, false)
        guard.onTrackChanged(playedThrough = true)
        assertEquals(listOf(true, true, false), guard.run(false, false, false))
    }

    @Test
    fun `a track change that did not play through keeps the streak`() {
        val guard = ErrorSkipGuard()
        guard.run(false, false)
        guard.onTrackChanged(playedThrough = false)
        assertEquals(listOf(false), guard.run(false))
    }

    @Test
    fun `played is time spent playing, so a resumed track that fails at once has not played`() {
        var now = 0L
        val guard = ErrorSkipGuard { now }
        guard.onTrackChanged(playedThrough = false)
        guard.onPlaying(true)
        now = 500 // starts at its saved position, say 30 s in, and fails half a second later
        assertEquals(false, guard.playedEnough())
        now = ErrorSkipGuard.PLAYED_MS
        assertEquals(true, guard.playedEnough())
    }

    @Test
    fun `paused time does not count and a new track starts from zero`() {
        var now = 0L
        val guard = ErrorSkipGuard { now }
        guard.onPlaying(true)
        now = 6_000
        guard.onPlaying(false)
        now = 60_000
        assertEquals(false, guard.playedEnough())
        guard.onPlaying(true)
        now = 64_000
        assertEquals(true, guard.playedEnough())
        guard.onTrackChanged(playedThrough = true)
        assertEquals(false, guard.playedEnough())
    }
}
