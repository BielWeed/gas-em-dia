package com.barberflow.app.adega.conversation

import com.barberflow.app.adega.domain.PaymentMethod
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** A conversa aprovada pelo dono, passo a passo, na revenda de exemplo. */
class GasConversationTest {
    private fun check(reply: String, vararg parts: String) {
        for (part in parts) assertTrue("faltou \"$part\" em:\n$reply", part in reply)
    }

    @Test
    fun `cliente novo pede um gas e fecha no pix`() {
        val p = GasPhone()
        p.say("me vê um gás")
        assertEquals(OrderStep.ASK_NAME, p.step)
        p.say("João")
        assertEquals(OrderStep.RETURNABLE_BOTTLE, p.step)
        assertEquals(listOf("1 Gás P13 null"), p.items)
        p.say("tenho")
        assertEquals(listOf("1 Gás P13 true"), p.items)
        p.all("Rua das Flores, 120", "centro")
        if (p.step == OrderStep.NEIGHBORHOOD) p.say("1")
        if (p.step == OrderStep.ADDRESS_TEXT) p.say("Rua das Flores, 120")
        assertEquals(OrderStep.PAYMENT, p.step)
        check(p.say("pix"), "120,00")
        assertEquals(OrderStep.REVIEW, p.step)
        p.say("1")
        assertEquals(OrderStep.COMPLETE, p.step)
        assertEquals(true, p.last.isConfirmation)
    }

    @Test
    fun `dois botijoes e so um vazio cobram um vasilhame`() {
        val p = GasPhone().known()
        p.say("2 p13")
        assertEquals(OrderStep.RETURNABLE_BOTTLE, p.step)
        p.say("só tenho 1")
        assertEquals(listOf("1 Gás P13 true", "1 Gás P13 false"), p.items)
    }

    @Test
    fun `gas e agua no mesmo pedido perguntam o vazio de cada um`() {
        val p = GasPhone().known()
        p.say("um gás e duas águas")
        assertEquals(OrderStep.RETURNABLE_BOTTLE, p.step)
        p.say("sim")
        assertEquals(OrderStep.RETURNABLE_BOTTLE, p.step)
        p.say("não tenho nenhum")
        assertEquals(listOf("1 Gás P13 true", "2 Água 20 L false"), p.items)
    }

    @Test
    fun `preco de gas nao poe nada no pedido`() {
        val p = GasPhone().known()
        check(p.say("quanto tá o gás?"), "120,00", "320,00")
        assertTrue(p.items.isEmpty())
    }

    @Test
    fun `cheiro de gas passa na frente de tudo`() {
        val script = listOf("me vê um gás", "tenho", "2", "Rua A, 10", "pix")
        for (stopAt in 0..script.size) {
            val p = GasPhone().known()
            script.take(stopAt).forEach { p.say(it) }
            check(p.say("moço tá vazando gás aqui"), "193", "registro", "Já avisei")
            assertEquals(OrderStep.HANDOFF, p.step)
            assertTrue(p.last.humanRequested)
            assertTrue(p.say("ok").isEmpty())
            check(p.say("cheiro de gás forte"), "193")
        }
    }

    @Test
    fun `sem aviso no celular o robo nao diz que avisou`() {
        val reply = GasPhone(alerts = false).say("botijão chiando")
        check(reply, "193", "ligue também")
        assertFalse("avisei" in reply)
    }

    @Test
    fun `sem prazo configurado o robo nao promete hora`() {
        val sample = com.barberflow.app.adega.conversation.sample.SampleRevenda.gasDoBairro()
        val p = GasPhone(sample.copy(settings = sample.settings.copy(deliveryTimeConfigured = false))).known()
        val replies = listOf("quanto tempo demora?", "me vê um gás", "tenho", "1", "Rua A, 10", "pix", "1").map { p.say(it) }
        assertTrue(replies.toString(), replies.none { "30 a 45" in it || "min" in it.replace("mineral", "") && Regex("\\d+ ?min").containsMatchIn(it) })
        assertEquals(OrderStep.COMPLETE, p.step)
    }

    @Test
    fun `vale paga uma troca do p13`() {
        val p = GasPhone().known()
        p.all("me vê um gás", "tenho", "boa vista", "Rua A, 10")
        assertEquals(OrderStep.PAYMENT, p.step)
        check(p.say("vale gás do povo"), "Vale Gás do Povo", "5,00")
        assertEquals(PaymentMethod.GAS_VOUCHER, p.state.paymentMethod)
    }

    @Test
    fun `fiado vai para a loja`() {
        val p = GasPhone().known()
        p.all("me vê um gás", "tenho")
        p.say("posso pagar sexta?")
        assertEquals(OrderStep.HANDOFF, p.step)
    }

    @Test
    fun `quem ja fechou o pedido escreve a resposta seguinte e o robo segue`() {
        fun cart() = GasPhone().known().apply { all("1", "1", "tenho") }.also { assertEquals(OrderStep.CART, it.step) }
        cart().let { p -> check(p.say("boa vista"), "rua"); assertEquals(OrderStep.ADDRESS_TEXT, p.step); check(p.say("Rua A, 10"), "125,00") }
        cart().let { p ->
            check(p.say("Rua C, 9"), "Rua C, 9", "qual é o bairro")
            assertEquals(OrderStep.NEIGHBORHOOD, p.step)
            p.say("2")
            assertEquals(OrderStep.PAYMENT, p.step)
            assertEquals("Rua C, 9", p.state.address)
        }
        cart().let { p ->
            p.say("Rua C, 9, Jardim América")
            assertEquals(OrderStep.PAYMENT, p.step)
            assertEquals("nb-jardim", p.state.neighborhoodId)
        }
        cart().let { p -> p.say("cartão"); assertEquals(OrderStep.NEIGHBORHOOD, p.step) }
        cart().let { p -> check(p.say("voltar"), "Seu pedido"); assertEquals(1, p.items.size) }
        cart().let { p -> p.say("tirar"); assertTrue(p.items.isEmpty()) }
    }

