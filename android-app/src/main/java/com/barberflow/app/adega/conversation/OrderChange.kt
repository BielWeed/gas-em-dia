package com.barberflow.app.adega.conversation

import com.barberflow.app.adega.domain.GoodsKind
import com.barberflow.app.adega.domain.MenuOffer
import com.barberflow.app.adega.domain.goods
import com.barberflow.app.adega.domain.goodsWords

/*
 * O balão que muda o pedido no meio da conversa: "e uma água", "na verdade são dois". Vale na pergunta do vazio e antes de a
 * resposta anterior sair. Só entra o que foi entendido inteiro, e a tela seguinte mostra o que mudou.
 */

private val CORRECTING = setOf("alias", "errei", "corrigindo")
private val COUNTING = setOf("sao", "eram", "seriam")
private val ORDERING = setOf("quero", "queria", "manda", "mande", "me", "ve", "vou", "traz", "faz")
private val MORE = setOf("mais", "outro", "outra", "outros", "outras", "tambem")
private val SAME_ORDER_START = Regex("^\\s*(?:(?:na verdade|ali[aá]s|errei|corrigindo)[,:]?\\s+)?(?:(?:s[aã]o|eram|seriam|é|eh|e)\\s+)?", RegexOption.IGNORE_CASE)
private val CONTINUES = Regex("^\\s*(?:(?:e\\s+)?mais\\s|e\\s+(?:\\d|(?:uma?|dois|duas|tr[eê]s|o|a)\\s))", RegexOption.IGNORE_CASE)

/** Na pergunta do vazio essas palavras falam da troca ou do vasilhame, e não de quantos o cliente quer. */
private val ABOUT_CONTAINERS = setOf(
    "novo", "novos", "nova", "novas", "completo", "completos", "cheio", "cheios", "vazio", "vazios", "casco", "cascos", "vasilhame", "vasilhames",
    "comprar", "compro", "vende", "vender",
)
private val CONTAINER_NAMES = setOf(
    "botijao", "botijoes", "butijao", "butijoes", "bujao", "bujoes", "botija", "botijas", "galao", "galoes", "garrafao", "garrafoes",
)

/** Passos em que um pedido escrito por cima da tela vale. No menu principal quem cuida é o coordenador. */
private val STEPS_TAKING_MORE = setOf(OrderStep.CATEGORY, OrderStep.PRODUCT, OrderStep.QUANTITY, OrderStep.CART, OrderStep.RETURNABLE_BOTTLE)

/** Logo depois do vazio: só o que foi escrito antes de a pergunta da entrega sair. */
private val STEPS_AFTER_BOTTLE = setOf(OrderStep.ADDRESS_CHOICE, OrderStep.REPEAT_ADDRESS, OrderStep.NEIGHBORHOOD)

/** "Mais um gás": soma ao que já está no pedido, em vez de trocar o número. */
internal fun saysMore(text: String): Boolean = goodsWords(text).any { it in MORE }

/** "E um p45" soma; "é um p45" e "p45" corrigem. */
private fun adds(text: String): Boolean = saysMore(text) || CONTINUES.containsMatchIn(text)

private fun saysCorrection(text: String): Boolean = goodsWords(text).let { it.take(2) == listOf("na", "verdade") || it.firstOrNull() in CORRECTING }

/** "Na verdade são dois", "são 2 gás", "aliás, 3": o número certo. [kind] nulo = gás ou água. */
internal fun correctedNumber(text: String, kind: GoodsKind? = null): Int? {
    if ('?' in text) return null
    val words = goodsWords(text)
    val start = when {
        words.take(2) == listOf("na", "verdade") -> 2
        words.firstOrNull() in CORRECTING -> 1
        words.firstOrNull() in COUNTING -> 0
        else -> return null
    }
    val rest = words.drop(start).dropWhile { it in COUNTING || it == "e" || it == "eh" }.joinToString(" ")
    val kinds = if (kind != null) listOf(kind) else listOf(GoodsKind.GAS, GoodsKind.WATER)
    return kinds.firstNotNullOfOrNull { writtenQuantity(rest, it) }
}

