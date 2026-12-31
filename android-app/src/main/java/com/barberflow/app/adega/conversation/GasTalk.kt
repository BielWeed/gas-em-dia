package com.barberflow.app.adega.conversation

import com.barberflow.app.adega.domain.Goods
import com.barberflow.app.adega.domain.GoodsKind
import com.barberflow.app.adega.domain.KITCHEN_GAS_KG
import com.barberflow.app.adega.domain.PaymentMethod
import com.barberflow.app.adega.domain.goodsOf
import com.barberflow.app.adega.domain.goodsWords

/*
 * O que se pergunta a uma revenda de gás fora do pedido: "cadê meu gás?", fiado, vale do governo e prazo.
 * Kotlin puro.
 */

// ---------- cheiro e vazamento ----------

private val LEAK_TALK = Regex(
    "\\b(?:(?:ch|x)ei?r(?:o|inho|ando|ano|a|ou)(?! (?:verde|de minas|mineiro))|cherio|cehiro|fed(?:e|endo|or)|odor|" +
        "va[sz](?:ando|ano|ndo|ou|amento|amentos)|va[sz]a(?! barris)|escapando|escapulindo|chiando|chiado|pegando fogo|" +
        "sentindo (?:muito |o |um )?(?:gas|gaz)|(?:perdendo|fugindo|soltando) (?:muito )?(?:gas|gaz)|(?:gas|gaz) (?:ta |esta )?(?:fugindo|soltando)|" +
        "saindo (?:muito )?(?:gas|gaz) (?:aqui|sozinho|d[oa]|pel[oa])|(?:gas|gaz) (?:ta |esta )?saindo (?:aqui|sozinho|d[oa]|pel[oa])|" +
        "(?:casa|cozinha) (?:ta |esta )?chei[ao] de (?:gas|gaz)|(?:gas|gaz|registro) nao (?:ta |esta |quer )?fecha(?:r|ndo)?|nao consigo fechar o (?:gas|gaz|registro|botijao))\\b",
)
/** Pedido ou preço na mesma frase: segue o caminho normal. */
private val ASKS_TO_BUY = Regex(
    "(?<!nao )\\b(?:quero|queria|gostaria de|manda|mandar|mande|envia|enviar|traz|trazer|traga|ve(?! o (?:gas|gaz|botijao))|vende|vendem|comprar|preciso(?: de)?|troca|trocar)" +
        "(?: (?!alguem|ajuda|devolver|cancelar|reclamar|saber|tecnico|socorro|gente|entregador|ver\\b)[a-z0-9]+){0,2} (?:gas|gaz|botijao|botijoes|agua|aguas|galao|galoes|p ?\\d+|mangueira|registro)\\b|" +
        "^(?:(?:oi|ola|bom dia|boa tarde|boa noite|mais) )*(?:\\d+|um|uma|dois|duas|tres|quatro|outro|outra) (?:gas|gaz|botijao|botijoes|agua|aguas|galao|galoes|p ?\\d+)\\b" +
        "(?! (?:que |aqui )?(?:(?!(?:o|a|esse|essa|este|esta|meu|minha|ele|ela)\\b)[a-z]+ )?(?:(?:ta|esta|tao|estao) )?(?:va[sz]|chiando|perdendo|pegando|saindo|escapando|com (?:vazamento|cheiro)))|" +
        "\\b(?:quanto|qnto|qto)\\b(?! tempo)|\\b(?:preco|valor|custa)\\b",
)
/** "Rua do Cheiro, 10": nome de lugar, não conversa. */
private val STREET = Regex("^(?:rua|r|avenida|av|travessa|alameda|praca|estrada|rodovia|beco)\\b.*\\d")

/** "Tá com cheiro de gás aqui" cita o gás e não pede nada: o robô não atende isso, e não pode virar pedido, nome nem endereço. */
internal fun onlyTalksOfLeak(text: String): Boolean =
    plain(text).let { LEAK_TALK.containsMatchIn(it) && !ASKS_TO_BUY.containsMatchIn(it) && !STREET.containsMatchIn(it) }

// ---------- outras perguntas ----------

private val WHERE_IS_IT = Regex(
    "(?:cade|kd|onde (?:ta|esta|anda)) (?:o |a )?(?:meu |minha )?(?:gas|gaz|botijao|agua|galao|pedido|entrega|entregador|motoboy|motoqueiro)" +
        "(?: que (?:eu )?pedi)?|(?:e )?(?:o |a )?(?:meu|minha) (?:gas|botijao|agua|galao|pedido|entrega)",
)
private val ARRIVAL = Regex(
    "(?:(?:o |meu |o meu )?(?:gas|botijao|pedido|entregador|motoboy|agua) )?(?:ja )?" +
        "(?:saiu|(?:ta|esta) (?:vindo|chegando|a caminho|demorando)|vai demorar(?: muito)?|demora(?: muito)?|falta muito|" +
        "(?:que horas|quando|quanto tempo) (?:vai )?(?:chega|chegar|vem|vir|demora)(?: (?:o |meu |o meu )?(?:gas|pedido|botijao|agua))?|nao chegou(?: ainda)?|ainda nao chegou)",
)
private val HOW_LONG = Regex(
    "(?:quanto tempo|em quanto tempo|quantos minutos) (?:demora|chega|leva|entrega|entregam|pra (?:chegar|entregar))(?: (?:pra|para) (?:chegar|entregar))?(?: a entrega)?|" +
        "demora (?:muito|quanto)(?: (?:pra|para) (?:chegar|entregar))?|qual (?:o |e o )?(?:prazo|tempo)(?: de entrega| da entrega)?|" +
        "(?:chega|entrega|entregam) (?:rapido|hoje|agora)",
)
private val CREDIT = Regex(
    "\\bfiad[oa]s?\\b|\\bpendurar?\\b|\\bcaderneta\\b|\\b(?:marca|marcar|anota|anotar|bota|botar|poe|por|coloca|colocar) (?:na|em) (?:minha )?conta\\b|" +
        "\\b(?:pago|pagar|acerto|acertar) (?:depois|amanha|semana que vem|mes que vem|no fim do mes|no final do mes|quando receber|quando eu receber|(?:no )?dia \\d+|" +
        "(?:na )?(?:segunda|terca|quarta|quinta|sexta)|(?:no )?(?:sabado|domingo))\\b",
)
private val VOUCHER = Regex("\\bgas do povo\\b|\\bvale(?: do)? gas\\b|\\bvale do governo\\b|\\bauxilio gas\\b|\\bgas (?:do|pelo) governo\\b|\\b(?:aceita|aceitam|pega|pegam) (?:o )?vale\\b(?! (?:alimentacao|refeicao|transporte|presente|compras?|cultura|[a-z]*card))")

