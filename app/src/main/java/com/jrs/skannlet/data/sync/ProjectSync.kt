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
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal object ProjectSync {
    private const val PERIODIC = "project_sync_periodic"
    private const val IMMEDIATE = "project_sync_immediate"
    internal const val CATALOG_KEY = "catalog_csv"
    private val constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
    private val settingsLock = Any()

    fun preferences(context: Context) = context.getSharedPreferences("project_sync", Context.MODE_PRIVATE)
    fun enabled(context: Context) = preferences(context).getBoolean("enabled", false)
    fun url(context: Context) = preferences(context).getString("url", "").orEmpty()

    fun configure(context: Context, url: String, enabled: Boolean) = synchronized(settingsLock) {
        val edit = preferences(context).edit()
            .putString("url", url)
            .putBoolean("enabled", enabled)
            .putString("configuration", UUID.randomUUID().toString())
        if (url != url(context)) edit.remove("last_success").remove("error")
        edit.apply()

        val work = WorkManager.getInstance(context)
        if (enabled) {
            val request = PeriodicWorkRequestBuilder<ProjectSyncWorker>(6, TimeUnit.HOURS)
                .setConstraints(constraints).build()
            work.enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.UPDATE, request)
            enqueue(context, replace = true)
        } else {
            work.cancelUniqueWork(PERIODIC)
            work.cancelUniqueWork(IMMEDIATE)
        }
    }

    fun enqueue(context: Context, replace: Boolean = false) = synchronized(settingsLock) {
        if (!enabled(context)) return@synchronized
        val request = OneTimeWorkRequestBuilder<ProjectSyncWorker>().setConstraints(constraints).build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            IMMEDIATE,
            if (replace) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP,
            request,
        )
    }

    fun loadCatalog(context: Context): List<CatalogProject> {
        val cached = preferences(context).getString(CATALOG_KEY, null)
        val csv = cached ?: context.assets.open("Prosjektliste.csv").bufferedReader().use { it.readText() }
        return ProjectCatalog.parse(csv)
    }

    fun source(context: Context): Pair<String, String>? = synchronized(settingsLock) {
        val configuration = preferences(context).getString("configuration", null)
        val url = url(context)
        if (enabled(context) && configuration != null && url.isNotBlank()) configuration to url else null
    }

    fun publish(context: Context, configuration: String, csv: String?, error: String?): Boolean =
        synchronized(settingsLock) {
            if (source(context)?.first != configuration) return@synchronized false
            val edit = preferences(context).edit()
            if (csv != null) {
                edit.putString(CATALOG_KEY, csv).putLong("last_success", System.currentTimeMillis()).remove("error")
            } else {
                edit.putString("error", error)
            }
            edit.apply()
            true
        }
}

class ProjectSyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = syncMutex.withLock {
        val (configuration, url) = ProjectSync.source(applicationContext) ?: return@withLock Result.success()
        try {
            val csv = withContext(Dispatchers.IO) {
                downloadCsv(url, listName = "Prosjektlisten").decodeToString(throwOnInvalidSequence = true)
                    .also { ProjectCatalog.parse(it) }
            }
            currentCoroutineContext().ensureActive()
            ProjectSync.publish(applicationContext, configuration, csv, error = null)
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            val published = ProjectSync.publish(
                applicationContext, configuration, csv = null,
                error = e.localizedMessage ?: "Prosjektlisten kunne ikke oppdateres.",
            )
            if (published) Result.retry() else Result.success()
        }
    }

    private companion object {
        val syncMutex = Mutex()
    }
}
