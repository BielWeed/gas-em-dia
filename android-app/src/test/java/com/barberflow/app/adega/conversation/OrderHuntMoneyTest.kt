package com.barberflow.app.adega.conversation

import com.barberflow.app.adega.conversation.sample.SampleRevenda
import com.barberflow.app.adega.domain.OrderStatus
import com.barberflow.app.adega.domain.PaymentMethod
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pedido mínimo e troco na conversa inteira, com o pedido gravado no fim: a conversa não pode deixar passar o que a gravação recusa. */
class OrderHuntMoneyTest {
    /** Revenda de exemplo com pedido mínimo. Água 20 L: R$ 15,00 na troca e R$ 30,00 o galão. */
    private fun phone(minimumCents: Long) = GasPhone(SampleRevenda.gasDoBairro()).also { p ->
        runBlocking { p.store.saveSettings(p.store.settings().copy(minOrderCents = minimumCents)) }
        p.known()
    }

    @Test
    fun `vasilhame comprado conta para o minimo ate o pedido gravado`() {
        val p = phone(3_000L)
        p.say("me vê uma água")
        val reply = p.say("não tenho")
        assertEquals(reply, OrderStep.NEIGHBORHOOD, p.step)
        p.all("centro", "Rua A, 10", "pix", "1")
        assertEquals(OrderStep.COMPLETE, p.step)
    }

    @Test
    fun `so a troca abaixo do minimo continua barrada e a frase nao fala em entrega`() {
        val p = phone(3_000L)
        p.say("me vê uma água")
        val reply = p.say("tenho")
        assertEquals(OrderStep.CART, p.step)
        assertTrue(reply, reply.contains("O pedido mínimo é *R$ 30,00*. Faltam *R$ 15,00* para fechar."))
        assertFalse(reply, reply.contains("entrega"))
    }

    @Test
    fun `a taxa de entrega nao completa o minimo`() {
        // Água na troca (15,00) + taxa da Boa Vista (5,00) = 20,00.
        val p = phone(2_000L)
        p.all("me vê uma água", "tenho")
        assertEquals(OrderStep.CART, p.step)
    }

    @Test
    fun `repetir o pedido em que levou o vasilhame pergunta do vazio antes de barrar`() {
        val p = phone(3_000L)
        p.all("me vê uma água", "não tenho", "centro", "Rua A, 10", "pix", "1")
        runBlocking {
            val id = p.store.openOrdersForClient("cliente").single().id
            for (status in listOf(OrderStatus.ACCEPTED, OrderStatus.OUT_FOR_DELIVERY, OrderStatus.DELIVERED)) p.store.moveStatus(id, status, p.now)
        }
        p.say("oi")
        val cart = p.say("2")
        assertEquals(cart, OrderStep.CART, p.step)
        assertFalse(cart, cart.contains("altam"))
        val question = p.say("1")
        assertEquals(question, OrderStep.RETURNABLE_BOTTLE, p.step)
        val next = p.say("não tenho")
        assertFalse(next, next.contains("mínimo"))
        assertFalse(next, p.step == OrderStep.CART)
    }

    @Test
    fun `dinheiro certinho e sem troco`() {
        // Gás 120,00 + taxa da Boa Vista 5,00.
        fun atPayment() = phone(0L).apply { all("me vê um gás", "tenho", "boa vista", "Rua A, 10") }
        atPayment().let { p ->
            p.all("dinheiro", "125")
            assertEquals(OrderStep.REVIEW, p.step)
            assertEquals(null, p.state.cashChangeForCents)
        }
        atPayment().let { p ->
            p.say("dinheiro, troco pra 125")
            assertEquals(OrderStep.REVIEW, p.step)
            assertEquals(PaymentMethod.CASH, p.state.paymentMethod)
            assertEquals(null, p.state.cashChangeForCents)
        }
        atPayment().let { p ->
            p.all("dinheiro", "124")
            assertEquals(OrderStep.CHANGE, p.step)
            p.say("150")
            assertEquals(15_000L, p.state.cashChangeForCents)
        }
    }

    @Test
    fun `vale com retirada nao fala em entrega`() {
        val formatter = OrderReplyFormatter(withEmojis = false)
        val placed = placedWithVoucher()
        assertTrue(formatter.format(placed).contains("Na entrega, tenha em mãos"))
        val pickup = formatter.format(placed.copy(isPickup = true))
        assertTrue(pickup, pickup.contains("Na retirada, tenha em mãos"))
        assertFalse(pickup, pickup.contains("Na entrega"))
    }

    private fun placedWithVoucher() = OrderReply.OrderConfirmed(
        orderNumber = 41,
        name = "João",
        cart = emptyList(),
        totalCents = 12_000L,
        paymentMethod = PaymentMethod.GAS_VOUCHER,
        addressDisplay = "Rua A, 10",
        eta = "",
        voucherCents = 12_000L,
    )
}
