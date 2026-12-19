/*
 * Copyright 2019 Jeremy Jamet / Kunzisoft.
 * Modified 2026 Lytso (replaced AndroidClearChroma with native Material 3 preference).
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
package com.kunzisoft.keepass.settings.preference

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.util.AttributeSet
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.annotation.ColorInt
import androidx.preference.DialogPreference
import androidx.preference.PreferenceViewHolder
import com.google.android.material.color.MaterialColors
import com.kunzisoft.keepass.R

class DialogColorPreference @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = R.attr.dialogPreferenceStyle,
    defStyleRes: Int = defStyleAttr
) : DialogPreference(context, attrs, defStyleAttr, defStyleRes) {

    @ColorInt
    var color: Int = DISABLE_COLOR
        set(value) {
            if (field != value) {
                field = value
                notifyChanged()
            }
        }

    override fun setSummary(summary: CharSequence?) {
        if (color == DISABLE_COLOR)
            super.setSummary("")
        else
            super.setSummary(summary)
    }

    override fun onBindViewHolder(holder: PreferenceViewHolder) {
        super.onBindViewHolder(holder)
        val widgetFrame = holder.findViewById(android.R.id.widget_frame) as? ViewGroup ?: return
        widgetFrame.removeAllViews()
        if (color != DISABLE_COLOR) {
            val size = TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, 26f, context.resources.displayMetrics
            ).toInt()
            val strokePx = TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, 1.5f, context.resources.displayMetrics
            ).toInt()
            val outline = MaterialColors.getColor(
                holder.itemView,
                com.google.android.material.R.attr.colorOutline,
                Color.GRAY
            )
            val dotColor = this@DialogColorPreference.color or 0xFF000000.toInt()
            val dot = View(context).apply {
                layoutParams = LinearLayout.LayoutParams(size, size)
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(dotColor)
                    setStroke(strokePx, outline)
                }
            }
            widgetFrame.visibility = View.VISIBLE
            widgetFrame.addView(dot)
        } else {
            widgetFrame.visibility = View.GONE
        }
    }

    override fun getDialogLayoutResource(): Int {
        return R.layout.fragment_color_picker
    }

    companion object {
        @ColorInt
        const val DISABLE_COLOR: Int = Color.TRANSPARENT
    }
}
