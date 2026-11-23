package space.linuxct.glyphworks.pipeline.runtime

import android.content.Context
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import space.linuxct.glyphworks.notifications.NotificationAccess

/**
 * "Music is playing" for simple rules: a music app is playing, not just any sound.
 * Videos, games and calls make the system's music stream active too, so this looks at which app
 * owns the playing media session instead. That needs notification access; until it is granted,
 * any sound on the music stream counts, so the rule still works (less precisely).
 */
object MusicApps {
    /** Well-known music players; any other app counts only if it reports an artist and an album. */
    val KNOWN = setOf(
        "com.spotify.music", "deezer.android.app", "com.google.android.apps.youtube.music", "com.apple.android.music",
        "com.amazon.mp3", "com.aspiro.tidal", "com.soundcloud.android", "com.qobuz.music", "com.maxmpz.audioplayer",
        "com.sec.android.app.music", "com.miui.player", "com.nothing.music", "in.krosbits.musicolet", "code.name.monkey.retromusic",
        "com.shazam.android", "fm.last.android", "com.napster.android", "com.pandora.android", "radiofrance.android",
        "com.audiomack", "com.anghami", "com.bandcamp.android", "org.videolan.vlc",
    )
    /** Video and social apps never count, even if they report track details. */
    private val VIDEO = setOf(
        "com.google.android.youtube", "com.netflix.mediaclient", "tv.twitch.android.app", "com.zhiliaoapp.musically",
        "com.instagram.android", "com.facebook.katana", "com.android.chrome", "org.mozilla.firefox", "com.disney.disneyplus",
        "com.amazon.avod.thirdpartyclient", "com.canal.android.canal",
    )

    fun isPlaying(context: Context): Boolean = runCatching {
        if (!NotificationAccess.isGranted(context)) return context.getSystemService(AudioManager::class.java)?.isMusicActive == true
        val manager = context.getSystemService(MediaSessionManager::class.java) ?: return false
        manager.getActiveSessions(NotificationAccess.component(context)).any { controller ->
            val pkg = controller.packageName
            val playing = controller.playbackState?.state == PlaybackState.STATE_PLAYING
            val metadata = controller.metadata
            val looksLikeMusic = !metadata?.getString(MediaMetadata.METADATA_KEY_ARTIST).isNullOrBlank() &&
                !metadata?.getString(MediaMetadata.METADATA_KEY_ALBUM).isNullOrBlank()
            playing && pkg !in VIDEO && (pkg in KNOWN || looksLikeMusic)
        }
    }.getOrDefault(false)
}
