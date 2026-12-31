package com.barberflow.app.adega.conversation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Milhares de jeitos de escrever a mesma coisa: o robô entende o pedido, e nunca põe no pedido o que ninguém pediu. */
class GasPhraseSweepTest {
    private val openings = listOf("", "oi ", "Oi, ", "bom dia ", "Boa tarde! ", "boa noite, ", "opa ", "olá, tudo bem? ", "ei moço ", "por favor ")
    private val verbs = listOf("", "me vê ", "me ve ", "quero ", "queria ", "manda ", "me manda ", "traz ", "preciso de ", "gostaria de ", "vou querer ", "pode mandar ", "tem como mandar ")
    private val endings = listOf("", " por favor", " pfv", " aqui em casa", " pra mim", "!", ".")

    private fun failures(goods: Map<String, List<String>>): List<String> {
        val failed = mutableListOf<String>()
        for ((said, expected) in goods) for (a in openings) for (v in verbs) for (e in endings) {
            val text = "$a$v$said$e"
            val p = GasPhone().known()
            p.say(text)
            val got = if (p.step == OrderStep.QUANTITY) listOf("? ${p.state.selectedProductId}") else p.items
            if (got != expected) failed += "\"$text\" -> $got (${p.step})"
        }
        return failed
    }

    @Test
    fun `pedidos escritos de muitos jeitos`() {
        val failed = failures(
            mapOf(
                "um gás" to listOf("1 Gás P13 null"),
                "1 gas" to listOf("1 Gás P13 null"),
                "um botijão" to listOf("1 Gás P13 null"),
                "um butijao de gas" to listOf("1 Gás P13 null"),
                "2 p13" to listOf("2 Gás P13 null"),
                "dois botijões de 13kg" to listOf("2 Gás P13 null"),
                "uma água" to listOf("1 Água 20 L null"),
                "3 galões de água" to listOf("3 Água 20 L null"),
                "um gás e uma água" to listOf("1 Gás P13 null", "1 Água 20 L null"),
                "gás" to listOf("? p-gas-p13"),
                "um p45" to listOf("1 Gás P45 null"),
            ),
        )
        assertTrue("${failed.size} falhas:\n" + failed.take(60).joinToString("\n"), failed.isEmpty())
    }

    @Test
    fun `cheiro de gas de muitos jeitos`() {
        val leaks = listOf(
            "tá vazando gás", "ta vazando gas", "vazamento de gas", "vasamento de gás", "to sentindo cheiro de gas", "tem um cheiro forte de gás aqui",
            "cheirando a gás", "xeiro de gas", "botijao chiando", "o botijão tá chiando", "gás escapando", "o registro tá vazando", "tá vazando", "mangueira vazando",
            "botijão pegando fogo", "o botijão ta soltando gás", "gas vazano", "cheiro de gás forte demais", "acho que tá vazando o gás", "socorro o gás ta vazando",
        )
        val failed = leaks.flatMap { leak -> openings.map { "$it$leak" } + endings.map { "$leak$it" } }.filterNot(::isGasLeak)
        assertEquals(emptyList<String>(), failed)
    }

    @Test
    fun `o que nao e cheiro de gas`() {
        val normal = listOf(
            "me vê um gás", "meu gás acabou", "o botijão tá vazio", "tenho um vazio", "galão vazando", "água vazando do galão", "quero gás", "o gás chegou?",
            "registro de gás", "vende mangueira?", "quanto tá o gás", "sim, tenho o vazio", "Rua do Fogo, 12", "Vasco da Gama, 100", "Rua Chile, 30", "tem carvão?",
            "acabou o fogo do fogão", "sem cheiro", "gás do povo",
        )
        assertEquals(emptyList<String>(), normal.filter(::isGasLeak))
    }

    @Test
    fun `conversa comum nunca entra no pedido`() {
        val talk = listOf(
            "não quero gás", "cancela o gás", "o gás do vizinho acabou", "vocês entregam até que horas?", "ontem pedi 2 gás e veio errado", "meu gás durou 30 dias",
            "tem desconto em 2 gás?", "o último gás veio leve", "quero falar sobre o gás que comprei", "qual a marca do gás?", "obrigado pelo gás", "não vou querer água",
            "vocês vendem fogão?", "meu tio pediu 3 gás?",
        )
        val wrong = talk.mapNotNull { text ->
            val p = GasPhone().known()
            p.say(text)
            if (p.items.isEmpty()) null else "\"$text\" -> ${p.items}"
        }
        assertEquals(emptyList<String>(), wrong)
    }
}