/** Antes de ver a pergunta: "quero 2", "melhor dois", "dois". O algarismo sozinho pode ser a opção de outra tela, e não vale. */
private fun numberBeforeTheScreen(text: String, line: CartLine, current: Int): Int? {
    val words = goodsWords(text)
    val spoken = words.size == 1 && words[0].toIntOrNull() == null
    if (!spoken && words.firstOrNull() !in ORDERING && words.firstOrNull() != "melhor") return null
    val number = writtenQuantity(words.dropWhile { it == "melhor" }.joinToString(" "), line.kind)
    // "Um" sozinho, com 2 no pedido, pode ser quantos vazios ele tem.
    return number?.takeIf { !spoken || it > current }
}

/**
 * O pedido com o que [text] acrescenta ou corrige; `null` = o texto não muda o pedido. [unseen] = o cliente escreveu antes de a
 * tela chegar, então não está respondendo a ela.
 */
internal fun changeOrder(
    state: OrderConversationState,
    text: String,
    ctx: OrderTurnContext,
    unseen: Boolean,
    add: (OrderConversationState, Int) -> OrderDecision.Reply,
): OrderDecision.Reply? {
    val afterBottle = unseen && state.step in STEPS_AFTER_BOTTLE
    if (ctx.sellsAlcohol || (state.step !in STEPS_TAKING_MORE && !afterBottle)) return null
    if ('?' in text || asksPrice(text) || onlyTalksOfLeak(text)) return null
    val asked = if (state.step == OrderStep.RETURNABLE_BOTTLE) state.cart.firstOrNull { it.needsBottleAnswer } ?: return null else null
    val words = goodsWords(text)
    val aboutContainers = words.any { it in ABOUT_CONTAINERS || it.startsWith("troc") } || (!unseen && words.any { it in CONTAINER_NAMES })
    // "Vou trocar 2 botijões", "quero 1 novo": fala do vazio, e nunca diminui o pedido.
    if (asked != null && aboutContainers && !adds(text)) return null

    val only = state.cart.distinctBy { it.productId }.singleOrNull().takeIf { state.step != OrderStep.QUANTITY }
    val current = only?.let { state.cart.quantityOf(it) } ?: 0
    if (only != null && unseen && !state.askingEmptyCount) {
        numberBeforeTheScreen(text, only, current)?.let { return withQuantity(state, only, it, ctx, add) }
    }
    // Quem responde a pergunta do vazio não está mudando o pedido.
    if (asked != null && parseEmpties(text, asked.quantity, state.askingEmptyCount, asked.kind) != null) return null

    val items = (parseQuickOrder(SAME_ORDER_START.replace(text, ""), ctx) as? QuickOrder.Items)?.items
    if (state.step == OrderStep.QUANTITY) return items?.let { besideTheQuantity(state, it, text, ctx, add) }

    val number = only?.let { correctedNumber(text, it.kind) }
    if (only != null && number != null) {
        // "São dois", para "quantos vazios você tem?", pode ser a resposta.
        val clear = unseen || saysCorrection(text) || number > current
        return if (clear && (unseen || !state.askingEmptyCount || writtenKind(text) == only.kind)) withQuantity(state, only, number, ctx, add) else null
    }
    if (items == null || (afterBottle && items.any { it.quantity == null })) return null

    val (known, new) = items.partition { item -> state.cart.quantityOf(item.offer) > 0 }
    if (new.isEmpty() && known.size == 1) {
        val item = known.single()
        val said = item.quantity ?: return null
        val line = state.cart.first { it.productId == item.offer.product.id }
        val inCart = state.cart.quantityOf(item.offer)
        return when {
            saysMore(text) -> withQuantity(state, line, inCart + said, ctx, add)
            // Com a pergunta na tela, só um número maior deixa claro que não são os vazios.
            unseen || saysCorrection(text) || (said > inCart && words.any { it in ORDERING }) -> withQuantity(state, line, said, ctx, add)
            else -> null
        }
    }
    new.singleOrNull()?.takeIf { known.isEmpty() && !adds(text) }?.let { item ->
        state.cart.sameKindAs(item.offer)?.let { return replaced(state, it, item, ctx, add) }
    }
    // Com a pergunta na tela, "com água" pode ser outra conversa: só entra o que diz quantos.
    if (new.any { it.quantity == null && (!unseen || state.cart.sameKindAs(it.offer) != null) }) return null

    // "2 gás e uma água" depois de "um gás": o número novo vale, e a água entra.
    var base = state
    var last: OrderDecision.Reply? = null
    for (item in known) {
        val said = item.quantity ?: continue
        if (said == base.cart.quantityOf(item.offer)) continue
        if (!unseen || saysMore(text)) return null
        val changed = withQuantity(base, base.cart.first { it.productId == item.offer.product.id }, said, ctx, add) ?: return null
        if (changed.next.cart.quantityOf(item.offer) != said) return changed
        base = changed.next
        last = changed
    }
    if (new.isEmpty()) return last?.telling(known)
    return addItems(base, new, fromStart = false, ctx, add).keepingFlowOf(state).telling(new)
}

