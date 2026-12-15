package com.atride.asm.core.model

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable

@Immutable
@Serializable
data class AnalysisMessage(
    val id: String,
    val isFromUser: Boolean,
    val content: String,
    val timestamp: String,
    val stockSymbol: String? = null,
    val structuredFacts: List<String> = emptyList(),
    val evidenceSourceTime: String = "",
    val uncertaintyNote: String? = null
)
