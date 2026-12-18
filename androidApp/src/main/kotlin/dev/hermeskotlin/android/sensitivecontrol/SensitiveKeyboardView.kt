package dev.hermeskotlin.android.sensitivecontrol

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.graphics.Typeface
import android.text.TextUtils
import android.util.TypedValue
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import dev.hermeskotlin.android.R
import dev.hermeskotlin.ui.sensitivecontrol.SENSITIVE_TRANSFORM_ORDER
import dev.hermeskotlin.ui.sensitivecontrol.SensitiveTransform

/** What the keyboard's bar does when tapped; the service acts on them. */
internal interface SensitiveKeyboardActions {
    fun nextKeyboard()
    fun pickKeyboard()
    fun mic()
    fun space()
    fun delete()
    fun deleteWord()
    fun enter()
    fun transform(transform: SensitiveTransform)
    fun sayInstruction()
}

/**
 * The Hermes keyboard's view (R3-20-1): a status line (what this field allows, where dictation's audio goes, what's
 * happening), a panel for questions and results, the transforms (each a paid Hermes turn, as their row says), and a
 * row of keys: next keyboard, the mic, space, delete and enter. Plain views, in the phone's light or dark theme.
 */
@SuppressLint("ViewConstructor")
internal class SensitiveKeyboardView(base: Context, private val actions: SensitiveKeyboardActions) : LinearLayout(themed(base)) {
    private val status = TextView(context).apply {
        maxLines = 2
        ellipsize = TextUtils.TruncateAt.END
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        alpha = 0.8f
        setPadding(dp(8), dp(4), dp(8), dp(2))
    }
    private val panelText = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        setPadding(dp(8), dp(4), dp(8), dp(4))
        setTextIsSelectable(false)
    }
    private val panelScroll = ScrollView(context).apply { addView(panelText) }
    private val panelButtons = LinearLayout(context).apply { orientation = HORIZONTAL }
    private val panel = LinearLayout(context).apply {
        orientation = VERTICAL
        visibility = GONE
        addView(panelScroll, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(HorizontalScrollView(context).apply { addView(panelButtons) }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }
    private val transforms = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    private val transformsRow = HorizontalScrollView(context).apply {
        isHorizontalScrollBarEnabled = false
        addView(transforms)
    }
    private val mic: Button

    init {
        orientation = VERTICAL
        setBackgroundColor(themeColor(android.R.attr.colorBackground))
        setPadding(dp(4), dp(2), dp(4), dp(6))
        addView(status, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(panel, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        // The transforms: each sends the field's text to Hermes, so the row starts by saying it's a paid turn.
        transforms.addView(TextView(context).apply {
            text = context.getString(R.string.sc_ime_paid)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setPadding(dp(8), 0, dp(4), 0)
        })
        for (t in SENSITIVE_TRANSFORM_ORDER) transforms.addView(chip(label(t)) { actions.transform(t) })
        transforms.addView(chip(context.getString(R.string.sc_ime_say)) { actions.sayInstruction() })
        addView(transformsRow, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        val keys = LinearLayout(context).apply { orientation = HORIZONTAL }
        // Switching to the next keyboard is always one tap; a long press lists them all.
        keys.addView(key("🌐", context.getString(R.string.sc_ime_next), 1f, actions::nextKeyboard).apply {
            setOnLongClickListener { actions.pickKeyboard(); true }
        })
        mic = key(context.getString(R.string.sc_ime_mic), context.getString(R.string.sc_ime_mic), 2f, actions::mic)
        keys.addView(mic)
        keys.addView(key("␣", context.getString(R.string.sc_ime_space), 3f, actions::space))
        keys.addView(key("⌫", context.getString(R.string.sc_ime_delete), 1f, actions::delete).apply {
            setOnLongClickListener { actions.deleteWord(); true }
        })
        keys.addView(key("⏎", context.getString(R.string.sc_ime_enter), 1f, actions::enter))
        addView(keys, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }

    fun setStatus(said: String) {
        status.text = said
    }

    /** The mic: shown or not, and what it says (Dictate, Stop, …). */
    fun setMic(shown: Boolean, label: String) {
        mic.visibility = if (shown) VISIBLE else INVISIBLE
        mic.text = label
        mic.contentDescription = label
    }

    fun setTransforms(shown: Boolean) {
        transformsRow.visibility = if (shown) VISIBLE else GONE
    }

    /** The panel with [said] and a button per [choices] (label to action); none: the panel goes. */
    fun showPanel(said: String, choices: List<Pair<String, () -> Unit>>) {
        panelText.text = said
        panelScroll.layoutParams = panelScroll.layoutParams.apply { height = if (said.length > 160) dp(120) else ViewGroup.LayoutParams.WRAP_CONTENT }
        panelButtons.removeAllViews()
        for ((label, act) in choices) panelButtons.addView(chip(label, act))
        panel.visibility = VISIBLE
    }

    fun hidePanel() {
        panel.visibility = GONE
        panelButtons.removeAllViews()
        panelText.text = ""
    }

    private fun label(t: SensitiveTransform): String = context.getString(
        when (t) {
            SensitiveTransform.Rephrase -> R.string.sc_ime_rephrase
            SensitiveTransform.FixGrammar -> R.string.sc_ime_grammar
            SensitiveTransform.Shorter -> R.string.sc_ime_shorter
            SensitiveTransform.Formal -> R.string.sc_ime_formal
            SensitiveTransform.Friendly -> R.string.sc_ime_friendly
            SensitiveTransform.Bullets -> R.string.sc_ime_bullets
            SensitiveTransform.Summarize -> R.string.sc_ime_summarize
            SensitiveTransform.Translate -> R.string.sc_ime_translate
            SensitiveTransform.Replies -> R.string.sc_ime_replies
            SensitiveTransform.Spoken -> R.string.sc_ime_say
        },
    )

    private fun chip(label: String, onClick: () -> Unit): Button = Button(context).apply {
        text = label
        isAllCaps = false
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        minHeight = dp(40)
        minimumHeight = dp(40)
        setPadding(dp(10), 0, dp(10), 0)
        setOnClickListener { onClick() }
    }

    private fun key(face: String, spoken: String, weight: Float, onClick: () -> Unit): Button = Button(context).apply {
        text = face
        contentDescription = spoken
        isAllCaps = false
        typeface = Typeface.DEFAULT_BOLD
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        minHeight = dp(52)
        minimumHeight = dp(52)
        layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, weight)
        setOnClickListener { onClick() }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun themeColor(attr: Int): Int {
        val out = TypedValue()
        return if (context.theme.resolveAttribute(attr, out, true)) out.data else 0xFF202124.toInt()
    }

    private companion object {
        fun themed(base: Context): Context {
            val night = (base.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
            return ContextThemeWrapper(base, if (night) android.R.style.Theme_DeviceDefault else android.R.style.Theme_DeviceDefault_Light)
        }
    }
}
