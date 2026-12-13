package com.jtech.zemer.playback

/**
 * The runaway guard of skipping a failed track: after [MAX_IN_A_ROW] failures in a row the next one stops playback
 * instead of skipping, so a queue whose every track fails (a repeat-all queue never runs out) pauses instead of
 * cycling forever. Only a track that really played ends a streak: reaching READY does not, since a track can fail
 * right after it (a decoder or audio output failure), which looped a whole relay queue at 0 s.
 */
class ErrorSkipGuard {
    private var inARow = 0

    /** A track failed; [played] = it played [PLAYED_MS] or more first. True = skip to the next, false = stop. */
    fun shouldSkip(played: Boolean = false): Boolean {
        if (played) inARow = 0
        if (++inARow <= MAX_IN_A_ROW) return true
        inARow = 0
        return false
    }

    /** A track played through: the streak is over. */
    fun reset() {
        inARow = 0
    }

    companion object {
        const val MAX_IN_A_ROW = 2
        const val PLAYED_MS = 10_000L
    }
}
