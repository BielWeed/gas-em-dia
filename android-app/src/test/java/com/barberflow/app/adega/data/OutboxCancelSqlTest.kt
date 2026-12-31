package com.barberflow.app.adega.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.adega.domain.EraseResult
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.data.MessagingBindingEntity
import com.barberflow.app.data.OutboxEntity
import kotlinx.coroutines.runBlocking
import com.barberflow.app.adega.conversation.OrderReply
import com.barberflow.app.adega.conversation.OrderReplyFormatter
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class OutboxCancelSqlTest {
    private val db = Room.inMemoryDatabaseBuilder(
        ApplicationProvider.getApplicationContext<Context>(),
        AppDatabase::class.java,
    ).allowMainThreadQueries().build()

    @After fun close() = db.close()

    private val chatMaria = "wa:" + "a".repeat(64)
    private val chatJoao = "wa:" + "b".repeat(64)

    private suspend fun seed() {
        db.dao().saveClient(ClientEntity(id = "cli-maria", name = "Maria Teste", phone = "11900000001"))
        db.dao().saveClient(ClientEntity(id = "cli-joao", name = "Joao Teste", phone = "11900000002"))
        db.dao().saveMessagingBinding(MessagingBindingEntity(chatMaria, "Maria", "cli-maria", paused = false, lastSeenAt = 1L))
        db.dao().saveMessagingBinding(MessagingBindingEntity(chatJoao, "Joao", "cli-joao", paused = false, lastSeenAt = 1L))
    }

    private suspend fun put(id: String, chat: String, state: String, key: String = "k:$id", body: String = "Pedido de Maria Teste, Rua das Flores 123") {
        db.dao().enqueue(OutboxEntity(id = id, conversationId = chat, body = body, deduplicationKey = key, state = state))
    }

    private suspend fun outbox(id: String): OutboxEntity = db.dao().outboxMessages().single { it.id == id }

    private suspend fun filled() {
        seed()
        put("menu", chatMaria, "PENDING")
        put("conf", chatMaria, "PENDING", key = "confirm:x|o:pedido-1")
        put("aviso", chatMaria, "PENDING", key = "handoff:x")
        put("outro", chatJoao, "PENDING")
    }

    private suspend fun cancelled() = db.dao().outboxMessages().filter { it.state == "CANCELLED" }.map { it.id }.toSet()

    @Test
    fun `cancelar tudo o que espera na conversa`() = runBlocking {
        filled()
        db.dao().cancelPendingOutbox(chatMaria)
        assertEquals(setOf("menu", "conf", "aviso"), cancelled())
    }

    @Test
    fun `cancelar so o que ficou para tras`() = runBlocking {
        filled()
        db.dao().cancelSupersededOutbox(chatMaria)
        assertEquals(setOf("menu", "aviso"), cancelled())
    }

    @Test
    fun `pausar guarda o aviso da loja e a confirmacao do pedido gravado`() = runBlocking {
        filled()
        db.dao().cancelPendingOutboxExceptHumanNotices(chatMaria)
        assertEquals(setOf("menu"), cancelled())
    }

    @Test
    fun `devolver ao robo guarda so a confirmacao do pedido gravado`() = runBlocking {
        filled()
        db.dao().cancelPendingOutboxExceptCommittedConfirmations(chatMaria)
        assertEquals(setOf("menu", "aviso"), cancelled())
    }

    @Test
    fun `cancelar uma mensagem e cancelar todas as conversas`() = runBlocking {
        filled()
        assertEquals(1, db.dao().cancelOutboxById("menu"))
        assertEquals(setOf("menu"), cancelled())
        db.dao().cancelAllPendingOutbox()
        assertEquals(setOf("menu", "conf", "aviso", "outro"), cancelled())
    }

    @Test
    fun `a confirmacao do APAGAR que o robo escreve de verdade fica guardada depois do envio`() = runBlocking {
        for (withEmojis in listOf(true, false)) {
            db.clearAllTables()
            seed()
            val text = OrderReplyFormatter(withEmojis).format(OrderReply.LgpdDeleted(openOrderNumber = null))
            put("apagado", chatMaria, "PENDING", body = text)
            put("resumo", chatMaria, "PENDING")
            assertTrue(RoomCustomerRepository(db).eraseClient("cli-maria", 5_000L) is EraseResult.Erased)
            assertEquals(1, db.dao().claimOutbox("apagado", 6_000L))
            db.dao().finishOutbox("apagado", "SENT")
            db.dao().cancelPendingOutbox(chatMaria)
            assertEquals("sem o texto, a volta dela parece fala da loja", text, outbox("apagado").body)
            assertEquals("os dados do cliente saem da fila", "", outbox("resumo").body)
        }
    }

    @Test
    fun `nenhum comando do banco tem emoji ou acento`() {
        val files = File("src/main/java").walk().filter { it.extension == "kt" }.toList()
        assertTrue("fontes não encontradas em ${File("").absolutePath}", files.size > 50)
        val annotation = Regex("""@Query\((?:[^")]|"(?:[^"\\]|\\.)*")*\)""")
        val constant = Regex("""const val \w*_SQL\w* =\s*(?:"(?:[^"\\]|\\.)*"\s*\+?\s*)+""")
        val commands = files.flatMap { file ->
            val text = file.readText()
            (annotation.findAll(text) + constant.findAll(text)).map { file.name to it.value }.toList()
        }
        assertTrue("achou só ${commands.size} comandos", commands.size > 130)
        assertEquals(emptyList<Pair<String, String>>(), commands.filter { (_, sql) -> sql.any { it.code > 127 } })
    }
}
