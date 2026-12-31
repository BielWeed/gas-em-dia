package com.barberflow.app.adega.ui

import com.barberflow.app.adega.conversation.dependsOnLocationPin
import com.barberflow.app.adega.domain.CITY_NEIGHBORHOOD_ID
import com.barberflow.app.adega.domain.CashierDay
import com.barberflow.app.adega.domain.Cents
import com.barberflow.app.adega.domain.GoodsKind
import com.barberflow.app.adega.domain.OrderItem
import com.barberflow.app.adega.domain.OrderStatus
import com.barberflow.app.adega.domain.OrderWithItems
import com.barberflow.app.adega.domain.PICKUP_ADDRESS
import com.barberflow.app.adega.domain.PLAIN_VARIANT_LABEL
import com.barberflow.app.adega.domain.PaymentMethod
import com.barberflow.app.adega.domain.OrdersTodaySummary
import com.barberflow.app.adega.domain.goodsOf
import com.barberflow.app.adega.domain.summarizeOrders
import com.barberflow.app.clientes.sanitizeClientDisplayNameOrNull
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

private const val MILLIS_PER_MINUTE = 60_000L
private const val DEFAULT_CUSTOMER_NAME = "Cliente"

internal enum class OrderBadge(val text: String) {
    NEW_CUSTOMER("CLIENTE NOVO"),
    CHECK_ID("CONFERIR DOCUMENTO"),
    BOTTLE_EXCHANGE("Trazer vazio"),
    PIX_CHECK("PIX: CONFERIR NO BANCO"),
    LOCATION("LOCALIZAÇÃO NA CONVERSA"),
    /** O mesmo cliente já tinha outro pedido em andamento quando este chegou; o texto leva o número: [orderBadgeText]. */
    OTHER_OPEN_ORDER("OUTRO PEDIDO ABERTO"),
}

internal enum class OrderAction {
    ACCEPT,
    REJECT,
    DISPATCH,
    DELIVER,
    CANCEL,
    NOTIFY_CUSTOMER,
    SEND_TO_COURIER,
}

internal data class OrderCardModel(
    val orderId: String,
    val header: String,
    val statusLabel: String,
    val customerName: String,
    val itemLines: List<String>,
    val addressLine: String,
    val paymentChip: String,
    val badges: List<OrderBadge>,
    /** Número do outro pedido que estava em andamento do mesmo cliente quando este chegou (null = nenhum). */
    val otherOpenOrderNumber: Int? = null,
    val totalText: String,
    val actions: List<OrderAction>,
    val returningEmptiesCount: Int = 0,
) {
    /** Texto da etiqueta; "OUTRO PEDIDO ABERTO" leva o número do outro pedido e "Trazer N vazio(s)" leva a contagem. */
    fun badgeText(badge: OrderBadge): String = when {
        badge == OrderBadge.OTHER_OPEN_ORDER && otherOpenOrderNumber != null ->
            "${badge.text}: #$otherOpenOrderNumber"
        badge == OrderBadge.BOTTLE_EXCHANGE -> when {
            returningEmptiesCount == 1 -> "Trazer 1 vazio"
            returningEmptiesCount > 1 -> "Trazer $returningEmptiesCount vazios"
            else -> badge.text
        }
        else -> badge.text
    }
}

internal enum class StepState { DONE, CURRENT, TODO }

internal data class OrderCarryItem(
    val title: String,
    val priceDetail: String,
)

internal data class OrderSheetModel(
    val card: OrderCardModel,
    val steps: List<Pair<String, StepState>>,
    val lines: List<Pair<String, String>>,
    val totalText: String,
    val addressBlock: String,
    val paymentLine: String,
    val documentWarning: String?,
    val primaryAction: OrderAction?,
    val carryItems: List<OrderCarryItem> = emptyList(),
    val deliveryFeeLine: Pair<String, String>? = null,
    val returningContainersBanner: String? = null,
    val addressMain: String = "",
    val addressDetails: String = "",
    val mapQuery: String? = null,
    val paymentTitle: String = "",
    val paymentSubtitle: String? = null,
)

