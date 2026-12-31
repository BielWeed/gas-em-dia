package com.barberflow.app.adega.conversation

import com.barberflow.app.adega.domain.PaymentMethod
import com.barberflow.app.adega.domain.Temperature
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Texto que o cliente lê: rodapé da lista de bairros, a linha "Outro bairro" e o pedido de endereço completo. */
class CityFeeFormatterTest {
    private val withEmojis = OrderReplyFormatter(withEmojis = true)
    private val plain = OrderReplyFormatter(withEmojis = false)

    private val listed = listOf(
        NeighborhoodLine("Centro", 500L),
        NeighborhoodLine("Vila Nova", 700L),
    )
    private val city = NeighborhoodLine("Outro bairro", 800L, isCityFallback = true)

    @Test
    fun `footer without a city fee tells the customer to call the store`() {
        val text = withEmojis.format(OrderReply.ChooseNeighborhood(listed))
        assertEquals(
            "🏘️ *Qual é o seu bairro?*\n\n" +
                "1️⃣ 🏠 Centro: R$ 5,00\n" +
                "2️⃣ 🏠 Vila Nova: R$ 7,00\n\n" +
                "Se o seu não está na lista, escreva *atendente*.",
            text,
        )
        assertTrue(plain.format(OrderReply.ChooseNeighborhood(listed)).endsWith("Se o seu não está na lista, escreva *atendente*."))
    }

    @Test
    fun `after a location pin without a city fee asks for the neighborhood and keeps the store footer`() {
        val text = withEmojis.format(OrderReply.ChooseNeighborhood(listed, afterLocation = true))
        assertEquals(
            "*Localização recebida!* 📍\n\n" +
                "Antes de seguir, escolha o seu *bairro* para calcular a taxa de entrega:\n\n" +
                "1️⃣ 🏠 Centro: R$ 5,00\n" +
                "2️⃣ 🏠 Vila Nova: R$ 7,00\n\n" +
                "Se o seu não está na lista, escreva *atendente*.",
            text,
        )
    }

    @Test
    fun `Outro bairro is the last numbered line with the city fee`() {
        val text = withEmojis.format(OrderReply.ChooseNeighborhood(listed + city, hasCityOption = true))
        assertEquals(
            "🏘️ *Qual é o seu bairro?*\n\n" +
                "1️⃣ 🏠 Centro: R$ 5,00\n" +
                "2️⃣ 🏠 Vila Nova: R$ 7,00\n" +
                "3️⃣ 🏠 Outro bairro: R$ 8,00",
            text,
        )
    }

    @Test
    fun `free city delivery is shown as entrega gratis`() {
        val text = plain.options(OrderReply.ChooseNeighborhood(listed + city.copy(deliveryFeeCents = 0L), hasCityOption = true))
        assertTrue(text.contains("3️⃣ Outro bairro: entrega grátis"))
    }

    @Test
    fun `earlier page omits the store footer when city option exists and numbers paging after Outro bairro`() {
        val first = plain.options(OrderReply.ChooseNeighborhood(listed, hasMore = true, hasCityOption = true))
        assertTrue(first.contains("3️⃣ Ver mais"))
        assertFalse(first.contains("atendente"))
        assertFalse(first.contains("Outro bairro:"))

        val last = plain.options(OrderReply.ChooseNeighborhood(listed + city, hasPrevious = true, hasCityOption = true))
        assertTrue(last.contains("3️⃣ Outro bairro: R$ 8,00\n\n4️⃣ Anteriores"))
        assertFalse(last.contains("atendente"))
    }

    @Test
    fun `after a location pin the list still shows Outro bairro and omits the store footer line`() {
        val text = plain.options(OrderReply.ChooseNeighborhood(listed + city, afterLocation = true, hasCityOption = true))
        assertTrue(text.contains("3️⃣ Outro bairro: R$ 8,00"))
        assertFalse(text.contains("atendente"))
        assertTrue(text.endsWith("3️⃣ Outro bairro: R$ 8,00"))
    }

    @Test
    fun `address request for Outro bairro asks for the neighborhood too`() {
        val text = withEmojis.format(OrderReply.AskAddressText("Outro bairro", askNeighborhood = true))
        assertEquals(
            "📝 *Qual é a rua, o número e o bairro?*\n" +
                "Se puder, mande um ponto de referência.",
            text,
        )
        assertEquals(
            "*Qual é a rua, o número e o bairro?*\n" +
                "Se puder, mande um ponto de referência.",
            plain.format(OrderReply.AskAddressText("Outro bairro", askNeighborhood = true)),
        )
    }

    @Test
    fun `address request for a listed neighborhood asks only street and number`() {
        val text = withEmojis.format(OrderReply.AskAddressText("Centro"))
        assertEquals(
            "📝 *Qual é a rua e o número?*\n" +
                "Se puder, mande um ponto de referência.",
            text,
        )
    }

    @Test
    fun `summary shows the city fee in the total`() {
        val line = CartLine(
            productId = "p-gelo",
            variantId = "v-gelo-5kg",
            temperature = Temperature.NONE,
            quantity = 1,
            unitPriceCents = 2200L,
            productName = "Gelo filtrado",
            variantLabel = "5 kg",
        )
        val review = OrderReply.Review(
            cart = listOf(line),
            neighborhood = "Outro bairro",
            deliveryFeeCents = 900L,
            addressDisplay = "Rua das Palmeiras, 123, Centro — Outro bairro",
            paymentMethod = PaymentMethod.PIX,
            eta = "30 a 45 min",
        )
        val text = plain.format(review)
        assertTrue(text.contains("Rua das Palmeiras, 123, Centro — Outro bairro: R$ 9,00"))
        assertTrue(text.contains("*Total: R$ 31,00*"))
    }
}
