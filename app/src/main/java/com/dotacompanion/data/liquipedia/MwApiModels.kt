package com.dotacompanion.data.liquipedia

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
internal data class MwHtmlParseResponse(val parse: MwHtmlParse? = null)

@Serializable
internal data class MwHtmlParse(val text: MwHtmlText? = null)

@Serializable
internal data class MwHtmlText(
    @SerialName("*") val html: String? = null,
)
