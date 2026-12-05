package com.dotacompanion.data.wiki

import com.dotacompanion.data.opendota.OpenDotaApi
import com.dotacompanion.data.opendota.runCatchingApi
import com.dotacompanion.data.opendota.toGameItems
import com.dotacompanion.data.opendota.toHero
import com.dotacompanion.domain.model.GameItem
import com.dotacompanion.domain.model.Hero
import com.dotacompanion.domain.model.HeroAbility
import com.dotacompanion.domain.model.PatchHeroChange
import com.dotacompanion.domain.model.PatchIndexEntry
import com.dotacompanion.domain.model.PatchItemChange
import com.dotacompanion.domain.model.PatchNotes
import com.dotacompanion.domain.repository.WikiRepository
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

@Singleton
class WikiRepositoryImpl @Inject constructor(
    private val api: OpenDotaApi,
) : WikiRepository {

    @Volatile private var heroesCache: List<Hero>? = null
    @Volatile private var itemsCache: List<GameItem>? = null
    @Volatile private var heroAbilityKeys: Map<String, List<String>>? = null
    @Volatile private var abilityDetails: Map<String, HeroAbility>? = null

    private val cdn = "https://cdn.cloudflare.steamstatic.com"

    override suspend fun getHeroes(): Result<List<Hero>> = runCatchingApi {
        heroesCache ?: api.getHeroStats().map { it.toHero() }.also { heroesCache = it }
    }

    override suspend fun getHero(heroId: Int): Result<Hero> = runCatchingApi {
        val base = getHeroes().getOrThrow().first { it.id == heroId }
        val abilities = loadAbilitiesForHero(base.name)
        base.copy(abilities = abilities)
    }

    override suspend fun getItems(): Result<List<GameItem>> = runCatchingApi {
        itemsCache ?: api.getItemConstants().toGameItems()
            .filter { !it.name.isBlank() && it.cost != null }
            .also { itemsCache = it }
    }

    override suspend fun getPatchIndex(): Result<List<PatchIndexEntry>> = runCatchingApi {
        parsePatchIndex(api.getPatchNotesIndex())
    }

    override suspend fun getPatchNotes(patch: String): Result<PatchNotes> = runCatchingApi {
        parsePatchNotes(patch, api.getPatchNotes(patch))
    }

    private suspend fun loadAbilitiesForHero(heroInternalName: String): List<HeroAbility> {
        ensureAbilityCaches()
        val keys = heroAbilityKeys?.get(heroInternalName).orEmpty()
            .filter { !it.startsWith("generic_hidden") && !it.startsWith("special_bonus") }
        return keys.mapNotNull { key -> abilityDetails?.get(key) }
    }

    private suspend fun ensureAbilityCaches() {
        if (heroAbilityKeys != null && abilityDetails != null) return
        val heroAbilitiesJson = api.getHeroAbilities()
        val abilitiesJson = api.getAbilities()
        heroAbilityKeys = heroAbilitiesJson.mapValues { (_, value) ->
            val obj = value as? JsonObject ?: return@mapValues emptyList()
            obj["abilities"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty()
        }
        abilityDetails = abilitiesJson.mapNotNull { (key, value) ->
            val obj = value as? JsonObject ?: return@mapNotNull null
            val name = obj["dname"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val desc = obj["desc"]?.jsonPrimitive?.contentOrNull
            val img = obj["img"]?.jsonPrimitive?.contentOrNull?.let {
                if (it.startsWith("http")) it else cdn + it
            }
            key to HeroAbility(key = key, name = name, description = desc, img = img)
        }.toMap()
    }

    private fun parsePatchIndex(element: kotlinx.serialization.json.JsonElement): List<PatchIndexEntry> {
        val root = element as? JsonObject ?: return emptyList()
        val patches = root["patches"]?.jsonArray
            ?: (element as? JsonArray)
            ?: return emptyList()
        return patches.mapNotNull { item ->
            val obj = item as? JsonObject ?: return@mapNotNull null
            PatchIndexEntry(
                patch = obj["patch"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null,
                version = obj["version"]?.jsonPrimitive?.contentOrNull,
                heroesChanged = obj["heroes_changed"]?.jsonPrimitive?.intOrNull,
                itemsChanged = obj["items_changed"]?.jsonPrimitive?.intOrNull,
            )
        }.asReversed()
    }

    private fun parsePatchNotes(patch: String, element: kotlinx.serialization.json.JsonElement): PatchNotes {
        val root = element as? JsonObject ?: return PatchNotes(patch = patch, version = patch)
        val general = root["general"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty()
        val heroes = root["heroes"]?.jsonArray?.mapNotNull { item ->
            val obj = item as? JsonObject ?: return@mapNotNull null
            PatchHeroChange(
                key = obj["key"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null,
                heroId = obj["hero_id"]?.jsonPrimitive?.intOrNull,
                name = obj["name"]?.jsonPrimitive?.contentOrNull,
                general = obj["general"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty(),
                talents = obj["talents"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty(),
            )
        }.orEmpty()
        val items = root["items"]?.jsonArray?.mapNotNull { item ->
            val obj = item as? JsonObject ?: return@mapNotNull null
            PatchItemChange(
                key = obj["key"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null,
                notes = obj["notes"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty(),
            )
        }.orEmpty()
        return PatchNotes(
            patch = root["patch"]?.jsonPrimitive?.contentOrNull ?: patch,
            version = root["version"]?.jsonPrimitive?.contentOrNull,
            general = general,
            heroes = heroes,
            items = items,
        )
    }
}
