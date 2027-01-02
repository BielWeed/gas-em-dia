package com.barberflow.app.adega.conversation

import com.barberflow.app.adega.domain.GoodsKind
import com.barberflow.app.adega.domain.MenuOffer
import com.barberflow.app.adega.domain.goods
import com.barberflow.app.adega.domain.goodsOf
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
/** "Outro gás", "e outra água". */
private val ANOTHER = Regex("^\\s*(?:e\\s+)?(?:(?:quero|manda|me v[eê])\\s+)?outr[oa]\\s+(?=\\S)", RegexOption.IGNORE_CASE)
private val MORE_IN_THE_MIDDLE = Regex("\\smais\\s", RegexOption.IGNORE_CASE)
private val CONTINUES = Regex("^\\s*(?:(?:e\\s+)?mais\\s|e\\s+(?:\\d|(?:uma?|dois|duas|tr[eê]s|o|a)\\s))", RegexOption.IGNORE_CASE)

/** Na pergunta do vazio essas palavras falam da troca ou do vasilhame, e não de quantos o cliente quer. */
private val ABOUT_CONTAINERS = setOf(
    "novo", "novos", "nova", "novas", "completo", "completos", "vazio", "vazios", "casco", "cascos", "vasilhame", "vasilhames",
    "comprar", "compro", "vende", "vender",
)
private val CONTAINER_NAMES = setOf(
    "botijao", "botijoes", "butijao", "butijoes", "bujao", "bujoes", "botija", "botijas", "galao", "galoes", "garrafao", "garrafoes",
)

/** Passos em que um pedido escrito por cima da tela vale. No menu principal quem cuida é o coordenador. */
private val STEPS_TAKING_MORE = setOf(OrderStep.CATEGORY, OrderStep.PRODUCT, OrderStep.QUANTITY, OrderStep.CART, OrderStep.RETURNABLE_BOTTLE)

/** Logo depois do vazio: só o que foi escrito antes de a pergunta da entrega sair. */
private val STEPS_AFTER_BOTTLE = setOf(OrderStep.ADDRESS_CHOICE, OrderStep.REPEAT_ADDRESS, OrderStep.NEIGHBORHOOD)

/** O que [text] pede e a loja não tem agora; `null` = não é isso. Só para o balão escrito antes de a tela sair. */
internal fun soldOutIn(state: OrderConversationState, text: String, ctx: OrderTurnContext): String? {
    if (ctx.sellsAlcohol || '?' in text || asksPrice(text) || (state.step !in STEPS_TAKING_MORE && state.step !in STEPS_AFTER_BOTTLE)) return null
    val names = parseQuickOrder(SAME_ORDER_START.replace(ANOTHER.replace(text, "mais um "), ""), ctx).soldOutNames
    val told = state.soldOutUnseen?.split(", ").orEmpty()
    return if (told.containsAll(names)) null else (told + names).distinct().joinToString(", ")
}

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

/** "É o p45", "são 2 p45", "na verdade um p45": o que ele disse antes estava errado. */
private val STATES_ANEW = Regex("^\\s*(?:é|eh|s[aã]o|eram|seriam)\\s", RegexOption.IGNORE_CASE)

/**
 * Pediu outro tamanho do mesmo tipo: troca o de antes? Só quando ele corrige, ou quando a loja supôs o tamanho e a quantidade não mudou.
 * Fora disso são dois pedidos ("2 p13" e "1 p45"), e nenhum pode sumir. [current] nulo = ainda não disse quantos.
 */
private fun swapsSize(text: String, said: Int?, guessed: Boolean, current: Int?): Boolean =
    saysCorrection(text) || STATES_ANEW.containsMatchIn(text) || (guessed && (said == null || current == null || said == current))

/** Guarda qual gás a loja supôs; quem diz o tamanho tira a suposição. */
internal fun OrderConversationState.guessing(items: List<WantedItem>): OrderConversationState {
    if (items.any { !it.guessed && it.offer.product.id == guessedProductId }) return copy(guessedProductId = null)
    val guess = items.firstOrNull { it.guessed && it.offer.goods.kind == GoodsKind.GAS }?.offer?.product?.id ?: return this
    return if (guess == selectedProductId || cart.any { it.productId == guess }) this else copy(guessedProductId = guess)
}

