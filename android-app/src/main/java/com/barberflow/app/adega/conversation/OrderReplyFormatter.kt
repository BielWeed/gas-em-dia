package com.barberflow.app.adega.conversation

import com.barberflow.app.adega.domain.CatalogSnapshot
import com.barberflow.app.adega.domain.Cents
import com.barberflow.app.adega.domain.GoodsKind
import com.barberflow.app.adega.domain.OrderStatus
import com.barberflow.app.adega.domain.PICKUP_ADDRESS
import com.barberflow.app.adega.domain.PaymentMethod
import com.barberflow.app.adega.domain.StoreHours
import com.barberflow.app.adega.domain.Temperature
import com.barberflow.app.adega.domain.goodsOf
import com.barberflow.app.conversation.MenuCopy
import com.barberflow.app.conversation.joinBands
import com.barberflow.app.conversation.joinBlocks
import com.barberflow.app.messaging.MAX_OUTBOUND_BODY_LENGTH
import com.barberflow.app.messaging.truncateWithEllipsis

/** Limite de caracteres por linha exibida nos menus numerados e listas de itens (evita mensagens acima de 4096 com nomes longos). */
internal const val MAX_MENU_LINE_LENGTH = 80
/** Limite de caracteres para listas embutidas em uma frase (cascos e aviso de mudança de preço). */
private const val MAX_INLINE_SUMMARY_LENGTH = 300
/** Folga reservada abaixo de [MAX_OUTBOUND_BODY_LENGTH] para manter resumo e opções intactos no WhatsApp. */
private const val OUTBOUND_SUMMARY_MARGIN = 200
private val MENU_LINE_BREAKS = Regex("[\r\n]+")

/** Aviso de privacidade (LGPD): sai na pergunta do nome e, para quem não passou por ela, na da idade. */
internal const val PRIVACY_NOTICE =
    "Usamos seu nome e endereço só para entregar. Para apagar, responda *APAGAR*."

private const val MENU_WELCOME = "Que bom te ver por aqui."
private const val MENU_AFTER_THANKS = "Se quiser mais alguma coisa, é só escolher:"

/** O menu principal sem nenhum outro recado (pedido em andamento, conversa que recomeçou, mídia): outra resposta pode sair no lugar dele. */
internal fun isPlainMenu(body: String): Boolean {
    val blocks = body.split("\n\n")
    // Qualquer recado posto antes empurra a saudação para o segundo bloco.
    return "*Ver produtos*" in body && (MENU_WELCOME in blocks.first() || blocks.getOrNull(1) == MENU_AFTER_THANKS)
}

/**
 * Formata cada [OrderReply] nos textos exatos do roteiro da revenda, nos dois estilos
 * suportados (com emojis decorativos ou sem emojis decorativos, sempre preservando `0️⃣..🔟`).
 * Não acessa banco, relógio ou preferências; entradas de cliente e loja entram literais.
 */
class OrderReplyFormatter(private val withEmojis: Boolean, private val catalog: CatalogSnapshot? = null) {
    private val products = ProductEmojis(catalog)
    private val noItemsHelp = "${prefix("💬 ")}Se precisar de ajuda, responda *4* para falar com a loja."
    private val footerOptionWithMenu = "Responda com o *número* da opção.\n0️⃣ ${prefix("🏠 ")}Menu principal"
    private val footerCategoryWithMenu = "Responda com o *número* da categoria.\nOu só escreva o nome do produto.\n0️⃣ ${prefix("🏠 ")}Menu principal"
    private val footerItemWithMenu = "Responda com o *número* do item.\n0️⃣ ${prefix("🏠 ")}Menu principal"
    private val mainMenuOptions =
        "1️⃣ ${prefix("📖 ")}*Ver produtos*\n2️⃣ ${prefix("🔄 ")}*Repetir último pedido*\n3️⃣ ${prefix("📦 ")}*Meu pedido* (status)\n4️⃣ ${prefix("💬 ")}*Falar com a loja*\n\n" +
            FOOTER_NUMBER_OR_WORDS

    /** Opções que valem no menu principal, onde a conversa fica depois do aviso de pedido em andamento. */
    private val openOrdersLimitOptions = "3️⃣ ${prefix("📦 ")}Ver meu pedido\n4️⃣ ${prefix("💬 ")}Falar com a loja\n0️⃣ ${prefix("🏠 ")}Menu principal"

