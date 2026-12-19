/*
 * Copyright 2019 Jeremy Jamet / Kunzisoft.
 * Modified 2026 Lytso (LytsoVault exclusive paired Material 3 theme engine).
 *
 * This file is part of LytsoVault.
 *
 *  LytsoVault is free software: you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation, either version 3 of the License, or
 *  (at your option) any later version.
 *
 *  LytsoVault is distributed in the hope that it will be useful,
 *  but WITHOUT ANY WARRANTY; without even the implied warranty of
 *  MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *  GNU General Public License for more details.
 *
 *  You should have received a copy of the GNU General Public License
 *  along with LytsoVault.  If not, see <http://www.gnu.org/licenses/>.
 */
package com.kunzisoft.keepass.activities.stylish

import android.content.Context
import android.content.res.Configuration
import android.util.Log
import androidx.annotation.StyleRes
import com.google.android.material.color.DynamicColors
import com.kunzisoft.keepass.R
import com.kunzisoft.keepass.settings.PreferencesUtil

/**
 * Provides theme resolution and light/dark pairing for LytsoVault's exclusive Material 3 themes.
 */
object Stylish {

    private var themeString: String? = null

    fun load(context: Context) {
        Log.d(Stylish::class.java.name, "Attaching to " + context.packageName)
        try {
            themeString = PreferencesUtil.getStyle(context)
        } catch (e: Exception) {
            Log.e("Stylish", "Unable to get preference style", e)
        }
    }

    fun retrieveEquivalentSystemStyle(context: Context, styleString: String?): String {
        val systemNightMode = when (PreferencesUtil.getStyleBrightness(context)) {
            context.getString(R.string.list_style_brightness_light) -> false
            context.getString(R.string.list_style_brightness_night) -> true
            else -> {
                when (context.resources.configuration.uiMode.and(Configuration.UI_MODE_NIGHT_MASK)) {
                    Configuration.UI_MODE_NIGHT_YES -> true
                    else -> false
                }
            }
        }
        return if (systemNightMode) {
            retrieveEquivalentNightStyle(
                context,
                styleString ?: context.getString(R.string.list_style_name_obsidian_cyan)
            )
        } else {
            retrieveEquivalentLightStyle(
                context,
                styleString ?: context.getString(R.string.list_style_name_arctic_glass)
            )
        }
    }

    fun retrieveEquivalentLightStyle(context: Context, styleString: String): String {
        return when (styleString) {
            context.getString(R.string.list_style_name_dynamic_night),
            context.getString(R.string.list_style_name_dynamic_light) -> context.getString(R.string.list_style_name_dynamic_light)
            context.getString(R.string.list_style_name_obsidian_cyan),
            context.getString(R.string.list_style_name_arctic_glass) -> context.getString(R.string.list_style_name_arctic_glass)
            context.getString(R.string.list_style_name_midnight_violet),
            context.getString(R.string.list_style_name_soft_lavender) -> context.getString(R.string.list_style_name_soft_lavender)
            context.getString(R.string.list_style_name_emerald_vault),
            context.getString(R.string.list_style_name_nordic_mint) -> context.getString(R.string.list_style_name_nordic_mint)
            context.getString(R.string.list_style_name_crimson_carbon),
            context.getString(R.string.list_style_name_rose_stone) -> context.getString(R.string.list_style_name_rose_stone)
            context.getString(R.string.list_style_name_solar_amber),
            context.getString(R.string.list_style_name_warm_sand) -> context.getString(R.string.list_style_name_warm_sand)
            // Legacy KeePassDX theme IDs gracefully migrate to default LytsoVault pair
            else -> context.getString(R.string.list_style_name_arctic_glass)
        }
    }

    private fun retrieveEquivalentNightStyle(context: Context, styleString: String): String {
        return when (styleString) {
            context.getString(R.string.list_style_name_dynamic_light),
            context.getString(R.string.list_style_name_dynamic_night) -> context.getString(R.string.list_style_name_dynamic_night)
            context.getString(R.string.list_style_name_arctic_glass),
            context.getString(R.string.list_style_name_obsidian_cyan) -> context.getString(R.string.list_style_name_obsidian_cyan)
            context.getString(R.string.list_style_name_soft_lavender),
            context.getString(R.string.list_style_name_midnight_violet) -> context.getString(R.string.list_style_name_midnight_violet)
            context.getString(R.string.list_style_name_nordic_mint),
            context.getString(R.string.list_style_name_emerald_vault) -> context.getString(R.string.list_style_name_emerald_vault)
            context.getString(R.string.list_style_name_rose_stone),
            context.getString(R.string.list_style_name_crimson_carbon) -> context.getString(R.string.list_style_name_crimson_carbon)
            context.getString(R.string.list_style_name_warm_sand),
            context.getString(R.string.list_style_name_solar_amber) -> context.getString(R.string.list_style_name_solar_amber)
            else -> context.getString(R.string.list_style_name_obsidian_cyan)
        }
    }

    fun defaultStyle(context: Context): String {
        return context.getString(R.string.list_style_name_arctic_glass)
    }

    fun assignStyle(context: Context, styleString: String) {
        PreferencesUtil.setStyle(context, styleString)
    }

    fun isDynamic(context: Context): Boolean {
        return DynamicColors.isDynamicColorAvailable() && (
            themeString == context.getString(R.string.list_style_name_dynamic_night) ||
                themeString == context.getString(R.string.list_style_name_dynamic_light)
            )
    }

    @StyleRes
    fun getThemeId(context: Context): Int {
        return when (retrieveEquivalentSystemStyle(context, themeString)) {
            context.getString(R.string.list_style_name_obsidian_cyan) -> R.style.LytsoStyle_ObsidianCyan
            context.getString(R.string.list_style_name_arctic_glass) -> R.style.LytsoStyle_ArcticGlass
            context.getString(R.string.list_style_name_midnight_violet) -> R.style.LytsoStyle_MidnightViolet
            context.getString(R.string.list_style_name_soft_lavender) -> R.style.LytsoStyle_SoftLavender
            context.getString(R.string.list_style_name_emerald_vault) -> R.style.LytsoStyle_EmeraldVault
            context.getString(R.string.list_style_name_nordic_mint) -> R.style.LytsoStyle_NordicMint
            context.getString(R.string.list_style_name_crimson_carbon) -> R.style.LytsoStyle_CrimsonCarbon
            context.getString(R.string.list_style_name_rose_stone) -> R.style.LytsoStyle_RoseStone
            context.getString(R.string.list_style_name_solar_amber) -> R.style.LytsoStyle_SolarAmber
            context.getString(R.string.list_style_name_warm_sand) -> R.style.LytsoStyle_WarmSand
            context.getString(R.string.list_style_name_dynamic_light) -> R.style.KeepassDXStyle_Light_Dynamic
            context.getString(R.string.list_style_name_dynamic_night) -> R.style.KeepassDXStyle_Night_Dynamic
            else -> R.style.LytsoStyle_ObsidianCyan
        }
    }
}
