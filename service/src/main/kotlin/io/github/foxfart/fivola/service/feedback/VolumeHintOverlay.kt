// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.service.feedback

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.ColorInt
import androidx.annotation.ColorRes
import androidx.core.content.ContextCompat
import io.github.foxfart.fivola.service.R
import io.github.foxfart.fivola.service.settings.HintColors

/**
 * Non-interactive pill at the top of the screen while the volume changes: speaker icon, speaker or
 * group name, volume and a thin bar. Uses an accessibility overlay window, which needs
 * no extra permission because the accessibility service already runs. It is a polite live region,
 * so TalkBack reads the new volume instead of relying on the picture.
 */
class VolumeHintOverlay(private val service: AccessibilityService) {

    private val windowManager = service.getSystemService(WindowManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private val density = service.resources.displayMetrics.density
    private var views: Views? = null
    private val hide = Runnable { remove() }

    /** Resolves the hint's colours for light or dark, whatever the device itself is set to. */
    private var colorContext: Context = service

    private class Views(
        val dark: Boolean,
        val root: LinearLayout,
        val icon: ImageView,
        val name: TextView,
        val detail: TextView,
        val maximum: TextView,
        val value: TextView,
        val track: LinearLayout,
        val bar: View,
    )

    /** Shows [level] (0..100) of [targetName]; [atLimit] marks the maximum volume. */
    fun show(targetName: String, level: Int, maxLevel: Int, atLimit: Boolean, colors: HintColors) {
        val v = viewsFor(colors) ?: return
        val limitReached = atLimit && level > 0
        val accent = color(if (limitReached) R.color.hint_warning else R.color.hint_bar)
        v.icon.setImageResource(R.drawable.ic_hint_speaker)
        v.icon.imageTintList = ColorStateList.valueOf(accent)
        v.name.text = targetName
        v.name.maxLines = 1
        v.detail.visibility = View.GONE
        v.maximum.visibility = if (limitReached) View.VISIBLE else View.GONE
        v.value.text = if (level == 0) service.getString(R.string.volume_hint_mute) else level.toString()
        // A word needs less size than a number to stand out next to the name.
        v.value.setTextSize(TypedValue.COMPLEX_UNIT_SP, if (level == 0) NAME_SIZE_SP else NUMBER_SIZE_SP)
        v.value.visibility = View.VISIBLE
        v.track.visibility = View.VISIBLE
        v.track.weightSum = maxOf(maxLevel, level, 1).toFloat()
        v.bar.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, level.toFloat())
        v.bar.background = rounded(accent, BAR_HEIGHT_DP / 2)
        v.root.contentDescription = service.getString(R.string.volume_hint_spoken, targetName, level)
        keepVisible()
    }

    /** Shows that the speaker did not answer; the keys work as usual for now. */
    fun showUnreachable(colors: HintColors) {
        val v = viewsFor(colors) ?: return
        v.icon.setImageResource(R.drawable.ic_hint_warning)
        v.icon.imageTintList = ColorStateList.valueOf(color(R.color.hint_warning))
        v.name.text = service.getString(R.string.volume_hint_unreachable)
        v.name.maxLines = 2
        v.detail.text = service.getString(R.string.volume_hint_unreachable_text)
        v.detail.visibility = View.VISIBLE
        v.maximum.visibility = View.GONE
        v.value.visibility = View.GONE
        v.track.visibility = View.GONE
        v.root.contentDescription = service.getString(R.string.volume_hint_unreachable) + ". " +
            service.getString(R.string.volume_hint_unreachable_text)
        keepVisible()
    }

    fun remove() {
        handler.removeCallbacks(hide)
        views?.let { v ->
            try {
                windowManager.removeView(v.root)
            } catch (_: IllegalArgumentException) {
                // Already removed by the system, e.g. after the service was unbound.
            }
        }
        views = null
    }

    private fun keepVisible() {
        handler.removeCallbacks(hide)
        handler.postDelayed(hide, VISIBLE_MS)
    }

    @ColorInt
    private fun color(@ColorRes id: Int): Int = ContextCompat.getColor(colorContext, id)

    private fun dp(value: Int) = (value * density).toInt()

