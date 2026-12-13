package com.jtech.zemer.playback

import android.os.SystemClock

/**
 * The runaway guard of skipping a failed track: after [MAX_IN_A_ROW] failures in a row the next one stops playback
 * instead of skipping, so a queue whose every track fails (a repeat-all queue never runs out) pauses instead of
 * cycling forever. Only a track that really played ends a streak: reaching READY does not, since a track can fail
 * right after it (a decoder or audio output failure), which looped a whole relay queue at 0 s.
 *
 * "Played" is time spent playing the current track ([playedEnough]), never its position: a resumed episode starts
 * at its saved position, so one that fails at once must not count as played.
 */
class ErrorSkipGuard(private val clock: () -> Long = SystemClock::elapsedRealtime) {
    private var inARow = 0
    private var playedMs = 0L
    private var playingSince = -1L

    /** A track failed; [played] = it played [PLAYED_MS] or more first. True = skip to the next, false = stop. */
    fun shouldSkip(played: Boolean = false): Boolean {
        if (played) inARow = 0
        if (++inARow <= MAX_IN_A_ROW) return true
        inARow = 0
        return false
    }

    /** The streak is over. */
    fun reset() {
        inARow = 0
    }

    /** The player started or stopped playing. */
    fun onPlaying(playing: Boolean) {
        if (playing && playingSince < 0) {
            playingSince = clock()
        } else if (!playing && playingSince >= 0) {
            playedMs += clock() - playingSince
            playingSince = -1
        }
    }

    /** Another track took over; [playedThrough] = the previous one played to its end, which ends the streak. */
    fun onTrackChanged(playedThrough: Boolean) {
        if (playedThrough) inARow = 0
        playedMs = 0
        if (playingSince >= 0) playingSince = clock()
    }

    /** The current track has played for [PLAYED_MS] or more. */
    fun playedEnough(): Boolean =
        playedMs + (if (playingSince >= 0) clock() - playingSince else 0) >= PLAYED_MS

    companion object {
        const val MAX_IN_A_ROW = 2
        const val PLAYED_MS = 10_000L
    }
}
