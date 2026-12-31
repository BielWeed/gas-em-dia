package com.barberflow.app.adega.ui

import android.os.Looper
import android.os.SystemClock
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.AnnotatedString
import com.barberflow.app.adega.data.RoomCatalogRepository
import com.barberflow.app.adega.domain.Category
import com.barberflow.app.adega.domain.Product
import com.barberflow.app.adega.domain.ProductVariant
import com.barberflow.app.ui.FreshSandboxRunner
import com.barberflow.app.ui.RAPID_TAP_MS
import com.barberflow.app.ui.ShellHarness
import com.barberflow.app.ui.ShellTestActivity
import com.barberflow.app.ui.rapidTapClock
import com.barberflow.app.ui.shell.AppNavigationState
import com.barberflow.app.ui.shell.Destination
import com.barberflow.app.ui.shell.MainTab
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

/** Testes de tela da aba Cardápio (contagem, em falta num toque, cadastro/edição, validação e busca). */
@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h900dp")
class CardapioScreenTest : ShellHarness() {

    @After
    fun resetRapidTapClock() {
        rapidTapClock = SystemClock::uptimeMillis
    }

    private fun launchCardapio(): ShellTestActivity {
        return launch(AppNavigationState().navigate(Destination.Tab(MainTab.CARDAPIO)))
    }

    private fun <T> awaitDb(read: suspend () -> T, ok: (T) -> Boolean): T {
        var value = runBlocking { read() }
        var tries = 0
        while (!ok(value) && tries++ < 40) {
            Thread.sleep(25)
            settle()
            value = runBlocking { read() }
        }
        return value
    }

