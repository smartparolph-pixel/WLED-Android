package ca.cgagnier.wlednativeandroid.service.demo

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

/**
 * WLED's HTTP and WebSocket API for the [DemoLantern]: the routes the app and WLED's own control page use.
 * Pure Kotlin (no sockets) so it can be unit tested; [DemoLanternServer] does the networking.
 *
 * @param files Reads a file bundled in `assets/demo-lantern/` (WLED's control page), or null if missing.
 */
class DemoLanternApi(private val lantern: DemoLantern, private val files: (String) -> ByteArray?) {
    class Response(val status: Int, val contentType: String, val body: ByteArray) {
        companion object {
            fun json(text: String, status: Int = OK) = Response(status, JSON, text.toByteArray())
            fun text(text: String, status: Int = OK) = Response(status, TEXT, text.toByteArray())
            fun html(text: String, status: Int = OK) = Response(status, HTML, text.toByteArray())
        }
    }

    /** What a request returned, and whether the lantern changed (to tell WebSocket clients and save). */
    class Result(val response: Response, val changed: Boolean)

    private val catalog: DemoLantern.Catalog by lazy {
        files("effects.json")?.let { DemoLantern.Catalog.parse(it.decodeToString()) } ?: DemoLantern.Catalog.EMPTY
    }

    /** The message WLED sends to WebSocket clients: `{"state": …, "info": …}`. */
    fun stateAndInfo(webSocketClients: Int): String = synchronized(lantern) {
        buildJsonObject {
            put("state", lantern.state)
            put("info", lantern.info(webSocketClients))
        }.toString()
    }

    fun handle(method: String, target: String, body: ByteArray, contentType: String?, webSocketClients: Int): Result {
        val path = target.substringBefore('?')
        val query = target.substringAfter('?', "")
        return synchronized(lantern) {
            when (method) {
                "GET", "HEAD" -> Result(get(path, query, webSocketClients), changed = false)
                "POST" -> post(path, body, contentType, webSocketClients)
                else -> Result(Response.text("Method not allowed", METHOD_NOT_ALLOWED), changed = false)
            }
        }
    }

    /**
     * A WebSocket text message: a state change (answered by the new state when it asks with `"v": true`).
     * @return The reply to send to this client (or null), and whether the lantern changed.
     */
    fun handleSocketMessage(text: String, webSocketClients: Int): Pair<String?, Boolean> {
        val body = parseObject(text) ?: return null to false
        val changed = synchronized(lantern) { lantern.applyState(body) }
        val reply = if (body.bool("v") == true && !changed) stateAndInfo(webSocketClients) else null
        return reply to changed
    }

    private fun get(path: String, query: String, webSocketClients: Int): Response =
        staticFile(path) ?: json(path, webSocketClients) ?: other(path, query)

    private fun staticFile(path: String): Response? = when (path) {
        "/", "/index.htm", "/index.html" -> asset("index.htm", HTML)
        "/index.css", "/skin.css" -> asset(path.removePrefix("/"), CSS) ?: Response(OK, CSS, ByteArray(0))
        "/index.js", "/iro.js", "/rangetouch.js" -> asset(path.removePrefix("/"), JAVASCRIPT)
        else -> null
    }

    private fun json(path: String, webSocketClients: Int): Response? = when (path) {
        "/json", "/json/si", "/json/state", "/json/info" -> Response.json(jsonFor(path, webSocketClients))
        "/json/eff", "/json/effects" -> Response.json(JsonArray(catalog.effects.map(::JsonPrimitive)).toString())
        "/json/fxdata" -> Response.json(JsonArray(catalog.effectData.map(::JsonPrimitive)).toString())
        "/json/pal", "/json/palettes" -> Response.json(JsonArray(catalog.palettes.map(::JsonPrimitive)).toString())
        "/json/palx" -> Response.json("""{"m":0,"p":{}}""")
        "/json/nodes" -> Response.json("""{"nodes":[]}""")
        "/json/net" -> Response.json("""{"networks":[]}""")
        "/json/cfg", "/cfg.json" -> Response.json(lantern.config.toString())
        "/presets.json" -> Response.json(lantern.presets.toString())
        else -> null
    }

    private fun other(path: String, query: String): Response = when (path) {
        // WLED asks once to report the upgrade to usage.wled.me: never in the demo.
        "/edit" -> if (query.contains("version-info.json")) {
            Response.json("""{"version":"${DemoLantern.VERSION}","neverAsk":true}""")
        } else {
            notInDemo()
        }

        "/win", "/reset" -> Response.text("")

        else -> if (NOT_IN_DEMO_PREFIXES.any { path.startsWith(it) }) notInDemo() else notFound()
    }

