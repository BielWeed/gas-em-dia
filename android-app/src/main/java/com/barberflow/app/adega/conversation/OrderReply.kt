package com.barberflow.app.adega.conversation

import com.barberflow.app.adega.domain.Cents
import com.barberflow.app.adega.domain.OrderStatus
import com.barberflow.app.adega.domain.PaymentMethod
import com.barberflow.app.adega.domain.Temperature

/** Linha já rotulada de um produto, embalagem ou oferta exibida em lista numerada. */
data class OfferLine(
    val label: String,
    val unitPriceCents: Long,
    val hasReturnableDeposit: Boolean = false,
    val fromPrice: Boolean = false,
    /** Preenchida na lista única de embalagem e temperatura: "Lata · gelada — R$ 6,90". */
    val temperature: Temperature? = null,
    /** O que se soma ao preço para levar o vasilhame junto; 0 = a loja só vende na troca. */
    val depositUnitCents: Long = 0L,
)

/** Opção de temperatura e preço em centavos para a etapa `TEMPERATURE`. */
data class TemperatureOption(
    val temperature: Temperature,
    val unitPriceCents: Long,
)

/** Bairro atendido e taxa de entrega em centavos para a lista de bairros. */
data class NeighborhoodLine(
    val name: String,
    val deliveryFeeCents: Long,
    /** true no "Outro bairro" (taxa do resto da cidade): aparece como última opção da lista. */
    val isCityFallback: Boolean = false,
    /** true em "o cliente vem buscar": não há taxa de entrega a mostrar. */
    val isPickup: Boolean = false,
)

/** Variante de cabeçalho e título do resumo do carrinho. */
enum class CartVariant {
    /** Adição, atualização de quantidade, remoção ou carrinho aberto normalmente. */
    NORMAL,
    /** Repetição de pedido quando parte dos itens ficou indisponível. */
    REPEAT_PARTIAL,
    /** Item ficou em falta na tentativa de confirmação do pedido. */
    OUT_OF_STOCK_CONFIRM,
    /** Itens restantes após o corte de bebidas alcoólicas no meio do pedido. */
    CUTOFF,
}

/** Resumo de status de um pedido exibido na resposta ao comando STATUS. */
data class OrderStatusLine(
    val orderNumber: Int,
    val status: OrderStatus,
    val paymentMethod: PaymentMethod,
    val totalCents: Long,
    val eta: String,
    val deliveredAt: String? = null,
    val isPickup: Boolean = false,
    /** Hora em que o pedido foi feito e em que saiu (`HH:mm`). */
    val placedAt: String? = null,
    val dispatchedAt: String? = null,
)

/** Resposta curta que sai junto da tela em que a conversa está, sem mudar o pedido. */
sealed interface SideNote {
    data class Price(val offer: OfferLine) : SideNote

    /** [firstOrderOnPix] = a loja aceita, mas o primeiro pedido deste cliente é só no Pix. */
    data class Voucher(val accepted: Boolean, val firstOrderOnPix: Boolean = false) : SideNote

    /** Falou em cancelar com pedidos já feitos: só a loja cancela. */
    data class OrderStillOn(val orderNumbers: List<Int>) : SideNote

    /** [label] vazio = a loja não informou prazo nenhum. */
    data class DeliveryTime(val label: String) : SideNote
}

/**
 * Modelo semântico de cada mensagem que o robô da revenda envia ao cliente.
 * Separado da formatação para que a máquina de estados permaneça pura e testável.
 */
sealed interface OrderReply {
    /** Boas-vindas do primeiro contato com aviso LGPD e pedido do nome (`ask_name`). */
    data class AskName(val storeName: String) : OrderReply

    /** Nome rejeitado pela validação (`name_invalid`). */
    data object NameInvalid : OrderReply

    /** No lugar do nome veio um pedido: a pergunta volta, e o pedido é atendido depois dela. */
    data object NameBeforeRequest : OrderReply

