package com.barberflow.app.adega.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.room.withTransaction
import com.barberflow.app.LocalOperationalExecutionState
import com.barberflow.app.adega.data.RoomCatalogRepository
import com.barberflow.app.adega.domain.Category
import com.barberflow.app.adega.domain.Cents
import com.barberflow.app.adega.domain.GoodsKind
import com.barberflow.app.adega.domain.Product
import com.barberflow.app.adega.domain.ProductVariant
import com.barberflow.app.adega.domain.goodsOf
import com.barberflow.app.contatos.takeCodePointsSafe
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.screens.ScreenHost
import com.barberflow.app.ui.FeedbackNotice
import com.barberflow.app.ui.FolhaSemVoltarProprio
import com.barberflow.app.ui.RapidTapGuard
import com.barberflow.app.ui.VoltarDaFolha
import com.barberflow.app.ui.estiloSemPartirPalavra
import com.barberflow.app.ui.finishDespiteRotation
import com.barberflow.app.ui.ladosLivres
import com.barberflow.app.ui.rememberFechamentoDaFolha
import com.barberflow.app.ui.runInsideOverlay
import com.barberflow.app.ui.topoLivreDaFolha
import com.barberflow.app.ui.updateScreenAfterSave
import java.util.Locale
import java.util.UUID

private val PT_BR: Locale = Locale.forLanguageTag("pt-BR")

private const val PRODUCT_NAME_MAX_LENGTH = 80
private const val INVALID_PRICE_MESSAGE = "Preço inválido. Ex.: 120,00"
private const val ZERO_PRICE_MESSAGE = "O preço precisa ser maior que zero."
private val SHEET_VERTICAL_PADDING = 8.dp
internal const val VARIANT_ERRORS_NOTICE = "Confira as embalagens marcadas em vermelho."
private const val MISSING_STOCK_COUNT_MESSAGE = "Diga quantos ainda tem."
private const val STOCK_HELP_TEXT =
    "Cada pedido do robô desconta na hora. No zero ele para de vender."
private const val COPY_NAME_SUFFIX = " (cópia)"
// Contagem nunca é negativa, então -1 representa "sem leitura" no estado salvo da folha.
private const val STOCK_SEEN_NONE = -1
private const val STOCK_COUNT_MAX_DIGITS = 6
private val STOCK_COUNT_DIGITS = Regex("^[0-9]+$")

internal data class PackagingPreset(
    val chipLabel: String,
    val fillValue: String,
)

internal val PACKAGING_PRESETS: List<PackagingPreset> = listOf(
    PackagingPreset("Unidade", "Unidade"),
    PackagingPreset("Lata", "Lata"),
    PackagingPreset("Long neck", "Long neck"),
    PackagingPreset("Garrafa", "Garrafa"),
    PackagingPreset("Fardo 6", "Fardo com 6"),
    PackagingPreset("Fardo 12", "Fardo com 12"),
    PackagingPreset("Fardo 15", "Fardo com 15"),
    PackagingPreset("Caixa 24", "Caixa com 24"),
)

internal fun copiedProductName(originalName: String): String {
    val trimmed = originalName.trim()
    val maxBase = PRODUCT_NAME_MAX_LENGTH - COPY_NAME_SUFFIX.length
    val base = if (trimmed.length <= maxBase) trimmed else takeCodePointsSafe(trimmed, maxBase).trimEnd()
    return "$base$COPY_NAME_SUFFIX"
}

internal fun parseStockCountInput(raw: String): Int? {
    val trimmed = raw.trim()
    if (trimmed.isEmpty() || !STOCK_COUNT_DIGITS.matches(trimmed)) return null
    return trimmed.toIntOrNull()?.takeIf { it in 0..ProductVariant.MAX_STOCK_COUNT }
}

internal fun productSaveErrorSummary(
    nameError: String? = null,
    categoryError: String? = null,
    variantsError: String? = null,
    hasVariantErrors: Boolean = false,
): String? {
    val lines = buildList {
        nameError?.takeIf { it.isNotBlank() }?.let(::add)
        categoryError?.takeIf { it.isNotBlank() }?.let(::add)
        variantsError?.takeIf { it.isNotBlank() }?.let(::add)
        if (hasVariantErrors) add(VARIANT_ERRORS_NOTICE)
    }.distinct()
    return lines.takeIf { it.isNotEmpty() }?.joinToString("\n")
}

private fun formatMaxStockCount(): String {
    val digits = ProductVariant.MAX_STOCK_COUNT.toString()
    if (digits.length <= 3) return digits
    return buildString(digits.length + digits.length / 3) {
        val firstGroup = digits.length % 3
        if (firstGroup > 0) {
            append(digits, 0, firstGroup)
            append('.')
        }
        var index = firstGroup
        while (index < digits.length) {
            if (index > firstGroup) append('.')
            append(digits, index, index + 3)
            index += 3
        }
    }
}

private fun invalidStockCountMessage(): String =
    "Informe um número entre 0 e ${formatMaxStockCount()}."

