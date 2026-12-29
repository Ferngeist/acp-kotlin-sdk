package com.agentclientprotocol.model

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.descriptors.buildClassSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.*

/**
 * A live advisory, independent of conversation history and prompt completion.
 *
 * Agents may send notices only when the client advertised `session.notices`.
 * Presentation and dismissal belong to the client; dismissal sends no acknowledgement.
 *
 * @property title non-empty plain text that can stand alone
 * @property description optional plain-text detail; omitted and `null` are equivalent
 * @property _meta event metadata; omitted and `null` are equivalent
 */
@Serializable(with = NoticeSerializer::class)
public data class Notice(
    val severity: NoticeSeverity,
    val title: String,
    val description: String? = null,
    override val _meta: JsonObject? = null,
) : AcpWithMeta {
    init {
        require(title.isNotEmpty()) { "Notice title must not be empty" }
    }
}

/**
 * A presentation hint. Unknown wire strings are preserved without implying control behavior.
 */
@Serializable(with = NoticeSeveritySerializer::class)
public sealed class NoticeSeverity {
    public abstract val value: String
    public data object Info : NoticeSeverity() { override val value: String = "info" }
    public data object Warning : NoticeSeverity() { override val value: String = "warning" }
    public data object Error : NoticeSeverity() { override val value: String = "error" }
    public data class Unknown(override val value: String) : NoticeSeverity()
}

internal object NoticeSeveritySerializer : OpenStringEnumSerializer<NoticeSeverity>(
    "com.agentclientprotocol.model.NoticeSeverity",
    listOf(NoticeSeverity.Info, NoticeSeverity.Warning, NoticeSeverity.Error),
    NoticeSeverity::value,
    NoticeSeverity::Unknown,
)

/**
 * A compaction entity patch. Its first notification fixes its position in the session timeline.
 *
 * Agents may send compaction updates only when the client advertised `session.compaction`.
 * Status is required on every update. Completion-only delivery is valid.
 *
 * @property compactionId opaque agent-owned ID, unique within its session
 * @property summary omitted retains, `null` or an empty list clears, and a value replaces prior summary chunks
 * @property error omitted retains, `null` clears, and a value replaces the error detail
 * @property _meta omitted retains, `null` clears, and a value replaces the entire metadata object
 */
@Serializable(with = CompactionUpdateSerializer::class)
public data class CompactionUpdate(
    val compactionId: String,
    val status: CompactionStatus,
    val summary: MaybeUndefined<List<ContentBlock>> = MaybeUndefined.Undefined,
    val error: MaybeUndefined<String> = MaybeUndefined.Undefined,
    val _meta: MaybeUndefined<JsonObject> = MaybeUndefined.Undefined,
)

/**
 * A compaction lifecycle status. Unknown strings imply no additional lifecycle behavior.
 */
@Serializable(with = CompactionStatusSerializer::class)
public sealed class CompactionStatus {
    public abstract val value: String
    public data object InProgress : CompactionStatus() { override val value: String = "in_progress" }
    public data object Completed : CompactionStatus() { override val value: String = "completed" }
    public data object Failed : CompactionStatus() { override val value: String = "failed" }
    public data object Cancelled : CompactionStatus() { override val value: String = "cancelled" }
    public data class Unknown(override val value: String) : CompactionStatus()
}

internal object CompactionStatusSerializer : OpenStringEnumSerializer<CompactionStatus>(
    "com.agentclientprotocol.model.CompactionStatus",
    listOf(CompactionStatus.InProgress, CompactionStatus.Completed, CompactionStatus.Failed, CompactionStatus.Cancelled),
    CompactionStatus::value,
    CompactionStatus::Unknown,
)

/**
 * One content block appended in receive order to a session-scoped compaction's summary.
 *
 * A first-seen ID creates an in-progress entity. A later summary replacement supersedes prior chunks.
 *
 * @property _meta chunk metadata, independent of entity metadata; omitted and `null` are equivalent
 */