internal data class CashierCardModel(
    val orderCount: Int,
    val totalText: String,
    val breakdown: String,
    val soldSummaryLine: String? = null,
)

/** Último dia em que houve venda, no fim da aba Pedidos: o caixa de hoje zera às 06:00 e a conferência é do dia anterior. */
internal data class LastSaleModel(
    val dateText: String,
    val totalText: String,
    val breakdown: String,
)

internal fun buildLastSale(summary: OrdersTodaySummary): LastSaleModel? {
    val count = summary.cashierOrderCount
    if (count == 0) return null
    return LastSaleModel(
        dateText = formatDayAndDate(summary.businessDate),
        totalText = "${AdegaMoney.formatShort(summary.cashierTotalCents)} em $count ${if (count == 1) "pedido" else "pedidos"}",
        breakdown = paymentBreakdown(summary),
    )
}

private fun paymentBreakdown(summary: OrdersTodaySummary): String {
    fun total(method: PaymentMethod) = AdegaMoney.formatShort(summary.byPayment[method]?.totalCents ?: 0L)
    val voucherCents = summary.byPayment[PaymentMethod.GAS_VOUCHER]?.totalCents ?: 0L
    val base = "Pix ${total(PaymentMethod.PIX)} · Cartão ${total(PaymentMethod.CARD)} · Dinheiro ${total(PaymentMethod.CASH)}"
    val voucher = if (voucherCents > 0L) " · Vale Gás do Povo ${AdegaMoney.formatShort(voucherCents)}" else ""
    val besides = if (summary.besidesVoucherCents > 0L) " · Recebido junto do vale ${AdegaMoney.formatShort(summary.besidesVoucherCents)}" else ""
    return base + voucher + besides
}

internal data class OrdersBoard(
    val cashier: CashierCardModel,
    val newCount: Int,
    val queue: List<OrderWithItems>,
    val closedToday: List<OrderWithItems>,
)

internal fun orderCardModel(
    order: OrderWithItems,
    nowEpochMs: Long,
    zone: ZoneId,
    otherOpenOrderNumber: Int? = null,
): OrderCardModel {
    val o = order.order
    val timeText = formatClockTime(o.createdAt, zone)
    val elapsedMinutes = if (nowEpochMs >= o.createdAt) {
        (nowEpochMs - o.createdAt) / MILLIS_PER_MINUTE
    } else {
        -1L
    }
    val header = if (elapsedMinutes in 1L..59L) {
        "#${o.orderNumber} · $timeText · há $elapsedMinutes min"
    } else {
        "#${o.orderNumber} · $timeText"
    }

    val statusLabel = when (o.status) {
        OrderStatus.NEW -> "NOVO"
        OrderStatus.ACCEPTED -> "ACEITO"
        OrderStatus.OUT_FOR_DELIVERY -> if (o.isPickup) "PRONTO" else "SAIU PARA ENTREGA"
        OrderStatus.DELIVERED -> "ENTREGUE"
        OrderStatus.CANCELLED -> "CANCELADO"
    }

    val customerName = sanitizeClientDisplayNameOrNull(o.customerNameSnapshot) ?: DEFAULT_CUSTOMER_NAME
    val itemLines = order.items.map(::formatCardItemLine)

    val addressLine = if (o.isPickup) {
        PICKUP_ADDRESS
    } else {
        listOf(o.deliveryAddress.trim(), o.neighborhoodName.trim(), o.deliveryReference.trim())
            .filter { it.isNotEmpty() }
            .joinToString(", ")
    }

    val paymentChip = when (o.paymentMethod) {
        PaymentMethod.PIX -> "Pix. Conferir no banco"
        PaymentMethod.CARD -> if (o.isPickup) "Cartão na maquininha" else "Cartão. Levar maquininha"
        PaymentMethod.CASH -> {
            val changeDue = o.changeDueCents
            if (changeDue != null && changeDue > 0L) {
                if (o.isPickup) {
                    "Dinheiro. Troco de ${AdegaMoney.format(changeDue)}"
                } else {
                    "Dinheiro. Levar ${AdegaMoney.format(changeDue)} de troco"
                }
            } else {
                "Dinheiro sem troco"
            }
        }
        PaymentMethod.GAS_VOUCHER -> {
            if (o.dueOnDeliveryCents > 0L) {
                "Vale Gás do Povo + receber ${AdegaMoney.format(o.dueOnDeliveryCents)}"
            } else {
                "Vale Gás do Povo"
            }
        }
    }

    val returningEmptiesCount = order.items
        .filter { it.customerBringsDeposit == true }
        .sumOf { it.quantity }

    val badges = buildList {
        if (o.isNewCustomer) add(OrderBadge.NEW_CUSTOMER)
        if (returningEmptiesCount > 0 || o.needsBottleExchange) add(OrderBadge.BOTTLE_EXCHANGE)
        if (o.hasLocationPin) add(OrderBadge.LOCATION)
        if (otherOpenOrderNumber != null) add(OrderBadge.OTHER_OPEN_ORDER)
    }

    val actions = when (o.status) {
        OrderStatus.NEW -> listOf(OrderAction.REJECT, OrderAction.ACCEPT)
        OrderStatus.ACCEPTED -> listOf(OrderAction.DISPATCH, OrderAction.SEND_TO_COURIER, OrderAction.CANCEL)
        OrderStatus.OUT_FOR_DELIVERY -> listOf(
            OrderAction.DELIVER,
            OrderAction.NOTIFY_CUSTOMER,
            OrderAction.SEND_TO_COURIER,
            OrderAction.CANCEL,
        )
        OrderStatus.DELIVERED, OrderStatus.CANCELLED -> emptyList()
    }.filterNot { o.isPickup && it == OrderAction.SEND_TO_COURIER }

    return OrderCardModel(
        orderId = o.id,
        header = header,
        statusLabel = statusLabel,
        customerName = customerName,
        itemLines = itemLines,
        addressLine = addressLine,
        paymentChip = paymentChip,
        badges = badges,
        otherOpenOrderNumber = otherOpenOrderNumber,
        totalText = AdegaMoney.format(o.totalCents),
        actions = actions,
        returningEmptiesCount = returningEmptiesCount,
    )
}

