package de.mo.moeat

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import de.mo.moeat.ui.*
import java.time.LocalDate

class MainActivity : ComponentActivity() {
    private val shared = mutableStateOf<SharedContent?>(null)
    private val reminder = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) receive(intent)
        setContent {
            val vm: AppViewModel = viewModel()
            MoeatTheme(vm.state.settings.theme) {
                MoeatApp(vm, shared.value, { shared.value = null }, reminder.value) { reminder.value = null }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        receive(intent)
    }

    private fun receive(intent: Intent?) {
        intent?.getStringExtra(Reminders.OPEN)?.takeIf { it in Reminders.keys }?.let {
            reminder.value = it
            return
        }
        if (intent?.action != Intent.ACTION_SEND) return
        val text = intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
        val image = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
            else @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_STREAM)
        if (text.isBlank() && image == null) return
        shared.value = SharedContent(text, listOfNotNull(image))
    }
}

private data class TabItem(val key: String, val label: Int, val icon: ImageVector)

private val tabs = listOf(
    TabItem("week", R.string.tab_week, Icons.Outlined.CalendarMonth),
    TabItem("home", R.string.tab_home, Icons.Outlined.Kitchen),
    TabItem("shopping", R.string.tab_shopping, Icons.Outlined.ShoppingBasket),
    TabItem("cookbook", R.string.tab_cookbook, Icons.AutoMirrored.Outlined.MenuBook),
    TabItem("profile", R.string.tab_profile, Icons.Outlined.Person),
)

private val StackSaver = listSaver<List<String>, String>(save = { it }, restore = { it })