internal data class ProductVariantDraft(
    val id: String,
    val isExisting: Boolean,
    val label: String = "",
    val naturalPrice: String = "",
    val coldPrice: String = "",
    val naturalInStock: Boolean = true,
    val coldInStock: Boolean = true,
    val hasReturnableDeposit: Boolean = false,
    val depositPrice: String = "",
    val sortOrder: Int = 0,
    val trackStock: Boolean = false,
    val stockCountText: String = "",
    /**
     * Contagem que a folha LEU ao abrir (null = desligada ou item novo). Congelada: o catálogo muda ao vivo quando
     * o robô vende com a folha aberta, e é esta leitura que diz ao repositório "o número enviado é o que eu vi".
     */
    val stockCountSeen: Int? = null,
)

internal fun applyStockTrackToggle(draft: ProductVariantDraft, track: Boolean): ProductVariantDraft =
    draft.copy(trackStock = track, stockCountText = "", stockCountSeen = null)

internal fun applyStockCountChange(draft: ProductVariantDraft, text: String): ProductVariantDraft =
    draft.copy(stockCountText = text, stockCountSeen = null)

internal fun ProductVariant.toDraft(): ProductVariantDraft = ProductVariantDraft(
    id = id,
    isExisting = true,
    label = label,
    naturalPrice = naturalPriceCents?.let(AdegaMoney::inputText).orEmpty(),
    coldPrice = coldPriceCents?.let(AdegaMoney::inputText).orEmpty(),
    naturalInStock = naturalInStock,
    coldInStock = coldInStock,
    hasReturnableDeposit = hasReturnableDeposit,
    depositPrice = if (hasReturnableDeposit && depositPriceCents > 0L) AdegaMoney.inputText(depositPriceCents) else "",
    sortOrder = sortOrder,
    trackStock = stockCount != null,
    stockCountText = stockCount?.toString().orEmpty(),
    stockCountSeen = stockCount,
)

internal fun variantRowDescription(
    draft: ProductVariantDraft,
    temperatureApplies: Boolean,
    warnings: List<String>,
    errorSummary: String?,
): String = buildString {
    append(draft.label.trim().ifEmpty { "Produto" }).append(". ")
    fun price(kind: String, raw: String) {
        val cents = AdegaMoney.parseBrlCents(raw.trim())
        append(if (cents != null) "$kind ${AdegaMoney.format(cents)}. " else "não vende ${kind.lowercase(PT_BR)}. ")
    }
    if (temperatureApplies) {
        price("Natural", draft.naturalPrice)
        price("Gelada", draft.coldPrice)
    } else {
        val cents = AdegaMoney.parseBrlCents(draft.naturalPrice.trim())
        append(if (cents != null) "Preço ${AdegaMoney.format(cents)}. " else "sem preço. ")
    }
    if (errorSummary != null) append(errorSummary).append(". ")
    warnings.forEach { append(it).append(". ") }
    append("Toque para editar")
}

private data class GasProductValidation(
    val nameError: String? = null,
    val priceError: String? = null,
    val depositPriceError: String? = null,
    val stockCountError: String? = null,
    val trimmedName: String = "",
    val priceCents: Long? = null,
    val depositCents: Long = 0L,
    val stockCount: Int? = null,
) {
    val isValid: Boolean
        get() = nameError == null &&
            priceError == null &&
            depositPriceError == null &&
            stockCountError == null &&
            priceCents != null

    fun summary(): String? = buildList {
        nameError?.let(::add)
        priceError?.let(::add)
        depositPriceError?.let(::add)
        stockCountError?.let(::add)
    }.distinct().takeIf { it.isNotEmpty() }?.joinToString("\n")
}

private fun validateGasProductForm(
    rawName: String,
    rawPrice: String,
    hasReturnableDeposit: Boolean,
    sellWithContainer: Boolean,
    rawDepositPrice: String,
    containerWord: String,
    trackStock: Boolean,
    rawStockCount: String,
): GasProductValidation {
    val trimmedName = rawName.trim()
    val nameError = when {
        trimmedName.isEmpty() -> "Informe o nome do produto."
        trimmedName.length > PRODUCT_NAME_MAX_LENGTH ->
            "Nome do produto deve ter até $PRODUCT_NAME_MAX_LENGTH caracteres."
        else -> null
    }

    val trimmedPrice = rawPrice.trim()
    var priceError: String? = null
    val priceCents: Long? = if (trimmedPrice.isEmpty()) {
        priceError = "Informe o preço."
        null
    } else {
        val parsed = AdegaMoney.parseBrlCents(trimmedPrice)
        when {
            parsed == null -> {
                priceError = INVALID_PRICE_MESSAGE
                null
            }
            parsed == 0L -> {
                priceError = ZERO_PRICE_MESSAGE
                null
            }
            else -> parsed
        }
    }

    var depositPriceError: String? = null
    val depositCents: Long = if (!hasReturnableDeposit || !sellWithContainer) {
        0L
    } else {
        val trimmedDeposit = rawDepositPrice.trim()
        if (trimmedDeposit.isEmpty()) {
            depositPriceError = "Informe o preço do $containerWord."
            0L
        } else {
            val parsed = AdegaMoney.parseBrlCents(trimmedDeposit)
            when {
                parsed == null -> {
                    depositPriceError = INVALID_PRICE_MESSAGE
                    0L
                }
                parsed == 0L -> {
                    depositPriceError = "O preço do $containerWord precisa ser maior que zero."
                    0L
                }
                else -> parsed
            }
        }
    }

    var stockCountError: String? = null
    val stockCount: Int? = if (!trackStock) {
        null
    } else {
        val trimmedStock = rawStockCount.trim()
        if (trimmedStock.isEmpty()) {
            stockCountError = MISSING_STOCK_COUNT_MESSAGE
            null
        } else {
            val parsed = parseStockCountInput(trimmedStock)
            if (parsed == null) {
                stockCountError = invalidStockCountMessage()
            }
            parsed
        }
    }

    return GasProductValidation(
        nameError = nameError,
        priceError = priceError,
        depositPriceError = depositPriceError,
        stockCountError = stockCountError,
        trimmedName = trimmedName,
        priceCents = priceCents,
        depositCents = depositCents,
        stockCount = stockCount,
    )
}