private fun plain(text: String): String = goodsWords(text).joinToString(" ")

/** "Cadê meu gás?", "meu botijão": o mesmo que "meu pedido". */
internal fun asksWhereOrderIs(text: String): Boolean = WHERE_IS_IT.matches(plain(text))

/** "Já saiu?", "vai demorar?": só faz sentido para quem tem pedido em andamento. */
internal fun asksArrival(text: String): Boolean = ARRIVAL.matches(plain(text))

internal fun asksDeliveryTime(text: String): Boolean = HOW_LONG.matches(plain(text))

internal fun asksCredit(text: String): Boolean = CREDIT.containsMatchIn(plain(text))

/** "Não tenho vale gás" não pergunta nem escolhe o vale; "não aceitam vale gás?" pergunta. */
internal fun mentionsGasVoucher(text: String): Boolean =
    VOUCHER.containsMatchIn(plain(text)) && ('?' in text || goodsWords(text).none { it == "nao" || it == "sem" })

private val CANCELING = listOf("cancel", "desist")

/** "Quero cancelar", "cancela o gás", "desisti". */
internal fun talksOfCanceling(text: String): Boolean = goodsWords(text).any { word -> CANCELING.any(word::startsWith) }

// ---------- pagamento escrito ----------

/** O que o cliente escreveu na pergunta do pagamento. [change] nulo = não falou de troco. */
internal data class WrittenPayment(val method: PaymentMethod, val change: CashAnswer? = null)

private val PAYMENT_FILLERS = setOf(
    "no", "na", "em", "de", "do", "com", "vou", "usar", "pagar", "pago", "quero", "vai", "ser", "pode", "por", "favor", "o", "a", "e", "pelo", "via", "eu", "mesmo",
)
/** Já sem as palavras de apoio ("do", "com", "pagar"...). */
private val VOUCHER_SAID = setOf(
    "vale", "vale gas", "vale gaz", "gas povo", "vale gas povo", "vale povo", "vale governo", "vale gas governo", "gas governo", "auxilio gas",
    "auxilio gas povo", "programa gas povo", "tenho vale", "tenho vale gas", "tenho vale gas povo", "sim vale", "sim vale gas",
)
private val PIX_WORDS = setOf("pix", "piks", "pics", "piz")
private val CARD_WORDS = setOf("cartao", "credito", "debito", "maquininha", "maquina", "cartão")
private val CASH_WORDS = setOf("dinheiro", "especie", "dinhero")

/** "Pix", "no cartão", "dinheiro, troco pra 150". Pergunta e forma misturada não escolhem nada. */
internal fun parseWrittenPayment(text: String): WrittenPayment? {
    if ('?' in text) return null
    val words = goodsWords(text).filterNot { it in PAYMENT_FILLERS }
    if (words.isEmpty()) return null
    // A frase inteira: "não tenho vale gás" e "vale alimentação" não escolhem o vale do governo.
    if (words.joinToString(" ") in VOUCHER_SAID) return WrittenPayment(PaymentMethod.GAS_VOUCHER)
    if (words.all { it in PIX_WORDS }) return WrittenPayment(PaymentMethod.PIX)
    if (words.all { it in CARD_WORDS }) return WrittenPayment(PaymentMethod.CARD)
    if (words.any { it in PIX_WORDS || it in CARD_WORDS }) return null
    if (words.all { it in CASH_WORDS }) return WrittenPayment(PaymentMethod.CASH)
    val saysCash = words[0] in CASH_WORDS
    if (!saysCash && "troco" !in words) return null
    val rest = if (saysCash) text.substring(CASH_START.find(normalizeCommand(text))?.range?.last?.plus(1) ?: 0) else text
    val change = parseCashChange(rest.trim().trimStart { !it.isLetterOrDigit() })
    // "Dinheiro 1" não é "sem troco": o 1 só vale isso na pergunta do troco.
    if (change == CashAnswer.Invalid || parseMenuNumber(rest) == 1) return null
    return WrittenPayment(PaymentMethod.CASH, change)
}

private val CASH_START = Regex("^.*?(?:dinheiro|especie|dinhero)")

/** Centavos que o vale Gás do Povo paga neste carrinho: a troca de um botijão de 13 kg. `null` = nada aqui o vale paga. */
internal fun voucherCentsOf(cart: List<CartLine>): Long? = cart.firstOrNull {
    it.customerBringsDeposit == true && goodsOf(it.productName, it.variantLabel) == Goods(GoodsKind.GAS, KITCHEN_GAS_KG)
}?.unitPriceCents

internal val CartLine.kind: GoodsKind get() = goodsOf(productName, variantLabel).kind