    private fun rounded(@ColorInt fill: Int, radiusDp: Int) = GradientDrawable().apply {
        cornerRadius = dp(radiusDp).toFloat()
        setColor(fill)
    }

    private fun text(sizeSp: Float, @ColorRes textColor: Int, font: Typeface) = TextView(service).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
        setTextColor(color(textColor))
        typeface = font
    }

    /** Wide enough to read at a glance, but never across a whole tablet or landscape screen. */
    private fun width() = dp(minOf(service.resources.configuration.screenWidthDp - 2 * SIDE_MARGIN_DP, MAX_WIDTH_DP))

    /** The views on screen, or new ones if there are none yet or they have the wrong colours. */
    private fun viewsFor(colors: HintColors): Views? {
        val device = service.resources.configuration
        val night = device.uiMode and Configuration.UI_MODE_NIGHT_MASK
        val dark = colors.isDark(systemInDarkTheme = night == Configuration.UI_MODE_NIGHT_YES)
        views?.let { if (it.dark == dark) return it else remove() }
        val wanted = if (dark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
        colorContext = service.createConfigurationContext(
            Configuration().apply { uiMode = (device.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or wanted },
        )
        return addViews(dark)
    }

    private fun addViews(dark: Boolean): Views? {
        val medium = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        val icon = ImageView(service).apply {
            layoutParams = LinearLayout.LayoutParams(dp(ICON_SIZE_DP), dp(ICON_SIZE_DP))
                .apply { marginEnd = dp(GAP_DP) }
        }
        val name = text(NAME_SIZE_SP, R.color.hint_content, medium).apply { ellipsize = TextUtils.TruncateAt.END }
        val detail = text(12f, R.color.hint_content_muted, Typeface.DEFAULT)
        val labels = LinearLayout(service).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            addView(name)
            addView(detail)
        }
        val maximum = text(12f, R.color.hint_warning, Typeface.DEFAULT_BOLD).apply {
            setText(R.string.volume_hint_maximum)
            isAllCaps = true
            letterSpacing = 0.07f
            layoutParams = afterGap()
        }
        val value = text(NUMBER_SIZE_SP, R.color.hint_content, medium).apply { layoutParams = afterGap() }
        val row = LinearLayout(service).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            // Keeps the pill's height steady when the number changes to the smaller word at 0.
            minimumHeight = dp(24)
            addView(icon)
            addView(labels)
            addView(maximum)
            addView(value)
        }
        // The level is the bar's share of the track's weight sum, so it also grows the right way in
        // right-to-left languages.
        val bar = View(service)
        val track = LinearLayout(service).apply {
            orientation = LinearLayout.HORIZONTAL
            background = rounded(color(R.color.hint_track), BAR_HEIGHT_DP / 2)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(BAR_HEIGHT_DP))
                .apply {
                    topMargin = dp(8)
                    bottomMargin = dp(2)
                }
            addView(bar)
        }
        val root = LinearLayout(service).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
            background = rounded(color(R.color.hint_background), 24).apply {
                setStroke(dp(1), color(R.color.hint_outline))
            }
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
            addView(row)
            addView(track)
        }
        val params = WindowManager.LayoutParams(
            width(),
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = dp(TOP_OFFSET_DP)
        }
        return try {
            windowManager.addView(root, params)
            Views(dark, root, icon, name, detail, maximum, value, track, bar).also { views = it }
        } catch (_: WindowManager.BadTokenException) {
            // The service is not connected (any more); the hint is optional.
            null
        }
    }

    private fun afterGap() = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.WRAP_CONTENT,
        LinearLayout.LayoutParams.WRAP_CONTENT,
    ).apply { marginStart = dp(GAP_DP) }

    private companion object {
        const val VISIBLE_MS = 1_500L
        const val MAX_WIDTH_DP = 360
        const val SIDE_MARGIN_DP = 16
        const val ICON_SIZE_DP = 20
        const val NAME_SIZE_SP = 14f
        const val NUMBER_SIZE_SP = 16f
        const val GAP_DP = 12
        const val BAR_HEIGHT_DP = 4
        const val TOP_OFFSET_DP = 48
    }
}
