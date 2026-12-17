package me.rerere.rikkalaw.data.db.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow
import me.rerere.rikkalaw.data.db.entity.SshHostEntity

@Dao
interface SshHostDao {
    @Query("SELECT * FROM ssh_hosts ORDER BY name ASC")
    suspend fun getAll(): List<SshHostEntity>

    /**
     * The running instance page must be refreshed in real time as the host is added, deleted, or modified; without this flow, the SSH instance list can only be updated when the page is re-entered.
     * Only the query is added, the table structure is not changed, so no migration is required.
     */
    @Query("SELECT * FROM ssh_hosts ORDER BY name ASC")
    fun listFlow(): Flow<List<SshHostEntity>>

    @Query("SELECT * FROM ssh_hosts WHERE name = :name LIMIT 1")
    suspend fun getByName(name: String): SshHostEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(host: SshHostEntity)

    @Delete
    suspend fun delete(host: SshHostEntity)

    @Query("DELETE FROM ssh_hosts WHERE name = :name")
    suspend fun deleteByName(name: String)
}
