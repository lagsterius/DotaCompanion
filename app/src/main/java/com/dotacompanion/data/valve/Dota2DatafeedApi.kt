package com.dotacompanion.data.valve

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import retrofit2.http.GET
import retrofit2.http.Query

interface Dota2DatafeedApi {
    @GET("datafeed/patchnoteslist")
    suspend fun getPatchList(
        @Query("language") language: String = "english",
    ): ValvePatchListResponse

    @GET("datafeed/patchnotes")
    suspend fun getPatchNotes(
        @Query("version") version: String,
        @Query("language") language: String = "english",
    ): ValvePatchNotesResponse

    @GET("datafeed/itemlist")
    suspend fun getItemList(
        @Query("language") language: String = "english",
    ): ValveNamedListResponse

    @GET("datafeed/abilitylist")
    suspend fun getAbilityList(
        @Query("language") language: String = "english",
    ): ValveNamedListResponse

    @GET("webapi/ILeaderboard/GetDivisionLeaderboard/v0001")
    suspend fun getDivisionLeaderboard(
        @Query("division") division: String,
        @Query("leaderboard") leaderboard: Int = 0,
    ): ValveLeaderboardResponse
}

@Serializable
data class ValveLeaderboardResponse(
    @SerialName("time_posted") val timePosted: Long? = null,
    @SerialName("next_scheduled_post_time") val nextScheduledPostTime: Long? = null,
    @SerialName("server_time") val serverTime: Long? = null,
    val leaderboard: List<ValveLeaderboardEntryDto> = emptyList(),
)

@Serializable
data class ValveLeaderboardEntryDto(
    val rank: Int? = null,
    val name: String? = null,
    @SerialName("team_id") val teamId: Long? = null,
    @SerialName("team_tag") val teamTag: String? = null,
    val country: String? = null,
)

@Serializable
data class ValvePatchListResponse(
    val patches: List<ValvePatchIndexDto> = emptyList(),
    val success: Boolean? = null,
)

@Serializable
data class ValvePatchIndexDto(
    @SerialName("patch_number") val patchNumber: String? = null,
    @SerialName("patch_name") val patchName: String? = null,
    @SerialName("patch_timestamp") val patchTimestamp: Long? = null,
)

@Serializable
data class ValvePatchNotesResponse(
    @SerialName("patch_number") val patchNumber: String? = null,
    @SerialName("patch_name") val patchName: String? = null,
    @SerialName("patch_timestamp") val patchTimestamp: Long? = null,
    @SerialName("general_notes") val generalNotes: List<ValveGeneralSectionDto> = emptyList(),
    val items: List<ValveItemChangeDto> = emptyList(),
    @SerialName("neutral_items") val neutralItems: List<ValveItemChangeDto> = emptyList(),
    val heroes: List<ValveHeroChangeDto> = emptyList(),
    @SerialName("neutral_creeps") val neutralCreeps: List<ValveCreepChangeDto> = emptyList(),
    val success: Boolean? = null,
)

@Serializable
data class ValveGeneralSectionDto(
    val title: String? = null,
    val generic: List<ValveNoteDto> = emptyList(),
)

@Serializable
data class ValveNoteDto(
    @SerialName("indent_level") val indentLevel: Int? = null,
    val note: String? = null,
    val info: String? = null,
    val aghanims: String? = null,
)

@Serializable
data class ValveItemChangeDto(
    @SerialName("ability_id") val abilityId: Int? = null,
    @SerialName("ability_notes") val abilityNotes: List<ValveNoteDto> = emptyList(),
)

@Serializable
data class ValveHeroChangeDto(
    @SerialName("hero_id") val heroId: Int? = null,
    @SerialName("hero_notes") val heroNotes: List<ValveNoteDto> = emptyList(),
    val abilities: List<ValveHeroAbilityDto> = emptyList(),
    @SerialName("talent_notes") val talentNotes: List<ValveNoteDto> = emptyList(),
)

@Serializable
data class ValveHeroAbilityDto(
    @SerialName("ability_id") val abilityId: Int? = null,
    @SerialName("ability_notes") val abilityNotes: List<ValveNoteDto> = emptyList(),
)

@Serializable
data class ValveCreepChangeDto(
    val name: String? = null,
    @SerialName("localized_name") val localizedName: String? = null,
    @SerialName("neutral_creep_notes") val notes: List<ValveNoteDto> = emptyList(),
)

@Serializable
data class ValveNamedListResponse(
    val result: ValveNamedListResult? = null,
)

@Serializable
data class ValveNamedListResult(
    val data: ValveNamedListData? = null,
)

@Serializable
data class ValveNamedListData(
    val itemabilities: List<ValveNamedEntryDto> = emptyList(),
)

@Serializable
data class ValveNamedEntryDto(
    val id: Int? = null,
    val name: String? = null,
    @SerialName("name_loc") val nameLoc: String? = null,
    @SerialName("name_english_loc") val nameEnglishLoc: String? = null,
)
