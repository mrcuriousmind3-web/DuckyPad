package com.mrcuriousmind.duckypad

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Illustrated, tabbed dark-glass Controls & Tuning Studio dialog.
 */
object ControlsSettingsDialog {

    fun show(
        context: Context,
        initialSpecs: ControllerSpecs,
        onApply: (ControllerSpecs) -> Unit
    ) {
        val working = initialSpecs.deepCopy()
        val density = context.resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()

        fun rounded(color: Int, radiusDp: Int, strokeColor: Int? = null, strokeWidthDp: Int = 1) =
            GradientDrawable().apply {
                setColor(color)
                cornerRadius = dp(radiusDp).toFloat()
                if (strokeColor != null) setStroke(dp(strokeWidthDp), strokeColor)
            }

        val dialog = Dialog(context, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)

        val bg = Color.rgb(10, 16, 29)
        val panel = Color.rgb(19, 30, 50)
        val subCard = Color.rgb(13, 22, 39)
        val brightInk = Color.rgb(245, 248, 255)
        val muted = Color.rgb(154, 171, 200)

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            setBackgroundColor(bg)
        }

        // Top Header
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(10))
        }
        val title = TextView(context).apply {
            text = "🎛️  Controls & Tuning Studio"
            textSize = 18f
            setTextColor(working.theme.accent)
            typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
        }
        val resetBtn = Button(context).apply {
            text = "Reset"
            isAllCaps = false
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.rgb(255, 160, 150))
            background = rounded(Color.rgb(48, 27, 36), 10, Color.rgb(130, 62, 72))
            setPadding(dp(12), dp(6), dp(12), dp(6))
        }
        val cancelBtn = Button(context).apply {
            text = "Cancel"
            isAllCaps = false
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(brightInk)
            background = rounded(Color.rgb(30, 44, 70), 10, Color.rgb(66, 88, 124))
            setPadding(dp(12), dp(6), dp(12), dp(6))
        }
        val saveBtn = Button(context).apply {
            text = "Save & Apply"
            isAllCaps = false
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.rgb(22, 28, 42))
            background = rounded(working.theme.accent, 10)
            setPadding(dp(14), dp(6), dp(14), dp(6))
        }
        header.addView(title, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        header.addView(resetBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(36)).apply { rightMargin = dp(6) })
        header.addView(cancelBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(36)).apply { rightMargin = dp(6) })
        header.addView(saveBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(36)))
        root.addView(header)

        // Tab Strip
        var activeTab = 0
        val tabBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(4), dp(4), dp(4), dp(4))
            background = rounded(subCard, 12, Color.rgb(48, 66, 98))
        }
        val tabTitles = listOf("Analog Sticks", "D-Pad, Buttons & Turbo", "Theme & Haptics")
        val tabButtons = mutableListOf<Button>()
        val contentHost = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(context).apply {
            isFillViewport = true
            addView(contentHost)
        }

        fun refreshAccentHeader() {
            title.setTextColor(working.theme.accent)
            saveBtn.background = rounded(working.theme.accent, 10)
            tabButtons.forEachIndexed { idx, btn ->
                val sel = idx == activeTab
                btn.background = if (sel) rounded(working.theme.accent, 9) else null
                btn.setTextColor(if (sel) Color.rgb(22, 28, 42) else muted)
            }
        }

        fun makeCard(titleText: String): LinearLayout {
            val card = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(14), dp(12), dp(14), dp(12))
                background = rounded(panel, 14, Color.rgb(48, 68, 102))
            }
            card.addView(TextView(context).apply {
                text = titleText
                textSize = 11f
                letterSpacing = 0.12f
                setTextColor(working.theme.accent)
                typeface = Typeface.DEFAULT_BOLD
                setPadding(0, 0, 0, dp(8))
            })
            contentHost.addView(
                card,
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = dp(10)
                }
            )
            return card
        }

        fun addSlider(
            parent: LinearLayout,
            label: String,
            maxProgress: Int,
            initialProgress: Int,
            formatter: (Int) -> String,
            onChange: (Int) -> Unit
        ) {
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val lbl = TextView(context).apply {
                text = label
                textSize = 13f
                setTextColor(brightInk)
            }
            val valTxt = TextView(context).apply {
                text = formatter(initialProgress)
                textSize = 12f
                typeface = Typeface.MONOSPACE
                setTextColor(working.theme.accent)
            }
            row.addView(lbl, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(valTxt)
            parent.addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(6)
            })
            val bar = SeekBar(context).apply {
                max = maxProgress
                progress = initialProgress.coerceIn(0, maxProgress)
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                        valTxt.text = formatter(p)
                        onChange(p)
                    }
                    override fun onStartTrackingTouch(sb: SeekBar?) {}
                    override fun onStopTrackingTouch(sb: SeekBar?) {}
                })
            }
            parent.addView(bar)
        }

        fun addSpinner(
            parent: LinearLayout,
            label: String,
            options: List<String>,
            selectedIndex: Int,
            onSelect: (Int) -> Unit
        ) {
            parent.addView(TextView(context).apply {
                text = label
                textSize = 12f
                setTextColor(muted)
                setPadding(0, dp(8), 0, dp(3))
            })
            val sp = Spinner(context).apply {
                adapter = object : ArrayAdapter<String>(context, android.R.layout.simple_spinner_dropdown_item, options) {
                    override fun getView(position: Int, convertView: View?, parentGroup: ViewGroup): View {
                        val v = super.getView(position, convertView, parentGroup) as TextView
                        v.setTextColor(brightInk)
                        v.textSize = 13f
                        return v
                    }

                    override fun getDropDownView(position: Int, convertView: View?, parentGroup: ViewGroup): View {
                        val v = super.getDropDownView(position, convertView, parentGroup) as TextView
                        v.setBackgroundColor(panel)
                        v.setTextColor(brightInk)
                        v.setPadding(dp(12), dp(10), dp(12), dp(10))
                        return v
                    }
                }
                background = rounded(subCard, 10, Color.rgb(55, 76, 112))
                setSelection(selectedIndex.coerceIn(0, options.lastIndex))
                onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                    override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                        onSelect(pos)
                    }
                    override fun onNothingSelected(p: AdapterView<*>?) {}
                }
            }
            parent.addView(sp, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(42)))
        }

        fun addCheckbox(parent: LinearLayout, label: String, checked: Boolean, onToggle: (Boolean) -> Unit) {
            val cb = CheckBox(context).apply {
                text = label
                isChecked = checked
                setTextColor(brightInk)
                textSize = 13f
                setOnCheckedChangeListener { _, isChecked -> onToggle(isChecked) }
            }
            parent.addView(cb, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(4)
            })
        }

        fun renderTab() {
            contentHost.removeAllViews()
            refreshAccentHeader()

            when (activeTab) {
                0 -> {
                    var editingLeft = true
                    val selectorRow = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        setPadding(0, 0, 0, dp(8))
                    }
                    val leftBtn = Button(context).apply { text = "Left Stick"; isAllCaps = false; textSize = 12f; typeface = Typeface.DEFAULT_BOLD }
                    val rightBtn = Button(context).apply { text = "Right Stick"; isAllCaps = false; textSize = 12f; typeface = Typeface.DEFAULT_BOLD }
                    val copyBtn = Button(context).apply { text = "Copy L → R"; isAllCaps = false; textSize = 11f; typeface = Typeface.DEFAULT_BOLD }
                    selectorRow.addView(leftBtn, LinearLayout.LayoutParams(0, dp(38), 1f).apply { rightMargin = dp(5) })
                    selectorRow.addView(rightBtn, LinearLayout.LayoutParams(0, dp(38), 1f).apply { rightMargin = dp(5) })
                    selectorRow.addView(copyBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(38)))
                    contentHost.addView(selectorRow)

                    val preview = StickCurvePreviewView(context)
                    contentHost.addView(
                        preview,
                        LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(164)).apply {
                            bottomMargin = dp(10)
                        }
                    )

                    val controlsHolder = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
                    contentHost.addView(controlsHolder)

                    fun syncPreview() {
                        preview.configure(
                            deadzone = if (editingLeft) working.leftDeadzone else working.rightDeadzone,
                            outerThreshold = if (editingLeft) working.leftOuterThreshold else working.rightOuterThreshold,
                            sensitivity = if (editingLeft) working.leftSensitivity else working.rightSensitivity,
                            curve = if (editingLeft) working.leftCurve else working.rightCurve,
                            gate = if (editingLeft) working.leftGate else working.rightGate,
                            theme = working.theme
                        )
                    }

                    fun buildStickEditor() {
                        controlsHolder.removeAllViews()
                        leftBtn.background = rounded(if (editingLeft) working.theme.accent else panel, 10, Color.rgb(55, 76, 112))
                        leftBtn.setTextColor(if (editingLeft) Color.rgb(22, 28, 42) else brightInk)
                        rightBtn.background = rounded(if (!editingLeft) working.theme.accent else panel, 10, Color.rgb(55, 76, 112))
                        rightBtn.setTextColor(if (!editingLeft) Color.rgb(22, 28, 42) else brightInk)
                        copyBtn.background = rounded(Color.rgb(28, 45, 72), 10, Color.rgb(66, 88, 124))
                        copyBtn.setTextColor(brightInk)

                        val dz = if (editingLeft) working.leftDeadzone else working.rightDeadzone
                        val outer = if (editingLeft) working.leftOuterThreshold else working.rightOuterThreshold
                        val sens = if (editingLeft) working.leftSensitivity else working.rightSensitivity
                        val curve = if (editingLeft) working.leftCurve else working.rightCurve
                        val gate = if (editingLeft) working.leftGate else working.rightGate
                        val dyn = if (editingLeft) working.leftDynamic else working.rightDynamic
                        val invX = if (editingLeft) working.leftInvertX else working.rightInvertX
                        val invY = if (editingLeft) working.leftInvertY else working.rightInvertY

                        val card = LinearLayout(context).apply {
                            orientation = LinearLayout.VERTICAL
                            setPadding(dp(14), dp(12), dp(14), dp(12))
                            background = rounded(panel, 14, Color.rgb(48, 68, 102))
                        }
                        controlsHolder.addView(card)

                        addSlider(card, "Inner Deadzone", 30, (dz * 100f).roundToInt(), { "$it%" }) { p ->
                            val v = p / 100f
                            if (editingLeft) working.leftDeadzone = v else working.rightDeadzone = v
                            syncPreview()
                        }
                        addSlider(card, "Outer Max Threshold", 35, ((outer - 0.65f) * 100f).roundToInt(), { "${65 + it}%" }) { p ->
                            val v = (0.65f + p / 100f).coerceIn(0.65f, 1f)
                            if (editingLeft) working.leftOuterThreshold = v else working.rightOuterThreshold = v
                            syncPreview()
                        }
                        addSlider(card, "Sensitivity Multiplier", 30, ((sens - 0.5f) / 0.05f).roundToInt(), {
                            String.format(Locale.US, "%.2fx", 0.5f + it * 0.05f)
                        }) { p ->
                            val v = 0.5f + p * 0.05f
                            if (editingLeft) working.leftSensitivity = v else working.rightSensitivity = v
                            syncPreview()
                        }
                        addSpinner(card, "Response Curve", StickCurve.entries.map { it.label }, StickCurve.entries.indexOf(curve)) { pos ->
                            val c = StickCurve.entries[pos]
                            if (editingLeft) working.leftCurve = c else working.rightCurve = c
                            syncPreview()
                        }
                        addSpinner(card, "Stick Gate Shape", StickGate.entries.map { it.label }, StickGate.entries.indexOf(gate)) { pos ->
                            val g = StickGate.entries[pos]
                            if (editingLeft) working.leftGate = g else working.rightGate = g
                            syncPreview()
                        }
                        addCheckbox(card, "Floating origin where thumb touches", dyn) { on ->
                            if (editingLeft) working.leftDynamic = on else working.rightDynamic = on
                        }
                        addCheckbox(card, "Invert X axis", invX) { on ->
                            if (editingLeft) working.leftInvertX = on else working.rightInvertX = on
                        }
                        addCheckbox(card, "Invert Y axis", invY) { on ->
                            if (editingLeft) working.leftInvertY = on else working.rightInvertY = on
                        }
                        syncPreview()
                    }

                    leftBtn.setOnClickListener { editingLeft = true; buildStickEditor() }
                    rightBtn.setOnClickListener { editingLeft = false; buildStickEditor() }
                    copyBtn.setOnClickListener {
                        working.rightDeadzone = working.leftDeadzone
                        working.rightOuterThreshold = working.leftOuterThreshold
                        working.rightSensitivity = working.leftSensitivity
                        working.rightCurve = working.leftCurve
                        working.rightGate = working.leftGate
                        working.rightDynamic = working.leftDynamic
                        working.rightInvertX = working.leftInvertX
                        working.rightInvertY = working.leftInvertY
                        buildStickEditor()
                        Toast.makeText(context, "Copied Left Stick tuning to Right Stick", Toast.LENGTH_SHORT).show()
                    }
                    buildStickEditor()
                }

                1 -> {
                    val dpadCard = makeCard("D-PAD & FACE CLUSTER")
                    addSpinner(dpadCard, "D-Pad Style", DpadStyle.entries.map { it.label }, DpadStyle.entries.indexOf(working.dpadStyle)) {
                        working.dpadStyle = DpadStyle.entries[it]
                    }
                    addCheckbox(dpadCard, "8-way continuous slide across D-pad", working.dpadSlide) {
                        working.dpadSlide = it
                    }
                    addSlider(dpadCard, "Diagonal Trigger Zone", 30, ((working.dpadDiagonalBias - 0.15f) / 0.01f).roundToInt(), {
                        when {
                            it < 10 -> "Wide"
                            it > 18 -> "Tight"
                            else -> "Balanced"
                        }
                    }) { p -> working.dpadDiagonalBias = (0.15f + p * 0.01f).coerceIn(0.15f, 0.45f) }

                    addSlider(dpadCard, "Face Button Spread", 12, ((working.faceSpread - 0.75f) / 0.05f).roundToInt(), {
                        String.format(Locale.US, "%.2fx", 0.75f + it * 0.05f)
                    }) { p -> working.faceSpread = (0.75f + p * 0.05f).coerceIn(0.75f, 1.35f) }

                    addSpinner(dpadCard, "Button Visual Style", ButtonStyle.entries.map { it.label }, ButtonStyle.entries.indexOf(working.buttonStyle)) {
                        working.buttonStyle = ButtonStyle.entries[it]
                    }

                    val trigCard = makeCard("TRIGGERS & RAPID-FIRE TURBO")
                    addSpinner(trigCard, "L2 / R2 Trigger Mode", TriggerMode.entries.map { it.label }, TriggerMode.entries.indexOf(working.triggerMode)) {
                        working.triggerMode = TriggerMode.entries[it]
                    }
                    addCheckbox(trigCard, "Enable Turbo Rapid-Fire on selected buttons", working.turboEnabled) {
                        working.turboEnabled = it
                    }
                    addSlider(trigCard, "Turbo Rate", 21, working.turboRateHz - 4, { "${4 + it} Hz" }) { p ->
                        working.turboRateHz = 4 + p
                    }

                    val turboRow = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        setPadding(0, dp(8), 0, dp(2))
                    }
                    for (ctrl in listOf("a", "b", "x", "y", "l1", "r1")) {
                        val chip = Button(context).apply {
                            text = ctrl.uppercase(Locale.US)
                            isAllCaps = false
                            textSize = 11f
                            typeface = Typeface.DEFAULT_BOLD
                        }
                        fun styleTurboChip() {
                            val active = working.turboControls.contains(ctrl)
                            chip.background = rounded(
                                if (active) working.theme.accent else subCard,
                                9,
                                if (active) working.theme.accent else Color.rgb(60, 82, 118)
                            )
                            chip.setTextColor(if (active) Color.rgb(22, 28, 42) else brightInk)
                        }
                        styleTurboChip()
                        chip.setOnClickListener {
                            if (working.turboControls.contains(ctrl)) working.turboControls.remove(ctrl)
                            else working.turboControls.add(ctrl)
                            styleTurboChip()
                        }
                        turboRow.addView(chip, LinearLayout.LayoutParams(0, dp(36), 1f).apply { rightMargin = dp(4) })
                    }
                    trigCard.addView(turboRow)
                }

                2 -> {
                    val themeCard = makeCard("CONTROLLER VISUAL THEME")
                    val swatchRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
                    val swatches = mutableListOf<ThemeSwatchView>()
                    for (themeOption in ControllerTheme.entries) {
                        val swatch = ThemeSwatchView(context, themeOption).apply {
                            setSelectedState(themeOption == working.theme)
                        }
                        swatch.setOnClickListener {
                            working.theme = themeOption
                            swatches.forEach { s -> s.setSelectedState(s.controllerTheme == themeOption) }
                            refreshAccentHeader()
                        }
                        swatches.add(swatch)
                        swatchRow.addView(swatch, LinearLayout.LayoutParams(dp(116), dp(82)).apply { rightMargin = dp(8) })
                    }
                    themeCard.addView(HorizontalScrollView(context).apply {
                        isHorizontalScrollBarEnabled = false
                        addView(swatchRow)
                    })

                    addCheckbox(themeCard, "Show sculpted controller chassis silhouette", working.showChassis) {
                        working.showChassis = it
                    }
                    addSpinner(themeCard, "Label Density", LabelDensity.entries.map { it.label }, LabelDensity.entries.indexOf(working.labelDensity)) {
                        working.labelDensity = LabelDensity.entries[it]
                    }
                    addSlider(themeCard, "Controls Opacity", 65, ((working.opacity - 0.35f) * 100f).roundToInt(), { "${35 + it}%" }) { p ->
                        working.opacity = (0.35f + p / 100f).coerceIn(0.35f, 1.0f)
                    }

                    val hapticCard = makeCard("HAPTICS, RUMBLE & DISPLAY")
                    addSpinner(
                        hapticCard,
                        "Button Touch Haptics",
                        listOf("Off", "Light Tap", "Medium Click", "Crisp Strong"),
                        working.hapticLevel
                    ) { working.hapticLevel = it }
                    addCheckbox(hapticCard, "Sync PC Xbox rumble feedback", working.rumbleSync) {
                        working.rumbleSync = it
                    }
                    addSlider(hapticCard, "Rumble Intensity", 11, ((working.rumbleIntensity - 0.4f) * 10f).roundToInt(), { "${40 + it * 10}%" }) { p ->
                        working.rumbleIntensity = (0.4f + p * 0.1f).coerceIn(0.4f, 1.5f)
                    }
                    addCheckbox(hapticCard, "Compact top status bar", working.compactHud) {
                        working.compactHud = it
                    }
                    addCheckbox(hapticCard, "Keep screen awake while playing", working.keepScreenOn) {
                        working.keepScreenOn = it
                    }
                }
            }
        }

        tabTitles.forEachIndexed { index, titleLabel ->
            val tabBtn = Button(context).apply {
                text = titleLabel
                isAllCaps = false
                textSize = 11.5f
                typeface = Typeface.DEFAULT_BOLD
                setOnClickListener {
                    activeTab = index
                    renderTab()
                }
            }
            tabButtons.add(tabBtn)
            tabBar.addView(tabBtn, LinearLayout.LayoutParams(0, dp(38), 1f))
        }
        root.addView(tabBar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(46)).apply {
            bottomMargin = dp(10)
        })
        root.addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

        resetBtn.setOnClickListener {
            val defaults = ControllerSpecs()
            working.theme = defaults.theme
            working.buttonStyle = defaults.buttonStyle
            working.labelDensity = defaults.labelDensity
            working.showChassis = defaults.showChassis
            working.compactHud = defaults.compactHud
            working.leftDeadzone = defaults.leftDeadzone
            working.leftOuterThreshold = defaults.leftOuterThreshold
            working.leftSensitivity = defaults.leftSensitivity
            working.leftCurve = defaults.leftCurve
            working.leftGate = defaults.leftGate
            working.leftDynamic = defaults.leftDynamic
            working.leftInvertX = defaults.leftInvertX
            working.leftInvertY = defaults.leftInvertY
            working.rightDeadzone = defaults.rightDeadzone
            working.rightOuterThreshold = defaults.rightOuterThreshold
            working.rightSensitivity = defaults.rightSensitivity
            working.rightCurve = defaults.rightCurve
            working.rightGate = defaults.rightGate
            working.rightDynamic = defaults.rightDynamic
            working.rightInvertX = defaults.rightInvertX
            working.rightInvertY = defaults.rightInvertY
            working.dpadStyle = defaults.dpadStyle
            working.dpadSlide = defaults.dpadSlide
            working.dpadDiagonalBias = defaults.dpadDiagonalBias
            working.faceSpread = defaults.faceSpread
            working.triggerMode = defaults.triggerMode
            working.turboEnabled = defaults.turboEnabled
            working.turboRateHz = defaults.turboRateHz
            working.turboControls = defaults.turboControls.toMutableSet()
            working.hapticLevel = defaults.hapticLevel
            working.rumbleSync = defaults.rumbleSync
            working.rumbleIntensity = defaults.rumbleIntensity
            working.opacity = defaults.opacity
            working.keepScreenOn = defaults.keepScreenOn
            renderTab()
            Toast.makeText(context, "Restored default controls settings", Toast.LENGTH_SHORT).show()
        }
        cancelBtn.setOnClickListener { dialog.dismiss() }
        saveBtn.setOnClickListener {
            ControllerConfigStore.saveSpecs(context, working)
            onApply(working)
            dialog.dismiss()
        }

        dialog.setContentView(root)
        renderTab()
        dialog.show()
    }
}
