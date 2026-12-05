package com.ana.keyboard

import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

/** No cleartext redirects, unbounded payloads, or network activity in a content provider. */
object GifNetwork {
    fun bytes(endpoint: String, limit: Int): ByteArray {
        var target = URL(endpoint)
        repeat(5) {
            require(target.protocol == "https" && target.userInfo == null) { "HTTPS media required" }
            val connection = target.openConnection() as HttpURLConnection
            try {
                connection.instanceFollowRedirects = false
                connection.connectTimeout = 7_000; connection.readTimeout = 10_000
                connection.setRequestProperty("User-Agent", "AnaKeyboard")
                val status = connection.responseCode
                if (status in setOf(301, 302, 303, 307, 308)) {
                    target = URL(target, connection.getHeaderField("Location") ?: error("Missing redirect"))
                } else {
                    check(status in 200..299) { "Provider HTTP $status" }
                    check(connection.contentLengthLong <= limit) { "Download too large" }
                    return connection.inputStream.use { input ->
                        val output = ByteArrayOutputStream()
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            if (Thread.currentThread().isInterrupted) error("Download cancelled")
                            val count = input.read(buffer)
                            if (count < 0) break
                            check(output.size() + count <= limit) { "Download too large" }
                            output.write(buffer, 0, count)
                        }
                        output.toByteArray()
                    }
                }
            } finally { connection.disconnect() }
        }
        error("Too many redirects")
    }
}
