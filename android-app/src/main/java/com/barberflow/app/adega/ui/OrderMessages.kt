package com.barberflow.app.adega.ui

import com.barberflow.app.adega.domain.OrderItem
import com.barberflow.app.adega.domain.OrderWithItems
import com.barberflow.app.adega.domain.PaymentMethod
import com.barberflow.app.adega.domain.goodsOf
import java.time.Instant
import java.time.ZoneId

/**
 * Textos para compartilhar com o entregador e avisar o cliente no WhatsApp, e normalização de
 * telefone para links `wa.me`.
 */
internal object OrderMessages {
    private val WHITESPACE = Regex("\\s+")

    /** Monta a mensagem sem preços por item para enviar ao entregador. */
    fun courierText(order: OrderWithItems, withEmojis: Boolean, zone: ZoneId): String {
        val o = order.order
        val createdTime = formatClockTime(o.createdAt, zone)
        val header = if (withEmojis) {
            "🛵 *ENTREGA · PEDIDO #${o.orderNumber}* ($createdTime)"
        } else {
            "*ENTREGA · PEDIDO #${o.orderNumber}* ($createdTime)"
        }

        val returningContainers = returningContainersSummary(order.items)?.second

        val alerts = buildList {
            if (returningContainers != null) {
                add(
                    if (withEmojis) "🔄 *TRAZER DE VOLTA:* $returningContainers"
                    else "*TRAZER DE VOLTA:* $returningContainers",
                )
            }
            if (o.isNewCustomer) {
                add(if (withEmojis) "🆕 *CLIENTE NOVO*" else "*CLIENTE NOVO*")
            }
            if (o.paymentMethod == PaymentMethod.PIX) {
                add(
                    if (withEmojis) "🏦 *PIX: CONFERIR NO BANCO ANTES DE SAIR*"
                    else "*PIX: CONFERIR NO BANCO ANTES DE SAIR*",
                )
            }
            if (o.paymentMethod == PaymentMethod.CARD) {
                add(if (withEmojis) "💳 *LEVAR MAQUININHA*" else "*LEVAR MAQUININHA*")
            }
            if (o.paymentMethod == PaymentMethod.GAS_VOUCHER) {
                add(
                    if (withEmojis) "🎫 *VALE GÁS DO POVO:* conferir o vale do Gás do Povo antes de entregar"
                    else "*VALE GÁS DO POVO:* conferir o vale do Gás do Povo antes de entregar",
                )
            }
        }

        val customerName = o.customerNameSnapshot.replace("*", "").trim().ifEmpty { "Cliente" }
        val addressText = listOf(o.deliveryAddress.trim(), o.deliveryReference.trim())
            .filter { it.isNotEmpty() }
            .joinToString(", ")
            .replace("*", "")
        val neighborhood = o.neighborhoodName.replace("*", "").trim()

        val deliveryBlock = buildList {
            add("*Cliente:* $customerName")
            if (addressText.isNotEmpty()) add("*Endereço:* $addressText")
            if (neighborhood.isNotEmpty()) add("*Bairro:* $neighborhood")
            if (o.hasLocationPin) {
                add(
                    if (withEmojis) "📍 *Mandou localização: ver na conversa da loja*"
                    else "*Mandou localização: ver na conversa da loja*",
                )
            }
        }

        val itemsBlock = buildList {
            add("*Itens:*")
            for (item in order.items) {
                add(formatCourierItemLine(item))
            }
        }

        val total = AdegaMoney.format(o.totalCents)
        val changeFor = o.cashChangeForCents
        val changeDue = o.changeDueCents
        val collectLine = when (o.paymentMethod) {
            PaymentMethod.PIX -> "R$ 0,00 (Pix: confirmar com a loja se caiu no banco)"
            PaymentMethod.CARD -> "*$total* na *maquininha*"
            PaymentMethod.CASH -> if (changeFor != null) "*$total* em *dinheiro*" else "*$total* em *dinheiro* (sem troco)"
            PaymentMethod.GAS_VOUCHER -> {
                val due = o.dueOnDeliveryCents
                if (due > 0L) {
                    "*${AdegaMoney.format(due)}* (conferir o vale do Gás do Povo antes de entregar)"
                } else {
                    "R$ 0,00 (conferir o vale do Gás do Povo antes de entregar)"
                }
            }
        }
        val paymentBlock = buildList {
            add("*Cobrar na entrega:* $collectLine")
            if (o.paymentMethod == PaymentMethod.CASH && changeFor != null && changeDue != null) {
                add(
                    "*Troco para:* ${AdegaMoney.format(changeFor)} (*levar ${AdegaMoney.format(changeDue)} de troco*)",
                )
            }
        }

        val blocks = buildList {
            add(header)
            if (alerts.isNotEmpty()) add(alerts.joinToString("\n"))
            add(deliveryBlock.joinToString("\n"))
            add(itemsBlock.joinToString("\n"))
            add(paymentBlock.joinToString("\n"))
        }
        return blocks.joinToString("\n\n")
    }

