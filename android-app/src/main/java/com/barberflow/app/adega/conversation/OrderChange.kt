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
private val MORE = setOf("mais", "outro", "outra", "outros", "outras")

/** Passos em que um pedido escrito por cima da tela que ainda não saiu vale. No menu principal quem cuida é o coordenador. */
private val STEPS_TAKING_MORE = setOf(OrderStep.CATEGORY, OrderStep.PRODUCT, OrderStep.QUANTITY, OrderStep.CART, OrderStep.RETURNABLE_BOTTLE)

/** "Mais um gás": soma ao que já está no pedido, em vez de trocar o número. */
internal fun saysMore(text: String): Boolean = goodsWords(text).any { it in MORE }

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
    if (ctx.sellsAlcohol || state.step !in STEPS_TAKING_MORE) return null
    if ('?' in text || asksPrice(text) || onlyTalksOfLeak(text)) return null
    if (state.step == OrderStep.RETURNABLE_BOTTLE) {
        // Quem responde a pergunta do vazio não está mudando o pedido.
        val asked = state.cart.firstOrNull { it.needsBottleAnswer } ?: return null
        if (parseEmpties(text, asked.quantity, state.askingEmptyCount, asked.kind) != null) return null
    }
    val items = (parseQuickOrder(text, ctx) as? QuickOrder.Items)?.items
    if (state.step == OrderStep.QUANTITY) return items?.let { besideTheQuantity(state, it, ctx, add) }

    val only = state.cart.distinctBy { it.productId }.singleOrNull()
    val number = only?.let { correctedNumber(text, it.kind) }
    if (only != null && number != null) {
        // "São dois", para "quantos vazios você tem?", pode ser a resposta.
        val clear = unseen || !state.askingEmptyCount || writtenKind(text) == only.kind
        return if (clear) withQuantity(state, only, number, ctx, add) else null
    }
    if (items == null) return null

    val (known, new) = items.partition { item -> state.cart.quantityOf(item.offer) > 0 }
    if (new.isEmpty()) {
        val item = known.singleOrNull() ?: return null
        val said = item.quantity ?: return null
        val line = state.cart.first { it.productId == item.offer.product.id }
        return when {
            saysMore(text) -> withQuantity(state, line, state.cart.quantityOf(item.offer) + said, ctx, add)
            unseen || goodsWords(text).any { it in ORDERING } -> withQuantity(state, line, said, ctx, add)
            else -> null
        }
    }
    // Com a pergunta na tela, "com água" pode ser outra conversa: só entra o que diz quantos.
    if (!unseen && new.any { it.quantity == null }) return null
    if (known.any { it.quantity != null && it.quantity != state.cart.quantityOf(it.offer) }) return null
    return addItems(state, new, fromStart = false, ctx, add).keepingFlowOf(state).telling(new)
}

/** Com "quantos?" aberto para um item, o outro entra e a pergunta volta. */
private fun besideTheQuantity(
    state: OrderConversationState,
    items: List<WantedItem>,
    ctx: OrderTurnContext,
    add: (OrderConversationState, Int) -> OrderDecision.Reply,
): OrderDecision.Reply? {
    val productId = state.selectedProductId ?: return null
    val variantId = state.selectedVariantId ?: return null
    val asked = ctx.catalog.offer(productId, variantId, state.selectedTemperature ?: return null) ?: return null
    if (items.any { it.offer.product.id == productId }) return items.singleOrNull()?.quantity?.let { add(state, it) }
    if (items.any { state.cart.quantityOf(it.offer) > 0 }) return null
    val clean = state.copy(selectedProductId = null, selectedVariantId = null, selectedTemperature = null)
    val added = addItems(clean, items, fromStart = false, ctx, add)
    if (items.any { added.next.cart.quantityOf(it.offer) == 0 }) return added
    return openQuantityForOffer(clean.copy(cart = added.next.cart), ctx, asked).telling(items)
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
    return add(opened.next, quantity).keepingFlowOf(state)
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

/** O pedido de quem ainda não disse o nome, somando o balão [text] ao que já estava guardado em [first]. `null` = nada a mudar. */
internal fun mergedRequest(first: String, text: String, maxLength: Int, ctx: OrderTurnContext): String? {
    val before = (parseQuickOrder(first, ctx) as? QuickOrder.Items)?.items
    val only = before?.singleOrNull()
    val number = only?.let { correctedNumber(text, it.offer.goods.kind) }
    if (only != null && number != null) return requestFor(only.offer, number, ctx)
    val now = (parseQuickOrder(text, ctx) as? QuickOrder.Items)?.items ?: return if (before == null) text else null
    if (before == null) return text
    val joined = "$first, $text"
    if (joined.length <= maxLength && parseQuickOrder(joined, ctx) != null) return joined
    val again = now.singleOrNull()
    if (only == null || again == null || only.offer.product.id != again.offer.product.id) return null
    val said = again.quantity ?: return null
    return requestFor(only.offer, if (saysMore(text)) (only.quantity ?: 1) + said else said, ctx)
}

private fun requestFor(offer: MenuOffer, quantity: Int, ctx: OrderTurnContext): String? {
    val request = "$quantity ${offer.product.name}"
    val read = (parseQuickOrder(request, ctx) as? QuickOrder.Items)?.items?.singleOrNull()
    return request.takeIf { read != null && read.offer.product.id == offer.product.id && read.quantity == quantity }
}
