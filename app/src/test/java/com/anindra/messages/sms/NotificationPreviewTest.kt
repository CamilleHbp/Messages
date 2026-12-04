package com.anindra.messages.sms

import com.anindra.messages.data.NotificationPreview
import org.junit.Assert.assertEquals
import org.junit.Test

class NotificationPreviewTest {
    @Test fun existingInstallKeepsItsPrivacyChoice() {
        assertEquals(NotificationPreview.FULL, NotificationPreview.resolve(null, false))
        assertEquals(NotificationPreview.HIDDEN, NotificationPreview.resolve(null, true))
    }

    @Test fun privacyModeOverridesEveryStoredChoice() {
        NotificationPreview.entries.forEach { preview ->
            assertEquals(NotificationPreview.HIDDEN, NotificationPreview.resolve(preview.name, true))
            assertEquals(preview, NotificationPreview.resolve(preview.name, false))
        }
    }

    @Test fun unrecognizedStoredSettingHidesAllDetails() {
        assertEquals(NotificationPreview.HIDDEN, NotificationPreview.resolve("unknown", false))
    }
}
