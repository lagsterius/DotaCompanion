package com.dotacompanion.data.wiki

import com.dotacompanion.data.local.ApiCacheStore
import com.dotacompanion.data.local.CacheTtl
import com.dotacompanion.data.opendota.OpenDotaApi
import com.dotacompanion.data.opendota.OpenDotaReferenceCache
import com.dotacompanion.data.opendota.runCatchingApi
import com.dotacompanion.data.opendota.toGameItems
import com.dotacompanion.data.opendota.toHero
import com.dotacompanion.data.valve.Dota2DatafeedApi
import com.dotacompanion.data.valve.ValveNoteDto
import com.dotacompanion.domain.model.GameItem
import com.dotacompanion.domain.model.Hero
import com.dotacompanion.domain.model.HeroAbility
import com.dotacompanion.domain.model.LeaderboardEntry
import com.dotacompanion.domain.model.LeaderboardRegion
import com.dotacompanion.domain.model.PatchAbilityChange
import com.dotacompanion.domain.model.PatchEntityChange
import com.dotacompanion.domain.model.PatchHeroChange
import com.dotacompanion.domain.model.PatchIndexEntry
import com.dotacompanion.domain.model.PatchNoteLine
import com.dotacompanion.domain.model.PatchNotes
import com.dotacompanion.domain.model.PatchSection
import com.dotacompanion.domain.model.RegionLeaderboard
import com.dotacompanion.domain.repository.PreferencesRepository
import com.dotacompanion.domain.repository.WikiRepository
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

