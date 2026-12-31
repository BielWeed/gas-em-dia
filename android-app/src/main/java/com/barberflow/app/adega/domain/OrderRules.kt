package com.barberflow.app.adega.domain

data class OrderRuleInput(
    val draft: OrderDraft,
    val catalog: CatalogSnapshot,
    val settings: StoreSettings,
    val storeStatus: StoreStatus,
    val neighborhood: Neighborhood?,
    val customer: CustomerProfile?,
    val isNewCustomer: Boolean,
    /**
     * Pedidos do cliente que NÃO estão fechados, como o banco os devolve (sem filtro de idade). Quem decide quais contam
     * para o limite é [OpenOrderPolicy] (aberto há menos de 12 h), com o relógio de [now]: a regra mora num lugar só.
     */
    val openOrders: List<Order>,
    /** Hora da gravação (epoch ms): o relógio do limite de 12 h. */
    val now: Long,
)

data class PricedLine(
    val offer: MenuOffer,
    val quantity: Int,
    val lineTotalCents: Long,
    val depositLineTotalCents: Long,
    /** Na troca (`true`), com o vasilhame junto (`false`), ou `null` quando o item não tem vasilhame. */
    val customerBringsDeposit: Boolean? = null,
)

/** Uma linha a cotar: cada uma diz se o cliente traz o vasilhame vazio. */
data class QuoteLine(val offer: MenuOffer, val quantity: Int, val customerBringsDeposit: Boolean?)

/**
 * Falta saber se o cliente traz o vasilhame? Também falta quando ele não traz e a loja não vende o vasilhame ([depositUnitCents]
 * zero = "só na troca"): sem isto a loja entregaria o botijão de graça.
 */
fun needsDepositAnswer(hasReturnableDeposit: Boolean, depositUnitCents: Long, customerBringsDeposit: Boolean?): Boolean =
    hasReturnableDeposit && (customerBringsDeposit == null || (!customerBringsDeposit && depositUnitCents == 0L))

data class OrderQuote(
    val lines: List<PricedLine>,
    val subtotalCents: Long,
    val depositTotalCents: Long,
    val deliveryFeeCents: Long,
    val totalCents: Long,
    val containsAlcohol: Boolean,
    val needsBottleExchange: Boolean,
)

sealed interface PricingOutcome {
    data class Priced(
        val lines: List<PricedLine>,
        val neighborhood: Neighborhood,
        val subtotalCents: Long,
        val depositTotalCents: Long,
        val deliveryFeeCents: Long,
        val totalCents: Long,
        val containsAlcohol: Boolean,
        val needsBottleExchange: Boolean,
        val pixPrepayRequired: Boolean,
        val voucherCents: Long = 0L,
    ) : PricingOutcome

    data class Rejected(val reason: OrderRejection) : PricingOutcome
}

/**
 * Regras puras de aceite e precificação de um pedido. Nunca lança exceção por entrada inválida:
 * avalia as checagens na ordem contratada e devolve a primeira recusa.
 */
object OrderRules {
    const val MAX_LINES = 30
    const val MAX_KEY_CHARS = 64
    const val MAX_TEXT_CHARS = 240

