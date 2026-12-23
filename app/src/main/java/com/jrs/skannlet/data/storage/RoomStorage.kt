package com.jrs.skannlet.data.storage

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.Index
import androidx.room.Update
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.withTransaction
import com.jrs.skannlet.data.backup.validateBackupReferences
import com.jrs.skannlet.data.model.AppUser
import com.jrs.skannlet.data.model.Product
import com.jrs.skannlet.data.model.ScanCollection
import com.jrs.skannlet.data.model.ScanRow
import com.jrs.skannlet.data.model.StoredAppState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

// Explicit positions preserve the JSON list order, including undo positions and duplicate barcodes.
@Entity(tableName = "users")
internal data class UserEntity(@PrimaryKey val position: Int, @Embedded val value: AppUser)
@Entity(tableName = "collections", indices = [Index("id")])
internal data class CollectionEntity(@PrimaryKey val position: Int, @Embedded val value: ScanCollection)
@Entity(tableName = "scan_rows", indices = [Index(value = ["collectionId", "barcode"])])
internal data class RowEntity(@PrimaryKey val position: Int, @Embedded val value: ScanRow)
@Entity(tableName = "products", indices = [Index("barcode")])
internal data class ProductEntity(@PrimaryKey val position: Int, @Embedded val value: Product)
@Entity(tableName = "app_state")
internal data class StateEntity(@PrimaryKey val key: Int = 0, @Embedded val value: StoredAppState)
@Entity(tableName = "storage_metadata")
internal data class MetadataEntity(@PrimaryKey val key: String, val value: String)

@Dao
internal interface AppDataDao {
    @Query("SELECT * FROM collections WHERE id = :id ORDER BY position LIMIT 1") suspend fun collectionById(id: String): CollectionEntity?
    @Query("SELECT * FROM products WHERE barcode = :barcode ORDER BY position LIMIT 1") suspend fun productByBarcode(barcode: String): ProductEntity?
    @Query("SELECT * FROM scan_rows WHERE collectionId = :collectionId AND barcode = :barcode ORDER BY position LIMIT 1")
    suspend fun rowByBarcode(collectionId: String, barcode: String): RowEntity?
    @Query("SELECT COALESCE(MAX(position), -1) + 1 FROM scan_rows") suspend fun nextRowPosition(): Int
    @Query("SELECT COUNT(*) FROM products") suspend fun productCount(): Int
    @Update suspend fun updateRow(value: RowEntity)
    @Update suspend fun updateCollection(value: CollectionEntity)
    @Insert suspend fun insertRow(value: RowEntity)
    @Query("SELECT * FROM users ORDER BY position") suspend fun users(): List<UserEntity>
    @Query("SELECT * FROM collections ORDER BY position") suspend fun collections(): List<CollectionEntity>
    @Query("SELECT * FROM scan_rows ORDER BY position") suspend fun rows(): List<RowEntity>
    @Query("SELECT * FROM products ORDER BY position") fun observeProducts(): Flow<List<ProductEntity>>
    @Query("SELECT * FROM products ORDER BY position") suspend fun products(): List<ProductEntity>
    @Query("SELECT * FROM app_state WHERE `key` = 0") suspend fun state(): StateEntity?
    @Query("SELECT * FROM storage_metadata WHERE `key` = 'initialized'") suspend fun initialized(): MetadataEntity?
    @Query("DELETE FROM users") suspend fun clearUsers()
    @Query("DELETE FROM collections") suspend fun clearCollections()
    @Query("DELETE FROM scan_rows") suspend fun clearRows()
    @Query("DELETE FROM products") suspend fun clearProducts()
    @Query("DELETE FROM app_state") suspend fun clearState()
    @Insert suspend fun insertUsers(values: List<UserEntity>)
    @Insert suspend fun insertCollections(values: List<CollectionEntity>)
    @Insert suspend fun insertRows(values: List<RowEntity>)
    @Insert suspend fun insertProducts(values: List<ProductEntity>)
    @Insert suspend fun insertState(value: StateEntity)
    @Insert suspend fun insertMetadata(value: MetadataEntity)
}

@Database(
    entities = [UserEntity::class, CollectionEntity::class, RowEntity::class, ProductEntity::class, StateEntity::class, MetadataEntity::class],
    version = 2,
    exportSchema = true,
)
internal abstract class AppDatabase : RoomDatabase() {
    abstract fun appData(): AppDataDao
}

