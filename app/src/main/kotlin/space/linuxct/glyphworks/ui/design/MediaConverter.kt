package space.linuxct.glyphworks.ui.design

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Movie
import android.graphics.Paint
import android.media.MediaMetadataRetriever
import android.net.Uri
import space.linuxct.glyphworks.core.design.Design
import space.linuxct.glyphworks.core.design.DesignFrame
import space.linuxct.glyphworks.core.design.DesignKind
import space.linuxct.glyphworks.core.design.DesignVariant
import space.linuxct.glyphworks.core.design.KeyMode
import space.linuxct.glyphworks.core.design.PokemonCodename
import space.linuxct.glyphworks.core.design.nowIsoUtc
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** A photo, GIF or video, decoded into small bitmaps ready to be turned into Matrix frames. */
internal class MediaSource(
    val kind: Kind,
    val frames: List<Bitmap>,
    val durationsMs: List<Int>,
    /** Total length for videos, so the trim can be changed without decoding again. */
    val videoLengthMs: Long = 0,
    val uri: Uri? = null,
) {
    enum class Kind { PHOTO, GIF, VIDEO }
}

internal enum class PhotoAnimation { NONE, ZOOM_IN, ZOOM_OUT, PAN, PULSE, BLINK, SCAN, ROTATE, SHIMMER, WAVE }

internal data class ConvertOptions(
    val zoom: Float = 1f,
    val offsetX: Float = 0f,
    val offsetY: Float = 0f,
    val brightness: Float = 0.05f,
    val contrast: Float = 0.4f,
    val shades: Int = 5,
    val invert: Boolean = false,
    val animation: PhotoAnimation = PhotoAnimation.NONE,
    /** Outlines instead of light and dark areas: often easier to recognise at 13 × 13. */
    val edges: Boolean = false,
    val animationSeconds: Float = 2f,
    val animationFps: Int = 12,
    val videoStartMs: Long = 0,
    val videoEndMs: Long = 3_000,
    val videoFps: Int = 8,
)

internal object MediaConverter {
    const val MAX_FRAMES = 240
    private const val SOURCE_MAX_PX = 256

    /** Decodes [uri]. Videos are sampled later with [sampleVideo], once the trim is known. */
    fun load(context: Context, uri: Uri): MediaSource {
        val type = context.contentResolver.getType(uri).orEmpty()
        return when {
            type.startsWith("video/") -> {
                val length = MediaMetadataRetriever().useRetriever(context, uri) { it.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L }
                MediaSource(MediaSource.Kind.VIDEO, emptyList(), emptyList(), length, uri)
            }
            type == "image/gif" -> loadGif(context, uri) ?: loadPhoto(context, uri)
            else -> loadPhoto(context, uri)
        }
    }

