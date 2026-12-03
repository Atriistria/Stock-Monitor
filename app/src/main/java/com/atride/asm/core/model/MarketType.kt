package com.atride.asm.core.model

import androidx.compose.ui.graphics.Color
import kotlinx.serialization.Serializable

@Serializable
enum class MarketType(val displayName: String) {
    A_SHARE("A股"),
    HK_SHARE("港股"),
    US_SHARE("美股");

    /**
     * In A-share market, red represents price up, green represents down.
     * In US / Western markets, green represents price up, red represents down.
     */
    fun isRedUp(): Boolean = this == A_SHARE
}