internal fun orderSheetModel(order: OrderWithItems, nowEpochMs: Long, zone: ZoneId): OrderSheetModel {
    val o = order.order
    val card = orderCardModel(order, nowEpochMs, zone)
    val dispatchStep = if (o.isPickup) "Pronto" else "Saiu"

    val steps = when (o.status) {
        OrderStatus.NEW -> listOf(
            "Novo" to StepState.CURRENT,
            "Aceito" to StepState.TODO,
            dispatchStep to StepState.TODO,
            "Entregue" to StepState.TODO,
        )
        OrderStatus.ACCEPTED -> listOf(
            "Novo" to StepState.DONE,
            "Aceito" to StepState.CURRENT,
            dispatchStep to StepState.TODO,
            "Entregue" to StepState.TODO,
        )
        OrderStatus.OUT_FOR_DELIVERY -> listOf(
            "Novo" to StepState.DONE,
            "Aceito" to StepState.DONE,
            dispatchStep to StepState.CURRENT,
            "Entregue" to StepState.TODO,
        )
        OrderStatus.DELIVERED -> listOf(
            "Novo" to StepState.DONE,
            "Aceito" to StepState.DONE,
            dispatchStep to StepState.DONE,
            "Entregue" to StepState.DONE,
        )
        OrderStatus.CANCELLED -> listOf(
            "Novo" to StepState.TODO,
            "Aceito" to StepState.TODO,
            dispatchStep to StepState.TODO,
            "Entregue" to StepState.TODO,
        )
    }

    val carryItems = order.items.map(::formatCarryItem)
    val deliveryFeeLine = if (!o.isPickup && o.deliveryFeeCents > 0L) {
        val neighborhood = o.neighborhoodName.trim()
        val label = if (neighborhood.isNotEmpty()) "Entrega $neighborhood" else "Entrega"
        label to AdegaMoney.format(o.deliveryFeeCents)
    } else {
        null
    }

    val lines = buildList {
        for (item in carryItems) {
            add(item.title to item.priceDetail)
        }
        if (deliveryFeeLine != null) {
            add(deliveryFeeLine)
        }
    }

    val returningContainersBanner = returningContainersSummary(order.items)?.let { (_, containersText) ->
        if (o.isPickup) "Receber $containersText na retirada" else "Trazer de volta $containersText"
    } ?: if (order.items.isEmpty() && o.needsBottleExchange) {
        if (o.isPickup) "Receber vasilhame vazio na retirada" else "Trazer de volta vasilhame vazio"
    } else {
        null
    }

    val street = o.deliveryAddress.trim()
    val hood = o.neighborhoodName.trim()
    val ref = o.deliveryReference.trim()
    val addressMain = if (o.isPickup) PICKUP_ADDRESS else street.ifEmpty { hood }
    val addressDetails = when {
        o.isPickup -> ""
        street.isNotEmpty() -> listOf(hood, ref).filter { it.isNotEmpty() }.joinToString(". ")
        else -> ref
    }
    val addressBlock = buildList {
        if (addressMain.isNotEmpty()) add(addressMain)
        if (addressDetails.isNotEmpty()) add(addressDetails)
        if (o.hasLocationPin && !o.isPickup) add("Localização na conversa")
    }.joinToString("\n")
    // Só a localização do WhatsApp não é rua que se procure, e "Outro bairro" não é bairro.
    val mapQuery = if (o.isPickup || dependsOnLocationPin(street)) {
        null
    } else {
        listOf(street, hood.takeIf { o.neighborhoodId != CITY_NEIGHBORHOOD_ID }.orEmpty()).filter { it.isNotEmpty() }.joinToString(", ").takeIf { it.isNotEmpty() }
    }

    val (paymentTitle, paymentSubtitle) = when (o.paymentMethod) {
        PaymentMethod.PIX ->
            "${AdegaMoney.format(o.totalCents)} no Pix" to
                if (o.isPickup) "Conferir no banco antes de entregar" else "Conferir no banco antes de sair"
        PaymentMethod.CARD ->
            "${AdegaMoney.format(o.totalCents)} no cartão" to
                if (o.isPickup) "Cartão na maquininha" else "Levar maquininha"
        PaymentMethod.CASH -> {
            val title = "${AdegaMoney.format(o.totalCents)} em dinheiro"
            val changeFor = o.cashChangeForCents
            val changeDue = o.changeDueCents
            val subtitle = if (changeFor != null && changeDue != null) {
                val changeAction = if (o.isPickup) {
                    "Troco de ${AdegaMoney.format(changeDue)}"
                } else {
                    "Levar ${AdegaMoney.format(changeDue)} de troco"
                }
                "Cliente paga com ${AdegaMoney.formatShort(changeFor)}. $changeAction"
            } else {
                "Sem troco"
            }
            title to subtitle
        }
        PaymentMethod.GAS_VOUCHER -> {
            if (o.dueOnDeliveryCents > 0L) {
                "Vale Gás do Povo + receber ${AdegaMoney.format(o.dueOnDeliveryCents)}" to
                    "Vale cobre ${AdegaMoney.format(o.voucherCents)}. Conferir o vale do Gás do Povo antes de entregar"
            } else {
                "Vale Gás do Povo" to "Conferir o vale do Gás do Povo antes de entregar"
            }
        }
    }
    val paymentLine = listOfNotNull(paymentTitle, paymentSubtitle).joinToString(". ")

    val primaryAction = when (o.status) {
        OrderStatus.NEW -> OrderAction.ACCEPT
        OrderStatus.ACCEPTED -> OrderAction.DISPATCH
        OrderStatus.OUT_FOR_DELIVERY -> OrderAction.DELIVER
        OrderStatus.DELIVERED, OrderStatus.CANCELLED -> null
    }

    return OrderSheetModel(
        card = card,
        steps = steps,
        lines = lines,
        totalText = AdegaMoney.format(o.totalCents),
        addressBlock = addressBlock,
        paymentLine = paymentLine,
        documentWarning = null,
        primaryAction = primaryAction,
        carryItems = carryItems,
        deliveryFeeLine = deliveryFeeLine,
        returningContainersBanner = returningContainersBanner,
        addressMain = addressMain,
        addressDetails = addressDetails,
        mapQuery = mapQuery,
        paymentTitle = paymentTitle,
        paymentSubtitle = paymentSubtitle,
    )
}

