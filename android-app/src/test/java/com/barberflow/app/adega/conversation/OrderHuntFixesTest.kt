package com.barberflow.app.adega.conversation

import com.barberflow.app.adega.conversation.sample.SampleRevenda
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Caça de 31/12/2026: conversas em que o pedido saía diferente do que o cliente escreveu. */
class OrderHuntFixesTest {
    private fun known(vararg texts: String): GasPhone = GasPhone().known().apply { texts.forEach { say(it) } }
    private fun GasPhone.quantityOf(name: String): Int = state.cart.filter { it.productName == name }.sumOf { it.quantity }

    // ---------- 1. a água não é um botijão vazio ----------

    @Test
    fun `pedir agua na pergunta dos vazios entra no pedido e nao responde os vazios`() {
        for ((text, count) in listOf("e uma água" to 1, "uma água" to 1, "2 águas" to 2, "mais uma água" to 1)) {
            val p = known("3 p13")
            val reply = p.say(text)
            assertEquals(text, listOf("3 Gás P13 null", "$count Água 20 L null"), p.items)
            assertEquals(text, OrderStep.RETURNABLE_BOTTLE, p.step)
            assertTrue("$text: $reply", reply.contains("Água 20 L") && reply.contains("Quantos *botijões vazios*"))
        }
        val water = known("3 águas")
        water.say("um gás")
        assertEquals(listOf("3 Água 20 L null", "1 Gás P13 null"), water.items)
    }

    @Test
    fun `com um item a agua tambem entra e a pergunta do vazio continua`() {
        val p = known("um gás")
        val reply = p.say("e uma água")
        assertEquals(listOf("1 Gás P13 null", "1 Água 20 L null"), p.items)
        assertTrue(reply, reply.contains("Você tem o *botijão vazio*"))
        p.all("tenho", "tenho")
        assertEquals(listOf("1 Gás P13 true", "1 Água 20 L true"), p.items)
    }

    @Test
    fun `os vazios continuam sendo entendidos`() {
        assertEquals(listOf("1 Gás P13 true", "2 Gás P13 false"), known("3 p13", "tenho um botijão").items)
        assertEquals(listOf("2 Gás P13 true", "1 Gás P13 false"), known("3 p13", "dois").items)
        assertEquals(listOf("2 Água 20 L true", "1 Água 20 L false"), known("3 águas", "tenho 2 galões").items)
        assertEquals("quer pagar a água, não o vazio", listOf("1 Gás P13 null"), known("um gás", "quanto tá a água?").items)
    }

    // ---------- 2. o segundo balão, antes da resposta sair ----------

    @Test
    fun `segundo balao antes da resposta soma no pedido`() {
        val p = known("quero um gás")
        val reply = p.burst("e uma água")
        assertEquals(listOf("1 Gás P13 null", "1 Água 20 L null"), p.items)
        assertTrue(reply, reply.contains("1 Água 20 L"))
    }

    @Test
    fun `segundo balao corrige a quantidade`() {
        for (text in listOf("na verdade são dois", "na verdade 2 gás", "quero 2 gás", "são dois gás")) {
            val p = known("quero um gás")
            val reply = p.burst(text)
            assertEquals(text, listOf("2 Gás P13 null"), p.items)
            assertTrue("$text: $reply", reply.contains("*2x Gás P13*"))
        }
    }

    @Test
    fun `mensagem repetida antes da resposta nao soma de novo`() {
        assertEquals(listOf("1 Gás P13 null"), known("quero um gás").apply { burst("quero um gás") }.items)
        assertEquals(listOf("1 Gás P13 null"), known("quero um gás").apply { burst("por favor") }.items)
    }

    @Test
    fun `quem ainda nao disse o nome tambem soma o segundo balao`() {
        val p = GasPhone()
        p.all("me vê um gás", "e uma água", "João")
        assertEquals(setOf("1 Gás P13 null", "1 Água 20 L null"), p.items.toSet())
        val q = GasPhone()
        q.all("oi", "quero um gás", "João")
        assertEquals(listOf("1 Gás P13 null"), q.items)
    }

    // ---------- 3. pedir de novo o que já está no pedido ----------

    @Test
    fun `pedir de novo o mesmo item pergunta o total e nao soma`() {
        val p = known("1", "1", "tenho")
        assertEquals(1, p.quantityOf("Gás P13"))
        val reply = p.say("quero 2 gás")
        assertTrue(reply, reply.contains("já tem *1*") && reply.contains("ao todo"))
        p.say("2")
        assertEquals(2, p.quantityOf("Gás P13"))
    }

    @Test
    fun `mais um gas continua somando`() {
        val p = known("1", "1", "tenho", "mais um gás", "1")
        assertEquals(2, p.quantityOf("Gás P13"))
    }

    // ---------- 4. o que não é endereço ----------

    private fun atAddress(): GasPhone = known("um gás", "tenho", "centro").also { assertEquals(OrderStep.ADDRESS_TEXT, it.step) }

