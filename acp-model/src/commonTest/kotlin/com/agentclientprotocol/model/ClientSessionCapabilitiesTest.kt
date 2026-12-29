package com.agentclientprotocol.model

import com.agentclientprotocol.annotations.UnstableApi
import com.agentclientprotocol.model.v2.conversion.ProtocolConversionException
import com.agentclientprotocol.model.v2.conversion.toV1
import com.agentclientprotocol.model.v2.conversion.toV2
import com.agentclientprotocol.rpc.ACPJson
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ClientSessionCapabilitiesTest {
    @Test
    fun `all v1 session capabilities and nested metadata survive wire round trips`() {
        for (fixture in listOf(
            "{}",
            """{"configOptions":{}}""",
            """{"configOptions":{"boolean":{}}}""",
            """{"notices":{},"compaction":{},"configOptions":{"boolean":{}}}""",
            """{"_meta":{"session":1},"configOptions":{"_meta":{"config":2},"boolean":{"_meta":{"boolean":3}}}}""",
        )) {
            val decoded = ACPJson.decodeFromString(ClientSessionCapabilities.serializer(), fixture)
            assertEquals(ACPJson.parseToJsonElement(fixture), ACPJson.encodeToJsonElement(ClientSessionCapabilities.serializer(), decoded))
        }
    }

    @OptIn(UnstableApi::class)
    @Test
    fun `typed initialization capabilities advertise every supported session extension`() {
        val capabilities = ClientCapabilities(session = ClientSessionCapabilities(
            notices = NoticeCapabilities(),
            compaction = CompactionCapabilities(),
            configOptions = SessionConfigOptionsCapabilities(boolean = BooleanConfigOptionCapabilities()),
        ))
        val encoded = ACPJson.encodeToJsonElement(ClientCapabilities.serializer(), capabilities)
        val expected = ACPJson.parseToJsonElement(
            """{"terminal":false,"session":{"notices":{},"compaction":{},"configOptions":{"boolean":{}}}}"""
        )
        assertEquals(expected, encoded)
        assertEquals(capabilities, ACPJson.decodeFromJsonElement(ClientCapabilities.serializer(), encoded))
    }

    @Test
    fun `malformed config capability markers default independently to unsupported`() {
        val cases = listOf(
            """{"notices":{},"configOptions":false}""" to """{"notices":{}}""",
            """{"configOptions":null}""" to "{}",
            """{"configOptions":{"boolean":true}}""" to """{"configOptions":{}}""",
            """{"configOptions":{"boolean":null}}""" to """{"configOptions":{}}""",
            """{"configOptions":{"_meta":false,"boolean":{"_meta":42}}}""" to """{"configOptions":{"boolean":{}}}""",
        )
        for ((fixture, expected) in cases) {
            val decoded = ACPJson.decodeFromString(ClientSessionCapabilities.serializer(), fixture)
            assertEquals(ACPJson.parseToJsonElement(expected), ACPJson.encodeToJsonElement(ClientSessionCapabilities.serializer(), decoded))
        }
    }

    @Test
    fun `session capability metadata ignores nonobjects and rejects invalid outbound metadata`() {
        for (invalid in listOf("false", "42", "[]", "\"text\"")) {
            val fixture = """{"_meta":$invalid,"configOptions":{"_meta":$invalid,"boolean":{"_meta":$invalid}}}"""
            val decoded = ACPJson.decodeFromString(ClientSessionCapabilities.serializer(), fixture)
            assertEquals(ACPJson.parseToJsonElement("""{"configOptions":{"boolean":{}}}"""),
                ACPJson.encodeToJsonElement(ClientSessionCapabilities.serializer(), decoded))
            val meta = ACPJson.parseToJsonElement(invalid)
            for (caps in listOf(
                ClientSessionCapabilities(_meta = meta),
                ClientSessionCapabilities(configOptions = SessionConfigOptionsCapabilities(_meta = meta)),
                ClientSessionCapabilities(configOptions = SessionConfigOptionsCapabilities(boolean = BooleanConfigOptionCapabilities(_meta = meta))),
            )) {
                assertFailsWith<IllegalArgumentException> {
                    ACPJson.encodeToJsonElement(ClientSessionCapabilities.serializer(), caps)
                }
            }
        }
    }

    @OptIn(UnstableApi::class)
    @Test
    fun `conversion drops baseline boolean marker but rejects unrepresentable metadata`() {
        val supported = ACPJson.decodeFromString(ClientCapabilities.serializer(), """{"session":{"configOptions":{"boolean":{}}}}""")
        assertEquals(com.agentclientprotocol.model.v2.ClientCapabilities(), supported.toV2())
        assertEquals(supported.session, supported.toV2().toV1().session)

        for (fixture in listOf(
            """{"configOptions":{"_meta":{"vendor":true}}}""",
            """{"configOptions":{"boolean":{"_meta":{"vendor":true}}}}""",
        )) {
            val caps = ACPJson.decodeFromString(ClientCapabilities.serializer(), """{"session":$fixture}""")
            assertFailsWith<ProtocolConversionException> { caps.toV2() }
        }
    }
}
