package com.barberflow.app.adega.conversation

import com.barberflow.app.adega.domain.GoodsKind
import com.barberflow.app.adega.domain.goodsOf
import com.barberflow.app.adega.domain.goodsWords

/*
 * A pergunta do vasilhame: quantos vazios o cliente entrega na troca. A resposta vale dinheiro (o botijão novo é cobrado),
 * então só passa o que não deixa dúvida; o resto pergunta de novo.
 */

internal sealed interface EmptiesAnswer {
    data class Has(val count: Int) : EmptiesAnswer

    /** "Tenho só uma parte": falta dizer quantos. */
    data object SomeOfThem : EmptiesAnswer
}

private val GAS_CONTAINERS = setOf("botijao", "botijoes", "butijao", "butijoes", "bujao", "bujoes", "botija", "botijas")
private val WATER_CONTAINERS = setOf("galao", "galoes", "garrafao", "garrafoes")
private val ANY_CONTAINER = setOf("vasilhame", "vasilhames", "casco", "cascos")
private val CONTAINERS = GAS_CONTAINERS + WATER_CONTAINERS + ANY_CONTAINER
private val ONE_CONTAINER = setOf("botijao", "butijao", "bujao", "botija", "galao", "garrafao", "vasilhame", "casco", "vazio", "vazia")
private val GAS_WORDS = setOf("gas", "gaz", "glp")
private val WATER_WORDS = setOf("agua", "aguas", "mineral")
private val CONTAINER_WORDS = CONTAINERS + setOf("gas", "agua")

/** A partir desta quantidade a pergunta é "quantos vazios você tem?": numa lista, o "3" de quem tem os 3 valeria "não tenho". */
internal const val COUNT_EMPTIES_FROM = 3
private val EMPTY_WORDS = setOf("vazio", "vazios", "vazia", "vazias")
private val HAVE = setOf("tenho", "tem", "temos")
private val YES = setOf("sim", "ss", "s", "claro", "aham", "uhum", "positivo", "certo", "isso", "ok")
private val NO = setOf("nao", "n", "nenhum", "nenhuma")
private val ALL = setOf("todos", "todas", "ambos")
private val ONLY = setOf("so", "somente", "apenas")
private val SWAP = setOf("troca", "trocar", "trocas")
private val NUMBERS = mapOf(
    "um" to 1, "uma" to 1, "dois" to 2, "duas" to 2, "tres" to 3, "quatro" to 4, "cinco" to 5, "seis" to 6, "sete" to 7,
    "oito" to 8, "nove" to 9, "dez" to 10,
)
private val FILLERS = setOf(
    "eu", "o", "os", "a", "as", "de", "para", "pra", "pro", "na", "no", "aqui", "ja", "em", "casa", "por", "favor", "comigo", "e", "sim",
    "senhor", "senhora", "moco", "moca", "amigo", "amiga",
)
private val WITH_CONTAINER = setOf("quero", "com", "o", "os", "um", "por", "favor", "novo", "novos", "cheio", "cheios", "nao", "n", "sem", "troca")
private val PRODUCT_CODE = Regex("(?i)\\bp ?\\d{1,2}\\b")

private val SAID_SIZE = Regex("(?i)\\bp ?(\\d{1,2})\\b|\\b(\\d{1,2}) ?(?:kg|kgs|kilos?|quilos?)\\b")

/** A resposta sobre os vazios de [line]. "1 p45", quando a pergunta é do P13, fala de outro botijão. */
internal fun parseEmpties(text: String, line: CartLine, asking: Boolean): EmptiesAnswer? {
    val size = goodsOf(line.productName, line.variantLabel).size
    val said = SAID_SIZE.findAll(text).map { match -> match.groupValues.drop(1).first { it.isNotEmpty() }.toInt() }
    if (size != null && said.any { it != size }) return null
    return parseEmpties(text, line.quantity, asking, line.kind)
}

/** [asking] = o cliente está respondendo "quantos vazios você tem?". `null` = não dá para ter certeza. */
internal fun parseEmpties(text: String, quantity: Int, asking: Boolean, kind: GoodsKind = GoodsKind.OTHER): EmptiesAnswer? {
    if ('?' in text) return null
    val number = parseMenuNumber(text)
    if (asking) {
        val count = number ?: if (text.trim() == "0") 0 else null
        if (count != null) return if (count in 0..quantity) EmptiesAnswer.Has(count) else null
    } else if (number != null) {
        return when {
            quantity == 1 -> if (number == 1) EmptiesAnswer.Has(1) else if (number == 2) EmptiesAnswer.Has(0) else null
            quantity >= COUNT_EMPTIES_FROM -> EmptiesAnswer.SomeOfThem
            // Com 2, o número da opção é também quantos vazios ele tem: "2" nunca cobra um botijão de quem tem os dois.
            number == 1 || number == 2 -> EmptiesAnswer.Has(number)
            number == 3 -> EmptiesAnswer.Has(0)
            else -> null
        }
    }
    return writtenEmpties(goodsWords(PRODUCT_CODE.replace(text, " botijao ")), quantity, asking, kind)
}

