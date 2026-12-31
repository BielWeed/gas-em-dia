package com.barberflow.app.adega.conversation

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.adega.conversation.sample.InMemoryAdega
import com.barberflow.app.adega.conversation.sample.SampleRevenda
import com.barberflow.app.adega.data.toEntity
import com.barberflow.app.adega.domain.CustomerProfile
import com.barberflow.app.adega.domain.CustomerRepository
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.messaging.InboundTurn
import com.barberflow.app.messaging.InboundTurnResult
import com.barberflow.app.messaging.MediaKind
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Pedido em dois balões, com a fila de envio de verdade: o segundo chega antes de a resposta do primeiro sair. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class OrderBurstTest {
    private val chat = "wa:" + "b".repeat(64)
    private lateinit var db: AppDatabase
    private lateinit var revenda: InMemoryAdega
    private var now = 1_767_104_400_000L
    private var seq = 0

    /** O nome fica no banco; o resto do cadastro, na revenda em memória. */
    private class NamesFromRoom(private val db: AppDatabase, private val revenda: InMemoryAdega) : CustomerRepository by revenda {
        override suspend fun profile(clientId: String): CustomerProfile? {
            val client = db.dao().client(clientId) ?: return null
            return revenda.profile(clientId)?.copy(name = client.name, nameConfirmed = client.nameConfirmed)
        }
    }

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        revenda = SampleRevenda.gasDoBairro().toInMemory(nextOrderNumber = 41)
        runBlocking { db.store().upsertSettings(revenda.settings().toEntity(nextOrderNumber = 41)) }
    }

    @After
    fun tearDown() = db.close()

    private suspend fun seed(name: String, confirmed: Boolean) {
        db.dao().saveClient(ClientEntity(id = "c", name = name, phone = "", source = "whatsapp", nameConfirmed = confirmed, createdAt = now))
        revenda.addCustomer(clientId = "c", name = name, phone = "", nameConfirmed = confirmed, createdAt = now)
    }

    /** Cada lote do processador abre um coordenador novo. */
    private fun coordinator() = OrderConversationCoordinator(
        db,
        OrderTurnRunner(
            catalog = revenda, store = revenda, orders = revenda, customers = NamesFromRoom(db, revenda), writes = RoomOrderCustomerWrites(db),
            sessions = RoomOrderSessionStore(db), storeStatus = DefaultStoreStatusProvider,
        ),
        isBlocked = { false },
    )

    private suspend fun say(text: String, coordinator: OrderConversationCoordinator = coordinator()): InboundTurnResult {
        now += 2_000L
        return coordinator.process(
            InboundTurn(eventId = "ev-${++seq}", conversationId = chat, clientId = "c", body = text, mediaKind = MediaKind.TEXT, now = now),
            preservePendingPrompt = true,
        )
    }

    /** Manda e deixa a resposta sair. */
    private suspend fun sayAndRead(text: String): String {
        val result = say(text)
        val id = requireNotNull(result.outboxId) { text }
        assertEquals(1, db.dao().claimOutbox(id, now))
        db.dao().finishOutbox(id, "SENT")
        return result.reply.orEmpty()
    }

    private suspend fun state() = requireNotNull(RoomOrderSessionStore(db).load(chat)).state
    private suspend fun items() = state().cart.map { "${it.quantity} ${it.productName} ${it.customerBringsDeposit}" }
    private suspend fun queued() = db.dao().pendingOutboxForConversation(chat)

    @Test
    fun `segundo balao em outro lote soma e a resposta velha nao sai`() = runBlocking<Unit> {
        seed("João", confirmed = true)
        say("quero um gás")
        say("e uma água")
        assertEquals(listOf("1 Gás P13 null", "1 Água 20 L null"), items())
        val reply = queued().single().body
        assertTrue(reply, reply.contains("Ficou no pedido: *1 Água 20 L*") && reply.contains("Você tem o *botijão vazio*"))
    }

    @Test
    fun `segundo balao no mesmo lote tambem soma`() = runBlocking<Unit> {
        seed("João", confirmed = true)
        val batch = coordinator()
        say("quero um gás", batch)
        say("e uma água", batch)
        assertEquals(listOf("1 Gás P13 null", "1 Água 20 L null"), items())
        assertEquals(1, queued().size)
    }

    @Test
    fun `segundo balao corrige a quantidade e a conversa curta continua sem mudar nada`() = runBlocking<Unit> {
        seed("João", confirmed = true)
        say("quero um gás")
        val first = queued().single().id
        for (text in listOf("por favor", "obrigado", "quero um gás", "1")) {
            say(text)
            assertEquals(text, listOf("1 Gás P13 null"), items())
            assertEquals(text, first, queued().single().id)
        }
        say("na verdade são dois")
        assertEquals(listOf("2 Gás P13 null"), items())
        assertEquals(1, queued().size)
    }

    @Test
    fun `com quantos vazios na fila a agua entra e nao cobra botijao`() = runBlocking<Unit> {
        seed("João", confirmed = true)
        say("3 gás")
        say("e uma água")
        assertEquals(listOf("3 Gás P13 null", "1 Água 20 L null"), items())
    }

    @Test
    fun `quem ainda nao disse o nome tem o pedido guardado`() = runBlocking<Unit> {
        seed("Contato", confirmed = false)
        val question = say("oi")
        assertEquals(question.outboxId, say("quero um gás").outboxId)
        assertEquals(question.outboxId, say("e uma água").outboxId)
        assertNull("João antes da pergunta não vale", say("João").reply)
        assertEquals(1, db.dao().claimOutbox(question.outboxId!!, now))
        db.dao().finishOutbox(question.outboxId!!, "SENT")
        val reply = sayAndRead("João")
        assertEquals(setOf("1 Gás P13 null", "1 Água 20 L null"), items().toSet())
        assertTrue(reply, reply.contains("Prazer, João"))
    }

    @Test
    fun `cancelar e corrigir logo depois da rua nao entram no endereco nem somem`() = runBlocking<Unit> {
        for ((text, expected) in listOf("cancelar" to "Ainda não fiz este pedido", "na verdade são dois" to "essa eu não entendi", "quero 2 gás" to "essa eu não entendi")) {
            tearDown()
            setUp()
            seed("João", confirmed = true)
            for (step in listOf("quero um gás", "tenho", "centro")) sayAndRead(step)
            assertEquals(OrderStep.ADDRESS_TEXT, state().step)
            say("Rua B, 45")
            val reply = say(text).reply.orEmpty()
            assertEquals(text, "Rua B, 45", state().address)
            assertEquals(text, OrderStep.PAYMENT, state().step)
            assertTrue("$text: $reply", reply.contains(expected) && reply.contains("Pix"))
        }
    }

    @Test
    fun `cancelar logo depois do cumprimento responde do pedido feito`() = runBlocking<Unit> {
        seed("João", confirmed = true)
        for (step in listOf("um gás", "tenho", "centro", "Rua B, 45", "pix", "1")) sayAndRead(step)
        assertEquals(OrderStep.COMPLETE, state().step)
        say("boa tarde")
        val reply = say("quero cancelar").reply.orEmpty()
        assertTrue(reply, reply.contains("*#41*") && reply.contains("continua valendo"))
    }

    @Test
    fun `agua escrita antes da pergunta do bairro entra no pedido`() = runBlocking<Unit> {
        seed("João", confirmed = true)
        sayAndRead("um gás")
        say("tenho")
        say("e uma água")
        assertEquals(listOf("1 Gás P13 true", "1 Água 20 L null"), items())
    }

    @Test
    fun `complemento logo depois da rua continua no endereco`() = runBlocking<Unit> {
        seed("João", confirmed = true)
        for (step in listOf("quero um gás", "tenho", "centro")) sayAndRead(step)
        say("Rua B, 45")
        say("portão azul")
        say("casa 2, perto da padaria")
        say("não posso descer, deixa na portaria")
        assertEquals("Rua B, 45, portão azul, casa 2, perto da padaria, não posso descer, deixa na portaria", state().address)
        assertFalse(queued().isEmpty())
    }
}