/** Routes are tab-separated: "recipe\tid\tslotKey", "cook\tid", "editor\tmode\tid", "import", "scan". */
@Composable
internal fun MoeatApp(
    vm: AppViewModel, shared: SharedContent?, consumeShared: () -> Unit,
    reminder: String?, consumeReminder: () -> Unit,
) {
    var tab by rememberSaveable { mutableStateOf("week") }
    var stack by rememberSaveable(stateSaver = StackSaver) { mutableStateOf(listOf<String>()) }
    var start by rememberSaveable { mutableStateOf(monday().toString()) }
    var day by rememberSaveable { mutableIntStateOf(LocalDate.now().dayOfWeek.value - 1) }
    var setup by rememberSaveable { mutableStateOf<Boolean?>(null) }
    var sheet by rememberSaveable { mutableStateOf("") }
    var incoming by remember { mutableStateOf<SharedContent?>(null) }
    val snackbar = remember { SnackbarHostState() }

    // Keeps each screen's saved state while something is pushed on top of it; dropped screens lose it.
    val holder = rememberSaveableStateHolder()
    fun keyAt(list: List<String>, index: Int) = "$index:${list[index]}"
    fun setStack(next: List<String>) {
        val kept = next.indices.map { keyAt(next, it) }.toSet()
        stack.indices.map { keyAt(stack, it) }.filterNot { it in kept }.forEach(holder::removeState)
        stack = next
    }
    fun push(route: String) = setStack(stack + route)
    fun pop() = setStack(stack.dropLast(1))
    fun openProfile() {
        sheet = ""
        setStack(emptyList())
        tab = "profile"
    }

    LaunchedEffect(vm.loading) {
        if (vm.loading || setup != null || vm.storageUnavailable) return@LaunchedEffect
        // Show the guided setup until it has been completed.
        setup = !vm.state.settings.onboardingDone
    }
    LaunchedEffect(shared) {
        if (shared != null) {
            incoming = shared
            consumeShared()
            setStack(stack.filterNot { it == "import" } + "import")
        }
    }
    // A tapped reminder opens its screen: today's week, this week's list, or planning next week.
    LaunchedEffect(reminder, setup) {
        if (reminder == null || setup != false) return@LaunchedEffect
        val today = LocalDate.now()
        setStack(emptyList())
        if (reminder == Reminders.PLAN) {
            start = monday(today).plusWeeks(1).toString(); day = 0; tab = "week"; sheet = "plan"
        } else {
            start = monday(today).toString(); day = today.dayOfWeek.value - 1; sheet = ""
            tab = if (reminder == Reminders.SHOPPING) "shopping" else "week"
        }
        consumeReminder()
    }
    val notice = vm.notice
    val message = notice?.let { if (vm.noticeArgs.isEmpty()) stringResource(it) else stringResource(it, *vm.noticeArgs) }
    val toProfile = stringResource(R.string.to_profile)
    LaunchedEffect(notice) {
        if (notice == null || message == null) return@LaunchedEffect
        val result = snackbar.showSnackbar(message, actionLabel = if (notice == R.string.error_no_key) toProfile else null,
            withDismissAction = notice != R.string.error_no_key, duration = SnackbarDuration.Short)
        vm.clearNotice()
        if (result == SnackbarResult.ActionPerformed) openProfile()
    }
    BackHandler(enabled = stack.isNotEmpty()) { pop() }
    BackHandler(enabled = stack.isEmpty() && tab != "week" && setup == false) { tab = "week" }

    val ready = !vm.loading && !vm.storageUnavailable && setup == false
    val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            if (ready && stack.isEmpty()) Surface(color = MaterialTheme.colorScheme.surface) {
                Row(Modifier.fillMaxWidth().navigationBarsPadding().height(80.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    tabs.forEach { item ->
                        NavigationBarItem(tab == item.key, { tab = item.key }, icon = { Icon(item.icon, null) },
                            label = { Text(stringResource(item.label), maxLines = 1) },
                            colors = NavigationBarItemDefaults.colors(indicatorColor = MaterialTheme.colorScheme.surfaceVariant))
                    }
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding)) {
            when {
                vm.loading || (setup == null && !vm.storageUnavailable) -> Column(Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator()
                    Spacer(Modifier.height(16.dp))
                    Note(stringResource(R.string.loading))
                }
                vm.storageUnavailable -> Page {
                    Brand()
                    Note(stringResource(R.string.error_load), error = true)
                    Button(vm::load) { Text(stringResource(R.string.retry)) }
                    OutlinedButton(vm::startOver) { Text(stringResource(R.string.start_over)) }
                    Note(stringResource(R.string.start_over_note))
                }
                setup == true -> SetupScreen(vm, start, finish = {
                    setup = false
                    tab = "week"
                }, cancel = if (vm.state.settings.onboardingDone) ({ setup = false }) else null)
                // Opening a screen slides it in from the reading direction, going back slides it out (Material
                // shared axis, 280 ms). The exiting screen keeps the stack it was drawn with.
                else -> AnimatedContent(stack, contentKey = { it.size }, label = "screens", transitionSpec = {
                    val forward = targetState.size > initialState.size
                    val sign = (if (forward) 1 else -1) * (if (rtl) -1 else 1)
                    (slideInHorizontally(tween(280, easing = FastOutSlowInEasing)) { sign * it / 5 } + fadeIn(tween(220, 60))) togetherWith
                        (slideOutHorizontally(tween(280, easing = FastOutSlowInEasing)) { -sign * it / 10 } + fadeOut(tween(140)))
                }) { shown ->
                    if (shown.isNotEmpty()) holder.SaveableStateProvider(keyAt(shown, shown.lastIndex)) {
                        Route(vm, shown.last(), start, incoming, ::push, ::pop, ::openProfile,
                            replace = { setStack(stack.dropLast(1) + it) }, place = { sheet = "place\t$it" })
                    } else Crossfade(tab, animationSpec = tween(200), label = "tab") { current ->
                    holder.SaveableStateProvider("tab:$current") { when (current) {
                        "shopping" -> ShoppingScreen(vm, start, openScan = { push("scan") })
                        "cookbook" -> CookbookScreen(vm, start, openRecipe = { push("recipe\t$it\t") },
                            openImport = { incoming = null; push("import") }, create = { push("editor\tnew\t") },
                            idea = { sheet = "idea" })
                        "profile" -> ProfileScreen(vm, restartSetup = { setup = true })
                        "home" -> HomeScreen(vm, start, openRecipe = { push("recipe\t$it\t") }, place = { sheet = "place\t$it" })
                        else -> WeekScreen(vm, start, day,
                            changeWeek = { start = LocalDate.parse(start).plusWeeks(it.toLong()).toString() },
                            changeDay = { day = it }, planWeek = { sheet = "plan" },
                            openRecipe = { id, key -> push("recipe\t$id\t${key.orEmpty()}") },
                            swap = { sheet = "swap\t$it" }, add = { d, meal -> sheet = "add\t$d\t${meal.orEmpty()}" },
                            shopping = { tab = "shopping" },
                            goToToday = { start = monday().toString(); day = LocalDate.now().dayOfWeek.value - 1 },
                            openProfile = ::openProfile)
                    } }
                    }
                }
            }
        }
    }

    val parts = sheet.split('\t')
    val close = { sheet = "" }
    if (ready) CompositionLocalProvider(LocalNotice provides message) { when (parts[0]) {
        "plan" -> PlanSheet(vm, start, close) {
            sheet = ""
            setStack(emptyList())
            tab = "week"
        }
        "swap" -> SwapSheet(vm, start, parts.getOrElse(1) { "" }, close)
        "add" -> AddSheet(vm, start, parts.getOrNull(1)?.toIntOrNull() ?: 0, parts.getOrNull(2)?.ifEmpty { null }, close)
        "place" -> PlaceSheet(vm, start, parts.getOrElse(1) { "" }, close)
        "idea" -> IdeaSheet(vm, close, opened = {
            sheet = ""
            push("editor\tdraft\t")
        }, openProfile = ::openProfile)
    } }
}

@Composable
private fun Route(
    vm: AppViewModel, route: String, start: String, incoming: SharedContent?,
    push: (String) -> Unit, pop: () -> Unit, openProfile: () -> Unit, replace: (String) -> Unit, place: (String) -> Unit,
) {
    val parts = route.split('\t')
    val arg = parts.getOrElse(1) { "" }
    when (parts[0]) {
        "recipe" -> RecipeScreen(vm, start, arg, parts.getOrNull(2)?.ifEmpty { null }, pop,
            edit = { push("editor\tedit\t$it") }, cook = { id, portions -> push("cook\t$id\t$portions") }, place = place)
        "cook" -> CookMode(vm, arg, parts.getOrNull(2)?.toDoubleOrNull(), pop)
        "editor" -> RecipeEditor(vm, arg, parts.getOrElse(2) { "" }, pop, saved = { replace("recipe\t$it\t") })
        "import" -> key(incoming) {
            ImportScreen(vm, incoming, pop, openDraft = { push("editor\tdraft\t") }, openProfile = openProfile)
        }
        "scan" -> ScanScreen(vm, start, pop, openRecipe = { push("recipe\t$it\t") }, place = place, openProfile = openProfile)
        else -> LaunchedEffect(route) { pop() }
    }
}