@Singleton
class WikiRepositoryImpl @Inject constructor(
    private val api: OpenDotaApi,
    private val valveApi: Dota2DatafeedApi,
    private val preferences: PreferencesRepository,
    private val cache: ApiCacheStore,
    private val referenceCache: OpenDotaReferenceCache,
) : WikiRepository {

    @Volatile private var heroesCache: List<Hero>? = null
    @Volatile private var itemsCache: List<GameItem>? = null
    @Volatile private var heroAbilityKeys: Map<String, List<String>>? = null
    @Volatile private var abilityDetails: Map<String, HeroAbility>? = null
    private val valveNameByLang = java.util.concurrent.ConcurrentHashMap<String, Map<Int, ValveNamed>>()
    private val leaderboardCache = java.util.concurrent.ConcurrentHashMap<LeaderboardRegion, RegionLeaderboard>()
    @Volatile private var proAvatarByName: Map<String, Pair<Long?, String?>>? = null

    private val cdn = "https://cdn.cloudflare.steamstatic.com"

    @Serializable
    private data class ValveNamed(
        val name: String,
        val displayName: String,
        val isItem: Boolean,
    )

    override suspend fun getHeroes(): Result<List<Hero>> = runCatchingApi {
        heroesCache?.let { return@runCatchingApi it }
        val key = "wiki_heroes:v1"
        val ser = ListSerializer(Hero.serializer())
        cache.getFresh(key, CacheTtl.HEROES_MS, ser)?.also {
            heroesCache = it
            return@runCatchingApi it
        }
        api.getHeroStats().map { it.toHero() }.also {
            heroesCache = it
            cache.put(key, it, ser)
        }
    }

    override suspend fun getHero(heroId: Int): Result<Hero> = runCatchingApi {
        val base = getHeroes().getOrThrow().first { it.id == heroId }
        val abilities = loadAbilitiesForHero(base.name)
        base.copy(abilities = abilities)
    }

    override suspend fun getItems(): Result<List<GameItem>> = runCatchingApi {
        itemsCache?.let { return@runCatchingApi it }
        val key = "wiki_items:v1"
        val ser = ListSerializer(GameItem.serializer())
        cache.getFresh(key, CacheTtl.ITEMS_MS, ser)?.also {
            itemsCache = it
            return@runCatchingApi it
        }
        api.getItemConstants().toGameItems()
            .filter { it.name.isNotBlank() && (it.cost != null || it.hint.isNotEmpty() || it.attributes.isNotEmpty() || it.abilities.isNotEmpty()) }
            .also {
                itemsCache = it
                cache.put(key, it, ser)
            }
    }

    override suspend fun getPatchIndex(): Result<List<PatchIndexEntry>> = runCatchingApi {
        val lang = valveLanguage()
        val key = "wiki_patches:$lang"
        val ser = ListSerializer(PatchIndexEntry.serializer())
        cache.getFresh(key, CacheTtl.PATCHES_MS, ser)?.let { return@runCatchingApi it }
        valveApi.getPatchList(lang).patches
            .mapNotNull { dto ->
                val version = dto.patchNumber ?: dto.patchName ?: return@mapNotNull null
                PatchIndexEntry(
                    patch = version,
                    version = version,
                    timestamp = dto.patchTimestamp,
                )
            }
            .sortedByDescending { it.timestamp ?: 0L }
            .also { cache.put(key, it, ser) }
    }

    override suspend fun getLeaderboard(
        region: LeaderboardRegion,
        forceRefresh: Boolean,
    ): Result<RegionLeaderboard> =
        runCatchingApi {
            val key = "wiki_leaderboard:v2:${region.apiId}"
            val ser = RegionLeaderboard.serializer()
            if (!forceRefresh) {
                leaderboardCache[region]?.let { return@runCatchingApi it }
                cache.getFresh(key, CacheTtl.LEADERBOARD_MS, ser)?.also {
                    leaderboardCache[region] = it
                    return@runCatchingApi it
                }
            }
            val avatars = proAvatarIndex()
            val raw = valveApi.getDivisionLeaderboard(region.apiId)
            RegionLeaderboard(
                region = region,
                updatedAt = raw.timePosted,
                entries = raw.leaderboard.mapNotNull { dto ->
                    val rank = dto.rank ?: return@mapNotNull null
                    val name = dto.name?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                    val hit = avatars[name.lowercase(Locale.US)]
                    LeaderboardEntry(
                        rank = rank,
                        name = name,
                        teamTag = dto.teamTag,
                        teamId = dto.teamId?.takeIf { it > 0 },
                        countryCode = dto.country?.uppercase(),
                        accountId = hit?.first,
                        avatarUrl = hit?.second,
                    )
                },
            ).also {
                leaderboardCache[region] = it
                cache.put(key, it, ser)
            }
        }

    private suspend fun proAvatarIndex(): Map<String, Pair<Long?, String?>> {
        proAvatarByName?.let { return it }
        val map = referenceCache.getProPlayers()
            .mapNotNull { p ->
                val name = p.name?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val avatar = p.avatarfull ?: p.avatar
                name.lowercase(Locale.US) to (p.accountId to avatar)
            }
            .toMap()
        if (map.isNotEmpty()) {
            proAvatarByName = map
        }
        return map
    }

    override suspend fun getPatchNotes(patch: String): Result<PatchNotes> = runCatchingApi {
        val lang = valveLanguage()
        val version = patch.replace('_', '.')
        val key = "wiki_patch_notes:v1:$lang:$version"
        val ser = PatchNotes.serializer()
        cache.getImmutable(key, ser)?.let { return@runCatchingApi it }
        val raw = valveApi.getPatchNotes(version, lang)
        val heroesById = getHeroes().getOrDefault(emptyList()).associateBy { it.id }
        val names = ensureValveNames(lang)

        val generalSections = raw.generalNotes.mapNotNull { section ->
            val notes = section.generic.mapNotNull { it.toLine() }
            if (notes.isEmpty() && section.title.isNullOrBlank()) return@mapNotNull null
            PatchSection(
                title = sanitizePatchHtml(section.title).ifBlank { "General" },
                notes = notes,
            )
        }

        val items = raw.items.map { dto ->
            resolveEntity(dto.abilityId, names, isItemHint = true).copy(
                notes = dto.abilityNotes.mapNotNull { it.toLine() },
            )
        }
        val neutralItems = raw.neutralItems.map { dto ->
            resolveEntity(dto.abilityId, names, isItemHint = true).copy(
                notes = dto.abilityNotes.mapNotNull { it.toLine() },
            )
        }
        val creeps = raw.neutralCreeps.map { creep ->
            PatchEntityChange(
                key = creep.name.orEmpty(),
                name = creep.localizedName ?: creep.name.orEmpty(),
                notes = creep.notes.mapNotNull { it.toLine() },
            )
        }
        val heroes = raw.heroes.map { heroDto ->
            val hero = heroDto.heroId?.let { heroesById[it] }
            val heroName = hero?.localizedName ?: "Hero ${heroDto.heroId}"
            val abilityChanges = heroDto.abilities.map { ab ->
                val named = ab.abilityId?.let { names[it] }
                PatchAbilityChange(
                    abilityId = ab.abilityId,
                    name = named?.displayName?.takeIf { it.isNotBlank() },
                    imageUrl = named?.name?.let { abilityImageUrl(it) },
                    notes = ab.abilityNotes.mapNotNull { it.toLine() },
                )
            }
            PatchHeroChange(
                key = hero?.name ?: heroDto.heroId?.toString().orEmpty(),
                heroId = heroDto.heroId,
                name = heroName,
                imageUrl = hero?.img,
                general = heroDto.heroNotes.mapNotNull { it.toLine() },
                talents = heroDto.talentNotes.mapNotNull { it.toLine() },
                abilities = abilityChanges,
            )
        }

        PatchNotes(
            patch = raw.patchNumber ?: version,
            version = raw.patchName ?: version,
            timestamp = raw.patchTimestamp,
            generalSections = generalSections,
            heroes = heroes,
            items = items,
            neutralItems = neutralItems,
            neutralCreeps = creeps,
        ).also { notes ->
            runCatching { cache.put(key, notes, ser, immutable = true) }
        }
    }

    private fun resolveEntity(
        abilityId: Int?,
        names: Map<Int, ValveNamed>,
        isItemHint: Boolean,
    ): PatchEntityChange {
        val named = abilityId?.let { names[it] }
        val key = named?.name ?: abilityId?.toString().orEmpty()
        val display = named?.displayName?.takeIf { it.isNotBlank() }
            ?: key.removePrefix("item_").replace('_', ' ')
        val image = when {
            named == null -> null
            named.isItem || isItemHint || key.startsWith("item_") -> itemImageUrl(key)
            else -> abilityImageUrl(key)
        }
        return PatchEntityChange(
            id = abilityId,
            key = key,
            name = display.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() },
            imageUrl = image,
        )
    }

    private suspend fun ensureValveNames(lang: String): Map<Int, ValveNamed> {
        valveNameByLang[lang]?.let { return it }
        val cacheKey = "wiki_valve_names:v1:$lang"
        val ser = MapSerializer(Int.serializer(), ValveNamed.serializer())
        cache.getFresh(cacheKey, CacheTtl.PATCHES_MS, ser)?.takeIf { it.isNotEmpty() }?.let {
            valveNameByLang[lang] = it
            return it
        }
        val items = runCatching { valveApi.getItemList(lang) }.getOrNull()
            ?.result?.data?.itemabilities.orEmpty()
        val abilities = runCatching { valveApi.getAbilityList(lang) }.getOrNull()
            ?.result?.data?.itemabilities.orEmpty()
        val map = LinkedHashMap<Int, ValveNamed>()
        abilities.forEach { entry ->
            val id = entry.id ?: return@forEach
            val name = entry.name ?: return@forEach
            map[id] = ValveNamed(
                name = name,
                displayName = entry.nameLoc?.takeIf { it.isNotBlank() }
                    ?: entry.nameEnglishLoc.orEmpty(),
                isItem = name.startsWith("item_"),
            )
        }
        // Item list overrides / fills item ids used in patch notes.
        items.forEach { entry ->
            val id = entry.id ?: return@forEach
            val name = entry.name ?: return@forEach
            map[id] = ValveNamed(
                name = name,
                displayName = entry.nameLoc?.takeIf { it.isNotBlank() }
                    ?: entry.nameEnglishLoc.orEmpty(),
                isItem = true,
            )
        }
        if (map.isNotEmpty()) {
            valveNameByLang[lang] = map
            runCatching { cache.put(cacheKey, map, ser) }
        }
        return map
    }

    private fun itemImageUrl(internalName: String): String {
        val key = internalName.removePrefix("item_")
        return "$cdn/apps/dota2/images/dota_react/items/$key.png"
    }

    private fun abilityImageUrl(internalName: String): String =
        "$cdn/apps/dota2/images/dota_react/abilities/$internalName.png"

    private fun ValveNoteDto.toLine(): PatchNoteLine? {
        val text = sanitizePatchHtml(note).takeIf { it.isNotBlank() } ?: return null
        return PatchNoteLine(
            text = text,
            indent = indentLevel ?: 1,
            info = sanitizePatchHtml(info).takeIf { it.isNotBlank() },
            aghanims = aghanims,
        )
    }

    /** Valve notes may include HTML spans/br; strip for consistent Compose rendering. */
    private fun sanitizePatchHtml(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        return raw
            .replace(Regex("""<\s*br\s*/?\s*>""", RegexOption.IGNORE_CASE), "\n")
            .replace(Regex("""</?\s*p\s*>""", RegexOption.IGNORE_CASE), "\n")
            .replace(Regex("""<[^>]+>"""), "")
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace(Regex("""[ \t]+\n"""), "\n")
            .replace(Regex("""\n{3,}"""), "\n\n")
            .trim()
    }

    private suspend fun valveLanguage(): String {
        return when (preferences.languageTag.first()) {
            "ru" -> "russian"
            "en" -> "english"
            else -> "english"
        }
    }

    private suspend fun loadAbilitiesForHero(heroInternalName: String): List<HeroAbility> {
        ensureAbilityCaches()
        val keys = heroAbilityKeys?.get(heroInternalName).orEmpty()
            .filter { !it.startsWith("generic_hidden") && !it.startsWith("special_bonus") }
        return keys.mapNotNull { key -> abilityDetails?.get(key) }
    }

    private suspend fun ensureAbilityCaches() {
        if (heroAbilityKeys != null && abilityDetails != null) return
        val keysSer = MapSerializer(String.serializer(), ListSerializer(String.serializer()))
        val detailsSer = MapSerializer(String.serializer(), HeroAbility.serializer())
        val cachedKeys = cache.getFresh("wiki_hero_ability_keys:v1", CacheTtl.HEROES_MS, keysSer)
        val cachedDetails = cache.getFresh("wiki_ability_details:v1", CacheTtl.HEROES_MS, detailsSer)
        if (cachedKeys != null && cachedDetails != null) {
            heroAbilityKeys = cachedKeys
            abilityDetails = cachedDetails
            return
        }
        val heroAbilitiesJson = api.getHeroAbilities()
        val abilitiesJson = api.getAbilities()
        val parsedKeys = heroAbilitiesJson.mapValues { (_, value) ->
            val obj = value as? JsonObject ?: return@mapValues emptyList()
            (obj["abilities"] as? JsonArray)
                ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
                .orEmpty()
        }
        val parsedDetails = abilitiesJson.mapNotNull { (key, value) ->
            val obj = value as? JsonObject ?: return@mapNotNull null
            val name = obj["dname"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val desc = obj["desc"]?.jsonPrimitive?.contentOrNull
            val img = obj["img"]?.jsonPrimitive?.contentOrNull?.let {
                if (it.startsWith("http")) it else cdn + it
            }
            key to HeroAbility(key = key, name = name, description = desc, img = img)
        }.toMap()
        heroAbilityKeys = parsedKeys
        abilityDetails = parsedDetails
        runCatching {
            cache.put("wiki_hero_ability_keys:v1", parsedKeys, keysSer)
            cache.put("wiki_ability_details:v1", parsedDetails, detailsSer)
        }
    }
}