    fun price(input: OrderRuleInput): PricingOutcome {
        val draft = input.draft
        val settings = input.settings

        val customer = input.customer
        // Recusa clientId em branco também, de forma conservadora.
        if (customer == null || draft.clientId.isBlank() || customer.clientId != draft.clientId || customer.anonymizedAt != null) {
            return PricingOutcome.Rejected(OrderRejection.UnknownClient)
        }

        // Recusa chave composta só de espaços para respeitar Order.id.isNotBlank().
        if (draft.orderKey.isBlank() || draft.orderKey.length > MAX_KEY_CHARS) {
            return PricingOutcome.Rejected(OrderRejection.InvalidDraft("orderKey"))
        }

        // Comprimento medido no texto bruto (mais conservador que após trim).
        if (draft.deliveryAddress.trim().isEmpty() || draft.deliveryAddress.length > MAX_TEXT_CHARS) {
            return PricingOutcome.Rejected(OrderRejection.InvalidDraft("deliveryAddress"))
        }

        if (draft.deliveryReference.length > MAX_TEXT_CHARS) {
            return PricingOutcome.Rejected(OrderRejection.InvalidDraft("deliveryReference"))
        }

        val cashChange = draft.cashChangeForCents
        if (cashChange != null && (draft.paymentMethod != PaymentMethod.CASH || cashChange < 0L)) {
            return PricingOutcome.Rejected(OrderRejection.InvalidDraft("cashChangeForCents"))
        }

        if (draft.items.isEmpty()) {
            return PricingOutcome.Rejected(OrderRejection.EmptyCart)
        }

        if (draft.items.size > MAX_LINES) {
            return PricingOutcome.Rejected(OrderRejection.TooManyLines(draft.items.size, MAX_LINES))
        }

        if (!input.storeStatus.open) {
            // Fallback conservador se StoreStatus vier fechado com closedReason nulo.
            val reason = input.storeStatus.closedReason ?: StoreClosedReason.MANUALLY_CLOSED
            return PricingOutcome.Rejected(OrderRejection.StoreClosed(reason))
        }

        // Rede de segurança do limite (o aviso de verdade vem no menu da conversa): número novo = 1 pedido em
        // andamento; cliente conhecido = sem limite; aberto há 12 h ou mais não conta. `maxOpenOrdersPerClient` é legado.
        val countingOpen = OpenOrderPolicy.countingOpenOrders(input.openOrders, input.now)
        if (OpenOrderPolicy.blocksNewOrder(input.isNewCustomer, countingOpen.size)) {
            return PricingOutcome.Rejected(
                OrderRejection.TooManyOpenOrders(
                    open = countingOpen.size,
                    max = OpenOrderPolicy.NEW_CUSTOMER_OPEN_ORDER_LIMIT,
                    orderNumber = countingOpen.first().orderNumber,
                ),
            )
        }

        val neighborhood = input.neighborhood
        if (neighborhood == null || !neighborhood.active || neighborhood.id != draft.neighborhoodId) {
            return PricingOutcome.Rejected(OrderRejection.NeighborhoodUnavailable(draft.neighborhoodId))
        }

        // Valida a quantidade de cada linha antes de somar por embalagem: evita StockShortage com soma
        // negativa/zerada/inflada quando outra linha da mesma embalagem tem quantidade inválida.
        val requestedByVariant = HashMap<String, Long>()
        for (item in draft.items) {
            if (item.quantity !in 1..settings.maxUnitsPerItem) {
                return PricingOutcome.Rejected(
                    OrderRejection.InvalidQuantity(
                        productId = item.productId,
                        variantId = item.variantId,
                        quantity = item.quantity,
                        max = settings.maxUnitsPerItem,
                    ),
                )
            }
            requestedByVariant.merge(item.variantId, item.quantity.toLong(), Long::plus)
        }

        val resolved = ArrayList<QuoteLine>(draft.items.size)
        for (item in draft.items) {
            val requested = requestedByVariant.getValue(item.variantId).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
            val offer = input.catalog.offer(item.productId, item.variantId, item.temperature)
                ?: return PricingOutcome.Rejected(
                    // Esgotada pela contagem (e só por ela): quem vendeu a última foi outro pedido, não é "em falta".
                    if (input.catalog.offerIncludingSoldOut(item.productId, item.variantId, item.temperature) != null) {
                        OrderRejection.StockShortage(
                            productId = item.productId,
                            variantId = item.variantId,
                            requested = requested,
                            available = 0,
                        )
                    } else {
                        OrderRejection.ItemUnavailable(
                            productId = item.productId,
                            variantId = item.variantId,
                            temperature = item.temperature,
                        )
                    },
                )
            val counted = offer.variant.stockCount
            if (counted != null && requested > counted) {
                return PricingOutcome.Rejected(
                    OrderRejection.StockShortage(
                        productId = item.productId,
                        variantId = item.variantId,
                        requested = requested,
                        available = counted,
                    ),
                )
            }
            if (item.expectedUnitPriceCents != offer.unitPriceCents) {
                return PricingOutcome.Rejected(
                    OrderRejection.PriceChanged(
                        productId = item.productId,
                        variantId = item.variantId,
                        temperature = item.temperature,
                        expectedUnitPriceCents = item.expectedUnitPriceCents,
                        currentUnitPriceCents = offer.unitPriceCents,
                    ),
                )
            }
            resolved.add(QuoteLine(offer, item.quantity, draft.bringsDeposit(item)))
        }

        val containsAlcohol = resolved.any { it.offer.product.isAlcoholic }
        if (containsAlcohol && customer.age18ConfirmedAt == null) {
            return PricingOutcome.Rejected(OrderRejection.AgeNotConfirmed)
        }

        if (containsAlcohol && !input.storeStatus.alcoholAllowed) {
            return PricingOutcome.Rejected(OrderRejection.AlcoholCutoff)
        }

        if (resolved.any { needsDepositAnswer(it.offer.variant.hasReturnableDeposit, it.offer.depositUnitCents, it.customerBringsDeposit) }) {
            return PricingOutcome.Rejected(OrderRejection.DepositAnswerMissing)
        }

        val totals = quote(
            lines = resolved,
            deliveryFeeCents = neighborhood.deliveryFeeCents,
        )
        // Troco acima do teto também é valor fora do pedido: mesma recusa de estouro.
        if (totals == null || (cashChange != null && !Cents.isValid(cashChange))) {
            return PricingOutcome.Rejected(OrderRejection.AmountOverflow)
        }

        val countsForMinimum = countsForMinimum(totals.subtotalCents, totals.depositTotalCents)
        if (countsForMinimum < settings.minOrderCents) {
            return PricingOutcome.Rejected(OrderRejection.BelowMinimum(countsForMinimum, settings.minOrderCents))
        }

        if (!settings.accepts(draft.paymentMethod)) {
            return PricingOutcome.Rejected(OrderRejection.PaymentNotAccepted(draft.paymentMethod))
        }

        // O vale paga a troca de um botijão de 13 kg: sem ela no pedido, não há o que ele pague.
        val voucher = if (draft.paymentMethod == PaymentMethod.GAS_VOUCHER) {
            voucherLine(resolved)?.offer?.unitPriceCents
                ?: return PricingOutcome.Rejected(OrderRejection.PaymentNotAccepted(draft.paymentMethod))
        } else {
            0L
        }

        val pixPrepayRequired = settings.newNumberPixFirst && input.isNewCustomer
        if (pixPrepayRequired && draft.paymentMethod != PaymentMethod.PIX) {
            return PricingOutcome.Rejected(OrderRejection.PixPrepayRequired)
        }

        if (cashChange != null && cashChange <= totals.totalCents) {
            return PricingOutcome.Rejected(OrderRejection.InsufficientCash(totals.totalCents, cashChange))
        }

        if (draft.expectedTotalCents != totals.totalCents) {
            return PricingOutcome.Rejected(OrderRejection.TotalChanged(draft.expectedTotalCents, totals.totalCents))
        }

        return PricingOutcome.Priced(
            lines = totals.lines,
            neighborhood = neighborhood,
            subtotalCents = totals.subtotalCents,
            depositTotalCents = totals.depositTotalCents,
            deliveryFeeCents = totals.deliveryFeeCents,
            totalCents = totals.totalCents,
            containsAlcohol = containsAlcohol,
            needsBottleExchange = totals.needsBottleExchange,
            pixPrepayRequired = pixPrepayRequired,
            voucherCents = voucher,
        )
    }

