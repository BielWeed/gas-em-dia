package com.barberflow.app.adega.conversation

import com.barberflow.app.adega.domain.Goods
import com.barberflow.app.adega.domain.GoodsKind
import com.barberflow.app.adega.domain.KITCHEN_GAS_KG
import com.barberflow.app.adega.domain.PaymentMethod
import com.barberflow.app.adega.domain.goodsOf
import com.barberflow.app.adega.domain.goodsWords
import com.barberflow.app.messaging.MediaKind

/*
 * O que se pergunta a uma revenda de gás fora do pedido: cheiro de gás, "cadê meu gás?", fiado, vale do governo e prazo.
 * Kotlin puro.
 */

// ---------- cheiro de gás ----------

private val GAS_THINGS = setOf(
    "gas", "gaz", "gass", "glp", "botijao", "botijoes", "butijao", "bujao", "botija", "registro", "mangueira", "regulador", "valvula", "fogao",
)
private val WATER_THINGS = setOf("agua", "galao", "galoes", "garrafao", "garrafoes", "mineral", "bebedouro", "torneira")
private val SMELL = Regex("(?:ch|x)ei?r(?:o|inho|ando|ano|a|ou)|fed(?:e|endo|eno|or|ido|ida)|odor|catinga")
private val LEAK = Regex("va[sz](?:a|ando|ano|ou|amento|amentos|amemto)")
private val HISS = Regex("escapando|escapano|chiando|chiano|chiado|sibilando|assobiando|assoviando|escapulindo|escapolindo|chiadinho")
/** "Chia" também é semente e "soltando" cabe em qualquer frase: só valem falando de gás ou numa frase curta. */
private val WEAK_HISS = Regex("escap(?:a|e|ou)|chi(?:a|ou)|soltando|fugindo|estour(?:ou|ando)")
private val BURST = Regex("explod.*|explosao|incendio|intoxic.*|chamas")
private val FIRE = Regex("\\b(?:pegando|pegou|pegano|saindo|saiu) (?:muito )?fogo\\b|(?<!sem )\\bfogo n[ao] (?:cozinha|casa|botijao|mangueira|registro)\\b")
private val FAINT = Regex("\\b(?:tont[oa]s?|tontura|zonz[oa]s?|desmai[a-z]+|sufocand?o|falta de ar|pass(?:ando|ano|ou|ei) mal)\\b")
private const val CHEIRO = "cheiro"
private const val SOURCE = "(?:botijao|botijoes|butijao|bujao|botija|registro|mangueira|fogao|valvula|regulador)"
/** "Tá com cheio de gás": faltou o r. "Botijão cheio de gás" é produto. */
private val SMELL_WITHOUT_R = Regex("(?:com|sentindo|senti|sinto) (?:um |muito |forte )*cheio (?:muito )?(?:forte )?(?:de |do )?(?:gas|gaz)")
/** "Tô sentindo gás", "a casa tá cheia de gás", "saiu gás do botijão", "tá perdendo gás": vazamento contado sem a palavra vazamento. */
private val GAS_IN_THE_AIR = Regex(
    "\\b(?:sentindo|sentino|senti|sinto) (?:um |muito |o )*(?:gas|gaz)\\b|" +
        "\\b(?:casa|cozinha|quarto|sala|banheiro|apartamento|aqui|tudo) (?:(?!bot|but|buj)[a-z]+ ){0,2}chei[ao] de (?:gas|gaz)\\b|" +
        "\\bperdendo (?:muito |o )?(?:gas|gaz)\\b|\\b(?:sai|saiu) (?:muito |um |o )*(?:gas|gaz) (?:do|da|pelo|pela) $SOURCE\\b|" +
        "\\b(?:gas|gaz) (?:ta |esta )?saindo pel[oa] (?!mesmo|preco|valor|pix|promo|vale|dinheiro|cartao)",
)
/** Peça que soltou ou furou, registro que não fecha. */
private val BROKEN_PART = Regex(
    "\\bmangueira (?:do gas |do botijao |do fogao )?(?:(?:ta |esta )?(?:soltou|furou|furada|rasgou|rasgada|rachou|rachada|estourou)|(?:ta |esta )(?:solta|com furo)|solta d[oa])\\b|\\b(?:registro|valvula|regulador) soltou\\b|\\bbotijao (?:ta |esta )?furado\\b|\\b(?:soltou|furou|rasgou|estourou) a mangueira\\b|" +
        "\\bnao (?:consigo|consegui|da para|da pra|quer) fechar (?:o |a )?(?:(?:registro|valvula)\\b|gas\\b(?! (?:(?:por|a) \\d|nesse (?:preco|valor)|por esse)))|\\bregistro (?:do gas |do botijao )?nao (?:fecha|quer fechar|ta fechando)\\b",
)
private val COMING_OUT = Regex("saindo (?:muito |um )*(?:gas|gaz)|(?:gas|gaz) (?:ta |esta |)?saindo (?:(?:do|da|pelo|pela|no|na) $SOURCE|muito)")
/** "O gás tá saindo sozinho": ninguém fala assim de preço nem de entrega. */
private val COMING_OUT_ALONE = Regex("(?:gas|gaz) (?:ta |esta |)?saindo (?:sozinho|todo|tudo|direto|sem parar)|saindo (?:o )?(?:gas|gaz) (?:sozinho|todo|tudo|direto|sem parar)|saindo todo o (?:gas|gaz)")
/** "Saindo gás do botijão": dito de onde sai, é vazamento. */
private val COMING_OUT_OF = Regex("saindo .*\\b(?:do|da|pelo|pela|no|na) $SOURCE\\b")
/** "Tá saindo o gás", sem perguntar nem falar de entrega ou preço. */
private val COMING_OUT_THE_GAS = Regex("saindo o (?:gas|gaz)")
/** Ninguém vende o gás da mangueira, nem "a mangueira tá saindo gás": aqui nem a pergunta de preço cala o aviso. */
private val GAS_FROM_A_PART = Regex("saindo .*\\b(?:gas|gaz) (?:da|do|pela|pelo) (?:registro|mangueira|valvula|regulador)\\b|\\b(?:registro|mangueira|valvula|regulador|fogao) (?:ta |esta )?saindo (?:muito |um )*(?:gas|gaz)\\b")
/** A pergunta do preço, e só ela: "quanto tá saindo o gás?", "saindo gás a quanto?". Sai da frase; o que sobrar ainda pode ser vazamento. */
private val ASKS_PRICE = Regex(
    "\\b(?:quanto|qnto|qto|qt|preco|valor) (?:e |eh |q |que )*(?:ta |esta |tao |estao |anda |vai )?saindo\\b|" +
        "\\bsaindo (?:o |um |muito )*(?:gas|gaz)(?: de cozinha)? (?:a|por) (?:quanto|qnto|qto|que preco|qual preco)$",
)
/** Só numa pergunta ("tá saindo gás hoje?"). Afirmando, "fiz a troca hoje e tá saindo gás" é vazamento. */
private val SELLING_WORDS = setOf("entrega", "entregar", "hoje", "valor", "reais")
/** Onde ou desde quando está saindo: isso não é pergunta de venda. */
private val HAPPENING_WORDS = setOf("aqui", "casa", "cozinha", "desde", "faco", "fazer")
private val ON_THE_WAY_WORDS = SELLING_WORDS + setOf("ja", "meu", "quando", "agora")
private val STRONG = setOf("forte", "estranho", "horrivel", "ruim")
private val LONG_LEAK_WORDS = listOf("vazamento", "vazando", "cheirando")
private val LONG_GAS_WORDS = listOf("mangueira", "registro", "regulador", "valvula", "botijao")
/** Um pedaço da frase com a pontuação que o fecha: o "?" de um não vale para o outro. */
private val CLAUSE = Regex("[^,.;:!?\\n]+[,.;:!?\\n]*")

