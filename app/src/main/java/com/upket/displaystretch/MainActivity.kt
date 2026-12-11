package com.upket.displaystretch

import android.app.Activity
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import kotlin.math.roundToInt

/**
 * Settings screen: sets the logical resolution (equivalent to `wm size`) using root.
 * Android saves this value itself, so it persists after a reboot.
 *
 * After applying there are 15 seconds to press "Keep"; otherwise it resets to default
 * automatically, in case a wrong value makes the screen unusable.
 */
class MainActivity : Activity() {

    private enum class Tone { INFO, OK, WARN, ERROR }

    /** Color palette for light / dark theme. */
    private class Palette(dark: Boolean) {
        val bg = if (dark) 0xFF0B1120.toInt() else 0xFFF1F4F9.toInt()
        val card = if (dark) 0xFF151E2E.toInt() else 0xFFFFFFFF.toInt()
        val field = if (dark) 0xFF0F172A.toInt() else 0xFFF8FAFC.toInt()
        val stroke = if (dark) 0xFF263247.toInt() else 0xFFE2E8F0.toInt()
        val text = if (dark) 0xFFE2E8F0.toInt() else 0xFF0F172A.toInt()
        val sub = if (dark) 0xFF94A3B8.toInt() else 0xFF64748B.toInt()
        val primary = if (dark) 0xFF3B82F6.toInt() else 0xFF2563EB.toInt()
        val headerStart = 0xFF1E3A8A.toInt()
        val headerEnd = 0xFF0891B2.toInt()
        val ok = if (dark) 0xFF4ADE80.toInt() else 0xFF15803D.toInt()
        val warn = if (dark) 0xFFFBBF24.toInt() else 0xFFB45309.toInt()
        val error = if (dark) 0xFFF87171.toInt() else 0xFFB91C1C.toInt()
    }

    private lateinit var c: Palette
    private lateinit var header: LinearLayout
    private lateinit var content: LinearLayout
    private var topInset = 0

    private lateinit var physicalValue: TextView
    private lateinit var overrideValue: TextView
    private lateinit var statusBox: TextView
    private lateinit var countdownCard: LinearLayout
    private lateinit var countdownText: TextView
    private lateinit var countdownBar: ProgressBar
    private lateinit var widthIn: EditText
    private lateinit var heightIn: EditText
    private lateinit var mmWidthIn: EditText
    private lateinit var mmHeightIn: EditText

    private val handler = Handler(Looper.getMainLooper())
    private var secondsLeft = 0
    private var physicalSize: Pair<Int, Int>? = null

    private val tick = object : Runnable {
        override fun run() {
            if (secondsLeft <= 0) return
            secondsLeft--
            if (secondsLeft == 0) {
                countdownCard.visibility = View.GONE
                resetSize("Time ran out, reset to default.", Tone.WARN)
            } else {
                showCountdown()
                handler.postDelayed(this, 1000)
            }
        }
    }

    @Suppress("DEPRECATION")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "Display Stretch"
        actionBar?.hide()

        val dark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        c = Palette(dark)

        // Draw under the status bar so the header blends into it.
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = c.bg
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
            View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
            (if (dark) 0 else View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR)

