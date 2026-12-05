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
import kotlinx.serialization.json.JsonPrimitive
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
    @Volatile private var patchNotesRoot: JsonObject? = null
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
            .filter { it.name.isNotBlank() && (it.cost != null || it.hint.isNotEmpty()) }
            .also { itemsCache = it }
    }

    override suspend fun getPatchIndex(): Result<List<PatchIndexEntry>> = runCatchingApi {
        parsePatchIndex(loadPatchNotesRoot())
    }

    override suspend fun getPatchNotes(patch: String): Result<PatchNotes> = runCatchingApi {
        parsePatchNotes(patch, loadPatchNotesRoot())
    }

    private suspend fun loadPatchNotesRoot(): JsonObject {
        patchNotesRoot?.let { return it }
        val loaded = api.getPatchNotesConstants()
        patchNotesRoot = loaded
        return loaded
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
            (obj["abilities"] as? JsonArray)
                ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
                .orEmpty()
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

    private fun parsePatchIndex(root: JsonObject): List<PatchIndexEntry> {
        return root.entries.mapNotNull { (key, value) ->
            val obj = value as? JsonObject ?: return@mapNotNull null
            val heroesObj = obj["heroes"] as? JsonObject
            val itemsObj = obj["items"] as? JsonObject
            PatchIndexEntry(
                patch = key,
                version = key.replace('_', '.'),
                heroesChanged = heroesObj?.size,
                itemsChanged = itemsObj?.size,
            )
        }.sortedWith(
            compareByDescending { entry ->
                Regex("""\d+""").findAll(entry.patch)
                    .map { it.value.padStart(4, '0') }
                    .joinToString(".")
            },
        )
    }

    private fun parsePatchNotes(patch: String, root: JsonObject): PatchNotes {
        val obj = root[patch] as? JsonObject
            ?: return PatchNotes(patch = patch, version = patch.replace('_', '.'))
        val general = (obj["general"] as? JsonArray)
            ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
            .orEmpty()
        val heroes = (obj["heroes"] as? JsonObject)?.entries?.map { (heroKey, heroVal) ->
            when (heroVal) {
                is JsonObject -> {
                    val generalNotes = mutableListOf<String>()
                    val talents = mutableListOf<String>()
                    heroVal.forEach { (k, v) ->
                        val notes = stringList(v)
                        when (k) {
                            "talents" -> talents += notes
                            "general" -> generalNotes += notes
                            else -> generalNotes += notes.map { "$k: $it" }
                        }
                    }
                    PatchHeroChange(
                        key = heroKey,
                        heroId = null,
                        name = heroKey.replaceFirstChar { it.titlecase() },
                        general = generalNotes,
                        talents = talents,
                    )
                }
                is JsonArray -> PatchHeroChange(
                    key = heroKey,
                    heroId = null,
                    name = heroKey.replaceFirstChar { it.titlecase() },
                    general = stringList(heroVal),
                )
                else -> PatchHeroChange(
                    key = heroKey,
                    heroId = null,
                    name = heroKey,
                    general = emptyList(),
                )
            }
        }.orEmpty()
        val items = (obj["items"] as? JsonObject)?.entries?.map { (itemKey, itemVal) ->
            PatchItemChange(key = itemKey, notes = stringList(itemVal))
        }.orEmpty()
        return PatchNotes(
            patch = patch,
            version = patch.replace('_', '.'),
            general = general,
            heroes = heroes,
            items = items,
        )
    }

    private fun stringList(element: kotlinx.serialization.json.JsonElement): List<String> = when (element) {
        is JsonArray -> element.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
        is JsonPrimitive -> listOfNotNull(element.contentOrNull)
        is JsonObject -> element.values.flatMap { stringList(it) }
        else -> emptyList()
    }

}
