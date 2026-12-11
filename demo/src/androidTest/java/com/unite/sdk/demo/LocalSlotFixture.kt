package com.unite.sdk.demo

import android.net.Uri
import java.io.Closeable
import java.io.DataInputStream
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread

internal data class LocalReply(val bytes: ByteArray, val mime: String = "application/json", val status: String = "200 OK")

/** Minimal local-only receiver. The handler sees the request body but never logs headers. */
internal class LocalSlotFixture(handler: (String, Uri, ByteArray) -> LocalReply) : Closeable {
    private val server = ServerSocket(0, 32, InetAddress.getByName("127.0.0.1"))
    val origin = "http://127.0.0.1:${server.localPort}"
    private val worker = thread(isDaemon = true) {
        while (!server.isClosed) {
            val socket = runCatching { server.accept() }.getOrNull() ?: break
            socket.use {
                it.soTimeout = 5000
                val input = DataInputStream(it.getInputStream().buffered())
                @Suppress("DEPRECATION") // HTTP request line and header names are ASCII.
                fun line() = input.readLine().orEmpty()
                val uri = Uri.parse(line().split(' ').getOrNull(1).orEmpty())
                var length = 0
                while (true) {
                    val header = line()
                    if (header.isEmpty()) break
                    if (header.startsWith("Content-Length:", true)) length = header.substringAfter(':').trim().toInt()
                }
                val reply = handler(origin, uri, ByteArray(length).also(input::readFully))
                runCatching {
                    it.getOutputStream().apply {
                        write("HTTP/1.1 ${reply.status}\r\nConnection: close\r\nContent-Type: ${reply.mime}\r\nContent-Length: ${reply.bytes.size}\r\n\r\n".toByteArray())
                        write(reply.bytes)
                    }
                }
            }
        }
    }
    override fun close() {
        server.close()
        worker.join(1500)
    }
}
