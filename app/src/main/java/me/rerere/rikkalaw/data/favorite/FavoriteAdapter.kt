package me.rerere.rikkalaw.data.favorite

import me.rerere.rikkalaw.data.db.entity.FavoriteEntity
import me.rerere.rikkalaw.data.model.FavoriteType

interface FavoriteAdapter<T> {
    val type: FavoriteType

    fun buildRefKey(target: T): String

    fun buildFavoriteEntity(
        target: T,
        existing: FavoriteEntity? = null,
        now: Long = System.currentTimeMillis()
    ): FavoriteEntity
}