    private fun post(path: String, body: ByteArray, contentType: String?, webSocketClients: Int): Result = when (path) {
        "/json", "/json/state", "/json/si" -> {
            val request = parseObject(body.decodeToString())
            val changed = request?.let(lantern::applyState) ?: false
            val answer = if (request?.bool("v") == true) jsonFor(path, webSocketClients) else SUCCESS
            Result(Response.json(answer, if (request == null) BAD_REQUEST else OK), changed)
        }

        "/json/cfg" -> {
            val request = parseObject(body.decodeToString())
            request?.let(lantern::mergeConfig)
            Result(Response.json(SUCCESS, if (request == null) BAD_REQUEST else OK), request != null)
        }

        "/upload" -> {
            val file = Multipart.firstFile(body, contentType)
            val saved = file?.let { lantern.upload(it.first, it.second.decodeToString()) } ?: false
            Result(
                Response.text(if (saved) "File Uploaded!" else "Not saved", if (saved) OK else BAD_REQUEST),
                saved,
            )
        }

        // Firmware updates: the demo lantern pretends to install and keeps its version.
        "/update" -> Result(Response.html(updateDone()), changed = false)

        else -> Result(notFound(), changed = false)
    }

    private fun jsonFor(path: String, webSocketClients: Int): String = when (path) {
        "/json/state" -> lantern.state.toString()

        "/json/info" -> lantern.info(webSocketClients).toString()

        "/json/si" -> stateAndInfo(webSocketClients)

        else -> buildJsonObject {
            put("state", lantern.state)
            put("info", lantern.info(webSocketClients))
            put("effects", JsonArray(catalog.effects.map(::JsonPrimitive)))
            put("palettes", JsonArray(catalog.palettes.map(::JsonPrimitive)))
        }.toString()
    }

    private fun asset(name: String, type: String): Response? = files(name)?.let { Response(OK, type, it) }

    private fun notFound() = Response.text("Not found", NOT_FOUND)

    private fun notInDemo() = Response.html(page("This lantern setting isn't available in Demo Mode."))

    private fun updateDone() = page("Demo Mode: the update was simulated. The demo lantern keeps its version.")

    private fun page(message: String) =
        """<!DOCTYPE html><html><head><meta name="viewport" content="width=device-width,initial-scale=1">""" +
            """<style>body{font-family:sans-serif;background:#0E1B3D;color:#F5F7FB;display:flex;""" +
            """align-items:center;justify-content:center;min-height:90vh;text-align:center;padding:24px}""" +
            """</style></head><body><p>$message</p></body></html>"""

    private fun parseObject(text: String): JsonObject? =
        runCatching { Json.parseToJsonElement(text).jsonObject }.getOrNull()

    /** Just enough multipart/form-data parsing for WLED's `/upload`: the first file part. */
    internal object Multipart {
        private val FILENAME = Regex("filename=\"([^\"]*)\"")
        private const val HEADER_END = "\r\n\r\n"

        /** The first file's name and content, or null. */
        fun firstFile(body: ByteArray, contentType: String?): Pair<String, ByteArray>? {
            val boundary = contentType?.substringAfter("boundary=", "")?.trim('"')?.takeIf { it.isNotEmpty() }
            // ISO-8859-1 keeps one char per byte, so indexes in the text are indexes in the bytes.
            val text = body.toString(Charsets.ISO_8859_1)
            val partStart = boundary?.let { text.indexOf("--$it") } ?: -1
            val headersEnd = text.indexOf(HEADER_END, partStart)
            val name = FILENAME.find(text.substring(maxOf(partStart, 0), maxOf(headersEnd, 0)))?.groupValues?.get(1)
            val contentStart = headersEnd + HEADER_END.length
            val contentEnd = boundary?.let { text.indexOf("\r\n--$it", contentStart) } ?: -1
            val valid = partStart >= 0 && headersEnd > partStart && contentEnd >= contentStart
            return name?.takeIf { valid }?.let { it to body.copyOfRange(contentStart, contentEnd) }
        }
    }

    companion object {
        const val OK = 200
        const val BAD_REQUEST = 400
        const val NOT_FOUND = 404
        const val METHOD_NOT_ALLOWED = 405
        const val JSON = "application/json"
        const val TEXT = "text/plain; charset=utf-8"
        const val HTML = "text/html; charset=utf-8"
        const val CSS = "text/css"
        const val JAVASCRIPT = "application/javascript"
        private const val SUCCESS = """{"success":true}"""
        private val NOT_IN_DEMO_PREFIXES = listOf("/settings", "/edit", "/update", "/liveview", "/pixart", "/cpal")
    }
}
