package space.linuxct.glyphworks.ui.pipeline.simple

import android.app.TimePickerDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.text.format.DateFormat
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import space.linuxct.glyphworks.Core
import space.linuxct.glyphworks.R
import space.linuxct.glyphworks.notifications.NotificationAccess
import space.linuxct.glyphworks.pipeline.runtime.RuleIntro
import space.linuxct.glyphworks.pipeline.simple.SimpleRule
import space.linuxct.glyphworks.pipeline.simple.SimpleRuleRepository
import space.linuxct.glyphworks.pipeline.simple.SimpleShow
import space.linuxct.glyphworks.pipeline.simple.SimpleTrigger
import space.linuxct.glyphworks.ui.MainActivity
import space.linuxct.glyphworks.ui.filledButtonColors
import space.linuxct.glyphworks.ui.requestPeakRefreshRateWhileVisible
import space.linuxct.glyphworks.ui.theme.GlyphSwitch
import space.linuxct.glyphworks.ui.theme.GlyphWorksTheme
import space.linuxct.glyphworks.ui.theme.dialogSurface
import space.linuxct.glyphworks.ui.theme.glyphCorner

/** Edits one rule: When → Show → For. Opened from the Rules tab or from a toy's settings. */
class SimpleRulesActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Core.init(this)
        requestPeakRefreshRateWhileVisible()
        enableEdgeToEdge()
        val ruleId = intent.getStringExtra(EXTRA_RULE)
        val presetToy = intent.getStringExtra(EXTRA_TOY)
        setContent { GlyphWorksTheme { RuleEditorScreen(ruleId, presetToy, onClose = ::finish) } }
    }

    companion object {
        private const val EXTRA_RULE = "rule"
        private const val EXTRA_TOY = "toy"
        fun editIntent(context: Context, ruleId: String): Intent = Intent(context, SimpleRulesActivity::class.java).putExtra(EXTRA_RULE, ruleId)
        fun newIntent(context: Context, toy: String? = null): Intent = Intent(context, SimpleRulesActivity::class.java).apply { if (toy != null) putExtra(EXTRA_TOY, toy) }
    }
}