    /** Confirmação de maioridade 18+ após informar o nome (`ask_age_18`). */
    data class AskAge18(
        val name: String,
        /** Traz o aviso de privacidade (LGPD) para quem ainda não o recebeu junto da pergunta do nome. */
        val showPrivacyNotice: Boolean = false,
    ) : OrderReply

    /** Restrição a itens sem álcool após declarar menos de 18 (`minor_restricted`). */
    data class MinorRestricted(
        val categories: List<String>,
        val hasMore: Boolean = false,
        val hasPrevious: Boolean = false,
    ) : OrderReply

    /** Menor de 18 quando a loja não tem itens sem álcool disponíveis (`minor_no_items`). */
    data object MinorNoItems : OrderReply

    /** Nenhuma categoria disponível no cardápio no momento (`no_items_available`). */
    data object NoItemsAvailable : OrderReply

    /** Menu principal (`main_menu`) ou reinício após tempo esgotado (`expired`). */
    data class MainMenu(val name: String, val expired: Boolean = false) : OrderReply

    /**
     * Lista de categorias do cardápio (`choose_category`), com saudação opcional de primeiro
     * contato e aviso opcional de corte de bebidas alcoólicas (`alcohol_cutoff_notice`).
     */
    data class ChooseCategory(
        val storeName: String,
        val categories: List<String>,
        val firstContactName: String? = null,
        val alcoholCutoff: String? = null,
        val hasMore: Boolean = false,
        val hasPrevious: Boolean = false,
    ) : OrderReply

    /**
     * Lista de produtos de uma categoria (`choose_product`) ou lista atualizada após um item
     * escolhido ficar em falta (`item_out_of_stock_select`).
     */
    data class ChooseProduct(
        val categoryName: String,
        val offers: List<OfferLine>,
        val outOfStockItem: String? = null,
        val hasMore: Boolean = false,
        val hasPrevious: Boolean = false,
        val hasBack: Boolean = false,
        /** Lista que veio de um nome escrito: a saída é o catálogo, não "voltar". */
        val fromSearch: Boolean = false,
        /** Lista de tudo o que a loja vende, sem categorias. */
        val wholeStore: Boolean = false,
        /** Frase no topo da lista ("Tirei: 1 Gás P13"). */
        val lead: String = "",
    ) : OrderReply

    /** Lista de embalagens de um produto, com a temperatura na mesma linha quando ela também é escolha (`choose_variant`). */
    data class ChooseVariant(
        val productName: String,
        val variants: List<OfferLine>,
        val outOfStockItem: String? = null,
        val hasMore: Boolean = false,
        val hasPrevious: Boolean = false,
        val hasBack: Boolean = false,
    ) : OrderReply

    /** Escolha de temperatura da embalagem (`choose_temperature`). */
    data class ChooseTemperature(
        val productName: String,
        val variantLabel: String,
        val options: List<TemperatureOption>,
        val hasBack: Boolean = false,
        val backToVariants: Boolean = false,
    ) : OrderReply

    /**
     * Resumo do carrinho fundido com as categorias (`cart_summary`, `repeat_partial_out_of_stock`,
     * `item_out_of_stock_confirm` e restante após corte de álcool).
     */
    data class CartSummary(
        val feedback: String,
        val cart: List<CartLine>,
        val minOrderMissingCents: Long = 0L,
        val minOrderCents: Long = 0L,
        val categoriesFrom4: List<String> = emptyList(),
        val removedItems: List<String> = emptyList(),
        val variant: CartVariant = CartVariant.NORMAL,
        val hasMore: Boolean = false,
        val hasPrevious: Boolean = false,
        /** Loja sem categorias: os outros produtos, a partir do 4. */
        val offersFrom4: List<OfferLine> = emptyList(),
    ) : OrderReply

    /** Último item removido e carrinho zerado (`cart_emptied`). */
    data class CartEmptied(
        val removedItem: String,
        val categories: List<String>,
        val hasMore: Boolean = false,
        val hasPrevious: Boolean = false,
    ) : OrderReply