    /** Formata a mensagem completa pronta para envio no WhatsApp. */
    fun format(reply: OrderReply): String = when (reply) {
        is OrderReply.AskName -> joinBlocks(
            "${prefix("👋 ")}*Oi!* Aqui é a *${safe(reply.storeName)}*.",
            prefix("🔒 ") + PRIVACY_NOTICE,
            options(reply),
        )

        OrderReply.NameBeforeRequest -> joinBlocks("${prefix("😊 ")}Já te atendo!", options(reply))

        OrderReply.NameInvalid -> joinBlocks(
            "${prefix("🤔 ")}*Opa, não peguei seu nome.*",
            "${prefix("📝 ")}Manda só o seu *nome*?",
        )

        is OrderReply.AskAge18 -> joinBlocks(
            "${prefix("😊 ")}Prazer, *${safe(reply.name)}*!",
            if (reply.showPrivacyNotice) prefix("🔒 ") + PRIVACY_NOTICE else "",
            "${prefix("🔞 ")}Para ver bebidas alcoólicas, confirme: você tem *18 anos ou mais*? O documento com foto será conferido na entrega.",
            options(reply),
        )

        is OrderReply.MinorRestricted -> joinBlocks(
            "${prefix("🔞 ")}A venda de bebidas alcoólicas é proibida para menores de 18 anos.",
            "${prefix("🥤 ")}Você pode pedir nossos *itens sem álcool*:",
            options(reply),
        )

        OrderReply.MinorNoItems -> joinBlocks(
            "${prefix("🔞 ")}A venda de bebidas alcoólicas é proibida para menores de 18 anos e no momento não temos itens sem álcool disponíveis.",
            noItemsHelp,
        )

        OrderReply.NoItemsAvailable -> joinBlocks(
            "${prefix("😕 ")}No momento não temos produtos disponíveis.",
            noItemsHelp,
        )

        is OrderReply.MainMenu -> {
            val safeName = safe(reply.name)
            val intro = if (reply.expired) {
                "${prefix("👋 ")}*Oi de novo, $safeName!* Faz um tempinho que a gente não se fala, então começamos do início."
            } else {
                "${prefix("👋 ")}*Oi, $safeName!* $MENU_WELCOME"
            }
            joinBlocks(intro, "O que você deseja?", options(reply))
        }

        is OrderReply.ChooseCategory -> {
            val firstContactName = reply.firstContactName?.takeIf { it.isNotBlank() }
            val header = if (firstContactName != null) {
                "${prefix("😊 ")}Tudo certo, *${safe(firstContactName)}*!"
            } else {
                "${prefix("🍻 ")}*Cardápio — ${safe(reply.storeName)}*"
            }
            val cutoff = reply.alcoholCutoff?.takeIf { it.isNotBlank() }?.let {
                "${prefix("⚠️ ")}A venda de bebidas alcoólicas encerrou às *${safe(it)}*. Ainda temos itens sem álcool disponíveis."
            }.orEmpty()
            joinBlocks(header, cutoff, "Escolha uma categoria:", options(reply))
        }

        is OrderReply.ChooseProduct -> {
            val opts = options(reply)
            val header = when {
                reply.outOfStockItem != null -> formatChooseProductOutOfStockHeader(reply.outOfStockItem, opts.length + 2)
                reply.wholeStore -> joinBlocks(reply.lead, "${prefix("🛒 ")}*O que você precisa?*")
                else -> "${picture(products.ofCategory(reply.categoryName))}*${safe(reply.categoryName)}*"
            }
            joinBlocks(header, opts)
        }

        is OrderReply.ChooseVariant -> {
            val opts = options(reply)
            val header = if (reply.outOfStockItem != null) {
                formatChooseVariantOutOfStockHeader(reply.outOfStockItem, reply.productName, opts.length + 2)
            } else {
                val question = if (reply.variants.any { it.temperature != null }) "qual você quer?" else "qual embalagem?"
                "${picture(products.ofLabel(reply.productName))}*${safe(reply.productName)}* — $question"
            }
            joinBlocks(header, opts)
        }

        is OrderReply.ChooseTemperature -> {
            val title = picture(products.ofLabel(reply.productName)) + productVariantHeader(reply.productName, reply.variantLabel)
            joinBlocks("$title\nGelada ou natural?", options(reply))
        }

        is OrderReply.CartSummary -> formatCartSummary(reply)

        is OrderReply.CartEmptied -> {
            val prompt = "Escolha uma categoria para continuar:"
            val opts = options(reply)
            val restLength = prompt.length + opts.length + 4
            joinBlocks(
                formatCartEmptiedHeader(reply.removedItem, restLength),
                prompt,
                opts,
            )
        }

        is OrderReply.AskQuantity -> {
            val stockSuffix = reply.remainingStock?.let { " (restam $it)" }.orEmpty()
            val header = if (reply.unitPriceCents != null) {
                val offer = OfferLine(
                    label = reply.itemLabel,
                    unitPriceCents = reply.unitPriceCents,
                    hasReturnableDeposit = reply.containerCents != null,
                    depositUnitCents = reply.containerCents ?: 0L,
                )
                if (reply.onlyNaturalNotice) {
                    "${picture(products.ofLabel(reply.itemLabel))}*${safe(reply.itemLabel)}*\n" +
                        "${prefix("⚠️ ")}Agora só temos *natural* — ${Brl.format(reply.unitPriceCents)} cada.$stockSuffix"
                } else {
                    joinBands(priceLines(offer), reply.remainingStock?.let { "${prefix("📦 ")}Restam *$it*." }.orEmpty())
                }
            } else {
                val again = reply.alreadyInOrder?.let { "Seu pedido já tem *$it*. " }.orEmpty()
                val total = if (reply.alreadyInOrder != null) " ao todo" else ""
                "${picture(products.ofLabel(reply.itemLabel))}${again}Quantas unidades de *${safe(reply.itemLabel)}* você quer$total?$stockSuffix"
            }
            joinBlocks(enteredText(reply.entered, reply.swapped), header, options(reply))
        }

        OrderReply.QuantityInvalid -> joinBlocks(
            "${prefix("🤔 ")}*Opa, não entendi a quantidade.*",
            options(reply),
        )

        is OrderReply.QuantityTooHigh -> {
            val unitWord = if (reply.max == 1) "unidade" else "unidades"
            val about = if (reply.item.isEmpty()) "Por aqui o" else "Para *${safe(reply.item)}*, o"
            // Neste passo todo número digitado é QUANTIDADE, então "4" não vira atalho: o caminho é "0" (menu principal) e depois "4".
            joinBlocks(
                "${prefix("⚠️ ")}$about limite é de até *${reply.max} $unitWord* por item. Para quantidades maiores, mande *0* e depois *4* para falar com a loja.",
                stillInOrderText(reply.stillInOrder),
                options(reply),
            )
        }

        is OrderReply.QuantityAboveStock -> joinBlocks(
            "${prefix("⚠️ ")}Só temos *${reply.available}*${if (reply.item.isEmpty()) "" else " de *${safe(reply.item)}*"}. Quantas você quer?",
            stillInOrderText(reply.stillInOrder),
            options(reply),
        )

        is OrderReply.MinOrderNotMet -> formatMinOrderNotMet(reply)

        is OrderReply.RepeatLastOrder -> {
            val orderBlock = joinBands(
                "${prefix("🔄 ")}*Seu último pedido:*",
                cartLines(reply.cart),
                cartTotalLine(reply.cart),
            )
            val addressBlock = "${prefix("🛵 ")}${reply.savedAddress}, ${reply.neighborhood}: ${feeWords(reply.feeCents)}"
            joinBlocks(orderBlock, addressBlock, options(reply))
        }

        is OrderReply.RepeatNoHistory -> joinBlocks(
            "${prefix("😊 ")}Você ainda não pediu por aqui. Bora montar o primeiro!",
            "Escolha uma categoria:",
            options(reply),
        )

        is OrderReply.AskBottleReturn -> joinBlocks(enteredText(reply.entered, reply.swapped), bottleQuestion(reply))

        is OrderReply.AddressChoice -> joinBlocks(
            "${prefix("🛵 ")}*Entregar no mesmo endereço?*\n${reply.savedAddress}, ${reply.neighborhood}\n" +
                if (reply.feeCents == 0L) "Entrega grátis" else "Entrega: ${Brl.format(reply.feeCents)}",
            options(reply),
        )

        is OrderReply.ChooseNeighborhood -> if (reply.afterLocation) {
            joinBlocks(
                "*Localização recebida!*${suffix(" 📍")}",
                "Antes de seguir, escolha o seu *bairro* para calcular a taxa de entrega:",
                options(reply),
            )
        } else {
            val kept = reply.keptAddress?.replace("*", "")
            val question = when {
                kept != null -> "$kept: certo. E *qual é o bairro*?"
                reply.noPickup -> "Por aqui eu só anoto *entrega*. *Qual é o seu bairro?*"
                else -> "*Qual é o seu bairro?*"
            }
            joinBlocks("${prefix("🏘️ ")}$question", options(reply))
        }

        is OrderReply.AskAddressText -> options(reply)

        OrderReply.AddressInvalid -> joinBlocks(
            "${prefix("🤔 ")}*Opa, faltou um pedaço do endereço.*",
            options(reply),
        )

        OrderReply.LocationReceivedAskComplement -> joinBlocks(
            "*Localização recebida!*${suffix(" 📍")} Ela ficou marcada para o entregador ver aqui na conversa.",
            options(reply),
        )

        is OrderReply.LocationNoted -> joinBlocks(
            "*Localização recebida!*${suffix(" 📍")} " +
                if (reply.markedOrder) "Ela ficou marcada para o entregador ver aqui na conversa." else "Vou usar na hora do endereço.",
            reply.currentOptions,
        )

        is OrderReply.ChoosePayment -> {
            val totalLine = reply.totalCents?.let { "${prefix("💰 ")}Total: *${Brl.format(it)}*" }.orEmpty()
            if (reply.pixOnlyNewClient) {
                joinBlocks(
                    "${prefix("💳 ")}*Pagamento — primeiro pedido*",
                    "Para novos clientes, o primeiro pedido é no *Pix* (a chave vai na confirmação e a loja confere no banco " +
                        "antes de ${if (reply.isPickup) "liberar a retirada" else "sair"}).",
                    totalLine,
                    options(reply),
                )
            } else {
                joinBlocks(joinBands("${prefix("💳 ")}*Como você vai pagar?*", totalLine), options(reply))
            }
        }

        is OrderReply.AskChange -> joinBlocks(
            joinBands("${prefix("💵 ")}*Precisa de troco?*", reply.totalCents?.let { "${prefix("💰 ")}Total: *${Brl.format(it)}*" }.orEmpty()),
            options(reply),
        )

        is OrderReply.ChangeTooLow -> joinBlocks(
            "${prefix("⚠️ ")}O valor informado (*${Brl.format(reply.typedCents)}*) é menor ou igual ao total do pedido (*${Brl.format(reply.totalCents)}*).",
            options(reply),
        )

        OrderReply.ChangeInvalid -> joinBlocks(
            "${prefix("🤔 ")}*Opa, não entendi o valor do troco.*",
            options(reply),
        )

        is OrderReply.Review -> joinBlocks(
            "${prefix("📋 ")}*Confira antes de confirmar:*",
            reviewBody(reply),
        )

        is OrderReply.PriceChangedConfirm -> {
            val body = reviewBody(reply.review)
            val fallbackHeader = "${prefix("⚠️ ")}O valor do pedido foi atualizado. Confira o novo resumo antes de confirmar:"
            val cleanedItems = reply.changedItems
                .map { truncateWithEllipsis(safe(cleanMenuPart(it)), MAX_MENU_LINE_LENGTH) }
                .filter { it.isNotBlank() }
            val header = if (cleanedItems.isNotEmpty()) {
                val headerPrefix = "${prefix("⚠️ ")}O preço de *"
                val headerSuffix = "* foi atualizado. Confira o novo resumo antes de confirmar:"
                val remainingBudget = MAX_OUTBOUND_BODY_LENGTH - OUTBOUND_SUMMARY_MARGIN -
                    headerPrefix.length - headerSuffix.length - 2 - body.length
                val itemsBudget = minOf(MAX_INLINE_SUMMARY_LENGTH, remainingBudget)
                if (itemsBudget >= 20) {
                    val summary = summarizeInline(cleanedItems, maxChars = itemsBudget, useAndForLast = true)
                    "$headerPrefix$summary$headerSuffix"
                } else {
                    fallbackHeader
                }
            } else {
                fallbackHeader
            }
            joinBlocks(header, body)
        }

        is OrderReply.StockShortageConfirm -> joinBlocks(
            "${prefix("⚠️ ")}Enquanto você confirmava, outro cliente levou algumas. Agora só tem *${reply.available}*.",
            reviewBody(reply.review),
        )

        is OrderReply.OrderConfirmed -> formatOrderConfirmed(reply)

        is OrderReply.StoreClosed -> storeClosedNotice(reply.openingHours)

        is OrderReply.AlcoholCutoffMidOrder -> formatAlcoholCutoffMidOrder(reply)

        is OrderReply.OpenOrdersLimit -> {
            val first = if (reply.orderNumber != null) {
                "${prefix("📦 ")}Seu pedido *#${reply.orderNumber}* ainda está em andamento."
            } else {
                "${prefix("📦 ")}Seu pedido anterior ainda está em andamento."
            }
            joinBlocks(
                "$first\nComo é seu primeiro pedido com a gente, o próximo fica liberado assim que este for entregue. Para acrescentar algo, fale com a loja:",
                openOrdersLimitOptions,
            )
        }

        is OrderReply.WithOpenOrderNotice -> joinBlocks(
            "${prefix("📦 ")}Você já tem o pedido *#${reply.orderNumber}* em andamento. Este será um *pedido separado*, com entrega própria.",
            format(reply.inner),
        )

        is OrderReply.WithSearchNotice -> {
            // A pergunta já diz o produto: o título da tela de dentro repetiria.
            val asksWhich = reply.notice is SearchNotice.Confirm ||
                reply.notice == SearchNotice.Several || reply.notice == SearchNotice.Maybe
            val listOnly = asksWhich && (reply.inner is OrderReply.ChooseProduct || reply.inner is OrderReply.ChooseVariant)
            joinBlocks(searchNoticeText(reply.notice), if (listOnly) options(reply.inner) else format(reply.inner))
        }

        is OrderReply.WithSmallTalk -> when (reply.inner) {
            // Já começam com "Oi": outra linha repetiria o cumprimento.
            is OrderReply.AskName -> format(reply.inner)
            is OrderReply.MainMenu -> if (reply.kind == SmallTalkKind.GREETING) {
                format(reply.inner)
            } else {
                joinBlocks(smallTalkText(reply.kind), MENU_AFTER_THANKS, options(reply.inner))
            }
            else -> joinBlocks(smallTalkText(reply.kind), format(reply.inner))
        }

        is OrderReply.OrderStatusReply -> formatOrderStatus(reply)

        OrderReply.OrderStatusNone -> joinBlocks(
            "${prefix("🔎 ")}Não achei nenhum pedido seu em andamento.",
            options(reply),
        )

        is OrderReply.OrderStatusNoneClosed -> joinBlocks(
            "${prefix("🔎 ")}Não achei nenhum pedido seu em andamento.",
            storeClosedNotice(reply.openingHours),
        )

        is OrderReply.MediaNotSupported -> joinBlocks(
            "${prefix("🙉 ")}Opa, eu não consigo ouvir áudio nem abrir foto ou figurinha, mas já avisei a loja.",
            // No menu principal o "4" já fala com a loja; nos passos de lista o número é escolha de item: manda voltar com "0" antes.
            // No cadastro e com a loja fechada o "0" não abre o menu: o aviso não promete esse caminho e só repete a pergunta do passo.
            when {
                reply.mainMenu -> "Para montar seu pedido agora, responda com o *número* da opção abaixo:"
                reply.zeroThenFourReachesStore ->
                    "Para montar seu pedido agora, responda com o *número* da opção abaixo (ou mande *0* e depois *4* para falar com alguém):"
                else -> ""
            },
            reply.currentOptions,
        )

        is OrderReply.MediaPixReceipt -> {
            joinBlocks(
                "${prefix("💸 ")}Recebi sua imagem!",
                "A loja vai conferir o *Pix no banco* antes de liberar o pedido *#${reply.orderNumber}*. $TRACK_HINT",
            )
        }

        OrderReply.LgpdConfirm -> joinBlocks(
            "*Apagar seus dados?*",
            "Vamos excluir seu nome, endereço salvo e histórico de atendimento deste aparelho.",
            options(reply),
        )

        is OrderReply.LgpdDeleted -> {
            val openOrderBlock = reply.openOrderNumber?.let {
                "O pedido #$it que já está em andamento segue normalmente até a entrega."
            }.orEmpty()
            joinBlocks(
                "${prefix("🔒 ")}Seus dados foram apagados deste atendimento. Se quiser fazer um novo pedido no futuro, é só mandar uma mensagem por aqui.",
                openOrderBlock,
            )
        }

        is OrderReply.LgpdKept -> joinBlocks(
            "${prefix("🔒 ")}Pronto, não apaguei nada: seus dados continuam guardados.",
            storeClosedNotice(reply.openingHours),
        )

        is OrderReply.WithGreeting -> {
            val hello = if (reply.first) "${prefix("😊 ")}*Prazer, ${safe(reply.name)}!*" else "${prefix("👋 ")}*Oi, ${safe(reply.name)}!*"
            val inner = reply.inner
            // A lista inteira da loja já é a pergunta: cumprimento e pergunta ficam na mesma linha.
            if (inner is OrderReply.ChooseProduct && inner.wholeStore && inner.lead.isEmpty() && inner.outOfStockItem == null) {
                joinBlocks("$hello O que você precisa?", options(inner))
            } else {
                joinBlocks(hello, format(inner))
            }
        }

        is OrderReply.WithSoldOut -> joinBlocks("${prefix("😕 ")}Acabou agorinha: *${safe(reply.items)}*.", format(reply.inner))

        is OrderReply.WithRefused -> joinBlocks("${prefix("⚠️ ")}Não coloquei: *${safe(reply.items)}*.", format(reply.inner))

        is OrderReply.WithPrivacyNotice -> joinBlocks(format(reply.inner), prefix("🔒 ") + PRIVACY_NOTICE)

        is OrderReply.WithSideNote -> {
            // Quem quer cancelar não é recebido com "que bom te ver por aqui".
            val onlyOptions = reply.note is SideNote.OrderStillOn && reply.inner is OrderReply.MainMenu
            joinBlocks(sideNoteText(reply.note, menuNumbers = onlyOptions), if (onlyOptions) options(reply.inner) else format(reply.inner))
        }

        is OrderReply.CreditHandoff -> joinBlocks(
            "${prefix("💬 ")}Isso quem combina é a loja. Já avisei a *${safe(reply.storeName)}* e alguém te responde aqui.",
            if (reply.unplacedOrder) "Seu pedido *ainda não está anotado*." else "",
            "Para voltar ao atendimento automático, mande *0*.",
        )

        is OrderReply.HandoffHuman ->
            "${prefix("💬 ")}Pode deixar! Já avisei a *${safe(reply.storeName)}*. Logo alguém te responde por aqui. " +
                "Se quiser voltar ao atendimento automático, é só mandar o número 0."

        is OrderReply.InvalidInput -> if (reply.givingUp) {
            joinBlocks(
                "${prefix("📝 ")}*Ainda não fiz este pedido.*",
                "Para desistir, responda *0*." +
                    if (reply.hasOpenOrder) "\nPara cancelar um pedido que você já fez, escreva *atendente*." else "",
                "Para continuar com este pedido:\n${reply.currentOptions}",
            )
        } else {
            joinBlocks(
                "${prefix("🤔 ")}*Opa, essa eu não entendi.*",
                reply.currentOptions,
                if (reply.zeroOpensMenu && "0️⃣" !in reply.currentOptions) "Para recomeçar, mande *0*." else "",
            )
        }

        is OrderReply.LoopBreakerHandoff ->
            "${prefix("💬 ")}Desculpa, não estou conseguindo te entender. Já avisei a *${safe(reply.storeName)}*, e alguém continua com você por aqui."
    }

