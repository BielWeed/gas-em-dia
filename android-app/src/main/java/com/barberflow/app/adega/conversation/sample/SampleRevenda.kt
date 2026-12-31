package com.barberflow.app.adega.conversation.sample

import com.barberflow.app.adega.domain.Category
import com.barberflow.app.adega.domain.Neighborhood
import com.barberflow.app.adega.domain.PLAIN_VARIANT_LABEL
import com.barberflow.app.adega.domain.Product
import com.barberflow.app.adega.domain.ProductVariant
import com.barberflow.app.adega.domain.StoreHours
import com.barberflow.app.adega.domain.StoreSettings
import java.time.ZoneId

/** Conjunto completo de loja, bairros e cardápio de exemplo para testes e tela "Testar o robô". */
data class SampleStore(
    val settings: StoreSettings,
    val hours: List<StoreHours>,
    val neighborhoods: List<Neighborhood>,
    val categories: List<Category>,
    val products: List<Product>,
    val variants: List<ProductVariant>,
) {
    /** Cria um [InMemoryAdega] já populado com todos os dados desta loja de exemplo. */
    fun toInMemory(
        nextOrderNumber: Int = 1,
        zone: ZoneId = ZoneId.of("America/Sao_Paulo"),
    ): InMemoryAdega = InMemoryAdega(nextOrderNumber = nextOrderNumber, zone = zone).apply {
        seed(this@SampleStore)
    }
}

/** A revenda de exemplo da tela "Testar o robô". Nome, chave Pix e preços inventados. */
object SampleRevenda {
    const val GAS_P13 = "p-gas-p13"
    const val GAS_P45 = "p-gas-p45"
    const val AGUA_20L = "p-agua-20l"
    const val CARVAO = "p-carvao"

    fun gasDoBairro(): SampleStore = SampleStore(
        settings = StoreSettings(
            storeName = "Gás do Bairro",
            isOpen = true,
            useSchedule = false,
            alcoholCutoffEnabled = false,
            minOrderCents = 0L,
            estimatedDeliveryMinMinutes = 30,
            estimatedDeliveryMaxMinutes = 45,
            deliveryTimeConfigured = true,
            acceptPix = true,
            acceptCardOnDelivery = true,
            acceptCash = true,
            acceptGasVoucher = true,
            pixKey = "gasdobairro@exemplo.com",
            pixHolderName = "Gás do Bairro",
            newNumberPixFirst = false,
            maxOpenOrdersPerClient = 2,
            maxUnitsPerItem = 50,
        ),
        hours = emptyList(),
        neighborhoods = listOf(
            Neighborhood("nb-centro", "Centro", deliveryFeeCents = 0L, sortOrder = 1),
            Neighborhood("nb-boa-vista", "Boa Vista", deliveryFeeCents = 500L, sortOrder = 2),
            Neighborhood("nb-jardim", "Jardim América", deliveryFeeCents = 800L, sortOrder = 3),
        ),
        categories = listOf(Category(CATEGORY, "Produtos", sortOrder = 0)),
        products = listOf(
            Product(id = GAS_P13, categoryId = CATEGORY, name = "Gás P13", description = "cozinha", temperatureApplies = false, sortOrder = 1),
            Product(id = GAS_P45, categoryId = CATEGORY, name = "Gás P45", temperatureApplies = false, sortOrder = 2),
            Product(id = AGUA_20L, categoryId = CATEGORY, name = "Água 20 L", temperatureApplies = false, sortOrder = 3),
            Product(id = CARVAO, categoryId = CATEGORY, name = "Carvão 5 kg", temperatureApplies = false, sortOrder = 4),
        ),
        variants = listOf(
            unit(GAS_P13, priceCents = 12_000L, containerCents = 20_000L),
            unit(GAS_P45, priceCents = 45_000L, containerCents = 0L),
            unit(AGUA_20L, priceCents = 1_500L, containerCents = 3_000L),
            unit(CARVAO, priceCents = 2_500L, containerCents = null),
        ),
    )

    private const val CATEGORY = "cat-produtos"

    /** [containerCents]: `null` = sem vasilhame; zero = só na troca. */
    private fun unit(productId: String, priceCents: Long, containerCents: Long?) = ProductVariant(
        id = "$productId-un",
        productId = productId,
        label = PLAIN_VARIANT_LABEL,
        naturalPriceCents = priceCents,
        coldPriceCents = null,
        hasReturnableDeposit = containerCents != null,
        depositPriceCents = containerCents ?: 0L,
    )
}
