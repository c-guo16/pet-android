package com.example.pet_android.data.model

import androidx.annotation.DrawableRes
import androidx.compose.ui.graphics.Color
import com.example.pet_android.R

/**
 * Represents an AI Agent configuration.
 * Each agent has a unique ID, display name, emoji avatar, theme color,
 * and a drawable avatar resource used in chat UI.
 */
data class Agent(
    val agentId: String,
    val displayName: String,
    val emoji: String,
    val themeColor: Color,
    @DrawableRes val avatarRes: Int
) {
    companion object {
        val AYA = Agent(
            agentId = "aya",
            displayName = "丸山彩",
            emoji = "🎀",
            themeColor = Color(0xFFFF6B9D),
            avatarRes = R.drawable.avatar_aya
        )
        val CHISATO = Agent(
            agentId = "chisato",
            displayName = "白鹭千圣",
            emoji = "🦢",
            themeColor = Color(0xFFE8B4D8),
            avatarRes = R.drawable.avatar_chisato
        )
        val KASUMI = Agent(
            agentId = "kasumi",
            displayName = "户山香澄",
            emoji = "⭐",
            themeColor = Color(0xFFFFD700),
            avatarRes = R.drawable.avatar_kasumi
        )
        val THANOS = Agent(
            agentId = "thanos",
            displayName = "灭霸",
            emoji = "🟣",
            themeColor = Color(0xFF9B59B6),
            avatarRes = R.drawable.avatar_thanos
        )

        /** All available agents in display order. */
        val ALL = listOf(AYA, CHISATO, KASUMI, THANOS)

        /** Default agent to connect on startup. */
        val DEFAULT = AYA

        fun findById(agentId: String): Agent? = ALL.find { it.agentId == agentId }
    }
}
