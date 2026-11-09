package space.linuxct.glyphworks.ui.pipeline.simple

import android.app.TimePickerDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Resources
import android.os.Bundle
import android.text.format.DateFormat
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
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
import space.linuxct.glyphworks.pipeline.runtime.PipelinePrefs
import space.linuxct.glyphworks.pipeline.simple.SimpleDisplay
import space.linuxct.glyphworks.pipeline.simple.SimpleRule
import space.linuxct.glyphworks.pipeline.simple.SimpleRuleRepository
import space.linuxct.glyphworks.pipeline.simple.SimpleTrigger
import space.linuxct.glyphworks.ui.filledButtonColors
import space.linuxct.glyphworks.ui.pipeline.PipelineCard
import space.linuxct.glyphworks.ui.pipeline.PipelineEditorActivity
import space.linuxct.glyphworks.ui.pipeline.PipelineEyebrow
import space.linuxct.glyphworks.ui.pipeline.PipelineIconWell
import space.linuxct.glyphworks.ui.rememberPref
import space.linuxct.glyphworks.ui.requestPeakRefreshRateWhileVisible
import space.linuxct.glyphworks.ui.theme.GlyphSwitch
import space.linuxct.glyphworks.ui.theme.GlyphWorksTheme
import space.linuxct.glyphworks.ui.theme.dialogSurface
import space.linuxct.glyphworks.ui.theme.glyphCorner

/** "When → Show → For" rules that compile to ordinary pipeline projects. */
class SimpleRulesActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Core.init(this)
        requestPeakRefreshRateWhileVisible()
        enableEdgeToEdge()
        setContent { GlyphWorksTheme { SimpleRulesScreen(onClose = ::finish) } }
    }

    companion object {
        fun intent(context: Context): Intent = Intent(context, SimpleRulesActivity::class.java)
    }
}

private data class Draft(val rule: SimpleRule, val isNew: Boolean)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SimpleRulesScreen(onClose: () -> Unit) {
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val repository = remember { SimpleRuleRepository(Core.prefs, Core.pipelineStore, Core.pipeline) }
    val advanced by rememberPref(PipelinePrefs.ADVANCED_ENABLED) { it.getBoolean(PipelinePrefs.ADVANCED_ENABLED, false) }
    var rules by remember { mutableStateOf<List<SimpleRule>>(emptyList()) }
    var draft by remember { mutableStateOf<Draft?>(null) }
    var message by remember { mutableStateOf<String?>(null) }

    suspend fun refresh() { rules = withContext(Dispatchers.IO) { repository.list() } }
    fun report(result: SimpleRuleRepository.Result) { if (result is SimpleRuleRepository.Result.Failed) message = result.message }
    LaunchedEffect(Unit) { refresh() }
    BackHandler(enabled = draft != null) { draft = null }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(if (draft == null) R.string.simple_rules_title else if (draft!!.isNew) R.string.simple_rules_new else R.string.simple_rules_edit)) },
                navigationIcon = {
                    IconButton(onClick = { if (draft != null) draft = null else onClose() }) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.simple_rules_back))
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { padding ->
        val current = draft
        if (current == null) RuleList(
            rules = rules,
            advanced = advanced,
            modifier = Modifier.padding(padding),
            onEnableAdvanced = { scope.launch {
                Core.pipeline.setAdvancedFeaturesEnabled(true)
                withContext(Dispatchers.IO) { repository.syncAll() }
            } },
            onOpen = { draft = Draft(it, isNew = false) },
            onAdd = { draft = Draft(SimpleRule(id = SimpleRule.newId(), trigger = SimpleTrigger.FACE_DOWN, display = SimpleDisplay.CLOCK), isNew = true) },
            onToggle = { rule, enabled -> scope.launch {
                report(withContext(Dispatchers.IO) { repository.setEnabled(rule.id, enabled) }); refresh()
            } },
        ) else RuleEditor(
            draft = current,
            modifier = Modifier.padding(padding),
            onChange = { draft = current.copy(rule = it) },
            onSave = { scope.launch {
                val rule = current.rule.normalized()
                val result = withContext(Dispatchers.IO) { repository.save(rule, ruleSentence(resources, rule)) }
                report(result); refresh()
                if (result is SimpleRuleRepository.Result.Saved) draft = null
            } },
            onDelete = { scope.launch {
                withContext(Dispatchers.IO) { repository.delete(current.rule.id) }
                refresh(); draft = null
            } },
        )
    }
    message?.let { text ->
        AlertDialog(containerColor = dialogSurface(), onDismissRequest = { message = null }, text = { Text(text) },
            confirmButton = { TextButton(onClick = { message = null }) { Text(stringResource(R.string.simple_rules_ok)) } })
    }
}

