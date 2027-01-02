package com.barberflow.app.adega.conversation

import com.barberflow.app.adega.domain.GoodsKind
import com.barberflow.app.adega.domain.KITCHEN_GAS_KG
import com.barberflow.app.adega.domain.MenuOffer
import com.barberflow.app.adega.domain.Product
import com.barberflow.app.adega.domain.goodsOf
import com.barberflow.app.adega.domain.goodsWords

/*
 * "Bom dia, me vê um gás", "2 p13 e 3 águas": o pedido escrito de uma vez. Aqui só entra o que foi entendido INTEIRO: uma
 * palavra desconhecida devolve `null`, e a busca por nome (que mostra lista) continua como antes. Nada é confirmado: o cliente
 * ainda responde sobre o vazio e confere o resumo.
 */

/** [quantity] nulo = não disse quantos. [swap] = já disse que é na troca. */
/** [guessed] = ele disse só "gás" ou "água", e a loja supôs qual. */
internal data class WantedItem(val offer: MenuOffer, val quantity: Int?, val swap: Boolean, val guessed: Boolean = false)

internal sealed interface QuickOrder {
    /** [soldOut] = o que ele pediu no mesmo balão e acabou: o resto entra, e a falta é dita. */
    data class Items(val items: List<WantedItem>, val soldOut: List<String> = emptyList()) : QuickOrder {
        /** O único item do balão. Com outro em falta são dois: "um gás e mais uma água" não é "mais um gás". */
        val only: WantedItem? get() = items.singleOrNull()?.takeIf { soldOut.isEmpty() }
        val several: Boolean get() = items.size + soldOut.size > 1
    }

    /** Pediu o que a loja tem no cardápio, mas acabou tudo o que ele pediu. */
    data class SoldOut(val names: List<String>) : QuickOrder
}

/** Os nomes do que acabou, com ou sem outro item que a loja tem. */
internal val QuickOrder?.soldOutNames: List<String>
    get() = when (this) {
        is QuickOrder.Items -> soldOut
        is QuickOrder.SoldOut -> names
        null -> emptyList()
    }

private val SPLIT = Regex("[,;+\\n.!]+|\\s+(?:e|mais)\\s+", RegexOption.IGNORE_CASE)
/** "Mais um gás", "e mais 2 águas". */
internal val LEADING_MORE = Regex("^\\s*(?:e\\s+)?mais\\s+(?=\\S)", RegexOption.IGNORE_CASE)
private val POLITE = setOf(
    "me", "ve", "veja", "ver", "ve", "manda", "mandar", "mande", "mandem", "traz", "traga", "trazer", "tras", "quero", "queria", "querendo", "gostaria",
    "preciso", "precisando", "precisava", "tem", "teria", "vende", "vendem", "voces", "voce", "vcs", "vc", "eu", "de", "do", "da", "dos", "das", "o", "a", "os",
    "as", "por", "favor", "pfv", "pfvr", "pf", "pra", "para", "mim", "aqui", "ca", "casa", "em", "minha", "meu", "ai", "agora", "hoje", "la", "to", "tou", "estou",
    "ta", "pedir", "pedido", "fazer", "comprar", "entrega", "entregar", "entregam", "entregue", "x", "unidade", "unidades", "cheio", "cheios", "cheia",
    "bom", "boa", "dia", "tarde", "noite", "oi", "ola", "opa", "moco", "moca", "amigo", "amiga", "chefe", "cozinha", "acabou", "acabo", "faltou", "urgente",
    "rapido", "logo", "ja", "como", "jeito", "possivel", "e", "sim", "com", "completo", "casco", "vasilhame", "novo", "nova", "gostava", "um pouco", "la", "vou", "querer", "pedindo", "consegue",
    "conseguem", "pode", "podem", "poderia", "senhor", "senhora", "gentileza", "tambem", "se", "que", "mandando", "isso", "obrigado", "obrigada", "obg", "valeu",
)
private val ASKS_PRICE = setOf("quanto", "qual", "preco", "precos", "valor", "valores", "custa", "custando", "sai", "saindo", "fica", "ficando", "esta", "cobra", "cobram", "e", "quanta")
private val PRICE_MARK = setOf("quanto", "preco", "precos", "valor", "valores", "custa")
private val SWAP_WORDS = setOf("troca", "trocar")
private val SWAP_FILLERS = setOf("na", "no", "so")
private val AMOUNTS = mapOf(
    "um" to 1, "uma" to 1, "dois" to 2, "duas" to 2, "tres" to 3, "quatro" to 4, "cinco" to 5, "seis" to 6, "sete" to 7, "oito" to 8,
    "nove" to 9, "dez" to 10,
)
/** "-2" e "1,5" não são quantidade. */
private val NOT_WHOLE = Regex("(?<![\\p{L}\\d])[-−–]\\s?\\d|\\d[.,]\\d")
private val KG_WORDS = setOf("kg", "kgs", "kilo", "kilos", "quilo", "quilos")
private val LITER_WORDS = setOf("l", "lt", "lts", "litro", "litros")
private val GAS = setOf("gas", "gaz", "gass", "glp", "botijao", "botijoes", "butijao", "butijoes", "bujao", "bujoes", "botija", "botijas", "bojao", "butija")
private val WATER = setOf("agua", "aguas", "mineral", "galao", "galoes", "garrafao", "garrafoes")

