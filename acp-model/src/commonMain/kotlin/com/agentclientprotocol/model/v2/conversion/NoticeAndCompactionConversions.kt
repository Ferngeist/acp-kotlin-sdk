@file:OptIn(com.agentclientprotocol.annotations.UnstableApi::class)

package com.agentclientprotocol.model.v2.conversion

import com.agentclientprotocol.annotations.UnstableApi
import com.agentclientprotocol.model.MaybeUndefined
import com.agentclientprotocol.model.v2.CompactionStatus
import com.agentclientprotocol.model.v2.CompactionSummaryChunk
import com.agentclientprotocol.model.v2.CompactionUpdate
import com.agentclientprotocol.model.v2.Notice
import com.agentclientprotocol.model.v2.NoticeSeverity
import kotlinx.serialization.json.JsonObject
import com.agentclientprotocol.model.CompactionStatus as V1CompactionStatus
import com.agentclientprotocol.model.CompactionSummaryChunk as V1CompactionSummaryChunk
import com.agentclientprotocol.model.CompactionUpdate as V1CompactionUpdate
import com.agentclientprotocol.model.Notice as V1Notice
import com.agentclientprotocol.model.NoticeSeverity as V1NoticeSeverity

/**
 * Converts a v2 notice to v1, preserving unknown severity strings.
 *
 * @throws ProtocolConversionException if event metadata is not an object
 */
@UnstableApi
public fun Notice.toV1(): V1Notice = V1Notice(
    severity = when (severity.value) {
        "info" -> V1NoticeSeverity.Info
        "warning" -> V1NoticeSeverity.Warning
        "error" -> V1NoticeSeverity.Error
        else -> V1NoticeSeverity.Unknown(severity.value)
    },
    title = title,
    description = description,
    _meta = _meta?.let { it as? JsonObject ?: throw ProtocolConversionException("Notice._meta must be an object") },
)

/**
 * Converts a v1 notice to v2, preserving its independent live-event semantics.
 */
@UnstableApi
public fun V1Notice.toV2(): Notice = Notice(
    severity = when (severity.value) {
        "info" -> NoticeSeverity.Info
        "warning" -> NoticeSeverity.Warning
        "error" -> NoticeSeverity.Error
        else -> NoticeSeverity.Unknown(severity.value)
    },
    title = title,
    description = description,
    _meta = _meta,
)

/**
 * Converts a v2 compaction patch to v1 without losing summary or error field presence.
 *
 * @throws ProtocolConversionException if metadata is concrete: v2 patches object keys whereas
 * v1 replaces the object, which requires prior entity state to translate
 */
@UnstableApi
public fun CompactionUpdate.toV1(): V1CompactionUpdate {
    if (_meta is MaybeUndefined.Value) throw metadataSemanticsDiffer()
    return V1CompactionUpdate(
        compactionId = compactionId,
        status = when (status.value) {
            "in_progress" -> V1CompactionStatus.InProgress
            "completed" -> V1CompactionStatus.Completed
            "failed" -> V1CompactionStatus.Failed
            "cancelled" -> V1CompactionStatus.Cancelled
            else -> V1CompactionStatus.Unknown(status.value)
        },
        summary = summary.map { blocks -> blocks.map { it.toV1() } },
        error = error,
        _meta = if (_meta is MaybeUndefined.Null) MaybeUndefined.Null else MaybeUndefined.Undefined,
    )
}

/**
 * Converts a v1 compaction patch to v2 without losing summary or error field presence.
 *
 * @throws ProtocolConversionException if metadata is concrete: replacing an entire metadata
 * object cannot be expressed as a v2 key patch without prior entity state
 */
@UnstableApi
public fun V1CompactionUpdate.toV2(): CompactionUpdate {
    if (_meta is MaybeUndefined.Value) throw metadataSemanticsDiffer()
    return CompactionUpdate(
        compactionId = compactionId,
        status = when (status.value) {
            "in_progress" -> CompactionStatus.InProgress
            "completed" -> CompactionStatus.Completed
            "failed" -> CompactionStatus.Failed
            "cancelled" -> CompactionStatus.Cancelled
            else -> CompactionStatus.Unknown(status.value)
        },
        summary = summary.map { blocks -> blocks.map { it.toV2() } },
        error = error,
        _meta = if (_meta is MaybeUndefined.Null) MaybeUndefined.Null else MaybeUndefined.Undefined,
    )
}

/**
 * Converts a v2 summary chunk to v1.
 *
 * @throws ProtocolConversionException if content is not representable or metadata is not an object
 */
@UnstableApi
public fun CompactionSummaryChunk.toV1(): V1CompactionSummaryChunk = V1CompactionSummaryChunk(
    compactionId = compactionId,
    content = content.toV1(),
    _meta = _meta?.let { it as? JsonObject ?: throw ProtocolConversionException("CompactionSummaryChunk._meta must be an object") },
)

/**
 * Converts a v1 summary chunk to v2.
 */
@UnstableApi
public fun V1CompactionSummaryChunk.toV2(): CompactionSummaryChunk = CompactionSummaryChunk(
    compactionId = compactionId,
    content = content.toV2(),
    _meta = _meta,
)

private fun metadataSemanticsDiffer(): ProtocolConversionException = ProtocolConversionException(
    "Concrete compaction _meta requires entity state to convert between v1 replacement and v2 key-patch semantics"
)
