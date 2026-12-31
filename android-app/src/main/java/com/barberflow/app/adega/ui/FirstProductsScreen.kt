package com.barberflow.app.adega.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.room.withTransaction
import com.barberflow.app.LocalOperationalExecutionState
import com.barberflow.app.adega.data.RoomCatalogRepository
import com.barberflow.app.adega.domain.Category
import com.barberflow.app.adega.domain.Product
import com.barberflow.app.adega.domain.ProductVariant
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.screens.Execute
import com.barberflow.app.ui.FeedbackNotice
import com.barberflow.app.ui.TelaCheiaDialog
import com.barberflow.app.ui.feedbackErrorMessage
import com.barberflow.app.ui.finishDespiteRotation
import com.barberflow.app.ui.ladosLivres
import com.barberflow.app.ui.runInsideOverlay
import com.barberflow.app.ui.safeBottomBarOrImePadding
import com.barberflow.app.ui.shell.SubHeader
import com.barberflow.app.ui.updateScreenAfterSave
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

internal const val FIRST_PRODUCTS_TITLE = "O que você vende?"
internal const val FIRST_PRODUCTS_SUBTITLE = "Marque e ponha o preço da troca."
internal const val FIRST_PRODUCTS_FOOTER = "Carvão, mangueira ou outro produto você coloca depois."
internal const val FIRST_PRODUCTS_CONTAINER_HINT =
    "Vende também com o botijão? Toque no produto e ponha o preço dele."
internal const val DEFAULT_CATEGORY_NAME = "Produtos"
internal const val DEFAULT_VARIANT_LABEL = "Unidade"

private const val SELECT_AT_LEAST_ONE_MESSAGE = "Marque pelo menos um produto."
private const val FIRST_PRODUCTS_PRICE_ERRORS_NOTICE = "Confira os preços marcados em vermelho."
private val FIRST_PRODUCTS_VERTICAL_PADDING = 8.dp

internal data class FirstProductOption(
    val key: String,
    val name: String,
    /** Aparece entre parênteses na lista do robô: "Gás P13 (cozinha)". */
    val note: String = "",
) {
    val label: String get() = if (note.isEmpty()) name else "$name ($note)"
}

internal val FIRST_PRODUCT_OPTIONS: List<FirstProductOption> = listOf(
    FirstProductOption("p13", "Gás P13", note = "cozinha"),
    FirstProductOption("p45", "Gás P45"),
    FirstProductOption("p20", "Gás P20"),
    FirstProductOption("p8", "Gás P8"),
    FirstProductOption("p5", "Gás P5"),
    FirstProductOption("agua20", "Água 20 L"),
)

/**
 * Sinaliza para a aba Produtos mostrar uma vez o aviso sobre colocar o preço do botijão após o cadastro inicial.
 */
internal object FirstProductsNotice {
    private val _pending = MutableStateFlow(false)
    val pending: StateFlow<Boolean> = _pending

    fun requestContainerPriceHint() {
        _pending.value = true
    }

    fun consumeContainerPriceHint(): Boolean = _pending.compareAndSet(expect = true, update = false)
}

/**
 * Garante que existe uma categoria ativa para o robô (reaproveita a única ativa ou cria "Produtos" na mesma gravação).
 * Deve rodar dentro de `db.withTransaction`.
 */
internal suspend fun ensureActiveCategoryId(
    repo: RoomCatalogRepository,
    preferredCategoryId: String? = null,
): String {
    val categories = repo.snapshot().categories
    if (preferredCategoryId != null && categories.any { it.id == preferredCategoryId && it.active }) {
        return preferredCategoryId
    }
    val active = categories
        .filter { it.active }
        .minWithOrNull(compareBy<Category> { it.sortOrder }.thenBy { it.name }.thenBy { it.id })
    if (active != null) return active.id
    val created = Category(
        id = UUID.randomUUID().toString(),
        name = DEFAULT_CATEGORY_NAME,
        sortOrder = (categories.maxOfOrNull { it.sortOrder } ?: -1) + 1,
        active = true,
    )
    repo.saveCategory(created)
    return created.id
}

/**
 * Grava todos os produtos marcados no primeiro uso numa única transação, sempre com vasilhame de troca e
 * `depositPriceCents = 0` (só na troca), entrando na única categoria ativa (criando "Produtos" se não houver).
 */