    /** Monta a mensagem de "Avisar cliente" (saiu para entrega; na retirada, pronto para buscar). */
    fun customerDispatchText(order: OrderWithItems, withEmojis: Boolean): String {
        val o = order.order
        val firstName = firstNameOf(o.customerNameSnapshot)
        val namePart = if (firstName.isNotEmpty()) ", $firstName" else ""
        val header = when {
            o.isPickup && withEmojis -> "✅ *Seu pedido #${o.orderNumber} está pronto$namePart! Pode vir buscar na loja.*"
            o.isPickup -> "*Seu pedido #${o.orderNumber} está pronto$namePart! Pode vir buscar na loja.*"
            withEmojis -> "🛵 *Seu pedido #${o.orderNumber} saiu para entrega$namePart!*"
            else -> "*Seu pedido #${o.orderNumber} saiu para entrega$namePart!*"
        }

        val returning = returningContainersSummary(order.items)
        val eta = o.estimatedDeliveryLabel.trim()

        val details = buildList {
            if (!o.isPickup && eta.isNotEmpty()) {
                add("${if (withEmojis) "🕒 " else ""}*Previsão de entrega:* $eta")
            }
            when (o.paymentMethod) {
                PaymentMethod.PIX -> {
                    add("${if (withEmojis) "💰 " else ""}*Total:* ${AdegaMoney.format(o.totalCents)} (Pix)")
                }
                PaymentMethod.CARD -> {
                    val cardLabel = if (o.isPickup) "cartão na retirada" else "cartão na entrega"
                    add("${if (withEmojis) "💰 " else ""}*Total:* ${AdegaMoney.format(o.totalCents)} ($cardLabel)")
                }
                PaymentMethod.CASH -> {
                    add("${if (withEmojis) "💰 " else ""}*Total:* ${AdegaMoney.format(o.totalCents)} (dinheiro)")
                    val changeFor = o.cashChangeForCents
                    val changeDue = o.changeDueCents
                    if (!o.isPickup && changeFor != null && changeDue != null) {
                        add("${if (withEmojis) "💵 " else ""}O entregador leva *${AdegaMoney.format(changeDue)}* de troco (para ${AdegaMoney.format(changeFor)}).")
                    }
                }
                PaymentMethod.GAS_VOUCHER -> {
                    val due = o.dueOnDeliveryCents
                    val paymentDetail = if (due > 0L) {
                        "Vale Gás do Povo + ${AdegaMoney.format(due)} na ${if (o.isPickup) "retirada" else "entrega"}"
                    } else {
                        "Vale Gás do Povo"
                    }
                    add("${if (withEmojis) "💰 " else ""}*Total:* ${AdegaMoney.format(o.totalCents)} ($paymentDetail)")
                    add(
                        "${if (withEmojis) "🎫 " else ""}Tenha o *vale do Gás do Povo* pronto para conferir na ${if (o.isPickup) "retirada" else "entrega"}.",
                    )
                }
            }
            if (returning != null) {
                val (returningQty, containersText) = returning
                if (o.isPickup) {
                    add("${if (withEmojis) "🔄 " else ""}Traga *$containersText* para trocar.")
                } else {
                    val separatedWord = if (returningQty == 1) "separado" else "separados"
                    add(
                        "${if (withEmojis) "🔄 " else ""}Deixe *$containersText* $separatedWord para trocar na entrega.",
                    )
                }
            }
        }

        return "$header\n\n${details.joinToString("\n")}"
    }

    /**
     * Normaliza um telefone para os dígitos aceitos em `https://wa.me/<digits>`.
     * Recusa identificadores não telefônicos (ex.: `@lid`, letras), vazio e comprimentos fora de
     * 10..15 dígitos. Números nacionais sem DDI (10–11 dígitos) recebem prefixo `55`.
     */
    fun waMeDigits(phone: String): String? {
        val cleaned = phone
            .filterNot {
                it == '\u200E' || it == '\u200F' || it == '\uFEFF' ||
                    it in '\u202A'..'\u202E' || it in '\u2066'..'\u2069'
            }
            .replace('\u2010', '-')
            .replace('\u2011', '-')
            .trim { it.isWhitespace() || Character.isSpaceChar(it) }
        if (cleaned.isEmpty()) return null
        if (!cleaned.all {
                it in '0'..'9' || it.isWhitespace() || Character.isSpaceChar(it) ||
                    it == '+' || it == '(' || it == ')' || it == '-' || it == '.'
            }
        ) {
            return null
        }
        if (cleaned.indexOf('+', startIndex = 1) != -1) return null
        val digits = cleaned.filter { it in '0'..'9' }
        // "034 99999-0000": o zero de discagem não existe no wa.me e viraria o número de outra pessoa.
        if (digits.startsWith('0')) return null
        // "+55 034 99999-0000", comum em agenda antiga: o cadastro aceita e mostra "(34) 99999-0000"; aqui sai o zero.
        if (digits.startsWith("550")) {
            val national = digits.drop(3)
            // DDD nunca tem zero: "+55 0800..." não é celular de cliente.
            return if (national.length in 10..11 && '0' !in national.take(2)) "55$national" else null
        }
        // "+55 99999-0000": Brasil sem DDD não é número de ninguém.
        if (cleaned.startsWith('+') && digits.startsWith("55") && digits.length < 12) return null
        return when (digits.length) {
            in 10..11 -> if (cleaned.startsWith('+')) digits else "55$digits"
            in 12..15 -> if (cleaned.startsWith('+') || (digits.length in 12..13 && digits.startsWith("55"))) digits else null
            else -> null
        }
    }

    private fun firstNameOf(raw: String): String =
        raw.replace("*", "").replace("_", "").replace("~", "").trim().split(WHITESPACE, limit = 2).firstOrNull().orEmpty()

    private fun formatClockTime(epochMs: Long, zone: ZoneId): String {
        val zoned = Instant.ofEpochMilli(epochMs).atZone(zone)
        val hour = zoned.hour.toString().padStart(2, '0')
        val minute = zoned.minute.toString().padStart(2, '0')
        return "$hour:$minute"
    }

    private fun formatCourierItemLine(item: OrderItem): String = buildString {
        val product = item.productNameSnapshot.replace("*", "").trim()
        append("• ")
        append(item.quantity)
        append("x ")
        append(itemName(item).replace("*", ""))
        if (item.customerBringsDeposit == false) {
            val container = goodsOf(product, item.variantLabelSnapshot).kind.container
            append(" com o ")
            append(container)
        }
    }
}