@Serializable(with = CompactionSummaryChunkSerializer::class)
public data class CompactionSummaryChunk(
    val compactionId: String,
    val content: ContentBlock,
    override val _meta: JsonObject? = null,
) : AcpWithMeta

internal object NoticeSerializer : KSerializer<Notice> {
    override val descriptor = buildClassSerialDescriptor("com.agentclientprotocol.model.Notice")

    override fun serialize(encoder: Encoder, value: Notice) {
        (encoder as JsonEncoder).encodeJsonElement(buildJsonObject {
            put("severity", encoder.json.encodeToJsonElement(NoticeSeverity.serializer(), value.severity))
            put("title", value.title)
            value.description?.let { put("description", it) }
            value._meta?.let { put("_meta", it) }
        })
    }

    override fun deserialize(decoder: Decoder): Notice {
        val input = decoder as JsonDecoder
        val obj = input.decodeJsonElement().jsonObject
        return Notice(
            severity = input.json.decodeFromJsonElement(NoticeSeverity.serializer(), obj.requiredString("severity")),
            title = obj.requiredString("title").content,
            description = obj.decodeOrNull(input.json, "description", StrictStringSerializer),
            _meta = obj["_meta"] as? JsonObject,
        )
    }
}

internal object CompactionUpdateSerializer : KSerializer<CompactionUpdate> {
    override val descriptor = buildClassSerialDescriptor("com.agentclientprotocol.model.CompactionUpdate")

    override fun serialize(encoder: Encoder, value: CompactionUpdate) {
        val output = encoder as JsonEncoder
        output.encodeJsonElement(buildJsonObject {
            put("compactionId", value.compactionId)
            put("status", output.json.encodeToJsonElement(CompactionStatus.serializer(), value.status))
            putMaybeUndefined(output.json, "summary", value.summary, ListSerializer(ContentBlock.serializer()))
            putMaybeUndefined(output.json, "error", value.error, String.serializer())
            putMaybeUndefined(output.json, "_meta", value._meta, JsonObject.serializer())
        })
    }

    override fun deserialize(decoder: Decoder): CompactionUpdate {
        val input = decoder as JsonDecoder
        val obj = input.decodeJsonElement().jsonObject
        return CompactionUpdate(
            compactionId = obj.requiredString("compactionId").content,
            status = input.json.decodeFromJsonElement(CompactionStatus.serializer(), obj.requiredString("status")),
            summary = obj.decodeMaybeUndefinedList(input.json, "summary", ContentBlock.serializer()),
            error = obj.decodeMaybeUndefined(input.json, "error", StrictStringSerializer),
            _meta = obj.decodeMaybeUndefined(input.json, "_meta", JsonObject.serializer()),
        )
    }
}

internal object CompactionSummaryChunkSerializer : KSerializer<CompactionSummaryChunk> {
    override val descriptor = buildClassSerialDescriptor("com.agentclientprotocol.model.CompactionSummaryChunk")

    override fun serialize(encoder: Encoder, value: CompactionSummaryChunk) {
        val output = encoder as JsonEncoder
        output.encodeJsonElement(buildJsonObject {
            put("compactionId", value.compactionId)
            put("content", output.json.encodeToJsonElement(ContentBlock.serializer(), value.content))
            value._meta?.let { put("_meta", it) }
        })
    }

    override fun deserialize(decoder: Decoder): CompactionSummaryChunk {
        val input = decoder as JsonDecoder
        val obj = input.decodeJsonElement().jsonObject
        return CompactionSummaryChunk(
            compactionId = obj.requiredString("compactionId").content,
            content = input.json.decodeFromJsonElement(ContentBlock.serializer(), obj.required("content")),
            _meta = obj["_meta"] as? JsonObject,
        )
    }
}

private fun JsonObject.required(key: String): JsonElement =
    this[key] ?: throw SerializationException("Missing '$key'")

private fun JsonObject.requiredString(key: String): JsonPrimitive {
    val element = required(key)
    if (element !is JsonPrimitive || !element.isString) throw SerializationException("'$key' must be a string")
    return element
}