internal suspend fun saveFirstProducts(
    db: AppDatabase,
    items: List<Pair<FirstProductOption, Long>>,
) {
    require(items.isNotEmpty()) { "lista vazia" }
    val repo = RoomCatalogRepository(db)
    db.withTransaction {
        val categoryId = ensureActiveCategoryId(repo)
        val baseOrder = (repo.snapshot().products.maxOfOrNull { it.sortOrder } ?: 0) + 1
        items.forEachIndexed { index, (option, priceCents) ->
            val productId = UUID.randomUUID().toString()
            val product = Product(
                id = productId,
                categoryId = categoryId,
                name = option.name,
                description = option.note,
                isCombo = false,
                isAlcoholic = false,
                temperatureApplies = false,
                inStock = true,
                active = true,
                sortOrder = baseOrder + index,
            )
            if (!repo.saveProduct(product)) {
                throw FeedbackNotice("Não foi possível salvar os produtos.")
            }
            val variant = ProductVariant(
                id = UUID.randomUUID().toString(),
                productId = productId,
                label = DEFAULT_VARIANT_LABEL,
                naturalPriceCents = priceCents,
                coldPriceCents = null,
                naturalInStock = true,
                coldInStock = true,
                hasReturnableDeposit = true,
                depositPriceCents = 0L,
                active = true,
                sortOrder = 0,
                stockCount = null,
            )
            if (!repo.saveVariant(variant)) {
                throw FeedbackNotice("Não foi possível salvar os produtos.")
            }
        }
    }
}

private val SelectedKeysSaver: Saver<List<String>, ArrayList<String>> = Saver(
    save = { ArrayList(it) },
    restore = { it.toList() },
)

private val StringMapSaver: Saver<Map<String, String>, ArrayList<String>> = Saver(
    save = { map ->
        ArrayList<String>(map.size * 2).apply {
            map.forEach { (k, v) ->
                add(k)
                add(v)
            }
        }
    },
    restore = { list ->
        val out = LinkedHashMap<String, String>(list.size / 2)
        var i = 0
        while (i + 1 < list.size) {
            out[list[i]] = list[i + 1]
            i += 2
        }
        out
    },
)

/**
 * Tela cheia de primeiro uso "O que você vende?": marca os itens vendidos e informa o preço na troca de cada um.
 */
