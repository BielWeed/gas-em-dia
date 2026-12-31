package com.barberflow.app.adega.conversation

import com.barberflow.app.adega.domain.Neighborhood
import com.barberflow.app.adega.domain.goodsWords

/* Respostas escritas nas perguntas de endereço: "sim", "outro", "vou buscar", "Boa Vista". Só a frase inteira vale. */

private val PICKUP = Regex(
    "(?:eu )?(?:(?:vou|quero|queria|posso|prefiro|pode ser|vou passar|passo) )?(?:para |pra )?(?:ir )?(?:buscar|retirar|retiro|busco|pegar|pego|retirada)" +
        "(?: (?:o gas|a agua))?(?: (?:ai|la|na loja|no local|no balcao|na revenda|no deposito|ai na loja))?",
)
private val OTHER_ADDRESS = setOf("nao", "outro", "outro endereco", "em outro endereco", "nao outro", "nao outro endereco", "mudar", "mudar endereco", "mudei")
private val SAME_ADDRESS = setOf("sim nesse", "nesse", "nesse mesmo", "no mesmo", "mesmo endereco", "no mesmo endereco", "o mesmo", "sim no mesmo", "sim nesse mesmo", "esse mesmo", "esse")
private val BEFORE_NAME = Regex("^(?:(?:e|eh|fica|moro|aqui|no|na|em) )*(?:bairro )?(?:(?:do|da|no|na) )?")

private val STREET = Regex("^(?:(?:e|eh|fica|moro|na|no|aqui) )*(?:rua|r(?= [a-z])|av|avenida|travessa|tv|alameda|praca|rodovia|estrada|beco|viela|quadra|qd|servidao|condominio|cond) .*(?:\\d|\\bs n\\b|\\bsn\\b).*")
private val ADDRESS_SPLIT = Regex("[,;\\n]+|\\s[-–—]+\\s")

private fun plainAnswer(text: String): String = goodsWords(text).joinToString(" ")

internal fun wantsPickup(text: String): Boolean = '?' !in text && PICKUP.matches(plainAnswer(text))

/** 1 = no endereço da tela, 2 = outro, [pickup] = buscar na loja (`null` quando a tela não oferece). */
internal fun addressChoice(text: String, pickup: Int?): Int? {
    parseMenuNumber(text)?.let { return it }
    if ('?' in text) return null
    val plain = plainAnswer(text)
    return when {
        isClearYes(text) || plain in SAME_ADDRESS -> 1
        plain in OTHER_ADDRESS -> 2
        pickup != null && wantsPickup(text) -> pickup
        else -> null
    }
}

/** O bairro escrito por inteiro ("boa vista", "no bairro Boa Vista"), mesmo em outra página da lista. */
internal fun writtenNeighborhood(text: String, ctx: OrderTurnContext): Neighborhood? {
    if ('?' in text) return null
    val active = OrderCheckout.activeNeighborhoods(ctx)
    if (wantsPickup(text)) return active.firstOrNull { it.isPickup }
    val plain = plainAnswer(text)
    val said = setOf(plain, BEFORE_NAME.replace(plain, "")).map { it.replace(" ", "") }.filter { it.isNotEmpty() }
    return active.filter { !it.isPickup && plainAnswer(it.name).replace(" ", "") in said }.singleOrNull()
}

/** "Rua das Flores, 120": escrito antes da hora ou no lugar do bairro. Precisa do começo de rua e de um número. */
internal fun looksLikeAddress(text: String): Boolean =
    '?' !in text && text.length in ADDRESS_MIN_LEN..ADDRESS_MAX_LEN && STREET.matches(plainAnswer(text))

private val PLACE_START = Regex(
    "^(?:(?:e|eh|fica|moro|na|no|aqui) )*(?:rua|r|av|avenida|travessa|tv|alameda|praca|rodovia|estrada|beco|viela|quadra|qd|servidao|condominio|cond|" +
        "sitio|chacara|fazenda|casa|apto?|apartamento|bloco|lote|km|vila|residencial|predio|edificio)\\b",
)
private val QUESTION_START = Regex("^(?:e |mas )?(?:quanto|qual|quais|voces?|vcs?|tem|aceitam?|pode|posso|da|como|quando|que|onde|demora|cade)\\b")

private val GIVES_UP_WHOLE = listOf(
    "(?:(?:oi|ah|entao|nao|eu|quero|queria|prefiro|pode|vou|melhor|acho|que|moco|moca|favor|por favor) )*(?:cancela|cancelar|cancele|cancelei|desist[a-z]+)" +
        "(?: (?:o|a|do|da|meu|minha|esse|este|essa|isso|tudo|ai|ja|pra|para|mim|moco|moca|amigo|amiga|por|favor|pedido|gas|agua|compra|mais|entao|obrigado|obrigada))*",
    "(?:eu )?nao (?:quero|preciso|posso|consigo|vou querer|vou|da) mais(?: (?:nao|nada|o|pedido|gas|agua|pedir|comprar|obrigado|obrigada))*",
    "(?:eu )?nao (?:quero|vou querer)(?: nada)?(?: obrigado| obrigada)?|nao vai dar|nao|deixa (?:pra|para) la|deixa quieto|esquece",
).map { Regex("^(?:$it)$") }

/**
 * "Cancelar", "não quero mais": a frase inteira desiste. "Perto da cancela" e "não posso descer, deixa na portaria" ensinam o caminho, e
 * o entregador precisa delas.
 */
internal fun givesUpAtAddress(text: String): Boolean = plainAnswer(text).let { plain -> GIVES_UP_WHOLE.any { it.matches(plain) } }

/** Desistência, correção do pedido ou pergunta: nada disso é a rua. Na dúvida, `false`, e vale como endereço. */
internal fun isNotAnAddress(text: String, ctx: OrderTurnContext): Boolean {
    if (ctx.sellsAlcohol) return false
    val plain = plainAnswer(text)
    if (PLACE_START.containsMatchIn(plain)) return false
    return givesUpAtAddress(text) || correctedNumber(text) != null || parseQuickOrder(text, ctx) != null ||
        ('?' in text && QUESTION_START.containsMatchIn(plain))
}

/** O bairro dito dentro do endereço ("Rua A, 10, Centro"): só um pedaço que seja o nome inteiro de um bairro da loja, e um bairro só. */
internal fun neighborhoodInside(address: String, ctx: OrderTurnContext): Neighborhood? =
    ADDRESS_SPLIT.split(address).drop(1).mapNotNull { writtenNeighborhood(it, ctx) }.filterNot { it.isPickup }.distinctBy { it.id }.singleOrNull()

/** "Rua A, 10 - Centro", com Centro já escolhido, guarda "Rua A, 10": o bairro aparece ao lado em todas as telas. */
internal fun withoutNeighborhoodAtEnd(address: String, neighborhood: String?): String {
    val last = ADDRESS_SPLIT.findAll(address).lastOrNull() ?: return address
    val tail = BEFORE_NAME.replace(plainAnswer(address.substring(last.range.last + 1)), "")
    val street = address.substring(0, last.range.first).trim()
    return if (neighborhood != null && tail == plainAnswer(neighborhood) && street.length >= ADDRESS_MIN_LEN) street else address
}