    private fun loadPhoto(context: Context, uri: Uri): MediaSource {
        val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val scale = min(1f, SOURCE_MAX_PX.toFloat() / maxOf(info.size.width, info.size.height))
            decoder.setTargetSize((info.size.width * scale).roundToInt().coerceAtLeast(1), (info.size.height * scale).roundToInt().coerceAtLeast(1))
        }
        return MediaSource(MediaSource.Kind.PHOTO, listOf(bitmap), listOf(120))
    }

    /** android.graphics.Movie is the one platform decoder that can seek inside a GIF. */
    @Suppress("DEPRECATION")
    private fun loadGif(context: Context, uri: Uri): MediaSource? {
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return null
        val movie = Movie.decodeByteArray(bytes, 0, bytes.size) ?: return null
        val length = movie.duration().takeIf { it > 0 } ?: return null
        val step = maxOf(40, length / MAX_FRAMES)
        val scale = min(1f, SOURCE_MAX_PX.toFloat() / maxOf(movie.width(), movie.height()))
        val frames = mutableListOf<Bitmap>()
        var t = 0
        while (t < length && frames.size < MAX_FRAMES) {
            movie.setTime(t)
            val bitmap = Bitmap.createBitmap((movie.width() * scale).roundToInt().coerceAtLeast(1), (movie.height() * scale).roundToInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
            Canvas(bitmap).apply { drawColor(Color.BLACK); scale(scale, scale); movie.draw(this, 0f, 0f) }
            frames += bitmap
            t += step
        }
        return MediaSource(if (frames.size > 1) MediaSource.Kind.GIF else MediaSource.Kind.PHOTO, frames, List(frames.size) { step })
    }

    fun sampleVideo(context: Context, source: MediaSource, options: ConvertOptions): MediaSource {
        val uri = source.uri ?: return source
        val start = options.videoStartMs.coerceIn(0, maxOf(0, source.videoLengthMs - 100))
        val end = options.videoEndMs.coerceIn(start + 100, maxOf(start + 100, source.videoLengthMs))
        val step = 1000L / options.videoFps.coerceAtLeast(1)
        val frames = MediaMetadataRetriever().useRetriever(context, uri) { retriever ->
            val out = mutableListOf<Bitmap>()
            var t = start
            while (t < end && out.size < MAX_FRAMES && !Thread.currentThread().isInterrupted) {
                retriever.getScaledFrameAtTime(t * 1000, MediaMetadataRetriever.OPTION_CLOSEST, SOURCE_MAX_PX, SOURCE_MAX_PX)?.let { out += it }
                t += step
            }
            out
        }
        return MediaSource(MediaSource.Kind.VIDEO, frames, List(frames.size) { step.toInt() }, source.videoLengthMs, uri)
    }

    private inline fun <T> MediaMetadataRetriever.useRetriever(context: Context, uri: Uri, block: (MediaMetadataRetriever) -> T): T =
        try { setDataSource(context, uri); block(this) } finally { release() }

    /** One frame of brightness levels (0 until shades), row-major, for a [size]×[size] Matrix. */
    data class Frame(val levels: IntArray, val durationMs: Int)

    /** Just the first frame, cheap enough to run on every slider movement. */
    fun convertFirst(source: MediaSource, options: ConvertOptions, size: Int): Frame? {
        val bitmap = source.frames.firstOrNull() ?: return null
        val count = if (source.frames.size > 1 || options.animation == PhotoAnimation.NONE) 1 else (options.animationSeconds * options.animationFps).roundToInt().coerceIn(2, MAX_FRAMES)
        return Frame(frame(bitmap, options, size, 0, count, if (source.frames.size > 1) PhotoAnimation.NONE else options.animation), 120)
    }

    /** The part of the source the Matrix shows, as fractions of its width and height (for the crop frame). */
    fun cropRect(source: MediaSource, options: ConvertOptions): android.graphics.RectF? {
        val bitmap = source.frames.firstOrNull() ?: return null
        val w = bitmap.width.toFloat(); val h = bitmap.height.toFloat()
        val side = min(w, h) / options.zoom
        val cx = w / 2f + options.offsetX * w; val cy = h / 2f + options.offsetY * h
        return android.graphics.RectF((cx - side / 2) / w, (cy - side / 2) / h, (cx + side / 2) / w, (cy + side / 2) / h)
    }

    fun convert(source: MediaSource, options: ConvertOptions, size: Int): List<Frame> {
        if (source.frames.isEmpty()) return emptyList()
        if (source.frames.size > 1) return source.frames.mapIndexed { i, bitmap -> Frame(frame(bitmap, options, size, i, source.frames.size, PhotoAnimation.NONE), source.durationsMs.getOrElse(i) { 120 }) }
        val count = if (options.animation == PhotoAnimation.NONE) 1 else (options.animationSeconds * options.animationFps).roundToInt().coerceIn(2, MAX_FRAMES)
        val duration = (1000 / options.animationFps.coerceAtLeast(1)).coerceAtLeast(20)
        return List(count) { i -> Frame(frame(source.frames[0], options, size, i, count, options.animation), duration) }
    }

    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)

    private fun frame(bitmap: Bitmap, o: ConvertOptions, size: Int, index: Int, count: Int, animation: PhotoAnimation): IntArray {
        val p = if (count > 1) index.toFloat() / count else 0f
        var zoom = o.zoom; var x = o.offsetX; var angle = 0f
        when (animation) {
            PhotoAnimation.ZOOM_IN -> zoom *= 1f + 0.7f * p
            PhotoAnimation.ZOOM_OUT -> zoom *= 1.7f - 0.7f * p
            PhotoAnimation.PAN -> x += (p - 0.5f) * 0.5f
            PhotoAnimation.ROTATE -> angle = 360f * p
            else -> Unit
        }
        // Draw through an intermediate 4× raster so the final downscale averages instead of skipping pixels.
        val work = size * 4
        val small = Bitmap.createBitmap(work, work, Bitmap.Config.ARGB_8888)
        val w = bitmap.width.toFloat(); val h = bitmap.height.toFloat()
        val scale = work * zoom / min(w, h)
        val matrix = Matrix().apply {
            postTranslate(-w / 2f - x * w, -h / 2f - o.offsetY * h)
            postScale(scale, scale)
            postRotate(angle)
            postTranslate(work / 2f, work / 2f)
        }
        Canvas(small).apply { drawColor(Color.BLACK); drawBitmap(bitmap, matrix, paint) }
        val raster = IntArray(work * work).also { small.getPixels(it, 0, work, 0, 0, work, work) }
        small.recycle()
        val lumWork = FloatArray(work * work) { i -> val c = raster[i]; (0.299f * Color.red(c) + 0.587f * Color.green(c) + 0.114f * Color.blue(c)) / 255f }
        val source = if (o.edges) edges(lumWork, work) else lumWork
        // Average each 4×4 block (or keep its strongest outline) down to one Matrix cell.
        val block = work / size
        val lum = FloatArray(size * size) { k ->
            val bx = (k % size) * block; val by = (k / size) * block
            var sum = 0f; var peak = 0f
            for (y in by until by + block) for (x in bx until bx + block) { val v = source[y * work + x]; sum += v; if (v > peak) peak = v }
            if (o.edges) peak else sum / (block * block)
        }

        val shades = o.shades.coerceIn(2, 36)
        val multiplier = when (animation) {
            PhotoAnimation.PULSE -> 0.3f + 0.7f * (0.5f - 0.5f * cos(2 * PI * p).toFloat())
            PhotoAnimation.BLINK -> if (p < 0.5f) 1f else 0.1f
            else -> 1f
        }
        val out = IntArray(size * size) { k ->
            var l = lum[k]
            l = ((l - 0.5f) * (1f + o.contrast) + 0.5f + o.brightness).coerceIn(0f, 1f)
            if (o.invert) l = 1f - l
            l *= multiplier
            if (animation == PhotoAnimation.SHIMMER) l *= 0.55f + 0.45f * noise(k * 7.3f + index * 13.1f)
            if (animation == PhotoAnimation.SCAN) { val row = k / size; val edge = p * (size + 1); l = if (row < edge - 1) l else if (row < edge) 1f else 0f }
            (l * (shades - 1)).roundToInt().coerceIn(0, shades - 1)
        }
        if (animation == PhotoAnimation.WAVE) {
            val copy = out.copyOf()
            for (r in 0 until size) {
                val shift = (sin(r / 2.0 + 2 * PI * p) * size / 9.0).roundToInt()
                for (c in 0 until size) out[r * size + c] = copy[r * size + Math.floorMod(c - shift, size)]
            }
        }
        return out
    }

    /** Sobel outline strength, normalised so the strongest edge is 1. */
    private fun edges(lum: FloatArray, side: Int): FloatArray {
        val out = FloatArray(lum.size)
        var max = 0.0001f
        for (y in 1 until side - 1) for (x in 1 until side - 1) {
            fun p(dx: Int, dy: Int) = lum[(y + dy) * side + x + dx]
            val gx = -p(-1, -1) - 2 * p(-1, 0) - p(-1, 1) + p(1, -1) + 2 * p(1, 0) + p(1, 1)
            val gy = -p(-1, -1) - 2 * p(0, -1) - p(1, -1) + p(-1, 1) + 2 * p(0, 1) + p(1, 1)
            val g = kotlin.math.sqrt(gx * gx + gy * gy)
            out[y * side + x] = g; if (g > max) max = g
        }
        for (i in out.indices) out[i] = out[i] / max
        return out
    }

    private fun noise(seed: Float): Float { val v = sin(seed * 999.1f) * 10000f; return v - kotlin.math.floor(v) }

    /** Evenly spread palette over the Matrix range for [shades] levels. */
    fun palette(shades: Int): List<Int> = List(shades.coerceIn(2, 36)) { i -> (i * 4095f / (shades - 1)).roundToInt() }

    fun toDesign(id: String, name: String, author: String, frames: List<Frame>, shades: Int, size: Int): Design {
        val codename = PokemonCodename.ofSize(size) ?: PokemonCodename.BELLSPROUT
        val now = nowIsoUtc()
        return Design(
            id = id, name = name.take(64), author = author.take(64), createdAt = now, modifiedAt = now, createdWith = "GlyphWorks photo import",
            kind = if (frames.size > 1) DesignKind.DYNAMIC else DesignKind.STATIC, keyMode = KeyMode.PLAY_PAUSE, loop = frames.size > 1,
            levels = palette(shades),
            variants = mapOf(codename.codename to DesignVariant(frames.map { f -> DesignFrame(f.durationMs.coerceIn(20, 60_000), f.levels.joinToString("") { it.toString(36) }) })),
        )
    }

    /** Matrix brightness (0..4095) for previews. */
    fun brightness(frame: Frame, shades: Int): IntArray { val pal = palette(shades); return IntArray(frame.levels.size) { pal[frame.levels[it]] } }
}
