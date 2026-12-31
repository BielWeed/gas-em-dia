package com.barberflow.app.adega.conversation

import com.barberflow.app.adega.conversation.sample.InMemoryAdega
import com.barberflow.app.adega.conversation.sample.SampleCatalog
import com.barberflow.app.adega.domain.CreateOrderResult
import com.barberflow.app.adega.domain.OrderDraft
import com.barberflow.app.adega.domain.OrderDraftItem
import com.barberflow.app.adega.domain.OrderRejection
import com.barberflow.app.adega.domain.OrderStatus
import com.barberflow.app.adega.domain.PaymentMethod
import com.barberflow.app.adega.domain.StatusChangeResult
import com.barberflow.app.adega.domain.Temperature
import com.barberflow.app.messaging.MediaKind
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

/**
 * A mesma regra do limite, agora de ponta a ponta sobre o simulador em memória (o que a tela "Testar o robô" e os
 * testes de conversa usam): número novo = 1 pedido em andamento; conhecido (já teve entrega) = sem limite; pedido
 * aberto há 12 h ou mais não conta; cancelar ou entregar libera. Tem de bater com o banco de verdade (OrderStore).
 */
class OpenOrderLimitEndToEndTest {
    private val zone: ZoneId = ZoneId.of("America/Sao_Paulo")
    private val hourMs = 60L * 60_000L
    private val t0 = 1_797_500_000_000L

    private fun newAdega(legacyMax: Int = 2): InMemoryAdega {
        val revenda = InMemoryAdega(zone = zone, clock = { t0 })
        val sample = SampleCatalog.adegaDoZe()
        revenda.seed(sample.copy(settings = sample.settings.copy(maxOpenOrdersPerClient = legacyMax)))
        for (id in listOf("c-1", "c-2")) {
            revenda.addCustomer(
                clientId = id,
                name = "Cliente $id",
                nameConfirmed = true,
                age18ConfirmedAt = t0 - 60_000L,
                lgpdNoticeShownAt = t0 - 60_000L,
                createdAt = t0 - 120_000L,
            )
        }
        return revenda
    }

    private fun runnerOver(revenda: InMemoryAdega) = OrderTurnRunner(
        catalog = revenda,
        store = revenda,
        orders = revenda,
        customers = revenda,
        writes = revenda,
        sessions = revenda,
        newOrderKey = { "state-key" },
    )

    private fun draft(key: String, clientId: String = "c-1") = OrderDraft(
        orderKey = key,
        clientId = clientId,
        conversationId = null,
        items = listOf(
            OrderDraftItem(
                productId = SampleCatalog.PROD_HEINEKEN_ID,
                variantId = SampleCatalog.VAR_HEINEKEN_FARDO_ID,
                temperature = Temperature.COLD,
                quantity = 1,
                expectedUnitPriceCents = 6490L,
            ),
        ),
        customerBringsDeposit = null,
        neighborhoodId = SampleCatalog.NB_CENTRO_ID,
        deliveryAddress = "Rua das Flores, 123",
        paymentMethod = PaymentMethod.PIX,
        expectedTotalCents = 6490L + 500L,
    )

    private suspend fun InMemoryAdega.place(key: String, now: Long, clientId: String = "c-1"): CreateOrderResult =
        createOrder(draft(key, clientId), now)

    private suspend fun InMemoryAdega.deliver(orderKey: String, now: Long) {
        for (to in listOf(OrderStatus.ACCEPTED, OrderStatus.OUT_FOR_DELIVERY, OrderStatus.DELIVERED)) {
            assertTrue(moveStatus(orderKey, to, now) is StatusChangeResult.Moved)
        }
    }

    private suspend fun OrderTurnRunner.say(text: String, clientId: String, now: Long): OrderTurnOutcome =
        run(
            conversationId = "conv-$clientId",
            clientId = clientId,
            input = OrderInput(text, MediaKind.TEXT),
            now = now,
            withEmojis = true,
            timeoutMinutes = 30,
        )

    private fun orderNumber(result: CreateOrderResult): Int = (result as CreateOrderResult.Created).order.order.orderNumber

    @Test
    fun `new number can place the first order but the second is stopped, and delivering the first frees it`() = runBlocking {
        val revenda = newAdega()
        val first = revenda.place("k-1", t0)
        assertTrue(first is CreateOrderResult.Created)

        val second = revenda.place("k-2", t0 + 60_000L)
        val rejection = (second as CreateOrderResult.Rejected).reason as OrderRejection.TooManyOpenOrders
        assertEquals(1, rejection.open)
        assertEquals(1, rejection.max)

        revenda.deliver("k-1", t0 + 30 * 60_000L)
        assertTrue(revenda.place("k-2", t0 + hourMs) is CreateOrderResult.Created)
    }

