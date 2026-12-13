package ca.cgagnier.wlednativeandroid.service.demo

import android.util.Base64
import android.util.Log
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.security.MessageDigest
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

private const val TAG = "DemoLanternServer"

/**
 * Serves the [DemoLanternApi] on this phone only (127.0.0.1), over plain HTTP and WebSocket like a real
 * lantern. The app then talks to the demo lantern exactly as to a real one: no other code needs to know.
 *
 * Nothing leaves the phone: the socket only accepts connections from the phone itself.
 */
class DemoLanternServer(private val api: DemoLanternApi, private val onChanged: () -> Unit) {
    private var serverSocket: ServerSocket? = null
    private var executor: ExecutorService? = null
    private val sockets = CopyOnWriteArraySet<WebSocketClient>()

    val isRunning: Boolean get() = serverSocket?.isClosed == false

    /** @return false if the port is taken. */
    @Synchronized
    fun start(port: Int): Boolean {
        if (isRunning) return true
        val server = try {
            ServerSocket(port, BACKLOG, InetAddress.getByName(LOOPBACK))
        } catch (e: IOException) {
            Log.e(TAG, "Can't listen on $port", e)
            null
        }
        if (server != null) {
            serverSocket = server
            val pool = Executors.newCachedThreadPool { runnable -> Thread(runnable, TAG).apply { isDaemon = true } }
            executor = pool
            pool.execute { acceptLoop(server, pool) }
        }
        return server != null
    }

    @Synchronized
    fun stop() {
        sockets.forEach { it.close() }
        sockets.clear()
        runCatching { serverSocket?.close() }
        serverSocket = null
        executor?.shutdownNow()
        executor = null
    }

    private fun acceptLoop(server: ServerSocket, pool: ExecutorService) {
        while (!server.isClosed) {
            val socket = try {
                server.accept()
            } catch (_: IOException) {
                break
            }
            pool.execute { serve(socket) }
        }
    }

    private fun serve(socket: Socket) {
        try {
            socket.soTimeout = READ_TIMEOUT_MS
            val input = BufferedInputStream(socket.getInputStream())
            val request = HttpRequest.read(input) ?: return socket.close()
            if (request.headers["upgrade"].equals("websocket", ignoreCase = true)) {
                upgrade(socket, input, request)
                return
            }
            val result = api.handle(
                request.method,
                request.target,
                request.body,
                request.headers["content-type"],
                sockets.size,
            )
            write(socket.getOutputStream(), result.response, request.method == "HEAD")
            socket.close()
            if (result.changed) changed()
        } catch (e: IOException) {
            Log.d(TAG, "Connection ended: ${e.message}")
            runCatching { socket.close() }
        }
    }

    private fun changed() {
        val message = api.stateAndInfo(sockets.size)
        sockets.forEach { it.send(message) }
        onChanged()
    }

    private fun upgrade(socket: Socket, input: InputStream, request: HttpRequest) {
        val key = request.headers["sec-websocket-key"] ?: return socket.close()
        val accept = Base64.encodeToString(
            MessageDigest.getInstance("SHA-1").digest((key + WEBSOCKET_GUID).toByteArray()),
            Base64.NO_WRAP,
        )
        val output = socket.getOutputStream()
        output.write(
            (
                "HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n" +
                    "Sec-WebSocket-Accept: $accept\r\n\r\n"
                ).toByteArray(),
        )
        output.flush()
        socket.soTimeout = 0
        val client = WebSocketClient(socket, output)
        sockets.add(client)
        client.send(api.stateAndInfo(sockets.size))
        try {
            client.readLoop(input) { text ->
                val (reply, changed) = api.handleSocketMessage(text, sockets.size)
                reply?.let(client::send)
                if (changed) changed()
            }
        } finally {
            sockets.remove(client)
            client.close()
        }
    }

    private fun write(output: OutputStream, response: DemoLanternApi.Response, headOnly: Boolean) {
        val header = "HTTP/1.1 ${response.status} ${reason(response.status)}\r\n" +
            "Content-Type: ${response.contentType}\r\n" +
            "Content-Length: ${response.body.size}\r\n" +
            "Cache-Control: no-store\r\n" +
            "Access-Control-Allow-Origin: *\r\n" +
            "Connection: close\r\n\r\n"
        output.write(if (headOnly) header.toByteArray() else header.toByteArray() + response.body)
        output.flush()
    }

    private fun reason(status: Int) = when (status) {
        DemoLanternApi.OK -> "OK"
        DemoLanternApi.BAD_REQUEST -> "Bad Request"
        DemoLanternApi.NOT_FOUND -> "Not Found"
        else -> "Error"
    }

    /** One request: method, target (path and query), lower-case headers and body. */
    private class HttpRequest(
        val method: String,
        val target: String,
        val headers: Map<String, String>,
        val body: ByteArray,
    ) {
        companion object {
            fun read(input: InputStream): HttpRequest? {
                val requestLine = readLine(input)?.split(" ")?.takeIf { it.size >= 2 } ?: return null
                val headers = mutableMapOf<String, String>()
                var line = readLine(input)
                while (!line.isNullOrEmpty()) {
                    val colon = line.indexOf(':')
                    if (colon >
                        0
                    ) {
                        headers[line.substring(0, colon).trim().lowercase()] = line.substring(colon + 1).trim()
                    }
                    line = readLine(input)
                }
                val length = headers["content-length"]?.toIntOrNull()?.coerceIn(0, MAX_BODY_BYTES) ?: 0
                val body = ByteArray(length)
                var read = 0
                while (read < length) {
                    val count = input.read(body, read, length - read)
                    if (count < 0) break
                    read += count
                }
                return HttpRequest(requestLine[0].uppercase(), requestLine[1], headers, body.copyOf(read))
            }

            private fun readLine(input: InputStream): String? {
                val line = ByteArrayOutputStream()
                while (true) {
                    val byte = input.read()
                    if (byte < 0) return if (line.size() == 0) null else line.toString(Charsets.ISO_8859_1.name())
                    if (byte == '\n'.code) break
                    if (byte != '\r'.code) line.write(byte)
                    if (line.size() > MAX_LINE_BYTES) throw IOException("Line too long")
                }
                return line.toString(Charsets.ISO_8859_1.name())
            }
        }
    }