    @Test
    fun `quantidade absurda, negativa ou quebrada nunca vira pedido nem deixa o cliente sem resposta`() {
        for (text in listOf("2147483647", "99999", "-2", "1,5", "quero 5000")) {
            val p = GasPhone().known()
            p.say("1")
            assertTrue(text, p.say(text).isNotBlank())
            assertEquals(text, OrderStep.QUANTITY, p.step)
            assertTrue(text, p.items.isEmpty())
        }
        val p = GasPhone().known()
        assertTrue(p.say("quero 5000 gás").isNotBlank())
        assertTrue(p.items.isEmpty())
    }

    @Test
    fun `quem quer buscar numa loja que so entrega ouve isso`() {
        val p = GasPhone().known()
        p.all("1", "1", "tenho")
        check(p.say("vou buscar"), "só anoto *entrega*", "bairro")
        assertEquals(OrderStep.NEIGHBORHOOD, p.step)
    }

    @Test
    fun `depois de confirmar com o vale a conta do que falta e a mesma do resumo`() {
        val p = GasPhone().known()
        p.all("1", "1", "tenho", "boa vista", "Rua A, 10")
        check(p.say("vale"), "Falta você pagar: R$ 5,00")
        check(p.say("1"), "Falta você pagar: R$ 5,00")
    }

    @Test
    fun `bairro repetido no fim do endereco nao sai duas vezes`() {
        val p = GasPhone().known()
        p.all("1", "1", "tenho", "Av. Brasil, 100 - Centro")
        assertEquals("Av. Brasil, 100", p.state.address)
        check(p.say("pix"), "Av. Brasil, 100, Centro: grátis")
        val other = GasPhone().known()
        other.all("1", "1", "tenho", "1", "1", "Rua Centro, 10, casa dos fundos")
        assertEquals("Rua Centro, 10, casa dos fundos", other.state.address)
    }

    @Test
    fun `rua escrita num pedido antigo nao vale no proximo`() {
        val p = GasPhone().known()
        p.all("1", "1", "tenho", "Rua C, 9", "0", "1", "1", "1", "tenho", "1")
        assertEquals(OrderStep.NEIGHBORHOOD, p.step)
        p.say("2")
        assertEquals(OrderStep.ADDRESS_TEXT, p.step)
    }

    @Test
    fun `pedir uma pessoa vale em qualquer passo`() {
        for (text in listOf("quero falar com atendente", "me passa pra uma pessoa", "posso falar com o dono?", "oi, quero falar com alguém", "chama o gerente")) {
            val p = GasPhone().known()
            p.say(text)
            assertEquals(text, OrderStep.HANDOFF, p.step)
        }
        for (text in listOf("quero um gás", "tem gás?", "a loja abre que horas?")) {
            val p = GasPhone().known()
            p.say(text)
            assertTrue(text, p.step != OrderStep.HANDOFF)
        }
    }

    @Test
    fun `depois do pedido a pergunta do tempo diz o prazo`() {
        val p = GasPhone().known()
        p.all("me vê um gás", "tenho", "1", "Rua A, 10", "pix", "1")
        assertEquals(OrderStep.COMPLETE, p.step)
        check(p.say("quanto tempo demora?"), "30 a 45 min", "a partir das")
    }

    @Test
    fun `transcricao para conferencia`() {
        val out = File("build/conversas-gas.txt").apply { parentFile.mkdirs() }
        val scripts = listOf(
            listOf("me vê um gás", "João", "tenho", "1", "Rua das Flores, 120", "dinheiro, troco pra 150", "1", "cadê meu gás?", "quanto tempo demora?"),
            listOf("oi", "Maria", "1", "2", "não tenho", "2", "Rua B, 45", "pix", "1"),
            listOf("bom dia", "Ana Paula", "um gás e duas águas", "sim", "só 1", "vou buscar", "cartão", "1", "oi"),
            listOf("oi", "Zé", "gás e água", "tenho", "tenho", "tirar", "voltar", "0", "3", "4"),
            listOf("Quanto custa o gás?", "Pedro", "1", "sim", "boa vista", "Rua C, 9", "vale", "vcs aceitam vale gás do povo?", "sim"),
            listOf("tem carvão?", "Lia", "2", "e o p45?", "1", "tenho", "1", "Rua D, 8", "2", "voltar", "3", "100", "não"),
            listOf("p45", "Rui", "1", "não tenho", "quero falar com atendente"),
            listOf("tem cerveja?", "Bia", "tem cerveja?", "me ve 100 gas", "gas p20", "quero 2 gás e 1 cerveja"),
            listOf("cheiro de gás", "ok", "tá vazando"),
            listOf("oi", "Téo", "gas p20", "tem p13?", "1", "sim", "Rua D, 8, casa 2", "boa vista", "vale", "1", "ja saiu?"),
            listOf("Manda 1 gás na troca", "Nina", "vou buscar", "Av. Brasil, 100 - Centro", "dinheiro", "200", "2", "duas águas", "não tenho", "só isso", "1", "1"),
            listOf("oi", "João", "1", "1", "1", "1", "Rua A, 1", "fiado", "oi"),
        )
        out.writeText(
            scripts.joinToString("\n================\n\n") { lines ->
                GasPhone().also { p -> lines.forEach { p.say(it) } }.transcript.toString()
            },
        )
    }
}