/**
 * ÚNICO ponto de gravação de variação da folha. `stockCountSeen` = contagem que a folha LEU ao abrir
 * (null = desligada ou alterada manualmente).
 */
private suspend fun RoomCatalogRepository.saveVariantSeeing(variant: ProductVariant, stockCountSeen: Int?): Boolean =
    if (stockCountSeen != null && variant.stockCount != stockCountSeen) {
        // Digitar apaga o "lido": número diferente com ele presente veio só dos botões + e −.
        saveVariantAdjustingStock(variant, stockCountSeen)
    } else {
        saveVariant(variant, stockCountSeen = stockCountSeen)
    }

@Suppress("UNUSED_PARAMETER")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ProductEditSheet(
    db: AppDatabase,
    host: ScreenHost,
    categories: List<Category>,
    existing: Product?,
    existingVariants: List<ProductVariant>,
    initialCategoryId: String?,
    defaultSortOrder: Int,
    sessionKey: Int,
    onDismiss: () -> Unit,
    onSaved: (categoryId: String) -> Unit,
    onArchived: () -> Unit,
    copyFrom: Product? = null,
    copyFromVariants: List<ProductVariant> = emptyList(),
    onCopyProduct: (() -> Unit)? = null,
) {
    val formKey = "${existing?.id ?: "new"}-$sessionKey"
    val executionState = LocalOperationalExecutionState.current
    val currentExecutionState by rememberUpdatedState(executionState)
    val busyNow by rememberUpdatedState(host.busy)
    val hostOrExecBusy = host.busy || executionState?.busy == true
    fun isBusyNow(): Boolean =
        busyNow ||
            currentExecutionState?.busy == true ||
            currentExecutionState?.inFlight?.get() == true
    val executionFailureSeq = executionState?.failureSeq ?: 0
    val executionCommitSeq = executionState?.commitSeq ?: 0
    val repo = remember(db) { RoomCatalogRepository(db) }
    val targetProductId = rememberSaveable(formKey) { existing?.id ?: UUID.randomUUID().toString() }

    // Produto gravado antes com mais de uma variação (cópia restaurada): abre a primeira ativa e preserva as outras.
    val primaryExistingVariant = remember(existing, existingVariants) {
        existing?.let { prod ->
            existingVariants
                .filter { it.productId == prod.id && it.active }
                .minByOrNull { it.sortOrder }
        }
    }
    val primaryCopyVariant = remember(copyFrom, copyFromVariants) {
        copyFrom?.let { prod ->
            copyFromVariants
                .filter { it.productId == prod.id && it.active }
                .minByOrNull { it.sortOrder }
        }
    }
    val sourceVariant = primaryExistingVariant ?: primaryCopyVariant

    val targetVariantId = rememberSaveable(formKey) {
        primaryExistingVariant?.id ?: UUID.randomUUID().toString()
    }
    val targetVariantLabel = rememberSaveable(formKey) {
        primaryExistingVariant?.label?.trim()?.ifEmpty { DEFAULT_VARIANT_LABEL } ?: DEFAULT_VARIANT_LABEL
    }
    val targetVariantSortOrder = rememberSaveable(formKey) {
        primaryExistingVariant?.sortOrder ?: 0
    }

    var name by rememberSaveable(formKey) {
        mutableStateOf(
            existing?.name
                ?: copyFrom?.let { copiedProductName(it.name) }.orEmpty(),
        )
    }
    var priceText by rememberSaveable(formKey) {
        mutableStateOf(
            sourceVariant?.naturalPriceCents?.let(AdegaMoney::inputText)
                ?: sourceVariant?.coldPriceCents?.let(AdegaMoney::inputText).orEmpty(),
        )
    }
    var hasReturnableDeposit by rememberSaveable(formKey) {
        mutableStateOf(
            when {
                sourceVariant != null -> sourceVariant.hasReturnableDeposit
                else -> true
            },
        )
    }
    var hasReturnableDepositTouched by rememberSaveable(formKey) {
        mutableStateOf(existing != null || copyFrom != null)
    }
    var sellWithContainer by rememberSaveable(formKey) {
        mutableStateOf(
            when {
                sourceVariant != null -> sourceVariant.hasReturnableDeposit && sourceVariant.depositPriceCents > 0L
                else -> true
            },
        )
    }
    var depositPriceText by rememberSaveable(formKey) {
        mutableStateOf(
            sourceVariant
                ?.takeIf { it.hasReturnableDeposit && it.depositPriceCents > 0L }
                ?.let { AdegaMoney.inputText(it.depositPriceCents) }
                .orEmpty(),
        )
    }
    var trackStock by rememberSaveable(formKey) {
        mutableStateOf(primaryExistingVariant?.stockCount != null)
    }
    var stockCountText by rememberSaveable(formKey) {
        mutableStateOf(primaryExistingVariant?.stockCount?.toString().orEmpty())
    }
    var stockCountSeenRaw by rememberSaveable(formKey) {
        mutableIntStateOf(primaryExistingVariant?.stockCount ?: STOCK_SEEN_NONE)
    }

    var nameError by rememberSaveable(formKey) { mutableStateOf<String?>(null) }
    var priceError by rememberSaveable(formKey) { mutableStateOf<String?>(null) }
    var depositPriceError by rememberSaveable(formKey) { mutableStateOf<String?>(null) }
    var stockCountError by rememberSaveable(formKey) { mutableStateOf<String?>(null) }
    var sheetError by rememberSaveable(formKey) { mutableStateOf<String?>(null) }
    var noticeTick by rememberSaveable(formKey) { mutableIntStateOf(0) }
    var confirmArchive by rememberSaveable(formKey) { mutableStateOf(false) }
    val archiveTapGuard = remember(formKey) { RapidTapGuard() }

    var salvandoAcao by rememberSaveable(formKey) { mutableStateOf<String?>(null) }
    var salvandoCategoriaId by rememberSaveable(formKey) { mutableStateOf<String?>(null) }
    var falhaSeqAoIniciar by rememberSaveable(formKey) { mutableIntStateOf(0) }
    var commitSeqAoIniciar by rememberSaveable(formKey) { mutableIntStateOf(0) }

    LaunchedEffect(executionState, host.busy, executionState?.busy, salvandoAcao, falhaSeqAoIniciar, executionFailureSeq) {
        if (executionState == null || salvandoAcao == null || host.busy) return@LaunchedEffect
        if (currentExecutionState?.busy == true || currentExecutionState?.inFlight?.get() == true) {
            return@LaunchedEffect
        }
        if (executionFailureSeq < falhaSeqAoIniciar) {
            falhaSeqAoIniciar = executionFailureSeq
        } else if (executionFailureSeq != falhaSeqAoIniciar) {
            salvandoAcao = null
            salvandoCategoriaId = null
            currentExecutionState?.claimFailure()?.let { sheetError = it }
        }
    }
    LaunchedEffect(
        executionState,
        host.busy,
        executionState?.busy,
        salvandoAcao,
        salvandoCategoriaId,
        existing?.active,
        falhaSeqAoIniciar,
        executionFailureSeq,
        commitSeqAoIniciar,
        executionCommitSeq,
    ) {
        val acao = salvandoAcao ?: return@LaunchedEffect
        if (executionState == null || host.busy || executionFailureSeq != falhaSeqAoIniciar) return@LaunchedEffect
        if (currentExecutionState?.busy == true || currentExecutionState?.inFlight?.get() == true) {
            return@LaunchedEffect
        }
        if (executionCommitSeq < commitSeqAoIniciar) {
            commitSeqAoIniciar = executionCommitSeq
        }
        val concluida = executionCommitSeq != commitSeqAoIniciar || (acao == "arquivar" && existing?.active == false)
        if (concluida) {
            val savedCategoryId = salvandoCategoriaId
            salvandoAcao = null
            salvandoCategoriaId = null
            if (acao == "arquivar") {
                onArchived()
            } else {
                onSaved(savedCategoryId.orEmpty())
            }
        }
    }

    val goods = remember(name) { goodsOf(name) }
    val containerWord = goods.kind.containerFor(1)
    val containerWordUpper = containerWord.uppercase(PT_BR)

    val parsedExchangeCents = remember(priceText) {
        AdegaMoney.parseBrlCents(priceText.trim())?.takeIf { it > 0L }
    }
    val parsedDepositCents = remember(depositPriceText) {
        AdegaMoney.parseBrlCents(depositPriceText.trim())?.takeIf { it > 0L }
    }
    val depositLiveHelp = if (parsedExchangeCents != null && parsedDepositCents != null) {
        val total = Cents.plus(parsedExchangeCents, parsedDepositCents)
        "O robô soma: ${AdegaMoney.format(total)} com o $containerWord."
    } else {
        "Valor só do $containerWord. O robô soma com o preço da troca."
    }

    val scrollState = rememberScrollState()
    LaunchedEffect(formKey) {
        scrollState.scrollTo(0)
    }

    val sheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = true,
        confirmValueChange = { target -> target != SheetValue.Hidden || !isBusyNow() },
    )
    val fechamento = rememberFechamentoDaFolha(
        sheetState = sheetState,
        podeFechar = !hostOrExecBusy,
        onFechar = { if (!isBusyNow()) onDismiss() },
        podeFecharAoVivo = { !isBusyNow() },
    )

    ModalBottomSheet(
        onDismissRequest = fechamento.aoDispensar,
        modifier = Modifier.topoLivreDaFolha(),
        sheetState = sheetState,
        properties = FolhaSemVoltarProprio,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
    ) {
        VoltarDaFolha(fechamento)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(scrollState)
                .ladosLivres()
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 24.dp, vertical = SHEET_VERTICAL_PADDING),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                text = if (existing == null) "Novo produto" else "Editar produto",
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.semantics { heading() },
            )

            OutlinedTextField(
                value = name,
                onValueChange = { typed ->
                    if (isBusyNow()) return@OutlinedTextField
                    salvandoAcao = null
                    salvandoCategoriaId = null
                    name = typed
                    if (!hasReturnableDepositTouched) {
                        val inferred = if (typed.isBlank()) true else goodsOf(typed).kind != GoodsKind.OTHER
                        hasReturnableDeposit = inferred
                        if (!inferred) depositPriceError = null
                    }
                    if (nameError != null) nameError = null
                    sheetError = null
                },
                label = { Text("Nome do produto") },
                // O texto digitado durante a gravação nunca iria ao banco.
                readOnly = hostOrExecBusy,
                placeholder = { Text("Ex.: Gás P13") },
                singleLine = true,
                isError = nameError != null,
                supportingText = nameError?.let { message ->
                    {
                        Text(
                            text = message,
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive },
                        )
                    }
                },
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Sentences,
                    imeAction = ImeAction.Next,
                ),
                modifier = Modifier.fillMaxWidth(),
            )

            OutlinedTextField(
                value = priceText,
                onValueChange = { typed ->
                    if (isBusyNow()) return@OutlinedTextField
                    salvandoAcao = null
                    salvandoCategoriaId = null
                    priceText = typed
                    if (priceError != null) priceError = null
                    sheetError = null
                },
                label = { Text(if (hasReturnableDeposit) "Preço na troca" else "Preço") },
                prefix = { Text("R$ ") },
                placeholder = { Text(if (hasReturnableDeposit) "120,00" else "25,00") },
                readOnly = hostOrExecBusy,
                singleLine = true,
                isError = priceError != null,
                supportingText = priceError?.let { msg ->
                    {
                        Text(
                            text = msg,
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive },
                        )
                    }
                } ?: if (hasReturnableDeposit) {
                    { Text("Para quem entrega o $containerWord vazio.") }
                } else {
                    null
                },
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Decimal,
                    imeAction = if (hasReturnableDeposit && sellWithContainer) ImeAction.Next else ImeAction.Done,
                ),
                modifier = Modifier.fillMaxWidth(),
            )

            ProductOptionSwitchRow(
                title = "Tem vasilhame de troca",
                subtitle = if (hasReturnableDeposit) {
                    "Ligada para gás e água."
                } else {
                    "Desligada para carvão, registro, mangueira."
                },
                checked = hasReturnableDeposit,
                enabled = !hostOrExecBusy,
                onCheckedChange = { checked ->
                    if (isBusyNow()) return@ProductOptionSwitchRow
                    hasReturnableDeposit = checked
                    hasReturnableDepositTouched = true
                    if (!checked) {
                        depositPriceError = null
                    }
                    sheetError = null
                },
            )

            if (hasReturnableDeposit) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = "QUEM NÃO TEM O $containerWordUpper VAZIO",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.semantics { heading() },
                    )

                    ProductOptionSwitchRow(
                        title = "Vender com o $containerWord",
                        subtitle = "Desligue para vender só na troca",
                        checked = sellWithContainer,
                        enabled = !hostOrExecBusy,
                        onCheckedChange = { checked ->
                            if (isBusyNow()) return@ProductOptionSwitchRow
                            sellWithContainer = checked
                            if (!checked) {
                                depositPriceError = null
                            }
                            sheetError = null
                        },
                    )

                    if (sellWithContainer) {
                        OutlinedTextField(
                            value = depositPriceText,
                            onValueChange = { typed ->
                                if (isBusyNow()) return@OutlinedTextField
                                salvandoAcao = null
                                salvandoCategoriaId = null
                                depositPriceText = typed
                                if (depositPriceError != null) depositPriceError = null
                                sheetError = null
                            },
                            label = { Text("Preço do $containerWord") },
                            prefix = { Text("R$ ") },
                            placeholder = { Text("200,00") },
                            readOnly = hostOrExecBusy,
                            singleLine = true,
                            isError = depositPriceError != null,
                            supportingText = {
                                val err = depositPriceError
                                if (err != null) {
                                    Text(
                                        text = err,
                                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive },
                                    )
                                } else {
                                    Text(depositLiveHelp)
                                }
                            },
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Decimal,
                                imeAction = ImeAction.Done,
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "ESTOQUE",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.semantics { heading() },
                )

                VariantStockSection(
                    index = 0,
                    trackStock = trackStock,
                    stockCountText = stockCountText,
                    error = stockCountError,
                    enabled = !hostOrExecBusy,
                    title = if (hasReturnableDeposit) "Contar os cheios" else "Contar o estoque",
                    subtitle = "No zero, o robô para de vender",
                    helpText = STOCK_HELP_TEXT,
                    onTrackStockChange = { track ->
                        if (isBusyNow()) return@VariantStockSection
                        // Ligar começa vazio para obrigar a informar quantos ainda tem;
                        // alternar limpa stockCountSeen para gravar a nova contagem mesmo se igual à lida.
                        trackStock = track
                        stockCountText = ""
                        stockCountSeenRaw = STOCK_SEEN_NONE
                        stockCountError = null
                        sheetError = null
                    },
                    onCountTextChange = { text ->
                        if (isBusyNow()) return@VariantStockSection
                        // Editar manualmente limpa stockCountSeen para não ignorar recontagem igual à lida.
                        stockCountText = text
                        stockCountSeenRaw = STOCK_SEEN_NONE
                        stockCountError = null
                        sheetError = null
                    },
                    onCountStep = { text ->
                        if (isBusyNow()) return@VariantStockSection
                        // Os botões mantêm o que a folha leu: ao salvar, a diferença entra no que estiver gravado na hora.
                        stockCountText = text
                        stockCountError = null
                        sheetError = null
                    },
                )
            }

            sheetError?.takeIf { it.isNotBlank() }?.let { message ->
                var errorPlaced by remember { mutableStateOf(false) }
                var errorTop by remember { mutableIntStateOf(0) }
                var errorHeight by remember { mutableIntStateOf(0) }
                val columnTopPadding = with(LocalDensity.current) { SHEET_VERTICAL_PADDING.roundToPx() }
                LaunchedEffect(message, errorPlaced) {
                    if (errorPlaced) scrollState.rolarAteMostrar { (columnTopPadding + errorTop) to errorHeight }
                }
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier
                        .onPlaced { coordinates ->
                            errorTop = coordinates.positionInParent().y.toInt()
                            errorHeight = coordinates.size.height
                            errorPlaced = true
                        }
                        .semantics { liveRegion = LiveRegionMode.Assertive },
                )
            }

            val onSaveClick: () -> Unit = {
                if (!isBusyNow()) {
                    sheetError = null
                    val validation = validateGasProductForm(
                        rawName = name,
                        rawPrice = priceText,
                        hasReturnableDeposit = hasReturnableDeposit,
                        sellWithContainer = sellWithContainer,
                        rawDepositPrice = depositPriceText,
                        containerWord = containerWord,
                        trackStock = trackStock,
                        rawStockCount = stockCountText,
                    )
                    nameError = validation.nameError
                    priceError = validation.priceError
                    depositPriceError = validation.depositPriceError
                    stockCountError = validation.stockCountError
                    val summary = validation.summary()
                    if (summary != null) {
                        noticeTick += 1
                        sheetError = summary + if (noticeTick % 2 == 0) "\u200B" else ""
                    } else if (validation.isValid && validation.priceCents != null) {
                        val trimmedName = validation.trimmedName
                        val priceCentsToSave = validation.priceCents
                        val depositCentsToSave = validation.depositCents
                        val stockCountToSave = validation.stockCount
                        val stockCountSeen = stockCountSeenRaw.takeIf { it != STOCK_SEEN_NONE }
                        val keepReturnable = hasReturnableDeposit
                        val fallbackDescription = existing?.description ?: copyFrom?.description.orEmpty()
                        val fallbackInStock = existing?.inStock ?: true
                        val fallbackSortOrder = existing?.sortOrder ?: defaultSortOrder

                        falhaSeqAoIniciar = executionState?.failureSeq ?: 0
                        commitSeqAoIniciar = executionState?.commitSeq ?: 0
                        salvandoAcao = "salvar"
                        salvandoCategoriaId = existing?.categoryId
                        host.execute {
                            runInsideOverlay(
                                onError = {
                                    salvandoAcao = null
                                    salvandoCategoriaId = null
                                    sheetError = it
                                },
                            ) {
                                val savedCategoryId = finishDespiteRotation {
                                    db.withTransaction {
                                        val resolvedCategoryId = ensureActiveCategoryId(
                                            repo = repo,
                                            preferredCategoryId = existing?.categoryId,
                                        )
                                        val latestProduct = if (existing != null) {
                                            repo.snapshot().product(targetProductId)
                                        } else {
                                            null
                                        }
                                        val finalProduct = Product(
                                            id = targetProductId,
                                            categoryId = resolvedCategoryId,
                                            name = trimmedName,
                                            description = latestProduct?.description ?: fallbackDescription,
                                            isCombo = false,
                                            isAlcoholic = false,
                                            temperatureApplies = false,
                                            inStock = latestProduct?.inStock ?: fallbackInStock,
                                            active = true,
                                            sortOrder = latestProduct?.sortOrder ?: fallbackSortOrder,
                                        )
                                        if (!repo.saveProduct(finalProduct)) {
                                            throw FeedbackNotice("Não foi possível salvar o produto.")
                                        }
                                        val variant = ProductVariant(
                                            id = targetVariantId,
                                            productId = targetProductId,
                                            label = targetVariantLabel,
                                            naturalPriceCents = priceCentsToSave,
                                            coldPriceCents = null,
                                            naturalInStock = true,
                                            coldInStock = true,
                                            hasReturnableDeposit = keepReturnable,
                                            depositPriceCents = if (keepReturnable) depositCentsToSave else 0L,
                                            active = true,
                                            sortOrder = targetVariantSortOrder,
                                            stockCount = stockCountToSave,
                                        )
                                        if (!repo.saveVariantSeeing(variant, stockCountSeen)) {
                                            throw FeedbackNotice("Não foi possível salvar o produto.")
                                        }
                                        resolvedCategoryId
                                    }
                                }
                                executionState?.markCommitted()
                                updateScreenAfterSave {
                                    salvandoAcao = null
                                    salvandoCategoriaId = null
                                    onSaved(savedCategoryId)
                                }
                                "Produto salvo."
                            }
                        }
                    }
                }
            }

            Button(
                enabled = !hostOrExecBusy,
                onClick = onSaveClick,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp),
            ) {
                Text(
                    text = "Salvar produto",
                    style = MaterialTheme.typography.titleMedium,
                )
            }

            if (existing != null) {
                TextButton(
                    enabled = !hostOrExecBusy,
                    onClick = {
                        if (isBusyNow()) return@TextButton
                        sheetError = null
                        // Evita que o segundo toque confirme "Confirmar" no diálogo que acabou de abrir.
                        archiveTapGuard.screenChanged()
                        confirmArchive = true
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                ) {
                    Text(
                        text = "Excluir produto",
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }

            TextButton(
                enabled = !hostOrExecBusy,
                onClick = { if (!isBusyNow()) onDismiss() },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
            ) {
                Text("Cancelar", style = MaterialTheme.typography.labelLarge)
            }

            Spacer(Modifier.height(8.dp))
        }
    }

    if (confirmArchive && existing != null) {
        AlertDialog(
            onDismissRequest = {
                if (!isBusyNow()) {
                    archiveTapGuard.screenChanged()
                    confirmArchive = false
                }
            },
            title = { Text("Excluir produto?") },
            text = {
                Text(
                    text = "${existing.name} deixa de aparecer nos produtos e no robô. Pedidos antigos continuam salvos.",
                    modifier = Modifier
                        .heightIn(max = 320.dp)
                        .verticalScroll(rememberScrollState()),
                )
            },
            confirmButton = {
                TextButton(
                    enabled = !hostOrExecBusy,
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    onClick = {
                        archiveTapGuard.tap {
                            if (isBusyNow()) return@tap
                            confirmArchive = false
                            val targetId = existing.id
                            val targetName = existing.name
                            falhaSeqAoIniciar = executionState?.failureSeq ?: 0
                            commitSeqAoIniciar = executionState?.commitSeq ?: 0
                            salvandoAcao = "arquivar"
                            salvandoCategoriaId = null
                            host.execute {
                                runInsideOverlay(
                                    onError = {
                                        salvandoAcao = null
                                        salvandoCategoriaId = null
                                        sheetError = it
                                    },
                                ) {
                                    finishDespiteRotation {
                                        val latest = repo.snapshot().product(targetId) ?: existing
                                        if (!repo.saveProduct(latest.copy(active = false))) {
                                            throw FeedbackNotice("Não foi possível atualizar o produto.")
                                        }
                                    }
                                    executionState?.markCommitted()
                                    updateScreenAfterSave {
                                        salvandoAcao = null
                                        salvandoCategoriaId = null
                                        onArchived()
                                    }
                                    "$targetName excluído."
                                }
                            }
                        }
                    },
                ) {
                    Text("Confirmar")
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !hostOrExecBusy,
                    onClick = {
                        if (!isBusyNow()) {
                            archiveTapGuard.screenChanged()
                            confirmArchive = false
                        }
                    },
                ) {
                    Text("Voltar")
                }
            },
        )
    }
}