/** "Quanto tá o gás?", "preço da água": pergunta de preço, que mostra os dois valores e não põe nada no pedido. */
internal fun asksPrice(text: String): Boolean = goodsWords(text).any { it in PRICE_MARK }

private val HOURS = setOf("h", "hs", "hr", "hrs", "hora", "horas")
private val DAY_PARTS = setOf("tarde", "noite", "manha", "madrugada")
private val BEFORE_TIME = setOf("as", "pelas", "dia", "casa", "numero")

/** "Às 3 da tarde", "pra dia 2", "na casa 3", "15h": o número não é quantidade nem tamanho. "Bom dia 2 gás" e "as 2 águas" são. */
private fun withoutTimeAndHouse(words: List<String>): List<String> {
    fun isNumber(at: Int) = words.getOrNull(at)?.let { AMOUNTS[it] ?: it.toIntOrNull() } != null

    /** Onde acaba a hora ou o endereço que começa no número em [at]; o próprio [at] = é um número comum. */
    fun endOf(at: Int, introduced: Boolean): Int {
        // "15:30".
        var end = if (introduced && isNumber(at + 1)) at + 2 else at + 1
        val hours = words.getOrNull(end) in HOURS
        if (hours) end += if (isNumber(end + 1) && words[end + 1].length == 2) 2 else 1
        val partOfDay = words.getOrNull(end) in setOf("da", "de") && words.getOrNull(end + 1) in DAY_PARTS
        val next = words.getOrNull(end)
        return when {
            partOfDay -> end + 2
            hours -> end
            introduced && (next == null || (next in POLITE && next != "x")) -> end
            else -> at
        }
    }
    val kept = mutableListOf<String>()
    var i = 0
    while (i < words.size) {
        val introduced = words[i] in BEFORE_TIME && isNumber(i + 1)
        val number = if (introduced) i + 1 else i
        val end = if (isNumber(number)) endOf(number, introduced) else number
        if (end > number) {
            i = end
        } else {
            kept += words[i]
            i++
        }
    }
    return kept
}

private class Part(val kind: GoodsKind?, val size: Int?, val quantity: Int?, val swap: Boolean, val nameWords: List<String>)