private data class DesignChoice(val id: String, val name: String, val frame: IntArray?)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun RuleEditorScreen(ruleId: String?, presetToy: String?, onClose: () -> Unit) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val repository = remember { simpleRuleRepository() }
    val size = Core.glyphLink.size
    // Saved across rotation (the activity is recreated): the rule as JSON.
    var rule by androidx.compose.runtime.saveable.rememberSaveable(stateSaver = RULE_SAVER) { mutableStateOf<SimpleRule?>(null) }
    var found by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(ruleId != null) }
    val isNew = ruleId == null || !found
    val askPermission = space.linuxct.glyphworks.ui.rememberRulePermissionPrompt()
    var message by remember { mutableStateOf<String?>(null) }
    var appPicker by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var more by remember { mutableStateOf(false) }
    var notificationAccess by remember { mutableStateOf(true) }
    var toyThumbs by remember { mutableStateOf<Map<String, IntArray?>>(emptyMap()) }
    var designs by remember { mutableStateOf<List<DesignChoice>>(emptyList()) }

    LaunchedEffect(Unit) {
        if (rule != null) {
            toyThumbs = withContext(Dispatchers.IO) { (SimpleShow.TOYS + SimpleShow.OFF).associateWith { RuleThumbnails.toy(it, size) } }
            return@LaunchedEffect
        }
        val loaded = withContext(Dispatchers.IO) { ruleId?.let { id -> repository.list().find { it.id == id } } }
        // A rule deleted meanwhile opens as a new one, not as "Edit rule" saving a copy.
        found = loaded != null
        rule = loaded ?: if (presetToy != null) SimpleRule(id = SimpleRule.newId(), trigger = SimpleTrigger.FACE_DOWN, show = presetToy)
            else SimpleRule(id = SimpleRule.newId(), trigger = SimpleTrigger.NOTIFICATION_APP, show = "clock", durationMs = SimpleRule.DEFAULT_DURATION_MS)
        more = rule?.notAtNight ?: false
        toyThumbs = withContext(Dispatchers.IO) { (SimpleShow.TOYS + SimpleShow.OFF).associateWith { RuleThumbnails.toy(it, size) } }
    }
    LifecycleResumeEffect(Unit) {
        notificationAccess = NotificationAccess.isGranted(context)
        // Only designs with art for this phone's Matrix: the others would never show.
        scope.launch { designs = withContext(Dispatchers.IO) { Core.designStore.list().filter { d -> Core.designStore.load(d.id)?.variantForSize(size)?.frames?.isNotEmpty() == true }.map { DesignChoice(it.id, it.name, RuleThumbnails.design(it.id, size)) } } }
        onPauseOrDispose {}
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(if (isNew) R.string.simple_rules_new else R.string.simple_rules_edit)) },
                navigationIcon = { IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.simple_rules_back)) } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { padding ->
        val current = rule ?: return@Scaffold
        fun update(next: SimpleRule) {
            // Asks right away for what the new trigger or toy needs (music → notification access…).
            if (next.show != current.show || next.trigger != current.trigger || next.alsoWhile != current.alsoWhile) askPermission(next)
            rule = next
        }
        fun pickTrigger(trigger: SimpleTrigger) {
            val duration = when {
                trigger.isState && !current.trigger.isState -> 0L
                !trigger.isState && current.durationMs <= 0 -> SimpleRule.DEFAULT_DURATION_MS
                else -> current.durationMs
            }
            // "Music is playing" shows the music visualizer unless the user picks something else.
            // "Music is playing" suggests the visualizer, unless the rule was made for a given toy.
            val show = if (trigger == SimpleTrigger.MUSIC && current.trigger != SimpleTrigger.MUSIC && presetToy == null) "visualizer" else current.show
            update(current.copy(trigger = trigger, durationMs = duration, show = show, withAction = if (show != current.show) false else current.withAction))
            if (trigger == SimpleTrigger.NOTIFICATION_APP && current.appPackage.isBlank()) appPicker = true
        }
        fun pickTime(minutes: Int, onPicked: (Int) -> Unit) =
            TimePickerDialog(context, { _, h, m -> onPicked(h * 60 + m) }, minutes / 60, minutes % 60, DateFormat.is24HourFormat(context)).show()

        Column(Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 48.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Surface(color = MaterialTheme.colorScheme.onSurface, contentColor = MaterialTheme.colorScheme.surface, shape = glyphCorner(18.dp, 24.dp), modifier = Modifier.fillMaxWidth()) {
                Text(SimpleRuleWording.sentence(resources, current), Modifier.padding(16.dp), style = MaterialTheme.typography.titleMedium)
            }

            Step(1, stringResource(R.string.simple_rules_step_when)) {
                SimpleRuleWording.triggerGroups.forEach { (group, triggers) ->
                    GroupLabel(stringResource(group))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        triggers.forEach { trigger -> Choice(stringResource(SimpleRuleWording.triggerChip(trigger)), current.trigger == trigger) { pickTrigger(trigger) } }
                    }
                }
                when (current.trigger) {
                    SimpleTrigger.NOTIFICATION_APP -> DetailRow(stringResource(R.string.simple_rules_app_label)) {
                        AssistChip(onClick = { appPicker = true }, label = { Text(current.appLabel.ifBlank { stringResource(R.string.simple_rules_app_choose) }) }, leadingIcon = { Icon(Icons.Outlined.Apps, null, Modifier.size(18.dp)) })
                    }
                    SimpleTrigger.DAILY -> DetailRow(stringResource(R.string.simple_rules_time_label)) {
                        AssistChip(onClick = { pickTime(current.hour * 60 + current.minute) { update(current.copy(hour = it / 60, minute = it % 60)) } },
                            label = { Text(SimpleRuleWording.clock(current.hour, current.minute)) }, leadingIcon = { Icon(Icons.Outlined.Schedule, null, Modifier.size(18.dp)) })
                    }
                    SimpleTrigger.MUSIC -> Hint(stringResource(R.string.simple_rules_music_hint))
                    SimpleTrigger.ALWAYS -> Hint(stringResource(R.string.v7_always_hint))
                    SimpleTrigger.DOUBLE_TAP -> Hint(stringResource(R.string.simple_rules_tap_hint))
                    else -> Unit
                }
                // "Only if…": extra states to combine with the trigger (music + face down…).
                GroupLabel(stringResource(R.string.v7_only_if))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SimpleTrigger.CONDITIONS.filter { it != current.trigger }.forEach { state ->
                        val on = state in current.requiredStates
                        Choice(stringResource(SimpleRuleWording.triggerChip(state)), on) {
                            update(if (state == SimpleTrigger.FACE_DOWN && current.trigger == SimpleTrigger.DOUBLE_TAP) current.copy(onlyFaceDown = !on)
                                else current.copy(alsoWhile = if (on) current.alsoWhile - state else current.alsoWhile + state))
                        }
                    }
                }
                if (current.requiredStates.isNotEmpty()) Hint(stringResource(R.string.v7_only_if_hint))
                if ((current.trigger in setOf(SimpleTrigger.NOTIFICATION_ANY, SimpleTrigger.NOTIFICATION_APP, SimpleTrigger.MUSIC) || SimpleTrigger.MUSIC in current.requiredStates) && !notificationAccess) SoftCard {
                    Hint(stringResource(R.string.simple_rules_notification_access))
                    TextButton(onClick = { runCatching { context.startActivity(NotificationAccess.settingsIntent(context)) } }) { Text(stringResource(R.string.simple_rules_notification_access_open)) }
                }
            }

            Step(2, stringResource(R.string.simple_rules_step_show)) {
                GroupLabel(stringResource(R.string.simple_rules_group_info))
                TileGrid((SimpleShow.INFO + SimpleShow.OFF).map { id -> Triple(id, SimpleRuleWording.tile(resources, id), toyThumbs[id]) }, size, selected = { id -> current.show == id }) { id -> update(current.copy(show = id)) }
                GroupLabel(stringResource(R.string.simple_rules_group_games))
                TileGrid(SimpleShow.GAMES.map { id -> Triple(id, SimpleRuleWording.tile(resources, id), toyThumbs[id]) }, size, selected = { id -> current.show == id }) { id -> update(current.copy(show = id)) }
                SimpleRuleWording.action(resources, current.show)?.let { act ->
                    SoftCard { OptionSwitch(stringResource(R.string.simple_rules_with_action, act), stringResource(R.string.simple_rules_with_action_detail), current.withAction) { update(current.copy(withAction = it)) } }
                }
                GroupLabel(stringResource(R.string.simple_rules_group_designs))
                TileGrid(designs.map { Triple(it.id, it.name.ifBlank { stringResource(R.string.pref_custom_unnamed) }, it.frame) }, size,
                    selected = { id -> current.show == SimpleShow.DESIGN && current.designId == id },
                    trailing = { modifier -> NewDesignTile(modifier) { context.startActivity(MainActivity.newDesignIntent(context)) } },
                ) { id -> update(current.copy(show = SimpleShow.DESIGN, designId = id, designName = designs.find { it.id == id }?.name.orEmpty())) }
            }

            Step(3, stringResource(R.string.simple_rules_step_for)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SimpleRuleWording.hold(resources, current.trigger)?.let { hold -> Choice(hold.replaceFirstChar(Char::uppercase), current.durationMs <= 0) { update(current.copy(durationMs = 0)) } }
                    if (current.trigger != SimpleTrigger.ALWAYS) SimpleRule.DURATIONS.forEach { ms -> Choice(SimpleRuleWording.duration(resources, ms), current.durationMs == ms) { update(current.copy(durationMs = ms)) } }
                }
            }

            Step(4, stringResource(R.string.v7_rules_step_intro)) {
                val target = if (current.show == SimpleShow.DESIGN) designs.find { it.id == current.designId }?.frame else toyThumbs[current.show]
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    IntroPreview(target, size, current.intro)
                    FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        RuleIntro.Style.entries.forEach { style -> Choice(stringResource(introLabel(style)), current.intro == style) { update(current.copy(intro = style)) } }
                    }
                }
                Hint(stringResource(R.string.v7_intro_hint))
            }

            Column {
                TextButton(onClick = { more = !more }) { Text(stringResource(R.string.simple_rules_more)); Icon(if (more) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null) }
                if (more) SoftCard {
                    OptionSwitch(stringResource(R.string.simple_rules_night), if (current.notAtNight) SimpleRuleWording.quietRange(resources, current) else stringResource(R.string.simple_rules_night_pick), current.notAtNight) { update(current.copy(notAtNight = it)) }
                    if (current.notAtNight) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.simple_rules_night_from), style = MaterialTheme.typography.bodyMedium)
                        AssistChip(onClick = { pickTime(current.nightFrom) { update(current.copy(nightFrom = it)) } }, label = { Text(SimpleRuleWording.clock(current.nightFrom)) })
                        Text(stringResource(R.string.simple_rules_night_to), style = MaterialTheme.typography.bodyMedium)
                        AssistChip(onClick = { pickTime(current.nightTo) { update(current.copy(nightTo = it)) } }, label = { Text(SimpleRuleWording.clock(current.nightTo)) })
                    }
                    if (current.notAtNight) {
                        val from = current.nightFrom; val to = current.nightTo
                        val daily = current.hour * 60 + current.minute
                        val inside = if (from <= to) daily in from until to else daily >= from || daily < to
                        when {
                            from == to -> Hint(stringResource(R.string.v7_rules_night_empty))
                            current.trigger == SimpleTrigger.DAILY && inside -> Hint(stringResource(R.string.v7_rules_night_blocks_daily))
                        }
                    }
                }
            }

            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (!isNew) TextButton(onClick = { confirmDelete = true }, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text(stringResource(R.string.simple_rules_delete)) }
                Spacer(Modifier.weight(1f))
                Button(onClick = { scope.launch {
                    val toSave = current.normalized()
                    when (val result = withContext(Dispatchers.IO) { repository.save(toSave, SimpleRuleWording.sentence(resources, toSave)) }) {
                        SimpleRuleRepository.Result.Saved -> onClose()
                        is SimpleRuleRepository.Result.Failed -> message = failureText(resources, result)
                    }
                } }, enabled = current.isComplete, colors = filledButtonColors()) { Text(stringResource(R.string.simple_rules_save)) }
            }
        }

        if (appPicker) AppPickerDialog(onDismiss = { appPicker = false }, onPick = { pkg, label -> appPicker = false; update(current.copy(appPackage = pkg, appLabel = label)) })
        if (confirmDelete) AlertDialog(
            containerColor = dialogSurface(), onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.simple_rules_delete_title)) },
            text = { Text(SimpleRuleWording.sentence(resources, current)) },
            confirmButton = { TextButton(onClick = { confirmDelete = false; scope.launch { withContext(Dispatchers.IO) { repository.delete(current.id) }; onClose() } }) { Text(stringResource(R.string.simple_rules_delete)) } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.simple_rules_cancel)) } },
        )
    }
    message?.let { text ->
        AlertDialog(containerColor = dialogSurface(), onDismissRequest = { message = null }, text = { Text(text) },
            confirmButton = { TextButton(onClick = { message = null }) { Text(stringResource(R.string.simple_rules_ok)) } })
    }
}

