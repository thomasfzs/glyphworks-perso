package space.linuxct.glyphworks.ui.design

import androidx.compose.foundation.Canvas
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.math.min
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import space.linuxct.glyphworks.Core
import space.linuxct.glyphworks.R
import space.linuxct.glyphworks.core.PrefKeys
import space.linuxct.glyphworks.ui.filledButtonColors
import space.linuxct.glyphworks.ui.pipeline.simple.MatrixThumb
import space.linuxct.glyphworks.ui.requestPeakRefreshRateWhileVisible
import space.linuxct.glyphworks.ui.saveRespectingAuthor
import space.linuxct.glyphworks.ui.theme.GlyphSwitch
import space.linuxct.glyphworks.ui.theme.GlyphWorksTheme
import space.linuxct.glyphworks.ui.theme.glyphCorner
import kotlin.math.roundToInt

/** Turns a photo, a GIF or a video into a design: framing, contrast, shades, and small animations for photos. */
class MediaToDesignActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Core.init(this)
        requestPeakRefreshRateWhileVisible()
        enableEdgeToEdge()
        setContent { GlyphWorksTheme { MediaToDesignScreen(onClose = ::finish) } }
    }

    companion object {
        fun intent(context: Context): Intent = Intent(context, MediaToDesignActivity::class.java)
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun MediaToDesignScreen(onClose: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    val size = Core.glyphLink.size
    var source by remember { mutableStateOf<MediaSource?>(null) }
    var sampled by remember { mutableStateOf<MediaSource?>(null) }
    var name by remember { mutableStateOf("") }
    var options by remember { mutableStateOf(ConvertOptions()) }
    var frames by remember { mutableStateOf<List<MediaConverter.Frame>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    var playhead by remember { mutableIntStateOf(0) }
    var builtFor by remember { mutableStateOf<ConvertOptions?>(null) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        if (uri != null) scope.launch {
            busy = true
            val loaded = withContext(Dispatchers.IO) { runCatching { MediaConverter.load(context, uri) }.getOrNull() }
            if (loaded == null) Toast.makeText(context, R.string.media_unreadable, Toast.LENGTH_SHORT).show()
            else {
                // A new file: nothing of the previous one may be saved under its name.
                source = loaded; sampled = null; frames = emptyList(); builtFor = null
                name = displayName(context, uri)
                if (loaded.kind == MediaSource.Kind.VIDEO) options = options.copy(videoStartMs = 0, videoEndMs = minOf(loaded.videoLengthMs, 3_000))
            }
            busy = false
        }
    }
    fun pick() = picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
    LaunchedEffect(Unit) { pick() }

    // Videos are re-sampled only when the trim or the frame rate changes.
    val current = source
    LaunchedEffect(current, options.videoStartMs, options.videoEndMs, options.videoFps) {
        if (current?.kind != MediaSource.Kind.VIDEO) { sampled = current; return@LaunchedEffect }
        delay(250); busy = true
        // Interruptible: moving the trim again cancels this sampling instead of piling up decoders.
        val result = runCatching { kotlinx.coroutines.runInterruptible(Dispatchers.IO) { MediaConverter.sampleVideo(context, current, options) } }
        if (result.exceptionOrNull() is kotlinx.coroutines.CancellationException) throw result.exceptionOrNull()!!
        sampled = result.getOrNull()
        if (sampled == null || sampled?.frames.isNullOrEmpty()) { frames = emptyList(); builtFor = null; Toast.makeText(context, R.string.media_unreadable, Toast.LENGTH_SHORT).show() }
        busy = false
    }
    // The first frame follows every slider movement; the full animation is built once you pause.
    val quick = remember(sampled, options) { sampled?.let { runCatching { MediaConverter.convertFirst(it, options, size) }.getOrNull() } }
    LaunchedEffect(sampled, options) {
        val input = sampled ?: return@LaunchedEffect
        delay(300)
        frames = withContext(Dispatchers.Default) { MediaConverter.convert(input, options, size) }
        builtFor = options; playhead = 0
    }
    LaunchedEffect(frames) {
        while (frames.size > 1) { delay(frames[playhead % frames.size].durationMs.toLong()); playhead = (playhead + 1) % frames.size }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.media_title)) },
                navigationIcon = { IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, null) } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 48.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(stringResource(R.string.media_intro), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(stringResource(R.string.media_tips), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Button(onClick = ::pick, colors = filledButtonColors()) { Icon(Icons.Outlined.PhotoLibrary, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.media_pick)) }
            Card(Modifier.fillMaxWidth(), shape = glyphCorner(20.dp, 28.dp), elevation = CardDefaults.cardElevation(0.dp)) {
                Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val fresh = builtFor == options
                    val shown = if (fresh) frames.getOrNull(playhead % frames.size.coerceAtLeast(1)) else quick
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        val src = sampled
                        if (src != null && src.frames.isNotEmpty()) Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            SourceWithCrop(src, options, Modifier.size(130.dp))
                            Text(stringResource(R.string.media_source_label), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            MatrixThumb(shown?.let { MediaConverter.brightness(it, options.shades) }, size, side = 150.dp)
                            Text(stringResource(R.string.media_result_label), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    val info = when {
                        busy -> stringResource(R.string.media_reading)
                        source == null -> stringResource(R.string.media_none)
                        else -> pluralStringResource(R.plurals.media_frames, frames.size, frames.size) + if (frames.size > 1) " · %.1f s".format(frames.sumOf { it.durationMs } / 1000f) else ""
                    }
                    Text(info, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                }
            }
            val src = source
            if (src != null) {
                Section(stringResource(R.string.media_framing)) {
                    LabeledSlider(stringResource(R.string.media_zoom), options.zoom, 0.5f..4f, "× %.2f".format(options.zoom)) { options = options.copy(zoom = it) }
                    LabeledSlider(stringResource(R.string.media_left_right), options.offsetX, -0.5f..0.5f, signed(options.offsetX)) { options = options.copy(offsetX = it) }
                    LabeledSlider(stringResource(R.string.media_up_down), options.offsetY, -0.5f..0.5f, signed(options.offsetY)) { options = options.copy(offsetY = it) }
                }
                Section(stringResource(R.string.media_image)) {
                    LabeledSlider(stringResource(R.string.media_brightness), options.brightness, -0.5f..0.5f, signed(options.brightness)) { options = options.copy(brightness = it) }
                    LabeledSlider(stringResource(R.string.media_contrast), options.contrast, -0.5f..2f, signed(options.contrast)) { options = options.copy(contrast = it) }
                    Text(stringResource(R.string.media_shades), style = MaterialTheme.typography.bodyMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(2 to R.string.media_shades_bw, 3 to R.string.media_shades_3, 5 to R.string.media_shades_5).forEach { (n, label) -> Choice(stringResource(label), options.shades == n) { options = options.copy(shades = n) } }
                    }
                    Row(Modifier.fillMaxWidth().toggleable(options.edges, role = Role.Switch) { options = options.copy(edges = it) }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) { Text(stringResource(R.string.media_edges)); Text(stringResource(R.string.media_edges_detail), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        GlyphSwitch(options.edges, null)
                    }
                    Row(Modifier.fillMaxWidth().toggleable(options.invert, role = Role.Switch) { options = options.copy(invert = it) }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) { Text(stringResource(R.string.media_invert)); Text(stringResource(R.string.media_invert_detail), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        GlyphSwitch(options.invert, null)
                    }
                }
                if (src.kind == MediaSource.Kind.VIDEO) Section(stringResource(R.string.media_video)) {
                    val length = src.videoLengthMs.coerceAtLeast(200).toFloat()
                    Text(stringResource(R.string.media_trim, options.videoStartMs / 1000f, options.videoEndMs / 1000f), style = MaterialTheme.typography.bodyMedium)
                    RangeSlider(value = options.videoStartMs.toFloat()..options.videoEndMs.toFloat(), onValueChange = { r -> options = options.copy(videoStartMs = r.start.roundToInt().toLong(), videoEndMs = r.endInclusive.roundToInt().toLong()) }, valueRange = 0f..length)
                    Text(stringResource(R.string.media_fps), style = MaterialTheme.typography.bodyMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { listOf(4, 8, 12, 15).forEach { n -> Choice(stringResource(R.string.media_fps_value, n), options.videoFps == n) { options = options.copy(videoFps = n) } } }
                }
                if (src.kind == MediaSource.Kind.PHOTO) Section(stringResource(R.string.media_animation)) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PhotoAnimation.entries.forEach { a -> Choice(stringResource(animationLabel(a)), options.animation == a) { options = options.copy(animation = a) } }
                    }
                    if (options.animation != PhotoAnimation.NONE) {
                        LabeledSlider(stringResource(R.string.media_anim_length), options.animationSeconds, 0.5f..6f, "%.1f s".format(options.animationSeconds)) { options = options.copy(animationSeconds = (it * 2).roundToInt() / 2f) }
                        Text(stringResource(R.string.media_smoothness), style = MaterialTheme.typography.bodyMedium)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { listOf(8, 12, 20).forEach { n -> Choice(stringResource(R.string.media_fps_value, n), options.animationFps == n) { options = options.copy(animationFps = n) } } }
                    }
                }
                OutlinedTextField(name, { name = it.take(64) }, label = { Text(stringResource(R.string.create_name_label)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                if (frames.size >= MediaConverter.MAX_FRAMES) Text(stringResource(R.string.media_too_long), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                Button(onClick = { scope.launch {
                    val store = Core.designStore
                    val author = Core.prefs.getString(PrefKeys.CREATOR_NAME, PrefKeys.CREATOR_NAME_DEF)
                    val design = MediaConverter.toDesign(store.allocateId(), name.ifBlank { context.getString(R.string.media_default_name) }, author, frames, options.shades, size)
                    val saved = withContext(Dispatchers.IO) { saveRespectingAuthor(store, design) }
                    if (saved) { context.startActivity(DesignEditorActivity.intent(context, design.id)); onClose() }
                    else Toast.makeText(context, R.string.create_save_failed, Toast.LENGTH_SHORT).show()
                } }, enabled = frames.isNotEmpty() && !busy && builtFor == options, colors = filledButtonColors(), modifier = Modifier.align(Alignment.End)) { Text(stringResource(R.string.media_create)) }
                Text(stringResource(R.string.media_after), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

private fun signed(v: Float): String { val n = (v * 100).roundToInt(); return if (n > 0) "+$n" else "$n" }

private fun animationLabel(a: PhotoAnimation) = when (a) {
    PhotoAnimation.NONE -> R.string.media_anim_none
    PhotoAnimation.ZOOM_IN -> R.string.media_anim_zoom_in
    PhotoAnimation.ZOOM_OUT -> R.string.media_anim_zoom_out
    PhotoAnimation.PAN -> R.string.media_anim_pan
    PhotoAnimation.PULSE -> R.string.media_anim_pulse
    PhotoAnimation.BLINK -> R.string.media_anim_blink
    PhotoAnimation.SCAN -> R.string.media_anim_scan
    PhotoAnimation.ROTATE -> R.string.media_anim_rotate
    PhotoAnimation.SHIMMER -> R.string.media_anim_shimmer
    PhotoAnimation.WAVE -> R.string.media_anim_wave
}

@Composable
private fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    Card(Modifier.fillMaxWidth(), shape = glyphCorner(20.dp, 28.dp), elevation = CardDefaults.cardElevation(0.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title.uppercase(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            content()
        }
    }
}

@Composable
private fun LabeledSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, display: String, onChange: (Float) -> Unit) {
    Row(Modifier.fillMaxWidth()) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Text(display, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Slider(value = value, onValueChange = onChange, valueRange = range)
}

@Composable
private fun Choice(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(selected = selected, onClick = onClick, label = { Text(label) },
        leadingIcon = if (selected) { { Icon(Icons.Outlined.Check, null, Modifier.size(16.dp)) } } else null)
}

/** The original picture with a frame around the part that ends up on the Matrix. */
@Composable
private fun SourceWithCrop(source: MediaSource, options: ConvertOptions, modifier: Modifier) {
    val bitmap = remember(source) { source.frames.first().asImageBitmap() }
    val crop = MediaConverter.cropRect(source, options)
    val accent = MaterialTheme.colorScheme.primary
    Canvas(modifier.clip(glyphCorner(12.dp, 16.dp))) {
        val scale = min(size.width / bitmap.width, size.height / bitmap.height)
        val w = bitmap.width * scale; val h = bitmap.height * scale
        val left = (size.width - w) / 2f; val top = (size.height - h) / 2f
        drawImage(bitmap, dstOffset = IntOffset(left.roundToInt(), top.roundToInt()), dstSize = IntSize(w.roundToInt(), h.roundToInt()))
        if (crop != null) {
            val rect = Rect(left + crop.left * w, top + crop.top * h, left + crop.right * w, top + crop.bottom * h)
            drawRect(Color.Black.copy(alpha = .45f), topLeft = Offset(left, top), size = Size(w, rect.top - top))
            drawRect(Color.Black.copy(alpha = .45f), topLeft = Offset(left, rect.bottom), size = Size(w, top + h - rect.bottom))
            drawRect(Color.Black.copy(alpha = .45f), topLeft = Offset(left, rect.top), size = Size(rect.left - left, rect.height))
            drawRect(Color.Black.copy(alpha = .45f), topLeft = Offset(rect.right, rect.top), size = Size(left + w - rect.right, rect.height))
            drawOval(accent, topLeft = rect.topLeft, size = rect.size, style = Stroke(width = 2.dp.toPx()))
        }
    }
}

/** The file's own name (picker URIs end in a numeric id), without its extension. */
private fun displayName(context: android.content.Context, uri: Uri): String = runCatching {
    context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
        if (cursor.moveToFirst()) cursor.getString(0) else null
    }
}.getOrNull()?.substringBeforeLast('.')?.take(40).orEmpty()
