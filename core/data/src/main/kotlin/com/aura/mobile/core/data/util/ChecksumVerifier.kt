package com.aura.mobile.core.data.util

import java.io.InputStream
import java.security.MessageDigest

object ChecksumVerifier {

    fun sha256(inputStream: InputStream): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(8192)
        var bytesRead = inputStream.read(buffer)
        while (bytesRead != -1) {
            digest.update(buffer, 0, bytesRead)
            bytesRead = inputStream.read(buffer)
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun matches(actualSha256: String, expectedSha256: String?): Boolean {
        if (expectedSha256.isNullOrBlank()) return true
        return actualSha256.equals(expectedSha256.trim(), ignoreCase = true)
    }
}
