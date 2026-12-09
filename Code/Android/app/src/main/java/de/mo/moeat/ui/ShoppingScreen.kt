package de.mo.moeat.ui

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import de.mo.moeat.R
import de.mo.moeat.core.*
import kotlin.math.abs
import kotlin.math.roundToInt

private val aisles = listOf(
    listOf("produce", "Obst & Gemüse", "obst_gemuese") to R.string.aisle_produce,
    listOf("bakery", "Brot & Backwaren", "brot_backwaren") to R.string.aisle_bakery,
    listOf("meat_fish", "Fleisch & Fisch", "fleisch_fisch") to R.string.aisle_meat_fish,
    listOf("dairy_eggs", "Milch & Eier", "milch_eier") to R.string.aisle_dairy,
    listOf("pantry", "Vorrat", "vorrat") to R.string.pantry,
    listOf("spices", "Gewürze", "gewuerze") to R.string.aisle_spices,
    listOf("frozen", "Tiefkühl", "tiefkuehl") to R.string.aisle_frozen,
    listOf("drinks", "Getränke", "getraenke") to R.string.aisle_drinks,
    listOf("other", "Sonstiges", "sonstiges") to R.string.aisle_other,
)

@Composable
internal fun aisleName(key: String): String =
    aisles.firstOrNull { key in it.first }?.second?.let { stringResource(it) } ?: displayTag(key)

internal fun Context.shareText(text: String) {
    startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
    }, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

