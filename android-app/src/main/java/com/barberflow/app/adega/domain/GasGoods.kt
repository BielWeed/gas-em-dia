package com.barberflow.app.adega.domain

import java.text.Normalizer
import java.util.Locale

/** O que a revenda vende, lido do nome do produto: decide o emoji, a palavra do vasilhame e o que "gás" quer dizer. */
enum class GoodsKind(val container: String, val containers: String) {
    GAS("botijão", "botijões"),
    WATER("galão", "galões"),
    OTHER("vasilhame", "vasilhames"),
    ;

    fun containerFor(quantity: Int): String = if (quantity == 1) container else containers
}

/** [size]: quilos do gás ou litros da água, quando o nome diz. */
data class Goods(val kind: GoodsKind, val size: Int?)

/** Rótulo da variação única de cada produto: nunca aparece para ninguém. */
const val PLAIN_VARIANT_LABEL = "Unidade"

/** O botijão de cozinha: é dele que se fala quando alguém pede só "gás", e é ele que o vale Gás do Povo paga. */
const val KITCHEN_GAS_KG = 13

private val MARKS = Regex("\\p{Mn}+")
private val GOODS_TOKEN = Regex("\\d+|[a-z]+")
private val GAS_WORDS = setOf(
    "gas", "gaz", "glp", "botijao", "botijoes", "butijao", "butijoes", "bujao", "bujoes", "botija", "botijas",
    "ultragaz", "liquigas", "supergasbras", "copagaz", "nacionalgas", "fogas",
)

/** Sem tamanho no nome, "gás de cozinha" e "botijão de gás" são o de 13 kg. */
private val KITCHEN_WORDS = setOf("cozinha", "botijao", "butijao", "bujao", "botija")
private val OTHER_SIZE_WORDS = setOf("grande", "pequeno", "industrial", "empilhadeira")
private val WATER_WORDS = setOf("agua", "aguas")
private val WATER_CONTAINERS = setOf("galao", "galoes", "garrafao", "garrafoes")

/** Peças e acessórios: "Registro de gás" não é gás. */
private val ACCESSORIES = setOf(
    "registro", "mangueira", "regulador", "kit", "valvula", "abracadeira", "fogareiro", "acendedor", "isqueiro", "fogao",
    "suporte", "bomba", "capa", "carrinho", "lamparina", "macarico", "vela", "carvao",
)
private val KG = setOf("kg", "kgs", "kilo", "kilos", "quilo", "quilos", "k")
private val LITERS = setOf("l", "lt", "lts", "litro", "litros")

fun goodsWords(text: String): List<String> =
    GOODS_TOKEN.findAll(MARKS.replace(Normalizer.normalize(text, Normalizer.Form.NFD), "").lowercase(Locale.ROOT)).map { it.value }.toList()

fun goodsOf(name: String, label: String = ""): Goods {
    val words = goodsWords("$name $label")
    val kilos = sizeBefore(words, KG) ?: sizeAfterP(words)
    val liters = sizeBefore(words, LITERS)
    val kind = when {
        words.any { it in ACCESSORIES } -> GoodsKind.OTHER
        words.any { it in WATER_WORDS } -> GoodsKind.WATER
        words.any { it in GAS_WORDS } || sizeAfterP(words) != null -> GoodsKind.GAS
        words.any { it in WATER_CONTAINERS } -> GoodsKind.WATER
        else -> GoodsKind.OTHER
    }
    return Goods(
        kind,
        when (kind) {
            GoodsKind.GAS -> kilos ?: words.firstNotNullOfOrNull { it.toIntOrNull() }
                ?: KITCHEN_GAS_KG.takeIf { words.any { it in KITCHEN_WORDS } && words.none { it in OTHER_SIZE_WORDS } }
            GoodsKind.WATER -> liters ?: words.firstNotNullOfOrNull { it.toIntOrNull() }
            GoodsKind.OTHER -> null
        },
    )
}

private fun sizeBefore(words: List<String>, units: Set<String>): Int? =
    words.zipWithNext().firstOrNull { (number, unit) -> number[0].isDigit() && unit in units }?.first?.toIntOrNull()

/** "P13" chega partido em "p" e "13". */
private fun sizeAfterP(words: List<String>): Int? =
    words.zipWithNext().firstOrNull { (letter, number) -> letter == "p" && number[0].isDigit() }?.second?.toIntOrNull()

val MenuOffer.goods: Goods get() = goodsOf(product.name, variant.label)

/** O vale paga UMA troca do botijão de 13 kg: quem não entrega o vazio não tem o que o vale pague. */
fun voucherLine(lines: List<QuoteLine>): QuoteLine? = lines.firstOrNull {
    it.customerBringsDeposit == true && it.offer.goods == Goods(GoodsKind.GAS, KITCHEN_GAS_KG)
}
