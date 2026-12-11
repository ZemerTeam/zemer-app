package com.jtech.zemer.ui.component

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BottomSheetMenuTest {
    @Test
    fun `the menu sheet opens only on a live activity`() {
        assertTrue(menuSheetShown(visible = true, activityFinishing = false, activityDestroyed = false))
        assertTrue(menuSheetShown(visible = true, activityFinishing = null, activityDestroyed = null))
        // v41 BadTokenException: the sheet was added to an activity that was going away
        assertFalse(menuSheetShown(visible = true, activityFinishing = true, activityDestroyed = false))
        assertFalse(menuSheetShown(visible = true, activityFinishing = false, activityDestroyed = true))
        assertFalse(menuSheetShown(visible = false, activityFinishing = false, activityDestroyed = false))
    }
}