private fun writtenEmpties(words: List<String>, quantity: Int, asking: Boolean, kind: GoodsKind): EmptiesAnswer? {
    if (words.isEmpty()) return null
    // "Tenho o galão" ou "e uma água", quando a pergunta é do botijão, fala de outra coisa.
    val other = when (kind) {
        GoodsKind.GAS -> WATER_CONTAINERS + WATER_WORDS
        GoodsKind.WATER -> GAS_CONTAINERS + GAS_WORDS
        GoodsKind.OTHER -> emptySet()
    }
    if (words.any { it in other }) return null
    // "Quero com o botijão", "sem troca, com o galão": quem compra o vasilhame não entrega vazio nenhum.
    if ("com" in words && words.all { it in WITH_CONTAINER || it in CONTAINER_WORDS }) {
        val without = "sem" in words
        return when {
            // "Não, com troca" e "não quero com troca" têm as mesmas palavras: pergunta de novo.
            words.any { it in NO } -> null
            // "Quero o gás com troca" é o contrário de "quero com o botijão".
            words.any { it in SWAP } && !without -> if (quantity == 1) EmptiesAnswer.Has(1) else null
            without && words.none { it in SWAP } -> null
            words.any { it in CONTAINERS } -> EmptiesAnswer.Has(0)
            else -> null
        }
    }
    val counts = words.mapNotNull { word -> NUMBERS[word] ?: word.toIntOrNull() }
    val known = words.all { word ->
        word in FILLERS || word in CONTAINER_WORDS || word in EMPTY_WORDS || word in HAVE || word in YES || word in NO ||
            word in ALL || word in ONLY || word in SWAP || word in NUMBERS || word[0].isDigit()
    }
    if (!known || counts.size > 1) return null
    if (words.any { it in NO }) {
        val clear = counts.isEmpty() && words.none { it in ALL || it in ONLY || it in YES }
        // "Não" seco a "você tem os 2?" ainda pode ser "tenho 1".
        val said = quantity == 1 || words.any { it in HAVE || it == "nenhum" || it == "nenhuma" }
        // "Não, é na troca" é o contrário de "não tenho para troca".
        val swap = words.any { it in SWAP } && words.none { it in HAVE }
        return if (clear && said && !swap) EmptiesAnswer.Has(0) else null
    }
    val count = counts.singleOrNull()
    if (count != null) {
        val explained = words.any { it in HAVE || it in ONLY || it in EMPTY_WORDS || it in SWAP || it in YES } || words[0] == "os" || asking
        // "Tenho 2" quando só precisa de 1 também serve; número grande demais é outra coisa ("tenho 13").
        return if (explained && count in 0..maxOf(quantity, 10)) EmptiesAnswer.Has(minOf(count, quantity)) else null
    }
    if (words.any { it in ONLY }) return null
    // "Tenho", para "quantos?", não diz quantos; "tenho o botijão", com 2 no pedido, pode ser um só.
    if (quantity > 1 && words.none { it in ALL } && (asking || words.any { it in ONE_CONTAINER })) return null
    return if (words.any { it in HAVE || it in YES || it in ALL || it in SWAP || it in EMPTY_WORDS }) EmptiesAnswer.Has(quantity) else null
}

/** Responde a linha [index]: [empties] saem na troca e o resto leva o vasilhame, ou sai do pedido quando a loja só vende na troca. */
internal fun List<CartLine>.withEmpties(index: Int, empties: Int): List<CartLine> = flatMapIndexed { i, line ->
    if (i != index) return@flatMapIndexed listOf(line)
    val missing = line.quantity - empties
    listOfNotNull(
        if (empties > 0) line.copy(quantity = empties, customerBringsDeposit = true) else null,
        if (missing > 0 && line.depositUnitCents > 0L) line.copy(quantity = missing, customerBringsDeposit = false) else null,
    )
}

internal fun CartLine.sameItemAs(other: CartLine): Boolean =
    productId == other.productId && variantId == other.variantId && temperature == other.temperature
