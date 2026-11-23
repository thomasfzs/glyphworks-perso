package space.linuxct.glyphworks.ui.pipeline.simple

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import space.linuxct.glyphworks.Core
import space.linuxct.glyphworks.R
import space.linuxct.glyphworks.core.design.DesignCodec
import space.linuxct.glyphworks.core.design.DesignFrames
import space.linuxct.glyphworks.core.preview.ToyPreview
import space.linuxct.glyphworks.pipeline.simple.SimpleRule
import space.linuxct.glyphworks.pipeline.simple.SimpleRuleRepository
import space.linuxct.glyphworks.pipeline.simple.SimpleShow
import space.linuxct.glyphworks.ui.design.MATRIX_DISC_COLOR
import space.linuxct.glyphworks.ui.design.drawMatrix
import space.linuxct.glyphworks.ui.theme.GlyphSwitch
import space.linuxct.glyphworks.ui.theme.glyphCorner

/** One repository for the whole process: its @Synchronized methods only protect a shared instance. */
internal fun simpleRuleRepository(): SimpleRuleRepository = sharedRepository

private val sharedRepository: SimpleRuleRepository by lazy {
    SimpleRuleRepository(Core.prefs, Core.pipelineStore, Core.pipeline) { id ->
        Core.designStore.load(id)?.let { runCatching { Json.parseToJsonElement(DesignCodec.encode(it)) as JsonObject }.getOrNull() }
    }
}

/** A small round Glyph Matrix showing one frame. */
@Composable
internal fun MatrixThumb(frame: IntArray?, size: Int, modifier: Modifier = Modifier, side: Dp = 44.dp) {
    Canvas(modifier.size(side)) {
        val radius = minOf(this.size.width, this.size.height) / 2f
        drawCircle(MATRIX_DISC_COLOR, radius = radius, center = center)
        if (frame != null) drawMatrix(center, radius, size, frame)
    }
}

/** First frame of what a rule shows, for list icons and editor tiles. */
internal object RuleThumbnails {
    fun toy(id: String, size: Int): IntArray? = runCatching {
        if (id == SimpleShow.OFF) IntArray(size * size) else ToyPreview.thumbnail(id, size, Core.prefs, Core.ports.design.selected())
    }.getOrNull()

    fun design(id: String, size: Int): IntArray? = Core.designStore.load(id)?.let { design ->
        val frame = design.variantForSize(size)?.frames?.firstOrNull() ?: return null
        DesignFrames.decode(frame.cells, design.levels, size)
    }

    fun forRule(rule: SimpleRule, size: Int): IntArray? = if (rule.show == SimpleShow.DESIGN) design(rule.designId, size) else toy(rule.show, size)
}

