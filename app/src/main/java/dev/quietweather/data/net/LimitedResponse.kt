package dev.quietweather.data.net

import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream

/** Bound the decoded body, including a gzip response without a Content-Length. */
internal class LimitedResponse(input: InputStream, private var remaining: Int) : FilterInputStream(input) {
    override fun read(): Int {
        checkInterrupted()
        if (remaining == 0) return endOfBody()
        return super.read().also { if (it >= 0) remaining-- }
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        checkInterrupted()
        if (remaining == 0) return endOfBody()
        val count = super.read(buffer, offset, minOf(length, remaining))
        if (count > 0) remaining -= count
        return count
    }

    private fun endOfBody(): Int {
        if (super.read() != -1) throw IOException("Response too large")
        return -1
    }

    private fun checkInterrupted() {
        if (Thread.currentThread().isInterrupted) throw IOException("Read interrupted")
    }
}