/** Antes de ver a pergunta: "quero 2", "melhor dois", "dois". O algarismo sozinho pode ser a opção de outra tela, e não vale. */
private fun numberBeforeTheScreen(text: String, kind: GoodsKind, current: Int): Int? {
    val words = goodsWords(text)
    val spoken = words.size == 1 && words[0].toIntOrNull() == null
    if (!spoken && words.firstOrNull() !in ORDERING && words.firstOrNull() != "melhor") return null
    val number = writtenQuantity(words.dropWhile { it == "melhor" }.joinToString(" "), kind)
    // "Um" sozinho, com 2 no pedido, pode ser quantos vazios ele tem.
    return number?.takeIf { !spoken || it > current }
}

/**
 * O pedido com o que [text] acrescenta ou corrige; `null` = o texto não muda o pedido. [unseen] = o cliente escreveu antes de a
 * tela chegar, então não está respondendo a ela.
 */
internal fun changeOrder(
    before: OrderConversationState,
    written: String,
    ctx: OrderTurnContext,
    unseen: Boolean,
    add: (OrderConversationState, Int) -> OrderDecision.Reply,
): OrderDecision.Reply? {
    val text = ANOTHER.replace(written, "mais um ")
    val order = parseQuickOrder(SAME_ORDER_START.replace(text, ""), ctx) as? QuickOrder.Items
    return changeOrder(before, text, order, ctx, unseen, add)?.alsoSoldOut(order.soldOutNames)
}

private fun changeOrder(
    before: OrderConversationState,
    text: String,
    order: QuickOrder.Items?,
    ctx: OrderTurnContext,
    unseen: Boolean,
    add: (OrderConversationState, Int) -> OrderDecision.Reply,
): OrderDecision.Reply? {
    val items = order?.items
    val state = before.guessing(items.orEmpty())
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
        numberBeforeTheScreen(text, only.kind, current)?.let { return withQuantity(state, only, it, ctx, add) }
    }
    // Quem responde a pergunta do vazio não está mudando o pedido.
    if (asked != null && parseEmpties(text, asked, state.askingEmptyCount) != null) return null

    if (state.step == OrderStep.QUANTITY) {
        if (order != null) return besideTheQuantity(state, order, text, unseen, ctx, add)
        val kind = ctx.catalog.products.firstOrNull { it.id == state.selectedProductId }?.let { goodsOf(it.name).kind }
        // "Quanto tá o gás?" e logo "quero 2".
        val refused = state.refusedQuantityUnseen?.takeIf { saysMore(text) } ?: 0
        return if (unseen && kind != null) (correctedNumber(text, kind) ?: numberBeforeTheScreen(text, kind, current = 0))?.let { add(state, refused + it) } else null
    }

    val number = only?.let { correctedNumber(text, it.kind) }
    if (only != null && number != null) {
        // "São dois", para "quantos vazios você tem?", pode ser a resposta.
        val clear = unseen || saysCorrection(text) || number > current
        return if (clear && (unseen || !state.askingEmptyCount || writtenKind(text) == only.kind)) withQuantity(state, only, number, ctx, add) else null
    }
    if (order == null || items == null || (afterBottle && items.any { it.quantity == null && state.cart.sameKindAs(it.offer) == null })) return null

    val (known, new) = items.partition { item -> state.cart.quantityOf(item.offer) > 0 }
    if (new.isEmpty() && order.only != null) {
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
    order.only?.takeIf { known.isEmpty() && !adds(text) }?.let { item ->
        val line = state.cart.sameKindAs(item.offer) ?: return@let
        // O carrinho aparece antes da entrega, para ele conferir os dois tamanhos.
        val checked = state.copy(afterBottle = AfterBottle.CART)
        return when {
            swapsSize(text, item.quantity, state.guessedProductId == line.productId, state.cart.quantityOf(line)) -> replaced(checked, line, item, ctx, add)
            item.quantity == null -> openQuantityForOffer(checked, ctx, item.offer, fromText = true)
            else -> addItems(checked, new, fromStart = false, ctx, add).telling(new)
        }
    }
    // Com a pergunta na tela, "com água" pode ser outra conversa: só entra o que diz quantos.
    if (new.any { it.quantity == null && (!unseen || state.cart.sameKindAs(it.offer) != null) }) return null

    // "2 gás e uma água" depois de "um gás": o número novo vale, e a água entra. "Mais um gás e uma água" soma os dois.
    return applied(state, wantedTotals(state, order, text, unseen, ctx) ?: return null, ctx, add, order.several)?.keepingFlowOf(state)
}

