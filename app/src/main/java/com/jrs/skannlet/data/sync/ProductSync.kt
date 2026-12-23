package com.jrs.skannlet.data.sync

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.jrs.skannlet.data.repository.ScannerRepository
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

object ProductSync {
    private const val PREFS = "product_sync"
    private const val PERIODIC = "product_sync_periodic"
    private const val IMMEDIATE = "product_sync_immediate"
    internal val syncMutex = Mutex()
    private val constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    fun preferences(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    fun enabled(context: Context) = preferences(context).getBoolean("enabled", false)
    fun url(context: Context) = preferences(context).getString("url", "").orEmpty()

    fun configure(context: Context, url: String, enabled: Boolean) {
        val prefs = preferences(context)
        val changed = prefs.getString("url", "") != url
        prefs.edit().putString("url", url).putBoolean("enabled", enabled)
            .apply { if (changed) { remove("hash"); remove("last_success"); remove("error") } }.apply()
        val work = WorkManager.getInstance(context)
        if (enabled) {
            work.enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.UPDATE,
                PeriodicWorkRequestBuilder<ProductSyncWorker>(6, TimeUnit.HOURS).setConstraints(constraints).build())
            enqueue(context, replace = true)
        } else {
            work.cancelUniqueWork(PERIODIC)
            work.cancelUniqueWork(IMMEDIATE)
        }
    }

    fun enqueue(context: Context, replace: Boolean = false) {
        if (!enabled(context)) return
        WorkManager.getInstance(context).enqueueUniqueWork(IMMEDIATE,
            if (replace) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<ProductSyncWorker>().setConstraints(constraints).build())
    }
}

class ProductSyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = ProductSync.syncMutex.withLock {
        val prefs = ProductSync.preferences(applicationContext)
        val url = ProductSync.url(applicationContext)
        if (!ProductSync.enabled(applicationContext) || url.isBlank()) return@withLock Result.success()
        try {
            val bytes = withContext(Dispatchers.IO) { downloadListFile(url, "Produktlisten", "CSV") }
            if (!ProductSync.enabled(applicationContext) || ProductSync.url(applicationContext) != url) return@withLock Result.success()
            // Reimport even when unchanged: a manual import, restore or deletion can change local data.
            ScannerRepository(applicationContext).importProductBytes(bytes)
            val hash = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
            if (ProductSync.enabled(applicationContext) && ProductSync.url(applicationContext) == url) {
                prefs.edit().putString("hash", hash).putLong("last_success", System.currentTimeMillis())
                    .remove("error").apply()
            }
            Result.success()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            if (ProductSync.enabled(applicationContext) && ProductSync.url(applicationContext) == url) {
                prefs.edit().putString("error", e.message ?: "Produktlisten kunne ikke oppdateres.").apply()
            }
            Result.retry()
        }
    }
}

internal fun downloadListFile(address: String, listName: String, fileTypes: String): ByteArray {
    var url = URL(address)
    repeat(6) {
        require(url.protocol.equals("https", ignoreCase = true) && url.host.isNotBlank()) { "Lenken må bruke HTTPS." }
        val connection = url.openConnection() as HttpURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 15_000
            connection.readTimeout = 30_000
            val status = connection.responseCode
            if (status in 300..399) {
                val location = connection.getHeaderField("Location") ?: error("Ugyldig videresending.")
                url = URL(url, location)
            } else {
                require(status in 200..299) { "Nedlasting feilet (HTTP $status)." }
                require(!connection.contentType.orEmpty().contains("text/html", ignoreCase = true)) { "Lenken returnerte en nettside i stedet for $fileTypes." }
                return connection.inputStream.use { input ->
                    val output = java.io.ByteArrayOutputStream()
                    val buffer = ByteArray(8192)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        require(output.size() + count <= 20 * 1024 * 1024) { "$listName er for stor." }
                        output.write(buffer, 0, count)
                    }
                    output.toByteArray()
                }
            }
        } finally { connection.disconnect() }
    }
    error("For mange videresendinger.")
}