/** Com "quantos?" aberto para um item, o outro entra e a pergunta volta. */
private fun besideTheQuantity(
    state: OrderConversationState,
    items: List<WantedItem>,
    text: String,
    ctx: OrderTurnContext,
    add: (OrderConversationState, Int) -> OrderDecision.Reply,
): OrderDecision.Reply? {
    val productId = state.selectedProductId ?: return null
    val variantId = state.selectedVariantId ?: return null
    val asked = ctx.catalog.offer(productId, variantId, state.selectedTemperature ?: return null) ?: return null
    if (items.any { it.offer.product.id == productId }) return items.singleOrNull()?.quantity?.let { add(state, it) }
    if (items.any { state.cart.quantityOf(it.offer) > 0 }) return null
    val clean = state.copy(selectedProductId = null, selectedVariantId = null, selectedTemperature = null)
    val other = items.singleOrNull()
    if (other != null && other.offer.goods.kind == asked.goods.kind && asked.goods.kind != GoodsKind.OTHER && !adds(text)) {
        // "Gás", "quero um p45": era outro tamanho, não mais um.
        val opened = openQuantityForOffer(clean, ctx, other.offer)
        val quantity = other.quantity
        return if (quantity == null || opened.next.step != OrderStep.QUANTITY) opened else add(opened.next, quantity)
    }
    val added = addItems(clean, items, fromStart = false, ctx, add)
    if (items.any { added.next.cart.quantityOf(it.offer) == 0 }) return added
    return openQuantityForOffer(clean.copy(cart = added.next.cart), ctx, asked).telling(items)
}

/** "Um gás" e logo "p45": era outro tamanho. Troca o item, e o carrinho aparece antes da entrega para ele conferir. */
private fun replaced(
    state: OrderConversationState,
    line: CartLine,
    item: WantedItem,
    ctx: OrderTurnContext,
    add: (OrderConversationState, Int) -> OrderDecision.Reply,
): OrderDecision.Reply {
    val without = state.copy(cart = state.cart.filterNot { it.productId == line.productId }, afterBottle = AfterBottle.CART)
    val opened = openQuantityForOffer(without, ctx, item.offer)
    if (opened.next.step != OrderStep.QUANTITY) return opened
    return add(opened.next, item.quantity ?: state.cart.quantityOf(line)).tellingUnlessAsked(item)
}

private fun withQuantity(
    state: OrderConversationState,
    line: CartLine,
    quantity: Int,
    ctx: OrderTurnContext,
    add: (OrderConversationState, Int) -> OrderDecision.Reply,
): OrderDecision.Reply? {
    if (quantity < 1 || quantity == state.cart.quantityOf(line)) return null
    val offer = ctx.catalog.offer(line.productId, line.variantId, line.temperature) ?: return null
    val opened = openQuantityForOffer(state.copy(cart = state.cart.filterNot { it.sameItemAs(line) }), ctx, offer)
    if (opened.next.step != OrderStep.QUANTITY) return opened
    return add(opened.next, quantity).keepingFlowOf(state).tellingUnlessAsked(WantedItem(offer, quantity, swap = false))
}

/** A pergunta pode ser a de outro item: aí a tela não mostraria a mudança. */
private fun OrderDecision.Reply.tellingUnlessAsked(item: WantedItem): OrderDecision.Reply {
    val asks = (reply as? OrderReply.AskBottleReturn)?.line
    return if (asks != null && asks.productId != item.offer.product.id) telling(listOf(item)) else this
}