        val page = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        header = buildHeader()
        page.addView(header)

        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(24))
        }
        page.addView(content, LinearLayout.LayoutParams(contentWidth(), WRAP_CONTENT).apply {
            gravity = Gravity.CENTER_HORIZONTAL
        })

        statusBox = TextView(this).apply {
            textSize = 14f
            setLineSpacing(0f, 1.15f)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            visibility = View.GONE
        }
        content.addView(statusBox, blockParams())

        countdownCard = buildCountdownCard()
        content.addView(countdownCard, blockParams())

        content.addView(buildMmCard(), blockParams())
        content.addView(buildPxCard(), blockParams())

        content.addView(
            button("Reset to default", ButtonStyle.DANGER) {
                cancelCountdown()
                resetSize("Resolution reset to default.", Tone.OK)
            },
            blockParams(),
        )

        content.addView(TextView(this).apply {
            text = "You can undo this at any time with: adb shell wm size reset"
            textSize = 12f
            setTextColor(c.sub)
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(4), dp(8), 0)
        })

        val scroll = ScrollView(this).apply {
            setBackgroundColor(c.bg)
            isFillViewport = true
            clipToPadding = false
            addView(page, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }
        scroll.setOnApplyWindowInsetsListener { _, insets ->
            // Only take the status / navigation bars, not the hidden action bar.
            val bottom: Int
            if (Build.VERSION.SDK_INT >= 30) {
                val bars = insets.getInsets(WindowInsets.Type.systemBars())
                topInset = bars.top
                bottom = bars.bottom
            } else {
                topInset = insets.stableInsetTop
                bottom = insets.stableInsetBottom
            }
            layoutForWidth()
            scroll.setPadding(0, 0, 0, bottom)
            insets
        }
        setContentView(scroll)

        refresh()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        layoutForWidth()
    }

    private fun layoutForWidth() {
        header.setPadding(sidePad(), topInset + dp(20), sidePad(), dp(24))
        content.layoutParams = (content.layoutParams as LinearLayout.LayoutParams).apply {
            width = contentWidth()
        }
    }

    override fun onDestroy() {
        // Leaving the app before pressing "Keep" counts as not confirmed.
        if (secondsLeft > 0) {
            cancelCountdown()
            Thread { runCatching { runRoot("wm size reset") } }.start()
        }
        super.onDestroy()
    }

    // ---- UI blocks ----

    private fun buildHeader(): LinearLayout {
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(c.headerStart, c.headerEnd),
            ).apply {
                val r = dp(28).toFloat()
                cornerRadii = floatArrayOf(0f, 0f, 0f, 0f, r, r, r, r)
            }
            setPadding(dp(20), dp(44), dp(20), dp(24))
        }

        header.addView(TextView(this).apply {
            text = "Display Stretch"
            textSize = 26f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setTextColor(Color.WHITE)
        })
        header.addView(TextView(this).apply {
            text = "Stretch the picture to fill the screen when changing resolution"
            textSize = 14f
            setTextColor(0xCCFFFFFF.toInt())
            setPadding(0, dp(4), 0, dp(18))
        })

        val stats = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        physicalValue = statValue()
        overrideValue = statValue()
        stats.addView(statBox("Original", physicalValue), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        stats.addView(View(this), LinearLayout.LayoutParams(dp(10), 1))
        stats.addView(statBox("Current", overrideValue), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        header.addView(stats)
        return header
    }

    private fun statValue() = TextView(this).apply {
        text = "…"
        textSize = 20f
        typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        setTextColor(Color.WHITE)
    }

    private fun statBox(label: String, value: TextView) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = rounded(0x26FFFFFF, dp(16))
        setPadding(dp(14), dp(12), dp(14), dp(12))
        addView(TextView(this@MainActivity).apply {
            text = label.uppercase()
            textSize = 11f
            letterSpacing = 0.08f
            setTextColor(0xB3FFFFFF.toInt())
        })
        addView(value)
    }

    private fun buildCountdownCard(): LinearLayout {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(withAlpha(c.warn, 0x1F), dp(20), withAlpha(c.warn, 0x66))
            setPadding(dp(16), dp(16), dp(16), dp(16))
            visibility = View.GONE
        }
        card.addView(TextView(this).apply {
            text = "Does the screen look OK?"
            textSize = 16f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(c.text)
        })
        countdownText = TextView(this).apply {
            textSize = 14f
            setTextColor(c.sub)
            setPadding(0, dp(4), 0, dp(12))
        }
        card.addView(countdownText)

        countdownBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = CONFIRM_SECONDS
            progressTintList = ColorStateList.valueOf(c.warn)
            progressBackgroundTintList = ColorStateList.valueOf(withAlpha(c.warn, 0x40))
        }
        card.addView(countdownBar, LinearLayout.LayoutParams(MATCH_PARENT, dp(6)).apply {
            bottomMargin = dp(14)
        })

        card.addView(button("Keep this setting", ButtonStyle.PRIMARY) { keep() })
        return card
    }

    private fun buildMmCard(): LinearLayout {
        val card = card(
            "Calculate from physical size",
            "Enter the display area size (mm). The width in px will be calculated from the height in px below.",
        )
        mmWidthIn = field("72", decimal = true)
        mmHeightIn = field("160", decimal = true)
        card.addView(pairRow("Width (mm)", mmWidthIn, "Height (mm)", mmHeightIn))
        card.addView(
            button("Calculate width", ButtonStyle.TONAL) { computeWidth() },
            LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(16) },
        )
        return card
    }

    private fun buildPxCard(): LinearLayout {
        val card = card("Resolution", "The size to set, in pixels.")
        widthIn = field("1440")
        heightIn = field("3235")
        card.addView(pairRow("Width (px)", widthIn, "Height (px)", heightIn, separator = "×"))

        // Horizontally scrollable preset row, so it doesn't overflow on narrow screens.
        val chips = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        PRESETS.forEach { (name, w, h) ->
            chips.addView(chip("$name · $w × $h") { fill(w, h) })
            chips.addView(View(this), LinearLayout.LayoutParams(dp(8), 1))
        }
        chips.addView(chip("Use original") {
            physicalSize?.let { (w, h) -> fill(w, h) }
                ?: show("Original resolution has not been read yet.", Tone.WARN)
        })
        card.addView(HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            setPadding(0, dp(12), 0, 0)
            addView(chips)
        })

        card.addView(
            button("Apply", ButtonStyle.PRIMARY) { applySize() },
            LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(16) },
        )
        return card
    }

    // ---- actions ----

    private fun fill(w: Int, h: Int) {
        widthIn.setText(w.toString())
        heightIn.setText(h.toString())
    }

    private fun computeWidth() {
        val mmW = mmWidthIn.text.toString().replace(',', '.').toDoubleOrNull()
        val mmH = mmHeightIn.text.toString().replace(',', '.').toDoubleOrNull()
        val h = heightIn.text.toString().toIntOrNull()
        if (mmW == null || mmH == null || mmW <= 0 || mmH <= 0 || h == null) {
            show("Enter width and height (mm) and the height (px).", Tone.ERROR)
            return
        }
        widthIn.setText((h * mmW / mmH).roundToInt().toString())
        show("Width calculated. Press Apply to try it.", Tone.INFO)
    }

    private fun applySize() {
        val w = widthIn.text.toString().toIntOrNull()
        val h = heightIn.text.toString().toIntOrNull()
        if (w == null || h == null || w !in 200..8000 || h !in 200..8000) {
            show("Width and height must be between 200 and 8000 px.", Tone.ERROR)
            return
        }
        root("wm size ${w}x$h") { code, out ->
            if (code != 0) {
                show("Could not set size: ${out.trim()}", Tone.ERROR)
            } else {
                hideStatus()
                secondsLeft = CONFIRM_SECONDS
                countdownCard.visibility = View.VISIBLE
                showCountdown()
                handler.removeCallbacks(tick)
                handler.postDelayed(tick, 1000)
                refresh()
            }
        }
    }

    private fun keep() {
        cancelCountdown()
        show("Setting kept.", Tone.OK)
    }

    private fun resetSize(msg: String, tone: Tone) {
        root("wm size reset") { code, out ->
            if (code == 0) show(msg, tone) else show("Could not reset: ${out.trim()}", Tone.ERROR)
            refresh()
        }
    }

    private fun refresh() {
        root("wm size") { code, out ->
            if (code != 0) {
                physicalValue.text = "—"
                overrideValue.text = "—"
                show("Could not read screen size: ${out.trim()}", Tone.ERROR)
                return@root
            }
            var physical: Pair<Int, Int>? = null
            var override: Pair<Int, Int>? = null
            out.lineSequence().forEach { line ->
                val m = SIZE_REGEX.find(line) ?: return@forEach
                val size = m.groupValues[1].toInt() to m.groupValues[2].toInt()
                when {
                    line.contains("Physical", ignoreCase = true) -> physical = size
                    line.contains("Override", ignoreCase = true) -> override = size
                }
            }
            physicalSize = physical
            physicalValue.text = physical?.let { fmt(it) } ?: "—"
            overrideValue.text = override?.let { fmt(it) } ?: "Default"

            if (heightIn.text.isEmpty()) {
                // Prefer the Override size; if there is none, use Physical.
                (override ?: physical)?.let { heightIn.setText(it.second.toString()) }
            }
        }
    }

    private fun cancelCountdown() {
        secondsLeft = 0
        handler.removeCallbacks(tick)
        countdownCard.visibility = View.GONE
    }

    private fun showCountdown() {
        countdownText.text = "Resets to default in $secondsLeft seconds unless you press Keep."
        countdownBar.progress = secondsLeft
    }

    private fun show(msg: String, tone: Tone) {
        val color = when (tone) {
            Tone.INFO -> c.primary
            Tone.OK -> c.ok
            Tone.WARN -> c.warn
            Tone.ERROR -> c.error
        }
        statusBox.text = msg
        statusBox.setTextColor(color)
        statusBox.background = rounded(withAlpha(color, 0x1A), dp(14), withAlpha(color, 0x55))
        statusBox.visibility = View.VISIBLE
    }

    private fun hideStatus() {
        statusBox.visibility = View.GONE
    }

    // ---- root ----

    private fun root(cmd: String, done: (Int, String) -> Unit) {
        Thread {
            val (code, out) = try {
                runRoot(cmd)
            } catch (e: Exception) {
                -1 to "Could not run root command (${e.message}). Please grant root access to the app."
            }
            runOnUiThread { if (!isDestroyed) done(code, out) }
        }.start()
    }

    private fun runRoot(cmd: String): Pair<Int, String> {
        val p = ProcessBuilder("su", "-c", cmd).redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader().use { it.readText() }
        return p.waitFor() to out
    }

    // ---- UI components ----

    private enum class ButtonStyle { PRIMARY, TONAL, DANGER }

    private fun card(title: String, subtitle: String) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = rounded(c.card, dp(20), c.stroke)
        elevation = dp(1).toFloat()
        setPadding(dp(18), dp(18), dp(18), dp(18))
        addView(TextView(this@MainActivity).apply {
            text = title
            textSize = 17f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setTextColor(c.text)
        })
        addView(TextView(this@MainActivity).apply {
            text = subtitle
            textSize = 13f
            setTextColor(c.sub)
            setLineSpacing(0f, 1.15f)
            setPadding(0, dp(4), 0, dp(14))
        })
    }

    private fun pairRow(
        leftLabel: String, left: EditText,
        rightLabel: String, right: EditText,
        separator: String? = null,
    ) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.BOTTOM
        addView(labeled(leftLabel, left), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        addView(TextView(this@MainActivity).apply {
            text = separator ?: ""
            textSize = 18f
            setTextColor(c.sub)
            gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(dp(if (separator != null) 28 else 12), dp(52)))
        addView(labeled(rightLabel, right), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
    }

    private fun labeled(label: String, input: EditText) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        addView(TextView(this@MainActivity).apply {
            text = label
            textSize = 12f
            setTextColor(c.sub)
            setPadding(dp(2), 0, 0, dp(6))
        })
        addView(input, LinearLayout.LayoutParams(MATCH_PARENT, dp(52)))
    }

    private fun field(hint: String, decimal: Boolean = false) = EditText(this).apply {
        this.hint = hint
        inputType = InputType.TYPE_CLASS_NUMBER or
            (if (decimal) InputType.TYPE_NUMBER_FLAG_DECIMAL else 0)
        setSingleLine()
        textSize = 17f
        setTextColor(c.text)
        setHintTextColor(withAlpha(c.sub, 0x99))
        setPadding(dp(14), 0, dp(14), 0)
        background = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), rounded(c.field, dp(14), c.primary, dp(2)))
            addState(intArrayOf(), rounded(c.field, dp(14), c.stroke))
        }
    }

    private fun button(text: String, style: ButtonStyle, onClick: () -> Unit) = TextView(this).apply {
        this.text = text
        textSize = 15f
        typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        gravity = Gravity.CENTER
        minHeight = dp(52)
        setPadding(dp(16), dp(14), dp(16), dp(14))
        isClickable = true
        isFocusable = true
        val (bg, fg, stroke) = when (style) {
            ButtonStyle.PRIMARY -> Triple(c.primary, Color.WHITE, null)
            ButtonStyle.TONAL -> Triple(withAlpha(c.primary, 0x1F), c.primary, null)
            ButtonStyle.DANGER -> Triple(Color.TRANSPARENT, c.error, withAlpha(c.error, 0x66))
        }
        setTextColor(fg)
        background = ripple(rounded(bg, dp(16), stroke), withAlpha(fg, 0x33), dp(16))
        setOnClickListener { onClick() }
    }

    private fun chip(text: String, onClick: () -> Unit) = TextView(this).apply {
        this.text = text
        textSize = 13f
        setTextColor(c.primary)
        setPadding(dp(14), dp(8), dp(14), dp(8))
        isClickable = true
        background = ripple(
            rounded(withAlpha(c.primary, 0x14), dp(50), withAlpha(c.primary, 0x40)),
            withAlpha(c.primary, 0x33),
            dp(50),
        )
        setOnClickListener { onClick() }
    }

    private fun blockParams() = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
        bottomMargin = dp(14)
    }

    private fun rounded(color: Int, radius: Int, stroke: Int? = null, strokeWidth: Int = dp(1)) =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = radius.toFloat()
            if (stroke != null) setStroke(strokeWidth, stroke)
        }

    private fun ripple(content: Drawable, rippleColor: Int, radius: Int) =
        RippleDrawable(ColorStateList.valueOf(rippleColor), content, rounded(Color.WHITE, radius))

    private fun withAlpha(color: Int, alpha: Int) = (color and 0x00FFFFFF) or (alpha shl 24)

    private fun fmt(size: Pair<Int, Int>) = "${size.first} × ${size.second}"

    /** On wide screens (tablet, landscape) keep content centered instead of full width. */
    private fun contentWidth(): Int {
        val screen = resources.displayMetrics.widthPixels
        return if (screen > dp(MAX_CONTENT_DP + 32)) dp(MAX_CONTENT_DP + 32) else MATCH_PARENT
    }

    private fun sidePad() =
        maxOf(dp(20), (resources.displayMetrics.widthPixels - dp(MAX_CONTENT_DP)) / 2)

    private fun dp(v: Int) = (v * resources.displayMetrics.density).roundToInt()

    companion object {
        private const val CONFIRM_SECONDS = 15
        private const val MAX_CONTENT_DP = 600

        /** Suggested resolutions: name, width, height (px). */
        private val PRESETS = listOf(
            Triple("4:3", 1080, 1440),
            Triple("2K", 1440, 3235),
            Triple("FHD", 1080, 2426),
            Triple("HD", 720, 1618),
        )
        private val SIZE_REGEX = Regex("(\\d+)x(\\d+)")
    }
}
