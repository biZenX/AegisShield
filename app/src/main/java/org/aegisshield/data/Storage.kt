package org.aegisshield.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.datastore.core.CorruptionException
import androidx.datastore.core.DataStore
import androidx.datastore.core.Serializer
import androidx.datastore.dataStore
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.google.protobuf.InvalidProtocolBufferException
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.io.InputStream
import java.io.OutputStream
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory

@Entity(tableName = "rules")
data class DomainRule(@PrimaryKey val domain: String)

@Entity(tableName = "custom_filters", primaryKeys = ["kind", "value"])
data class CustomFilter(val kind: String, val value: String)

@Entity(tableName = "events")
data class ShieldEvent(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val kind: String,
    val detail: String,
    val createdAt: Long = System.currentTimeMillis(),
)

@Dao
interface ShieldDao {
    @Query("SELECT domain FROM rules ORDER BY domain") fun rules(): Flow<List<String>>
    @Query("SELECT domain FROM rules") suspend fun ruleList(): List<String>
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun addRule(rule: DomainRule)
    @Query("DELETE FROM rules WHERE domain = :domain") suspend fun removeRule(domain: String)
    @Query("SELECT * FROM custom_filters ORDER BY kind, value") fun filters(): Flow<List<CustomFilter>>
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun addFilter(filter: CustomFilter)
    @Query("DELETE FROM custom_filters WHERE kind = :kind AND value = :value") suspend fun removeFilter(kind: String, value: String)
    @Query("SELECT COUNT(*) FROM events WHERE kind = 'blocked'") fun blockedTotal(): Flow<Long>
    @Insert suspend fun addEvent(event: ShieldEvent)
    @Query("SELECT COUNT(*) FROM events WHERE kind = :kind AND (:kind != 'flagged' OR detail != '')") fun count(kind: String): Flow<Int>
    @Query("SELECT * FROM events ORDER BY id DESC LIMIT 100") fun events(): Flow<List<ShieldEvent>>
}

@Database(entities = [DomainRule::class, CustomFilter::class, ShieldEvent::class], version = 2, exportSchema = false)
abstract class ShieldDatabase : RoomDatabase() { abstract fun dao(): ShieldDao }

object SettingsSerializer : Serializer<ShieldSettings> {
    override val defaultValue: ShieldSettings = ShieldSettings.getDefaultInstance()
    override suspend fun readFrom(input: InputStream): ShieldSettings = try {
        ShieldSettings.parseFrom(input)
    } catch (error: InvalidProtocolBufferException) {
        throw CorruptionException("Invalid settings", error)
    }
    override suspend fun writeTo(t: ShieldSettings, output: OutputStream) = t.writeTo(output)
}

val Context.shieldSettings: DataStore<ShieldSettings> by dataStore(
    fileName = "shield_settings.pb", serializer = SettingsSerializer,
)

private object DatabaseKey {
    fun get(context: Context): ByteArray {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val alias = "aegis_database_key"
        val key = (store.getKey(alias, null) as? SecretKey) ?: KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore",
        ).apply {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build())
        }.generateKey()
        val prefs = context.getSharedPreferences("database_key", Context.MODE_PRIVATE)
        val saved = prefs.getString("wrapped", null)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        if (saved != null) {
            val bytes = Base64.decode(saved, Base64.NO_WRAP)
            require(bytes.size > 12)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, bytes.copyOfRange(0, 12)))
            return cipher.doFinal(bytes.copyOfRange(12, bytes.size))
        }
        val password = ByteArray(32).also { SecureRandom().nextBytes(it) }
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val wrapped = cipher.iv + cipher.doFinal(password)
        check(prefs.edit().putString("wrapped", Base64.encodeToString(wrapped, Base64.NO_WRAP)).commit())
        return password
    }
}

@Module
@InstallIn(SingletonComponent::class)
object StorageModule {
    @Provides @Singleton fun database(@ApplicationContext context: Context): ShieldDatabase {
        System.loadLibrary("sqlcipher")
        val migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS custom_filters (kind TEXT NOT NULL, value TEXT NOT NULL, PRIMARY KEY(kind, value))")
            }
        }
        return Room.databaseBuilder(context, ShieldDatabase::class.java, "shield.db")
            .openHelperFactory(SupportOpenHelperFactory(DatabaseKey.get(context))).addMigrations(migration).build()
    }
    @Provides fun dao(database: ShieldDatabase): ShieldDao = database.dao()
    @Provides @Singleton fun settings(@ApplicationContext context: Context): DataStore<ShieldSettings> = context.shieldSettings
}