/** The Rules tab: every rule with its switch, and a button to add one. */
@Composable
internal fun SimpleRulesTab(contentPadding: PaddingValues, listState: LazyListState = rememberLazyListState(), modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val repository = remember { simpleRuleRepository() }
    var rules by remember { mutableStateOf<List<SimpleRule>>(emptyList()) }
    var thumbs by remember { mutableStateOf<Map<String, IntArray?>>(emptyMap()) }
    val size = Core.glyphLink.size
    suspend fun refresh() {
        val loaded = withContext(Dispatchers.IO) { repository.list() }
        rules = loaded
        thumbs = withContext(Dispatchers.IO) { loaded.associate { it.id to RuleThumbnails.forRule(it, size) } }
    }
    LifecycleResumeEffect(Unit) { scope.launch { refresh() }; onPauseOrDispose {} }
    val askPermission = space.linuxct.glyphworks.ui.rememberRulePermissionPrompt()
    val haptics = LocalHapticFeedback.current
    val spacingPx = with(androidx.compose.ui.platform.LocalDensity.current) { 8.dp.toPx() }
    // Long-press drag: the list is reordered locally while the finger moves, and saved on release.
    var dragging by remember { mutableStateOf<String?>(null) }
    var dragOffset by remember { mutableFloatStateOf(0f) }
    var dragFrom by remember { mutableIntStateOf(-1) }
    fun dragBy(delta: Float) {
        val id = dragging ?: return
        dragOffset += delta
        val items = listState.layoutInfo.visibleItemsInfo
        val me = items.firstOrNull { it.key == id } ?: return
        val centre = me.offset + me.size / 2f + dragOffset
        val index = rules.indexOfFirst { it.id == id }
        val next = rules.getOrNull(index + 1)?.let { n -> items.firstOrNull { it.key == n.id } }
        val previous = rules.getOrNull(index - 1)?.let { p -> items.firstOrNull { it.key == p.id } }
        when {
            next != null && centre > next.offset + next.size / 2f -> {
                rules = rules.toMutableList().apply { add(index + 1, removeAt(index)) }
                dragOffset -= next.size + spacingPx
                haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
            }
            previous != null && centre < previous.offset + previous.size / 2f -> {
                rules = rules.toMutableList().apply { add(index - 1, removeAt(index)) }
                dragOffset += previous.size + spacingPx
                haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
            }
        }
    }
    fun endDrag() {
        val id = dragging ?: return
        val to = rules.indexOfFirst { it.id == id }
        val from = dragFrom
        dragging = null; dragOffset = 0f; dragFrom = -1
        if (from >= 0 && to != from) scope.launch { withContext(Dispatchers.IO) { repository.move(id, to - from) }; refresh() }
    }
    LazyColumn(modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = contentPadding.calculateTopPadding(), bottom = contentPadding.calculateBottomPadding() + 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (rules.isEmpty()) item { Text(stringResource(R.string.simple_rules_empty), Modifier.padding(vertical = 8.dp, horizontal = 4.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        if (rules.size > 1) item {
            Text(stringResource(R.string.v7_rules_first_wins_drag), Modifier.fillMaxWidth().padding(start = 4.dp, top = 8.dp, bottom = 4.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        itemsIndexed(rules, key = { _, rule -> rule.id }) { index, rule ->
            val isDragged = dragging == rule.id
            val lift by animateFloatAsState(if (isDragged) 1f else 0f, label = "lift")
            val dragModifier = Modifier
                .then(if (isDragged) Modifier else Modifier.animateItem())
                .zIndex(if (isDragged) 1f else 0f)
                .graphicsLayer {
                    translationY = if (isDragged) dragOffset else 0f
                    val scale = 1f + 0.03f * lift
                    scaleX = scale; scaleY = scale
                    shadowElevation = 12.dp.toPx() * lift
                    shape = RoundedCornerShape(22.dp); clip = true
                }
                .pointerInput(rule.id) {
                    detectDragGesturesAfterLongPress(
                        onDragStart = {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            dragging = rule.id; dragOffset = 0f; dragFrom = rules.indexOfFirst { it.id == rule.id }
                        },
                        onDrag = { change, amount -> change.consume(); dragBy(amount.y) },
                        onDragEnd = { endDrag() },
                        onDragCancel = { endDrag() },
                    )
                }
            RuleRow(rule, index + 1, thumbs[rule.id], size, dragModifier,
                onOpen = { context.startActivity(SimpleRulesActivity.editIntent(context, rule.id)) },
                onToggle = { enabled -> scope.launch {
                    val result = withContext(Dispatchers.IO) { repository.setEnabled(rule.id, enabled) }
                    if (result is SimpleRuleRepository.Result.Failed) android.widget.Toast.makeText(context, failureText(context.resources, result), android.widget.Toast.LENGTH_LONG).show()
                    else if (enabled) askPermission(rule)
                    refresh()
                } })
        }
        item {
            OutlinedButton(onClick = { context.startActivity(SimpleRulesActivity.newIntent(context)) }, modifier = Modifier.fillMaxWidth().padding(top = 4.dp).heightIn(min = 52.dp)) {
                Icon(Icons.Outlined.Add, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.simple_rules_new))
            }
        }
    }
}

@Composable
private fun RuleRow(rule: SimpleRule, position: Int, thumb: IntArray?, size: Int, modifier: Modifier, onOpen: () -> Unit, onToggle: (Boolean) -> Unit) {
    val resources = LocalResources.current
    val shape = RoundedCornerShape(22.dp)
    Card(modifier.fillMaxWidth().clip(shape).clickable(onClick = onOpen), shape = shape,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer), elevation = CardDefaults.cardElevation(0.dp)) {
        Row(Modifier.padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(position.toString(), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            MatrixThumb(thumb, size, Modifier.graphicsLayer { alpha = if (rule.enabled) 1f else 0.45f })
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(SimpleRuleWording.whenLabel(resources, rule).uppercase(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(SimpleRuleWording.whatLabel(resources, rule), style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    color = if (rule.enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
            }
            val label = stringResource(R.string.simple_rules_toggle)
            GlyphSwitch(rule.enabled, onToggle, Modifier.semantics { contentDescription = label })
        }
    }
}

/** Inside a toy's settings: the rules that show this toy, and a shortcut to add one. */
@Composable
internal fun ToyRulesSection(toyId: String) {
    if (toyId !in SimpleShow.TOYS) return
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val repository = remember { simpleRuleRepository() }
    var rules by remember { mutableStateOf<List<SimpleRule>>(emptyList()) }
    suspend fun refresh() { rules = withContext(Dispatchers.IO) { repository.list().filter { it.show == toyId } } }
    LifecycleResumeEffect(toyId) { scope.launch { refresh() }; onPauseOrDispose {} }
    Spacer(Modifier.height(14.dp))
    Text(stringResource(R.string.simple_rules_toy_section), style = MaterialTheme.typography.labelLarge)
    Spacer(Modifier.height(6.dp))
    Card(Modifier.fillMaxWidth(), shape = glyphCorner(16.dp, 22.dp), elevation = CardDefaults.cardElevation(0.dp)) {
        Column {
            if (rules.isEmpty()) Text(stringResource(R.string.simple_rules_toy_none), Modifier.padding(14.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            rules.forEach { rule ->
                Row(Modifier.fillMaxWidth().clickable { context.startActivity(SimpleRulesActivity.editIntent(context, rule.id)) }.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(SimpleRuleWording.whenLabel(resources, rule), style = MaterialTheme.typography.bodyMedium)
                        Text(SimpleRuleWording.whatLabel(resources, rule, includeShow = false), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    GlyphSwitch(rule.enabled, { enabled -> scope.launch { withContext(Dispatchers.IO) { repository.setEnabled(rule.id, enabled) }; refresh() } })
                }
                HorizontalDivider(Modifier.padding(horizontal = 14.dp), color = MaterialTheme.colorScheme.onSurface.copy(alpha = .07f))
            }
            TextButton(onClick = { context.startActivity(SimpleRulesActivity.newIntent(context, toyId)) }, modifier = Modifier.padding(horizontal = 4.dp)) {
                Icon(Icons.Outlined.Add, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.simple_rules_toy_add))
            }
        }
    }
}