/**
 * Início da janela de leitura da aba Pedidos: início do dia de caixa (06:00). Os abertos de dias
 * anteriores chegam por `OrderStore.observeOpenOrders()`, sem janela.
 */
internal fun ordersBoardFrom(nowEpochMs: Long, zone: ZoneId): Long {
    val businessDate = CashierDay.businessDate(nowEpochMs, zone)
    return CashierDay.window(businessDate, zone).fromEpochMs
}

/**
 * Monta o quadro da aba Pedidos:
 * - caixa calculado exclusivamente via [summarizeOrders] no dia comercial de [nowEpochMs];
 * - `queue`: todos os pedidos em aberto (mesmo os da véspera), ordenados por NEW, ACCEPTED,
 *   OUT_FOR_DELIVERY e, dentro de cada etapa, mais antigos primeiro;
 * - `closedToday`: entregues e cancelados encerrados no dia comercial atual (`maxOf(createdAt,
 *   deliveredAt ?: createdAt, cancelledAt ?: createdAt)` na janela de hoje), mais novos primeiro
 *   por `createdAt`.
 */
internal fun buildOrdersBoard(rawOrders: List<OrderWithItems>, nowEpochMs: Long, zone: ZoneId): OrdersBoard {
    // A tela junta "abertos" e "do dia": o mesmo pedido pode vir duas vezes e não pode somar duas vezes no caixa.
    val orders = rawOrders.distinctBy { it.order.id }
    val businessDate = CashierDay.businessDate(nowEpochMs, zone)
    val window = CashierDay.window(businessDate, zone)
    val summary = summarizeOrders(orders.map { it.order }, businessDate, zone)

    val cashier = CashierCardModel(
        orderCount = summary.cashierOrderCount,
        totalText = AdegaMoney.formatShort(summary.cashierTotalCents),
        breakdown = paymentBreakdown(summary),
        soldSummaryLine = buildCashierSoldSummary(orders, businessDate, zone),
    )

    val queue = orders
        .filter { it.order.status.isOpen }
        .sortedWith(
            compareBy<OrderWithItems>(
                { queueRank(it.order.status) },
                { it.order.createdAt },
                { it.order.orderNumber },
                { it.order.id },
            ),
        )

    val closedToday = orders
        .filter { entry ->
            val order = entry.order
            if (order.status.isOpen) return@filter false
            val closedAt = maxOf(
                order.createdAt,
                order.deliveredAt ?: order.createdAt,
                order.cancelledAt ?: order.createdAt,
            )
            closedAt >= window.fromEpochMs && closedAt < window.untilEpochMs
        }
        .sortedWith(
            compareByDescending<OrderWithItems> { it.order.createdAt }
                .thenByDescending { it.order.orderNumber }
                .thenBy { it.order.id },
        )

    return OrdersBoard(
        cashier = cashier,
        newCount = queue.count { it.order.status == OrderStatus.NEW },
        queue = queue,
        closedToday = closedToday,
    )
}

