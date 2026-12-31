package com.barberflow.app.adega.conversation

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.adega.conversation.sample.SampleCatalog
import com.barberflow.app.adega.data.OrderStore
import com.barberflow.app.adega.data.RoomCatalogRepository
import com.barberflow.app.adega.data.RoomCustomerRepository
import com.barberflow.app.adega.data.RoomStoreRepository
import com.barberflow.app.adega.data.toEntity
import com.barberflow.app.adega.domain.AttentionReason
import com.barberflow.app.adega.domain.OrderWithItems
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.BotSettingsEntity
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.messaging.ConversationBinding
import com.barberflow.app.messaging.ConversationBindings
import com.barberflow.app.messaging.FakeMessagingAdapter
import com.barberflow.app.messaging.MediaKind
import com.barberflow.app.messaging.MessagingAdapter
import com.barberflow.app.messaging.MessagingSettings
import com.barberflow.app.messaging.OperationalBatch
import com.barberflow.app.messaging.OperationalEvent
import com.barberflow.app.messaging.OperationalIdentitySource
import com.barberflow.app.messaging.OperationalMessageProcessor
import com.barberflow.app.messaging.SendResult
import com.barberflow.app.messaging.deliverOperationalReply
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
import java.time.LocalDate
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class GasLeakProcessorTest {
    private companion object {
        const val DB_NAME = "gas-leak-processor.db"
    }


    private val context: Context = ApplicationProvider.getApplicationContext()
    private val zone: ZoneId = ZoneId.of("America/Sao_Paulo")
    private val clock: Long = LocalDate.of(2026, 12, 17)
        .atTime(21, 0)
        .atZone(zone)
        .toInstant()
        .toEpochMilli()
    private val chat: String = "wa:" + "a".repeat(64)

    private lateinit var db: AppDatabase
    private lateinit var bindings: ConversationBindings
    private lateinit var fake: FakeMessagingAdapter
    private var orderKeySeq: Int = 0
    private var eventSeq: Int = 0

    private fun open(): AppDatabase =
        Room.databaseBuilder(context, AppDatabase::class.java, DB_NAME).build()

    private fun orderEngine(): OrderInboundEngine = OrderInboundEngine { database ->
        roomOrderTurnRunner(
            db = database,
            storeStatus = DefaultStoreStatusProvider,
            newOrderKey = { "ord-${++orderKeySeq}" },
        )
    }

    private suspend fun allOrders(): List<OrderWithItems> {
        val store = OrderStore(db)
        return store.ordersBetween(0L, Long.MAX_VALUE).map { requireNotNull(store.order(it.id)) }
    }

    private suspend fun attentionFor(conversationId: String): AttentionReason? =
        bindings.get(conversationId)?.attentionReason?.let(AttentionReason::valueOf)

    private fun event(
        id: String,
        body: String = "Oi",
        own: Boolean = false,
        time: Long = clock,
        mediaKind: MediaKind = MediaKind.TEXT,
    ): OperationalEvent = OperationalEvent(
        eventKey = id,
        body = body,
        timestamp = time,
        own = own,
        media = mediaKind != MediaKind.TEXT,
        mediaKind = mediaKind,
    )

    private fun batch(
        vararg events: OperationalEvent,
        conversationId: String = chat,
        label: String = "Lucas",
    ): OperationalBatch = OperationalBatch(
        identityHash = conversationId,
        identitySource = OperationalIdentitySource.SHORTCUT,
        displayLabel = label,
        events = events.toList(),
    )

    private fun processor(
        adapter: MessagingAdapter = fake,
        gate: suspend () -> Boolean = { true },
        now: () -> Long = { clock },
        onDispatch: (ConversationBinding) -> Unit = {},
        settings: MessagingSettings? = null,
    ): OperationalMessageProcessor = OperationalMessageProcessor(
        db = db,
        adapter = adapter,
        enabled = gate,
        now = now,
        onDispatch = onDispatch,
        settings = settings,
        conversationEngine = orderEngine(),
    )

    private fun hasInboundEvent(eventKey: String): Boolean =
        db.openHelper.writableDatabase.query(
            SimpleSQLiteQuery("SELECT 1 FROM inbound_events WHERE eventKey = ? LIMIT 1", arrayOf<Any>(eventKey)),
        ).use { cursor -> cursor.moveToFirst() }

    private fun chatFor(index: Int): String =
        "wa:" + index.toString(16).padStart(64, '0')

    private suspend fun registerLinkedClient(
        conversationId: String,
        clientId: String,
        name: String,
        observeAt: Long = clock,
    ) {
        val registeredAt = clock - 86_400_000L
        db.dao().saveClient(
            ClientEntity(
                id = clientId,
                name = name,
                phone = "",
                source = "whatsapp",
                nameConfirmed = true,
                age18ConfirmedAt = registeredAt,
                lgpdNoticeShownAt = registeredAt,
                createdAt = registeredAt,
            ),
        )
        bindings.observe(conversationId, name, observeAt)
        assertTrue(bindings.link(conversationId, clientId))
        assertTrue(bindings.resume(conversationId, 0))
    }

    private suspend fun sendThroughOperationalPipeline(
        settings: MessagingSettings,
        targetChat: String,
        label: String,
        eventKey: String,
        messageBody: String,
        timestamp: Long,
    ): SendResult? {
        var expectedBinding: ConversationBinding? = null
        val allowed: suspend () -> Boolean = {
            settings.operationalEnabled && !settings.paused && settings.listenerConnected
        }
        val gatedAdapter = object : MessagingAdapter {
            override suspend fun send(conversationId: String, body: String): SendResult =
                deliverOperationalReply(
                    bindings = bindings,
                    settings = settings,
                    expected = expectedBinding,
                    conversationId = conversationId,
                    now = { timestamp },
                    extraPermitted = { true },
                    effect = {
                        fake.sent += conversationId to body
                        SendResult.Sent
                    },
                )
        }
        val result = processor(
            adapter = gatedAdapter,
            gate = allowed,
            now = { timestamp },
            onDispatch = { expectedBinding = it },
            settings = settings,
        ).process(
            batch(
                event(eventKey, messageBody, time = timestamp),
                conversationId = targetChat,
                label = label,
            ),
        )
        if (result != null) settings.recordOperationalResult(result)
        return result
    }

    @Before
    fun setup() = runBlocking<Unit> {
        MessagingSettings(context).apply {
            setListenerConnected(false)
            clearLocalData()
        }
        context.deleteDatabase(DB_NAME)
        db = open()
        bindings = ConversationBindings(db)
        fake = FakeMessagingAdapter()
        orderKeySeq = 0
        eventSeq = 0
        db.dao().saveSettings(BotSettingsEntity(paused = true))
        val sample = SampleCatalog.adegaDoZe()
        val catalog = RoomCatalogRepository(db)
        val store = RoomStoreRepository(db)
        db.store().upsertSettings(sample.settings.toEntity(nextOrderNumber = 14))
        sample.hours.forEach { store.saveHours(it) }
        sample.neighborhoods.forEach { store.saveNeighborhood(it) }
        sample.categories.forEach { catalog.saveCategory(it) }
        sample.products.forEach { assertTrue(catalog.saveProduct(it)) }
        sample.variants.forEach { assertTrue(catalog.saveVariant(it)) }
        registerLinkedClient(chat, "client", "Lucas")
    }

    @After
    fun teardown() {
        MessagingSettings(context).apply {
            setListenerConnected(false)
            clearLocalData()
        }
        db.close()
        context.deleteDatabase(DB_NAME)
    }

    private suspend fun turn(t: Long, vararg events: OperationalEvent): SendResult? = processor(now = { t }).process(batch(*events))

    private suspend fun ownerAnswered(): Long {
        var t = clock
        assertEquals(SendResult.Sent, turn(t, event("m1", "Oi", time = t)))
        t += 1_000L
        turn(t, event("dono", "Pode deixar que eu te atendo por aqui", own = true, time = t))
        assertTrue(bindings.get(chat)!!.paused)
        return t
    }

    @Test
    fun `cheiro de gas fura a pausa da conversa e a loja e avisada`() = runBlocking<Unit> {
        val t = ownerAnswered() + 1_000L
        assertEquals(SendResult.Sent, turn(t, event("vaza", "to sentindo cheiro de gas aqui", time = t)))
        assertTrue(fake.sent.last().second, fake.sent.last().second.contains("193"))
        assertEquals(AttentionReason.HUMAN, attentionFor(chat))
        assertEquals(OrderStep.HANDOFF, RoomOrderSessionStore(db).load(chat)?.state?.step)
    }

    @Test
    fun `com voce, vazamento com erro de digitacao e pergunta de preco e respondido`() = runBlocking<Unit> {
        val t = ownerAnswered() + 1_000L
        assertEquals(SendResult.Sent, turn(t, event("vaza", "ta saindo gas da mangera qto custa outra", time = t)))
        assertTrue(fake.sent.last().second, fake.sent.last().second.contains("193"))
        assertEquals(AttentionReason.HUMAN, attentionFor(chat))
    }

    @Test
    fun `quem pediu a loja e espera tambem e orientado no vazamento`() = runBlocking<Unit> {
        var t = clock
        assertEquals(SendResult.Sent, turn(t, event("m1", "Oi", time = t)))
        t += 1_000L
        assertEquals(SendResult.Sent, turn(t, event("m2", "atendente", time = t)))
        assertEquals(AttentionReason.HUMAN, attentionFor(chat))
        t += 1_000L
        assertEquals(SendResult.Sent, turn(t, event("vaza", "vazndo gas aqui, quanto custa a mangueira?", time = t)))
        assertTrue(fake.sent.last().second, fake.sent.last().second.contains("193"))
    }

    @Test
    fun `vazamento em duas mensagens seguidas e respondido, juntas ou separadas`() = runBlocking<Unit> {
        val pairs = listOf(
            "tá saindo gás" to "quanto custa a mangueira?", "quanto tá saindo o gás?" to "é que tá vazando aqui",
            "a mangueira tá" to "saindo gás", "tô sentindo um cheiro" to "de gás", "me vê um gás" to "vem logo, tô tonto com esse cheiro",
        )
        var t = clock
        for ((i, pair) in pairs.withIndex()) for (together in listOf(true, false)) {
            db.dao().deleteConversation(chat)
            db.dao().saveMessagingBinding(bindings.get(chat)!!.copy(paused = false, attentionReason = null, attentionAt = null))
            t += 3_600_000L
            assertEquals(SendResult.Sent, turn(t, event("oi$i$together", "Oi", time = t)))
            val before = fake.sent.size
            t += 60_000L
            val first = event("a$i$together", pair.first, time = t)
            val second = event("b$i$together", pair.second, time = t + 2_000L)
            t += 2_000L
            if (together) {
                turn(t, first, second)
            } else {
                turn(t - 2_000L, first)
                turn(t, second)
            }
            val sent = fake.sent.drop(before).map { it.second }
            assertTrue("$pair juntas=$together: $sent", sent.any { it.contains("193") })
            assertEquals("$pair juntas=$together", AttentionReason.HUMAN, attentionFor(chat))
        }
    }

    @Test
    fun `video ou foto com legenda de vazamento avisa, com e sem com voce`() = runBlocking<Unit> {
        var t = clock
        for (kind in listOf(MediaKind.OTHER, MediaKind.IMAGE_WITH_CAPTION)) for (paused in listOf(false, true)) {
            db.dao().deleteConversation(chat)
            db.dao().saveMessagingBinding(bindings.get(chat)!!.copy(paused = false, attentionReason = null, attentionAt = null))
            t += 3_600_000L
            assertEquals(SendResult.Sent, turn(t, event("oi$kind$paused", "Oi", time = t)))
            if (paused) {
                t += 1_000L
                turn(t, event("dono$kind", "Eu te atendo por aqui", own = true, time = t))
                assertTrue(bindings.get(chat)!!.paused)
            }
            t += 60_000L
            assertEquals("$kind pausada=$paused", SendResult.Sent, turn(t, event("v$kind$paused", "🎥 tá vazando gás aqui", time = t, mediaKind = kind)))
            assertTrue(fake.sent.last().second, fake.sent.last().second.contains("193"))
            assertEquals(AttentionReason.HUMAN, attentionFor(chat))
        }
    }

    @Test
    fun `reacao que cita vazamento nao avisa`() = runBlocking<Unit> {
        var t = clock
        assertEquals(SendResult.Sent, turn(t, event("m1", "Oi", time = t)))
        val before = fake.sent.size
        t += 1_000L
        turn(t, event("r1", "Reagiu com 👍 a \"tá vazando gás\"", time = t, mediaKind = MediaKind.REACTION))
        assertEquals(before, fake.sent.size)
    }

    @Test
    fun `mensagem comum na pausa continua com a loja`() = runBlocking<Unit> {
        val t = ownerAnswered() + 1_000L
        val before = fake.sent.size
        assertNull(turn(t, event("comum", "me vê um gás", time = t)))
        assertEquals(before, fake.sent.size)
    }

    @Test
    fun `cheiro de gas no mesmo lote de uma fala da loja e respondido`() = runBlocking<Unit> {
        var t = clock
        assertEquals(SendResult.Sent, turn(t, event("m1", "Oi", time = t)))
        t += 2_000L
        assertEquals(
            SendResult.Sent,
            turn(t, event("dono", "Já te respondo", own = true, time = t - 1_000L), event("vaza", "tá vazando gás", time = t)),
        )
        assertTrue(fake.sent.last().second, fake.sent.last().second.contains("193"))
    }

    @Test
    fun `quatro avisos de cheiro de gas no mesmo lote recebem a orientacao`() = runBlocking<Unit> {
        var t = clock
        assertEquals(SendResult.Sent, turn(t, event("m1", "Oi", time = t)))
        t += 10_000L
        val before = fake.sent.size
        val said = listOf("tá vazando gás", "cheiro forte de gás", "socorro, tá vazando gás", "me ajuda, cheiro de gás")
        assertEquals(SendResult.Sent, turn(t, *said.mapIndexed { i, text -> event("v$i", text, time = t - 4_000L + i * 1_000L) }.toTypedArray()))
        assertEquals("uma orientação só", before + 1, fake.sent.size)
        assertTrue(fake.sent.last().second, fake.sent.last().second.contains("193"))
        assertEquals(AttentionReason.HUMAN, attentionFor(chat))
    }

    @Test
    fun `resposta dada entre a fala da loja e o cheiro de gas nao fecha pedido`() = runBlocking<Unit> {
        var t = clock
        assertEquals(SendResult.Sent, turn(t, event("m1", "Oi", time = t)))
        t += 10_000L
        val before = fake.sent.size
        turn(
            t,
            event("dono", "deixa que eu vejo", own = true, time = t - 3_000L),
            event("um", "1", time = t - 2_000L),
            event("vaza", "cheiro de gás", time = t - 1_000L),
        )
        assertEquals("só a orientação", before + 1, fake.sent.size)
        assertTrue(fake.sent.last().second, fake.sent.last().second.contains("193"))
    }

    @Test
    fun `fala da loja depois do cheiro de gas continua mandando`() = runBlocking<Unit> {
        var t = clock
        assertEquals(SendResult.Sent, turn(t, event("m1", "Oi", time = t)))
        val before = fake.sent.size
        t += 2_000L
        assertNull(turn(t, event("vaza", "tá vazando gás", time = t - 1_000L), event("dono", "Feche o registro, já estou indo", own = true, time = t)))
        assertEquals(before, fake.sent.size)
    }

    @Test
    fun `contato bloqueado e robo desligado ficam calados`() = runBlocking<Unit> {
        var t = clock
        assertEquals(SendResult.Sent, turn(t, event("m1", "Oi", time = t)))
        val before = fake.sent.size
        t += 1_000L
        val off = processor(now = { t }, gate = { false }).process(batch(event("vaza1", "cheiro de gás", time = t)))
        assertTrue("$off", off != SendResult.Sent)
        db.dao().saveMessagingBinding(bindings.get(chat)!!.copy(blocked = true))
        t += 1_000L
        assertNull(turn(t, event("vaza2", "cheiro de gás", time = t)))
        assertEquals(before, fake.sent.size)
    }
}