/** Depois do vazio a conversa segue para onde já ia: direto à entrega, ao carrinho ou ao pagamento. */
private fun OrderDecision.Reply.keepingFlowOf(state: OrderConversationState): OrderDecision.Reply =
    if (state.step == OrderStep.RETURNABLE_BOTTLE && next.step == OrderStep.RETURNABLE_BOTTLE) {
        copy(next = next.copy(afterBottle = state.afterBottle, returnToPaymentAfterBottle = state.returnToPaymentAfterBottle))
    } else {
        this
    }

/** A pergunta que fica fala de outro item: diz o que acabou de entrar. */
private fun OrderDecision.Reply.telling(items: List<WantedItem>): OrderDecision.Reply {
    val entered = items.mapNotNull { item ->
        val count = next.cart.quantityOf(item.offer)
        if (count > 0) "${quantityPrefix(count)}${item.offer.product.name}" else null
    }
    return when (val question = reply) {
        is OrderReply.AskBottleReturn -> copy(reply = question.copy(entered = entered))
        is OrderReply.AskQuantity -> copy(reply = question.copy(entered = entered))
        else -> this
    }
}

/** Quantos há do item, somando os que saem na troca e os que levam o vasilhame. */
internal fun List<CartLine>.quantityOf(line: CartLine): Int = filter { it.sameItemAs(line) }.sumOf { it.quantity }

private fun List<CartLine>.quantityOf(offer: MenuOffer): Int = filter { it.productId == offer.product.id }.sumOf { it.quantity }

/** O único outro item do mesmo tipo (gás com gás, água com água) no pedido. */
private fun List<CartLine>.sameKindAs(offer: MenuOffer): CartLine? =
    filter { it.kind == offer.goods.kind && it.kind != GoodsKind.OTHER && it.productId != offer.product.id }.distinctBy { it.productId }.singleOrNull()

/**
 * O pedido de quem ainda não disse o nome, com o balão [text] somado ou corrigindo o que já estava guardado em [first].
 * `null` = nada a mudar.
 */
internal fun mergedRequest(first: String, text: String, maxLength: Int, ctx: OrderTurnContext): String? {
    val before = (parseQuickOrder(first, ctx) as? QuickOrder.Items)?.items
    val only = before?.singleOrNull()
    val number = only?.let { correctedNumber(text, it.offer.goods.kind) }
    if (only != null && number != null) return requestFor(only.offer, number, ctx)
    val said = SAME_ORDER_START.replace(text, "")
    val now = (parseQuickOrder(said, ctx) as? QuickOrder.Items)?.items ?: return if (before == null) text else null
    if (before == null) return if (CONTINUES.containsMatchIn(text)) null else text
    // Disse tudo de novo, com o número certo.
    if (now.size > 1 && !saysMore(text) && before.all { old -> now.any { it.offer.product.id == old.offer.product.id && it.quantity != null } }) return said
    val again = now.singleOrNull()
    if (only != null && again != null) {
        val same = only.offer.product.id == again.offer.product.id
        val otherSize = !same && only.offer.goods.kind == again.offer.goods.kind && only.offer.goods.kind != GoodsKind.OTHER && !adds(text)
        if (same) {
            val quantity = again.quantity ?: return null
            return requestFor(only.offer, if (saysMore(text)) (only.quantity ?: 1) + quantity else quantity, ctx)
        }
        if (otherSize) return (again.quantity ?: only.quantity)?.let { requestFor(again.offer, it, ctx) } ?: said
    }
    val joined = "$first, $text"
    return joined.takeIf { it.length <= maxLength && parseQuickOrder(it, ctx) != null }
}

/** "E uma água" sem que o robô tenha entendido o que veio antes: guardado sozinho, viraria o pedido inteiro. */
internal fun continuesSomething(text: String): Boolean = CONTINUES.containsMatchIn(text)

private fun requestFor(offer: MenuOffer, quantity: Int, ctx: OrderTurnContext): String? {
    val request = "$quantity ${offer.product.name}"
    val read = (parseQuickOrder(request, ctx) as? QuickOrder.Items)?.items?.singleOrNull()
    return request.takeIf { read != null && read.offer.product.id == offer.product.id && read.quantity == quantity }
}
