package app.crate.player.updates

import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** The internet, as far as Crate needs it. Both throw an IOException when something is in the way. */
interface Web {
    suspend fun text(address: String): String

    /** [onProgress] gets how many bytes there are so far. */
    suspend fun download(address: String, to: File, onProgress: (Long) -> Unit)
}

object RealWeb : Web {
    override suspend fun text(address: String): String = withContext(Dispatchers.IO) {
        open(address) { it.inputStream.use { input -> input.readBytes().decodeToString() } }
    }

    override suspend fun download(address: String, to: File, onProgress: (Long) -> Unit) = withContext(Dispatchers.IO) {
        val context = coroutineContext
        open(address) { connection ->
            connection.inputStream.use { input ->
                to.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var total = 0L
                    while (true) {
                        context.ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        total += read
                        onProgress(total)
                    }
                }
            }
        }
    }

    private inline fun <T> open(address: String, use: (HttpURLConnection) -> T): T {
        val connection = URL(address).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 15_000
            connection.readTimeout = 15_000
            // GitHub wants a name. Android's own would tell it which phone this is.
            connection.setRequestProperty("User-Agent", "Crate")
            if (connection.responseCode != HttpURLConnection.HTTP_OK) throw IOException("$address answered ${connection.responseCode}")
            return use(connection)
        } finally {
            connection.disconnect()
        }
    }
}
