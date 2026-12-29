package com.agentclientprotocol.model

import com.agentclientprotocol.rpc.ACPJson
import kotlinx.serialization.json.jsonObject
import com.agentclientprotocol.annotations.UnstableApi
import com.agentclientprotocol.model.v2.conversion.ProtocolConversionException
import com.agentclientprotocol.model.v2.conversion.toV1
import com.agentclientprotocol.model.v2.conversion.toV2
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull

class SessionNoticeAndCompactionTest {
    @Test
    fun `compaction round trips all patch states without dropping explicit nulls`() {
        val meta = buildJsonObject { put("source", "agent") }
        val absent = CompactionUpdate("c1", CompactionStatus.InProgress)
        val cleared = absent.copy(summary = MaybeUndefined.Null, error = MaybeUndefined.Null, _meta = MaybeUndefined.Null)
        val replacement = absent.copy(
            summary = MaybeUndefined.Value(listOf(ContentBlock.Text("Retained"), ContentBlock.Image("aQ==", "image/png"))),
            error = MaybeUndefined.Value("Detail"),
            _meta = MaybeUndefined.Value(meta),
        )

        for (value in listOf(absent, cleared, replacement, absent.copy(summary = MaybeUndefined.Value(emptyList())))) {
            val encoded = ACPJson.encodeToJsonElement(CompactionUpdate.serializer(), value).jsonObject
            assertEquals(value, ACPJson.decodeFromJsonElement(CompactionUpdate.serializer(), encoded))
            if (value == absent) assertFalse(encoded.containsKey("summary"))
            if (value == cleared) {
                assertEquals(JsonNull, encoded["summary"])
                assertEquals(JsonNull, encoded["error"])
                assertEquals(JsonNull, encoded["_meta"])
            }
        }
        assertEquals("previous", MaybeUndefined.Undefined.update("previous"))
        assertNull(MaybeUndefined.Null.update("previous"))
        assertEquals("new", MaybeUndefined.Value("new").update("previous"))
    }

    @Test
    fun `notice and compaction preserve future and vendor enum strings`() {
        for (raw in listOf("_vendor", "future_value")) {
            assertEquals(NoticeSeverity.Unknown(raw), ACPJson.decodeFromString(NoticeSeverity.serializer(), "\"$raw\""))
            assertEquals(CompactionStatus.Unknown(raw), ACPJson.decodeFromString(CompactionStatus.serializer(), "\"$raw\""))
        }
    }

    @Test
    fun `malformed optional patches retain existing values and invalid summary entries are skipped`() {
        val update = ACPJson.decodeFromString(CompactionUpdate.serializer(), """{
            "compactionId":"c1","status":"failed","summary":[{}, {"type":"text","text":"Valid"}],
            "error":{},"_meta":[]
        }""")
        assertEquals(MaybeUndefined.Value(listOf(ContentBlock.Text("Valid"))), update.summary)
        assertEquals(MaybeUndefined.Undefined, update.error)
        assertEquals(MaybeUndefined.Undefined, update._meta)
        val notice = ACPJson.decodeFromString(Notice.serializer(), """{"severity":"info","title":"Title","description":{},"_meta":42}""")
        assertNull(notice.description)
        assertNull(notice._meta)
    }

    @Test
    fun `numeric optional text does not replace retained state`() {
        val update = ACPJson.decodeFromString(CompactionUpdate.serializer(),
            """{"compactionId":"c1","status":"failed","error":42}""")
        assertEquals(MaybeUndefined.Undefined, update.error)
        val notice = ACPJson.decodeFromString(Notice.serializer(),
            """{"severity":"info","title":"Title","description":false}""")
        assertNull(notice.description)
        assertFailsWith<IllegalArgumentException> { ACPJson.decodeFromString(NoticeSeverity.serializer(), "42") }
        assertFailsWith<IllegalArgumentException> { ACPJson.decodeFromString(CompactionStatus.serializer(), "false") }
    }

    @Test
    fun `session capabilities default to unsupported and markers are independent`() {
        assertNull(ClientCapabilities().session)
        for (session in listOf(ClientSessionCapabilities(notices = NoticeCapabilities()), ClientSessionCapabilities(compaction = CompactionCapabilities()))) {
            val encoded = ACPJson.encodeToJsonElement(ClientCapabilities.serializer(), ClientCapabilities(session = session)).jsonObject
            val expected = if (session.notices != null) """{"notices":{}}""" else """{"compaction":{}}"""
            assertEquals(ACPJson.parseToJsonElement(expected), encoded["session"])
        }
        assertNull(ACPJson.decodeFromString(ClientCapabilities.serializer(), """{"session":null}""").session)
    }

    @Test
    fun `malformed capability fields do not advertise support or discard a valid sibling`() {
        val caps = ACPJson.decodeFromString(ClientCapabilities.serializer(), """{"session":{"notices":false,"compaction":{}}}""")
        assertNull(caps.session?.notices)
        assertIs<CompactionCapabilities>(caps.session?.compaction)
        assertNull(ACPJson.decodeFromString(ClientCapabilities.serializer(), """{"session":true}""").session)
    }

