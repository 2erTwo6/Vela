package com.vela.browser.download

import android.content.Intent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ExternalDownloadTest {
    private val url = "https://files.example.org/a%20b.zip?signature=A%2FB+c%3D&part=2"

    @Test fun fileIntentPreservesSignedUrlAndNormalizesMime() {
        assertEquals(ExternalDownload(url, "application/zip"),
            ExternalDownload.parse(Intent.ACTION_VIEW, url, "Application/Zip; version=1", null))
    }

    @Test fun explicitDownloadAcceptsUntypedLinks() {
        assertEquals(ExternalDownload(url, null),
            ExternalDownload.parse(ExternalDownload.ACTION_DOWNLOAD, url, null, null))
    }

    @Test fun genericTypesLeaveFileTypeToExtension() {
        for (type in listOf("*/*", "video/*", "application/octet-stream", "bad/type\nvalue")) {
            assertEquals(ExternalDownload(url, null), ExternalDownload.parse(Intent.ACTION_VIEW, url, type, null))
        }
    }

    @Test fun sharedTextUsesFirstLinkAndIgnoresTextMime() {
        assertEquals(ExternalDownload(url, null),
            ExternalDownload.parse(Intent.ACTION_SEND, null, "text/plain", "下载地址：$url。备用 https://example.org/"))
        assertEquals(ExternalDownload("http://example.org/a(1)", null),
            ExternalDownload.parse(Intent.ACTION_SEND, null, "text/plain", "(HTTP://example.org/a(1))"))
    }

    @Test fun rejectsMissingOrUnsupportedInput() {
        assertNull(ExternalDownload.parse(Intent.ACTION_SEND, url, "text/plain", "没有链接"))
        assertNull(ExternalDownload.parse(Intent.ACTION_SEND, null, "text/plain", null))
        assertNull(ExternalDownload.parse(Intent.ACTION_SEND_MULTIPLE, url, null, url))
        for (bad in listOf(null, "", "file:///a", "content://files/item", "javascript:alert(1)",
            "https:///path", "https://user@host/a", "https://host:65536/", "https://host/\r\nextra")) {
            assertNull(ExternalDownload.parse(Intent.ACTION_VIEW, bad, null, null))
        }
    }
}