    /**
     * Pergunta da quantidade (`ask_quantity`). Com [unitPriceCents] != null é a etapa do pedido em
     * etapas (mostra preço unitário, estoque restante opcional e aviso opcional quando a gelada está
     * em falta); com [unitPriceCents] == null é a edição de quantidade vinda do carrinho.
     */
    data class AskQuantity(
        val itemLabel: String,
        val unitPriceCents: Long? = null,
        val remainingStock: Int? = null,
        val onlyNaturalNotice: Boolean = false,
        /** Preço só do vasilhame; `null` = o item não tem, 0 = só na troca. */
        val containerCents: Long? = null,
        /** O cliente perguntou o preço; não disse que quer. */
        val askedPrice: Boolean = false,
        /** Ele pediu de novo o que já está no pedido: quantos há. A resposta é o total. */
        val alreadyInOrder: Int? = null,
        /** Outros itens que acabaram de entrar no pedido. */
        val entered: List<String> = emptyList(),
        /** O item que saiu para o de [entered] entrar ("2x Gás P13"). */
        val swapped: String = "",
    ) : OrderReply

    /** Entrada não numérica no passo de quantidade (`quantity_invalid`). */
    data object QuantityInvalid : OrderReply

    /** Quantidade acima do limite configurado por item (`quantity_too_high`). */
    data class QuantityTooHigh(val max: Int, val stillInOrder: String = "", val item: String = "") : OrderReply

    /**
     * Quantidade pedida acima do estoque restante da embalagem (`quantity_above_stock`). [stillInOrder] = o item que ele quis trocar e que
     * continua no pedido ("2x Gás P13"). [item] = de qual produto se fala, quando ele pediu mais de um. Os dois valem também em
     * [QuantityTooHigh].
     */
    data class QuantityAboveStock(val available: Int, val stillInOrder: String = "", val item: String = "") : OrderReply

    /** Tentativa de fechar pedido abaixo do pedido mínimo (`min_order_not_met`). */
    data class MinOrderNotMet(
        val minOrderCents: Long,
        val missingCents: Long,
        val cart: List<CartLine>,
        val categoriesFrom4: List<String>,
        val hasMore: Boolean = false,
        val hasPrevious: Boolean = false,
        val offersFrom4: List<OfferLine> = emptyList(),
    ) : OrderReply

    /** Resumo do último pedido com endereço salvo (`repeat_last_order`). */
    data class RepeatLastOrder(
        val cart: List<CartLine>,
        val savedAddress: String,
        val neighborhood: String,
        val feeCents: Long,
        /** A loja oferece retirar na loja: a opção "outro endereço" avisa. */
        val offersPickup: Boolean = false,
    ) : OrderReply

    /** Tentativa de repetir pedido sem histórico anterior (`repeat_no_history`). */
    data class RepeatNoHistory(
        val categories: List<String>,
        val hasMore: Boolean = false,
        val hasPrevious: Boolean = false,
    ) : OrderReply

    /**
     * Pergunta do vasilhame de UM item (`ask_bottle_return`). Com [askingCount] o cliente já disse que tem só uma parte e
     * falta o número.
     */
    data class AskBottleReturn(
        val line: CartLine,
        val askingCount: Boolean = false,
        /** Outros itens que acabaram de entrar no pedido ("1 Água 20 L"). */
        val entered: List<String> = emptyList(),
        /** O item que saiu para o de [entered] entrar ("2x Gás P13"). */
        val swapped: String = "",
    ) : OrderReply

    /** "Oi, Maria!" ([first] = "Prazer, João!", logo depois do nome) na frente da tela que atende o pedido escrito. */
    data class WithGreeting(val name: String, val first: Boolean, val inner: OrderReply) : OrderReply

    /** "Um gás" (acabou) e logo "uma água": o aviso do que acabou vem na frente da tela seguinte. */
    data class WithSoldOut(val items: String, val inner: OrderReply) : OrderReply

    /** Pediu dois itens e mais de um não coube no estoque ou no limite: o que não tem pergunta própria é dito na frente. */
    data class WithRefused(val items: String, val inner: OrderReply) : OrderReply