@Composable
internal fun ShoppingScreen(vm: AppViewModel, start: String, openScan: () -> Unit) {
    val language = LocalLanguage.current
    val context = LocalContext.current
    val state = vm.state
    val plan = vm.week(start)
    var selected by rememberSaveable { mutableStateOf("") }
    var detailId by rememberSaveable { mutableStateOf<String?>(null) }
    var marketSheet by rememberSaveable { mutableStateOf(false) }
    var listDialog by rememberSaveable { mutableStateOf(false) }
    var removeList by rememberSaveable { mutableStateOf(false) }
    var input by rememberSaveable { mutableStateOf("") }
    var showRemoved by rememberSaveable { mutableStateOf(false) }
    val named = state.lists.firstOrNull { it.id == selected }
    val list = remember(plan, vm.engine) { vm.engine.shoppingList(plan) }
    val automatic = if (named == null) list.itemsByAisle.values.flatten() else emptyList()
    val manual = named?.items ?: list.manual
    val budget = plan.budgetCents ?: state.settings.budgetCents
    val selectedMarket = vm.catalog.stores.firstOrNull { it.id == list.storeId }

    fun editManual(change: (List<ManualItem>) -> List<ManualItem>) {
        if (named == null) vm.shopping(start) { it.copy(manual = change(it.manual)) }
        else vm.update { snapshot ->
            snapshot.copy(lists = snapshot.lists.map { if (it.id == named.id) it.copy(items = change(it.items)) else it })
        }
    }
    val boardTitle = if (named == null) stringResource(R.string.shopping_list) else listName(named)
    Page {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(boardTitle, Modifier.weight(1f), style = MaterialTheme.typography.headlineMedium, maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            TextButton(openScan) {
                Icon(Icons.Outlined.PhotoCamera, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.scan_ingredients))
            }
            IconButton(enabled = automatic.isNotEmpty() || manual.isNotEmpty(), onClick = {
                val lines = automatic.filterNot { it.checked }.map { item ->
                    context.getString(R.string.e_qty_name, context.shoppingAmount(item), item.ingredient.name.inLanguage(language))
                } + manual.filterNot { it.checked }.map { item -> manualLabel(context, item) }
                runCatching { context.shareText((listOf(boardTitle) + lines).joinToString("\n")) }
                    .onFailure { vm.show(R.string.error_general) }
            }) { Icon(Icons.Outlined.Share, stringResource(R.string.share)) }
        }
        Flow {
            Chip(stringResource(R.string.week), named == null) { selected = "" }
            state.lists.forEach { entry -> Chip(listName(entry), named?.id == entry.id) { selected = entry.id } }
            Chip(stringResource(R.string.new_list)) { listDialog = true }
        }
        if (named == null) Panel {
            val difference = budget - list.totalCents
            val status = weekBudgetStatus(list.totalCents, plan, state.settings)
            Text(stringResource(R.string.estimated_total, euros(list.totalCents)), color = LocalSaffron.current,
                style = MaterialTheme.typography.headlineMedium)
            BudgetState(status)
            LinearProgressIndicator(progress = { (list.totalCents / budget.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth(), color = budgetColor(status))
            Note(stringResource(if (difference < 0) R.string.over_by else R.string.under_by, euros(abs(difference))))
            if (selectedMarket != null) Note(stringResource(R.string.lowest_selected, selectedMarket.name))
            if (automatic.any { it.costCents == null } || manual.isNotEmpty()) Note(stringResource(R.string.unpriced_items))
            OutlinedButton({ marketSheet = true }) { Text(stringResource(R.string.compare)) }
        } else if (named.id != "standards") {
            TextButton({ removeList = true }) { Text(stringResource(R.string.delete_list)) }
        }
        if (automatic.isEmpty() && manual.isEmpty() && (named != null || list.alreadyHave.isEmpty())) {
            Note(stringResource(R.string.empty_shopping))
        }
        if (named == null) {
            list.itemsByAisle.forEach { (aisle, group) ->
                val remaining = group.filterNot { it.checked }
                if (remaining.isNotEmpty()) Panel {
                    Text(aisleName(aisle), style = MaterialTheme.typography.titleLarge)
                    remaining.forEach { item ->
                        ShoppingRow(item, { detailId = item.ingredient.id }) {
                            vm.update { it.withChecked(start, item.ingredient, item.packs, item.ingredient.id !in (it.shopping[start]?.checked ?: emptySet())) }
                        }
                    }
                }
            }
            if (list.alreadyHave.isNotEmpty()) Panel {
                Section(R.string.already_have)
                list.alreadyHave.forEach { item ->
                    ShoppingRow(item, { detailId = item.ingredient.id }, null)
                }
            }
            val removed = state.shopping[start]?.removed.orEmpty()
            if (removed.isNotEmpty()) {
                TextButton({ showRemoved = !showRemoved }) {
                    Text(stringResource(if (showRemoved) R.string.hide_removed else R.string.show_removed, number(removed.size)))
                }
                if (showRemoved) Panel {
                    removed.forEach { removedId ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(vm.ingredients[removedId]?.name?.inLanguage(language) ?: displayTag(removedId), Modifier.weight(1f))
                            TextButton({ vm.shopping(start) { it.copy(removed = it.removed - removedId) } }) {
                                Text(stringResource(R.string.restore))
                            }
                        }
                    }
                }
            }
        }
        Panel {
            Section(R.string.manual_items)
            manual.filterNot { it.checked }.forEach { entry ->
                ManualRow(entry, { editManual { rows -> rows.map { if (it.id == entry.id) it.copy(checked = true) else it } } },
                    { editManual { rows -> rows.filterNot { it.id == entry.id } } })
            }
            Field(input, { input = it }, R.string.article)
            Button({
                val entry = ManualItem(id(), input.trim())
                editManual { it + entry }
                input = ""
            }, enabled = input.isNotBlank()) { Text(stringResource(R.string.add_article)) }
        }
        if (automatic.any { it.checked } || manual.any { it.checked }) Panel {
            Section(R.string.bought)
            automatic.filter { it.checked }.forEach { item ->
                ShoppingRow(item, { detailId = item.ingredient.id }) {
                    vm.update { it.withChecked(start, item.ingredient, item.packs, false) }
                }
            }
            manual.filter { it.checked }.forEach { entry ->
                ManualRow(entry, { editManual { rows -> rows.map { if (it.id == entry.id) it.copy(checked = false) else it } } },
                    { editManual { rows -> rows.filterNot { it.id == entry.id } } })
            }
        }
    }
    if (listDialog) NameDialog(R.string.new_list, { listDialog = false }) { name ->
        val entry = ShoppingListState(id(), name)
        vm.update { it.copy(lists = it.lists + entry) }
        selected = entry.id
    }
    if (removeList && named != null) Confirm(R.string.delete_list_confirm, { removeList = false }) {
        vm.update { it.copy(lists = it.lists.filterNot { entry -> entry.id == named.id }) }
        selected = ""
        removeList = false
    }
    if (marketSheet) MarketSheet(vm, plan) { marketSheet = false }
    val detail = (automatic + list.alreadyHave).firstOrNull { it.ingredient.id == detailId }
    if (detail != null) ShoppingDetail(vm, start, detail, selectedMarket) { detailId = null }
}