/** Conserta a letra trocada das palavras que decidem ("vazndo", "mangeira", "saino"). */
private fun repaired(word: String): String = when {
    word == "mangera" -> "mangueira"
    word.length >= 5 && word != "caindo" && editDistance(word, "saindo", 1) <= 1 -> "saindo"
    word.length >= 6 -> LONG_LEAK_WORDS.firstOrNull { editDistance(word, it, 1) <= 1 }
        ?: LONG_GAS_WORDS.firstOrNull { word.length >= 7 && editDistance(word, it, 1) <= 1 } ?: word
    else -> word
}

private const val WATER = "(?:agua|galao|galoes|garrafao|garrafoes|mineral|bebedouro|torneira)"
private const val WATER_SIGN = "(?:va[sz](?:a|ando|ano|ou|amento|amentos)|cheiro|cheirando|fedendo|fedor|odor)"
/** A água é a origem: "galão vazando", "vazando água", "a água tá com cheiro ruim". Água só citada junto não desfaz sinal nenhum. */
private val WATER_IS_THE_SOURCE = Regex(
    "\\b$WATER(?: (?!(?:e|mas|porque|pq|ai|to|tou|estou|sentindo|senti|tem um|acabou)\\b)[a-z0-9]+){0,6} $WATER_SIGN\\b|" +
        "\\b$WATER_SIGN (?:(?:muita|um|a|o|meu|minha|de|do|da|no|na|pelo|pela|ruim|forte|estranho|horrivel) )*$WATER\\b",
)
/** "Me vê uma água", "quero um galão": água pedida, não a origem do cheiro nem do vazamento. */
private val WATER_ORDERED = Regex("\\b(?:ve|quero|queria|manda|mandar|traz|trazer|preciso(?: de)?|pedi|vou querer) (?:[a-z0-9]+ )?$WATER\\b(?:(?: de)? (?:agua|mineral)\\b)?")
/** O teste do sabão, ou água jogada no botijão: quem fala disso procura vazamento de gás. */
private val LEAK_TEST = Regex("\\b(?:sabao|detergente|espuma|bolhas?|borbulh[a-z]+)\\b|\\b(?:passei|joguei|botei|coloquei|pus|usei|teste (?:da|de|com)) (?:a |com )?agua(?! no bebedouro)\\b")