    /**
     * Retorna apenas o bloco de opções e rodapé do passo (`{{current_prompt_options}}`),
     * sem cabeçalho, para reapresentar em `InvalidInput`, `MediaNotSupported` e `LocationNoted`.
     */
    fun options(reply: OrderReply): String = when (reply) {
        is OrderReply.AskName, OrderReply.NameBeforeRequest -> "${prefix("📝 ")}Como posso te chamar? Mande só o seu *nome*."
        OrderReply.NameInvalid -> "${prefix("📝 ")}Manda só o seu *nome*?"
        is OrderReply.AskAge18 -> joinBlocks(
            "1️⃣ ${prefix("✅ ")}*Sim, tenho 18 anos ou mais*\n2️⃣ ${prefix("🚫 ")}*Não, tenho menos de 18*",
            FOOTER_OPTION,
        )

        is OrderReply.MinorRestricted -> joinBlocks(
            numberedLines(reply.categories, picture = products::ofCategory, hasMore = reply.hasMore, hasPrevious = reply.hasPrevious),
            footerCategoryWithMenu,
        )

        OrderReply.MinorNoItems -> noItemsHelp
        OrderReply.NoItemsAvailable -> noItemsHelp
        is OrderReply.MainMenu -> mainMenuOptions
        is OrderReply.ChooseCategory -> joinBlocks(
            numberedLines(reply.categories, picture = products::ofCategory, hasMore = reply.hasMore, hasPrevious = reply.hasPrevious),
            footerCategoryWithMenu,
        )

        is OrderReply.ChooseProduct -> joinBlocks(
            numberedEntries(
                reply.offers.map { offerMenuLine(it, products.ofLabel(it.label, reply.categoryName), bold = reply.wholeStore) },
                hasMore = reply.hasMore,
                hasPrevious = reply.hasPrevious,
                backLabel = when {
                    !reply.hasBack -> null
                    reply.fromSearch -> BACK_TO_PRODUCTS_LABEL
                    reply.wholeStore -> BACK_TO_ORDER_LABEL
                    else -> BACK_TO_CATEGORIES_LABEL
                },
            ),
            if (reply.wholeStore) FOOTER_NUMBER_OR_WORDS else footerItemWithMenu,
        )

        is OrderReply.ChooseVariant -> joinBlocks(
            numberedEntries(
                reply.variants.map { offerMenuLine(it, variantPicture(it, reply.productName)) },
                hasMore = reply.hasMore,
                hasPrevious = reply.hasPrevious,
                backLabel = if (reply.hasBack) BACK_TO_PRODUCTS_LABEL else null,
            ),
            footerOptionWithMenu,
        )

        is OrderReply.ChooseTemperature -> {
            val lines = reply.options.map { opt ->
                val label = when (opt.temperature) {
                    Temperature.COLD -> "Gelada"
                    Temperature.NATURAL, Temperature.NONE -> "Natural"
                }
                MenuLine(label, "— ${Brl.format(opt.unitPriceCents)}", if (opt.temperature == Temperature.COLD) COLD_EMOJI else NATURAL_EMOJI)
            }
            val backLabel = when {
                !reply.hasBack -> null
                reply.backToVariants -> BACK_TO_VARIANTS_LABEL
                else -> BACK_TO_PRODUCTS_LABEL
            }
            joinBlocks(
                numberedEntries(lines, backLabel = backLabel),
                footerOptionWithMenu,
            )
        }

        is OrderReply.CartSummary -> {
            val actions = joinBands(
                "1️⃣ ${prefix("✅ ")}*Só isso*",
                changeQuantityOption(reply.cart),
                "3️⃣ ${prefix("🗑️ ")}*Tirar o último*",
            )
            val categoriesBlock = if (reply.offersFrom4.isNotEmpty()) {
                offersFrom4Block("Quer mais alguma coisa?", reply.offersFrom4, reply.hasMore, reply.hasPrevious)
            } else if (reply.categoriesFrom4.isNotEmpty()) {
                joinBands(
                    "${prefix("➕ ")}*Mais alguma coisa?* Escolha uma categoria ou escreva o nome do produto:",
                    numberedLines(
                        reply.categoriesFrom4,
                        picture = products::ofCategory,
                        startIndex = 4,
                        hasMore = reply.hasMore,
                        hasPrevious = reply.hasPrevious,
                    ),
                )
            } else {
                ""
            }
            joinBlocks(actions, categoriesBlock)
        }

        is OrderReply.CartEmptied -> joinBlocks(
            numberedLines(reply.categories, picture = products::ofCategory, hasMore = reply.hasMore, hasPrevious = reply.hasPrevious),
            footerCategoryWithMenu,
        )

        is OrderReply.AskQuantity -> if (reply.unitPriceCents != null) {
            if (reply.askedPrice) "Quer pedir? Responda *quantos* você quer." else "${prefix("🔢 ")}*Quantos* você quer? Mande só o número."
        } else {
            "${prefix("🔢 ")}Mande só o *número*. Pra deixar como está, mande *voltar*."
        }

        OrderReply.QuantityInvalid ->
            "${prefix("🔢 ")}Mande só o *número* (ex.: *1*, *2*).\nSe mudou de ideia, mande *voltar*."

        is OrderReply.QuantityTooHigh ->
            "${prefix("🔢 ")}Manda outra quantidade, ou *voltar*."

        is OrderReply.QuantityAboveStock ->
            "${prefix("🔢 ")}Manda o número, ou *voltar*."

        is OrderReply.MinOrderNotMet -> {
            val actions = joinBands(
                changeQuantityOption(reply.cart),
                "3️⃣ ${prefix("🗑️ ")}*Tirar o último*",
            )
            val categoriesBlock = if (reply.offersFrom4.isNotEmpty()) {
                offersFrom4Block("Adicione mais um item:", reply.offersFrom4, reply.hasMore, reply.hasPrevious)
            } else if (reply.categoriesFrom4.isNotEmpty()) {
                joinBands(
                    "${prefix("➕ ")}*Adicione mais um item:*",
                    numberedLines(
                        reply.categoriesFrom4,
                        picture = products::ofCategory,
                        startIndex = 4,
                        hasMore = reply.hasMore,
                        hasPrevious = reply.hasPrevious,
                    ),
                )
            } else {
                ""
            }
            joinBlocks(actions, categoriesBlock)
        }

        is OrderReply.RepeatLastOrder ->
            "1️⃣ ${prefix("✅ ")}*Pedir de novo, nesse endereço*\n2️⃣ ${prefix("🏠 ")}*${otherAddressLabel(reply.offersPickup)}*\n" +
                "3️⃣ ${prefix("✏️ ")}*Mudar o pedido*"

        is OrderReply.RepeatNoHistory -> joinBlocks(
            numberedLines(reply.categories, picture = products::ofCategory, hasMore = reply.hasMore, hasPrevious = reply.hasPrevious),
            footerCategoryWithMenu,
        )

        is OrderReply.AskBottleReturn -> bottleOptions(reply)

        is OrderReply.AddressChoice ->
            "1️⃣ ${prefix("✅ ")}*Sim, nesse*\n2️⃣ ${prefix("🏠 ")}*Outro endereço*" +
                if (reply.offersPickup) "\n3️⃣ ${prefix("🏪 ")}*Vou buscar na loja*" else ""

        is OrderReply.ChooseNeighborhood -> {
            // "Outro bairro" (taxa para o resto da cidade) é a última opção da lista, no mesmo formato dos demais.
            val lines = reply.neighborhoods.map {
                if (it.isPickup) {
                    MenuLine("Vou buscar na loja", picture = "🏪")
                } else {
                    MenuLine(it.name, if (it.deliveryFeeCents == 0L) ": entrega grátis" else ": ${Brl.format(it.deliveryFeeCents)}", "🏠")
                }
            }
            // Lista guardada pela versão antiga não tem a opção numerada: a palavra continua valendo.
            val footer = if (reply.hasCityOption || reply.hasStoreOption) "" else "Se o seu não está na lista, escreva *atendente*."
            joinBlocks(
                numberedEntries(
                    lines,
                    hasMore = reply.hasMore,
                    hasPrevious = reply.hasPrevious,
                    backLabel = if (reply.hasStoreOption) "Meu bairro não está aqui" else null,
                    backPicture = "💬 ",
                ),
                footer,
            )
        }

        is OrderReply.AskAddressText ->
            "${prefix("📝 ")}*Qual é ${if (reply.askNeighborhood) "a rua, o número e o bairro" else "a rua e o número"}?*\n" +
                "Se puder, mande um ponto de referência."

        OrderReply.AddressInvalid ->
            "${prefix("📝 ")}Mande a *rua e o número* na mesma mensagem."

        OrderReply.LocationReceivedAskComplement ->
            "${prefix("📝 ")}Agora mande só o *número da casa* e um *ponto de referência*."

        is OrderReply.LocationNoted -> reply.currentOptions

        is OrderReply.ChoosePayment -> if (reply.pixOnlyNewClient) {
            joinBlocks(
                "1️⃣ ${prefix("✅ ")}*Continuar com Pix*",
                "Responda *1* para continuar ou *0* para o menu principal.",
            )
        } else {
            paymentOptionLines(reply.methods)
        }

        is OrderReply.AskChange -> joinBlocks(
            "1️⃣ ${prefix("✅ ")}*Não preciso*",
            "Se precisar, mande com quanto vai pagar (ex.: *${Brl.format(OrderCheckout.suggestBillCents(reply.totalCents ?: 0L))}*).",
        )

        is OrderReply.ChangeTooLow ->
            "${prefix("🔢 ")}Mande um valor maior (ex.: *${Brl.format(reply.suggestedCents)}*) ou *1* para pagar sem troco."

        OrderReply.ChangeInvalid ->
            "${prefix("🔢 ")}Mande só o valor (ex.: *50*, *100*) ou *1* se não precisar de troco."

        is OrderReply.Review ->
            "1️⃣ ${prefix("✅ ")}*Confirmar pedido*\n2️⃣ ${prefix("➕ ")}*Colocar ou mudar item*\n3️⃣ ${prefix("💳 ")}*Mudar pagamento*\n" +
                (if (reply.isPickup) "4️⃣ ${prefix("🛵 ")}*Quero que entregue*" else "4️⃣ ${prefix("🏠 ")}*Mudar endereço*") +
                "\n0️⃣ ${prefix("❌ ")}*Desistir*"

        is OrderReply.PriceChangedConfirm -> options(reply.review)
        is OrderReply.StockShortageConfirm -> options(reply.review)
        // Depois do pedido confirmado a conversa fica onde "3" e "4" valem (ver `menuNumberShortcutsActive`).
        is OrderReply.OrderConfirmed -> "3️⃣ ${prefix("📦 ")}Ver meu pedido\n4️⃣ ${prefix("💬 ")}Falar com a loja"
        is OrderReply.StoreClosed ->
            "${prefix("📝 ")}Quando a gente abrir, é só mandar mensagem aqui que eu anoto seu pedido."

        is OrderReply.AlcoholCutoffMidOrder -> reply.next?.let(::options).orEmpty()
        is OrderReply.OpenOrdersLimit -> openOrdersLimitOptions
        is OrderReply.WithOpenOrderNotice -> options(reply.inner)
        is OrderReply.WithSearchNotice -> options(reply.inner)
        is OrderReply.WithSmallTalk -> options(reply.inner)
        is OrderReply.WithGreeting -> options(reply.inner)
        is OrderReply.WithPrivacyNotice -> options(reply.inner)
        is OrderReply.WithSoldOut -> options(reply.inner)
        is OrderReply.WithRefused -> options(reply.inner)
        is OrderReply.WithSideNote -> options(reply.inner)
        is OrderReply.CreditHandoff -> ""

        is OrderReply.OrderStatusReply -> statusHint(reply)
        OrderReply.OrderStatusNone -> mainMenuOptions
        is OrderReply.OrderStatusNoneClosed -> ""
        is OrderReply.MediaNotSupported -> reply.currentOptions
        is OrderReply.MediaPixReceipt -> prefix("📦 ") + TRACK_HINT
        OrderReply.LgpdConfirm -> joinBlocks(
            "1️⃣ ${prefix("🗑️ ")}*Sim, apagar meus dados*\n2️⃣ ${prefix("❌ ")}*Cancelar*",
            FOOTER_OPTION,
        )

        is OrderReply.LgpdDeleted -> ""
        is OrderReply.LgpdKept -> ""
        is OrderReply.HandoffHuman -> ""
        is OrderReply.InvalidInput -> reply.currentOptions
        is OrderReply.LoopBreakerHandoff -> ""
    }