    /** O que vale para o pedido mínimo: os itens e o vasilhame que o cliente compra. A taxa de entrega não entra. */
    fun countsForMinimum(subtotalCents: Long, containersCents: Long): Long = subtotalCents + containersCents

    /** Quanto falta para o pedido mínimo da loja; 0 = pode fechar. A conversa inteira e a gravação usam a mesma conta. */
    fun missingForMinimum(subtotalCents: Long, containersCents: Long, minimumCents: Long): Long =
        (minimumCents - countsForMinimum(subtotalCents, containersCents)).coerceAtLeast(0L)

    /**
     * A ÚNICA fórmula do total do pedido (telas PAYMENT, CHANGE e REVIEW da conversa e a gravação):
     * subtotal = Σ preço × quantidade; vasilhame = Σ vasilhame × quantidade só nas linhas em que o cliente NÃO traz o vazio
     * ([QuoteLine.customerBringsDeposit] == false); total = subtotal + casco + taxa. Devolve null em estouro
     * (ArithmeticException ou qualquer valor acima de [Cents.MAX]) ou quantidade < 1.
     */
    fun quote(lines: List<QuoteLine>, deliveryFeeCents: Long): OrderQuote? {
        if (!Cents.isValid(deliveryFeeCents) || lines.any { it.quantity < 1 }) return null
        return try {
            val priced = lines.map { (offer, quantity, brings) ->
                val answer = brings.takeIf { offer.variant.hasReturnableDeposit }
                val lineTotal = Cents.times(offer.unitPriceCents, quantity)
                val depositLine = if (answer == false) {
                    Cents.times(offer.depositUnitCents, quantity)
                } else {
                    0L
                }
                PricedLine(offer, quantity, lineTotal, depositLine, answer)
            }
            val subtotal = Cents.sum(priced.map { it.lineTotalCents })
            val deposit = Cents.sum(priced.map { it.depositLineTotalCents })
            val total = Cents.sum(listOf(subtotal, deposit, deliveryFeeCents))
            val values = priced.flatMap { listOf(it.lineTotalCents, it.depositLineTotalCents) } + listOf(subtotal, deposit, total)
            if (!values.all(Cents::isValid)) return null
            OrderQuote(
                lines = priced,
                subtotalCents = subtotal,
                depositTotalCents = deposit,
                deliveryFeeCents = deliveryFeeCents,
                totalCents = total,
                containsAlcohol = priced.any { it.offer.product.isAlcoholic },
                needsBottleExchange = priced.any { it.customerBringsDeposit == true },
            )
        } catch (_: ArithmeticException) {
            null
        }
    }

}
