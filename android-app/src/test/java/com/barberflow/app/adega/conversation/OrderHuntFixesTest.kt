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

    @Test
    fun `falar da troca ou do vasilhame nunca muda quantos ele pediu`() {
        for ((order, answers) in listOf(
            "3 p13" to listOf(
                "vou trocar 2 botijões", "são 2 botijões", "na verdade são 2 botijões", "quero trocar 2 botijões", "eu quero trocar só 2 botijões",
                "quero 2 botijões na troca", "quero 2 com o botijão", "quero 1 botijão novo", "quero 1 gás completo", "quero 2 gás", "são 2 gás", "1 galão",
            ),
            "2 gás" to listOf("vou trocar 1 botijão", "quero 1 gás na troca", "quero 1 botijão novo", "quero comprar 1 botijão", "me vende 1 botijão", "quero 1 gás"),
            "3 águas" to listOf("são 2 galões", "quero trocar 2 galões"),
        )) for (answer in answers) {
            val p = known(order)
            p.say(answer)
            assertEquals("$order / $answer", 3.takeIf { order != "2 gás" } ?: 2, p.state.cart.sumOf { it.quantity })
            assertEquals("$order / $answer", 1, p.state.cart.map { it.productName }.distinct().size)
        }
    }

    @Test
    fun `dizer outro tamanho troca o botijao em vez de somar`() {
        for (text in listOf("p45", "o p45", "é o p45", "45kg", "quero um p45")) {
            val seen = known("um gás")
            val reply = seen.say(text)
            assertEquals(text, listOf("Gás P45"), seen.state.cart.map { it.productName })
            assertEquals(text, 1, seen.state.cart.sumOf { it.quantity })
            assertTrue("$text: $reply", reply.contains("Gás P45"))
            val unseen = known("um gás").apply { burst(text) }
            assertEquals("antes da resposta: $text", listOf("Gás P45"), unseen.state.cart.map { it.productName })
        }
        assertEquals(listOf("Gás P45"), known("gás", "quero um p45").state.cart.map { it.productName })
        assertEquals(listOf("Gás P45"), GasPhone().apply { all("me vê um gás", "p45", "João") }.state.cart.map { it.productName })
        for (text in listOf("e um p45", "mais um p45", "um p45 também")) {
            assertEquals(text, setOf("Gás P13", "Gás P45"), known("um gás", text).state.cart.map { it.productName }.toSet())
        }
    }

    @Test
    fun `dois tamanhos pedidos um por balao ficam os dois`() {
        for ((order, text, items) in listOf(
            Triple("2 p13", "1 p45", setOf("2 Gás P13", "1 Gás P45")),
            Triple("3 p13", "1 p45", setOf("3 Gás P13", "1 Gás P45")),
            Triple("3 p13", "quero 1 p45", setOf("3 Gás P13", "1 Gás P45")),
            Triple("1 p13", "1 p45", setOf("1 Gás P13", "1 Gás P45")),
            Triple("2 p45", "um gás", setOf("2 Gás P45", "1 Gás P13")),
            Triple("3 p45", "2 p13", setOf("3 Gás P45", "2 Gás P13")),
            Triple("2 p13", "um p45 cheio", setOf("2 Gás P13", "1 Gás P45")),
        )) {
            val both = listOf(
                known(order).apply { say(text) },
                known(order).apply { burst(text) },
                GasPhone().apply { all(order, text, "João") },
            )
            for (p in both) {
                assertEquals("$order / $text", items, p.state.cart.map { "${it.quantity} ${it.productName}" }.toSet())
                assertTrue("$order / $text", p.state.cart.all { it.customerBringsDeposit == null })
            }
        }
        val asks = known("2 p13")
        assertTrue(asks.say("p45").contains("Gás P45"))
        assertEquals(OrderStep.QUANTITY, asks.step)
        asks.say("1")
        assertEquals(setOf("2 Gás P13", "1 Gás P45"), asks.state.cart.map { "${it.quantity} ${it.productName}" }.toSet())
    }

    @Test
    fun `quando troca o tamanho o robo diz o que saiu`() {
        val swapped = known("2 gás").say("p45")
        assertTrue(swapped, swapped.contains("Troquei *2x Gás P13* por *2x Gás P45*"))
        val corrected = known("2 p13")
        val reply = corrected.say("na verdade 1 p45")
        assertTrue(reply, reply.contains("Troquei *2x Gás P13* por *1 Gás P45*"))
        assertEquals(listOf("1 Gás P45 null"), corrected.items)
    }

    @Test
    fun `antes do nome vale a mesma regra`() {
        fun asked(vararg texts: String) = GasPhone().apply { all(*texts, "João") }.state.cart.map { "${it.quantity} ${it.productName}" }.toSet()
        for (text in listOf("quero 2", "dois", "melhor dois")) assertEquals(text, setOf("2 Gás P13"), asked("me vê um gás", text))
        assertEquals(setOf("1 Gás P45", "1 Água 20 L"), asked("um gás", "e uma água", "p45"))
        assertEquals(setOf("1 Gás P45", "1 Água 20 L"), known("um gás e uma água", "1 p45").state.cart.map { "${it.quantity} ${it.productName}" }.toSet())
        assertEquals(setOf("2 Gás P45"), asked("me vê um gás", "na verdade são dois", "p45"))
    }

    @Test
    fun `antes do nome pergunta de preco nao muda o pedido`() {
        fun asked(vararg texts: String) = GasPhone().apply { all(*texts, "João") }
        for (text in listOf("quanto é a água?", "quanto fica o p45?", "vocês têm p45?", "qual o valor do p45", "e o p45?")) {
            assertEquals(text, listOf("1 Gás P13 null"), asked("um gás", text).items)
        }
        for ((first, second) in listOf("quanto tá o gás?" to "e a água?", "quanto custa o p13?" to "e o p45?")) {
            val p = asked(first, second)
            assertTrue("$first $second ${p.items}", p.items.isEmpty())
            assertEquals("p-gas-p13", p.state.selectedProductId)
        }
        assertEquals(listOf("2 Gás P13 null"), asked("quanto tá o gás?", "quero 2").items)
        assertEquals(listOf("2 Gás P13 null"), known("gás").apply { burst("quero 2") }.items)
    }

    @Test
    fun `antes do nome a loja com marca no produto tambem soma`() {
        val sample = SampleRevenda.gasDoBairro()
        val names = mapOf("p-gas-p13" to "Gás P13 Ultragaz", "p-gas-p45" to "Gás industrial P45")
        val store = sample.copy(products = sample.products.map { it.copy(name = names[it.id] ?: it.name) })
        fun asked(vararg texts: String) =
            GasPhone(store).apply { all(*texts, "João") }.state.cart.map { "${it.quantity} ${it.productId}" }.toSet()
        val water = sample.products.first { it.name.startsWith("Água") }.id
        assertEquals(setOf("2 p-gas-p13", "1 $water"), asked("2 p13", "e uma água"))
        assertEquals(setOf("2 p-gas-p13", "1 p-gas-p45"), asked("2 p13", "1 p45"))
        assertEquals(setOf("1 p-gas-p13", "1 $water"), asked("um gás", "água de 20 litros"))
        assertEquals(setOf("2 p-gas-p13"), asked("me vê um p13", "na verdade são dois"))
        assertEquals(setOf("1 p-gas-p45"), asked("um gás", "p45"))
    }

    @Test
    fun `antes do nome varios baloes entendidos nao chamam a loja`() {
        val p = GasPhone().apply { all("um gás", "e uma água", "na verdade 2 gás", "mais uma água", "João") }
        assertEquals(setOf("2 Gás P13", "2 Água 20 L"), p.state.cart.map { "${it.quantity} ${it.productName}" }.toSet())
        assertEquals(listOf("2 Gás P13 null", "1 Água 20 L null"), GasPhone().apply { all("gás", "2 gás e uma água", "João") }.items)
        for (text in listOf("cancela", "cancelar", "desisti")) {
            assertEquals(text, OrderStep.ASK_NAME, GasPhone().apply { all("um gás", text) }.step)
        }
        val lost = GasPhone().apply { all("um gás", "blá blá blá blá 1", "um gás", "um gás", "um gás") }
        assertEquals(OrderStep.HANDOFF, lost.step)
    }

    @Test
    fun `mais um gas e uma agua soma os dois`() {
        for (p in listOf(
            known("um gás", "mais um gás e uma água"),
            known("um gás").apply { burst("mais um gás e uma água") },
            GasPhone().apply { all("um gás", "mais um gás e uma água", "João") },
        )) {
            assertEquals(listOf(2, 1), listOf(p.quantityOf("Gás P13"), p.quantityOf("Água 20 L")))
        }
        val short = withStock("p-gas-p13", 1).known().apply { all("um gás", "mais um gás e uma água") }
        assertTrue(short.last.reply.orEmpty().contains("continua com *1 Gás P13, 1 Água 20 L*"))
        assertEquals(listOf(1, 1), listOf(short.quantityOf("Gás P13"), short.quantityOf("Água 20 L")))
    }

    private fun withStocks(vararg stocks: Pair<String, Int>): GasPhone {
        val sample = SampleRevenda.gasDoBairro()
        val byId = stocks.toMap()
        return GasPhone(sample.copy(variants = sample.variants.map { it.copy(stockCount = byId[it.productId] ?: it.stockCount) }))
    }

    @Test
    fun `mais do que cabe e sempre dito no carrinho e na pergunta de quantos`() {
        for (text in listOf("mais 2 gás", "quero mais 2 gás", "mais 60 gás")) {
            val p = withStock("p-gas-p13", 2).known().apply { all("um gás", "tenho", "voltar") }
            assertEquals(OrderStep.CART, p.step)
            val reply = p.say(text)
            assertTrue("$text: $reply", reply.contains("Só temos *2*") && reply.contains("continua com *1 Gás P13*"))
            p.say("2")
            assertEquals(text, 2, p.quantityOf("Gás P13"))
        }
        val water = withStock("p-gas-p13", 2).known().apply { all("um gás", "tenho", "voltar", "água") }
        if (water.step == OrderStep.QUANTITY) {
            val reply = water.say("mais 2 gás")
            assertTrue(reply, reply.contains("Não coloquei: *3x Gás P13 (só temos 2)*") && reply.contains("Água 20 L"))
            water.say("2")
            assertEquals(listOf(1, 2), listOf(water.quantityOf("Gás P13"), water.quantityOf("Água 20 L")))
        } else {
            throw AssertionError(water.transcript.toString())
        }
    }

    @Test
    fun `um item recusado nao leva os outros do mesmo balao`() {
        val p = withStock("p-gas-p13", 1).known().apply { all("um gás", "e uma água") }
        val reply = p.say("mais um gás e 2 águas")
        assertTrue(reply, reply.contains("Só temos *1*") && reply.contains("1 Gás P13") && reply.contains("3x Água 20 L"))
        p.say("voltar")
        assertEquals(listOf(1, 3), listOf(p.quantityOf("Gás P13"), p.quantityOf("Água 20 L")))
        val burst = withStock("p-gas-p13", 1).known().apply { all("um gás", "e uma água"); burst("2 gás e 3 águas"); say("voltar") }
        assertEquals(listOf(1, 3), listOf(burst.quantityOf("Gás P13"), burst.quantityOf("Água 20 L")))

        val agua = SampleRevenda.gasDoBairro().products.first { it.name == "Água 20 L" }.id
        val both = withStocks("p-gas-p13" to 1, agua to 1).known().apply { say("um gás") }
        val two = both.burst("2 gás e 3 águas")
        assertTrue(two, two.contains("Não coloquei: *2x Gás P13 (só temos 1)*") && two.contains("Só temos *1*"))
        val first = withStocks("p-gas-p13" to 1, agua to 1).known().say("2 gás e 3 águas")
        assertTrue(first, first.contains("Não coloquei: *2x Gás P13 (só temos 1)*") && first.contains("Só temos *1*"))
        val open = withStocks(agua to 1).known().apply { say("gás") }
        val asked = open.say("3 águas")
        assertTrue(asked, asked.contains("Não coloquei: *3x Água 20 L (só temos 1)*") && asked.contains("Gás P13"))
        assertEquals(OrderStep.QUANTITY, open.step)
    }

    @Test
    fun `outro e mais no meio da frase tambem somam antes de a tela sair`() {
        fun GasPhone.both() = listOf(quantityOf("Gás P13"), quantityOf("Água 20 L"))
        assertEquals(listOf(2, 0), known("um gás").apply { burst("outro gás") }.both())
        assertEquals(listOf(1, 1), known("um gás").apply { burst("outra água") }.both())
        assertEquals(listOf(2, 1), known("um gás").apply { burst("uma água e mais um gás") }.both())
        assertEquals(listOf(2, 1), known("um gás", "uma água e mais um gás").both())
        assertEquals(listOf(2, 1), known("um gás").apply { burst("2 gás e mais uma água") }.both())
        val open = known("um gás", "tenho", "voltar", "água")
        assertEquals(OrderStep.QUANTITY, open.step)
        open.burst("2 gás e 2 águas")
        assertEquals(listOf(2, 2), open.both())
        val asking = known("um gás", "tenho", "voltar", "água").apply { burst("quero 3 gás") }
        assertEquals(OrderStep.QUANTITY, asking.step)
        assertEquals(listOf(3, 0), asking.both())
    }

    @Test
    fun `mais um depois de uma recusa que ele nao viu nao vira um so`() {
        for (texts in listOf(
            listOf("3 gás", "mais um gás"), listOf("3 gás", "outro gás"), listOf("3 gás", "e mais um gás"), listOf("60 gás", "mais um gás"),
            listOf("3 gás", "mais um gás e uma água"), listOf("3 gás", "e uma água"),
        )) {
            val new = withStock("p-gas-p13", 2).apply { all(*texts.toTypedArray()) }
            val burst = withStock("p-gas-p13", 2).known().apply { say(texts[0]); burst(texts[1]) }
            for (reply in listOf(new.say("João"), burst.last.reply.orEmpty())) assertTrue("$texts: $reply", reply.contains("Só temos *2*"))
            for (p in listOf(new, burst)) {
                assertEquals(texts.toString(), 0, p.quantityOf("Gás P13"))
                assertEquals(texts.toString(), if ("água" in texts[1]) 1 else 0, p.quantityOf("Água 20 L"))
                p.say("2")
                assertEquals(texts.toString(), 2, p.quantityOf("Gás P13"))
            }
        }
        // Recusa vista, ou produto trocado: o número recusado não vale mais.
        assertEquals(1, withStock("p-gas-p13", 2).known().apply { all("3 gás", "mais um gás") }.quantityOf("Gás P13"))
        val other = withStock("p-gas-p13", 2).known().apply { say("3 gás"); burst("p45"); burst("mais um p45") }
        assertEquals(other.transcript.toString(), 1, other.quantityOf("Gás P45"))
    }

    private fun without(productId: String): GasPhone = withStock(productId, 0)

    private fun withStock(productId: String, count: Int): GasPhone {
        val sample = SampleRevenda.gasDoBairro()
        return GasPhone(sample.copy(variants = sample.variants.map { if (it.productId == productId) it.copy(stockCount = count) else it }))
    }

    @Test
    fun `numero que nao cabe no estoque ou no limite nao tira o que ja estava no pedido`() {
        fun check(stock: Int, kept: Int, water: Int, vararg texts: String) {
            val p = withStock("p-gas-p13", stock).known().apply { all(*texts) }
            val name = texts.toList().toString()
            val reply = p.last.reply.orEmpty()
            assertTrue("$name: $reply", reply.contains("continua com *${if (kept > 1) "${kept}x" else "1"} Gás P13*"))
            val other = withStock("p-gas-p13", stock).known().apply { all(*texts) }
            p.say("voltar")
            assertEquals(name, listOf(kept, water), listOf(p.quantityOf("Gás P13"), p.quantityOf("Água 20 L")))
            // O número que vem depois é o total, e não soma.
            other.say("1")
            assertEquals(name, listOf(1, water), listOf(other.quantityOf("Gás P13"), other.quantityOf("Água 20 L")))
        }
        check(1, 1, 1, "um gás", "e uma água", "mais um gás")
        check(3, 2, 1, "2 gás", "e uma água", "mais 2 gás")
        check(1, 1, 0, "um gás", "na verdade são dois")
        val burst = GasPhone().known().apply { all("um gás", "e uma água"); burst("60 gás"); say("voltar") }
        assertEquals(1, burst.quantityOf("Gás P13"))
        val both = withStock("p-gas-p13", 1).known().apply { say("um gás"); burst("2 gás e uma água"); say("voltar") }
        assertEquals(listOf(1, 1), listOf(both.quantityOf("Gás P13"), both.quantityOf("Água 20 L")))
        val new = withStock("p-gas-p13", 1).apply { all("um gás", "e uma água", "mais um gás", "João", "voltar") }
        assertEquals(listOf(1, 1), listOf(new.quantityOf("Gás P13"), new.quantityOf("Água 20 L")))
    }

    @Test
    fun `o que acabou e avisado mesmo quando outro balao vem logo depois`() {
        for ((first, second) in listOf("um gás" to "e uma água", "2 gás" to "uma água", "um gás" to "um p45")) {
            val new = without("p-gas-p13").apply { all(first, second, "João") }
            val known = without("p-gas-p13").known().apply { say(first); burst(second) }
            for (p in listOf(new, known)) {
                val reply = p.last.reply.orEmpty()
                assertTrue("$first / $second: $reply", reply.contains("Acabou agorinha: *Gás P13*"))
                assertEquals("$first / $second", 1, p.state.cart.size)
            }
        }
        val third = without("p-gas-p13").known().apply { say("um gás"); burst("uma água"); burst("um p45") }
        assertTrue(third.last.reply.orEmpty().contains("Acabou agorinha: *Gás P13*"))
        val again = without("p-gas-p13").known().apply { say("um gás"); burst("um gás") }
        assertTrue(again.last.reply.orEmpty().contains("Acabou agorinha: *Gás P13*"))
        val seen = without("p-gas-p13").known().apply { say("um gás"); say("uma água") }
        assertFalse(seen.last.reply.orEmpty().contains("Acabou agorinha"))
        val later = without("p-gas-p45").known().apply { say("um gás"); burst("e um p45") }
        assertEquals(listOf("1 Gás P13 null"), later.items)
        assertTrue(later.last.reply.orEmpty().let { it.contains("Acabou agorinha: *Gás P45*") && it.contains("botijão vazio") })
    }

    @Test
    fun `o que acabou nao leva junto o resto do mesmo balao`() {
        for (text in listOf("um gás e uma água", "uma água e um gás", "oi, me vê 1 gás e 1 água", "gás e uma água")) {
            val new = without("p-gas-p13").apply { all(text, "João") }
            val known = without("p-gas-p13").known().apply { say(text) }
            for (p in listOf(new, known)) {
                val reply = p.last.reply.orEmpty()
                assertEquals("$text: $reply", listOf("1 Água 20 L null"), p.items)
                assertTrue("$text: $reply", reply.contains("Acabou agorinha: *Gás P13*") && reply.contains("vazio"))
            }
        }
        val three = without("p-gas-p13").known().apply { say("2 gás, 3 águas e um p45") }
        assertEquals(listOf("3 Água 20 L null", "1 Gás P45 null"), three.items)
        // Depois de vista, a falta não se repete.
        assertFalse(without("p-gas-p13").known().apply { say("um gás e uma água") }.say("tenho").contains("Acabou"))
        // Com o pedido já começado, na tela vista e na rajada.
        for (seen in listOf(true, false)) {
            val p = without("p-gas-p45").known().apply { say("um gás"); if (seen) say("e uma água e um p45") else burst("uma água e um p45") }
            val reply = p.last.reply.orEmpty()
            assertEquals("$seen: $reply", listOf("1 Gás P13 null", "1 Água 20 L null"), p.items)
            assertEquals("$seen: $reply", 1, Regex("Acabou agorinha: \\*Gás P45\\*").findAll(reply).count())
        }
    }

    /** A falta de um item não muda os outros: o pedido fica igual ao de tudo em estoque, menos o que acabou. */
    @Test
    fun `item em falta no balao nunca muda a quantidade nem o tamanho dos outros`() {
        val firsts = listOf("um gás", "2 gás", "3 gás", "um p45", "2 águas", "gás", "um gás|tenho", "um gás|tenho|voltar", "2 águas|tenho os 2|voltar")
        val nexts = listOf(
            "um gás e mais uma água", "2 gás e mais uma água", "um gás e uma água também", "um gás e uma água", "mais um gás e uma água",
            "uma água e mais um gás", "um p45 e uma água", "água e p45", "gás e água", "na verdade 2 gás e uma água", "um p13 e mais uma água também",
            "um p45 e mais um gás", "é um p45 e uma água", "2 gás e um p45", "3 águas e mais um p45", "outro gás e uma água",
        )
        val wrong = mutableListOf<String>()
        for ((gone, name) in listOf("p-agua-20l" to "Água 20 L", "p-gas-p13" to "Gás P13", "p-gas-p45" to "Gás P45"))
            for (first in firsts) for (next in nexts) for (mode in listOf("visto", "rajada", "novo")) {
                fun cart(p: GasPhone): Map<String, Int>? {
                    val before = first.split("|")
                    if (mode == "novo") {
                        if (before.size > 1) return null
                        p.all(first, next, "João")
                    } else {
                        p.known().all(*before.toTypedArray())
                        if (mode == "visto") p.say(next) else p.burst(next)
                    }
                    return p.state.cart.groupBy { it.productName }.mapValues { (_, lines) -> lines.sumOf { it.quantity } }
                }
                val all = cart(GasPhone()) ?: continue
                // Sem o item desde o começo a conversa é outra.
                if (GasPhone().known().apply { all(*first.split("|").toTypedArray()) }.let { p -> p.state.cart.any { it.productName == name } || p.state.selectedProductId == gone }) continue
                val short = cart(without(gone)).orEmpty()
                val more = short.filter { (product, count) -> count > (all[product] ?: 0) }
                val swapped = all.keys - short.keys - name
                if (more.isNotEmpty() || swapped.isNotEmpty() || (short != all - name)) wrong += "$name em falta, $mode: $first / $next: $short, e com tudo $all"
            }
        assertTrue("${wrong.size}:\n" + wrong.joinToString("\n"), wrong.isEmpty())
    }

    @Test
    fun `dois itens em falta no mesmo balao sao ditos os dois`() {
        val both = withStocks("p-gas-p13" to 0, "p-agua-20l" to 0).known().apply { say("um gás e uma água") }
        val reply = both.last.reply.orEmpty()
        assertTrue(reply, reply.contains("Acabou agorinha: *Gás P13, Água 20 L*") && reply.contains("Gás P45"))
        assertTrue(both.items.isEmpty())
        // Um só continua como era, também com o número em outra frase.
        for (text in listOf("um gás", "acabou o gás, manda um")) {
            val one = without("p-gas-p13").known().say(text)
            assertTrue("$text: $one", one.contains("*Gás P13* acabou agorinha. Olha o que ainda tem"))
        }
    }

    @Test
    fun `com dois itens no balao a falta de estoque diz de qual item fala`() {
        for (text in listOf("2 gás e 2 águas", "2 águas e 2 gás")) {
            val p = withStock("p-gas-p13", 1).known()
            val reply = p.say(text)
            assertTrue("$text: $reply", reply.contains("Só temos *1* de *Gás P13*") && reply.contains("continua com *2x Água 20 L*"))
            p.say("1")
            assertEquals(text, listOf(1, 2), listOf(p.quantityOf("Gás P13"), p.quantityOf("Água 20 L")))
        }
        val later = withStock("p-gas-p13", 1).known().apply { say("um p45"); burst("2 gás e 2 águas") }.last.reply.orEmpty()
        assertTrue(later, later.contains("Só temos *1* de *Gás P13*"))
        val limit = known().say("60 gás e uma água")
        assertTrue(limit, limit.contains("Para *Gás P13*, o limite é de até *50 unidades*"))
        val gone = withStocks("p-gas-p13" to 1, "p-agua-20l" to 0).known().say("2 gás e 2 águas")
        assertTrue(gone, gone.contains("Acabou agorinha: *Água 20 L*") && gone.contains("Só temos *1* de *Gás P13*"))
        // Um item só continua como era.
        assertTrue(withStock("p-gas-p13", 1).known().say("2 gás").contains("Só temos *1*. Quantas você quer?"))
    }

    @Test
    fun `outro gas escrito logo depois tambem avisa que acabou`() {
        val p = without("p-gas-p45").known().apply { say("um gás"); burst("outro p45") }
        val reply = p.last.reply.orEmpty()
        assertTrue(reply, reply.contains("Acabou agorinha: *Gás P45*"))
        assertEquals(listOf("1 Gás P13 null"), p.items)
    }

    @Test
    fun `preco do que acabou e do que tem responde os dois`() {
        val p = without("p-gas-p13").known()
        val reply = p.say("quanto tá o gás e a água?")
        assertTrue(reply, reply.contains("Gás P13") && reply.contains("15,00"))
        assertTrue(p.items.isEmpty())
    }

    @Test
    fun `cumprimento no primeiro balao nao faz o gas sumir`() {
        for (first in listOf("oi, tudo bem? quero um gás", "boa noite, tudo bem? me vê um gás", "Oi tudo bem quero um gás")) {
            val p = GasPhone().apply { all(first, "uma água", "João") }
            assertEquals(first, setOf("1 Gás P13", "1 Água 20 L"), p.state.cart.map { "${it.quantity} ${it.productName}" }.toSet())
        }
        val stuck = GasPhone().apply { all("oi", "quero carvão", "tem carvão", "quero carvão", "tem carvão") }
        assertEquals(OrderStep.HANDOFF, stuck.step)
        assertEquals(OrderStep.ASK_NAME, GasPhone().apply { all("um gás", "e um carvão") }.step)
    }

    @Test
    fun `escolher o p13 na lista deixa de ser suposicao`() {
        val p = known("um gás", "tenho", "voltar", "3")
        assertTrue(p.transcript.toString(), p.items.isEmpty())
        p.all("1", "1", "1 p45")
        assertEquals(p.transcript.toString(), setOf("1 Gás P13", "1 Gás P45"), p.state.cart.map { "${it.quantity} ${it.productName}" }.toSet())
    }

    @Test
    fun `troca que nao cabe no estoque diz o que continua no pedido`() {
        val sample = SampleRevenda.gasDoBairro()
        val short = sample.copy(variants = sample.variants.map { if (it.productId == "p-gas-p45") it.copy(stockCount = 1) else it })
        val p = GasPhone(short).known()
        p.say("2 gás")
        val reply = p.say("p45")
        assertTrue(reply, reply.contains("Só temos *1*") && reply.contains("continua com *2x Gás P13*"))
        assertEquals(2, p.quantityOf("Gás P13"))
    }

    // ---------- 2. o segundo balão, antes da resposta sair ----------

    @Test
    fun `segundo balao curto ou repetindo tudo tambem corrige`() {
        for (text in listOf("quero 2", "quero dois", "manda 2", "dois", "melhor dois")) {
            assertEquals(text, listOf("2 Gás P13 null"), known("um gás").apply { burst(text) }.items)
        }
        for (text in listOf("2 gás e uma água", "são 2 gás e uma água")) {
            assertEquals(text, listOf("2 Gás P13 null", "1 Água 20 L null"), known("um gás").apply { burst(text) }.items)
        }
        val two = known("um gás e uma água")
        val shown = two.say("quero 2 gás")
        assertEquals(2, two.quantityOf("Gás P13"))
        assertTrue(shown, shown.contains("2x Gás P13"))
        val both = known("um gás e uma água").apply { burst("2 gás e 2 águas") }
        assertEquals(listOf(2, 2), listOf(both.quantityOf("Gás P13"), both.quantityOf("Água 20 L")))
        for (text in listOf("2", "1", "um", "quero um")) assertEquals(text, 1, known("um gás").apply { burst(text) }.quantityOf("Gás P13"))
        assertEquals("um = quantos vazios", 2, known("2 gás").apply { burst("um") }.quantityOf("Gás P13"))
        val p = known("um gás", "tenho")
        assertEquals(OrderStep.NEIGHBORHOOD, p.step)
        p.burst("e uma água")
        assertEquals(listOf("1 Gás P13 true", "1 Água 20 L null"), p.items)
        p.say("tenho")
        assertEquals(OrderStep.CART, p.step)
    }

    @Test
    fun `sem entender o primeiro balao o segundo nao vira o pedido inteiro`() {
        val p = GasPhone()
        p.all("quero um gás e um registro novo", "e uma água", "João")
        assertTrue(p.items.toString(), p.items.isEmpty())
    }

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
        val p = known("1", "1", "tenho", "mais um gás", "tenho os 2")
        assertEquals(listOf("2 Gás P13 true"), p.items)
        val total = known("1", "1", "tenho").say("mais gás")
        assertTrue(total, total.contains("já tem *1*") && total.contains("ao todo"))
    }

    // ---------- 4. o que não é endereço ----------

    private fun atAddress(): GasPhone = known("um gás", "tenho", "centro").also { assertEquals(OrderStep.ADDRESS_TEXT, it.step) }

    @Test
    fun `cancelar corrigir e perguntar nao viram endereco`() {
        for (text in listOf("cancelar", "pode cancelar pra mim", "cancela aí moço", "acho que vou cancelar", "quero cancelar o pedido", "desisti", "não quero mais", "não vou querer mais", "deixa pra lá", "na verdade são dois", "quero 2 gás", "quanto fica com a entrega?", "vocês aceitam pix?")) {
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
            "perto da cancela", "ao lado da cancela do trem", "portão azul, não dá pra errar", "não posso descer, deixa na portaria",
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