    @OptIn(UnstableApi::class)
    @Test
    fun `notice and compaction convert both directions without losing patch presence`() {
        val updates = listOf(
            SessionUpdate.Notice(Notice(NoticeSeverity.Unknown("future"), "Title", "Detail")),
            SessionUpdate.CompactionSummaryChunk(CompactionSummaryChunk("c1", ContentBlock.Text("Chunk"))),
            SessionUpdate.CompactionUpdate(CompactionUpdate("c1", CompactionStatus.Completed)),
            SessionUpdate.CompactionUpdate(CompactionUpdate("c1", CompactionStatus.Unknown("_custom"),
                summary = MaybeUndefined.Null, error = MaybeUndefined.Null, _meta = MaybeUndefined.Null)),
            SessionUpdate.CompactionUpdate(CompactionUpdate("c1", CompactionStatus.Completed,
                summary = MaybeUndefined.Value(listOf(ContentBlock.Text("Summary"))), error = MaybeUndefined.Value("Detail"))),
        )
        for (update in updates) assertEquals(listOf(update), update.toV2().toV1())
    }

    @OptIn(UnstableApi::class)
    @Test
    fun `stateless conversions reject concrete compaction metadata with different merge semantics`() {
        val meta = buildJsonObject { put("key", "value") }
        assertFailsWith<ProtocolConversionException> {
            SessionUpdate.CompactionUpdate(CompactionUpdate("c1", CompactionStatus.Completed, _meta = MaybeUndefined.Value(meta))).toV2()
        }
        assertFailsWith<ProtocolConversionException> {
            com.agentclientprotocol.model.v2.SessionUpdate.CompactionUpdate(
                com.agentclientprotocol.model.v2.CompactionUpdate("c1", com.agentclientprotocol.model.v2.CompactionStatus.Completed,
                    _meta = MaybeUndefined.Value(meta))
            ).toV1()
        }
    }

    @OptIn(UnstableApi::class)
    @Test
    fun `capability conversion keeps v1 opt in explicit and rejects lost metadata`() {
        val converted = com.agentclientprotocol.model.v2.ClientCapabilities().toV1().session
        assertNull(converted?.notices)
        assertNull(converted?.compaction)
        assertEquals(com.agentclientprotocol.model.v2.ClientCapabilities(),
            ClientCapabilities(session = ClientSessionCapabilities(notices = NoticeCapabilities(), compaction = CompactionCapabilities())).toV2())
        assertFailsWith<ProtocolConversionException> {
            ClientCapabilities(session = ClientSessionCapabilities(_meta = buildJsonObject { put("vendor", true) })).toV2()
        }
    }
    @Test
    fun `v1 decodes notice and compaction as typed updates`() {
        val fixtures = listOf(
            """{"sessionUpdate":"notice","severity":"warning","title":"Model changed"}""",
            """{"sessionUpdate":"compaction_update","compactionId":"c1","status":"completed"}""",
            """{"sessionUpdate":"compaction_summary_chunk","compactionId":"c1","content":{"type":"text","text":"Summary"}}""",
        )

        for (fixture in fixtures) {
            val update = ACPJson.decodeFromString(SessionUpdate.serializer(), fixture)
            assertFalse(update is SessionUpdate.UnknownSessionUpdate, fixture)
            assertEquals(ACPJson.parseToJsonElement(fixture), ACPJson.encodeToJsonElement(SessionUpdate.serializer(), update))
        }
    }

    @Test
    fun `v1 retains advertised session capability objects`() {
        val fixture = """{"session":{"notices":{},"compaction":{}}}"""
        val decoded = ACPJson.decodeFromString(ClientCapabilities.serializer(), fixture)
        val encoded = ACPJson.encodeToJsonElement(ClientCapabilities.serializer(), decoded).jsonObject

        assertEquals(ACPJson.parseToJsonElement(fixture).jsonObject["session"], encoded["session"])
    }

    @Test
    fun `known notice and compaction payloads reject missing required fields`() {
        for (fixture in listOf(
            """{"sessionUpdate":"notice","title":"Missing severity"}""",
            """{"sessionUpdate":"notice","severity":"info","title":""}""",
            """{"sessionUpdate":"compaction_update","compactionId":"c1"}""",
            """{"sessionUpdate":"compaction_update","status":"completed"}""",
            """{"sessionUpdate":"compaction_summary_chunk","compactionId":"c1"}""",
            """{"sessionUpdate":"notice","severity":"info","title":123}""",
            """{"sessionUpdate":"notice","severity":123,"title":"Title"}""",
            """{"sessionUpdate":"compaction_update","compactionId":123,"status":"completed"}""",
            """{"sessionUpdate":"compaction_update","compactionId":"c1","status":123}""",
            """{"sessionUpdate":"compaction_summary_chunk","compactionId":123,"content":{"type":"text","text":"Summary"}}""",
        )) {
            assertFailsWith<IllegalArgumentException>(fixture) {
                ACPJson.decodeFromString(SessionUpdate.serializer(), fixture)
            }
        }
    }
}
