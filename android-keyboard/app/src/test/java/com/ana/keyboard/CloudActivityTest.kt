package com.ana.keyboard

import org.junit.Assert.*
import org.junit.Test

class CloudActivityTest {
    @Test fun cancellingAnUnstartedRequestClearsItsStatusExactlyOnce() {
        val request = CloudRequest { fail("Cancelled work must not run") }
        assertTrue(CloudActivity.aiActive)
        request.finish()
        request.finish()
        assertFalse(CloudActivity.aiActive)
    }

    @Test fun cloudStatusRemainsActiveUntilEveryOverlappingRequestFinishes() {
        CloudActivity.beginAi()
        CloudActivity.beginAi()
        try {
            CloudActivity.endAi()
            assertTrue(CloudActivity.aiActive)
            CloudActivity.beginSync()
            try { assertTrue(CloudActivity.syncActive) } finally { CloudActivity.endSync() }
            assertTrue(CloudActivity.aiActive)
        } finally { CloudActivity.endAi() }
        assertFalse(CloudActivity.aiActive)
        assertFalse(CloudActivity.syncActive)
    }
}