    /** A connected WebSocket (RFC 6455): text messages only, which is all WLED uses. */
    private class WebSocketClient(private val socket: Socket, private val output: OutputStream) {
        fun send(text: String) {
            try {
                write(OPCODE_TEXT, text.toByteArray())
            } catch (e: IOException) {
                Log.d(TAG, "WebSocket send failed: ${e.message}")
                close()
            }
        }

        /** Writes one whole frame at once (servers never mask). */
        private fun write(opcode: Int, payload: ByteArray) {
            val frame = ByteArrayOutputStream(payload.size + MAX_HEADER_BYTES)
            frame.write(opcode or FIN)
            when {
                payload.size < LENGTH_16_BIT -> frame.write(payload.size)

                payload.size <= MAX_16_BIT -> {
                    frame.write(LENGTH_16_BIT)
                    frame.write(payload.size shr BYTE_BITS and BYTE_MASK)
                    frame.write(payload.size and BYTE_MASK)
                }

                else -> {
                    frame.write(LENGTH_64_BIT)
                    for (shift in LONG_SHIFTS) frame.write((payload.size.toLong() shr shift).toInt() and BYTE_MASK)
                }
            }
            frame.write(payload)
            synchronized(output) {
                output.write(frame.toByteArray())
                output.flush()
            }
        }

        /** Reads frames until the client closes; [onText] gets each complete text message. */
        fun readLoop(input: InputStream, onText: (String) -> Unit) {
            val message = ByteArrayOutputStream()
            try {
                var frame = Frame.read(input)
                while (frame != null && frame.opcode != OPCODE_CLOSE && !socket.isClosed) {
                    handle(frame, message, onText)
                    frame = Frame.read(input)
                }
            } catch (_: SocketException) {
                // Closed by stop() or by the client.
            }
        }

        private fun handle(frame: Frame, message: ByteArrayOutputStream, onText: (String) -> Unit) {
            when (frame.opcode) {
                OPCODE_PING -> pong(frame.payload)

                OPCODE_TEXT, OPCODE_CONTINUATION -> {
                    message.write(frame.payload)
                    if (frame.fin) {
                        onText(message.toString(Charsets.UTF_8.name()))
                        message.reset()
                    }
                }

                else -> Unit
            }
        }

        private fun pong(payload: ByteArray) = write(OPCODE_PONG, payload)

        fun close() {
            runCatching { socket.close() }
        }
    }

    private class Frame(val fin: Boolean, val opcode: Int, val payload: ByteArray) {
        companion object {
            fun read(input: InputStream): Frame? {
                val first = input.read()
                val second = input.read()
                if (first < 0 || second < 0) return null
                var length = (second and LENGTH_MASK).toLong()
                if (length == LENGTH_16_BIT.toLong()) {
                    length = readNumber(input, 2)
                } else if (length == LENGTH_64_BIT.toLong()) {
                    length = readNumber(input, LONG_BYTES)
                }
                if (length > MAX_BODY_BYTES) throw IOException("Frame too large")
                val mask = if (second and MASKED != 0) readBytes(input, MASK_BYTES) else null
                val payload = readBytes(input, length.toInt())
                mask?.let {
                    for (i in payload.indices) {
                        payload[i] =
                            (payload[i].toInt() xor it[i % MASK_BYTES].toInt()).toByte()
                    }
                }
                return Frame(first and FIN != 0, first and OPCODE_MASK, payload)
            }

            private fun readNumber(input: InputStream, bytes: Int): Long =
                readBytes(input, bytes).fold(0L) { value, byte ->
                    (value shl BYTE_BITS) or
                        (byte.toLong() and BYTE_MASK.toLong())
                }

            private fun readBytes(input: InputStream, count: Int): ByteArray {
                val bytes = ByteArray(count)
                var read = 0
                while (read < count) {
                    val n = input.read(bytes, read, count - read)
                    if (n < 0) throw IOException("Closed")
                    read += n
                }
                return bytes
            }
        }
    }

    companion object {
        const val LOOPBACK = "127.0.0.1"
        private const val BACKLOG = 16
        private const val READ_TIMEOUT_MS = 15_000
        private const val MAX_BODY_BYTES = 512 * 1024
        private const val MAX_LINE_BYTES = 8 * 1024
        private const val WEBSOCKET_GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11"
        private const val FIN = 0x80
        private const val MASKED = 0x80
        private const val OPCODE_MASK = 0x0F
        private const val LENGTH_MASK = 0x7F
        private const val OPCODE_CONTINUATION = 0x0
        private const val OPCODE_TEXT = 0x1
        private const val OPCODE_CLOSE = 0x8
        private const val OPCODE_PING = 0x9
        private const val OPCODE_PONG = 0xA
        private const val LENGTH_16_BIT = 126
        private const val LENGTH_64_BIT = 127
        private const val MAX_16_BIT = 0xFFFF
        private const val BYTE_BITS = 8
        private const val BYTE_MASK = 0xFF
        private const val LONG_BYTES = 8
        private const val MASK_BYTES = 4
        private const val MAX_HEADER_BYTES = 10
        private val LONG_SHIFTS = listOf(56, 48, 40, 32, 24, 16, 8, 0)
    }
}