internal fun parseQuickOrder(text: String, ctx: OrderTurnContext): QuickOrder? {
    if (parseMenuNumber(text) != null || text.length > 160) return null
    val price = asksPrice(text)
    val parts = SPLIT.split(LEADING_MORE.replace(text, "")).mapNotNull { piece ->
        // "Uma água e mais um gás".
        val words = withoutTimeAndHouse(goodsWords(LEADING_MORE.replace(piece, "")))
        if (words.isEmpty()) return@mapNotNull null
        val said = words.filterNot { it in POLITE || (price && it in ASKS_PRICE) }
        if (said.isEmpty()) return@mapNotNull null
        partOf(said) ?: return null
    }
    if (parts.isEmpty()) return null

    val items = mutableListOf<WantedItem>()
    val gone = linkedSetOf<String>()
    var afterGone = false

    /** O resto não se entende: do que acabou ele ainda precisa saber. */
    fun unclear(): QuickOrder? = if (gone.isEmpty()) null else QuickOrder.SoldOut(gone.toList())
    for (part in parts) {
        // "Acabou o gás, manda um": só o número, que completa o item de antes.
        if (part.kind == null && part.size == null && part.nameWords.isEmpty()) {
            if (afterGone) continue
            val last = items.lastOrNull()
            if (last == null || last.quantity != null && part.quantity != null) return unclear()
            items[items.lastIndex] = last.copy(quantity = last.quantity ?: part.quantity, swap = last.swap || part.swap)
            continue
        }
        val wanted = resolve(part, ctx) ?: return unclear()
        afterGone = wanted is Wanted.Gone
        val offer = when (wanted) {
            is Wanted.Offer -> wanted.offer
            is Wanted.Gone -> {
                gone += wanted.name
                continue
            }
        }
        val quantity = part.quantity
        val same = items.indexOfFirst { it.offer.product.id == offer.product.id }
        if (same >= 0) {
            val before = items[same]
            if (before.quantity != null && quantity != null) return unclear()
            items[same] = before.copy(quantity = before.quantity ?: quantity, swap = before.swap || part.swap)
        } else {
            items += WantedItem(offer, quantity, part.swap, guessed = part.size == null && part.nameWords.isEmpty())
        }
    }
    if (items.isEmpty()) return unclear()
    // "Gás e água": um de cada, à vista no carrinho. Um item só, sem número, ainda pergunta quantos.
    val unsaid = items.count { it.quantity == null }
    val counted = if (unsaid > 1 || (unsaid == 1 && items.size + gone.size > 1)) items.map { it.copy(quantity = it.quantity ?: 1) } else items
    return QuickOrder.Items(counted, gone.toList())
}

/** Lê um pedaço já sem as gentilezas; `null` = tem palavra que não se entende. */
private fun partOf(said: List<String>): Part? {
    val swap = said.any { it in SWAP_WORDS }
    val words = if (swap) said.filterNot { it in SWAP_WORDS || it in SWAP_FILLERS } else said
    var kind: GoodsKind? = null
    var size: Int? = null
    var quantity: Int? = null
    var afterKind: Int? = null
    val unknown = mutableListOf<String>()
    var i = 0
    while (i < words.size) {
        val word = words[i]
        val next = words.getOrNull(i + 1)
        val number = AMOUNTS[word] ?: word.toIntOrNull()
        when {
            word == "p" && next?.toIntOrNull() != null -> {
                if (size != null || kind == GoodsKind.WATER) return null
                kind = GoodsKind.GAS
                size = next.toInt()
                i++
            }
            number != null && word[0].isDigit() && next in KG_WORDS -> {
                if (size != null || kind == GoodsKind.WATER) return null
                kind = GoodsKind.GAS
                size = number
                i++
            }
            number != null && word[0].isDigit() && next in LITER_WORDS -> {
                if (size != null || kind == GoodsKind.GAS) return null
                kind = GoodsKind.WATER
                size = number
                i++
            }
            number != null -> when {
                kind != null && afterKind == null && word[0].isDigit() -> afterKind = number
                quantity == null -> quantity = number
                else -> return null
            }
            word in GAS -> {
                if (kind == GoodsKind.WATER) return null
                kind = GoodsKind.GAS
            }
            word in WATER -> {
                if (kind == GoodsKind.GAS) return null
                kind = GoodsKind.WATER
            }
            else -> unknown += word
        }
        i++
    }
    if (unknown.isNotEmpty() && kind != null) return null
    if (quantity == 0 || afterKind == 0) return null
    if (afterKind != null) {
        // "Gás 13", "água 20" é o tamanho; "gás 2" é a quantidade. Quem decide é o que a loja vende: veja [resolve].
        if (size == null) return Part(kind, afterKind, quantity, swap, emptyList()).takeIf { afterKind in COMMON_SIZES }
            ?: if (quantity == null) Part(kind, null, afterKind, swap, emptyList()) else null
        if (quantity != null) return null
        quantity = afterKind
    }
    // "13 gás" e "20 águas" tanto podem ser o tamanho quanto a quantidade: pergunta quantos.
    if (size == null && ((kind == GoodsKind.GAS && quantity == KITCHEN_GAS_KG) || (kind == GoodsKind.WATER && quantity == 20))) {
        return Part(kind, quantity, null, swap, emptyList())
    }
    return Part(kind, size, quantity, swap, unknown)
}

