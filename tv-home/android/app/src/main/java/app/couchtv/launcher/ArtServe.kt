package app.couchtv.launcher

import android.graphics.Bitmap
import java.io.ByteArrayOutputStream
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket

/**
 * The poster of what is playing, served to the house (fork addition).
 *
 * A media session carries its artwork as a bitmap in the television's memory, not as an address, so
 * NowShare has nothing to put in the picture field it sends to Home Assistant. This holds that one
 * bitmap as a JPEG and answers a single address for it, so Home Assistant and the Remote 3 can
 * fetch the poster of the programme instead of falling back to the app's icon.
 *
 * One picture, read only, on the home network. Anything but a GET of the current picture is a 404;
 * nothing here reads a file, so there is no path to ask for, and no other programme is remembered.
 */
object ArtServe {
    private const val PORT = 8099
    private const val WIDE = 640   // a Remote 3's screen is 480 across

    /// The picture, already JPEG, and what it is of. Written by the thread that calls offer(),
    /// read by the server thread.
    @Volatile private var jpeg: ByteArray? = null
    @Volatile private var of: String = ""

    @Volatile private var server: Thread? = null

    /**
     * Take the artwork of the programme and answer where it can be fetched, or null when there is
     * none - or when this television has no address on the house network to be reached at.
     *
     * The encoding happens here, on the caller's thread - which is the one the home screen draws
     * on - so the picture is shrunk first and encoded only when it changes: `of` names the
     * programme, and the same one is never encoded twice.
     */
    fun offer(bitmap: Bitmap?, name: String): String? {
        if (bitmap == null) {
            jpeg = null
            of = ""
            return null
        }

        val host = host() ?: return null

        if (name != of || jpeg == null) {
            try {
                val out = ByteArrayOutputStream()
                if (!small(bitmap).compress(Bitmap.CompressFormat.JPEG, 85, out)) return null
                jpeg = out.toByteArray()
                of = name
            } catch (e: Throwable) {
                // A picture that would not shrink or encode - out of memory, a bitmap the app has
                // since recycled. The remote falls back to the app's icon; the home screen, which
                // is what this thread draws, does not fall over.
                return null
            }
        }

        listen()

        // The programme's name is in the address, hashed. Home Assistant and the remote both fetch
        // an address they have not seen before and keep what they fetched: were every poster called
        // the same, the first programme's would stay on the screen for ever.
        return "http://$host:$PORT/art/${Integer.toHexString(name.hashCode())}.jpg"
    }

    /**
     * The poster no bigger than a remote's screen needs it. A session's artwork arrives up to 1024
     * across, and shrinking it first keeps the encoding to a few milliseconds and the fetch over
     * the air to a few tens of kilobytes.
     */
    private fun small(bitmap: Bitmap): Bitmap {
        val side = maxOf(bitmap.width, bitmap.height)
        if (side <= WIDE) return bitmap

        val scale = WIDE.toFloat() / side

        return Bitmap.createScaledBitmap(
            bitmap, (bitmap.width * scale).toInt().coerceAtLeast(1),
            (bitmap.height * scale).toInt().coerceAtLeast(1), true
        )
    }

    /** The server thread, started with the first poster there is to serve. */
    private fun listen() {
        if (server != null) return

        val thread = Thread {
            try {
                ServerSocket().use { socket ->
                    socket.reuseAddress = true
                    socket.bind(InetSocketAddress(PORT))
                    while (true) answer(socket.accept())
                }
            } catch (e: Exception) {
                // The port was taken, most likely by this app's own last run on its way out. The
                // next programme tries again.
                server = null
            }
        }

        thread.isDaemon = true
        server = thread
        thread.start()
    }

    private fun answer(sock: Socket) {
        try {
            sock.soTimeout = 3000

            sock.use {
                // The request is read to its end and then thrown away but for the one check below:
                // there is a single picture to serve, and the name in the address only tells a
                // reader that it has changed.
                val head = StringBuilder()
                val input = it.getInputStream()

                while (head.length < 2048) {
                    val b = input.read()
                    if (b < 0) break
                    head.append(b.toInt().toChar())
                    if (head.endsWith("\r\n\r\n")) break
                }

                val body = jpeg
                val out = it.getOutputStream()

                if (body == null || !head.contains(" /art/")) {
                    out.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
                } else {
                    out.write(
                        ("HTTP/1.1 200 OK\r\nContent-Type: image/jpeg\r\nContent-Length: ${body.size}\r\n" +
                            "Cache-Control: max-age=86400\r\nConnection: close\r\n\r\n").toByteArray()
                    )
                    // A reader asking only whether the picture is there, and how big, gets the
                    // headers and no picture: that is what HEAD means.
                    if (!head.startsWith("HEAD ")) out.write(body)
                }

                out.flush()
            }
        } catch (e: Exception) {
            // A reader that went away mid-picture. The next one is unaffected.
        }
    }

    /**
     * This television's address on the house network: the wired or wireless one before anything
     * else, so a television with another interface of its own still answers where the house can
     * reach it.
     */
    private fun host(): String? {
        var other: String? = null

        try {
            for (iface in NetworkInterface.getNetworkInterfaces()) {
                if (!iface.isUp || iface.isLoopback) continue

                for (address in iface.inetAddresses) {
                    if (address !is Inet4Address || !address.isSiteLocalAddress) continue

                    val name = iface.name
                    if (name.startsWith("eth") || name.startsWith("wlan")) return address.hostAddress
                    if (other == null) other = address.hostAddress
                }
            }
        } catch (e: Exception) {
            // No network to be reached on; the remote falls back to the app's icon.
        }

        return other
    }
}
