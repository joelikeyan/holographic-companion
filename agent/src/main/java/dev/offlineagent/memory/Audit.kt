package dev.offlineagent.memory

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.flow.Flow

@Entity data class Session(
    @PrimaryKey val id: String,
    val started: Long,
    val scope: String,
    val encryptedObjective: ByteArray,
    val modelDigest: String,
    val state: String
)
@Entity data class Evidence(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionId: String,
    val timestamp: Long = System.currentTimeMillis(),
    val action: String,
    val target: String,
    val expected: String,
    val observed: String,
    val state: String,
    val retry: Boolean = false
)
@Entity data class Approval(
    @PrimaryKey val id: String,
    val sessionId: String,
    val timestamp: Long,
    val operation: String,
    val granted: Boolean
)
@Entity data class Workflow(@PrimaryKey val id: String, val encryptedObjective: ByteArray)
@Entity data class Rollback(
    @PrimaryKey val id: String,
    val original: String,
    val archived: String,
    val state: String
)
@Entity data class Probe(
    @PrimaryKey val digest: String,
    val label: String,
    val vision: Boolean,
    val elapsedMs: Long,
    val peakPssKb: Int,
    val thermalStatus: Int,
    val capacityBefore: Int,
    val capacityAfter: Int,
    val status: String,
    val validPlans: Int,
    val plansAttempted: Int,
    val targetHits: Int
)

@Dao
interface AuditDao {
    @Insert suspend fun addSession(session: Session)
    @Query("UPDATE Session SET state = :state WHERE id = :id") suspend fun sessionState(id: String, state: String)
    @Query("UPDATE Session SET state = 'interrupted' WHERE state = 'running' OR state = 'paused'")
    suspend fun markInterrupted()
    @Query("SELECT * FROM Session WHERE state = 'interrupted' ORDER BY started DESC LIMIT 1")
    fun checkpoint(): Flow<Session?>
    @Query("SELECT COUNT(*) FROM Evidence WHERE sessionId = :sessionId AND state = 'attempted'")
    suspend fun attempts(sessionId: String): Int
    @Query("UPDATE Session SET encryptedObjective = :encrypted WHERE id = :id")
    suspend fun reviseObjective(id: String, encrypted: ByteArray)
    @Insert suspend fun addEvidence(evidence: Evidence)
    @Insert suspend fun addApproval(approval: Approval)
    @Insert(onConflict = androidx.room.OnConflictStrategy.REPLACE) suspend fun saveWorkflow(workflow: Workflow)
    @Insert(onConflict = androidx.room.OnConflictStrategy.REPLACE) suspend fun rollback(record: Rollback)
    @Insert(onConflict = androidx.room.OnConflictStrategy.REPLACE) suspend fun saveProbe(probe: Probe)
    @Query("SELECT * FROM Probe ORDER BY elapsedMs") fun probes(): Flow<List<Probe>>
    @Query("SELECT * FROM Probe WHERE digest = :digest") suspend fun probe(digest: String): Probe?
    @Query("SELECT * FROM Workflow ORDER BY id") fun workflows(): Flow<List<Workflow>>
    @Query("DELETE FROM Workflow WHERE id = :id") suspend fun deleteWorkflow(id: String)
    @Query("SELECT * FROM Rollback WHERE state = 'available' OR state = 'pending' ORDER BY id")
    fun rollbacks(): Flow<List<Rollback>>
    @Query("SELECT * FROM Evidence ORDER BY id DESC LIMIT 1000") fun evidence(): Flow<List<Evidence>>
    @Query("SELECT * FROM Evidence ORDER BY id") suspend fun exportEvidence(): List<Evidence>
    @Query("DELETE FROM Evidence WHERE timestamp < :cutoff") suspend fun purgeEvidence(cutoff: Long)
    @Query("DELETE FROM Approval WHERE timestamp < :cutoff") suspend fun purgeApprovals(cutoff: Long)
    @Query("DELETE FROM Session WHERE started < :cutoff AND state != 'running' AND state != 'paused'")
    suspend fun purgeSessions(cutoff: Long)
}

@Database(entities = [Session::class, Evidence::class, Workflow::class, Approval::class, Rollback::class, Probe::class], version = 1)
abstract class AuditDatabase : RoomDatabase() {
    abstract fun audit(): AuditDao
    companion object {
        fun open(context: Context) =
            Room.databaseBuilder(context, AuditDatabase::class.java, "agent-audit.db").build()
    }
}

class Vault {
    private val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    @Synchronized private fun key(): SecretKey =
        (keyStore.getKey(ALIAS, null) as? SecretKey) ?: KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore"
        ).apply {
            init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build())
        }.generateKey()

    fun encrypt(value: String): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        return cipher.iv + cipher.doFinal(value.encodeToByteArray())
    }

    fun decrypt(value: ByteArray): String {
        require(value.size >= 28)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, value.copyOfRange(0, 12)))
        return cipher.doFinal(value.copyOfRange(12, value.size)).decodeToString()
    }

    companion object { private const val ALIAS = "offline-agent-records-v1" }
}
