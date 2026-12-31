package com.barberflow.app.adega.ui

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import com.barberflow.app.adega.data.RoomCatalogRepository
import com.barberflow.app.adega.domain.Category
import com.barberflow.app.adega.domain.Product
import com.barberflow.app.adega.domain.ProductVariant
import com.barberflow.app.ui.ClientesSheetHarness
import com.barberflow.app.ui.FreshSandboxRunner
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Folha do produto (`ProductEditSheet`) em 320 dp com letra 2x: "Salvar produto" fica em cima e
 * "Excluir produto" embaixo, ambos de largura cheia, inteiros na raiz, >= 44 dp e acionáveis.
 */
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = "w320dp-h640dp-xhdpi")
class VariantSheetLetraGrandeTest : ClientesSheetHarness() {
    private val categoria = Category("cat-beer", "Cervejas", sortOrder = 1)
    private val produto = Product("p1", categoria.id, "Heineken 350 ml", isAlcoholic = false, temperatureApplies = false, sortOrder = 1)
    private val lata = ProductVariant("v1", produto.id, "Unidade", naturalPriceCents = 650L, coldPriceCents = null, sortOrder = 0)

    private fun abrirFolhaProduto(onSaved: () -> Unit = {}) {
        runBlocking {
            val repo = RoomCatalogRepository(db)
            repo.saveCategory(categoria)
            repo.saveProduct(produto)
            repo.saveVariant(lata)
        }
        mostrar(fontScale = 2f) {
            ProductEditSheet(
                db = db,
                host = hostAgora(),
                categories = listOf(categoria),
                existing = produto,
                existingVariants = listOf(lata),
                initialCategoryId = categoria.id,
                defaultSortOrder = 1,
                sessionKey = 1,
                onDismiss = {},
                onSaved = { onSaved() },
                onArchived = {},
            )
        }
        repeat(3) { settle() }
        mostra("Editar produto")
    }

    private fun rolarFolhaDoTopoAteOFim() {
        var tentativas = 0
        while (tentativas++ < 20) {
            val rolavel = roots().last().walk().firstOrNull {
                it.config.contains(SemanticsActions.ScrollBy) &&
                    it.config.contains(SemanticsProperties.VerticalScrollAxisRange)
            } ?: break
            val eixo = rolavel.config[SemanticsProperties.VerticalScrollAxisRange]
            val restante = eixo.maxValue() - eixo.value()
            if (restante <= 1f) break
            val moveu = rolavel.config[SemanticsActions.ScrollBy].action?.invoke(0f, minOf(400f, restante)) == true
            if (!moveu) break
            repeat(3) { settle() }
        }
    }

    private fun confereBotaoInteiroNaRaiz(no: SemanticsNode, nome: String) {
        val raiz = roots().last().boundsInRoot
        val b = no.boundsInRoot
        assertTrue("$nome precisa ter largura e altura visíveis; bounds=$b", b.width > 0f && b.height > 0f)
        assertTrue(
            "$nome saiu da raiz ($raiz): bounds=$b",
            b.left >= raiz.left - 0.5f &&
                b.right <= raiz.right + 0.5f &&
                b.top >= raiz.top - 0.5f &&
                b.bottom <= raiz.bottom + 0.5f,
        )
        assertTrue(
            "$nome foi cortado: visível=${b.width}x${b.height}, medido=${no.size.width}x${no.size.height}",
            b.width >= no.size.width - 1f && b.height >= no.size.height - 1f,
        )
        assertTrue(
            "$nome precisa de toque >= 44 dp; veio ${no.widthDp()}x${no.heightDp()} dp",
            no.heightDp() >= 44f && no.widthDp() >= 44f,
        )
        assertTrue(
            "$nome precisa de altura visível >= 44 dp; veio ${b.height / density} dp",
            b.height / density >= 44f,
        )
    }

    @Test
    fun `salvar produto stacks above excluir produto full width on 320dp at fontScale 2f and applies edit`() {
        var salvos = 0
        abrirFolhaProduto(onSaved = { salvos++ })
        digitar("Preço", "7,50")
        rolarFolhaDoTopoAteOFim()

        val salvar = clickableWithText("Salvar produto")
        val excluir = clickableWithText("Excluir produto")
        confereBotaoInteiroNaRaiz(salvar, "Salvar produto")
        confereBotaoInteiroNaRaiz(excluir, "Excluir produto")
        assertTrue(
            "Salvar produto deve ficar acima de Excluir produto: salvar=${salvar.boundsInRoot}, excluir=${excluir.boundsInRoot}",
            excluir.boundsInRoot.top >= salvar.boundsInRoot.bottom - 1f,
        )
        assertTrue("Salvar produto ocupa a largura cheia (272 dp); veio ${salvar.widthDp()} dp", salvar.widthDp() >= 260f)
        assertTrue("Excluir produto ocupa a largura cheia (272 dp); veio ${excluir.widthDp()} dp", excluir.widthDp() >= 260f)
        confereInteiro(unmergedTextInside("Salvar produto", salvar.boundsInRoot), "Salvar produto 2x")
        confereInteiro(unmergedTextInside("Excluir produto", excluir.boundsInRoot), "Excluir produto 2x")

        clicar("Salvar produto")
        esperar("produto foi salvo") { salvos == 1 }
        assertEquals(750L, runBlocking { RoomCatalogRepository(db).snapshot().variant(lata.id)?.naturalPriceCents })
    }

    @Test
    fun `excluir produto on 320dp at fontScale 2f is whole and opens confirmation`() {
        abrirFolhaProduto()
        rolarFolhaDoTopoAteOFim()

        val excluir = clickableWithText("Excluir produto")
        confereBotaoInteiroNaRaiz(excluir, "Excluir produto")

        clicar("Excluir produto")
        mostra("Excluir produto?", "Confirmar", "Voltar")
    }
}