private val COMMON_SIZES = setOf(5, 8, 10, 13, 20, 45)

private sealed interface Wanted {
    data class Offer(val offer: MenuOffer) : Wanted
    data class Gone(val name: String) : Wanted
}

private fun resolve(part: Part, ctx: OrderTurnContext): Wanted? {
    val selling = ctx.catalog.products.filter { it.active && ctx.catalog.category(it.categoryId)?.active == true }
    val wanted: List<Product> = if (part.nameWords.isNotEmpty()) {
        selling.filter { goodsWords(it.name) == part.nameWords }
    } else {
        val ofKind = selling.filter { goodsOf(it.name).kind == part.kind }
        val size = part.size
        when {
            size != null -> ofKind.filter { goodsOf(it.name).size == size }
            // "Gás", sem dizer qual, é o de cozinha.
            part.kind == GoodsKind.GAS -> ofKind.filter { goodsOf(it.name).size == KITCHEN_GAS_KG }.ifEmpty { ofKind }
            else -> ofKind
        }
    }
    val sellable = ctx.catalog.offers(includeAlcohol = true).filter { offer -> wanted.any { it.id == offer.product.id } }
    if (sellable.isEmpty()) return wanted.singleOrNull()?.let { Wanted.Gone(it.name) }
    return sellable.singleOrNull()?.takeIf { wanted.size == 1 }?.let { Wanted.Offer(it) }
}

/** Só a quantidade, escrita: "dois", "quero 2", "2 botijões". Fala de outro tamanho ou produto = `null`. */
internal fun writtenQuantity(text: String, kind: GoodsKind): Int? {
    if ('?' in text || NOT_WHOLE.containsMatchIn(text)) return null
    val words = withoutTimeAndHouse(goodsWords(text))
    // "O de 13" é o tamanho do botijão, não treze botijões.
    if (words.indices.any { i -> words[i] == "de" && words.getOrNull(i + 1)?.toIntOrNull() in COMMON_SIZES }) return null
    val said = words.filterNot { it in POLITE || it == "so" || it == "apenas" }
    val part = (if (said.isEmpty()) null else partOf(said)) ?: return null
    if (part.nameWords.isNotEmpty() || part.size != null || (part.kind != null && part.kind != kind)) return null
    return part.quantity
}

/** O tipo que o texto cita ("2 gás", "são 3 galões"); `null` = nenhum. */
internal fun writtenKind(text: String): GoodsKind? {
    val words = goodsWords(text)
    return when {
        words.any { it in GAS || it == "p" } -> GoodsKind.GAS
        words.any { it in WATER } -> GoodsKind.WATER
        else -> null
    }
}

/**
 * Atende o pedido escrito. [add] trata cada quantidade como se o cliente a tivesse mandado na pergunta "quantos?", então limite e
 * estoque valem igual. `null` = não é um pedido que se entenda por inteiro.
 */
