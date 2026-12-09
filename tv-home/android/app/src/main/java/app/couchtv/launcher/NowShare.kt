package app.couchtv.launcher

import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.PlaybackState
import org.json.JSONObject
import java.net.HttpURLConnection
import java.util.concurrent.Executors

/**
 * What the television is playing, told to Home Assistant (fork addition).
 *
 * The Remote 3 reaches this set over the Android TV Remote protocol, which carries no metadata at
 * all: its driver reports the app in the foreground as the media title, a duration of zero and the
 * app's launcher icon as the artwork, so the remote's Now Playing page can only ever say "Netflix".
 * The set itself knows better - every video app publishes a media session with the title, the
 * length and the position - and WatchLog is already listening to those sessions for Keep watching.
 *
 * This sends the one that matters to a pushed player in Home Assistant (`tv_now.set`, the entity
 * named by ha.json "now"), which the remote reads as another player of the same activity. An app
 * that publishes nothing is reported as nothing, and the remote falls back to the app's own name
 * and icon, which is what it showed before.
 *
 * Its own small HTTP post rather than Ha.kt's: this runs in the notification listener service,
 * where the home screen's Ha object - and the network login it installs - need not exist.
 */
object NowShare {
    // Sessions that are never the programme: this launcher's own, and the system's Bluetooth and
    // cast shims, which publish empty sessions whenever something is connected.
    private val IGNORE = setOf("app.couchtv.launcher", "com.android.bluetooth", "com.android.systemui")

    private val io = Executors.newSingleThreadExecutor()

    /// The last body sent. Nothing is sent twice: WatchLog calls this on every session event, and
    /// several arrive together when a programme starts.
    @Volatile private var sent: String? = null

    /** Tell Home Assistant which of these sessions is the programme, or that none is. */
    fun publish(ctx: Context?, controllers: Collection<MediaController>) {
        val app = ctx?.applicationContext ?: return
        val cfg = app.getSharedPreferences("home", Context.MODE_PRIVATE).getString("ha", null) ?: return
        val h = try { JSONObject(cfg) } catch (e: Exception) { return }
        val url = h.optString("url").trimEnd('/')
        val entity = h.optString("now")
        if (url.isEmpty() || !entity.startsWith("media_player.")) return

        val body = JSONObject().put("entity_id", entity)
        val best = pick(controllers)

        if (best == null) {
            // Nothing is playing. Said once, with the fields cleared, so a remote reading this
            // falls back to the app's name instead of showing the last programme for ever.
            body.put("state", "idle")
            for (k in listOf("title", "artist", "album", "app", "image", "duration", "position")) {
                body.put(k, JSONObject.NULL)
            }
            ArtServe.offer(null, "")
        } else {
            val md = best.metadata
            val st = best.playbackState
            val title = text(md, MediaMetadata.METADATA_KEY_DISPLAY_TITLE, MediaMetadata.METADATA_KEY_TITLE)
            // The line under the title: what the app calls the show, the channel or the author.
            val artist = text(md, MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE, MediaMetadata.METADATA_KEY_ARTIST)
            val album = text(md, MediaMetadata.METADATA_KEY_ALBUM)
            val length = md?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L
            val pos = st?.position ?: -1L

            body.put("state", when (st?.state) {
                PlaybackState.STATE_PLAYING -> "playing"
                PlaybackState.STATE_BUFFERING, PlaybackState.STATE_CONNECTING -> "buffering"
                else -> "paused"
            })
            body.put("title", title ?: JSONObject.NULL)
            body.put("artist", (artist ?: album.takeIf { it != null && it != title }) ?: JSONObject.NULL)
            body.put("album", album ?: JSONObject.NULL)
            body.put("app", label(app, best.packageName))
            body.put("image", art(md, best.packageName + "|" + title) ?: JSONObject.NULL)
            body.put("duration", if (length > 0) (length / 1000L).toInt() else JSONObject.NULL)
            body.put("position", if (pos >= 0 && length > 0) (pos / 1000L).toInt() else JSONObject.NULL)
        }

        // The position moves on its own once Home Assistant has been given one, so a body that
        // differs only in its position is still worth sending - it corrects the drift - but one
        // that differs in nothing at all is not.
        val payload = body.toString()
        if (payload == sent) return
        sent = payload

        io.execute {
            try {
                val c = java.net.URL("$url/api/services/tv_now/set").openConnection() as HttpURLConnection
                c.requestMethod = "POST"; c.doOutput = true
                c.connectTimeout = 4000; c.readTimeout = 8000
                c.setRequestProperty("Authorization", "Bearer " + h.optString("token"))
                c.setRequestProperty("Content-Type", "application/json")
                c.outputStream.use { it.write(payload.toByteArray()) }
                if (c.responseCode !in 200..299) sent = null   // try again at the next event
                c.disconnect()
            } catch (e: Exception) {
                sent = null
            }
        }
    }

    /**
     * Where the programme's poster can be fetched, or null when the app offers none.
     *
     * An app that names its artwork by address is taken at its word, which costs nothing and is the
     * full-sized picture. One that only hands over a bitmap - most of them - gets it served from
     * the television itself (ArtServe).
     *
     * The same picture WatchLog.art() keeps for Keep watching, found the same way; that one writes
     * it next to the history for the home screen, this one serves it to the house. Change the keys
     * in one and the other wants the same.
     */
    private fun art(md: MediaMetadata?, name: String): String? {
        val uri = text(
            md, MediaMetadata.METADATA_KEY_ART_URI, MediaMetadata.METADATA_KEY_ALBUM_ART_URI,
            MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI
        )

        // Only an address the rest of the house can reach: content:// and android.resource:// mean
        // something to this television alone.
        if (uri != null && uri.startsWith("http")) return uri

        val bitmap = md?.getBitmap(MediaMetadata.METADATA_KEY_ART)
            ?: md?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: md?.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)

        return ArtServe.offer(bitmap, name)
    }

    /** The session that is the programme: one that is playing before one that is merely paused. */
    private fun pick(controllers: Collection<MediaController>): MediaController? {
        var paused: MediaController? = null

        for (c in controllers) {
            if (c.packageName in IGNORE) continue
            if (text(c.metadata, MediaMetadata.METADATA_KEY_DISPLAY_TITLE, MediaMetadata.METADATA_KEY_TITLE) == null) continue

            when (c.playbackState?.state) {
                PlaybackState.STATE_PLAYING, PlaybackState.STATE_BUFFERING, PlaybackState.STATE_CONNECTING -> return c
                PlaybackState.STATE_PAUSED -> if (paused == null) paused = c
                else -> {}
            }
        }

        return paused
    }

    private fun text(md: MediaMetadata?, vararg keys: String): String? =
        keys.firstNotNullOfOrNull { k -> md?.getString(k)?.trim()?.takeIf { it.isNotEmpty() } }

    private fun label(ctx: Context, pkg: String): String = try {
        ctx.packageManager.getApplicationLabel(ctx.packageManager.getApplicationInfo(pkg, 0)).toString()
    } catch (e: PackageManager.NameNotFoundException) {
        pkg
    }
}
