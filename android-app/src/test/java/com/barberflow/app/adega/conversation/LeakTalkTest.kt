package com.barberflow.app.adega.conversation

import com.barberflow.app.adega.conversation.sample.SampleRevenda
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Cheiro e vazamento não são assunto do robô: seguem o caminho de qualquer mensagem que ele não entende. */
class LeakTalkTest {
    private val said = listOf(
        "tá com cheiro de gás aqui", "ta vazando gas", "vazamento de gás", "o botijão tá chiando", "tô sentindo gás na cozinha",
        "depois da troca tá com cheiro de gás", "tenho cheiro de gás em casa", "preciso de ajuda, tá vazando gás", "o galão tá vazando",
        "tá vazando gás faz 2 horas", "manda alguém, tá vazando gás", "a casa tá cheia de gás", "tá saindo gás do botijão", "tá saindo gás aqui",
        "o gás tá saindo sozinho", "tá perdendo gás", "o botijão tá soltando gás", "tá fugindo gás", "gás escapulindo", "botijão pegando fogo",
        "vazano gas", "ta vazndo gas", "cherio de gas", "manda alguém, o gás tá vazando", "preciso de ajuda, gás vazando",
        "não quero mais esse gás, tá vazando", "quero devolver o gás, tá vazando", "não consigo fechar o gás", "o registro do gás não fecha",
        "vê o gás aqui, tá vazando", "um botijão com vazamento", "um botijão chiando", "um botijão que comprei tá vazando", "um botijão aqui tá vazando",
        "quero reclamar do botijão, tá vazando", "manda técnico, gás vazando", "preciso de socorro, gás vazando",
    )

    private fun claims(reply: String): Boolean = listOf("avisei", "193", "anotado", "Você quis dizer", "Achei").any { it in reply }

    @Test
    fun `falar so de cheiro nao vira pedido nem nome nem endereco em nenhum passo`() {
        val script = listOf("me vê um gás", "tenho", "2", "Rua A, 10", "dinheiro", "200")
        for (text in said) {
            for (stopAt in 0..script.size) {
                val p = GasPhone().known()
                script.take(stopAt).forEach { p.say(it) }
                val before = p.state
                val reply = p.say(text)
                val where = "passo ${before.step}, $text: $reply"
                assertTrue(where, "não entendi" in reply)
                assertFalse(where, claims(reply))
                assertEquals(where, before.step, p.step)
                assertEquals(where, before.cart, p.state.cart)
                assertEquals(where, before.address, p.state.address)
                assertFalse(where, p.last.humanRequested)
                assertEquals(where, null, p.last.createdOrderId)
            }
        }
    }

    @Test
    fun `na primeira mensagem o robo so se apresenta e nao guarda pedido`() {
        for (text in said) {
            val p = GasPhone()
            val first = p.say(text)
            assertEquals(text, OrderStep.ASK_NAME, p.step)
            assertFalse("$text: $first", claims(first))
            p.say(text)
            assertEquals(text, OrderStep.ASK_NAME, p.step)
            p.say("João")
            assertEquals(text, OrderStep.PRODUCT, p.step)
            assertTrue(text, p.items.isEmpty())
        }
    }

    @Test
    fun `tempo esgotado pedido feito e loja fechada tambem nao viram pedido`() {
        for (text in said) {
            val late = GasPhone().known()
            late.now += 3L * 3_600_000L
            assertFalse(text, claims(late.say(text)))
            assertTrue(text, late.items.isEmpty())

            val done = GasPhone().known().apply { all("me vê um gás", "tenho", "2", "Rua A, 10", "pix", "1") }
            assertEquals(OrderStep.COMPLETE, done.step)
            assertFalse(text, claims(done.say(text)))
            assertTrue(text, done.items.isEmpty())

            val sample = SampleRevenda.gasDoBairro()
            val closed = GasPhone(sample.copy(settings = sample.settings.copy(isOpen = false)))
            closed.all("oi", "João")
            assertFalse(text, claims(closed.say(text)))
            assertTrue(text, closed.items.isEmpty())
        }
    }

    @Test
    fun `quem pede a loja continua sendo atendido por ela`() {
        val p = GasPhone().known()
        p.say("tá com cheiro de gás aqui")
        assertTrue(p.say("atendente").contains("avisei"))
        assertTrue(p.last.humanRequested)
        assertEquals("", p.say("tá com cheiro de gás aqui"))
    }

    @Test
    fun `pedido e preco na mesma frase seguem o caminho de sempre`() {
        for (text in listOf("me vê um gás, esse tá vazando", "quero 2 gás", "quanto tá o gás? o meu tá vazando", "vocês vendem registro? o meu tá vazando")) {
            assertFalse(text, onlyTalksOfLeak(text))
        }
        for (text in listOf("me vê um gás", "tenho um vazio", "Rua Vaza Barris, 120", "tem cheiro verde?", "meu gás acabou")) assertFalse(text, onlyTalksOfLeak(text))
        for (text in listOf(
            "um gás, o meu vazou", "2 gás, o meu tá vazando", "bom dia, um gás, o meu vazou", "gostaria de um gás, o meu vazou todo", "troca meu botijão, tá vazando",
            "me envia um gás, esse tá vazando", "três gás, o meu vazou", "um gás, esse tá vazando", "um gás, meu vazou", "outro galão, esse vazou", "um p13, o meu vazou", "tá saindo gás hoje?", "o gás tá saindo a 120?", "quanto tá saindo o gás do botijão?", "botijão cheio de gás",
            "Rua A, 10, ao lado do bar Cheiro de Minas", "Rua do Cheiro, 10", "Rua das Flores, 120, perto do restaurante Cheiro Mineiro", "Maria Vaz", "Cheila",
        )) assertFalse(text, onlyTalksOfLeak(text))
        for (text in listOf("me vê um gás, esse tá vazando", "um gás, o meu vazou")) assertTrue(text, "Gás P13" in GasPhone().known().say(text))
    }
}
