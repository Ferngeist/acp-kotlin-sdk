package com.agentclientprotocol.agent

import com.agentclientprotocol.agent.internal.RemoteClientSessionOperations
import com.agentclientprotocol.common.notify
import com.agentclientprotocol.model.*
import com.agentclientprotocol.protocol.JsonRpcCall
import com.agentclientprotocol.protocol.RequestOutcome
import com.agentclientprotocol.protocol.RpcMethodsOperations
import com.agentclientprotocol.rpc.*
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonElement
import kotlin.coroutines.CoroutineContext
import kotlin.test.*

class SessionNoticeAndCompactionTest {
    @Test
    fun `notification gates are independent and reject before sending`() = runTest {
        val notice = SessionUpdate.Notice(Notice(NoticeSeverity.Warning, "Warning"))
        val compaction = SessionUpdate.CompactionUpdate(CompactionUpdate("c1", CompactionStatus.Completed))
        val chunk = SessionUpdate.CompactionSummaryChunk(CompactionSummaryChunk("c1", ContentBlock.Text("Summary")))

        for (session in listOf(null, ClientSessionCapabilities(notices = NoticeCapabilities()),
            ClientSessionCapabilities(compaction = CompactionCapabilities()),
            ClientSessionCapabilities(notices = NoticeCapabilities(), compaction = CompactionCapabilities()))) {
            val rpc = RecordingRpc()
            val operations = RemoteClientSessionOperations(rpc, SessionId("s1"), ClientCapabilities(session = session))
            for (update in listOf(notice, compaction, chunk)) {
                val supported = if (update == notice) session?.notices != null else session?.compaction != null
                val before = rpc.notifications.size
                if (supported) {
                    operations.notify(update, null)
                    val notification = ACPJson.decodeFromJsonElement(SessionNotification.serializer(), rpc.notifications.last()!!)
                    assertEquals(SessionId("s1"), notification.sessionId)
                    assertEquals(update, notification.update)
                } else {
                    assertFailsWith<IllegalStateException> { operations.notify(update, null) }
                    assertEquals(before, rpc.notifications.size)
                }
            }
        }
    }

    private class RecordingRpc : RpcMethodsOperations {
        val notifications = mutableListOf<JsonElement?>()
        override fun sendNotificationRaw(method: AcpMethod.AcpNotificationMethod<*>, params: JsonElement?) {
            notifications += params
        }
        override suspend fun sendRequestRaw(method: MethodName, params: JsonElement?, sessionId: SessionId?): JsonElement = error("unused")
        override suspend fun sendBatchRequestRaw(calls: List<JsonRpcCall>, sessionId: SessionId?): List<Result<JsonElement>> = error("unused")
        override fun setRequestOutcomeHandlerRaw(method: AcpMethod.AcpRequestResponseMethod<*, *>, additionalContext: CoroutineContext,
            handler: suspend (JsonRpcRequest) -> RequestOutcome<JsonElement?>) = error("unused")
        override fun setNotificationHandlerRaw(method: AcpMethod.AcpNotificationMethod<*>, additionalContext: CoroutineContext,
            handler: suspend (JsonRpcNotification) -> Unit) = error("unused")
    }
}