    private fun formatCartSummary(reply: OrderReply.CartSummary): String {
        val cartTitle = when (reply.variant) {
            CartVariant.NORMAL -> "${prefix("🛒 ")}*Seu pedido:*"
            CartVariant.REPEAT_PARTIAL -> "${prefix("🛒 ")}*Seu pedido ficou assim:*"
            CartVariant.OUT_OF_STOCK_CONFIRM, CartVariant.CUTOFF -> "${prefix("🛒 ")}*Seu pedido agora:*"
        }
        val cartBlock = joinBands(
            cartTitle,
            cartLines(reply.cart),
            cartTotalLine(reply.cart),
            minOrderNotice(reply.minOrderCents, reply.minOrderMissingCents),
        )
        val opts = options(reply)
        val header = when (reply.variant) {
            CartVariant.NORMAL, CartVariant.CUTOFF ->
                if (reply.feedback.isNotBlank()) "${feedbackPicture(reply.feedback)}*${safe(reply.feedback)}*" else ""

            CartVariant.REPEAT_PARTIAL -> joinBands(
                "${prefix("⚠️ ")}Alguns itens do seu último pedido não estão disponíveis agora, então tirei:",
                bullets(reply.removedItems),
                if (reply.feedback.isNotBlank()) "${feedbackPicture(reply.feedback)}*${safe(reply.feedback)}*" else "",
            )

            CartVariant.OUT_OF_STOCK_CONFIRM -> {
                val restLength = cartBlock.length + opts.length + 4
                formatOutOfStockConfirmHeader(reply.removedItems, restLength)
            }
        }
        return joinBlocks(header, cartBlock, opts)
    }