@Composable
private fun ProductOptionSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .toggleable(
                value = checked,
                enabled = enabled,
                role = Role.Switch,
                onValueChange = onCheckedChange,
            )
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(
            checked = checked,
            enabled = enabled,
            onCheckedChange = null,
            colors = cardapioSwitchColors(),
        )
    }
}

/**
 * Controle de estoque contado: switch + contador (−, número, +).
 */
@Composable
internal fun VariantStockSection(
    index: Int,
    trackStock: Boolean,
    stockCountText: String,
    error: String?,
    enabled: Boolean,
    onTrackStockChange: (Boolean) -> Unit,
    onCountTextChange: (String) -> Unit,
    onCountStep: (String) -> Unit = onCountTextChange,
    title: String = "Contar os cheios",
    subtitle: String = "No zero, o robô para de vender",
    helpText: String = STOCK_HELP_TEXT,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .toggleable(
                    value = trackStock,
                    enabled = enabled,
                    role = Role.Switch,
                    onValueChange = onTrackStockChange,
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = trackStock,
                enabled = enabled,
                onCheckedChange = null,
                colors = cardapioSwitchColors(),
            )
        }
        if (trackStock) {
            VariantStockCounterSection(
                index = index,
                stockCountText = stockCountText,
                error = error,
                enabled = enabled,
                helpText = helpText,
                onValueChange = onCountTextChange,
                onStep = onCountStep,
            )
        }
    }
}