internal fun introLabel(style: RuleIntro.Style): Int = when (style) {
    RuleIntro.Style.NONE -> R.string.v7_intro_none
    RuleIntro.Style.RING -> R.string.v7_intro_ring
    RuleIntro.Style.FADE -> R.string.v7_intro_fade
    RuleIntro.Style.WIPE -> R.string.v7_intro_wipe
    RuleIntro.Style.SPARKLE -> R.string.v7_intro_sparkle
}

/** The chosen intro playing on loop over the rule's toy, as it will on the Matrix. */
@Composable
private fun IntroPreview(target: IntArray?, size: Int, style: RuleIntro.Style) {
    var progress by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(style, target) {
        while (true) {
            val start = withFrameMillis { it }
            var elapsed = 0L
            while (elapsed < RuleIntro.DURATION_MS) {
                elapsed = withFrameMillis { it } - start
                progress = elapsed.toFloat() / RuleIntro.DURATION_MS
            }
            progress = 1f
            kotlinx.coroutines.delay(1200)
        }
    }
    val base = target ?: IntArray(size * size)
    MatrixThumb(RuleIntro.frame(base, size, progress, style), size, side = 72.dp)
}

@Composable
private fun Step(number: Int, title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(number.toString(), style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold), color = MaterialTheme.colorScheme.primary)
            Text(title, style = MaterialTheme.typography.titleMedium)
        }
        content()
    }
}

