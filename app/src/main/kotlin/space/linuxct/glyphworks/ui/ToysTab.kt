package space.linuxct.glyphworks.ui

import space.linuxct.glyphworks.pipeline.PipelineSimulation
import space.linuxct.glyphworks.ui.pipeline.portablePipeline
import space.linuxct.glyphworks.pipeline.runtime.PipelinePrefs
import space.linuxct.glyphworks.pipeline.native.NativeCatalog
import space.linuxct.glyphworks.pipeline.templates.BuiltinPipelines
import space.linuxct.glyphworks.core.design.DesignCodec
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import space.linuxct.pipeline.*

import android.animation.ValueAnimator
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import space.linuxct.glyphworks.ui.pipeline.simple.MatrixThumb
import space.linuxct.glyphworks.ui.pipeline.simple.ToyRulesSection
import space.linuxct.glyphworks.ui.theme.GlyphSwitch
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import space.linuxct.glyphworks.ui.pipeline.simple.simpleRuleRepository
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import space.linuxct.glyphworks.Core
import space.linuxct.glyphworks.R
import space.linuxct.glyphworks.core.PrefKeys
import space.linuxct.glyphworks.core.design.Design
import space.linuxct.glyphworks.core.preview.ToyPreview
import space.linuxct.glyphworks.screens.ScreenRegistry
import space.linuxct.glyphworks.review.reviewPromptWhenIdle

private val INTERACTIVE_PREVIEWS = ScreenRegistry.create().filter { it.interactive }.map { it.id }.toSet()