internal class RoomStorage(
    private val database: AppDatabase,
    private val legacy: LocalJsonStorage,
) {
    constructor(context: Context) : this(database(context), LocalJsonStorage(context.applicationContext))
    private val dao = database.appData()

    suspend fun <T> withLock(block: suspend () -> T): T = storageMutex.withLock {
        database.withTransaction {
            if (dao.initialized() == null) {
                val data = recoverLegacyReferences(legacy.readAllForBackup())
                validateBackupReferences(data)
                replaceAll(data)
                dao.insertMetadata(MetadataEntity("initialized", "1"))
            }
            block()
        }
    }

    suspend fun restore(data: StoredData) = storageMutex.withLock {
        database.withTransaction {
            replaceAll(data)
            if (dao.initialized() == null) dao.insertMetadata(MetadataEntity("initialized", "1"))
        }
    }

    suspend fun scanState(): StoredAppState = dao.state()?.value ?: StoredAppState()
    suspend fun collectionById(id: String): CollectionEntity? = dao.collectionById(id)
    suspend fun productByBarcode(barcode: String): Product? = dao.productByBarcode(barcode)?.value
    suspend fun rowByBarcode(collectionId: String, barcode: String): RowEntity? = dao.rowByBarcode(collectionId, barcode)
    suspend fun updateRow(row: RowEntity) = dao.updateRow(row)
    suspend fun updateCollection(collection: CollectionEntity) = dao.updateCollection(collection)
    suspend fun appendRow(row: ScanRow) = dao.insertRow(RowEntity(dao.nextRowPosition(), row))
    fun observeProducts() = dao.observeProducts()
    suspend fun productCount(): Int = dao.productCount()
    suspend fun readSummary(): StorageReadResult = StorageReadResult(StoredData(
        users = dao.users().map { it.value }, collections = dao.collections().map { it.value },
        rows = dao.rows().map { it.value }, products = emptyList(),
        appState = dao.state()?.value ?: StoredAppState(),
    ), emptyList())

    suspend fun readAll(): StorageReadResult = StorageReadResult(readAllForBackup(), emptyList())

    suspend fun readAllForBackup(): StoredData = StoredData(
        users = dao.users().map { it.value },
        collections = dao.collections().map { it.value },
        rows = dao.rows().map { it.value },
        products = dao.products().map { it.value },
        appState = dao.state()?.value ?: StoredAppState(),
    )

    suspend fun saveUsers(values: List<AppUser>) {
        dao.clearUsers()
        dao.insertUsers(values.mapIndexed { index, value -> UserEntity(index, value) })
    }
    suspend fun saveCollections(values: List<ScanCollection>) {
        dao.clearCollections()
        dao.insertCollections(values.mapIndexed { index, value -> CollectionEntity(index, value) })
    }
    suspend fun saveRows(values: List<ScanRow>) {
        dao.clearRows()
        dao.insertRows(values.mapIndexed { index, value -> RowEntity(index, value) })
    }
    suspend fun saveProducts(values: List<Product>) {
        dao.clearProducts()
        dao.insertProducts(values.mapIndexed { index, value -> ProductEntity(index, value) })
    }
    suspend fun saveAppState(value: StoredAppState) {
        dao.clearState()
        dao.insertState(StateEntity(value = value))
    }
    suspend fun replaceAll(data: StoredData) {
        saveUsers(data.users)
        saveCollections(data.collections)
        saveRows(data.rows)
        saveProducts(data.products)
        saveAppState(data.appState)
    }

    internal companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_collections_id` ON `collections` (`id`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_scan_rows_collectionId_barcode` ON `scan_rows` (`collectionId`, `barcode`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_products_barcode` ON `products` (`barcode`)")
            }
        }
        val storageMutex = Mutex()
        @Volatile var instance: AppDatabase? = null
        fun database(context: Context): AppDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, "skannlet.db")
                .addMigrations(MIGRATION_1_2).build().also { instance = it }
        }
    }
}

// An interrupted legacy deletion could leave rows behind after their collection disappeared.
// Keep those rows visible in a recovered collection instead of discarding them.
internal fun recoverLegacyReferences(data: StoredData): StoredData {
    val knownIds = data.collections.mapTo(mutableSetOf()) { it.id }
    val recovered = data.rows.filter { it.collectionId !in knownIds }
        .groupBy { it.collectionId }
        .map { (id, rows) ->
            val createdAt = rows.minOf { it.createdAt }
            ScanCollection(id = id, name = "Gjenopprettet prosjekt", createdAt = createdAt,
                updatedAt = rows.maxOf { it.createdAt })
        }
    val collections = data.collections + recovered
    return data.copy(collections = collections, appState = data.appState.copy(
        activeUserId = data.appState.activeUserId?.takeIf { id -> data.users.any { it.id == id } },
        activeCollectionId = data.appState.activeCollectionId?.takeIf { id -> collections.any { it.id == id } },
    ))
}