    @Test
    fun `the legacy limit saved in the store settings has no effect on the new rule`() = runBlocking {
        // Loja existente com o valor antigo (2, ou até 20) gravado: o número novo continua limitado a 1.
        for (legacy in listOf(2, 20)) {
            val revenda = newAdega(legacyMax = legacy)
            assertTrue(revenda.place("k-1", t0) is CreateOrderResult.Created)
            assertTrue("legado=$legacy", revenda.place("k-2", t0 + 60_000L) is CreateOrderResult.Rejected)
        }
        // E o valor 1 gravado também não limita quem já é conhecido.
        val known = newAdega(legacyMax = 1)
        assertTrue(known.place("k-0", t0) is CreateOrderResult.Created)
        known.deliver("k-0", t0 + 60_000L)
        for (i in 1..3) {
            assertTrue("pedido $i", known.place("k-$i", t0 + hourMs + i) is CreateOrderResult.Created)
        }
    }

    @Test
    fun `known customer places three orders in a row`() = runBlocking {
        val revenda = newAdega()
        assertTrue(revenda.place("k-0", t0) is CreateOrderResult.Created)
        revenda.deliver("k-0", t0 + 60_000L)

        for (i in 1..3) {
            assertTrue("pedido $i", revenda.place("k-$i", t0 + hourMs + i) is CreateOrderResult.Created)
        }
        assertEquals(3, revenda.openOrdersForClient("c-1").size)
    }

    @Test
    fun `an order open for 12 hours or more no longer counts against a new number`() = runBlocking {
        val revenda = newAdega()
        assertTrue(revenda.place("k-1", t0) is CreateOrderResult.Created)

        assertTrue(revenda.place("k-2", t0 + 12 * hourMs - 60_000L) is CreateOrderResult.Rejected)
        assertTrue(revenda.place("k-2", t0 + 12 * hourMs) is CreateOrderResult.Created)
    }

    @Test
    fun `cancelling the open order frees a new number`() = runBlocking {
        val revenda = newAdega()
        assertTrue(revenda.place("k-1", t0) is CreateOrderResult.Created)
        assertTrue(revenda.place("k-2", t0 + 1_000L) is CreateOrderResult.Rejected)
        assertTrue(revenda.moveStatus("k-1", OrderStatus.CANCELLED, t0 + 2_000L, "teste") is StatusChangeResult.Moved)
        assertTrue(revenda.place("k-2", t0 + 3_000L) is CreateOrderResult.Created)
    }

    @Test
    fun `another client is never held back by someone else's open order`() = runBlocking {
        val revenda = newAdega()
        assertTrue(revenda.place("k-1", t0, "c-1") is CreateOrderResult.Created)
        assertTrue(revenda.place("k-2", t0 + 1_000L, "c-2") is CreateOrderResult.Created)
    }

    @Test
    fun `retrying the same confirmation of the open order is not stopped by the limit`() = runBlocking {
        val revenda = newAdega()
        assertTrue(revenda.place("k-1", t0) is CreateOrderResult.Created)
        assertTrue(revenda.place("k-1", t0 + 5_000L) is CreateOrderResult.AlreadyCreated)
    }

    @Test
    fun `conversation of a new number is stopped at the menu while the order is open and released after the delivery`() = runBlocking {
        val revenda = newAdega()
        val runner = runnerOver(revenda)
        val number = orderNumber(revenda.place("k-1", t0))

        val menu = runner.say("Oi", "c-1", t0 + 60_000L)
        assertEquals(OrderStep.MAIN_MENU, menu.step)
        val blocked = runner.say("1", "c-1", t0 + 120_000L)
        assertEquals(OrderStep.MAIN_MENU, blocked.step)
        assertTrue(blocked.reply, blocked.reply!!.startsWith("📦 Seu pedido *#$number* ainda está em andamento.\n"))
        assertFalse(blocked.reply!!.contains("Escolha uma categoria"))
        val repeat = runner.say("2", "c-1", t0 + 180_000L)
        assertEquals(OrderStep.MAIN_MENU, repeat.step)
        assertTrue(repeat.reply!!.startsWith("📦 Seu pedido *#$number* ainda está em andamento.\n"))

        // A sessão da conversa vale 30 minutos: entrega e nova mensagem ficam dentro dela.
        revenda.deliver("k-1", t0 + 4 * 60_000L)
        val released = runner.say("1", "c-1", t0 + 10 * 60_000L)
        assertEquals(OrderStep.CATEGORY, released.step)
        assertTrue(released.reply, released.reply!!.contains("Escolha uma categoria"))
        assertFalse(released.reply!!.contains("pedido separado"))
    }

    @Test
    fun `conversation of a known customer shows the notice with the most recent open order`() = runBlocking {
        val revenda = newAdega()
        val runner = runnerOver(revenda)
        revenda.place("k-0", t0)
        revenda.deliver("k-0", t0 + 60_000L)
        revenda.place("k-1", t0 + hourMs)
        val latest = orderNumber(revenda.place("k-2", t0 + 2 * hourMs))

        runner.say("Oi", "c-1", t0 + 3 * hourMs)
        val flow = runner.say("1", "c-1", t0 + 3 * hourMs + 60_000L)

        assertEquals(OrderStep.CATEGORY, flow.step)
        assertTrue(
            flow.reply,
            flow.reply!!.startsWith(
                "📦 Você já tem o pedido *#$latest* em andamento. Este será um *pedido separado*, com entrega própria.\n\n",
            ),
        )
        assertTrue(flow.reply!!.contains("Escolha uma categoria"))
    }
}
