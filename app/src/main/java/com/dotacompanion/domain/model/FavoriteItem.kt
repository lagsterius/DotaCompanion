package com.dotacompanion.domain.model

enum class FavoriteType(val prefix: String) {
    TEAM("team"),
    PLAYER("player"),
    TOURNAMENT("tournament"),
    HERO("hero");

    companion object {
        fun fromKey(key: String): FavoriteType? =
            entries.firstOrNull { key.startsWith("${it.prefix}:") }
    }
}

data class FavoriteRef(
    val type: FavoriteType,
    val id: String,
) {
    val storageKey: String get() = "${type.prefix}:$id"

    companion object {
        fun parse(raw: String): FavoriteRef? {
            val type = FavoriteType.fromKey(raw) ?: return null
            val id = raw.substringAfter(':', missingDelimiterValue = "").ifBlank { return null }
            return FavoriteRef(type, id)
        }

        fun team(id: Long) = FavoriteRef(FavoriteType.TEAM, id.toString())
        fun player(id: Long) = FavoriteRef(FavoriteType.PLAYER, id.toString())
        fun tournament(id: String) = FavoriteRef(FavoriteType.TOURNAMENT, id)
        fun hero(id: Int) = FavoriteRef(FavoriteType.HERO, id.toString())
    }
}
