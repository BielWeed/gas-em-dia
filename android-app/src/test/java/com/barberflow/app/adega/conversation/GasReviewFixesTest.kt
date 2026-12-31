package com.barberflow.app.adega.conversation

import com.barberflow.app.adega.conversation.sample.SampleRevenda
import com.barberflow.app.adega.domain.Goods
import com.barberflow.app.adega.domain.GoodsKind
import com.barberflow.app.adega.domain.goodsOf
import com.barberflow.app.messaging.MediaKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Frases que já enganaram o robô: cada uma mudava preço, pedido ou segurança. */
class GasReviewFixesTest {
    private fun asked(order: String): GasPhone = GasPhone().known().apply { say(order) }.also { assertEquals(OrderStep.RETURNABLE_BOTTLE, it.step) }

    @Test
    fun `falar em troca nunca cobra o botijao`() {
        for (text in listOf("quero o gás com troca", "gás com troca", "botijão com troca", "com troca", "na troca")) {
            val p = asked("um gás")
            p.say(text)
            assertEquals(text, listOf("1 Gás P13 true"), p.items)
        }
        for (text in listOf("quero gás com água", "com água", "não, quero o botijão com troca", "não quero com troca, quero com o botijão")) {
            val p = asked("um gás")
            p.say(text)
            assertEquals(text, listOf("1 Gás P13 null"), p.items)
        }
        for (text in listOf("quero com o botijão", "com o vasilhame", "sem troca, com o botijão")) {
            val p = asked("um gás")
            p.say(text)
            assertEquals(text, listOf("1 Gás P13 false"), p.items)
        }
    }

    @Test
    fun `com dois no pedido o numero digitado e quantos vazios ele tem`() {
        assertEquals(listOf("2 Gás P13 true"), asked("2 p13").apply { say("2") }.items)
        assertEquals(listOf("1 Gás P13 true", "1 Gás P13 false"), asked("2 p13").apply { say("1") }.items)
        assertEquals(listOf("2 Gás P13 false"), asked("2 p13").apply { say("3") }.items)
        for (text in listOf("tenho o botijão", "tenho o galão", "tenho os 2 galões")) {
            assertEquals(text, listOf("2 Gás P13 null"), asked("2 p13").apply { say(text) }.items)
        }
    }

    @Test
    fun `com tres ou mais o robo pergunta quantos vazios`() {
        val p = GasPhone().known()
        assertTrue(p.say("3 p13").contains("Quantos *botijões vazios*"))
        assertEquals(listOf("3 Gás P13 true"), p.apply { say("3") }.items)
        assertEquals(listOf("2 Gás P13 true", "1 Gás P13 false"), asked("3 p13").apply { say("dois") }.items)
        assertEquals("o 0 responde a pergunta, não apaga o pedido", listOf("3 Gás P13 false"), asked("3 p13").apply { say("0") }.items)
        assertEquals(listOf("3 Gás P13 false"), asked("3 p13").apply { say("não tenho") }.items)
        assertEquals("não diz quantos", listOf("3 Gás P13 null"), asked("3 p13").apply { say("tenho") }.items)
        val unsure = asked("3 p13")
        val again = unsure.say("5")
        assertEquals(OrderStep.RETURNABLE_BOTTLE, unsure.step)
        assertFalse(again, again.contains("recomeçar"))
    }

    @Test
    fun `menu na pergunta de quantos vazios abre o menu`() {
        for (text in listOf("menu", "reiniciar")) {
            val p = asked("3 p13")
            val reply = p.say(text)
            assertEquals(text, OrderStep.MAIN_MENU, p.step)
            assertFalse(reply, reply.contains("fechad"))
        }
    }