/** Quanto deve haver de cada item; `null` = com a pergunta na tela, um número trocado sem "mais" pode ser outra conversa. */
private fun wantedTotals(
    state: OrderConversationState,
    order: QuickOrder.Items,
    text: String,
    unseen: Boolean,
    ctx: OrderTurnContext,
): List<WantedItem>? {
    val items = order.items
    val sums = summedProducts(order, text, ctx)
    val changes = items.any { item ->
        val inCart = state.cart.quantityOf(item.offer)
        item.offer.product.id !in sums && inCart > 0 && item.quantity != null && item.quantity != inCart
    }
    return if (changes && !unseen) null else items.mapNotNull { it.wantedTotal(state, it.offer.product.id in sums) }
}

/** "Mais um gás e uma água" soma os dois; em "uma água e mais um gás", o "mais" é do gás. */
private fun summedProducts(order: QuickOrder.Items, text: String, ctx: OrderTurnContext): Set<String> {
    if (LEADING_MORE.containsMatchIn(text) || (order.only != null && saysMore(text))) return order.items.map { it.offer.product.id }.toSet()
    val after = MORE_IN_THE_MIDDLE.find(text)?.let { text.substring(it.range.last) } ?: return emptySet()
    return (parseQuickOrder(after, ctx) as? QuickOrder.Items)?.items.orEmpty().map { it.offer.product.id }.toSet()
}

/** Quanto deve haver do item no fim; `null` = ele já está no pedido e o balão não disse quantos. */
private fun WantedItem.wantedTotal(state: OrderConversationState, sums: Boolean): WantedItem? {
    val inCart = state.cart.quantityOf(offer)
    val said = quantity ?: if (inCart == 0) 1 else return null
    return copy(quantity = if (sums) inCart + said else said)
}

/**
 * Deixa cada item de [totals] com a quantidade dita. O que cabe entra; o que o estoque ou o limite recusa é dito, e a pergunta "quantos?"
 * fica para o último deles. `null` = nada mudaria.
 */
internal fun applied(
    state: OrderConversationState,
    totals: List<WantedItem>,
    ctx: OrderTurnContext,
    add: (OrderConversationState, Int) -> OrderDecision.Reply,
    several: Boolean = totals.size > 1,
): OrderDecision.Reply? {
    var base = state
    val entered = mutableListOf<WantedItem>()
    val refused = mutableListOf<Pair<WantedItem, OrderDecision.Reply>>()
    for (item in totals) {
        val total = item.quantity ?: continue
        if (base.cart.quantityOf(item.offer) == total) continue
        val tried = tried(base, item, total, ctx, add) ?: return null
        if (tried.next.cart.quantityOf(item.offer) == total) {
            base = base.copy(cart = tried.next.cart)
            entered += item
        } else {
            refused += item to tried
        }
    }
    if (refused.isEmpty()) {
        return if (entered.isEmpty()) null else addItems(base, emptyList(), fromStart = false, ctx, add).telling(entered)
    }
    val last = refused.last().first
    val asked = tried(base, last, last.quantity ?: 1, ctx, add) ?: return null
    return (if (several) asked.about(last) else asked).keeping(base.cart.told()).refusing(refused.dropLast(1))
}

/** "1 Gás P13, 2x Água 20 L". */
internal fun List<CartLine>.told(): String =
    distinctBy { it.productId }.joinToString(", ") { "${quantityPrefix(quantityOf(it))}${it.productName}" }

private fun tried(
    base: OrderConversationState,
    item: WantedItem,
    total: Int,
    ctx: OrderTurnContext,
    add: (OrderConversationState, Int) -> OrderDecision.Reply,
): OrderDecision.Reply? {
    val line = base.cart.firstOrNull { it.productId == item.offer.product.id }
    return if (line != null) withQuantity(base, line, total, ctx, add) else addItems(base, listOf(item.copy(quantity = total)), fromStart = false, ctx, add)
}