    /** Aviso de privacidade para quem a loja já conhecia pelo nome e por isso não passou pela pergunta dele. */
    data class WithPrivacyNotice(val inner: OrderReply) : OrderReply

    /** Responde uma pergunta de lado (preço, vale, prazo) e repete a tela do passo. */
    data class WithSideNote(val note: SideNote, val inner: OrderReply) : OrderReply

    /** Pediu fiado: quem combina é a loja. [unplacedOrder] = havia um pedido em montagem, que não foi anotado. */
    data class CreditHandoff(val storeName: String, val unplacedOrder: Boolean) : OrderReply

    /** Escolha entre o último endereço salvo ou informar outro (`address_choice`). */
    data class AddressChoice(
        val savedAddress: String,
        val neighborhood: String,
        val feeCents: Long,
        /** A loja oferece retirar na loja: a opção "outro endereço" avisa. */
        val offersPickup: Boolean = false,
    ) : OrderReply

    /**
     * Lista de bairros com taxa (`choose_neighborhood`), ou pedido de bairro após o cliente
     * enviar localização antes da etapa de endereço (`location_received_need_neighborhood`).
     */
    data class ChooseNeighborhood(
        val neighborhoods: List<NeighborhoodLine>,
        val afterLocation: Boolean = false,
        val hasMore: Boolean = false,
        val hasPrevious: Boolean = false,
        /** A loja tem taxa para o resto da cidade: a lista termina em "Outro bairro" (na última página). */
        val hasCityOption: Boolean = false,
        /** A lista termina em "Meu bairro não está aqui", que chama a loja. Lista guardada por versão antiga não tem. */
        val hasStoreOption: Boolean = false,
        /** O cliente já escreveu a rua: ela fica guardada e só falta o bairro. */
        val keptAddress: String? = null,
        /** O cliente escreveu "vou buscar" e a loja não oferece retirada. */
        val noPickup: Boolean = false,
    ) : OrderReply

    /**
     * Pedido de rua, número e referência no bairro escolhido (`ask_address_text`). Com [askNeighborhood]
     * (resto da cidade) o cliente escreve também o bairro, porque não escolheu um da lista.
     */
    data class AskAddressText(val neighborhood: String, val askNeighborhood: Boolean = false) : OrderReply

    /** Endereço muito curto ou incompleto (`address_invalid`). */
    data object AddressInvalid : OrderReply

    /** Localização recebida em `ADDRESS_TEXT` pedindo complemento (`location_received_ask_complement`). */
    data object LocationReceivedAskComplement : OrderReply

    /**
     * Localização recebida fora dos passos de endereço (`location_noted`). Com [markedOrder] ela foi para o pedido em
     * andamento, e não fica guardada para o endereço da próxima compra.
     */
    data class LocationNoted(val currentOptions: String, val markedOrder: Boolean = false) : OrderReply

    /** Escolha da forma de pagamento (`choose_payment` e `choose_payment_new_client_pix_only`). */
    data class ChoosePayment(
        val totalCents: Long?,
        val methods: List<PaymentMethod>,
        val pixOnlyNewClient: Boolean = false,
        val isPickup: Boolean = false,
    ) : OrderReply

    /** Pergunta do valor para troco em dinheiro (`ask_change`). */
    data class AskChange(val totalCents: Long?) : OrderReply

    /** Valor de troco menor ou igual ao total do pedido (`change_too_low`). */
    data class ChangeTooLow(
        val typedCents: Long,
        val totalCents: Long,
        val suggestedCents: Long,
    ) : OrderReply

    /** Entrada não reconhecida como valor no passo de troco (`change_invalid`). */
    data object ChangeInvalid : OrderReply