@Composable
private fun budgetColor(status: BudgetStatus) = when (status) {
    BudgetStatus.roomToSpare, BudgetStatus.onBudget -> MaterialTheme.colorScheme.primary
    BudgetStatus.tight -> LocalSaffron.current
    BudgetStatus.over -> MaterialTheme.colorScheme.error
}

@Composable
internal fun BudgetState(status: BudgetStatus) {
    Text(stringResource(when (status) {
        BudgetStatus.roomToSpare -> R.string.budget_room
        BudgetStatus.onBudget -> R.string.budget_on
        BudgetStatus.tight -> R.string.budget_tight
        BudgetStatus.over -> R.string.budget_over
    }), color = budgetColor(status), style = MaterialTheme.typography.titleMedium)
}

@Composable
private fun listName(list: ShoppingListState): String =
    if (list.id == "standards") stringResource(R.string.standards) else list.name

private fun manualLabel(context: Context, item: ManualItem): String =
    if (item.qty == null || item.unit == null) item.text else "${item.text}, ${context.amount(item.qty, item.unit)}"

@Composable
private fun ManualRow(item: ManualItem, check: () -> Unit, remove: () -> Unit) {
    Row(Modifier.alpha(if (item.checked) 0.52f else 1f), verticalAlignment = Alignment.CenterVertically) {
        Checkbox(item.checked, { check() })
        Text(manualLabel(LocalContext.current, item), Modifier.weight(1f))
        IconButton(remove) { Icon(Icons.Outlined.DeleteOutline, stringResource(R.string.remove)) }
    }
}

/** "4 ×" for pieces (always rounded up), otherwise a rounded amount such as "250 g". */
private fun Context.shoppingAmount(item: ShoppingItem): String {
    val unit = item.ingredient.baseUnit
    return if (unit == "stk") getString(R.string.e_pieces, number(item.displayQuantity))
        else amount(niceQty(item.quantity, unit), unit)
}

/** "3 × 30-g-Bund" when the item is bought in labelled packs, otherwise null. */
private fun Context.buyLabel(item: ShoppingItem, language: String): String? {
    val pack = item.ingredient.pack
    if (item.packs <= 0 || pack.size == 1.0) return null
    val label = pack.label.takeIf { language == "de" && it.isNotBlank() } ?: amount(pack.size, pack.unit)
    return getString(R.string.e_pack_only, number(item.packs), label)
}

/** "davon 70 g, Rest 20 g, ca. 2,37 €": the need, what stays in the pack, the price. */
private fun Context.needLine(item: ShoppingItem): String {
    val unit = item.ingredient.baseUnit
    val pack = item.ingredient.pack
    // The rest from the rounded need, so "davon 4 g, Rest 16 g" adds up to the 20-g bunch.
    val need = if (unit == "stk") item.displayQuantity else niceQty(item.quantity, unit)
    val rest = if (pack.unit == unit) item.packs * pack.size - need else 0.0
    return facts(getString(R.string.e_need, shoppingAmount(item)),
        rest.takeIf { it >= 1.0 }?.let { getString(R.string.e_rest, amount(rest, unit)) },
        item.costCents?.let { getString(R.string.e_price_only, euros(it)) } ?: getString(R.string.unknown_price))
}

/** Pack line such as "1 × 5-Stück-Netz, ca. 1,79 €". The seed's pack labels are German only. */
private fun Context.packLine(item: ShoppingItem, language: String): String? {
    val pack = item.ingredient.pack
    // Ingredients without a known pack size (size 1, no price) only show the price state.
    val packless = pack.size == 1.0 && item.costCents == null
    if (item.packs <= 0) return null
    if (packless) return getString(R.string.unknown_price)
    // Loose produce ("1 Stück lose") needs no pack, only the price.
    if (pack.size == 1.0 && pack.unit == "stk") return item.costCents?.let { getString(R.string.e_price_only, euros(it)) }
        ?: getString(R.string.unknown_price)
    val label = pack.label.takeIf { language == "de" && it.isNotBlank() } ?: amount(pack.size, pack.unit)
    return item.costCents?.let { getString(R.string.e_pack_line, number(item.packs), label, euros(it)) }
        ?: "${getString(R.string.e_pack_only, number(item.packs), label)}${listSeparator()}${getString(R.string.unknown_price)}"
}

