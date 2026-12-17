package me.rerere.rikkalaw.data.repository

import kotlinx.coroutines.flow.Flow
import me.rerere.rikkalaw.data.db.dao.SshHostDao
import me.rerere.rikkalaw.data.db.entity.SshHostEntity

class SshHostRepository(private val dao: SshHostDao) {
    suspend fun getAll(): List<SshHostEntity> = dao.getAll()
    suspend fun getByName(name: String): SshHostEntity? = dao.getByName(name)

    /** The observation stream of the host list is used by the running instance page (additions, deletions and changes are reflected immediately). */
    fun listFlow(): Flow<List<SshHostEntity>> = dao.listFlow()

    suspend fun upsert(host: SshHostEntity) = dao.upsert(host)
    suspend fun deleteByName(name: String) = dao.deleteByName(name)
}