/**
 * Resume os itens vendidos e vazios que voltam nos pedidos que entram no caixa de [businessDate].
 * Sem pedidos no caixa (ou sem itens), devolve `null`.
 */
internal fun buildCashierSoldSummary(
    orders: List<OrderWithItems>,
    businessDate: LocalDate,
    zone: ZoneId,
): String? {
    val window = CashierDay.window(businessDate, zone)
    val cashierOrders = orders.filter { entry ->
        val order = entry.order
        if (!order.status.countsInCashier) return@filter false
        val referenceAt = maxOf(order.createdAt, order.acceptedAt ?: order.createdAt)
        referenceAt >= window.fromEpochMs && referenceAt < window.untilEpochMs
    }
    if (cashierOrders.isEmpty()) return null

    val qtyByProduct = LinkedHashMap<String, Int>()
    var returningEmpties = 0
    for (entry in cashierOrders) {
        for (item in entry.items) {
            val name = itemName(item)
            if (name.isNotEmpty()) {
                qtyByProduct[name] = (qtyByProduct[name] ?: 0) + item.quantity
            }
            if (item.customerBringsDeposit == true) {
                returningEmpties += item.quantity
            }
        }
    }

    val itemsText = joinPortugueseList(
        qtyByProduct.entries
            .sortedByDescending { it.value }
            .map { (name, qty) -> "$qty $name" },
    )
    val emptiesText = when {
        returningEmpties == 1 -> "Volta 1 vazio"
        returningEmpties > 1 -> "Voltam $returningEmpties vazios"
        else -> ""
    }
    return listOf(itemsText, emptiesText)
        .filter { it.isNotEmpty() }
        .joinToString(". ")
        .takeIf { it.isNotEmpty() }
}