    @Test
    fun `negar o vale nao escolhe o vale`() {
        for (text in listOf("não tenho vale gás", "pix, não tenho vale gás", "não uso o gás do povo", "vale alimentação", "aceita vale alimentação")) {
            assertFalse(text, parseWrittenPayment(text)?.method == com.barberflow.app.adega.domain.PaymentMethod.GAS_VOUCHER)
            val p = GasPhone().known()
            p.all("me vê um gás", "tenho", "boa vista", "Rua A, 10")
            assertEquals(OrderStep.PAYMENT, p.step)
            val reply = p.say(text)
            assertEquals(text, OrderStep.PAYMENT, p.step)
            assertFalse(reply, reply.contains("Aceitamos"))
        }
        assertFalse(mentionsGasVoucher("aceita vale alimentação?"))
        for (text in listOf("vale", "vale gás", "com o vale gás do povo", "gás do povo", "vou usar o vale do governo")) {
            val p = GasPhone().known()
            p.all("me vê um gás", "tenho", "boa vista", "Rua A, 10", text)
            assertEquals(text, OrderStep.REVIEW, p.step)
        }
    }

    @Test
    fun `p13 em falta hoje nao faz a loja dizer que nao aceita o vale`() {
        val sample = SampleRevenda.gasDoBairro()
        val soldOut = sample.copy(products = sample.products.map { if (it.name == "Gás P13") it.copy(inStock = false) else it })
        val reply = GasPhone(soldOut).known().say("aceita vale gás?")
        assertTrue(reply, reply.contains("Aceitamos"))
    }

    @Test
    fun `cheiro de gas com letra trocada ou outra palavra`() {
        val leaks = listOf(
            "odor de gás", "tem um odor forte de gás", "tá saindo gás do botijão", "gás saindo do registro", "cherio de gás", "cehiro de gas", "chero de gás",
            "tá com cheio de gás aqui em casa", "sentindo cheio de gás",
            "Fiz a troca do botijão e tá saindo gás", "depois da troca tá saindo gás do botijão", "o entregador colocou o botijão e tá saindo gás",
            "comprei hoje e tá saindo gás do registro", "hoje tá saindo gás do botijão", "a entrega chegou e tá saindo gás", "paguei 120 reais e tá saindo gás do botijão",
            "tá saindo o gás do botijão, o que eu faço?",
            "tá saindo gás da mangueira, quanto custa uma nova?", "tá saindo gás do botijão, quanto tempo vocês demoram?",
            "tá saindo gás do registro, qual o preço de um novo?", "tá saindo muito gás e não sei quanto tempo faz",
            "não sei há quanto tempo tá saindo gás do botijão", "qual o preço do registro? o meu tá saindo gás", "tá saindo gás do botijão a quanto tempo?",
            "tá saindo gás da mangueira, por quanto vende uma nova?", "a mangueira tá saindo gás, vocês vendem outra a quanto?",
        )
        assertEquals(emptyList<String>(), leaks.filterNot(::isGasLeak))
        val normal = listOf(
            "botijão cheio de gás", "quero um botijao cheio de gas", "quanto tá saindo o gás?", "tá saindo o gás pra entrega?", "o gás tá saindo a 120?",
            "quanto tá saindo o gás do botijão?", "quanto é que tá saindo gás aí?", "quanto q ta saindo o gas do botijao", "tá saindo gás a quanto?",
            "por quanto tá saindo o gás do botijão?", "quero gás inteiro", "tá saindo gás hoje?", "quero um gás cheio", "meu gás já tá saindo?",
        )
        assertEquals(emptyList<String>(), normal.filter(::isGasLeak))
    }

    @Test
    fun `sinal de vazamento junto com preco avisa em cada passo do pedido e com a loja fechada`() {
        val script = listOf("me vê um gás", "tenho", "2", "Rua A, 10", "pix")
        val said = listOf("ta saindo gas da mangera, qto custa outra?", "quanto tá saindo o gás? o botijão tá chiando", "to meio tonto, vazndo gas aqui")
        val sample = SampleRevenda.gasDoBairro()
        for (text in said) {
            for (stopAt in 0..script.size) {
                val p = GasPhone().known()
                script.take(stopAt).forEach { p.say(it) }
                val reply = p.say(text)
                assertTrue("passo $stopAt, $text: $reply", reply.contains("193"))
                assertEquals(OrderStep.HANDOFF, p.step)
                assertTrue(p.last.humanRequested)
            }
            val closed = GasPhone(sample.copy(settings = sample.settings.copy(isOpen = false)))
            val reply = closed.say(text)
            assertTrue("fechada, $text: $reply", reply.contains("193") && !reply.contains("fechad"))
            // Quem já recebeu o aviso de loja fechada também é orientado.
            val told = GasPhone(sample.copy(settings = sample.settings.copy(isOpen = false)))
            told.say("me vê um gás")
            assertTrue(text, told.say(text).contains("193"))
        }
    }

