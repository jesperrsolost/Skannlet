package com.jrs.skannlet.data.storage

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import android.content.Context
import android.net.Uri
import com.jrs.skannlet.data.export.CsvExporter
import com.jrs.skannlet.data.repository.ScannerRepository
import com.jrs.skannlet.data.repository.DefaultAppDataBackupCodec
import com.jrs.skannlet.data.repository.BackupDocumentIo
import kotlinx.coroutines.Dispatchers
import com.jrs.skannlet.data.model.AppUser
import com.jrs.skannlet.data.model.ScanCollection
import com.jrs.skannlet.data.model.ScanRow
import com.jrs.skannlet.data.model.StoredAppState
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.Rule
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RoomStorageTest {
    @get:Rule val migrations = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), AppDatabase::class.java)

    private lateinit var database: AppDatabase
    private lateinit var directory: File
    private lateinit var legacy: LocalJsonStorage
    private lateinit var storage: RoomStorage

    @Before fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        directory = File(context.cacheDir, "room-import-${System.nanoTime()}").apply { mkdirs() }
        legacy = LocalJsonStorage(directory)
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        storage = RoomStorage(database, legacy)
    }

    @After fun cleanup() {
        database.close()
        directory.deleteRecursively()
    }

    @Test fun importsOnceAndPreservesOrderAndState() = runBlocking {
        val data = sampleData()
        legacy.replaceAll(data)
        assertEquals(data, storage.withLock { storage.readAll().data })
        legacy.replaceAll(data.copy(users = emptyList(), appState = StoredAppState()))
        assertEquals(data, storage.withLock { storage.readAllForBackup() })
    }

    @Test fun failedTransactionRollsBackAllChanges() = runBlocking {
        val data = sampleData()
        legacy.replaceAll(data)
        storage.withLock { storage.readAll() }
        assertThrows(IllegalStateException::class.java) {
            runBlocking {
                storage.withLock {
                    storage.saveUsers(emptyList())
                    storage.saveRows(emptyList())
                    error("simulate failure")
                }
            }
        }
        assertEquals(data, storage.withLock { storage.readAllForBackup() })
    }

    @Test fun invalidLegacyDataDoesNotMarkImportComplete() = runBlocking {
        val data = sampleData()
        legacy.replaceAll(data)
        File(directory, "users.json").writeText("invalid")
        assertThrows(StorageReadException::class.java) { runBlocking { storage.withLock { storage.readAll() } } }
        legacy.replaceAll(data)
        assertEquals(data, storage.withLock { storage.readAllForBackup() })
    }

    @Test fun backupRestoreCanRecoverFromInvalidLegacyData() = runBlocking {
        val data = sampleData()
        legacy.replaceAll(data)
        File(directory, "users.json").writeText("invalid")
        storage.restore(data)
        assertEquals(data, storage.withLock { storage.readAllForBackup() })
        assertEquals("invalid", File(directory, "users.json").readText())
    }

    @Test fun repairsStaleSelectionsAndRecoversOrphanRows() = runBlocking {
        val data = sampleData()
        val orphan = data.rows.single().copy(id = "orphan", collectionId = "missing")
        legacy.replaceAll(data.copy(rows = data.rows + orphan, appState = StoredAppState("missing-user", "missing-collection", 5)))
        val result = storage.withLock { storage.readAllForBackup() }
        assertEquals(null, result.appState.activeUserId)
        assertEquals(null, result.appState.activeCollectionId)
        assertEquals(orphan, result.rows.last())
        assertEquals("Gjenopprettet prosjekt", result.collections.single { it.id == "missing" }.name)
    }

    @Test fun repositoryScansUpdateOnlyTheExpectedRowAndSnapshotCount() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val data = sampleData().copy(products = listOf(com.jrs.skannlet.data.model.Product("123", "Updated product")))
        legacy.replaceAll(data)
        val documents = object : BackupDocumentIo {
            override suspend fun read(uri: Uri): ByteArray = error("unused")
            override suspend fun write(uri: Uri, bytes: ByteArray) = error("unused")
        }
        val repository = ScannerRepository(context, storage, CsvExporter(context), DefaultAppDataBackupCodec, documents, Dispatchers.Default)
        repository.scanBarcode("123")
        repository.scanBarcode("456")
        val snapshot = repository.loadSnapshot().value
        assertEquals(1, snapshot.productCount)
        assertEquals(2f, snapshot.rows.single { it.barcode == "123" }.quantity)
        assertEquals("Updated product", snapshot.rows.single { it.barcode == "123" }.productName)
        assertEquals(1f, snapshot.rows.single { it.barcode == "456" }.quantity)
    }

    @Test fun productImportUpdatesMatchesAndPreservesMissingNames() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val data = sampleData()
        val missing = data.rows.single().copy(id = "missing", barcode = "999", productName = "Existing name")
        legacy.replaceAll(data.copy(rows = data.rows + missing))
        val documents = object : BackupDocumentIo {
            override suspend fun read(uri: Uri): ByteArray = error("unused")
            override suspend fun write(uri: Uri, bytes: ByteArray) = error("unused")
        }
        val repository = ScannerRepository(context, storage, CsvExporter(context), DefaultAppDataBackupCodec, documents, Dispatchers.Default)
        repository.importProductBytes("Produktnr.;Produkt\n123;New name\n456;Added".toByteArray())
        val result = storage.withLock { storage.readAllForBackup() }
        assertEquals(listOf("New name", "Existing name"), result.rows.map { it.productName })
        assertEquals(listOf("123", "456"), result.products.map { it.barcode })
        assertThrows(com.jrs.skannlet.data.importer.ProductCsvImportException::class.java) {
            runBlocking { repository.importProductBytes("invalid csv".toByteArray()) }
        }
        assertEquals(result, storage.withLock { storage.readAllForBackup() })
    }

    @Test fun createdProjectRecordsSelectedUser() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val documents = object : BackupDocumentIo {
            override suspend fun read(uri: Uri): ByteArray = error("unused")
            override suspend fun write(uri: Uri, bytes: ByteArray) = error("unused")
        }
        val repository = ScannerRepository(context, storage, CsvExporter(context), DefaultAppDataBackupCodec, documents, Dispatchers.Default)
        repository.addUser("Alice")
        repository.addUser("Bob")
        val alice = repository.loadSnapshot().value.users.single { it.name == "Alice" }
        repository.setActiveUser(alice.id)
        val projectId = requireNotNull(repository.createCollection("New project", false).value)
        assertEquals("Alice", repository.loadSnapshot().value.collections.single { it.id == projectId }.creatorName)
    }

    @Test fun migratesVersionOneWithoutLosingRows() {
        val name = "migration-test"
        migrations.createDatabase(name, 1).apply {
            execSQL("INSERT INTO products VALUES (0, '123', 'Product')")
            close()
        }
        migrations.runMigrationsAndValidate(name, 2, true, RoomStorage.MIGRATION_1_2).use { db ->
            db.query("SELECT productName FROM products WHERE barcode = '123'").use { cursor ->
                cursor.moveToFirst()
                assertEquals("Product", cursor.getString(0))
            }
        }
    }

    @Test fun targetedScanQueriesPreserveExistingOrder() = runBlocking {
        val data = sampleData()
        legacy.replaceAll(data)
        storage.withLock {
            val existing = requireNotNull(storage.rowByBarcode("c", "123"))
            storage.updateRow(existing.copy(value = existing.value.copy(quantity = 2f)))
            storage.appendRow(existing.value.copy(id = "r2", barcode = "456"))
        }
        val result = storage.withLock { storage.readAllForBackup() }
        assertEquals(listOf("r", "r2"), result.rows.map { it.id })
        assertEquals(2f, result.rows.first().quantity)
    }

    private fun sampleData(): StoredData {
        val users = listOf(AppUser("u2", "Two", 2), AppUser("u1", "One", 1))
        val collection = ScanCollection("c", 4, "Project", 1, 2)
        val row = ScanRow("r", "c", "123", "Product", 1f, false, 3)
        return StoredData(users, listOf(collection), listOf(row), emptyList(), StoredAppState("u2", "c", 5))
    }
}