    @Test
    fun `cancelar corrigir e perguntar nao viram endereco`() {
        for (text in listOf("cancelar", "não quero mais", "na verdade são dois", "quero 2 gás", "quanto fica com a entrega?", "vocês aceitam pix?")) {
            val p = atAddress()
            val reply = p.say(text)
            assertEquals(text, OrderStep.ADDRESS_TEXT, p.step)
            assertNull(text, p.state.address)
            assertTrue("$text: $reply", reply.isNotBlank())
        }
        val giving = atAddress().say("cancelar")
        assertTrue(giving, giving.contains("Ainda não fiz este pedido") && giving.contains("*0*"))
    }

    @Test
    fun `endereco de verdade continua valendo`() {
        for (text in listOf(
            "Rua B, 45", "Rua da Cancela, 10", "perto da igreja matriz", "casa amarela ao lado do bar", "Av. Brasil 389, não tem campainha", "Fazenda Cancela",
            "Rua Vinte, 2, casa 3", "Rua do Gás, 20", "ap 13 bloco 2", "Rua das Flores, 120, sabe onde é?",
        )) {
            val p = atAddress()
            p.say(text)
            assertEquals(text, OrderStep.PAYMENT, p.step)
            assertEquals(text, p.state.address)
        }
    }

    // ---------- 5. hora, dia e casa não são quantidade ----------

    @Test
    fun `hora dia e numero da casa nao viram quantidade nem tamanho`() {
        for (text in listOf(
            "me traz o gás às 3 da tarde", "manda gás pra casa 3", "quero o gás pra dia 2", "quero gás 3 horas", "gás às 15h", "gás lá pelas 3 da tarde",
        )) {
            val p = known(text)
            assertEquals(text, OrderStep.QUANTITY, p.step)
            assertEquals(text, "p-gas-p13", p.state.selectedProductId)
            assertTrue(text, p.items.isEmpty())
        }
        assertEquals(listOf("1 Gás P13 null"), known("me traz um gás às 5").items)
        assertEquals(listOf("2 Gás P13 null"), known("manda 2 gás às 3 da tarde").items)
    }

    @Test
    fun `quantidade perto dessas palavras continua valendo`() {
        for ((text, items) in listOf(
            "bom dia 2 gás" to listOf("2 Gás P13 null"),
            "me traz as 2 águas" to listOf("2 Água 20 L null"),
            "manda pra casa 3 p13" to listOf("3 Gás P13 null"),
            "gás 2" to listOf("2 Gás P13 null"),
        )) assertEquals(text, items, known(text).items)
    }

    @Test
    fun `o de 13 na pergunta de quantos nao sao treze botijoes`() {
        for (text in listOf("o de 13", "de 13", "quero o de 13", "o de 45", "às 5")) {
            val p = known("1")
            assertEquals(OrderStep.QUANTITY, p.step)
            p.say(text)
            assertTrue("$text: ${p.items}", p.items.isEmpty())
        }
        assertEquals(listOf("2 Gás P13 null"), known("1", "quero 2").items)
    }

    // ---------- 6. cancelar um pedido já feito ----------

    private fun ordered(): GasPhone = known("um gás", "tenho", "centro", "Rua B, 45", "pix", "1").also { assertEquals(OrderStep.COMPLETE, it.step) }

    @Test
    fun `cancelar depois do pedido feito diz que ele continua e como falar com a loja`() {
        for (text in listOf("quero cancelar", "cancela o gás", "cancelar pedido", "desisti")) {
            val p = ordered()
            repeat(2) {
                val reply = p.say(text)
                assertTrue("$text: $reply", reply.contains("*#41*") && reply.contains("continua valendo") && reply.contains("*atendente*"))
                assertFalse("$text: $reply", reply.contains("Que bom te ver"))
            }
        }
    }

    @Test
    fun `sem pedido feito cancelar nao inventa pedido`() {
        val reply = known().say("quero cancelar")
        assertFalse(reply, reply.contains("continua valendo"))
    }

    // ---------- 7. a correção não é nome ----------

    @Test
    fun `correcao e rua na pergunta do nome nao viram nome`() {
        for (text in listOf("na verdade são dois", "Rua das Flores", "Travessa Um", "Pago no pix", "são dois")) {
            val p = GasPhone()
            p.all("me vê um gás", text)
            assertEquals(text, OrderStep.ASK_NAME, p.step)
        }
        val p = GasPhone()
        p.all("me vê um gás", "na verdade são dois", "João")
        assertEquals(listOf("2 Gás P13 null"), p.items)
        for (name in listOf("Ruan", "Ruã", "Ruã da Silva", "Ruana", "Nadir", "Naia", "Paola", "Saori", "Saulo")) {
            val q = GasPhone()
            q.all("oi", name)
            assertFalse(name, q.step == OrderStep.ASK_NAME)
        }
    }

    // ---------- 8. vale com o primeiro pedido só no Pix ----------

    @Test
    fun `cliente novo que so pode pagar no pix nao ouve que o vale e aceito`() {
        val sample = SampleRevenda.gasDoBairro()
        val both = GasPhone(sample.copy(settings = sample.settings.copy(newNumberPixFirst = true)))
        both.all("oi", "João")
        val reply = both.say("aceita vale gás?")
        assertFalse(reply, reply.contains("Aceitamos"))
        assertTrue(reply, reply.contains("primeiro pedido") && reply.contains("Pix"))
        assertTrue(GasPhone().known().say("aceita vale gás?").contains("Aceitamos"))
    }
}