    @Test
    fun `audio foto e localizacao com a loja fechada recebem o aviso e nao viram pedido`() {
        val sample = SampleRevenda.gasDoBairro()
        val closed = sample.copy(settings = sample.settings.copy(isOpen = false))
        for (kind in listOf(MediaKind.AUDIO, MediaKind.IMAGE, MediaKind.STICKER, MediaKind.DOCUMENT, MediaKind.LOCATION)) {
            val p = GasPhone(closed)
            val reply = p.say("", kind)
            assertTrue("$kind: $reply", reply.isNotBlank())
            assertFalse("$kind: $reply", reply.contains("anotado"))
            assertTrue("$kind", p.items.isEmpty())
        }
    }

    @Test
    fun `cheiro de gas repetido volta a responder depois e sempre avisa a loja`() {
        val p = GasPhone().known()
        repeat(4) { p.say("cheiro de gás") }
        val quiet = p.say("cheiro de gás")
        assertEquals("", quiet)
        assertTrue("a loja segue avisada", p.last.humanRequested)
        p.now += 3L * 24 * 3_600_000L
        assertTrue(p.say("cheiro de gás").contains("193"))
    }

    @Test
    fun `pedido escrito na pergunta do nome nao vira nome`() {
        for (text in listOf("Acabou o gás", "Meu gás acabou", "Troca de gás", "Falta gás", "Só gás", "Urgente", "água")) {
            val p = GasPhone()
            p.all("oi", text)
            assertEquals(text, OrderStep.ASK_NAME, p.step)
        }
        val p = GasPhone()
        p.all("oi", "Acabou o gás", "Rosa")
        assertEquals("o pedido fica guardado", "p-gas-p13", p.state.selectedProductId ?: p.state.cart.firstOrNull()?.productId)
        for (name in listOf("Agatha", "Gaspar", "Maria do Carmo", "Falcão", "Zé")) {
            val q = GasPhone()
            q.all("oi", name)
            assertFalse(name, q.step == OrderStep.ASK_NAME)
        }
    }

    @Test
    fun `item acima do limite nao apaga o resto do pedido`() {
        val p = GasPhone().known()
        p.say("100 gás e 2 águas")
        assertEquals(OrderStep.QUANTITY, p.step)
        assertEquals(listOf("2 Água 20 L null"), p.items)
        p.say("2")
        assertEquals(setOf("2 Água 20 L null", "2 Gás P13 null"), p.items.toSet())
    }

    @Test
    fun `tem alguem ai continua sendo cumprimento`() {
        val p = GasPhone().known()
        p.say("tem alguém aí?")
        assertTrue(p.step != OrderStep.HANDOFF)
    }

    @Test
    fun `vai demorar sem pedido diz o prazo`() {
        val reply = GasPhone().known().say("vai demorar?")
        assertTrue(reply, reply.contains("30 a 45 min"))
    }

    @Test
    fun `gas de cozinha sem tamanho no nome e o de 13 kg`() {
        for (name in listOf("Gás de cozinha", "Botijão de gás", "Ultragaz 13kg", "Gás P13")) assertEquals(name, Goods(GoodsKind.GAS, 13), goodsOf(name))
        assertEquals(45, goodsOf("Botijão P45").size)
        assertNull(goodsOf("Gás industrial").size)
        assertNull(goodsOf("Botijão grande").size)
    }
}