@Composable
private fun GroupLabel(text: String) = Text(text.uppercase(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun Hint(text: String) = Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun SoftCard(content: @Composable ColumnScope.() -> Unit) {
    Card(Modifier.fillMaxWidth(), shape = glyphCorner(16.dp, 22.dp), elevation = CardDefaults.cardElevation(0.dp)) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp), content = content)
    }
}

@Composable
private fun DetailRow(label: String, content: @Composable () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant); content()
    }
}

@Composable
private fun Choice(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(selected = selected, onClick = onClick, label = { Text(label) },
        leadingIcon = if (selected) { { Icon(Icons.Outlined.Check, null, Modifier.size(16.dp)) } } else null)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TileGrid(
    items: List<Triple<String, String, IntArray?>>,
    size: Int,
    selected: (String) -> Boolean,
    trailing: (@Composable (Modifier) -> Unit)? = null,
    onPick: (String) -> Unit,
) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), maxItemsInEachRow = 3) {
        items.forEach { (id, label, frame) -> Tile(label, frame, size, selected(id), Modifier.weight(1f)) { onPick(id) } }
        trailing?.invoke(Modifier.weight(1f))
        val count = items.size + if (trailing != null) 1 else 0
        repeat((3 - count % 3) % 3) { Spacer(Modifier.weight(1f)) }
    }
}