/** Os itens que não couberam e não têm pergunta própria: "3x Água 20 L (só temos 1)". */
internal fun OrderDecision.Reply.refusing(items: List<Pair<WantedItem, OrderDecision.Reply>>): OrderDecision.Reply {
    val inner = reply
    if (items.isEmpty() || inner == null) return this
    val told = items.joinToString(", ") { (item, refusal) ->
        val reason = when (val why = refusal.reply) {
            is OrderReply.QuantityAboveStock -> " (só temos ${why.available})"
            is OrderReply.QuantityTooHigh -> " (o limite é ${why.max})"
            else -> ""
        }
        "${quantityPrefix(item.quantity ?: 1)}${item.offer.product.name}$reason"
    }
    return copy(reply = OrderReply.WithRefused(told, inner))
}

/** Com "quantos?" aberto para um item, o outro entra e a pergunta volta. */
private fun besideTheQuantity(
    state: OrderConversationState,
    order: QuickOrder.Items,
    text: String,
    unseen: Boolean,
    ctx: OrderTurnContext,
    add: (OrderConversationState, Int) -> OrderDecision.Reply,
): OrderDecision.Reply? {
    val productId = state.selectedProductId ?: return null
    val variantId = state.selectedVariantId ?: return null
    val asked = ctx.catalog.offer(productId, variantId, state.selectedTemperature ?: return null) ?: return null
    // "3 gás" não coube e ele ainda não viu: "mais um gás" são 4, e a recusa é dita de novo.
    val refused = state.refusedQuantityUnseen?.takeIf { productId in summedProducts(order, text, ctx) } ?: 0
    val items = order.items.map { if (it.offer.product.id == productId) it.copy(quantity = it.quantity?.plus(refused)) else it }
    if (order.only?.offer?.product?.id == productId) return items.single().quantity?.let { add(state, it) }
    val clean = state.copy(selectedProductId = null, selectedVariantId = null, selectedTemperature = null)
    if (items.none { state.cart.quantityOf(it.offer) > 0 } && items.any { it.offer.product.id == productId }) {
        return addItems(clean, items, fromStart = false, ctx, add, order.several)
    }
    val totals = wantedTotals(clean, order.copy(items = items), text, unseen, ctx) ?: return null
    // O balão disse também quantos do item perguntado: não há mais o que perguntar.
    if (items.any { it.offer.product.id == productId }) return applied(clean, totals, ctx, add, order.several)
    val other = order.only
    if (other != null && other.offer.goods.kind == asked.goods.kind && asked.goods.kind != GoodsKind.OTHER && !adds(text) &&
        (other.quantity == null || swapsSize(text, other.quantity, state.guessedProductId == productId, current = null))
    ) {
        // "Gás", "quero um p45": era outro tamanho, não mais um.
        val opened = openQuantityForOffer(clean, ctx, other.offer, fromText = true)
        val quantity = other.quantity
        return if (quantity == null || opened.next.step != OrderStep.QUANTITY) opened else add(opened.next, quantity)
    }
    return if (totals.all { clean.cart.quantityOf(it.offer) == it.quantity }) null else entering(clean, totals, asked, ctx, add)
}

/** Os itens entram um a um, cada um com o total de [totals], e a pergunta "quantos?" de [asked] volta, dizendo o que entrou e o que não coube. */
private fun entering(
    clean: OrderConversationState,
    totals: List<WantedItem>,
    asked: MenuOffer,
    ctx: OrderTurnContext,
    add: (OrderConversationState, Int) -> OrderDecision.Reply,
): OrderDecision.Reply {
    var base = clean
    val refused = mutableListOf<Pair<WantedItem, OrderDecision.Reply>>()
    val entered = mutableListOf<WantedItem>()
    for (item in totals) {
        val total = item.quantity ?: continue
        val tried = tried(base, item, total, ctx, add) ?: continue
        if (tried.next.cart.quantityOf(item.offer) == total) {
            base = base.copy(cart = tried.next.cart)
            entered += item
        } else {
            refused += item to tried
        }
    }
    val opened = openQuantityForOffer(base, ctx, asked, fromText = true)
    // A recusa que ele ainda não viu é dita de novo, e não some com o item que entrou.
    val before = clean.refusedQuantityUnseen?.takeIf { opened.next.step == OrderStep.QUANTITY }
    val question = if (before != null) add(opened.next, before).keeping(base.cart.told()) else opened.telling(entered)
    return question.refusing(refused)
}

