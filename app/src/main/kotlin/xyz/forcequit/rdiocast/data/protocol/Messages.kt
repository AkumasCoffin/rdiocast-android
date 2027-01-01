package xyz.forcequit.rdiocast.data.protocol

import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import java.util.Base64

/** A frame from the server, decoded. */
sealed interface Incoming {
    data class Version(val payload: ServerVersion) : Incoming
    data class Config(val payload: ConfigDto) : Incoming
    data class Call(val payload: CallDto, val flag: String?) : Incoming
    data class Search(val payload: SearchResults) : Incoming
    data class Transcript(val callId: Long, val text: String) : Incoming
    data class Patch(val payload: PatchUpdate) : Incoming
    data class LivefeedAck(val active: Boolean) : Incoming
    data class Listeners(val count: Int) : Incoming
    data object PinRequested : Incoming
    data object Expired : Incoming
    data object TooMany : Incoming

    /** A command this app has no meaning for, sent by a server plugin. */
    data class Plugin(val command: String, val payload: JsonElement?) : Incoming

    /** A command we know whose payload makes no sense. */
    data class Unknown(val command: String) : Incoming
}

/** Turns commands into websocket text frames, `[command, payload?, flag?]`, and back. */
object Wire {
    private const val VERSION = "VER"
    private const val CONFIG = "CFG"
    private const val ACCESS_CODE = "PIN"
    private const val LIVEFEED = "LFM"
    private const val CALL = "CAL"
    private const val SEARCH = "LCL"
    private const val TRANSCRIPT = "TRX"
    private const val PATCH = "PAT"
    private const val LISTENERS = "LSC"
    private const val EXPIRED = "XPR"
    private const val TOO_MANY = "MAX"

    val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = false
        explicitNulls = false
        isLenient = true
        coerceInputValues = true
    }

    fun encode(command: String, payload: JsonElement? = null, flag: String? = null): String {
        val body = payload?.takeUnless { it is JsonNull }
        val frame = buildList {
            add(JsonPrimitive(command))
            if (!flag.isNullOrEmpty()) {
                // The flag is read by position, so it needs something before it.
                add(body ?: JsonNull)
                add(JsonPrimitive(flag))
            } else if (body != null) {
                add(body)
            }
        }
        return JsonArray(frame).toString()
    }

    fun version(): String = encode(VERSION)

    fun config(): String = encode(CONFIG)

    fun pin(accessCode: String): String =
        encode(ACCESS_CODE, JsonPrimitive(Base64.getEncoder().encodeToString(accessCode.toByteArray())))

    fun livefeedMap(map: LivefeedMap): String {
        val systems = map.entries.associate { (system, talkgroups) ->
            val switches = talkgroups.entries.associate { (id, on) -> id.toString() to JsonPrimitive(on) }
            system.toString() to JsonObject(switches)
        }
        return encode(LIVEFEED, JsonObject(systems))
    }

    fun clearLivefeed(): String = encode(LIVEFEED)

    fun call(id: Long, flag: String? = null): String = encode(CALL, JsonPrimitive(id.toString()), flag)

    fun listCall(options: SearchOptions): String =
        encode(SEARCH, json.encodeToJsonElement(SearchOptions.serializer(), options))

    fun transcript(id: Long): String = encode(TRANSCRIPT, JsonPrimitive(id.toString()))

    /** Null when [text] is not a frame at all. */
    fun decode(text: String): Incoming? {
        val frame = try {
            json.parseToJsonElement(text) as? JsonArray
        } catch (_: SerializationException) {
            null
        } ?: return null
        val command = (frame.firstOrNull() as? JsonPrimitive)
            ?.takeIf { it.isString && it.content.isNotBlank() }
            ?.content ?: return null
        val payload = frame.getOrNull(1)?.takeUnless { it is JsonNull }
        val flag = (frame.getOrNull(2) as? JsonPrimitive)?.contentOrNull?.ifEmpty { null }

        val message = when (command) {
            VERSION -> if (payload == null) {
                Incoming.Version(ServerVersion(version = ""))
            } else {
                payload.read(ServerVersion.serializer())?.let(Incoming::Version)
            }
            CONFIG -> payload.read(ConfigDto.serializer())?.let(Incoming::Config)
            CALL -> payload.read(CallDto.serializer())
                ?.let { Incoming.Call(it.withExtras(payload as? JsonObject), flag) }
            SEARCH -> payload.read(SearchResults.serializer())?.let(Incoming::Search)
            TRANSCRIPT -> readTranscript(payload)
            PATCH -> payload.read(PatchUpdate.serializer())?.let(Incoming::Patch)
            LIVEFEED -> if (payload == null) {
                Incoming.LivefeedAck(false)
            } else {
                (payload as? JsonPrimitive)?.booleanOrNull?.let(Incoming::LivefeedAck)
            }
            LISTENERS -> if (payload == null) {
                Incoming.Listeners(0)
            } else {
                (payload as? JsonPrimitive)?.doubleOrNull?.let { Incoming.Listeners(it.toInt()) }
            }
            ACCESS_CODE -> Incoming.PinRequested
            EXPIRED -> Incoming.Expired
            TOO_MANY -> Incoming.TooMany
            else -> Incoming.Plugin(command, payload)
        }
        return message ?: Incoming.Unknown(command)
    }

    private fun readTranscript(payload: JsonElement?): Incoming.Transcript? {
        val body = payload as? JsonObject ?: return null
        // longOrNull reads the digits whether or not they were quoted.
        val id = (body["id"] as? JsonPrimitive)?.longOrNull ?: return null
        val text = when (val value = body["transcript"]) {
            null -> ""
            is JsonPrimitive -> value.contentOrNull.orEmpty()
            else -> return null
        }
        return Incoming.Transcript(id, text)
    }

    private fun <T> JsonElement?.read(shape: DeserializationStrategy<T>): T? {
        if (this !is JsonObject) return null
        return try {
            json.decodeFromJsonElement(shape, this)
        } catch (_: IllegalArgumentException) {
            null
        }
    }
}