private fun onlyWater(said: String): Boolean = WATER_IS_THE_SOURCE.containsMatchIn(WATER_ORDERED.replace(said, " ")) && !LEAK_TEST.containsMatchIn(said)

/** Cheiro na água é da água; na casa, sem dizer de quê, pode ser gás. */
private fun smells(words: List<String>): Boolean {
    val gas = words.any { it in GAS_THINGS }
    if (!gas && onlyWater(words.joinToString(" "))) return false
    val at = words.indexOfFirst { SMELL.matches(it) || (it != "cheio" && it.length >= 5 && editDistance(it, CHEIRO, 1) <= 1) || (gas && it == "chero") }
    return at >= 0 && (gas || words.any { it in STRONG } || (words.getOrNull(at - 1) != "sem" && words.getOrNull(at + 1) != "verde"))
}

/**
 * O cliente fala de vazamento, cheiro ou fogo? Aqui a dúvida pesa ao contrário do resto do robô: na dúvida, avisa.
 * Um sinal basta, e nenhuma outra parte da frase (preço, pedido) desfaz. "Vazio" e "galão vazando" não são.
 */
internal fun isGasLeak(text: String): Boolean {
    val pieces = CLAUSE.findAll(text).map { it.value }.toList()
    val clauses = pieces.map { goodsWords(it).map(::repaired) }
    val words = clauses.flatten()
    val gas = words.any { it in GAS_THINGS }
    val said = words.joinToString(" ")
    if (FIRE.containsMatchIn(said) || FAINT.containsMatchIn(said) || SMELL_WITHOUT_R.containsMatchIn(said)) return true
    if (GAS_IN_THE_AIR.containsMatchIn(said) || BROKEN_PART.containsMatchIn(said) || words.any(BURST::matches)) return true
    if (clauses.any(::smells)) return true
    if (clauses.any { clause -> clause.any { LEAK.matches(it) || HISS.matches(it) } && (gas || !onlyWater(clause.joinToString(" "))) }) return true
    if (!gas && words.any { it in WATER_THINGS }) return false
    if (words.any { WEAK_HISS.matches(it) } && (gas || words.size <= 3)) return true
    if (gas && ("barulho" in words || ("fogo" in words && words.any { it == "botijao" || it == "registro" || it == "mangueira" }))) return true
    return comesOut(said, gas, asks = '?' in text) ||
        clauses.indices.any { comesOut(clauses[it].joinToString(" "), gas, asks = '?' in pieces[it]) }
}

/** Legenda de foto e de vídeo também conta. Reação e mensagem apagada não: podem citar uma frase antiga. */
internal fun saysGasLeak(kind: MediaKind, body: String): Boolean =
    kind != MediaKind.REACTION && kind != MediaKind.DELETED && isGasLeak(body)

private fun comesOut(said: String, gas: Boolean, asks: Boolean): Boolean {
    if (GAS_FROM_A_PART.containsMatchIn(said) || COMING_OUT_ALONE.containsMatchIn(said)) return true
    val rest = ASKS_PRICE.replace(said, " ")
    val words = rest.split(' ')
    return (gas && COMING_OUT_OF.containsMatchIn(rest)) ||
        (COMING_OUT.containsMatchIn(rest) && (!asks || words.none { it in SELLING_WORDS } || words.count { it.isNotEmpty() } > 6 || words.any { it in HAPPENING_WORDS })) ||
        (COMING_OUT_THE_GAS.containsMatchIn(rest) && !asks && words.none { it in ON_THE_WAY_WORDS })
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