@Composable
private fun ShoppingRow(item: ShoppingItem, detail: () -> Unit, check: (() -> Unit)?) {
    val language = LocalLanguage.current
    val context = LocalContext.current
    val title = item.ingredient.name.inLanguage(language)
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).alpha(if (item.checked) 0.52f else 1f).clickable(onClick = detail),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (check != null) Checkbox(item.checked, { check() })
        IngredientPhoto(item.ingredient, Modifier.size(44.dp).clip(MaterialTheme.shapes.small)
            .background(MaterialTheme.colorScheme.surfaceVariant))
        Column(Modifier.weight(1f)) {
            // What to take from the shelf in bold ("3 × 30-g-Bund"), the need and the rest small below (Gemini review).
            val buy = context.buyLabel(item, language)
            Text(androidx.compose.ui.text.buildAnnotatedString {
                withStyle(androidx.compose.ui.text.SpanStyle(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)) {
                    append(buy ?: context.shoppingAmount(item))
                }
                append(" "); append(title)
            }, style = MaterialTheme.typography.bodyLarge)
            (if (buy != null) context.needLine(item) else context.packLine(item, language))?.let { Note(it) }
        }
    }
}

@Composable
private fun ShoppingDetail(vm: AppViewModel, start: String, item: ShoppingItem, market: Market?, close: () -> Unit) {
    val language = LocalLanguage.current
    val ingredient = item.ingredient
    val owned = ingredient.id in vm.state.stockIds
    var price by rememberSaveable(item.ingredient.id) { mutableStateOf("") }
    var forMarket by rememberSaveable { mutableStateOf(market != null) }
    val amount = decimal(price)?.takeIf { it in 0.0..10000.0 }
    Sheet(R.string.article, close) {
        Text(ingredient.name.inLanguage(language), style = MaterialTheme.typography.titleLarge)
        val titles = item.recipeIds.mapNotNull { vm.recipes[it]?.title?.inLanguage(language) }
        if (titles.isNotEmpty()) Note(stringResource(R.string.used_in, titles.joinToString(", ")))
        Flow {
            OutlinedButton({ vm.pantry(ingredient.id); close() }) {
                Text(stringResource(if (owned) R.string.remove_pantry else R.string.have_it))
            }
            OutlinedButton({
                vm.shopping(start) { it.copy(removed = it.removed + ingredient.id) }
                close()
            }) { Text(stringResource(R.string.remove)) }
        }
        Section(R.string.correct_price)
        Field(price, { price = it }, R.string.pack_price, keyboard = KeyboardType.Decimal)
        if (market != null) Chip(market.name, forMarket) { forMarket = !forMarket }
        Button({
            val key = if (forMarket) market?.id ?: "default" else "default"
            vm.update { snapshot ->
                val overrides = snapshot.priceOverrides[ingredient.id].orEmpty() + (key to ((amount ?: 0.0) * 100).roundToInt())
                snapshot.copy(priceOverrides = snapshot.priceOverrides + (ingredient.id to overrides))
            }
            close()
        }, enabled = amount != null) { Text(stringResource(R.string.save)) }
    }
}

@Composable
private fun MarketSheet(vm: AppViewModel, plan: WeekPlan, close: () -> Unit) {
    val comparison = remember(vm.engine, plan) { vm.engine.compareStores(plan) }
    Sheet(R.string.compare_markets, close) {
        Note(stringResource(R.string.market_estimates))
        if (comparison.isEmpty()) Note(stringResource(R.string.empty_markets))
        comparison.forEach { offer ->
            Panel {
                Text(offer.market.name, style = MaterialTheme.typography.titleLarge)
                Text(stringResource(R.string.estimated_total, euros(offer.totalCents)))
                Note(stringResource(if (offer.differenceCents == 0) R.string.cheapest else R.string.more_expensive,
                    euros(offer.differenceCents)))
            }
        }
    }
}