internal fun quickOrder(
    state: OrderConversationState,
    text: String,
    ctx: OrderTurnContext,
    add: (OrderConversationState, Int) -> OrderDecision.Reply,
): OrderDecision.Reply? {
    if (ctx.sellsAlcohol) return null
    val parsed = parseQuickOrder(text, ctx) ?: return null
    val weight = state.softErrorCount + 1
    if (weight > MAX_SEARCH_WEIGHT) return loopBreaker(state, ctx)
    val fromStart = state.step == OrderStep.MAIN_MENU
    if (fromStart) newOrderBlocked(state, ctx)?.let { return it }
    val base = if (fromStart) state.forNewOrder() else state
    val entered = (parsed as? QuickOrder.Items)?.let { order ->
        quickItems(base.guessing(order.items), order, asksPrice(text), saysMore(text), fromStart, ctx, add)
    }
    val shown = entered?.alsoSoldOut(parsed.soldOutNames) ?: soldOutList(base, parsed.soldOutNames, ctx) ?: return null
    if (shown.next.step == OrderStep.HANDOFF) return shown
    val counted = shown.copy(next = shown.next.copy(softErrorCount = maxOf(weight, shown.next.softErrorCount))).asRebuiltMenu()
    return if (fromStart) withOpenOrderNotice(counted, ctx) else counted
}

/** Nada do que ele pediu a loja tem agora: diz o que acabou e mostra o que ainda tem. */
private fun soldOutList(base: OrderConversationState, names: List<String>, ctx: OrderTurnContext): OrderDecision.Reply? {
    if (names.isEmpty()) return null
    val list = openCategories(base, ctx, page = 0)
    val reply = list.reply as? OrderReply.ChooseProduct ?: return null
    val only = names.singleOrNull() ?: return list.alsoSoldOut(names)
    return list.copy(next = list.next.copy(soldOutUnseen = only), reply = reply.copy(outOfStockItem = only))
}

/** A resposta diz também que [names] acabou, e a falta fica guardada até o cliente ver. */
internal fun OrderDecision.Reply.alsoSoldOut(names: List<String>): OrderDecision.Reply {
    if (names.isEmpty()) return this
    val told = next.soldOutUnseen?.split(", ").orEmpty()
    return copy(next = next.copy(soldOutUnseen = (told + names).distinct().joinToString(", "))).tellingSoldOut()
}

internal fun OrderDecision.Reply.tellingSoldOut(): OrderDecision.Reply {
    // Se voltou ao estoque e entrou no pedido, não acabou.
    val gone = next.soldOutUnseen?.split(", ")?.filter { name -> next.cart.none { it.productName == name } }?.joinToString(", ")
    val screen = (reply as? OrderReply.WithSoldOut)?.inner ?: reply
    return if (gone.isNullOrEmpty() || screen == null) this else copy(reply = OrderReply.WithSoldOut(gone, screen))
}

private fun quickItems(
    base: OrderConversationState,
    order: QuickOrder.Items,
    price: Boolean,
    more: Boolean,
    fromStart: Boolean,
    ctx: OrderTurnContext,
    add: (OrderConversationState, Int) -> OrderDecision.Reply,
): OrderDecision.Reply? {
    val items = order.items
    val inCart = items.filter { item -> base.cart.any { it.productId == item.offer.product.id } }
    val only = order.only
    // Sem quantidade, pergunta de preço, ou item que já está no pedido (mensagem reenviada não soma de novo): só pergunta quantos.
    // "Mais um gás" já diz quantos somar.
    val addsMore = more && only?.quantity != null && !price
    if (only != null && !addsMore && (only.quantity == null || price || inCart.isNotEmpty())) {
        if (inCart.isNotEmpty() && !price) return askTotal(base, only.offer, ctx)
        val asked = openQuantityForOffer(base, ctx, only.offer, fromText = true)
        val question = asked.reply
        return when {
            question !is OrderReply.AskQuantity -> asked
            price -> asked.copy(reply = question.copy(askedPrice = true))
            else -> asked.greetingIf(fromStart, ctx)
        }
    }
    if (price || (inCart.isNotEmpty() && !addsMore)) return null
    if (addsMore && inCart.isNotEmpty()) {
        val before = base.cart.filter { it.productId == only?.offer?.product?.id }.sumOf { it.quantity }
        return applied(base, items.map { it.copy(quantity = before + (it.quantity ?: 1)) }, ctx, add)
    }
    return addItems(base, items, fromStart, ctx, add, several = order.several)
}