/** "Um gás" e logo "p45": era outro tamanho. Se o novo não couber (estoque, limite), o de antes fica. */
private fun replaced(
    state: OrderConversationState,
    line: CartLine,
    item: WantedItem,
    ctx: OrderTurnContext,
    add: (OrderConversationState, Int) -> OrderDecision.Reply,
): OrderDecision.Reply {
    val count = state.cart.quantityOf(line)
    val wanted = item.copy(quantity = item.quantity ?: count)
    val opened = openQuantityForOffer(state.copy(cart = state.cart.filterNot { it.productId == line.productId }), ctx, item.offer, fromText = true)
    if (opened.next.step == OrderStep.QUANTITY) {
        val added = add(opened.next, wanted.quantity ?: count)
        if (added.next.cart.quantityOf(item.offer) > 0) return added.telling(listOf(wanted), swapped = "${quantityPrefix(count)}${line.productName}")
    }
    return addItems(state, listOf(wanted), fromStart = false, ctx, add).keeping("${quantityPrefix(count)}${line.productName}")
}

/** A recusa diz de qual item fala. */
internal fun OrderDecision.Reply.about(item: WantedItem): OrderDecision.Reply = when (val refusal = reply) {
    is OrderReply.QuantityAboveStock -> copy(reply = refusal.copy(item = item.offer.product.name))
    is OrderReply.QuantityTooHigh -> copy(reply = refusal.copy(item = item.offer.product.name))
    else -> this
}

/** A recusa diz o que continua no pedido. */
internal fun OrderDecision.Reply.keeping(item: String): OrderDecision.Reply = when (val refusal = reply) {
    is OrderReply.QuantityAboveStock -> copy(reply = refusal.copy(stillInOrder = item))
    is OrderReply.QuantityTooHigh -> copy(reply = refusal.copy(stillInOrder = item))
    else -> this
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
    val opened = openQuantityForOffer(state.copy(cart = state.cart.filterNot { it.sameItemAs(line) }), ctx, offer, fromText = true)
    // Não cabe no estoque ou no limite: o que já estava fica, e o número que vier é o total, como em "Mudar quantidade".
    if (opened.next.step != OrderStep.QUANTITY) return openQuantityForOffer(state, ctx, offer, fromText = true)
    val added = add(opened.next, quantity)
    if (added.next.step != OrderStep.HANDOFF && added.next.cart.quantityOf(line) == 0) {
        val editing = askTotal(state.copy(askingEmptyCount = false), offer, ctx) ?: return added
        return add(editing.next, quantity).keeping("${quantityPrefix(state.cart.quantityOf(line))}${line.productName}")
    }
    return added.keepingFlowOf(state).tellingUnlessAsked(WantedItem(offer, quantity, swap = false))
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
private fun OrderDecision.Reply.telling(items: List<WantedItem>, swapped: String = ""): OrderDecision.Reply {
    val entered = items.mapNotNull { item ->
        val count = next.cart.quantityOf(item.offer)
        if (count > 0) "${quantityPrefix(count)}${item.offer.product.name}" else null
    }
    return when (val question = reply) {
        is OrderReply.AskBottleReturn -> copy(reply = question.copy(entered = entered, swapped = swapped))
        is OrderReply.AskQuantity -> copy(reply = question.copy(entered = entered, swapped = swapped))
        else -> this
    }
}

/** Quantos há do item, somando os que saem na troca e os que levam o vasilhame. */
internal fun List<CartLine>.quantityOf(line: CartLine): Int = filter { it.sameItemAs(line) }.sumOf { it.quantity }

private fun List<CartLine>.quantityOf(offer: MenuOffer): Int = filter { it.productId == offer.product.id }.sumOf { it.quantity }

/** O único outro item do mesmo tipo (gás com gás, água com água) no pedido. */
private fun List<CartLine>.sameKindAs(offer: MenuOffer): CartLine? =
    filter { it.kind == offer.goods.kind && it.kind != GoodsKind.OTHER && it.productId != offer.product.id }.distinctBy { it.productId }.singleOrNull()

/** "E uma água" sem que o robô tenha entendido o que veio antes: guardado sozinho, viraria o pedido inteiro. */
internal fun continuesSomething(text: String): Boolean = CONTINUES.containsMatchIn(text)