    private fun formatChooseProductOutOfStockHeader(outOfStockItem: String, restLength: Int): String {
        val fallback = "${prefix("😕 ")}Um item acabou agorinha. Olha o que ainda tem:"
        val cleaned = safe(cleanMenuPart(outOfStockItem)).trim()
        if (cleaned.isEmpty()) return fallback
        val headerPrefix = "${prefix("😕 ")}*"
        val headerSuffix = "* acabou agorinha. Olha o que ainda tem:"
        val remainingBudget = MAX_OUTBOUND_BODY_LENGTH - OUTBOUND_SUMMARY_MARGIN -
            headerPrefix.length - headerSuffix.length - restLength
        val itemBudget = minOf(MAX_MENU_LINE_LENGTH, remainingBudget)
        if (itemBudget < 2) return fallback
        return "$headerPrefix${truncateWithEllipsis(cleaned, itemBudget)}$headerSuffix"
    }

    private fun formatChooseVariantOutOfStockHeader(
        outOfStockItem: String,
        productName: String,
        restLength: Int,
    ): String {
        val cleanedProduct = safe(cleanMenuPart(productName)).trim()
        val cleanedItem = safe(cleanMenuPart(outOfStockItem)).trim()
        if (cleanedItem.isEmpty() || cleanedProduct.isEmpty()) {
            if (cleanedProduct.isNotEmpty()) {
                val basePrefix = "${prefix("😕 ")}Um item acabou agorinha. Olha o que ainda tem de *"
                val baseSuffix = "*:"
                val pBudget = minOf(
                    MAX_MENU_LINE_LENGTH,
                    MAX_OUTBOUND_BODY_LENGTH - OUTBOUND_SUMMARY_MARGIN -
                        basePrefix.length - baseSuffix.length - restLength,
                )
                if (pBudget >= 2) {
                    return "$basePrefix${truncateWithEllipsis(cleanedProduct, pBudget)}$baseSuffix"
                }
            }
            return "${prefix("😕 ")}Um item acabou agorinha. Olha o que ainda tem:"
        }
        val headerPrefix = "${prefix("😕 ")}*"
        val headerMid = "* acabou agorinha. Olha o que ainda tem de *"
        val headerSuffix = "*:"
        val remainingBudget = MAX_OUTBOUND_BODY_LENGTH - OUTBOUND_SUMMARY_MARGIN -
            headerPrefix.length - headerMid.length - headerSuffix.length - restLength
        val pBudget = minOf(MAX_MENU_LINE_LENGTH, (remainingBudget / 2).coerceAtLeast(0))
        val iBudget = minOf(MAX_MENU_LINE_LENGTH, remainingBudget - minOf(cleanedProduct.length, pBudget))
        if (pBudget < 2 || iBudget < 2) {
            return "${prefix("😕 ")}Um item acabou agorinha. Olha o que ainda tem:"
        }
        val finalProduct = truncateWithEllipsis(cleanedProduct, pBudget)
        val finalItem = truncateWithEllipsis(cleanedItem, iBudget)
        return "$headerPrefix$finalItem$headerMid$finalProduct$headerSuffix"
    }

    private fun formatCartEmptiedHeader(removedItem: String, restLength: Int): String {
        val fallback = "${prefix("🗑️ ")}O item saiu e seu pedido ficou vazio."
        val cleaned = safe(cleanMenuPart(removedItem)).trim()
        if (cleaned.isEmpty()) return fallback
        val headerPrefix = "${prefix("🗑️ ")}*"
        val headerSuffix = "* saiu e seu pedido ficou vazio."
        val remainingBudget = MAX_OUTBOUND_BODY_LENGTH - OUTBOUND_SUMMARY_MARGIN -
            headerPrefix.length - headerSuffix.length - restLength
        val itemsBudget = minOf(MAX_INLINE_SUMMARY_LENGTH, remainingBudget)
        if (itemsBudget < 20) return fallback
        val parts = cleaned.split(", ")
            .map { truncateWithEllipsis(it.trim(), MAX_MENU_LINE_LENGTH) }
            .filter { it.isNotBlank() }
        if (parts.isEmpty()) return fallback
        val summary = when {
            parts.size == 1 -> truncateWithEllipsis(parts[0], itemsBudget)
            cleaned.length <= itemsBudget -> cleaned
            else -> summarizeInline(parts, maxChars = itemsBudget, useAndForLast = true)
        }
        return "$headerPrefix$summary$headerSuffix"
    }

    private fun formatOutOfStockConfirmHeader(removedItems: List<String>, restLength: Int): String {
        val fallback = if (removedItems.size == 1) {
            "${prefix("⚠️ ")}Um item ficou em falta e saiu do seu pedido."
        } else {
            "${prefix("⚠️ ")}Alguns itens ficaram em falta e saíram do seu pedido."
        }
        val cleaned = removedItems
            .map { truncateWithEllipsis(safe(cleanMenuPart(it)).trim(), MAX_MENU_LINE_LENGTH) }
            .filter { it.isNotBlank() }
        if (cleaned.isEmpty()) return fallback
        val headerPrefix = "${prefix("⚠️ ")}*"
        val headerSuffix = "* ficou em falta e saiu do seu pedido."
        val remainingBudget = MAX_OUTBOUND_BODY_LENGTH - OUTBOUND_SUMMARY_MARGIN -
            headerPrefix.length - headerSuffix.length - restLength
        val itemsBudget = minOf(MAX_INLINE_SUMMARY_LENGTH, remainingBudget)
        if (itemsBudget < 20) return fallback
        val summary = summarizeInline(cleaned, maxChars = itemsBudget, useAndForLast = true)
        return "$headerPrefix$summary$headerSuffix"
    }

    private fun formatMinOrderNotMet(reply: OrderReply.MinOrderNotMet): String {
        val min = Brl.format(reply.minOrderCents)
        val missing = Brl.format(reply.missingCents)
        val header = if (withEmojis) {
            "⚠️ O pedido mínimo é *$min*. Faltam *$missing* para fechar."
        } else {
            "*Pedido mínimo: $min.* Faltam *$missing* para fechar."
        }
        val cartBlock = joinBands("${prefix("🛒 ")}*Seu pedido:*", cartLines(reply.cart), cartTotalLine(reply.cart))
        return joinBlocks(header, cartBlock, options(reply))
    }

    private fun reviewBody(reply: OrderReply.Review): String = joinBlocks(
        joinBands(
            cartLines(reply.cart, inReview = true),
            emptiesPhrase(reply.cart)?.let { "${prefix("♻️ ")}Você entrega $it" }.orEmpty(),
            if (reply.isPickup) "${prefix("🏪 ")}Você busca na loja" else "${prefix("🛵 ")}${reply.addressDisplay}: ${feeWords(reply.deliveryFeeCents)}",
            picture(paymentPicture(reply.paymentMethod)) + paymentLine(reply),
            // A previsão da loja é de ENTREGA: para quem vem buscar ela prometeria um horário que ninguém calculou.
            if (reply.isPickup || reply.eta.isBlank()) "" else "${prefix("🕒 ")}Prazo de entrega: ${reply.eta}",
            alcoholNotice(reply.containsAlcohol, reply.isPickup),
            "${prefix("💰 ")}*Total: ${Brl.format(reply.totalCents)}*",
            dueLine(reply.paymentMethod, reply.totalCents - reply.voucherCents),
        ),
        options(reply),
    )

    private fun paymentLine(reply: OrderReply.Review): String = when (reply.paymentMethod) {
        PaymentMethod.PIX -> "Pix (a chave vai na confirmação)"
        PaymentMethod.CARD -> "Cartão na maquininha"
        PaymentMethod.CASH -> {
            val change = (reply.cashChangeForCents ?: 0L) - reply.totalCents
            when {
                change <= 0L -> "Dinheiro, sem troco"
                reply.isPickup -> "Dinheiro. Troco de ${Brl.format(change)}"
                else -> "Dinheiro. Levamos ${Brl.format(change)} de troco"
            }
        }
        PaymentMethod.GAS_VOUCHER -> "Vale Gás do Povo paga ${Brl.format(reply.voucherCents)}"
    }

    /** Com o vale, o que ainda falta o cliente pagar. */
    private fun dueLine(method: PaymentMethod, dueCents: Long): String = when {
        method != PaymentMethod.GAS_VOUCHER -> ""
        dueCents > 0L -> "${prefix("💵 ")}*Falta você pagar: ${Brl.format(dueCents)}*"
        else -> "${prefix("✅ ")}*O vale paga tudo*"
    }