@Composable
private fun RuleList(
    rules: List<SimpleRule>,
    advanced: Boolean,
    modifier: Modifier,
    onEnableAdvanced: () -> Unit,
    onOpen: (SimpleRule) -> Unit,
    onAdd: () -> Unit,
    onToggle: (SimpleRule, Boolean) -> Unit,
) {
    val resources = LocalResources.current
    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 48.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { Text(stringResource(R.string.simple_rules_intro), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        if (!advanced) item {
            PipelineCard(Modifier.fillMaxWidth(), padding = 16.dp) {
                Text(stringResource(R.string.simple_rules_advanced_title), style = MaterialTheme.typography.titleSmall)
                Text(stringResource(R.string.simple_rules_advanced_body), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Button(onClick = onEnableAdvanced, colors = filledButtonColors()) { Text(stringResource(R.string.simple_rules_advanced_enable)) }
            }
        }
        if (rules.isEmpty()) item {
            Text(stringResource(R.string.simple_rules_empty), Modifier.padding(vertical = 8.dp), style = MaterialTheme.typography.bodyMedium)
        }
        items(rules, key = { it.id }) { rule ->
            PipelineCard(Modifier.fillMaxWidth().clip(glyphCorner(20.dp, 28.dp)).clickable { onOpen(rule) }, padding = 14.dp) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    PipelineIconWell(displayIcon(rule.display), size = 44.dp)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        PipelineEyebrow(whenLabel(resources, rule))
                        Text(whatLabel(resources, rule), style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis,
                            color = if (rule.enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    val toggle = stringResource(R.string.simple_rules_toggle)
                    GlyphSwitch(rule.enabled, { onToggle(rule, it) }, Modifier.semantics { contentDescription = toggle })
                }
            }
        }
        item {
            OutlinedButton(onClick = onAdd, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                Icon(Icons.Outlined.Add, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.simple_rules_new))
            }
        }
        item { Text(stringResource(R.string.simple_rules_runs_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RuleEditor(
    draft: Draft,
    modifier: Modifier,
    onChange: (SimpleRule) -> Unit,
    onSave: () -> Unit,
    onDelete: () -> Unit,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val rule = draft.rule
    var appPicker by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var more by remember { mutableStateOf(rule.notAtNight || rule.important) }
    var notificationAccess by remember { mutableStateOf(true) }
    LifecycleResumeEffect(Unit) { notificationAccess = NotificationAccess.isGranted(context); onPauseOrDispose {} }

    fun pickTrigger(trigger: SimpleTrigger) {
        val duration = when {
            trigger.isState && !rule.trigger.isState -> 0L
            !trigger.isState && rule.durationMs <= 0 -> SimpleRule.DEFAULT_DURATION_MS
            else -> rule.durationMs
        }
        onChange(rule.copy(trigger = trigger, durationMs = duration))
        if (trigger == SimpleTrigger.NOTIFICATION_APP && rule.appPackage.isBlank()) appPicker = true
    }

    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 48.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        Surface(color = MaterialTheme.colorScheme.onSurface, contentColor = MaterialTheme.colorScheme.surface, shape = glyphCorner(18.dp, 24.dp), modifier = Modifier.fillMaxWidth()) {
            Text(ruleSentence(resources, rule), Modifier.padding(16.dp), style = MaterialTheme.typography.titleMedium)
        }

        Step(1, stringResource(R.string.simple_rules_step_when)) {
            triggerGroups.forEach { (group, triggers) ->
                PipelineEyebrow(stringResource(group))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    triggers.forEach { trigger -> Choice(stringResource(triggerChip(trigger)), rule.trigger == trigger) { pickTrigger(trigger) } }
                }
            }
            if (rule.trigger == SimpleTrigger.NOTIFICATION_APP) DetailRow(stringResource(R.string.simple_rules_app_label)) {
                AssistChip(onClick = { appPicker = true }, label = { Text(rule.appLabel.ifBlank { stringResource(R.string.simple_rules_app_choose) }) }, leadingIcon = { Icon(Icons.Outlined.Apps, null, Modifier.size(18.dp)) })
            }
            if (rule.trigger == SimpleTrigger.DAILY) DetailRow(stringResource(R.string.simple_rules_time_label)) {
                AssistChip(onClick = {
                    TimePickerDialog(context, { _, hour, minute -> onChange(rule.copy(hour = hour, minute = minute)) }, rule.hour, rule.minute, DateFormat.is24HourFormat(context)).show()
                }, label = { Text(clockText(rule.hour, rule.minute)) }, leadingIcon = { Icon(Icons.Outlined.Schedule, null, Modifier.size(18.dp)) })
            }
            if (rule.trigger in setOf(SimpleTrigger.NOTIFICATION_ANY, SimpleTrigger.NOTIFICATION_APP) && !notificationAccess) {
                PipelineCard(Modifier.fillMaxWidth(), padding = 12.dp) {
                    Text(stringResource(R.string.simple_rules_notification_access), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { runCatching { context.startActivity(NotificationAccess.settingsIntent(context)) } }) { Text(stringResource(R.string.simple_rules_notification_access_open)) }
                }
            }
        }

        Step(2, stringResource(R.string.simple_rules_step_show)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), maxItemsInEachRow = 3) {
                SimpleDisplay.entries.forEach { display -> DisplayTile(display, rule.display == display, Modifier.weight(1f)) { onChange(rule.copy(display = display)) } }
            }
            if (rule.display == SimpleDisplay.CUSTOM) Text(stringResource(R.string.simple_rules_custom_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        Step(3, stringResource(R.string.simple_rules_step_for)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                holdText(resources, rule.trigger)?.let { hold -> Choice(hold.replaceFirstChar(Char::uppercase), rule.durationMs <= 0) { onChange(rule.copy(durationMs = 0)) } }
                SimpleRule.DURATIONS.forEach { ms -> Choice(durationText(resources, ms), rule.durationMs == ms) { onChange(rule.copy(durationMs = ms)) } }
            }
        }

        Column {
            TextButton(onClick = { more = !more }) {
                Text(stringResource(R.string.simple_rules_more)); Icon(if (more) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null)
            }
            AnimatedVisibility(more) {
                Column {
                    OptionSwitch(stringResource(R.string.simple_rules_night), stringResource(R.string.simple_rules_night_detail), rule.notAtNight) { onChange(rule.copy(notAtNight = it)) }
                    OptionSwitch(stringResource(R.string.simple_rules_important), stringResource(R.string.simple_rules_important_detail), rule.important) { onChange(rule.copy(important = it)) }
                }
            }
        }

        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (!draft.isNew) {
                TextButton(onClick = { confirmDelete = true }, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text(stringResource(R.string.simple_rules_delete)) }
                TextButton(onClick = { context.startActivity(PipelineEditorActivity.intent(context, rule.projectId)) }) { Text(stringResource(R.string.simple_rules_view_blocks)) }
            }
            Spacer(Modifier.weight(1f))
            Button(onClick = onSave, enabled = rule.isComplete, colors = filledButtonColors()) { Text(stringResource(R.string.simple_rules_save)) }
        }
    }

    if (appPicker) AppPickerDialog(
        onDismiss = { appPicker = false },
        onPick = { pkg, label -> appPicker = false; onChange(rule.copy(appPackage = pkg, appLabel = label)) },
    )
    if (confirmDelete) AlertDialog(
        containerColor = dialogSurface(), onDismissRequest = { confirmDelete = false },
        title = { Text(stringResource(R.string.simple_rules_delete_title)) },
        text = { Text(ruleSentence(resources, rule)) },
        confirmButton = { TextButton(onClick = { confirmDelete = false; onDelete() }) { Text(stringResource(R.string.simple_rules_delete)) } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.simple_rules_cancel)) } },
    )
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
private fun DetailRow(label: String, content: @Composable () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant); content()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Choice(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(selected = selected, onClick = onClick, label = { Text(label) },
        leadingIcon = if (selected) { { Icon(Icons.Outlined.Check, null, Modifier.size(16.dp)) } } else null)
}

@Composable
private fun DisplayTile(display: SimpleDisplay, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val ink = MaterialTheme.colorScheme.onSurface
    Surface(
        modifier = modifier.clip(glyphCorner(14.dp, 20.dp)).selectable(selected, role = Role.RadioButton, onClick = onClick),
        shape = glyphCorner(14.dp, 20.dp),
        color = if (selected) ink else MaterialTheme.colorScheme.surface,
        contentColor = if (selected) MaterialTheme.colorScheme.surface else ink,
        border = BorderStroke(1.dp, ink.copy(alpha = if (selected) 1f else .15f)),
    ) {
        Column(Modifier.padding(vertical = 12.dp, horizontal = 6.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(displayIcon(display), null)
            Text(stringResource(displayLabel(display)), style = MaterialTheme.typography.labelMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun OptionSwitch(title: String, detail: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().toggleable(checked, role = Role.Switch, onValueChange = onChange).padding(vertical = 8.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        GlyphSwitch(checked, null)
    }
}

private data class LaunchableApp(val packageName: String, val label: String, val icon: androidx.compose.ui.graphics.ImageBitmap?)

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
                            if (app.icon != null) Image(app.icon, null, Modifier.size(32.dp)) else Icon(Icons.Outlined.Apps, null, Modifier.size(32.dp))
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

// ---- Wording ----

private val triggerGroups = listOf(
    R.string.simple_rules_group_phone to listOf(SimpleTrigger.FACE_DOWN, SimpleTrigger.SHAKE),
    R.string.simple_rules_group_notifications to listOf(SimpleTrigger.NOTIFICATION_ANY, SimpleTrigger.NOTIFICATION_APP),
    R.string.simple_rules_group_time to listOf(SimpleTrigger.DAILY),
    R.string.simple_rules_group_power to listOf(SimpleTrigger.CHARGING, SimpleTrigger.MUSIC),
)

private fun triggerChip(trigger: SimpleTrigger) = when (trigger) {
    SimpleTrigger.FACE_DOWN -> R.string.simple_rules_trigger_face_down
    SimpleTrigger.SHAKE -> R.string.simple_rules_trigger_shake
    SimpleTrigger.NOTIFICATION_ANY -> R.string.simple_rules_trigger_notification_any
    SimpleTrigger.NOTIFICATION_APP -> R.string.simple_rules_trigger_notification_app
    SimpleTrigger.DAILY -> R.string.simple_rules_trigger_daily
    SimpleTrigger.CHARGING -> R.string.simple_rules_trigger_charging
    SimpleTrigger.MUSIC -> R.string.simple_rules_trigger_music
}

private fun displayLabel(display: SimpleDisplay) = when (display) {
    SimpleDisplay.CLOCK -> R.string.simple_rules_display_clock
    SimpleDisplay.WEATHER -> R.string.simple_rules_display_weather
    SimpleDisplay.BATTERY -> R.string.simple_rules_display_battery
    SimpleDisplay.NOTIFICATIONS -> R.string.simple_rules_display_notifications
    SimpleDisplay.CUSTOM -> R.string.simple_rules_display_custom
    SimpleDisplay.OFF -> R.string.simple_rules_display_off
}

private fun displayIcon(display: SimpleDisplay): ImageVector = when (display) {
    SimpleDisplay.CLOCK -> Icons.Outlined.Schedule
    SimpleDisplay.WEATHER -> Icons.Outlined.WbSunny
    SimpleDisplay.BATTERY -> Icons.Outlined.BatteryFull
    SimpleDisplay.NOTIFICATIONS -> Icons.Outlined.Notifications
    SimpleDisplay.CUSTOM -> Icons.Outlined.Brush
    SimpleDisplay.OFF -> Icons.Outlined.PowerSettingsNew
}

private fun clockText(hour: Int, minute: Int) = "%02d:%02d".format(hour, minute)

private fun durationText(res: Resources, ms: Long): String =
    if (ms >= 60_000) res.getString(R.string.simple_rules_minutes, (ms / 60_000).toInt()) else res.getString(R.string.simple_rules_seconds, (ms / 1000).toInt())

private fun holdText(res: Resources, trigger: SimpleTrigger): String? = when (trigger) {
    SimpleTrigger.FACE_DOWN -> res.getString(R.string.simple_rules_hold_face_down)
    SimpleTrigger.CHARGING -> res.getString(R.string.simple_rules_hold_charging)
    SimpleTrigger.MUSIC -> res.getString(R.string.simple_rules_hold_music)
    else -> null
}

private fun triggerPhrase(res: Resources, rule: SimpleRule): String = when (rule.trigger) {
    SimpleTrigger.FACE_DOWN -> res.getString(R.string.simple_rules_phrase_face_down)
    SimpleTrigger.SHAKE -> res.getString(R.string.simple_rules_phrase_shake)
    SimpleTrigger.NOTIFICATION_ANY -> res.getString(R.string.simple_rules_phrase_notification_any)
    SimpleTrigger.NOTIFICATION_APP -> if (rule.appLabel.isBlank()) res.getString(R.string.simple_rules_phrase_notification_app_unset) else res.getString(R.string.simple_rules_phrase_notification_app, rule.appLabel)
    SimpleTrigger.DAILY -> res.getString(R.string.simple_rules_phrase_daily, clockText(rule.hour, rule.minute))
    SimpleTrigger.CHARGING -> res.getString(R.string.simple_rules_phrase_charging)
    SimpleTrigger.MUSIC -> res.getString(R.string.simple_rules_phrase_music)
}

private fun actionPhrase(res: Resources, display: SimpleDisplay): String = res.getString(when (display) {
    SimpleDisplay.CLOCK -> R.string.simple_rules_action_clock
    SimpleDisplay.WEATHER -> R.string.simple_rules_action_weather
    SimpleDisplay.BATTERY -> R.string.simple_rules_action_battery
    SimpleDisplay.NOTIFICATIONS -> R.string.simple_rules_action_notifications
    SimpleDisplay.CUSTOM -> R.string.simple_rules_action_custom
    SimpleDisplay.OFF -> R.string.simple_rules_action_off
})

private fun forPhrase(res: Resources, rule: SimpleRule): String =
    if (rule.holdsWhileActive) holdText(res, rule.trigger).orEmpty() else res.getString(R.string.simple_rules_for_duration, durationText(res, rule.normalized().durationMs))

/** The sentence shown on top of the editor; also used as the generated project's name. */
internal fun ruleSentence(res: Resources, rule: SimpleRule): String = res.getString(
    if (rule.notAtNight) R.string.simple_rules_sentence_night else R.string.simple_rules_sentence,
    triggerPhrase(res, rule), actionPhrase(res, rule.display), forPhrase(res, rule),
)

private fun whenLabel(res: Resources, rule: SimpleRule): String {
    val base = res.getString(triggerChip(rule.trigger)).removeSuffix("…")
    return when (rule.trigger) {
        SimpleTrigger.NOTIFICATION_APP -> rule.appLabel.ifBlank { base }
        SimpleTrigger.DAILY -> "$base ${clockText(rule.hour, rule.minute)}"
        else -> base
    }
}

private fun whatLabel(res: Resources, rule: SimpleRule): String {
    val duration = if (rule.holdsWhileActive) holdText(res, rule.trigger).orEmpty() else durationText(res, rule.normalized().durationMs)
    val night = if (rule.notAtNight) " · " + res.getString(R.string.simple_rules_night).lowercase() else ""
    return "${res.getString(displayLabel(rule.display))} · $duration$night"
}