@Composable
private fun VariantStockCounterSection(
    index: Int,
    stockCountText: String,
    error: String?,
    enabled: Boolean,
    helpText: String,
    onValueChange: (String) -> Unit,
    onStep: (String) -> Unit,
) {
    val trimmed = stockCountText.trim()
    val parsedCurrent = parseStockCountInput(stockCountText)
    val canDecrement = enabled && parsedCurrent != null && parsedCurrent > 0
    val canIncrement = enabled && (
        trimmed.isEmpty() || (parsedCurrent != null && parsedCurrent < ProductVariant.MAX_STOCK_COUNT)
    )
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val fieldBorderColor = when {
        error != null -> MaterialTheme.colorScheme.error
        focused -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.outlineVariant
    }
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val baseFieldStyle = MaterialTheme.typography.headlineSmall.copy(
        fontSize = 24.sp,
        lineHeight = 30.sp,
        fontWeight = FontWeight.Bold,
        fontFeatureSettings = "tnum",
        textAlign = TextAlign.Center,
        color = MaterialTheme.colorScheme.onSurface,
    )
    val buttonTextStyle = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold)
    val sampleDigits = remember { "9".repeat(STOCK_COUNT_MAX_DIGITS) }
    val sampleDigitsWidthPx = remember(baseFieldStyle, density, measurer) {
        measurer.measure(sampleDigits, baseFieldStyle, softWrap = false, maxLines = 1).size.width
    }
    val minStepperWidthPx = remember(buttonTextStyle, density, measurer) {
        val glyphPx = maxOf(
            measurer.measure("−", buttonTextStyle, softWrap = false, maxLines = 1).size.width,
            measurer.measure("+", buttonTextStyle, softWrap = false, maxLines = 1).size.width,
        )
        maxOf(
            with(density) { 48.dp.roundToPx() },
            glyphPx + with(density) { 24.dp.roundToPx() },
        )
    }
    val decrementButton: @Composable (Modifier) -> Unit = { buttonModifier ->
        StockStepperButton(
            symbol = "−",
            contentDescription = "Diminuir estoque",
            enabled = canDecrement,
            modifier = buttonModifier,
            onClick = {
                val next = ((parsedCurrent ?: 0) - 1).coerceAtLeast(0)
                onStep(next.toString())
            },
        )
    }
    val incrementButton: @Composable (Modifier) -> Unit = { buttonModifier ->
        StockStepperButton(
            symbol = "+",
            contentDescription = "Aumentar estoque",
            enabled = canIncrement,
            modifier = buttonModifier,
            onClick = {
                val next = ((parsedCurrent ?: 0) + 1).coerceAtMost(ProductVariant.MAX_STOCK_COUNT)
                onStep(next.toString())
            },
        )
    }
    val stockField: @Composable (Modifier, TextStyle) -> Unit = { fieldModifier, fieldStyle ->
        BasicTextField(
            value = stockCountText,
            // Só dígitos: o teclado numérico não impede colar letra, e o teto tem 5 dígitos.
            onValueChange = { typed -> onValueChange(typed.filter(Char::isDigit).take(STOCK_COUNT_MAX_DIGITS)) },
            enabled = enabled,
            singleLine = true,
            textStyle = fieldStyle,
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Number,
                imeAction = ImeAction.Done,
            ),
            interactionSource = interactionSource,
            modifier = fieldModifier.semantics {
                contentDescription = "Quantos cheios ainda tem"
            },
            decorationBox = { innerTextField ->
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(if (focused) 1.5.dp else 1.dp, fieldBorderColor),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (stockCountText.isEmpty()) {
                            Text(
                                text = "0",
                                style = fieldStyle,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                                maxLines = 1,
                            )
                        }
                        innerTextField()
                    }
                }
            },
        )
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            1.dp,
            if (error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outlineVariant,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "Quantos cheios?",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )

            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val gapPx = with(density) { 10.dp.roundToPx() }
                // 24 dp do padding horizontal interno + 4 dp de margem para a borda em foco.
                val fieldPadPx = with(density) { 28.dp.roundToPx() }
                val inlineInnerPx = constraints.maxWidth - (minStepperWidthPx * 2) - (gapPx * 2) - fieldPadPx
                if (sampleDigitsWidthPx > inlineInnerPx) {
                    val stackedInnerPx = (constraints.maxWidth - fieldPadPx).coerceAtLeast(0)
                    val stackedStyle = remember(baseFieldStyle, stockCountText, sampleDigits, stackedInnerPx, measurer) {
                        val probe = if (stockCountText.length >= sampleDigits.length) stockCountText else sampleDigits
                        estiloSemPartirPalavra(probe, baseFieldStyle, stackedInnerPx, measurer)
                    }
                    // Em tela estreita com letra grande, o campo usa a largura inteira para não apertar 5–6 dígitos.
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        stockField(Modifier.fillMaxWidth(), stackedStyle)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            decrementButton(Modifier.weight(1f))
                            incrementButton(Modifier.weight(1f))
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        decrementButton(Modifier)
                        stockField(Modifier.weight(1f), baseFieldStyle)
                        incrementButton(Modifier)
                    }
                }
            }

            error?.let { message ->
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive },
                )
            }

            Text(
                text = helpText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun StockStepperButton(
    symbol: String,
    contentDescription: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(12.dp),
        color = if (enabled) {
            MaterialTheme.colorScheme.surfaceVariant
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
        },
        border = BorderStroke(
            1.dp,
            if (enabled) {
                MaterialTheme.colorScheme.outlineVariant
            } else {
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
            },
        ),
        modifier = modifier
            .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
            .semantics { this.contentDescription = contentDescription },
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = symbol,
                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                color = if (enabled) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                },
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}