    private fun formatOrderConfirmed(reply: OrderReply.OrderConfirmed): String {
        val empties = emptiesPhrase(reply.cart)
        val steps = joinBands(
            when {
                reply.isPickup -> "${prefix("🏪 ")}Você busca na loja."
                reply.eta.isBlank() -> ""
                else -> "${prefix("🛵 ")}Chega em ${reply.eta}."
            },
            when {
                empties == null -> ""
                reply.isPickup -> "${prefix("♻️ ")}Traga $empties."
                empties.startsWith("1 ") -> "${prefix("♻️ ")}Deixe o ${empties.removePrefix("1 ")} separado."
                else -> "${prefix("♻️ ")}Deixe separado: $empties."
            },
        )
        val pixBlock = if (reply.paymentMethod == PaymentMethod.PIX && !reply.pixKey.isNullOrBlank()) {
            val cleanKey = reply.pixKey.trim()
            val formattedKey = if ("```" !in cleanKey) "```$cleanKey```" else cleanKey
            val holderSuffix = reply.pixHolder?.let { safe(it).trim() }?.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()
            "${prefix("💠 ")}*Pix de ${Brl.format(reply.totalCents)}*$holderSuffix\n$formattedKey\n" +
                "Mande o comprovante aqui. A loja confere no banco antes de ${if (reply.isPickup) "liberar" else "sair"}."
        } else {
            ""
        }
        val voucherBlock = if (reply.paymentMethod == PaymentMethod.GAS_VOUCHER) {
            joinBands(dueLine(reply.paymentMethod, reply.totalCents - reply.voucherCents), "${prefix("🎫 ")}${if (reply.isPickup) "Na retirada" else "Na entrega"}, $VOUCHER_DOCUMENTS")
        } else {
            ""
        }
        return joinBlocks(
            "${prefix("✅ ")}*Pedido #${reply.orderNumber} anotado!*",
            steps,
            pixBlock,
            voucherBlock,
            alcoholNotice(reply.containsAlcohol, reply.isPickup),
            options(reply),
        )
    }

    /** "1 botijão vazio", "2 botijões e 1 galão vazios"; `null` = nada na troca. */
    private fun emptiesPhrase(cart: List<CartLine>): String? {
        val byKind = cart.filter { it.customerBringsDeposit == true }.groupBy { it.kind }.mapValues { (_, lines) -> lines.sumOf { it.quantity } }
        if (byKind.isEmpty()) return null
        val parts = GoodsKind.entries.mapNotNull { kind -> byKind[kind]?.let { "$it ${kind.containerFor(it)}" } }
        return "${joinInline(parts)} ${if (byKind.values.sum() == 1) "vazio" else "vazios"}"
    }

    /** Preço na troca e com o vasilhame, para quem ainda não disse se tem o vazio. */
    private fun priceLines(offer: OfferLine): String {
        val container = goodsOf(offer.label).kind.container
        val title = "${picture(products.ofLabel(offer.label))}*${safe(offer.label)}*${noteOf(offer.label)}"
        val price = Brl.format(offer.unitPriceCents)
        return when {
            !offer.hasReturnableDeposit -> "$title\n${prefix("💰 ")}*$price* cada"
            offer.depositUnitCents == 0L -> "$title\n${prefix("♻️ ")}Só na troca do vazio: *$price*"
            else -> "$title\n${prefix("♻️ ")}Trocando o vazio: *$price*\n" +
                "${prefix("🆕 ")}Com o $container: *${Brl.format(offer.unitPriceCents + offer.depositUnitCents)}*"
        }
    }

    /** " (cozinha)": a descrição curta que a loja deu ao produto. */
    private fun noteOf(label: String): String {
        val description = catalog?.products?.firstOrNull { it.name == label }?.description?.trim().orEmpty()
        val note = safe(cleanMenuPart(description))
        return if (note.isEmpty() || note.length > MAX_NOTE_LENGTH || label.contains(note, ignoreCase = true)) "" else " ($note)"
    }

    private fun bottleQuestion(reply: OrderReply.AskBottleReturn): String {
        val line = reply.line
        val containers = "${line.kind.containerFor(line.quantity)} ${if (line.quantity == 1) "vazio" else "vazios"}"
        val title = "${picture(products.ofProduct(line.productId, line.productName))}*${quantityPrefix(line.quantity)}${safe(cleanMenuPart(line.label))}*" +
            "${noteOf(line.productName)}, ${Brl.format(line.lineTotalCents)}"
        if (reply.askingCount) {
            return joinBlocks(title, if (line.depositUnitCents == 0L) "Este a gente só vende na troca." else "", options(reply))
        }
        val question = if (line.quantity == 1) {
            "${prefix("♻️ ")}Você tem o *$containers* para trocar?"
        } else {
            "${prefix("♻️ ")}Você tem os *${line.quantity} $containers* para trocar?"
        }
        return joinBlocks(
            title,
            joinBands(
                question,
                if (line.kind == GoodsKind.GAS) "Pode ser de qualquer marca." else "",
                if (line.depositUnitCents == 0L) "Este a gente só vende na troca." else "",
            ),
            options(reply),
        )
    }

    private fun bottleOptions(reply: OrderReply.AskBottleReturn): String {
        val line = reply.line
        val n = line.quantity
        val exchangeOnly = line.depositUnitCents == 0L
        fun priceBuying(count: Int) = Brl.format(line.lineTotalCents + line.depositUnitCents * count)
        if (reply.askingCount) {
            return "${prefix("🔢 ")}Quantos *${line.kind.containers} vazios* você tem para trocar? Mande só o número, até *$n*.\n" +
                "Se não tem nenhum, mande *0*: ${if (exchangeOnly) "sai do pedido" else "fica ${priceBuying(n)}"}."
        }
        val none = if (exchangeOnly) {
            "${prefix("🗑️ ")}*Não tenho*: tirar do pedido"
        } else if (n == 1) {
            "${prefix("🆕 ")}*Não tenho*: com o ${line.kind.container} fica ${priceBuying(1)}"
        } else {
            "${prefix("🆕 ")}*Não tenho*: fica ${priceBuying(n)}"
        }
        if (n == 1) return "1️⃣ ${prefix("✅ ")}*Sim, tenho*\n2️⃣ $none"
        val some = if (exchangeOnly) "*Tenho só 1*: tirar o outro" else "*Tenho só 1*: fica ${priceBuying(1)}"
        return "1️⃣ ${prefix("🔢 ")}$some\n2️⃣ ${prefix("✅ ")}*Tenho os $n*\n3️⃣ $none"
    }

    private fun offersFrom4Block(title: String, offers: List<OfferLine>, hasMore: Boolean, hasPrevious: Boolean): String = joinBands(
        "${prefix("➕ ")}*$title*",
        numberedEntries(
            offers.map { offerMenuLine(it, products.ofLabel(it.label), withNote = false) },
            startIndex = 4,
            hasMore = hasMore,
            hasPrevious = hasPrevious,
        ),
    )

    private fun stillInOrderText(item: String): String = if (item.isEmpty()) "" else "${prefix("🛒 ")}Seu pedido continua com *${safe(item)}*."

    private fun enteredText(items: List<String>, swapped: String): String {
        val entered = items.joinToString(", ") { safe(it) }
        return when {
            items.isEmpty() -> ""
            swapped.isNotEmpty() -> "${prefix("🔁 ")}Troquei *${safe(swapped)}* por *$entered*."
            else -> "${prefix("➕ ")}Ficou no pedido: *$entered*."
        }
    }

    private fun sideNoteText(note: SideNote, menuNumbers: Boolean = false): String = when (note) {
        is SideNote.Price -> priceLines(note.offer)
        is SideNote.OrderStillOn -> {
            val numbers = note.orderNumbers.joinToString(", ") { "*#$it*" }
            val still = if (note.orderNumbers.size == 1) "Seu pedido $numbers continua valendo." else "Seus pedidos $numbers continuam valendo."
            "${prefix("📦 ")}$still\n${prefix("💬 ")}Para cancelar, ${if (menuNumbers) "responda *4*" else "escreva *atendente*"}."
        }
        is SideNote.Voucher -> if (note.accepted && note.firstOrderOnPix) {
            "${prefix("🎫 ")}O *primeiro pedido* é só no *Pix*. A partir do segundo, a gente aceita o vale Gás do Povo."
        } else if (note.accepted) {
            "${prefix("🎫 ")}*Aceitamos!* O vale paga a troca de *1 Gás P13*.\n${prefix("🛵 ")}A taxa de entrega, se tiver, é à parte.\n\nNa entrega, $VOUCHER_DOCUMENTS"
        } else {
            "${prefix("🎫 ")}Por aqui a gente *não aceita* o vale Gás do Povo."
        }
        is SideNote.DeliveryTime -> if (note.label.isBlank()) {
            "${prefix("🛵 ")}O prazo de entrega quem confirma é a loja. Para falar com ela, escreva *atendente*."
        } else {
            "${prefix("🛵 ")}A entrega chega em *${note.label}* depois do pedido."
        }
    }

    private fun feeWords(feeCents: Long): String = if (feeCents == 0L) "grátis" else Brl.format(feeCents)

    private fun cartTotalLine(cart: List<CartLine>): String =
        "${prefix("💰 ")}*${Brl.format(Cents.sum(cart.map { it.totalWithDepositCents }))}*"

    private fun formatAlcoholCutoffMidOrder(reply: OrderReply.AlcoholCutoffMidOrder): String {
        val header = joinBands(
            "${prefix("⚠️ ")}A venda de bebidas alcoólicas encerrou às *${safe(reply.cutoff)}*, então estes itens foram retirados do seu carrinho:",
            bullets(reply.removed),
        )
        val nextBody = when (val next = reply.next) {
            null -> "${prefix("🕒 ")}Atendimento de bebidas encerrado por hoje."
            is OrderReply.ChooseCategory -> joinBlocks(
                "${prefix("🥤 ")}No momento não há outros itens no carrinho. Se quiser ver itens sem álcool, escolha uma categoria abaixo:",
                options(next),
            )

            else -> format(next)
        }
        return joinBlocks(header, nextBody)
    }