@Composable
internal fun ToysTab(
    innerPadding: PaddingValues,
    listState: LazyGridState,
    visible: Boolean,
    @Suppress("UNUSED_PARAMETER") onDeckGesture: (Boolean) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val catalogRevision by rememberPref(PipelinePrefs.LIBRARY_REVISION) { it.getLong(PipelinePrefs.LIBRARY_REVISION, 0) }
    val customDocuments = remember(catalogRevision) { Core.pipeline.projects().filter { it.entry()?.kind == ProgramKind.TOY }.associateBy { "pipeline_${it.id}" } }
    // Ambient is hidden (it closes the app on the Phone (4a) Pro's always-on display).
    val toyNames = mapOf(BLANK_TOY to stringResource(R.string.toy_blank_name)) +
        SCREEN_DISPLAY_NAMES.filterKeys { it !in HIDDEN_TOYS }.mapValues { stringResource(it.value) } + customDocuments.mapValues { it.value.name }

    var openToy by rememberSaveable { mutableStateOf<String?>(null) }
    var revision by remember { mutableIntStateOf(0) }
    var resumed by remember { mutableStateOf(false) }
    var motion by remember { mutableStateOf(ValueAnimator.areAnimatorsEnabled()) }
    LifecycleResumeEffect(visible) {
        resumed = true
        if (visible) revision++
        motion = ValueAnimator.areAnimatorsEnabled()
        onPauseOrDispose { resumed = false }
    }
    var design by remember { mutableStateOf<Design?>(null) }
    LaunchedEffect(revision) {
        design = withContext(Dispatchers.IO) { Core.ports.design.selected() }
    }
    val panelSize = Core.glyphLink.size
    var thumbnails by remember { mutableStateOf<Map<String, IntArray>>(emptyMap()) }
    LaunchedEffect(panelSize, revision, design, catalogRevision) {
        thumbnails = withContext(Dispatchers.IO) {
            SCREEN_DISPLAY_NAMES.keys.filter { it !in HIDDEN_TOYS }.associateWith { id ->
                ToyPreview.thumbnail(id, panelSize, Core.prefs, design)
            } + (BLANK_TOY to IntArray(panelSize * panelSize)) + customDocuments.mapValues { (_, doc) ->
                val configured = runCatching { portablePipeline(doc, Core.prefs, { design }, Core.designStore::load) }.getOrElse { doc }
                configured.preview.thumbnailAssetId?.let { asset ->
                    space.linuxct.pipeline.PipelineAssets(configured).frame(asset, panelSize, index = configured.preview.thumbnailFrame)?.copyOf()
                } ?: PipelineSimulation(configured, panelSize).use {
                    if (configured.preview.initialAction) it.dispatch(PipelineEvent("key.action", consumable = true))
                    it.advanceBy(configured.preview.elapsedMs); it.frame.copyOf()
                }
            }
        }
    }
    val currentToy by rememberPref(PrefKeys.CURRENT_SCREEN) {
        it.getString(PrefKeys.CURRENT_SCREEN, PrefKeys.CURRENT_SCREEN_DEF)
    }
    // The user's order, toys in use first. Re-read whenever a switch moves or the tab comes back.
    val order = remember(revision, toyNames.keys) {
        normalizeToyOrder(Core.prefs.getString(PrefKeys.SCREEN_ORDER, PrefKeys.SCREEN_ORDER_DEF), toyNames.keys.toList())
            .filter { it != BLANK_TOY }
    }
    val enabled = remember(revision, order) { order.associateWith { Core.prefs.getBoolean(PrefKeys.screenEnabled(it), true) } }

    val askPermission = rememberToyPermissionPrompt { revision++ }
    fun toggle(id: String, checked: Boolean) {
        if (id !in toyNames || id == BLANK_TOY) return
        Core.prefs.putBoolean(PrefKeys.screenEnabled(id), checked)
        space.linuxct.glyphworks.core.DebugLog.i("Toys", "$id -> ${if (checked) "ON" else "off"}")
        // Switching a toy on puts it on the Matrix (and ends any test), and asks for what it needs.
        if (checked) { ToyTest.cancel(); selectToy(id); askPermission(id) }
        // A toy and its rules are one thing: switching the toy off switches its rules off.
        if (!checked) scope.launch(Dispatchers.IO) { simpleRuleRepository().disableForToy(id) }
        // Switching it back on brings back the rules its switch-off paused.
        if (checked) scope.launch(Dispatchers.IO) { simpleRuleRepository().enableForToy(id) }
        // Keep the active indicator and the hardware selection in agreement when its toy
        // leaves the rotation. With nothing else on, the Matrix goes back to "off".
        if (!checked && currentToy == id) {
            val next = order.firstOrNull { it != id && Core.prefs.getBoolean(PrefKeys.screenEnabled(it), true) } ?: BLANK_TOY
            Core.scheduler.run { Core.screenManager.selectScreen(next) }
        }
        revision++
    }

    val shown = currentToy.takeIf { it in toyNames } ?: BLANK_TOY
    val player = rememberToyPlayer(shown, panelSize, revision + catalogRevision.toInt(), design, visible && resumed && openToy == null, motion)
    val on = order.filter { enabled[it] == true }
    val off = order.filter { enabled[it] != true }

    // One grid with a stable key per toy, so a switched tile slides between the two groups.
    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp, end = 16.dp,
            top = innerPadding.calculateTopPadding() + 4.dp,
            bottom = innerPadding.calculateBottomPadding() + 16.dp,
        ),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item("hero", span = { GridItemSpan(maxLineSpan) }) {
            Column(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                MatrixThumb(
                    player.frame.value, panelSize, side = 184.dp,
                    modifier = if (shown in INTERACTIVE_PREVIEWS || shown in customDocuments) Modifier.clip(CircleShape).clickable { player.interact() } else Modifier,
                )
                Text(
                    stringResource(R.string.v7_toys_now, if (shown == BLANK_TOY) stringResource(R.string.v7_toys_nothing) else toyNames[shown].orEmpty()),
                    Modifier.padding(top = 14.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        item("on-label", span = { GridItemSpan(maxLineSpan) }) { ToySectionLabel(stringResource(R.string.v7_toys_active)) }
        if (on.isEmpty()) item("none", span = { GridItemSpan(maxLineSpan) }) {
            Text(stringResource(R.string.v7_toys_none_active), Modifier.padding(horizontal = 4.dp).animateItem(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        items(on, key = { it }) { id -> ToyGridTile(id, toyNames, thumbnails, panelSize, enabled, customDocuments.keys, ::toggle, Modifier.animateItem()) { openToy = id } }
        item("off-label", span = { GridItemSpan(maxLineSpan) }) { ToySectionLabel(stringResource(R.string.v7_toys_others), Modifier.animateItem()) }
        items(off, key = { it }) { id -> ToyGridTile(id, toyNames, thumbnails, panelSize, enabled, customDocuments.keys, ::toggle, Modifier.animateItem()) { openToy = id } }
    }

    openToy?.let { id ->
        ToyPage(
            id = id,
            name = toyNames[id].orEmpty(),
            current = currentToy,
            panelSize = panelSize,
            design = design,
            motion = motion,
            onToggle = { toggle(id, it) },
            onTest = { previous -> testToy(id, previous); revision++ },
            onClose = { openToy = null; revision++ },
        )
    }
}

@Composable
private fun ToySectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier.padding(start = 4.dp, top = 14.dp, bottom = 2.dp).semantics { heading() },
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun ToyGridTile(
    id: String,
    names: Map<String, String>,
    thumbnails: Map<String, IntArray>,
    panelSize: Int,
    enabled: Map<String, Boolean>,
    custom: Set<String>,
    onToggle: (String, Boolean) -> Unit,
    modifier: Modifier,
    onOpen: () -> Unit,
) {
    ToyTile(
        name = names[id].orEmpty(),
        // First sentence only: one short line, like Nothing's own tiles.
        subtitle = if (id in custom) "" else stringResource(toyDescription(id)).let { d -> d.substringBefore(". ").let { if (it.length < d.length) "$it." else d } },
        thumbnail = thumbnails[id],
        panelSize = panelSize,
        checked = enabled[id] == true,
        onToggle = { onToggle(id, it) },
        onOpen = onOpen,
        modifier = modifier,
    )
}

/**
 * Shows a toy on the Matrix for a few seconds, then gives the Matrix back to what was there.
 * One test at a time: a new test keeps the original toy to return to, and choosing a toy by hand
 * (switching one on) cancels the return.
 */
private object ToyTest {
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private var restore: Runnable? = null
    private var original: String? = null
    var testing: String? = null
        private set

    fun start(id: String, current: String) {
        val back = original ?: current
        cancel()
        original = back
        testing = id
        space.linuxct.glyphworks.core.DebugLog.i("Toys", "test $id for ${TEST_MS / 1000}s (then back to $back)")
        selectToy(id)
        restore = Runnable {
            val now = Core.prefs.getString(PrefKeys.CURRENT_SCREEN, PrefKeys.CURRENT_SCREEN_DEF)
            if (now == id && back != id) selectToy(back)
            original = null; testing = null; restore = null
        }.also { handler.postDelayed(it, TEST_MS) }
    }

    /** The user picked a toy: keep it, forget the pending return. */
    fun cancel() {
        restore?.let(handler::removeCallbacks)
        restore = null; original = null; testing = null
    }
}

private fun testToy(id: String, previous: String) = ToyTest.start(id, previous)

/** Pref keys that change on their own and must not restart the preview. */
private val PREVIEW_IGNORED_KEYS = setOf(PrefKeys.CURRENT_SCREEN, PrefKeys.SERVICE_HEARTBEAT, PrefKeys.TOY_LAST_BOUND)

private const val TEST_MS = 15_000L

/** A Nothing-style tile: matrix top left, switch top right, name and one line below. */
@Composable
private fun ToyTile(
    name: String,
    subtitle: String,
    thumbnail: IntArray?,
    panelSize: Int,
    checked: Boolean?,
    onToggle: (Boolean) -> Unit,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val dim = checked == false
    Card(
        modifier = modifier.heightIn(min = 128.dp).clip(TILE_SHAPE).clickable(onClick = onOpen),
        shape = TILE_SHAPE,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        elevation = CardDefaults.cardElevation(0.dp),
    ) {
        Column(Modifier.fillMaxWidth().heightIn(min = 128.dp).padding(14.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) {
                MatrixThumb(thumbnail, panelSize, Modifier.graphicsLayer { alpha = if (dim) 0.45f else 1f }, side = 44.dp)
                if (checked != null) {
                    val label = name
                    GlyphSwitch(checked, onToggle, Modifier.semantics { contentDescription = label })
                }
            }
            Column(Modifier.padding(top = 12.dp)) {
                Text(name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    color = if (dim) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface)
                if (subtitle.isNotEmpty()) Text(subtitle, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

private val TILE_SHAPE = RoundedCornerShape(22.dp)

/** One toy, full screen: live preview, on/off, show now, its options and the rules that use it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ToyPage(
    id: String,
    name: String,
    current: String,
    panelSize: Int,
    design: Design?,
    motion: Boolean,
    onToggle: (Boolean) -> Unit,
    onTest: (previous: String) -> Unit,
    onClose: () -> Unit,
) {
    var testing by remember { mutableStateOf(false) }
    LaunchedEffect(testing) { if (testing) { delay(TEST_MS); testing = false } }
    // Its own full-screen window, so it covers the whole app (tabs and navigation bar included).
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
    var optionsRevision by remember { mutableIntStateOf(0) }
    val player = rememberToyPlayer(id, panelSize, optionsRevision, design, true, motion)
    // Options write straight to prefs: rebuild the preview when a setting really changes (not on
    // a timer, which restarted animations and wiped a tap on the preview).
    DisposableEffect(id) {
        val listener: (String) -> Unit = { key -> if (key !in PREVIEW_IGNORED_KEYS) optionsRevision++ }
        Core.prefs.addChangeListener(listener)
        onDispose { Core.prefs.removeChangeListener(listener) }
    }
    // The real state, so the switch follows a rule switched on from this very page.
    val enabled by rememberPref(PrefKeys.screenEnabled(id)) { it.getBoolean(PrefKeys.screenEnabled(id), true) }
    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text(name) },
                navigationIcon = { IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.v7_back)) } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 32.dp),
        ) {
            Box(Modifier.fillMaxWidth().padding(vertical = 16.dp), contentAlignment = Alignment.Center) {
                MatrixThumb(player.frame.value, panelSize, Modifier.clip(CircleShape).clickable { player.interact() }, side = 184.dp)
            }
            Card(shape = TILE_SHAPE, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer), elevation = CardDefaults.cardElevation(0.dp)) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.v7_toy_enabled), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                    val label = stringResource(R.string.v7_toy_enabled)
                    GlyphSwitch(enabled, onToggle, Modifier.semantics { contentDescription = label })
                }
                HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.onSurface.copy(alpha = .07f))
                Row(
                    Modifier.fillMaxWidth().clickable(enabled = !testing) { testing = true; onTest(current) }.padding(horizontal = 16.dp, vertical = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(if (testing) R.string.v7_toy_testing else R.string.v7_toy_test), style = MaterialTheme.typography.bodyLarge)
                        Text(stringResource(R.string.v7_toy_test_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Icon(Icons.Outlined.PlayArrow, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (id in TOYS_WITH_SETTINGS) {
                ToySectionLabel(stringResource(R.string.v7_toy_options))
                Card(Modifier.padding(top = 6.dp), shape = TILE_SHAPE, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer), elevation = CardDefaults.cardElevation(0.dp)) {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) { ToySettingsContent(id) }
                }
            }
            ToyRulesSection(id)
        }
    }
    }
}

internal const val BLANK_TOY = space.linuxct.glyphworks.pipeline.runtime.PipelineController.BLANK_ID
internal val HIDDEN_TOYS = setOf("ambient")

/** "Matrix off" first, then the toys in use, then the rest, each group in the user's order. */
private fun activeFirst(order: List<String>): List<String> {
    val (on, off) = order.filter { it != BLANK_TOY }.partition { Core.prefs.getBoolean(PrefKeys.screenEnabled(it), true) }
    return listOf(BLANK_TOY) + on + off
}

private fun openToyRequest(context: Context) {
    val intent = Intent(Intent.ACTION_SENDTO, ToyRequest.mailtoUri.toUri()).apply {
        putExtra(Intent.EXTRA_EMAIL, arrayOf(ToyRequest.EMAIL))
        putExtra(Intent.EXTRA_SUBJECT, ToyRequest.SUBJECT)
        putExtra(Intent.EXTRA_TEXT, ToyRequest.BODY)
    }
    try {
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, R.string.toys_request_no_email, Toast.LENGTH_SHORT).show()
    }
}

/** Measure both actions even when Settings is absent. Unplaced actions have no hit target or semantics. */
@Composable
private fun ToyActions(hasSettings: Boolean, modifier: Modifier, content: @Composable () -> Unit) {
    Layout(content = content, modifier = modifier) { measurables, constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val play = measurables[0].measure(loose)
        val settings = measurables[1].measure(loose)
        val gap = 10.dp.roundToPx()
        val rowWidth = play.width + gap + settings.width
        val horizontal = rowWidth <= constraints.maxWidth
        val height = if (horizontal) maxOf(play.height, settings.height)
            else play.height + 6.dp.roundToPx() + settings.height
        layout(constraints.maxWidth, height) {
            if (horizontal && hasSettings) {
                val left = (constraints.maxWidth - rowWidth) / 2
                play.placeRelative(left, (height - play.height) / 2)
                settings.placeRelative(left + play.width + gap, (height - settings.height) / 2)
            } else {
                play.placeRelative((constraints.maxWidth - play.width) / 2, if (horizontal) (height - play.height) / 2 else 0)
                if (hasSettings) settings.placeRelative((constraints.maxWidth - settings.width) / 2, play.height + 6.dp.roundToPx())
            }
        }
    }
}

@Stable
private class ToyPlayerState(size: Int) {
    val frame = mutableStateOf(IntArray(size * size))
    var engine: PipelineSimulation? = null
    fun interact() {
        engine?.let { it.dispatch(PipelineEvent("key.action", consumable = true)); frame.value = it.frame }
    }
}

@Composable
private fun rememberToyPlayer(
    id: String,
    size: Int,
    revision: Int,
    design: Design?,
    running: Boolean,
    motion: Boolean,
): ToyPlayerState {
    val state = remember(size) { ToyPlayerState(size) }
    LaunchedEffect(id, size, revision, design, running, motion) {
        if (!running) return@LaunchedEffect
        val original = Core.pipeline.document(id) ?: return@LaunchedEffect
        val configured = withContext(Dispatchers.IO) {
            runCatching { portablePipeline(original, Core.prefs, { design }, Core.designStore::load) }
                .getOrElse { NativeCatalog.exportSettings(original, Core.prefs) }
        }
        val engine = PipelineSimulation(configured, size)
        state.engine = engine
        try {
            if (id == "dino" || configured.preview.initialAction) engine.dispatch(PipelineEvent("key.action", consumable = true))
            engine.advanceBy(configured.preview.elapsedMs)
            state.frame.value = engine.frame
            if (motion) {
                var previous = System.nanoTime()
                while (isActive) {
                    delay(50)
                    val now = System.nanoTime()
                    engine.advanceBy(((now - previous) / 1_000_000).coerceIn(1, 150))
                    previous = now
                    val frame = engine.frame
                    if (!state.frame.value.contentEquals(frame)) state.frame.value = frame
                }
            } else {
                // Keep tap interaction available without advancing an automatic animation.
                kotlinx.coroutines.awaitCancellation()
            }
        } finally {
            state.engine = null
            engine.close()
        }
    }
    return state
}

private fun toyDescription(id: String): Int = when (id) {
    ToyRequest.ID -> R.string.toys_request_description
    BLANK_TOY -> R.string.toys_desc_blank
    "ambient" -> R.string.toys_desc_ambient
    "clock" -> R.string.toys_desc_clock
    "eyes" -> R.string.toys_desc_eyes
    "speed" -> R.string.toys_desc_speed
    "battery" -> R.string.toys_desc_battery
    "notifications" -> R.string.toys_desc_notifications
    "weather" -> R.string.toys_desc_weather
    "solar" -> R.string.toys_desc_solar
    "moon" -> R.string.toys_desc_moon
    "dice" -> R.string.toys_desc_dice
    "coin" -> R.string.toys_desc_coin
    "dino" -> R.string.toys_desc_dino
    "bottle" -> R.string.toys_desc_bottle
    "counter" -> R.string.toys_desc_counter
    "breathing" -> R.string.toys_desc_breathing
    "timer" -> R.string.toys_desc_timer
    "compass" -> R.string.toys_desc_compass
    "level" -> R.string.toys_desc_level
    "visualizer" -> R.string.toys_desc_visualizer
    else -> R.string.toys_desc_custom
}
