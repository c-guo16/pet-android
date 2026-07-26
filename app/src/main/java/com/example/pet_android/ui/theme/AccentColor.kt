package com.example.pet_android.ui.theme

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * App-wide accent color, typically bound to the currently selected Agent's theme color.
 * It animates smoothly when the user switches between agents, so every element that
 * reads it (selected tab underline, send button, user bubble, focus border...) will
 * transition in sync.
 *
 * Default falls back to the AYA pink so previews / non-chat screens still render.
 */
val LocalAccentColor = compositionLocalOf { Color(0xFFFF6B9D) }
