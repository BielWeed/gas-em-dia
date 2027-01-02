package com.barberflow.app.adega.conversation

import com.barberflow.app.adega.conversation.sample.SampleRevenda
import com.barberflow.app.adega.conversation.sample.SampleStore
import com.barberflow.app.adega.domain.Neighborhood
import com.barberflow.app.adega.domain.OrderStatus
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pedido do dono (02/01/2027): o caminho pelos números tem de funcionar inteiro. Este teste entra em toda tela que se alcança só
 * com números (e com o nome, a rua e o troco, que o robô pede escritos), aperta cada número mostrado e um que não existe.
 */
class TodoNumeroFuncionaTest {
    private class Screen(val path: List<String>, val reply: String, val step: OrderStep)

    private val keycap = Regex("^((?:[0-9]\\uFE0F?\\u20E3)+|\\uD83D\\uDD1F)", RegexOption.MULTILINE)

    private fun shown(reply: String): Set<Int> = keycap.findAll(reply).map { m ->
        if (m.value == "\uD83D\uDD1F") 10 else m.value.filter { it.isDigit() }.toInt()
    }.toSet()

    private val confused = Regex("n[ãa]o entendi", RegexOption.IGNORE_CASE)

    /** Toda escolha tem número: nenhuma tela deste caminho manda escrever uma palavra para escolher. */
    private val wordOnly = Regex("(escreva|mande|responda) \\*(atendente|meu pedido|loja|menu|status)\\*")

    private fun phone(sample: SampleStore, path: List<String>): GasPhone {
        val phone = GasPhone(sample)
        path.forEach { step ->
            if (step.startsWith("LOJA:")) runBlocking {
                phone.store.allOrders().last().let { phone.store.moveStatus(it.order.id, OrderStatus.valueOf(step.removePrefix("LOJA:")), phone.now) }
            } else phone.say(step)
        }
        return phone
    }

    /** A mesma tela com outro preço, outra quantidade ou outro nome de produto é a mesma tela. */
    private fun signature(p: GasPhone): String = listOf(
        p.step, p.state.menu.size, p.state.page, p.state.cart.size.coerceAtMost(2), p.state.cart.map { it.customerBringsDeposit }.toSet(),
        p.state.address != null, p.state.neighborhoodId, p.state.paymentMethod, p.state.cashChangeForCents != null, p.state.askingEmptyCount,
        p.state.afterBottle, p.store.allOrders().map { it.order.status },
        p.last.reply?.let { names.replace(it, "P") }?.replace(Regex("[0-9][0-9.,]*"), "#"),
    ).joinToString("|")

    private val names = Regex("Gás P13( \\(cozinha\\)|\\* \\(cozinha\\))?|Gás P45|Água 20 L|Carvão 5 kg")

    private fun crawl(name: String, sample: SampleStore, start: List<String>, limit: Int, maxDepth: Int): List<String> {
        val problems = mutableListOf<String>()
        val seen = HashSet<String>()
        val queue = ArrayDeque(listOf(start))
        val steps = sortedMapOf<String, Int>()
        var presses = 0
        var orders = 0
        while (queue.isNotEmpty() && seen.size < limit) {
            val path = queue.removeFirst()
            val here = phone(sample, path)
            if (!seen.add(signature(here))) continue
            val reply = here.last.reply.orEmpty()
            val step = here.step
            val options = shown(reply)
            val items = here.items
            if (wordOnly.containsMatchIn(reply)) problems += "PEDE PALAVRA | $path [$step] => ${reply.take(200)}"
            steps.merge(step.name, 1, Int::plus)
            orders = maxOf(orders, here.store.allOrders().size)
            fun press(text: String): GasPhone = phone(sample, path + text).also { presses++ }
            for (n in options) {
                val next = press("$n")
                val said = next.last.reply.orEmpty()
                if (said.isBlank()) problems += "CALOU | $path + $n [$step]"
                if (confused.containsMatchIn(said)) problems += "NAO ENTENDEU O NUMERO MOSTRADO | $path + $n [$step] => ${said.take(160)}"
                if (said == reply && step != OrderStep.COMPLETE && step != OrderStep.MAIN_MENU) problems += "MESMA TELA | $path + $n [$step] => ${said.take(200)}"
                if (path.size < maxDepth) queue += path + "$n"
            }
            val free = when (step) {
                OrderStep.ASK_NAME -> listOf("João")
                OrderStep.ADDRESS_TEXT -> listOf("Rua das Flores, 120")
                OrderStep.ADDRESS_LOCATION_COMPLEMENT -> listOf("casa 2")
                OrderStep.QUANTITY -> listOf("1", "3")
                OrderStep.CHANGE -> listOf("1000")
                OrderStep.RETURNABLE_BOTTLE -> if (here.state.askingEmptyCount) listOf("1") else emptyList()
                OrderStep.COMPLETE, OrderStep.START -> listOf("oi")
                else -> emptyList()
            }
            if (path.size < maxDepth) free.forEach { queue += path + it }
            // Número que não existe: as opções voltam e nada do pedido muda.
            if (options.isNotEmpty() && step !in setOf(OrderStep.ASK_NAME, OrderStep.ADDRESS_TEXT, OrderStep.ADDRESS_LOCATION_COMPLEMENT, OrderStep.COMPLETE, OrderStep.START)) {
                for (wrong in listOf(options.max() + 1, 77)) {
                    if (step == OrderStep.QUANTITY || step == OrderStep.CHANGE) continue
                    val next = press("$wrong")
                    val said = next.last.reply.orEmpty()
                    if (next.step != step) problems += "NUMERO INEXISTENTE MUDOU DE TELA | $path + $wrong [$step -> ${next.step}] => ${said.take(200)}"
                    else if (!shown(said).containsAll(options - 0)) problems += "NUMERO INEXISTENTE NAO REPETIU AS OPCOES | $path + $wrong [$step] tinha $options => ${said.take(300)}"
                    if (next.items != items) problems += "NUMERO INEXISTENTE MUDOU O PEDIDO | $path + $wrong [$step] $items -> ${next.items}"
                }
            }
            if (here.store.allOrders().isNotEmpty() && step == OrderStep.COMPLETE && path.none { it.startsWith("LOJA:") } && path.size < maxDepth) {
                for (status in listOf("ACCEPTED", "CANCELLED")) queue += path + "LOJA:$status"
            }
        }
        println("$name: ${seen.size} telas, $presses numeros apertados, fila ${queue.size}, ate $orders pedidos, $steps")
        return problems
    }

    private val base = SampleRevenda.gasDoBairro()
    private val pickup = base.copy(neighborhoods = base.neighborhoods + Neighborhood("nb-loja", "Retirada", deliveryFeeCents = 0L, sortOrder = 9, isPickup = true))

    @Test
    fun `cliente novo`() = check("novo", pickup, listOf("oi"), 900, 16)

    @Test
    fun `so entrega`() = check("so entrega", base, listOf("oi", "João"), 500, 14)

    @Test
    fun `cliente que ja pediu`() =
        check("ja pediu", pickup, listOf("oi", "João", "4", "1", "1", "1", "Rua das Flores, 120", "1", "1", "LOJA:ACCEPTED", "LOJA:OUT_FOR_DELIVERY", "LOJA:DELIVERED", "oi"), 900, 26)

    private fun check(name: String, sample: SampleStore, start: List<String>, limit: Int, depth: Int) {
        val problems = crawl(name, sample, start, limit, depth)
        assertTrue(problems.take(8).joinToString("\n"), problems.isEmpty())
    }
}