    /** Resumo completo antes da confirmação final (`review_order`). */
    data class Review(
        val cart: List<CartLine>,
        val neighborhood: String,
        val deliveryFeeCents: Long,
        val addressDisplay: String,
        val paymentMethod: PaymentMethod,
        val eta: String,
        val cashChangeForCents: Long? = null,
        val isPickup: Boolean = false,
    ) : OrderReply {
        val containsAlcohol: Boolean
            get() = cart.any { it.isAlcoholic }

        val subtotalCents: Long
            get() = Cents.sum(cart.map { it.lineTotalCents })

        val totalCents: Long
            get() = Cents.sum(
                listOf(
                    subtotalCents,
                    Cents.sum(cart.map { it.depositLineCents }),
                    deliveryFeeCents,
                ),
            )

        /** Quanto o vale Gás do Povo paga; 0 quando o pagamento é outro. */
        val voucherCents: Long
            get() = if (paymentMethod == PaymentMethod.GAS_VOUCHER) voucherCentsOf(cart) ?: 0L else 0L
    }

    /** Aviso de alteração de preço antes de confirmar com o novo resumo (`price_changed_confirm`). */
    data class PriceChangedConfirm(
        val changedItems: List<String>,
        val review: Review,
    ) : OrderReply

    /** Aviso de falta parcial de estoque antes de confirmar com o novo resumo (`stock_shortage_confirm`). */
    data class StockShortageConfirm(
        val available: Int,
        val review: Review,
    ) : OrderReply

    /** Confirmação final de pedido gravado (`order_confirmed`). */
    data class OrderConfirmed(
        val orderNumber: Int,
        val name: String,
        val cart: List<CartLine>,
        val totalCents: Long,
        val paymentMethod: PaymentMethod,
        val addressDisplay: String,
        val eta: String,
        val cashChangeForCents: Long? = null,
        val containsAlcohol: Boolean = cart.any { it.isAlcoholic },
        val pixKey: String? = null,
        val pixHolder: String? = null,
        val isPickup: Boolean = false,
        val voucherCents: Long = 0L,
    ) : OrderReply

    /** Aviso de loja fechada com horário de funcionamento formatado (`store_closed`). */
    data class StoreClosed(val openingHours: String = "") : OrderReply

    /** Retirada de itens alcoólicos quando o corte de álcool vira no meio do pedido (`alcohol_cutoff_mid_order`). */
    data class AlcoholCutoffMidOrder(
        val cutoff: String,
        val removed: List<String>,
        val next: OrderReply? = null,
    ) : OrderReply

    /**
     * Número novo que já tem um pedido em andamento (`open_orders_limit`): o robô não abre o cardápio e diz que o próximo
     * fica liberado quando este for entregue. [orderNumber] é o pedido em andamento (null só na corrida rara em que a
     * conversa não o conhece: o texto fica sem o número).
     */
    data class OpenOrdersLimit(val orderNumber: Int?) : OrderReply

    /**
     * Cliente CONHECIDO com pedido em andamento que começa outro: [inner] (a primeira mensagem do fluxo, como a lista de
     * categorias ou o resumo do repetir) sai na MESMA mensagem, com uma linha no topo avisando que o novo é separado.
     * [orderNumber] = o pedido em andamento mais recente.
     */
    data class WithOpenOrderNotice(val orderNumber: Int, val inner: OrderReply) : OrderReply

    /** Tela aberta por um nome de produto escrito pelo cliente, com a pergunta ou o aviso da busca no topo. */
    data class WithSearchNotice(val notice: SearchNotice, val inner: OrderReply) : OrderReply

    /** O cliente só cumprimentou, agradeceu ou se despediu: uma linha curta de volta e a tela em que a conversa está. */
    data class WithSmallTalk(val kind: SmallTalkKind, val inner: OrderReply) : OrderReply

    /** Resposta ao comando STATUS com pedido encontrado (`order_status`). */
    data class OrderStatusReply(
        val orderNumber: Int,
        val status: OrderStatus,
        val paymentMethod: PaymentMethod,
        val totalCents: Long,
        val eta: String,
        val deliveredAt: String? = null,
        val resumeHint: Boolean = false,
        val others: List<OrderStatusLine> = emptyList(),
        /** Pedidos em andamento além do primeiro e dos [others] mostrados (a lista tem teto; o resto some do texto). */
        val hiddenCount: Int = 0,
        val menuHint: Boolean = false,
        /**
         * `true` quando a conversa fica onde "3" e "4" valem direto (menu principal): o texto do pedido cancelado manda
         * responder *4* para falar com a loja. Em passo de lista o número é escolha de item, e o texto manda "0" (menu principal) e depois "4".
         */
        val menuShortcuts: Boolean = false,
        val isPickup: Boolean = false,
        val placedAt: String? = null,
        val dispatchedAt: String? = null,
    ) : OrderReply

