package com.barberflow.app.adega.conversation

import com.barberflow.app.adega.domain.Goods
import com.barberflow.app.adega.domain.GoodsKind
import com.barberflow.app.adega.domain.KITCHEN_GAS_KG
import com.barberflow.app.adega.domain.PaymentMethod
import com.barberflow.app.adega.domain.goodsOf
import com.barberflow.app.adega.domain.goodsWords

/*
 * O que se pergunta a uma revenda de gás fora do pedido: cheiro de gás, "cadê meu gás?", fiado, vale do governo e prazo.
 * Kotlin puro.
 */

// ---------- cheiro de gás ----------

private val GAS_THINGS = setOf(
    "gas", "gaz", "glp", "botijao", "botijoes", "butijao", "bujao", "botija", "registro", "mangueira", "regulador", "valvula", "fogao",
)
private val WATER_THINGS = setOf("agua", "galao", "galoes", "garrafao", "garrafoes", "mineral", "bebedouro", "torneira")
private val SMELL = Regex("(?:ch|x)ei?r(?:o|inho|ando|ano|a|ou|oso)|fed(?:e|endo|eno|or|ido|ida)")
private val LEAK = Regex("va[sz](?:a|ando|ano|ou|amento|amentos|amemto)")
private val ESCAPE = Regex("escap(?:a|ando|ano|ou)|chi(?:a|ando|ano|ado|ou)|sibilando|assobiando|assoviando|soltando")
private val BURST = Regex("explod.*|explosao|incendio")
private const val CHEIRO = "cheiro"
/** "Tá com cheio de gás": faltou o r. "Botijão cheio de gás" é produto. */
private val SMELL_WITHOUT_R = Regex("(?:com|sentindo|senti|sinto) (?:um |muito |forte )*cheio (?:muito )?(?:forte )?(?:de |do )?(?:gas|gaz)")
private val COMING_OUT = Regex("saindo (?:muito |um )*(?:gas|gaz)|(?:gas|gaz) (?:ta |esta |)?saindo (?:do|da|pelo|pela|no|na) (?:botijao|botija|registro|mangueira|fogao|valvula|regulador)")
/** "Saindo gás do botijão": dito de onde sai, é vazamento. */
private val COMING_OUT_OF = Regex("saindo .*\\b(?:do|da|pelo|pela|no|na) (?:botijao|botija|registro|mangueira|fogao|valvula|regulador)\\b")
private val PRICE_WORDS = setOf("quanto", "preco")
/** Só numa pergunta ("tá saindo gás hoje?"). Afirmando, "fiz a troca hoje e tá saindo gás" é vazamento. */
private val SELLING_WORDS = setOf("entrega", "entregar", "hoje", "valor", "reais")
private val STRONG = setOf("forte", "estranho", "horrivel")
private val LONG_LEAK_WORDS = listOf("vazamento", "vazando", "cheirando")

/**
 * O cliente fala de vazamento, cheiro ou fogo? Aqui a dúvida pesa ao contrário do resto do robô: na dúvida, avisa.
 * "Vazio" e "galão vazando" não são.
 */
internal fun isGasLeak(text: String): Boolean {
    val words = goodsWords(text).map { word -> if (word.length >= 7) LONG_LEAK_WORDS.firstOrNull { editDistance(word, it, 1) <= 1 } ?: word else word }
    val gas = words.any { it in GAS_THINGS }
    val water = !gas && words.any { it in WATER_THINGS }
    val said = words.joinToString(" ")
    val fire = words.zipWithNext().any { (a, b) -> (a == "pegando" || a == "pegou") && b == "fogo" }
    return when {
        water -> false
        words.any { SMELL.matches(it) || it == "odor" || (gas && it != "cheio" && it.length >= 5 && editDistance(it, CHEIRO, 1) <= 1) } -> gas || words.any { it in STRONG }
        words.any { LEAK.matches(it) } -> true
        SMELL_WITHOUT_R.containsMatchIn(said) -> true
        COMING_OUT.containsMatchIn(said) || (gas && COMING_OUT_OF.containsMatchIn(said)) -> words.none { it in PRICE_WORDS } &&
            (COMING_OUT_OF.containsMatchIn(said) || '?' !in text || words.none { it in SELLING_WORDS })
        words.any { ESCAPE.matches(it) } -> gas || words.size <= 3
        words.any { BURST.matches(it) } || fire -> gas || words.size <= 4
        else -> gas && "fogo" in words && words.any { it == "botijao" || it == "registro" || it == "mangueira" }
    }
}

/** Passos do Corpo de Bombeiros. [alerted]: o aviso no celular da loja pode mesmo aparecer; sem isso, não diz que avisou. */
internal fun gasLeakText(storeName: String, alerted: Boolean, withEmojis: Boolean): String {
    fun picture(emoji: String) = if (withEmojis) "$emoji " else ""
    val store = storeName.replace("*", "")
    val last = if (alerted) "${picture("📣")}Já avisei a *$store*." else "${picture("📞")}Depois, ligue também para a *$store*."
    return "${picture("🚨")}*Cuidado! Faça isto agora:*\n\n" +
        "1. Feche o registro do botijão, se der.\n" +
        "2. Abra portas e janelas.\n" +
        "3. Não acenda fogo nem luz, e não mexa em tomada.\n" +
        "4. Saia de casa com todo mundo.\n" +
        "5. De fora, ligue *193* (Bombeiros).\n\n$last"
}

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
