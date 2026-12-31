package com.barberflow.app.adega.conversation

import com.barberflow.app.adega.conversation.sample.InMemoryAdega
import com.barberflow.app.adega.conversation.sample.SampleRevenda
import com.barberflow.app.adega.conversation.sample.SampleStore
import com.barberflow.app.messaging.MediaKind
import kotlinx.coroutines.runBlocking

/** Um cliente conversando com o robô da revenda de exemplo, em memória. */
internal class GasPhone(
    sample: SampleStore = SampleRevenda.gasDoBairro(),
    private val withEmojis: Boolean = true,
) {
    val store: InMemoryAdega = sample.toInMemory(nextOrderNumber = 41)
    private val runner = OrderTurnRunner(
        catalog = store,
        store = store,
        orders = store,
        customers = store,
        writes = store,
        sessions = store,
        storeStatus = DefaultStoreStatusProvider,
    )
    var now: Long = 1_767_104_400_000L
    val transcript = StringBuilder()
    lateinit var last: OrderTurnOutcome

    val state: OrderConversationState get() = last.state
    val step: OrderStep get() = last.step
    val items: List<String> get() = state.cart.map { "${it.quantity} ${it.productName} ${it.customerBringsDeposit}" }

    /** Manda [text] e devolve a resposta (`""` = o robô ficou calado). */
    fun say(text: String, media: MediaKind = MediaKind.TEXT): String = runBlocking {
        now += 20_000L
        last = runner.run(
            conversationId = "conversa",
            clientId = "cliente",
            input = OrderInput(text, media),
            now = now,
            withEmojis = withEmojis,
            timeoutMinutes = 30,
        )
        transcript.append("CLIENTE: ").append(text).append("\n").append(last.reply ?: "(calado)").append("\n[").append(last.step).append("]\n\n")
        last.reply.orEmpty()
    }

    /** Manda [text] enquanto a resposta anterior do robô ainda não saiu. */
    fun burst(text: String): String = runBlocking {
        now += 2_000L
        last = runner.executeWithSession(
            stored = store.load("conversa"),
            conversationId = "conversa",
            clientId = "cliente",
            input = OrderInput(text, MediaKind.TEXT),
            now = now,
            withEmojis = withEmojis,
            timeoutMinutes = 30,
            reviewUndelivered = false,
            screenUndelivered = true,
        )
        store.save("conversa", "cliente", last.state, now)
        last.reply.orEmpty()
    }

    fun all(vararg texts: String): String = texts.map { say(it) }.last()

    /** Cliente com nome já dito, parado depois do primeiro cumprimento. */
    fun known(): GasPhone = apply { all("oi", "João") }
}