/** Agrupa os vasilhames vazios a recolher por tipo: ex. `(1, "1 botijão vazio")` ou `(3, "2 botijões e 1 galão vazios")`. */
internal fun returningContainersSummary(items: List<OrderItem>): Pair<Int, String>? {
    val qtyByKind = HashMap<GoodsKind, Int>()
    for (item in items) {
        if (item.customerBringsDeposit == true) {
            val kind = goodsOf(item.productNameSnapshot, item.variantLabelSnapshot).kind
            qtyByKind[kind] = (qtyByKind[kind] ?: 0) + item.quantity
        }
    }
    val orderedKinds = listOf(GoodsKind.GAS, GoodsKind.WATER, GoodsKind.OTHER)
    val parts = orderedKinds.mapNotNull { kind ->
        val qty = qtyByKind[kind] ?: 0
        if (qty > 0) "$qty ${kind.containerFor(qty)}" else null
    }
    if (parts.isEmpty()) return null
    val total = qtyByKind.values.sum()
    val emptyWord = if (total == 1) "vazio" else "vazios"
    return total to "${joinPortugueseList(parts)} $emptyWord"
}

private fun joinPortugueseList(parts: List<String>): String = when (parts.size) {
    0 -> ""
    1 -> parts[0]
    2 -> "${parts[0]} e ${parts[1]}"
    else -> "${parts.dropLast(1).joinToString(", ")} e ${parts.last()}"
}

private fun queueRank(status: OrderStatus): Int = when (status) {
    OrderStatus.NEW -> 0
    OrderStatus.ACCEPTED -> 1
    OrderStatus.OUT_FOR_DELIVERY -> 2
    OrderStatus.DELIVERED, OrderStatus.CANCELLED -> 3
}

private fun formatClockTime(epochMs: Long, zone: ZoneId): String {
    val zoned = Instant.ofEpochMilli(epochMs).atZone(zone)
    val hour = zoned.hour.toString().padStart(2, '0')
    val minute = zoned.minute.toString().padStart(2, '0')
    return "$hour:$minute"
}

/** "Gás P13"; a embalagem só entra quando a loja deu nome a ela ("Unidade" não diz nada). */
internal fun itemName(item: OrderItem): String {
    val product = item.productNameSnapshot.trim()
    val variant = item.variantLabelSnapshot.trim()
    return if (variant.isEmpty() or (variant == PLAIN_VARIANT_LABEL)) product else "$product $variant".trim()
}

private fun formatCardItemLine(item: OrderItem): String {
    val product = item.productNameSnapshot.trim()
    val base = "${item.quantity} ${itemName(item)}"
    return if (item.customerBringsDeposit == false) {
        val container = goodsOf(product, item.variantLabelSnapshot).kind.container
        "$base com o $container"
    } else {
        base
    }
}

private fun formatCarryItem(item: OrderItem): OrderCarryItem {
    val product = item.productNameSnapshot.trim()
    val title = "${item.quantity} ${itemName(item)}"
    val totalCents = Cents.plus(item.lineTotalCents, item.depositLineTotalCents)
    val priceText = AdegaMoney.format(totalCents)
    val detail = when (item.customerBringsDeposit) {
        false -> {
            val container = goodsOf(product, item.variantLabelSnapshot).kind.container
            "$priceText com o $container"
        }
        true -> "$priceText na troca"
        null -> priceText
    }
    return OrderCarryItem(title = title, priceDetail = detail)
}