    private fun formatOrderStatus(reply: OrderReply.OrderStatusReply): String {
        val hint = statusHint(reply)
        val primary = OrderStatusLine(
            orderNumber = reply.orderNumber,
            status = reply.status,
            paymentMethod = reply.paymentMethod,
            totalCents = reply.totalCents,
            eta = reply.eta,
            deliveredAt = reply.deliveredAt,
            isPickup = reply.isPickup,
            placedAt = reply.placedAt,
            dispatchedAt = reply.dispatchedAt,
        )
        if (reply.others.isEmpty()) return joinBlocks(formatStatusBlock(primary, reply.menuShortcuts), hint)
        val all = listOf(primary) + reply.others
        val header = "${prefix("📦 ")}Você tem *${all.size + reply.hiddenCount} pedidos* em andamento:"
        val blocks = all.map { formatStatusBlock(it, reply.menuShortcuts) }
        if (reply.hiddenCount > 0) {
            // "4" só fala com a loja onde a conversa fica no menu principal; num passo de lista o número é escolha de item,
            // então o caminho é "0" (volta ao menu principal) e depois "4" — mas só onde o "0" abre o menu (`menuHint`).
            // Com a loja fechada ou no cadastro ele não abre: o texto não promete esse caminho.
            val help = when {
                reply.menuShortcuts -> " (responda *4*)"
                reply.menuHint -> " (mande *0* e depois *4*)"
                else -> ""
            }
            val more = "e mais ${reply.hiddenCount} em andamento — para ver os outros, fale com a loja$help."
            return joinBlocks(header, *blocks.toTypedArray(), more, hint)
        }
        return joinBlocks(header, *blocks.toTypedArray(), hint)
    }

    private fun formatStatusBlock(line: OrderStatusLine, menuShortcuts: Boolean): String {
        val (label, detail) = statusLabelAndDetail(line, menuShortcuts)
        return joinBands("${picture(statusPicture(line))}*Pedido #${line.orderNumber}: $label.*", detail)
    }

    private fun statusHint(reply: OrderReply.OrderStatusReply): String = when {
        reply.resumeHint && reply.menuHint -> RESUME_HINT
        reply.resumeHint -> RESUME_HINT_NO_MENU
        reply.menuHint -> STATUS_BACK_HINT
        else -> ""
    }

    private fun statusLabelAndDetail(line: OrderStatusLine, menuShortcuts: Boolean): Pair<String, String> = when (line.status) {
        OrderStatus.NEW -> {
            val detail = if (line.paymentMethod == PaymentMethod.PIX) {
                "A loja confere o Pix no banco e já confirma."
            } else {
                "A loja ainda vai confirmar."
            }
            // Quem pergunta "quanto tempo?" ouve o prazo da loja, contado da hora do pedido.
            val eta = if (line.isPickup || line.eta.isBlank() || line.placedAt == null) "" else "Prazo: ${line.eta} a partir das ${line.placedAt}."
            "recebido" to joinBands(detail, eta)
        }

        OrderStatus.ACCEPTED ->
            "confirmado" to when {
                line.isPickup -> "Estamos separando."
                line.eta.isBlank() -> "Estamos separando para entregar."
                // O prazo conta do pedido, não de agora: sem a hora, "30 a 45 min" recomeçaria a cada pergunta.
                line.placedAt != null -> "Prazo: ${line.eta} a partir das ${line.placedAt}."
                else -> "Prazo: ${line.eta} depois do pedido."
            }

        OrderStatus.OUT_FOR_DELIVERY -> if (line.isPickup) {
            "pronto para retirada" to "Pode vir buscar na loja."
        } else {
            "saiu para entrega" to (line.dispatchedAt?.let { "Saiu às $it." } ?: "Já está a caminho.")
        }

        OrderStatus.DELIVERED -> {
            val detail = if (!line.deliveredAt.isNullOrBlank()) {
                "Entregue às ${line.deliveredAt}."
            } else {
                ""
            }
            "entregue" to detail
        }

        OrderStatus.CANCELLED -> {
            // "4" só fala com a loja onde a conversa fica no menu principal; num passo de lista o número é escolha de item,
            // então o caminho é "0" (volta ao menu principal) e depois "4".
            val help = if (menuShortcuts) "responda *4* para falar com a loja" else "mande *0* e depois *4* para falar com a loja"
            "cancelado" to "Se precisar de ajuda, $help."
        }
    }

    /** Aviso de loja fechada com o horário de funcionamento; o mesmo texto de [OrderReply.StoreClosed]. */
    private fun storeClosedNotice(openingHours: String): String {
        val hoursBlock = if (openingHours.isNotBlank()) "${prefix("🗓️ ")}*Horário de funcionamento:* $openingHours" else ""
        return joinBlocks(
            "${prefix("🕒 ")}*Agora estamos fechados.*",
            hoursBlock,
            "${prefix("📝 ")}Quando a gente abrir, é só mandar mensagem aqui que eu anoto seu pedido.",
        )
    }

    private fun prefix(emoji: String): String = if (withEmojis) emoji else ""

    /** [emoji] vazio = o nome que a loja escreveu já tem o dela. */
    private fun picture(emoji: String): String = if (emoji.isEmpty()) "" else prefix("$emoji ")

    private fun variantPicture(offer: OfferLine, productName: String): String = when (offer.temperature) {
        Temperature.COLD -> COLD_EMOJI
        Temperature.NATURAL -> NATURAL_EMOJI
        Temperature.NONE, null -> products.ofLabel(productName)
    }

    private fun paymentPicture(method: PaymentMethod): String = when (method) {
        PaymentMethod.PIX -> "💠"
        PaymentMethod.CARD -> "💳"
        PaymentMethod.CASH -> "💵"
        PaymentMethod.GAS_VOUCHER -> "🎫"
    }

    /** Pedido cancelado sai sem enfeite: é notícia ruim. */
    private fun statusPicture(line: OrderStatusLine): String = when (line.status) {
        OrderStatus.NEW -> "🕒"
        OrderStatus.ACCEPTED -> "📦"
        OrderStatus.OUT_FOR_DELIVERY -> if (line.isPickup) "🏪" else "🛵"
        OrderStatus.DELIVERED -> "✅"
        OrderStatus.CANCELLED -> ""
    }

    private fun feedbackPicture(feedback: String): String = when {
        feedback.startsWith("Anotado") || feedback.startsWith("Quantidade atualizada") || feedback.startsWith("Seu último pedido") -> prefix("✅ ")
        feedback.startsWith("Tirei") -> prefix("🗑️ ")
        else -> prefix("⚠️ ")
    }


    private fun suffix(emoji: String): String = if (withEmojis) emoji else ""

    private fun safe(s: String): String = s.replace("*", "").replace("_", "").replace("~", "")

    private fun productVariantHeader(productName: String, variantLabel: String): String {
        val cleanProduct = safe(productName)
        val cleanVariant = safe(variantLabel)
        return if (cleanVariant.isBlank()) "*$cleanProduct*" else "*$cleanProduct · $cleanVariant*"
    }

    private data class MenuLine(val label: String, val detail: String = "", val picture: String = "", val bold: Boolean = false)

    private fun cleanMenuPart(value: String): String = MENU_LINE_BREAKS.replace(value, " ")

    private fun formatMenuEntry(label: String, detail: String, maxLength: Int): String {
        val cleanLabel = cleanMenuPart(label)
        val cleanDetail = cleanMenuPart(detail)
        if (cleanDetail.isBlank()) return truncateWithEllipsis(cleanLabel, maxLength)
        val suffix = if (cleanDetail[0] in ",: ") cleanDetail else " $cleanDetail"
        val labelBudget = maxLength - suffix.length
        return if (labelBudget >= 2) {
            "${truncateWithEllipsis(cleanLabel, labelBudget)}$suffix"
        } else {
            truncateWithEllipsis("$cleanLabel$suffix", maxLength)
        }
    }

    private fun offerMenuLine(offer: OfferLine, picture: String, bold: Boolean = false, withNote: Boolean = true): MenuLine {
        val price = if (offer.fromPrice) {
            "a partir de ${Brl.format(offer.unitPriceCents)}"
        } else {
            Brl.format(offer.unitPriceCents)
        }
        // A temperatura vai com o preço, na parte que nunca é cortada: nome comprido não pode esconder a escolha.
        val temperature = when (offer.temperature) {
            Temperature.COLD -> " · gelada"
            Temperature.NATURAL -> " · natural"
            Temperature.NONE, null -> ""
        }
        val note = if (withNote) noteOf(offer.label) else ""
        return MenuLine(if (bold) safe(offer.label) else offer.label, "$note$temperature, $price", picture, bold)
    }

    /** O vasilhame comprado entra no preço da linha. No resumo ([inReview]) a troca tem linha própria. */
    private fun cartLines(cart: List<CartLine>, inReview: Boolean = false): String = cart.joinToString("\n") { line ->
        val prefix = "${picture(products.ofProduct(line.productId, line.productName)).ifEmpty { "• " }}${quantityPrefix(line.quantity)}"
        val available = (MAX_MENU_LINE_LENGTH - prefix.length).coerceAtLeast(1)
        val container = when (line.customerBringsDeposit) {
            true -> if (inReview) "" else " na troca"
            false -> if (line.quantity == 1) " com o ${line.kind.container}" else " com os ${line.kind.containers}"
            null -> ""
        }
        "$prefix${formatMenuEntry(line.label, "$container, ${Brl.format(line.totalWithDepositCents)}", available)}"
    }

    private fun changeQuantityOption(cart: List<CartLine>): String {
        val shortName = cleanMenuPart(cart.lastOrNull()?.productName.orEmpty())
        val option = "2️⃣ ${prefix("✏️ ")}*Mudar quantidade*"
        // Com um produto só não há dúvida de qual é.
        if (shortName.isEmpty() || cart.distinctBy { it.productId }.size == 1) return option
        val prefix = "$option ("
        val suffix = ")"
        val available = (MAX_MENU_LINE_LENGTH - prefix.length - suffix.length).coerceAtLeast(1)
        return "$prefix${truncateWithEllipsis(shortName, available)}$suffix"
    }

