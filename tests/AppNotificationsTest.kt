package com.amresalehin.emregallery

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppNotificationsTest {

    @Test
    fun systemTasksChannelIsNonBlank() {
        assertTrue(AppNotifications.CHANNEL_SYSTEM_TASKS.isNotBlank())
    }

    @Test
    fun trimTitleCollapsesWhitespaceAndTruncatesCleanly() {
        assertEquals("Short title", AppNotifications.trimTitle("  Short   title  "))
        val longTitle = "A very long file transfer name that should be trimmed cleanly"
        val trimmed = AppNotifications.trimTitle(longTitle, maxLen = 20)
        assertTrue(trimmed.length <= 20)
        assertTrue(trimmed.endsWith("…"))
    }

    @Test
    fun formatCompactBytesFormatsReadableSizes() {
        assertEquals("512 B", AppNotifications.formatCompactBytes(512L))
        assertEquals("512 KB", AppNotifications.formatCompactBytes(512L * 1024L))
        assertEquals("12.0 MB", AppNotifications.formatCompactBytes(12L * 1024L * 1024L))
    }
}