/** O item já está no pedido: o número que vier é o total, como em "Mudar quantidade", e não soma. */
internal fun askTotal(base: OrderConversationState, offer: MenuOffer, ctx: OrderTurnContext): OrderDecision.Reply? {
    val line = base.cart.firstOrNull { it.productId == offer.product.id && it.variantId == offer.variant.id && it.temperature == offer.temperature }
        ?: return null
    // "Mudar quantidade" vale para o último item: o que ele citou passa a ser o último.
    val (same, others) = base.cart.partition { it.sameItemAs(line) }
    val cart = others + same
    return OrderDecision.Reply(
        next = base.copy(
            step = OrderStep.QUANTITY,
            cart = cart,
            selectedProductId = null,
            selectedVariantId = null,
            selectedTemperature = null,
            reviewedTotalCents = null,
            menu = emptyList(),
            page = 0,
            invalidCount = 0,
            mediaCount = 0,
            softErrorCount = 0,
        ),
        reply = OrderReply.AskQuantity(
            line.label,
            remainingStock = remainingStockForVariant(cart, line.variantId, offer.variant.stockCount, excludeLastLine = true),
            alreadyInOrder = cart.quantityOf(line),
        ),
    )
}

/** Põe [items] no pedido, um a um, e segue para a pergunta do vazio ou o carrinho. */
internal fun addItems(
    base: OrderConversationState,
    items: List<WantedItem>,
    fromStart: Boolean,
    ctx: OrderTurnContext,
    add: (OrderConversationState, Int) -> OrderDecision.Reply,
    several: Boolean = items.size > 1,
): OrderDecision.Reply {
    var state = base
    val refused = mutableListOf<Pair<WantedItem, OrderDecision.Reply>>()
    for (item in items) {
        val asked = openQuantityForOffer(state, ctx, item.offer, fromText = true)
        if (asked.next.step != OrderStep.QUANTITY) return asked
        val added = add(asked.next, item.quantity ?: 1)
        if (added.next.cart.none { it.productId == item.offer.product.id }) {
            refused += item to added
        } else {
            state = base.copy(cart = added.next.cart)
        }
    }
    // Acima do limite ou do estoque: a resposta já diz isso e espera outro número. O resto do pedido fica guardado.
    refused.lastOrNull()?.let { (item, _) ->
        val asked = openQuantityForOffer(state, ctx, item.offer, fromText = true)
        val reply = if (asked.next.step == OrderStep.QUANTITY) add(asked.next, item.quantity ?: 1) else asked
        // Ele pediu mais de um: a pergunta diz de qual fala, e o que já entrou.
        val clear = if (several) reply.about(item).keeping(state.cart.told()) else reply
        return clear.refusing(refused.dropLast(1))
    }
    val cart = state.cart.flatMap { line ->
        val swap = items.any { it.swap && it.offer.product.id == line.productId }
        if (swap && line.needsBottleAnswer) listOf(line).withEmpties(0, line.quantity) else listOf(line)
    }
    // Pedido escrito inteiro com nada no pedido: depois do vazio segue direto para a entrega, tenha ele dito "oi" antes ou não.
    val express = fromStart || base.cart.isEmpty()
    val ready = state.copy(cart = cart, afterBottle = AfterBottle.EXPRESS, reviewedTotalCents = null)
    if (!ready.needsBottleAnswer) return openCart(ready, cart, ctx, feedback = "")
    return OrderCheckout.askBottleReturn(ready.copy(afterBottle = if (express) AfterBottle.EXPRESS else AfterBottle.CART), ctx)
        .greetingIf(fromStart, ctx)
}

private fun OrderDecision.Reply.greetingIf(fromStart: Boolean, ctx: OrderTurnContext): OrderDecision.Reply {
    val question = reply
    val greets = fromStart && (question is OrderReply.AskBottleReturn || question is OrderReply.AskQuantity)
    return if (greets && question != null) copy(reply = OrderReply.WithGreeting(ctx.customer.name, first = false, inner = question)) else this
}