    /** Resposta ao comando STATUS sem pedido em andamento (`order_status_none`). */
    data object OrderStatusNone : OrderReply

    /**
     * Resposta ao comando STATUS sem pedido em andamento com a loja FECHADA (`order_status_none_closed`): o menu de
     * pedidos que [OrderStatusNone] oferece cairia no silêncio do aviso de loja fechada, então este só diz que não há
     * pedido, que a loja está fechada e o horário ([openingHours], como em [StoreClosed]).
     */
    data class OrderStatusNoneClosed(val openingHours: String) : OrderReply

    /** Aviso para áudio, foto, vídeo, figurinha ou documento fora do caso Pix (`media_not_supported`). */
    data class MediaNotSupported(
        val currentOptions: String,
        /** `true` quando as opções abaixo são o menu principal (que já traz o "4 Falar com a loja"). */
        val mainMenu: Boolean = false,
        /**
         * `true` quando "0" e depois "4" levam de fato à loja neste ponto (`menuResetOpensMainMenu`). No cadastro (nome e
         * idade) e com a loja fechada o "0" não abre o menu principal: o aviso não anuncia esse caminho.
         */
        val zeroThenFourReachesStore: Boolean = true,
    ) : OrderReply

    /** Recebimento de imagem ou documento com pedido Pix aberto (`media_pix_receipt`). */
    data class MediaPixReceipt(
        val orderNumber: Int,
        /**
         * `true` quando a conversa fica onde "3" acompanha o pedido (`menuNumberShortcutsActive`). `false` (cadastro
         * incompleto em START, ex.: menor depois de a loja devolver a conversa ao robô): o 3 cairia no cadastro, então o
         * texto manda escrever *STATUS*, que vale em qualquer passo.
         */
        val trackByNumber: Boolean = true,
    ) : OrderReply

    /** Pedido de confirmação antes de apagar dados LGPD (`lgpd_confirm`). */
    data object LgpdConfirm : OrderReply

    /** Confirmação de exclusão de dados LGPD (`lgpd_deleted`). */
    data class LgpdDeleted(val openOrderNumber: Int? = null) : OrderReply

    /**
     * "Cancelar" na confirmação do APAGAR com a loja FECHADA e cadastro completo: diz que nada foi apagado e traz o aviso
     * de loja fechada com o horário ([openingHours], como em [StoreClosed]). O menu principal não serve aqui: com a loja
     * fechada os números dele caem no aviso de loja fechada, que depois da primeira vez sai calado.
     */
    data class LgpdKept(val openingHours: String) : OrderReply

    /** Despedida única ao encaminhar a conversa para a loja (`handoff_human`). */
    data class HandoffHuman(val storeName: String) : OrderReply

    /** Entrada inválida nos erros 1 e 2 reapresentando as opções do passo (`invalid_input`). */
    data class InvalidInput(
        val currentOptions: String,
        /** Aqui o "0" abre o menu: a mensagem ensina a recomeçar. */
        val zeroOpensMenu: Boolean = false,
        /** No resumo, o cliente parece desistir ("cancelar"): diz que nada foi pedido e como sair, em vez de só "1 Confirmar pedido". */
        val givingUp: Boolean = false,
        /** Ele pode estar falando de um pedido já feito, que só a loja cancela. */
        val hasOpenOrder: Boolean = false,
    ) : OrderReply

    /** Despedida do corta-loop no 3º erro consecutivo (`loop_breaker_handoff`). */
    data class LoopBreakerHandoff(val storeName: String) : OrderReply
}
