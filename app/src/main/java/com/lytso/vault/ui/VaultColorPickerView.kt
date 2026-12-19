/*
 * Copyright 2026 Lytso.
 *
 * This file is part of LytsoVault.
 *
 * LytsoVault is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package com.lytso.vault.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.ColorInt
import com.google.android.material.card.MaterialCardView
import com.google.android.material.color.MaterialColors
import com.google.android.material.slider.Slider
import java.util.Locale

/**
 * Pure-Kotlin Material 3 RGB color picker with live preview swatch, hex indicator,
 * and curated quick-pick palette dots. Replaces AndroidClearChroma with zero extra dependencies.
 */
class VaultColorPickerView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : LinearLayout(context, attrs, defStyleAttr) {

    private val previewCard: MaterialCardView
    private val previewFill: View
    private val hexText: TextView
    private val rgbText: TextView
    private val sliderR: Slider
    private val sliderG: Slider
    private val sliderB: Slider
    private val swatchViews = mutableListOf<Pair<Int, View>>()

    private var updatingInternal = false
    private var colorChangedListener: ((Int) -> Unit)? = null

    @ColorInt
    var currentColor: Int = Color.parseColor("#22D3EE")
        set(value) {
            val opaque = value or 0xFF000000.toInt()
            field = opaque
            syncUiToColor(opaque)
        }

    init {
        orientation = VERTICAL
        val padH = dp(20)
        val padV = dp(16)
        setPadding(padH, dp(56), padH, padV)

        val onSurface = MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurface, Color.WHITE)
        val onSurfaceVariant = MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurfaceVariant, Color.LTGRAY)
        val outline = MaterialColors.getColor(this, com.google.android.material.R.attr.colorOutline, Color.GRAY)

        // Header: rounded live preview + hex readout
        val header = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(18)
            }
        }

        previewFill = View(context)
        previewCard = MaterialCardView(context).apply {
            layoutParams = LayoutParams(dp(56), dp(56)).apply {
                marginEnd = dp(16)
            }
            radius = dp(16).toFloat()
            cardElevation = 0f
            strokeWidth = dp(1)
            strokeColor = outline
            addView(previewFill, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        }

        val readout = LinearLayout(context).apply {
            orientation = VERTICAL
            layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
        }
        hexText = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            setTextColor(onSurface)
        }
        rgbText = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.MONOSPACE
            setTextColor(onSurfaceVariant)
        }
        readout.addView(hexText)
        readout.addView(rgbText)
        header.addView(previewCard)
        header.addView(readout)
        addView(header)

        // Quick curated palette dots
        val paletteRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(14)
            }
        }
        QUICK_PALETTE.forEachIndexed { idx, color ->
            val dot = View(context).apply {
                layoutParams = LayoutParams(dp(30), dp(30)).apply {
                    if (idx < QUICK_PALETTE.lastIndex) marginEnd = dp(8)
                }
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    currentColor = color
                    colorChangedListener?.invoke(currentColor)
                }
            }
            swatchViews.add(color to dot)
            paletteRow.addView(dot)
        }
        addView(paletteRow)

        // R / G / B Material sliders
        sliderR = createChannelSlider("R", Color.parseColor("#F43F5E"), onSurfaceVariant)
        sliderG = createChannelSlider("G", Color.parseColor("#10B981"), onSurfaceVariant)
        sliderB = createChannelSlider("B", Color.parseColor("#38BDF8"), onSurfaceVariant)

        val sliderListener = Slider.OnChangeListener { _, _, fromUser ->
            if (!fromUser || updatingInternal) return@OnChangeListener
            val next = Color.rgb(
                sliderR.value.toInt(),
                sliderG.value.toInt(),
                sliderB.value.toInt()
            )
            currentColor = next
            colorChangedListener?.invoke(next)
        }
        sliderR.addOnChangeListener(sliderListener)
        sliderG.addOnChangeListener(sliderListener)
        sliderB.addOnChangeListener(sliderListener)

        syncUiToColor(currentColor)
    }

    private fun createChannelSlider(label: String, tint: Int, labelColor: Int): Slider {
        val row = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(2)
                bottomMargin = dp(2)
            }
        }
        val tag = TextView(context).apply {
            text = label
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            setTextColor(labelColor)
            gravity = Gravity.CENTER
            layoutParams = LayoutParams(dp(22), LayoutParams.WRAP_CONTENT)
        }
        val slider = Slider(context).apply {
            valueFrom = 0f
            valueTo = 255f
            stepSize = 1f
            layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
            thumbTintList = ColorStateList.valueOf(tint)
            trackActiveTintList = ColorStateList.valueOf(tint)
            trackInactiveTintList = ColorStateList.valueOf((tint and 0x00FFFFFF) or 0x33000000)
        }
        row.addView(tag)
        row.addView(slider)
        addView(row)
        return slider
    }

    private fun syncUiToColor(@ColorInt color: Int) {
        updatingInternal = true
        val r = Color.red(color)
        val g = Color.green(color)
        val b = Color.blue(color)
        previewFill.setBackgroundColor(color)
        hexText.text = formatHex(color)
        rgbText.text = String.format(Locale.US, "RGB  %d · %d · %d", r, g, b)
        sliderR.value = r.toFloat()
        sliderG.value = g.toFloat()
        sliderB.value = b.toFloat()

        val selectedStrokeColor = MaterialColors.getColor(
            this,
            com.google.android.material.R.attr.colorOnSurface,
            Color.WHITE
        )
        swatchViews.forEach { (swatchColor, view) ->
            val selected = (swatchColor or 0xFF000000.toInt()) == color
            view.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(swatchColor)
                if (selected) {
                    setStroke(dp(3), selectedStrokeColor)
                } else {
                    setStroke(dp(1), 0x33FFFFFF)
                }
            }
        }
        updatingInternal = false
    }

    fun setOnColorChangedListener(listener: ((Int) -> Unit)?) {
        colorChangedListener = listener
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            resources.displayMetrics
        ).toInt()

    companion object {
        private val QUICK_PALETTE = listOf(
            Color.parseColor("#22D3EE"),
            Color.parseColor("#10B981"),
            Color.parseColor("#A78BFA"),
            Color.parseColor("#F43F5E"),
            Color.parseColor("#F59E0B"),
            Color.parseColor("#38BDF8"),
            Color.parseColor("#64748B"),
            Color.parseColor("#F1F5F9")
        )

        fun formatHex(@ColorInt color: Int): String =
            String.format(Locale.US, "#%06X", 0xFFFFFF and color)
    }
}