@Composable
private fun Tile(label: String, frame: IntArray?, size: Int, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val ink = MaterialTheme.colorScheme.onSurface
    Surface(
        modifier = modifier.clip(glyphCorner(14.dp, 20.dp)).selectable(selected, role = Role.RadioButton, onClick = onClick),
        shape = glyphCorner(14.dp, 20.dp),
        color = if (selected) ink else MaterialTheme.colorScheme.surface,
        contentColor = if (selected) MaterialTheme.colorScheme.surface else ink,
        border = BorderStroke(1.dp, ink.copy(alpha = if (selected) 1f else .15f)),
    ) {
        Column(Modifier.padding(vertical = 10.dp, horizontal = 4.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            MatrixThumb(frame, size, side = 40.dp)
            Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun NewDesignTile(modifier: Modifier, onClick: () -> Unit) {
    val ink = MaterialTheme.colorScheme.onSurface
    Surface(modifier.clip(glyphCorner(14.dp, 20.dp)).clickable(onClick = onClick), shape = glyphCorner(14.dp, 20.dp), color = MaterialTheme.colorScheme.surface, border = BorderStroke(1.dp, ink.copy(alpha = .15f))) {
        Column(Modifier.padding(vertical = 10.dp, horizontal = 4.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) { Icon(Icons.Outlined.Add, null) }
            Text(stringResource(R.string.simple_rules_new_design), style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun OptionSwitch(title: String, detail: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().toggleable(checked, role = Role.Switch, onValueChange = onChange).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        GlyphSwitch(checked, null)
    }
}

private data class LaunchableApp(val packageName: String, val label: String, val icon: ImageBitmap?)

@Composable
private fun AppPickerDialog(onDismiss: () -> Unit, onPick: (String, String) -> Unit) {
    val context = LocalContext.current
    var apps by remember { mutableStateOf<List<LaunchableApp>?>(null) }
    var search by remember { mutableStateOf("") }
    LaunchedEffect(Unit) { apps = withContext(Dispatchers.IO) { launchableApps(context) } }
    AlertDialog(
        containerColor = dialogSurface(), onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.simple_rules_app_choose)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(search, { search = it }, placeholder = { Text(stringResource(R.string.simple_rules_app_search)) },
                    leadingIcon = { Icon(Icons.Outlined.Search, null) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                val list = apps
                if (list == null) Box(Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                else LazyColumn(Modifier.fillMaxWidth().heightIn(max = 380.dp)) {
                    items(list.filter { it.label.contains(search, true) || it.packageName.contains(search, true) }, key = { it.packageName }) { app ->
                        Row(Modifier.fillMaxWidth().clickable { onPick(app.packageName, app.label) }.padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            val icon = app.icon
                            if (icon != null) Image(icon, null, Modifier.size(32.dp)) else Icon(Icons.Outlined.Apps, null, Modifier.size(32.dp))
                            Text(app.label, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.simple_rules_cancel)) } },
    )
}

/** Only apps with a launcher entry; the manifest declares exactly this query, not all packages. */
private fun launchableApps(context: Context): List<LaunchableApp> {
    val pm = context.packageManager
    val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    return pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0))
        .map { it.activityInfo.applicationInfo }
        .filter { it.packageName != context.packageName }
        .distinctBy { it.packageName }
        .map { info ->
            val icon = runCatching { pm.getApplicationIcon(info).toBitmap(96, 96).asImageBitmap() }.getOrNull()
            LaunchableApp(info.packageName, pm.getApplicationLabel(info).toString(), icon)
        }
        .sortedBy { it.label.lowercase() }
}

/** The repository's failure, in the app's language (the technical detail only when there is one). */
internal fun failureText(resources: android.content.res.Resources, failure: SimpleRuleRepository.Result.Failed): String {
    val text = resources.getString(when (failure.reason) {
        SimpleRuleRepository.Reason.INCOMPLETE -> R.string.v7_err_incomplete
        SimpleRuleRepository.Reason.DESIGN_MISSING -> R.string.v7_err_design_missing
        SimpleRuleRepository.Reason.NOT_FOUND -> R.string.v7_err_not_found
        SimpleRuleRepository.Reason.BUILD_FAILED -> R.string.v7_err_build_failed
        SimpleRuleRepository.Reason.CONFLICT -> R.string.v7_err_conflict
        SimpleRuleRepository.Reason.TOO_MANY -> R.string.v7_err_too_many
        SimpleRuleRepository.Reason.SWITCH_FAILED -> R.string.v7_err_switch_failed
    })
    return if (failure.detail.isBlank()) text else "$text\n\n${failure.detail}"
}

/** Keeps the rule being edited across a rotation (as JSON; "" for none). */
private val RULE_SAVER = androidx.compose.runtime.saveable.Saver<SimpleRule?, String>(
    save = { rule -> rule?.let { kotlinx.serialization.json.Json.encodeToString(SimpleRule.serializer(), it) } ?: "" },
    restore = { json -> if (json.isEmpty()) null else runCatching { kotlinx.serialization.json.Json.decodeFromString(SimpleRule.serializer(), json) }.getOrNull() },
)