@Composable
internal fun FirstProductsDialog(
    db: AppDatabase,
    onDismiss: () -> Unit,
    onCompleted: () -> Unit,
    busy: Boolean = false,
    execute: Execute? = null,
) {
    val executionState = LocalOperationalExecutionState.current
    val currentExecutionState by rememberUpdatedState(executionState)
    val busyNow by rememberUpdatedState(busy)
    val scope = rememberCoroutineScope()
    val localInFlight = remember { AtomicBoolean(false) }
    var localSaving by rememberSaveable { mutableStateOf(false) }
    val controlsBusy = busy || localSaving || executionState?.busy == true
    fun isBusyNow(): Boolean =
        busyNow ||
            localSaving ||
            localInFlight.get() ||
            currentExecutionState?.busy == true ||
            currentExecutionState?.inFlight?.get() == true

    var selectedKeys by rememberSaveable(stateSaver = SelectedKeysSaver) { mutableStateOf(emptyList()) }
    var pricesByKey by rememberSaveable(stateSaver = StringMapSaver) { mutableStateOf(emptyMap()) }
    var priceErrors by rememberSaveable(stateSaver = StringMapSaver) { mutableStateOf(emptyMap()) }
    var formError by rememberSaveable { mutableStateOf<String?>(null) }
    var noticeTick by rememberSaveable { mutableIntStateOf(0) }

    val executionFailureSeq = executionState?.failureSeq ?: 0
    val executionCommitSeq = executionState?.commitSeq ?: 0
    var waitingCommit by rememberSaveable { mutableStateOf(false) }
    var failureSeqAtStart by rememberSaveable { mutableIntStateOf(0) }
    var commitSeqAtStart by rememberSaveable { mutableIntStateOf(0) }

    LaunchedEffect(executionState, busy, executionState?.busy, waitingCommit, failureSeqAtStart, executionFailureSeq) {
        if (executionState == null || !waitingCommit || busy) return@LaunchedEffect
        if (currentExecutionState?.busy == true || currentExecutionState?.inFlight?.get() == true) return@LaunchedEffect
        if (executionFailureSeq < failureSeqAtStart) {
            failureSeqAtStart = executionFailureSeq
        } else if (executionFailureSeq != failureSeqAtStart) {
            waitingCommit = false
            localSaving = false
            currentExecutionState?.claimFailure()?.let { formError = it }
        }
    }
    LaunchedEffect(
        executionState,
        busy,
        executionState?.busy,
        waitingCommit,
        failureSeqAtStart,
        executionFailureSeq,
        commitSeqAtStart,
        executionCommitSeq,
    ) {
        if (executionState == null || !waitingCommit || busy || executionFailureSeq != failureSeqAtStart) {
            return@LaunchedEffect
        }
        if (currentExecutionState?.busy == true || currentExecutionState?.inFlight?.get() == true) return@LaunchedEffect
        if (executionCommitSeq < commitSeqAtStart) {
            commitSeqAtStart = executionCommitSeq
        }
        if (executionCommitSeq != commitSeqAtStart) {
            waitingCommit = false
            localSaving = false
            FirstProductsNotice.requestContainerPriceHint()
            onCompleted()
        }
    }

    val scrollState = rememberScrollState()
    val selectedSet = remember(selectedKeys) { selectedKeys.toSet() }
    val lastSelectedKey = remember(selectedKeys) {
        FIRST_PRODUCT_OPTIONS.lastOrNull { it.key in selectedSet }?.key
    }

    fun onContinue() {
        if (isBusyNow()) return
        formError = null
        val chosenOptions = FIRST_PRODUCT_OPTIONS.filter { it.key in selectedSet }
        if (chosenOptions.isEmpty()) {
            priceErrors = emptyMap()
            noticeTick += 1
            formError = SELECT_AT_LEAST_ONE_MESSAGE + if (noticeTick % 2 == 0) "\u200B" else ""
            return
        }
        val nextErrors = LinkedHashMap<String, String>()
        val itemsToSave = ArrayList<Pair<FirstProductOption, Long>>(chosenOptions.size)
        for (option in chosenOptions) {
            val raw = pricesByKey[option.key].orEmpty().trim()
            if (raw.isEmpty()) {
                nextErrors[option.key] = "Informe o preço."
            } else {
                val parsed = AdegaMoney.parseBrlCents(raw)
                when {
                    parsed == null -> nextErrors[option.key] = "Preço inválido. Ex.: 120,00"
                    parsed == 0L -> nextErrors[option.key] = "O preço precisa ser maior que zero."
                    else -> itemsToSave.add(option to parsed)
                }
            }
        }
        priceErrors = nextErrors
        if (nextErrors.isNotEmpty()) {
            noticeTick += 1
            formError = FIRST_PRODUCTS_PRICE_ERRORS_NOTICE + if (noticeTick % 2 == 0) "\u200B" else ""
            return
        }

        if (execute != null) {
            failureSeqAtStart = executionState?.failureSeq ?: 0
            commitSeqAtStart = executionState?.commitSeq ?: 0
            waitingCommit = true
            localSaving = true
            execute {
                runInsideOverlay(
                    onError = {
                        waitingCommit = false
                        localSaving = false
                        formError = it
                    },
                ) {
                    finishDespiteRotation {
                        saveFirstProducts(db, itemsToSave)
                        FirstProductsNotice.requestContainerPriceHint()
                    }
                    executionState?.markCommitted()
                    updateScreenAfterSave {
                        waitingCommit = false
                        localSaving = false
                        onCompleted()
                    }
                    ""
                }
            }
        } else {
            if (!localInFlight.compareAndSet(false, true)) return
            localSaving = true
            scope.launch {
                try {
                    withContext(Dispatchers.IO) {
                        finishDespiteRotation {
                            saveFirstProducts(db, itemsToSave)
                            FirstProductsNotice.requestContainerPriceHint()
                        }
                    }
                    updateScreenAfterSave {
                        localSaving = false
                        onCompleted()
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (notice: FeedbackNotice) {
                    updateScreenAfterSave {
                        localSaving = false
                        formError = notice.message.orEmpty().ifBlank { "Não foi possível salvar os produtos." }
                    }
                } catch (error: Exception) {
                    updateScreenAfterSave {
                        localSaving = false
                        formError = feedbackErrorMessage(error)
                    }
                } finally {
                    localInFlight.set(false)
                    localSaving = false
                }
            }
        }
    }

    TelaCheiaDialog(
        onDismissRequest = { if (!isBusyNow()) onDismiss() },
        iconesEscurosNaBarraDeStatus = true,
    ) {
        BackHandler(enabled = true) {
            if (!isBusyNow()) onDismiss()
        }
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .ladosLivres()
                    .safeBottomBarOrImePadding(),
            ) {
                SubHeader(
                    title = FIRST_PRODUCTS_TITLE,
                    onBack = { if (!isBusyNow()) onDismiss() },
                    backEnabled = !controlsBusy,
                )
                if (controlsBusy) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(scrollState)
                        .padding(horizontal = 24.dp, vertical = FIRST_PRODUCTS_VERTICAL_PADDING),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Text(
                        text = FIRST_PRODUCTS_SUBTITLE,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            FIRST_PRODUCT_OPTIONS.forEachIndexed { index, option ->
                                if (index > 0) {
                                    HorizontalDivider(
                                        modifier = Modifier.padding(horizontal = 16.dp),
                                        color = MaterialTheme.colorScheme.surfaceVariant,
                                    )
                                }
                                val isChecked = option.key in selectedSet
                                val priceText = pricesByKey[option.key].orEmpty()
                                val itemError = priceErrors[option.key]
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 56.dp)
                                            .toggleable(
                                                value = isChecked,
                                                enabled = !controlsBusy,
                                                role = Role.Checkbox,
                                                onValueChange = { checked ->
                                                    if (isBusyNow()) return@toggleable
                                                    selectedKeys = if (checked) {
                                                        if (option.key in selectedSet) selectedKeys else selectedKeys + option.key
                                                    } else {
                                                        selectedKeys - option.key
                                                    }
                                                    if (!checked) {
                                                        priceErrors = priceErrors - option.key
                                                    }
                                                    formError = null
                                                },
                                            )
                                            .padding(horizontal = 16.dp, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        Checkbox(
                                            checked = isChecked,
                                            onCheckedChange = null,
                                            enabled = !controlsBusy,
                                        )
                                        Text(
                                            text = option.label,
                                            style = MaterialTheme.typography.titleMedium.copy(
                                                fontWeight = if (isChecked) FontWeight.SemiBold else FontWeight.Medium,
                                            ),
                                            color = MaterialTheme.colorScheme.onSurface,
                                            modifier = Modifier.weight(1f),
                                        )
                                    }

                                    if (isChecked) {
                                        OutlinedTextField(
                                            value = priceText,
                                            onValueChange = { value ->
                                                if (isBusyNow()) return@OutlinedTextField
                                                pricesByKey = pricesByKey + (option.key to value)
                                                if (itemError != null) {
                                                    priceErrors = priceErrors - option.key
                                                }
                                                formError = null
                                            },
                                            label = { Text("Preço na troca") },
                                            prefix = { Text("R$ ") },
                                            placeholder = { Text("0,00") },
                                            singleLine = true,
                                            readOnly = controlsBusy,
                                            isError = itemError != null,
                                            supportingText = itemError?.let { msg ->
                                                {
                                                    Text(
                                                        text = msg,
                                                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive },
                                                    )
                                                }
                                            },
                                            keyboardOptions = KeyboardOptions(
                                                keyboardType = KeyboardType.Decimal,
                                                imeAction = if (option.key == lastSelectedKey) ImeAction.Done else ImeAction.Next,
                                            ),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(start = 16.dp, end = 16.dp, bottom = 14.dp)
                                                .semantics { contentDescription = "Preço na troca de ${option.label}" },
                                        )
                                    }
                                }
                            }
                        }
                    }

                    formError?.takeIf { it.isNotBlank() }?.let { message ->
                        var errorPlaced by remember { mutableStateOf(false) }
                        var errorTop by remember { mutableIntStateOf(0) }
                        var errorHeight by remember { mutableIntStateOf(0) }
                        val columnTopPadding = with(LocalDensity.current) { FIRST_PRODUCTS_VERTICAL_PADDING.roundToPx() }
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

                    Button(
                        enabled = !controlsBusy,
                        onClick = ::onContinue,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp),
                    ) {
                        Text(
                            text = "Continuar",
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }

                    Text(
                        text = FIRST_PRODUCTS_FOOTER,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    Spacer(Modifier.height(12.dp))
                }
            }
        }
    }
}