    private fun ShellTestActivity.findTextFields(label: String): List<SemanticsNode> =
        roots(this).asReversed().flatMap { it.walk().toList() }.filter { node ->
            node.config.contains(SemanticsActions.SetText) &&
                node.walk().any { child ->
                    child.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == label }
                }
        }

    private fun ShellTestActivity.setText(label: String, value: String, occurrence: Int = 0) {
        val fields = findTextFields(label)
        assertTrue(
            "esperava ao menos ${occurrence + 1} campo(s) '$label'; encontrou ${fields.size}; textos: ${texts(this)}",
            fields.size > occurrence,
        )
        val ok = fields[occurrence].config[SemanticsActions.SetText].action!!.invoke(AnnotatedString(value))
        check(ok) { "o campo '$label' (#$occurrence) recusou o texto '$value'" }
        settle()
    }

    private fun ShellTestActivity.setTextByContentDescription(description: String, value: String) {
        val node = roots(this).asReversed().flatMap { it.walk().toList() }.firstOrNull { candidate ->
            candidate.config.contains(SemanticsActions.SetText) &&
                candidate.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().contains(description)
        } ?: error("nenhum campo com descrição '$description'; textos: ${texts(this)}")
        val ok = node.config[SemanticsActions.SetText].action!!.invoke(AnnotatedString(value))
        check(ok) { "o campo '$description' recusou o texto '$value'" }
        settle()
    }

    private fun ShellTestActivity.toggleSwitchByContentDescription(description: String) {
        val node = roots(this).asReversed().flatMap { it.walk().toList() }.firstOrNull { candidate ->
            candidate.config.contains(SemanticsProperties.ToggleableState) &&
                candidate.config.contains(SemanticsActions.OnClick) &&
                candidate.walk().any { child ->
                    child.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().contains(description)
                }
        } ?: error("nenhum interruptor com descrição '$description'; textos: ${texts(this)}")
        val ok = node.config[SemanticsActions.OnClick].action!!.invoke()
        check(ok) { "o interruptor '$description' recusou o toque" }
        settle()
    }

    private fun ShellTestActivity.editableText(label: String, occurrence: Int = 0): String {
        val fields = findTextFields(label)
        assertTrue(
            "esperava ao menos ${occurrence + 1} campo(s) '$label'; encontrou ${fields.size}; textos: ${texts(this)}",
            fields.size > occurrence,
        )
        return fields[occurrence].config.getOrNull(SemanticsProperties.EditableText)?.text.orEmpty()
    }

    private fun ShellTestActivity.editableTextByContentDescription(description: String): String {
        val node = roots(this).asReversed().flatMap { it.walk().toList() }.firstOrNull { candidate ->
            candidate.config.contains(SemanticsActions.SetText) &&
                candidate.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().contains(description)
        } ?: error("nenhum campo com descrição '$description'; textos: ${texts(this)}")
        return node.config.getOrNull(SemanticsProperties.EditableText)?.text.orEmpty()
    }

    private fun ShellTestActivity.toggleState(label: String): ToggleableState? =
        roots(this).asReversed().flatMap { it.walk().toList() }.firstOrNull { node ->
            node.config.contains(SemanticsProperties.ToggleableState) &&
                node.walk().any { child ->
                    child.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == label }
                }
        }?.config?.getOrNull(SemanticsProperties.ToggleableState)

    private fun ShellTestActivity.awaitNotShowing(label: String) {
        var tries = 0
        while (texts(this).any { it == label } && tries++ < 40) {
            Thread.sleep(25)
            settle()
        }
    }

    private fun ShellTestActivity.awaitEnabled(label: String) {
        var tries = 0
        while (tries++ < 40) {
            val node = roots(this).asReversed().flatMap { it.walk().toList() }.firstOrNull { candidate ->
                candidate.config.contains(SemanticsActions.OnClick) &&
                    candidate.walk().any { child ->
                        child.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == label }
                    }
            }
            if (node != null && !node.config.contains(SemanticsProperties.Disabled)) return
            Thread.sleep(25)
            settle()
        }
    }

    @Test
    fun `shows count and out of stock line`() {
        val repo = RoomCatalogRepository(db)
        runBlocking {
            repo.saveCategory(Category("cat-beer", "Cervejas", sortOrder = 1))
            repo.saveProduct(Product("p1", "cat-beer", "Heineken 350 ml", isAlcoholic = true, inStock = true, sortOrder = 1))
            repo.saveVariant(ProductVariant("v1-lata", "p1", "Lata", naturalPriceCents = 650L, coldPriceCents = 650L, sortOrder = 1))
            repo.saveVariant(ProductVariant("v1-fardo", "p1", "Fardo 12", naturalPriceCents = 6990L, coldPriceCents = 6990L, sortOrder = 2))

            repo.saveProduct(Product("p2", "cat-beer", "Brahma Litrão", isAlcoholic = true, inStock = true, sortOrder = 2))
            repo.saveVariant(
                ProductVariant(
                    id = "v2",
                    productId = "p2",
                    label = "1 L",
                    naturalPriceCents = 999L,
                    coldPriceCents = 999L,
                    hasReturnableDeposit = true,
                    depositPriceCents = 800L,
                ),
            )

            repo.saveProduct(Product("p3", "cat-beer", "Skol 350 ml", isAlcoholic = true, inStock = false, sortOrder = 3))
            repo.saveVariant(ProductVariant("v3", "p3", "Lata", naturalPriceCents = 450L, coldPriceCents = 490L))

            // Produto arquivado não entra na contagem nem aparece na lista.
            repo.saveProduct(Product("p4", "cat-beer", "Antarctica Antiga", active = false, inStock = false, sortOrder = 4))
            repo.saveVariant(ProductVariant("v4", "p4", "Lata", naturalPriceCents = 400L, coldPriceCents = null))
        }

        val activity = launchCardapio()
        activity.shows(
            "3 PRODUTOS · 1 EM FALTA",
            "Produtos",
            "OUTROS",
            "+ Produto",
            "Heineken 350 ml",
            "R$ 6,50",
            "Brahma Litrão",
            "R$ 9,99 na troca",
            "Com o vasilhame: R$ 17,99",
            "Skol 350 ml",
            "Acabou. O robô não vende",
        )
        activity.doesNotShow("Antarctica Antiga")
    }

    @Test
    fun `switch marks product out of stock`() {
        val repo = RoomCatalogRepository(db)
        runBlocking {
            repo.saveCategory(Category("cat-beer", "Cervejas", sortOrder = 1))
            repo.saveProduct(Product("p-hnk", "cat-beer", "Heineken 350 ml", isAlcoholic = true, inStock = true))
            repo.saveVariant(ProductVariant("v-lata", "p-hnk", "Lata", naturalPriceCents = 650L, coldPriceCents = 690L))
        }

        val activity = launchCardapio()
        activity.shows("1 PRODUTO · 0 EM FALTA", "Heineken 350 ml")
        activity.doesNotShow("Acabou. O robô não vende")

        activity.toggleSwitchByContentDescription("Estoque de Heineken 350 ml")

        val snap = awaitDb({ repo.snapshot() }, { it.product("p-hnk")?.inStock == false })
        assertFalse(
            "tocar no interruptor deve gravar inStock = false",
            snap.product("p-hnk")!!.inStock,
        )
        activity.shows("1 PRODUTO · 1 EM FALTA", "Acabou. O robô não vende")
    }

    @Test
    fun `new product with exchange and container price is saved`() {
        val repo = RoomCatalogRepository(db)

        val activity = launchCardapio()
        activity.shows("Produtos", "+ Produto")
        activity.click("+ Produto")
        activity.shows("Novo produto", "Nome do produto", "Preço na troca", "Salvar produto")

        activity.setText("Nome do produto", "Gás P13")
        activity.setText("Preço na troca", "120,00")
        activity.setText("Preço do botijão", "200,00")
        activity.shows("O robô soma: R$ 320,00 com o botijão.")

        activity.click("Salvar produto")
        activity.shows("Produto salvo.", "GÁS", "Gás P13", "R$ 120,00 na troca", "Com o botijão: R$ 320,00")

        val snap = awaitDb({ repo.snapshot() }, { it.products.size == 1 && it.variants.size == 1 })
        assertEquals(1, snap.products.size)
        val savedProduct = snap.products.single()
        assertEquals("Gás P13", savedProduct.name)
        assertFalse(savedProduct.isAlcoholic)
        assertFalse(savedProduct.temperatureApplies)

        val variant = snap.variants.single { it.productId == savedProduct.id }
        assertEquals(12_000L, variant.naturalPriceCents)
        assertNull(variant.coldPriceCents)
        assertTrue(variant.hasReturnableDeposit)
        assertEquals(20_000L, variant.depositPriceCents)
    }

    @Test
    fun `invalid price is refused without saving`() {
        val repo = RoomCatalogRepository(db)

        val activity = launchCardapio()
        activity.shows("Produtos", "+ Produto")
        activity.click("+ Produto")
        activity.shows("Novo produto", "Salvar produto")

        activity.setText("Nome do produto", "Carvão 5 kg")
        activity.setText("Preço", "abc")
        activity.click("Salvar produto")

        val expectedError = "Preço inválido. Ex.: 120,00"
        activity.shows(expectedError)
        val allRoots = roots(activity)
        assertTrue("folha precisa continuar aberta após erro de preço", allRoots.size >= 2)
        val assertiveError = allRoots.drop(1).flatMap { it.walk().toList() }.firstOrNull { node ->
            node.config.getOrNull(SemanticsProperties.LiveRegion) == LiveRegionMode.Assertive &&
                node.walk().any { child ->
                    child.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == expectedError }
                }
        }
        assertNotNull("mensagem de erro de preço deve aparecer com liveRegion Assertive", assertiveError)

        Thread.sleep(100)
        settle()
        val snap = runBlocking { repo.snapshot() }
        assertTrue("nenhum produto pode ser salvo com preço inválido", snap.products.isEmpty())
        assertTrue("nenhuma variação pode ser salva com preço inválido", snap.variants.isEmpty())
    }

    @Test
    fun `zero price and returnable without deposit are refused, thousands saved`() {
        val repo = RoomCatalogRepository(db)

        val activity = launchCardapio()
        activity.shows("Produtos", "+ Produto")
        activity.click("+ Produto")
        activity.shows("Novo produto", "Salvar produto")

        activity.setText("Nome do produto", "Gás P13")
        activity.setText("Preço na troca", "0,00")
        activity.click("Salvar produto")
        activity.shows("O preço precisa ser maior que zero.")

        // Vender com o botijão ligado sem preço do botijão é recusado sem salvar.
        activity.setText("Preço na troca", "1.000")
        activity.click("Salvar produto")
        activity.shows("Informe o preço do botijão.")
        Thread.sleep(100)
        settle()
        val before = runBlocking { repo.snapshot() }
        assertTrue("nada pode ser salvo com vasilhame sem preço", before.products.isEmpty() && before.variants.isEmpty())

        activity.setText("Preço do botijão", "8")
        activity.click("Salvar produto")
        activity.shows("Produto salvo.")

        val snap = awaitDb({ repo.snapshot() }, { it.variants.size == 1 })
        val variant = snap.variants.single()
        assertEquals(100_000L, variant.naturalPriceCents)
        assertTrue(variant.hasReturnableDeposit)
        assertEquals(800L, variant.depositPriceCents)
    }

    @Test
    fun `search finds across groups ignoring accents`() {
        val repo = RoomCatalogRepository(db)
        runBlocking {
            repo.saveCategory(Category("cat-prod", "Produtos", sortOrder = 1))
            repo.saveProduct(Product("p-gas", "cat-prod", "Gás P13", isAlcoholic = false, temperatureApplies = false))
            repo.saveVariant(ProductVariant("v-gas", "p-gas", "Unidade", naturalPriceCents = 12_000L, coldPriceCents = null))
            repo.saveProduct(Product("p-water", "cat-prod", "Água 20 L", isAlcoholic = false, temperatureApplies = false))
            repo.saveVariant(ProductVariant("v-water", "p-water", "Unidade", naturalPriceCents = 1500L, coldPriceCents = null))
            repo.saveProduct(Product("p-beer", "cat-prod", "Heineken 350 ml", isAlcoholic = false, temperatureApplies = false))
            repo.saveVariant(ProductVariant("v-beer", "p-beer", "Unidade", naturalPriceCents = 650L, coldPriceCents = null))
            for (i in 1..6) {
                repo.saveProduct(Product("p-extra-$i", "cat-prod", "Produto $i", isAlcoholic = false, temperatureApplies = false))
                repo.saveVariant(ProductVariant("v-extra-$i", "p-extra-$i", "Unidade", naturalPriceCents = 1000L, coldPriceCents = null))
            }
        }

        val activity = launchCardapio()
        activity.shows("GÁS", "Gás P13", "ÁGUA", "Água 20 L", "OUTROS", "Heineken 350 ml")

        activity.setTextByContentDescription("Buscar produto", "agua")

        activity.shows("Água 20 L")
        activity.doesNotShow("Gás P13", "Heineken 350 ml")
    }

    @Test
    fun `editing clears legacy cold price and archiving works end to end`() {
        val repo = RoomCatalogRepository(db)
        runBlocking {
            repo.saveCategory(Category("cat-beer", "Cervejas", sortOrder = 1))
            repo.saveProduct(Product("p-gelo", "cat-beer", "Gelo 5 kg", temperatureApplies = true))
            repo.saveVariant(ProductVariant("v-gelo", "p-gelo", "5 kg", naturalPriceCents = 1400L, coldPriceCents = 1600L))
        }

        val activity = launchCardapio()
        activity.shows("OUTROS", "Gelo 5 kg")

        // 1) Editar produto legado com temperatura -> folha abre preço único e grava temperatureApplies = false e coldPriceCents = null.
        activity.awaitEnabled("Gelo 5 kg")
        activity.click("Gelo 5 kg")
        activity.shows("Editar produto", "Preço")
        assertEquals("14,00", activity.editableText("Preço"))
        activity.click("Salvar produto")
        activity.shows("Produto salvo.")
        activity.awaitNotShowing("Editar produto")

        val afterTempOff = awaitDb(
            { repo.snapshot() },
            { snap -> snap.product("p-gelo")?.temperatureApplies == false && snap.variant("v-gelo")?.coldPriceCents == null },
        )
        assertFalse(afterTempOff.product("p-gelo")!!.temperatureApplies)
        assertEquals(1400L, afterTempOff.variant("v-gelo")!!.naturalPriceCents)
        assertNull(afterTempOff.variant("v-gelo")!!.coldPriceCents)

        // 2) Excluir produto -> arquiva (active = false) sem apagar do banco.
        activity.awaitEnabled("Gelo 5 kg")
        activity.click("Gelo 5 kg")
        activity.shows("Editar produto", "Excluir produto")
        activity.awaitEnabled("Excluir produto")
        activity.click("Excluir produto")
        activity.shows("Excluir produto?", "Confirmar")
        activity.awaitEnabled("Confirmar")
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(RAPID_TAP_MS))
        activity.click("Confirmar")

        val afterArchive = awaitDb({ repo.snapshot() }, { it.product("p-gelo")?.active == false })
        assertNotNull("excluir produto não pode apagar o produto do banco", afterArchive.product("p-gelo"))
        assertFalse(afterArchive.product("p-gelo")!!.active)
        activity.shows("0 PRODUTOS · 0 EM FALTA")
        activity.awaitNotShowing("Editar produto")
        activity.doesNotShow("Gelo 5 kg")
    }

    @Test
    fun `stock switch requires count when empty, steps with plus and minus, and turning off saves null`() {
        val repo = RoomCatalogRepository(db)

        val activity = launchCardapio()
        activity.shows("Produtos", "+ Produto")
        activity.click("+ Produto")
        activity.shows("Novo produto")

        activity.setText("Nome do produto", "Carvão 5 kg")
        activity.setText("Preço", "25,00")
        activity.shows("Contar o estoque")

        assertEquals(ToggleableState.Off, activity.toggleState("Contar o estoque"))
        activity.doesNotShow("Quantos cheios?")

        activity.click("Contar o estoque")
        assertEquals(ToggleableState.On, activity.toggleState("Contar o estoque"))
        activity.shows(
            "Quantos cheios?",
            "Cada pedido do robô desconta na hora. No zero ele para de vender.",
        )
        assertEquals("", activity.editableTextByContentDescription("Quantos cheios ainda tem"))

        // Salvar com estoque ligado sem número mostra erro e não grava.
        activity.click("Salvar produto")
        val expectedError = "Diga quantos ainda tem."
        activity.shows(expectedError)
        val allRoots = roots(activity)
        assertTrue("folha precisa continuar aberta após erro de estoque", allRoots.size >= 2)
        val assertiveError = allRoots.drop(1).flatMap { it.walk().toList() }.firstOrNull { node ->
            node.config.getOrNull(SemanticsProperties.LiveRegion) == LiveRegionMode.Assertive &&
                node.walk().any { child ->
                    child.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == expectedError }
                }
        }
        assertNotNull("erro de estoque deve ter liveRegion Assertive", assertiveError)
        Thread.sleep(100)
        settle()
        assertTrue("nada pode ser salvo com estoque ligado sem número", runBlocking { repo.snapshot().products }.isEmpty())

        // Número acima do teto também é recusado sem salvar; limpar volta ao campo vazio.
        activity.setTextByContentDescription("Quantos cheios ainda tem", "100000")
        activity.click("Salvar produto")
        activity.shows("Informe um número entre 0 e 99.999.")
        activity.setTextByContentDescription("Quantos cheios ainda tem", "")

        // + e − ajustam o número e Salvar grava stockCount.
        activity.click("+")
        assertEquals("1", activity.editableTextByContentDescription("Quantos cheios ainda tem"))
        activity.click("+")
        activity.click("+")
        assertEquals("3", activity.editableTextByContentDescription("Quantos cheios ainda tem"))
        activity.click("−")
        assertEquals("2", activity.editableTextByContentDescription("Quantos cheios ainda tem"))

        activity.click("Salvar produto")
        activity.awaitNotShowing("Novo produto")

        val snapWithStock = awaitDb({ repo.snapshot() }, { it.variants.singleOrNull()?.stockCount == 2 })
        assertEquals(2, snapWithStock.variants.single().stockCount)
        activity.shows("Carvão 5 kg", "Restam 2")

        // Desligar "Contar o estoque" e salvar grava null.
        activity.awaitEnabled("Carvão 5 kg")
        activity.click("Carvão 5 kg")
        activity.shows("Editar produto")
        assertEquals(ToggleableState.On, activity.toggleState("Contar o estoque"))
        assertEquals("2", activity.editableTextByContentDescription("Quantos cheios ainda tem"))

        activity.click("Contar o estoque")
        assertEquals(ToggleableState.Off, activity.toggleState("Contar o estoque"))
        activity.doesNotShow("Quantos cheios?")
        activity.click("Salvar produto")
        activity.awaitNotShowing("Editar produto")

        val snapWithoutStock = awaitDb({ repo.snapshot() }, { it.variants.singleOrNull()?.stockCount == null })
        assertNull(snapWithoutStock.variants.single().stockCount)
        activity.awaitNotShowing("Restam 2")
        activity.doesNotShow("Restam 2")
    }

    private fun seedCountedProduct(repo: RoomCatalogRepository) = runBlocking {
        repo.saveCategory(Category("cat-beer", "Cervejas", sortOrder = 1))
        repo.saveProduct(Product("p1", "cat-beer", "Heineken 350 ml", isAlcoholic = true, sortOrder = 1))
        repo.saveVariant(
            ProductVariant("v1", "p1", "Lata", naturalPriceCents = 650L, coldPriceCents = 690L, stockCount = 5, sortOrder = 0),
        )
    }

    @Test
    fun `saving without touching the count keeps what the robot sold while the sheet was open`() {
        val repo = RoomCatalogRepository(db)
        seedCountedProduct(repo)

        val activity = launchCardapio()
        activity.awaitEnabled("Heineken 350 ml")
        activity.click("Heineken 350 ml")
        activity.shows("Editar produto", "Quantos cheios?")
        assertEquals("5", activity.editableTextByContentDescription("Quantos cheios ainda tem"))

        // Com a folha aberta, o robô vende 2 (desconto real do banco, como o OrderStore faz).
        assertEquals(1, runBlocking { db.catalog().decrementStock("v1", 2) })
        assertEquals(3, runBlocking { repo.snapshot() }.variant("v1")!!.stockCount)

        // A dona só muda o preço e salva, sem tocar na contagem.
        activity.setText("Preço", "7,00")
        activity.click("Salvar produto")

        val snap = awaitDb({ repo.snapshot() }, { it.variant("v1")?.naturalPriceCents == 700L })
        assertEquals(700L, snap.variant("v1")!!.naturalPriceCents)
        assertEquals("a venda do robô não pode ser desfeita", 3, snap.variant("v1")!!.stockCount)
    }

    @Test
    fun `the plus button adds to what is left after a sale with the sheet open`() {
        val repo = RoomCatalogRepository(db)
        seedCountedProduct(repo)

        val activity = launchCardapio()
        activity.awaitEnabled("Heineken 350 ml")
        activity.click("Heineken 350 ml")
        activity.shows("Editar produto", "Quantos cheios?")
        assertEquals(1, runBlocking { db.catalog().decrementStock("v1", 2) })

        activity.click("+")
        assertEquals("6", activity.editableTextByContentDescription("Quantos cheios ainda tem"))
        activity.setText("Preço", "7,00")
        activity.click("Salvar produto")

        val snap = awaitDb({ repo.snapshot() }, { it.variant("v1")?.naturalPriceCents == 700L })
        assertEquals(4, snap.variant("v1")!!.stockCount)
    }

    @Test
    fun `buttons after a typed count are still a recount`() {
        val repo = RoomCatalogRepository(db)
        seedCountedProduct(repo)

        val activity = launchCardapio()
        activity.awaitEnabled("Heineken 350 ml")
        activity.click("Heineken 350 ml")
        activity.shows("Editar produto", "Quantos cheios?")
        assertEquals(1, runBlocking { db.catalog().decrementStock("v1", 2) })

        activity.setTextByContentDescription("Quantos cheios ainda tem", "10")
        activity.click("+")
        activity.click("Salvar produto")

        val snap = awaitDb({ repo.snapshot() }, { it.variant("v1")?.stockCount == 11 })
        assertEquals(11, snap.variant("v1")!!.stockCount)
    }

    @Test
    fun `turning on a product with the count at zero does not say it is back on sale`() {
        val gas = Product("p1", "c", "Gás P13")
        fun variant(count: Int?) = ProductVariant("v1", "p1", "Unidade", naturalPriceCents = 12_000L, coldPriceCents = null, stockCount = count)
        assertEquals("A contagem de Gás P13 está em 0. Toque no produto e informe quantos chegaram.", backOnSaleMessage(gas, listOf(variant(0))))
        assertEquals("Gás P13 voltou para a venda.", backOnSaleMessage(gas, listOf(variant(1))))
        assertEquals("Gás P13 voltou para a venda.", backOnSaleMessage(gas, listOf(variant(null))))
        assertEquals("Gás P13 voltou para a venda.", backOnSaleMessage(gas, listOf(variant(0), variant(3).copy(id = "v2"))))
    }

    @Test
    fun `saving a count the owner typed wins over what the robot sold`() {
        val repo = RoomCatalogRepository(db)
        seedCountedProduct(repo)

        val activity = launchCardapio()
        activity.awaitEnabled("Heineken 350 ml")
        activity.click("Heineken 350 ml")
        activity.shows("Editar produto", "Quantos cheios?")

        assertEquals(1, runBlocking { db.catalog().decrementStock("v1", 2) })

        activity.setTextByContentDescription("Quantos cheios ainda tem", "10")
        activity.click("Salvar produto")

        val snap = awaitDb({ repo.snapshot() }, { it.variant("v1")?.stockCount == 10 })
        assertEquals(10, snap.variant("v1")!!.stockCount)
    }

    @Test
    fun `saving without price announces error on the product screen`() {
        val repo = RoomCatalogRepository(db)

        val activity = launchCardapio()
        activity.click("+ Produto")
        activity.shows("Novo produto")
        activity.setText("Nome do produto", "Carvão 5 kg")
        activity.click("Salvar produto")

        val notice = "Informe o preço."
        activity.shows(notice)
        val announced = roots(activity).last().walk().firstOrNull { node ->
            node.config.getOrNull(SemanticsProperties.LiveRegion) == LiveRegionMode.Assertive &&
                node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == notice }
        }
        assertNotNull("aviso com liveRegion Assertive na tela do produto", announced)
        assertTrue(runBlocking { repo.snapshot().products }.isEmpty())
    }

    @Test
    fun `the validation notice is announced again on every Salvar`() {
        val activity = launchCardapio()
        activity.click("+ Produto")
        activity.shows("Novo produto")

        val prefix = "Informe o nome do produto.\nInforme o preço."
        fun notice(): String? = roots(activity).last().walk().firstNotNullOfOrNull { node ->
            node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
                .firstOrNull { it.startsWith(prefix) }
        }
        activity.click("Salvar produto")
        val first = notice()
        assertNotNull(first)
        activity.click("Salvar produto")
        val second = notice()
        assertNotNull(second)
        assertTrue("o texto muda para o leitor de tela reanunciar: [$first] [$second]", first != second)
    }

    @Test
    fun `cardapio shows Restam 3, Esgotado, and Em falta wins over stock count`() {
        val repo = RoomCatalogRepository(db)
        runBlocking {
            repo.saveCategory(Category("cat-beer", "Cervejas", sortOrder = 1))

            repo.saveProduct(Product("p-low", "cat-beer", "Heineken 350 ml", isAlcoholic = true, inStock = true, sortOrder = 1))
            repo.saveVariant(
                ProductVariant(
                    id = "v-low",
                    productId = "p-low",
                    label = "Lata",
                    naturalPriceCents = 650L,
                    coldPriceCents = 690L,
                    stockCount = 3,
                ),
            )

            repo.saveProduct(Product("p-zero", "cat-beer", "Brahma 350 ml", isAlcoholic = true, inStock = true, sortOrder = 2))
            repo.saveVariant(
                ProductVariant(
                    id = "v-zero",
                    productId = "p-zero",
                    label = "Lata",
                    naturalPriceCents = 490L,
                    coldPriceCents = 550L,
                    stockCount = 0,
                ),
            )

            repo.saveProduct(Product("p-missing", "cat-beer", "Skol 350 ml", isAlcoholic = true, inStock = false, sortOrder = 3))
            repo.saveVariant(
                ProductVariant(
                    id = "v-missing",
                    productId = "p-missing",
                    label = "Lata",
                    naturalPriceCents = 450L,
                    coldPriceCents = 490L,
                    stockCount = 4,
                ),
            )
        }

        val activity = launchCardapio()
        activity.shows(
            "Heineken 350 ml",
            "Restam 3",
            "Brahma 350 ml",
            "Esgotado",
            "Skol 350 ml",
            "Acabou. O robô não vende",
        )
        activity.doesNotShow("Restam 4")
    }

    @Test
    fun `header counts a product whose only package is missing`() {
        val repo = RoomCatalogRepository(db)
        runBlocking {
            repo.saveCategory(Category("cat-beer", "Cervejas", sortOrder = 1))
            repo.saveProduct(
                Product("p-miss", "cat-beer", "Heineken 350 ml", isAlcoholic = false, temperatureApplies = false, sortOrder = 1),
            )
            repo.saveVariant(
                ProductVariant("v-miss", "p-miss", "Unidade", 650L, null, naturalInStock = false, coldInStock = false),
            )
            repo.saveProduct(
                Product("p-ok", "cat-beer", "Brahma 350 ml", isAlcoholic = false, temperatureApplies = false, sortOrder = 2),
            )
            repo.saveVariant(ProductVariant("v-ok", "p-ok", "Unidade", naturalPriceCents = 490L, coldPriceCents = null))
        }

        launchCardapio().shows("Em falta", "2 PRODUTOS · 1 EM FALTA")
    }

    private fun ShellTestActivity.awaitSwitchEnabled(description: String) {
        var tries = 0
        while (tries++ < 40) {
            val node = roots(this).asReversed().flatMap { it.walk().toList() }.firstOrNull { candidate ->
                candidate.config.contains(SemanticsProperties.ToggleableState) &&
                    candidate.config.contains(SemanticsActions.OnClick) &&
                    candidate.walk().any { child ->
                        child.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().contains(description)
                    }
            }
            if (node != null && !node.config.contains(SemanticsProperties.Disabled)) return
            Thread.sleep(25)
            settle()
        }
        error("interruptor '$description' continuou desligado")
    }

    private fun waitForAnyWrite() = repeat(10) {
        Thread.sleep(30)
        settle()
    }

    @Test
    fun `closing product sheet ignores an immediate tap on another product stock switch`() {
        var tapAt = 10_000L
        rapidTapClock = { tapAt }
        val repo = RoomCatalogRepository(db)
        runBlocking {
            repo.saveCategory(Category("cat-beer", "Cervejas", sortOrder = 1))
            repo.saveProduct(Product("p1", "cat-beer", "Heineken 350 ml", isAlcoholic = true, inStock = true, sortOrder = 1))
            repo.saveVariant(ProductVariant("v1", "p1", "Lata", naturalPriceCents = 650L, coldPriceCents = 690L))
            repo.saveProduct(Product("p2", "cat-beer", "Brahma 350 ml", isAlcoholic = true, inStock = true, sortOrder = 2))
            repo.saveVariant(ProductVariant("v2", "p2", "Lata", naturalPriceCents = 490L, coldPriceCents = 550L))
        }

        val activity = launchCardapio()
        activity.shows("Heineken 350 ml", "Brahma 350 ml")

        // 1) "Salvar produto" fecha a folha e o segundo toque cai na chave de estoque de outro produto.
        activity.click("Heineken 350 ml")
        activity.shows("Editar produto", "Salvar produto")
        activity.click("Salvar produto")
        activity.shows("Produto salvo.")
        activity.awaitNotShowing("Editar produto")
        activity.awaitSwitchEnabled("Estoque de Brahma 350 ml")

        tapAt += 200L
        activity.toggleSwitchByContentDescription("Estoque de Brahma 350 ml")
        waitForAnyWrite()
        assertTrue(
            "segundo toque após Salvar produto não pode mudar o estoque de outro produto",
            runBlocking { repo.snapshot().product("p2")?.inStock } == true,
        )

        // 2) "Excluir produto" fecha a folha e o segundo toque cai na chave de estoque de outro produto.
        tapAt += 500L
        activity.awaitEnabled("Heineken 350 ml")
        activity.click("Heineken 350 ml")
        activity.shows("Editar produto", "Excluir produto")
        activity.awaitEnabled("Excluir produto")
        activity.click("Excluir produto")
        activity.shows("Excluir produto?", "Confirmar")
        activity.awaitEnabled("Confirmar")
        tapAt += RAPID_TAP_MS
        activity.click("Confirmar")
        awaitDb({ repo.snapshot() }, { it.product("p1")?.active == false })
        activity.awaitNotShowing("Editar produto")
        activity.awaitSwitchEnabled("Estoque de Brahma 350 ml")

        tapAt += 200L
        activity.toggleSwitchByContentDescription("Estoque de Brahma 350 ml")
        waitForAnyWrite()
        assertTrue(
            "segundo toque após Excluir produto não pode mudar o estoque de outro produto",
            runBlocking { repo.snapshot().product("p2")?.inStock } == true,
        )

        // Depois do intervalo, um toque de verdade na chave grava.
        tapAt += 500L
        activity.toggleSwitchByContentDescription("Estoque de Brahma 350 ml")
        val snap = awaitDb({ repo.snapshot() }, { it.product("p2")?.inStock == false })
        assertFalse("um toque de verdade marca o outro produto em falta", snap.product("p2")!!.inStock)
    }

    @Test
    fun `two different product stock switches tapped 100ms apart both save`() {
        var tapAt = 10_000L
        rapidTapClock = { tapAt }
        val repo = RoomCatalogRepository(db)
        runBlocking {
            repo.saveCategory(Category("cat-beer", "Cervejas", sortOrder = 1))
            repo.saveProduct(Product("p1", "cat-beer", "Heineken 350 ml", isAlcoholic = true, inStock = true, sortOrder = 1))
            repo.saveVariant(ProductVariant("v1", "p1", "Lata", naturalPriceCents = 650L, coldPriceCents = 690L))
            repo.saveProduct(Product("p2", "cat-beer", "Brahma 350 ml", isAlcoholic = true, inStock = true, sortOrder = 2))
            repo.saveVariant(ProductVariant("v2", "p2", "Lata", naturalPriceCents = 490L, coldPriceCents = 550L))
        }

        val activity = launchCardapio()
        activity.shows("Heineken 350 ml", "Brahma 350 ml")

        activity.toggleSwitchByContentDescription("Estoque de Heineken 350 ml")
        awaitDb({ repo.snapshot() }, { it.product("p1")?.inStock == false })
        activity.awaitSwitchEnabled("Estoque de Brahma 350 ml")

        tapAt += 100L
        activity.toggleSwitchByContentDescription("Estoque de Brahma 350 ml")
        val snap = awaitDb({ repo.snapshot() }, { it.product("p2")?.inStock == false })
        assertFalse("primeiro produto ficou em falta", snap.product("p1")!!.inStock)
        assertFalse("segundo produto também grava com 100 ms de diferença", snap.product("p2")!!.inStock)
    }

    @Test
    fun `double tap on tirar do cardapio does not confirm the archive dialog`() {
        var tapAt = 10_000L
        rapidTapClock = { tapAt }
        val repo = RoomCatalogRepository(db)
        runBlocking {
            repo.saveCategory(Category("cat-beer", "Cervejas", sortOrder = 1))
            repo.saveProduct(Product("p1", "cat-beer", "Heineken 350 ml", isAlcoholic = true, inStock = true, sortOrder = 1))
            repo.saveVariant(ProductVariant("v1", "p1", "Lata", naturalPriceCents = 650L, coldPriceCents = 690L))
        }

        val activity = launchCardapio()
        activity.shows("Heineken 350 ml")
        activity.click("Heineken 350 ml")
        activity.shows("Editar produto", "Excluir produto")
        activity.awaitEnabled("Excluir produto")
        activity.click("Excluir produto")
        activity.shows("Excluir produto?", "Confirmar")
        activity.awaitEnabled("Confirmar")

        tapAt += 200L
        activity.click("Confirmar")
        waitForAnyWrite()
        activity.shows("Excluir produto?", "Confirmar")
        assertTrue(
            "segundo toque em Excluir produto não pode confirmar arquivamento",
            runBlocking { repo.snapshot().product("p1")?.active } == true,
        )

        tapAt += RAPID_TAP_MS
        activity.click("Confirmar")
        val snap = awaitDb({ repo.snapshot() }, { it.product("p1")?.active == false })
        assertFalse("um toque de verdade arquiva o produto", snap.product("p1")!!.active)
    }

    @Test
    fun `at fontScale 2f add product button sits inline above first product without overlapping`() {
        val repo = RoomCatalogRepository(db)
        runBlocking {
            repo.saveCategory(Category("cat-beer", "Cervejas", sortOrder = 1))
            repo.saveProduct(Product("p1", "cat-beer", "Heineken 350 ml", isAlcoholic = true, inStock = true, sortOrder = 1))
            repo.saveVariant(ProductVariant("v1", "p1", "Lata", naturalPriceCents = 650L, coldPriceCents = 690L))
        }

        ShellTestActivity.fontScale = 2f
        val activity = launchCardapio()
        activity.shows("Produtos", "+ Produto", "OUTROS", "Heineken 350 ml")

        fun clickableNode(label: String): SemanticsNode =
            roots(activity).asReversed().flatMap { it.walk().toList() }.first { node ->
                node.config.contains(SemanticsActions.OnClick) &&
                    node.walk().any { child -> child.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == label } }
            }

        val headerBounds = clickableNode("Instalação").boundsInRoot
        val addBounds = clickableNode("+ Produto").boundsInRoot
        val firstProductBounds = clickableNode("Heineken 350 ml").boundsInRoot

        assertTrue(
            "em 2x '+ Produto' ($addBounds) deve ficar abaixo do cabeçalho ($headerBounds)",
            headerBounds.bottom <= addBounds.top + 0.5f,
        )
        assertTrue(
            "em 2x '+ Produto' ($addBounds) deve ficar acima do 1º produto ($firstProductBounds) sem sobrepor",
            addBounds.bottom <= firstProductBounds.top + 0.5f,
        )
        val density = activity.resources.displayMetrics.density
        assertTrue(
            "em 2x '+ Produto' precisa ter altura mínima de 48dp; teve ${addBounds.height / density}dp",
            addBounds.height / density >= 47.5f,
        )

        activity.click("+ Produto")
        activity.shows("Novo produto", "Nome do produto")
    }
}