    private fun minOrderNotice(minOrderCents: Long, missingCents: Long): String =
        if (missingCents > 0L && minOrderCents > 0L) {
            "${prefix("⚠️ ")}Pedido mínimo: ${Brl.format(minOrderCents)} (faltam ${Brl.format(missingCents)})."
        } else {
            ""
        }

    private fun otherAddressLabel(offersPickup: Boolean): String =
        if (offersPickup) "Outro endereço ou buscar na loja" else "Outro endereço"

    private fun alcoholNotice(containsAlcohol: Boolean, isPickup: Boolean): String = if (containsAlcohol) {
        "${prefix("⚠️ ")}Pedido com bebida alcoólica: o documento com foto será conferido na ${if (isPickup) "retirada" else "entrega"}."
    } else {
        ""
    }

    private fun paymentOptionLines(methods: List<PaymentMethod>): String = numberedLines(
        methods.distinct().map { method ->
            picture(paymentPicture(method)) + when (method) {
                PaymentMethod.PIX -> "*Pix*"
                PaymentMethod.CARD -> "*Cartão na maquininha*"
                PaymentMethod.CASH -> "*Dinheiro*"
                PaymentMethod.GAS_VOUCHER -> "*Vale Gás do Povo*"
            }
        },
    )

    private fun numberedEntries(
        items: List<MenuLine>,
        startIndex: Int = 1,
        hasMore: Boolean = false,
        hasPrevious: Boolean = false,
        backLabel: String? = null,
        backPicture: String = "⬅️ ",
    ): String {
        val optionLines = items.mapIndexed { i, item ->
            val prefix = "${MenuCopy.numberPrefix(startIndex + i)} ${picture(item.picture)}"
            val available = (MAX_MENU_LINE_LENGTH - prefix.length).coerceAtLeast(1)
            val entry = formatMenuEntry(item.label, item.detail, available)
            // O negrito fecha antes do preço, mesmo com o nome cortado.
            val detail = cleanMenuPart(item.detail)
            if (item.bold && entry.endsWith(detail)) "$prefix*${entry.removeSuffix(detail)}*$detail" else "$prefix$entry"
        }.joinToString("\n")
        val nav = buildList {
            var nextNum = startIndex + items.size
            if (hasMore) add("${MenuCopy.numberPrefix(nextNum++)} ${prefix("▶️ ")}${MenuCopy.MORE_OPTIONS_LABEL}")
            if (hasPrevious) add("${MenuCopy.numberPrefix(nextNum++)} ${prefix("◀️ ")}${MenuCopy.PREVIOUS_OPTIONS_LABEL}")
            if (!backLabel.isNullOrBlank()) add("${MenuCopy.numberPrefix(nextNum)} ${prefix(backPicture)}$backLabel")
        }.joinToString("\n")
        return joinBlocks(optionLines, nav)
    }

    private fun numberedLines(
        items: List<String>,
        startIndex: Int = 1,
        hasMore: Boolean = false,
        hasPrevious: Boolean = false,
        picture: (String) -> String = { "" },
    ): String = numberedEntries(
        items = items.map { MenuLine(it, picture = picture(it)) },
        startIndex = startIndex,
        hasMore = hasMore,
        hasPrevious = hasPrevious,
    )

    private fun bullets(items: List<String>): String = items.joinToString("\n") { item ->
        val prefix = prefix("➖ ").ifEmpty { "• " }
        val available = (MAX_MENU_LINE_LENGTH - prefix.length).coerceAtLeast(1)
        "$prefix${formatMenuEntry(item, "", available)}"
    }

    private fun joinInline(items: List<String>): String = when (items.size) {
        0 -> ""
        1 -> items[0]
        2 -> "${items[0]} e ${items[1]}"
        else -> "${items.dropLast(1).joinToString(", ")} e ${items.last()}"
    }

    /**
     * Formata uma lista em linha respeitando [maxChars]; quando excede, resume os excedentes
     * como `" e mais N item/itens"` sem partir pares substitutos UTF-16.
     */
    private fun summarizeInline(items: List<String>, maxChars: Int, useAndForLast: Boolean): String {
        if (items.isEmpty() || maxChars <= 0) return ""
        if (items.size == 1) return truncateWithEllipsis(items[0], maxChars)
        val full = if (useAndForLast) joinInline(items) else items.joinToString(", ")
        if (full.length <= maxChars) return full
        for (count in (items.size - 1) downTo 1) {
            val remaining = items.size - count
            val suffix = if (remaining == 1) " e mais 1 item" else " e mais $remaining itens"
            val candidate = items.take(count).joinToString(", ") + suffix
            if (candidate.length <= maxChars) return candidate
        }
        val remaining = items.size - 1
        val suffix = if (remaining == 1) " e mais 1 item" else " e mais $remaining itens"
        val firstBudget = maxChars - suffix.length
        return if (firstBudget >= 2) {
            "${truncateWithEllipsis(items[0], firstBudget)}$suffix"
        } else {
            truncateWithEllipsis("${items.size} itens", maxChars)
        }
    }

    private fun smallTalkText(kind: SmallTalkKind): String = when (kind) {
        SmallTalkKind.GREETING -> "${prefix("👋 ")}*Oi!* Estou por aqui."
        SmallTalkKind.ACK -> "${prefix("👍 ")}Combinado!"
        SmallTalkKind.THANKS -> "${prefix("😊 ")}Por nada!"
        SmallTalkKind.GOODBYE -> "${prefix("👋 ")}Até mais!"
    }

    private fun searchNoticeText(notice: SearchNotice): String = when (notice) {
        is SearchNotice.Confirm ->
            if (notice.exact) "${prefix("✅ ")}Achei: *${safe(notice.product)}*. É esse?" else "${prefix("🤔 ")}Você quis dizer *${safe(notice.product)}*?"
        SearchNotice.Several -> "${prefix("🔎 ")}Temos mais de um. Qual você quer?"
        SearchNotice.Maybe -> "${prefix("🤔 ")}Não entendi bem. É uma dessas opções?"
        SearchNotice.NotFound -> "${prefix("😕 ")}Não achei esse produto por aqui."
        is SearchNotice.OutOfStock ->
            notice.name?.let { "${prefix("😕 ")}Estamos sem *${safe(it)}* agora." } ?: "${prefix("😕 ")}Esses produtos estão em falta agora."
        SearchNotice.AlcoholForMinor -> "${prefix("🔞 ")}Esse produto é só para maiores de 18 anos."
        SearchNotice.AlcoholOutOfHours -> "${prefix("🕒 ")}A gente não vende bebida alcoólica neste horário."
    }

    companion object {
        /** Descrição maior que isto é explicação, não apelido: fica só no aplicativo. */
        private const val MAX_NOTE_LENGTH = 20
        private const val VOUCHER_DOCUMENTS =
            "tenha em mãos o cartão do Bolsa Família com chip, o cartão da Caixa, ou o CPF e o celular cadastrado."
        private const val COLD_EMOJI = "❄️"
        private const val NATURAL_EMOJI = "🌡️"

        private const val TRACK_HINT = "Para acompanhar, escreva *meu pedido*."
        private const val FOOTER_NUMBER_OR_WORDS = "Responda o *número* ou escreva o que quer."
        private const val BACK_TO_ORDER_LABEL = "Voltar ao pedido"
        private const val BACK_TO_CATEGORIES_LABEL = "Voltar às categorias"
        private const val BACK_TO_PRODUCTS_LABEL = "Ver outros produtos"
        private const val BACK_TO_VARIANTS_LABEL = "Voltar às embalagens"
        private const val FOOTER_OPTION = "Responda com o *número* da opção."
        private const val RESUME_HINT =
            "O pedido que você está montando continua aqui: responda a pergunta de antes para continuar."
        private const val RESUME_HINT_NO_MENU =
            "O pedido que você está montando continua aqui."
        private const val STATUS_BACK_HINT =
            "Para voltar ao menu, responda *0*."

        /**
         * Formata turnos semanais de funcionamento para [OrderReply.StoreClosed].
         * Retorna vazio sem turnos; resume todos os 7 dias iguais como
         * `todos os dias, das HH:mm às HH:mm`; caso contrário lista cada turno em ordem ISO.
         */
        fun formatOpeningHours(hours: List<StoreHours>): String {
            if (hours.isEmpty()) return ""
            val normalized = hours
                .map { Triple(it.dayOfWeek, it.openMinute, it.closeMinute) }
                .distinct()
                .sortedWith(compareBy<Triple<Int, Int, Int>>({ it.first }, { it.second }, { it.third }))
            val byDay = normalized.groupBy { it.first }
            if (byDay.size == 7 && byDay.values.all { it.size == 1 }) {
                val shifts = normalized.map { it.second to it.third }.distinct()
                if (shifts.size == 1) {
                    val (open, close) = shifts.first()
                    return "todos os dias, das ${formatClockMinute(open)} às ${formatClockMinute(close)}"
                }
            }
            return normalized.joinToString(" · ") { (day, open, close) ->
                "${dayAbbrev(day)} ${formatClockMinute(open)}–${formatClockMinute(close)}"
            }
        }

        /** Formata um minuto do dia (`0..1439`) como `HH:mm`. */
        fun formatClockMinute(minute: Int): String {
            val clamped = minute.coerceIn(0, 1439)
            val hour = clamped / 60
            val min = clamped % 60
            return "${hour.toString().padStart(2, '0')}:${min.toString().padStart(2, '0')}"
        }

        private fun dayAbbrev(dayOfWeek: Int): String = when (dayOfWeek) {
            1 -> "seg"
            2 -> "ter"
            3 -> "qua"
            4 -> "qui"
            5 -> "sex"
            6 -> "sáb"
            7 -> "dom"
            else -> dayOfWeek.toString()
        }
    }
}
