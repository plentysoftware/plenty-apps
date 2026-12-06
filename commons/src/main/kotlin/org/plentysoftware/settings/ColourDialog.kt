package org.plentysoftware.settings

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ComposeShader
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.SweepGradient
import android.text.Editable
import android.text.InputFilter
import android.text.TextWatcher
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import org.plentysoftware.theme.PlentyTheme
import org.fossify.commons.R
import org.fossify.commons.activities.BaseSimpleActivity
import org.fossify.commons.extensions.getAlertDialogBuilder
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.commons.extensions.setupDialogStuff
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

/**
 * Picks a colour: a row of ready-made colours, plus a colour wheel with a brightness slider and a colour
 * code box for anything else. The ready-made colours and the code box work with a screen reader; the
 * wheel is there for people who can see it.
 */
class ColourDialog(
    private val activity: BaseSimpleActivity,
    title: String,
    palette: List<Int>,
    current: Int,
    private val callback: (Int) -> Unit,
) {
    private var colour = current or 0xFF000000.toInt()
    private var dialog: AlertDialog? = null
    private val swatches = ArrayList<Pair<View, Int>>()
    private lateinit var wheel: ColourWheelView
    private lateinit var brightness: SeekBar
    private lateinit var preview: View
    private lateinit var hex: EditText
    private var updatingHex = false

    private fun dp(v: Int) = (v * activity.resources.displayMetrics.density).toInt()

    init {
        val textColor = activity.getProperTextColor()
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(4))
        }

        val grid = GridLayout(activity).apply { columnCount = 4 }
        palette.forEach { swatchColour ->
            val swatch = View(activity).apply {
                setBackgroundResource(R.drawable.plenty_round)
                backgroundTintList = ColorStateList.valueOf(swatchColour)
                layoutParams = GridLayout.LayoutParams().apply {
                    width = dp(52)
                    height = dp(52)
                    setMargins(dp(6), dp(6), dp(6), dp(6))
                }
                isFocusable = true
                isClickable = true
                setOnClickListener { select(swatchColour, fromWheel = false) }
            }
            swatches.add(swatch to swatchColour)
            grid.addView(swatch)
        }
        root.addView(grid)

        root.addView(TextView(activity).apply {
            setText(R.string.plenty_custom_colour)
            setTextColor(textColor)
            textSize = 15f
            setPadding(0, dp(16), 0, dp(4))
        })
        root.addView(TextView(activity).apply {
            setText(R.string.plenty_colour_wheel_hint)
            setTextColor(textColor)
            alpha = 0.75f
            textSize = 13f
        })

        wheel = ColourWheelView(activity).apply {
            layoutParams = LinearLayout.LayoutParams(dp(220), dp(220)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                topMargin = dp(12)
            }
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            onPick = { hue, saturation -> fromWheel(hue, saturation) }
        }
        root.addView(wheel)

        brightness = SeekBar(activity).apply {
            max = 100
            contentDescription = activity.getString(R.string.plenty_brightness)
            progressTintList = ColorStateList.valueOf(activity.getProperPrimaryColor())
            thumbTintList = ColorStateList.valueOf(activity.getProperPrimaryColor())
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48))
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (fromUser) {
                        val hsv = hsv(colour)
                        hsv[2] = progress / 100f
                        select(Color.HSVToColor(hsv), fromWheel = true)
                    }
                }

                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {}
            })
        }
        root.addView(brightness)

        val codeLine = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        preview = View(activity).apply {
            setBackgroundResource(R.drawable.plenty_round)
            layoutParams = LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginEnd = dp(12) }
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        hex = EditText(activity).apply {
            hint = "#2FBF71"
            contentDescription = activity.getString(R.string.plenty_hex_colour)
            setTextColor(textColor)
            org.plentysoftware.ui.PlentyUi.readableHint(this)
            filters = arrayOf(InputFilter.LengthFilter(7))
            isSingleLine = true
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    if (updatingHex) return
                    parse(s?.toString())?.let { select(it, fromWheel = false, fromHex = true) }
                }
            })
        }
        codeLine.addView(preview)
        codeLine.addView(hex)
        root.addView(codeLine)

        val scroll = android.widget.ScrollView(activity).apply { addView(root) }
        activity.getAlertDialogBuilder()
            .setPositiveButton(R.string.ok) { _, _ -> callback(colour) }
            .setNegativeButton(R.string.cancel, null)
            .apply {
                activity.setupDialogStuff(scroll, this, titleText = title) { dialog = it }
            }

        select(colour, fromWheel = false)
    }

    private fun hsv(c: Int) = FloatArray(3).also { Color.colorToHSV(c, it) }

    private fun fromWheel(hue: Float, saturation: Float) {
        val value = brightness.progress / 100f
        select(Color.HSVToColor(floatArrayOf(hue, saturation, if (value == 0f) 1f else value)), fromWheel = true)
    }

    private fun select(newColour: Int, fromWheel: Boolean, fromHex: Boolean = false) {
        colour = newColour or 0xFF000000.toInt()
        val hsv = hsv(colour)
        if (!fromWheel) {
            wheel.setPicked(hsv[0], hsv[1])
            brightness.progress = (hsv[2] * 100).toInt()
        } else {
            wheel.setPicked(hsv[0], hsv[1])
        }
        preview.backgroundTintList = ColorStateList.valueOf(colour)
        if (!fromHex) {
            updatingHex = true
            hex.setText(code(colour))
            updatingHex = false
        }
        swatches.forEach { (view, swatchColour) ->
            val selected = swatchColour or 0xFF000000.toInt() == colour
            view.foreground = if (selected) activity.getDrawable(R.drawable.ic_check_vector)?.mutate()?.apply {
                setTint(PlentyTheme.onColor(swatchColour))
            } else null
            view.contentDescription = if (selected) {
                activity.getString(R.string.plenty_colour_selected, describe(activity, swatchColour))
            } else {
                activity.getString(R.string.plenty_colour_swatch, describe(activity, swatchColour))
            }
        }
    }

    companion object {
        fun code(colour: Int) = String.format("#%06X", colour and 0xFFFFFF)

        fun parse(text: String?): Int? {
            val clean = text?.trim()?.removePrefix("#") ?: return null
            if (clean.length != 6) return null
            return clean.toLongOrNull(16)?.toInt()?.or(0xFF000000.toInt())
        }

        /** Words a screen reader can say for a colour: a rough name plus its code. */
        fun describe(context: Context, colour: Int): String {
            val hsv = FloatArray(3).also { Color.colorToHSV(colour, it) }
            val name = when {
                hsv[2] < 0.12f -> "Black"
                hsv[1] < 0.12f && hsv[2] > 0.9f -> "White"
                hsv[1] < 0.15f -> "Grey"
                else -> when (hsv[0]) {
                    in 0f..15f, in 345f..360f -> "Red"
                    in 15f..40f -> "Orange"
                    in 40f..65f -> "Yellow"
                    in 65f..160f -> "Green"
                    in 160f..195f -> "Teal"
                    in 195f..255f -> "Blue"
                    in 255f..290f -> "Purple"
                    else -> "Pink"
                }
            }
            val shade = when {
                hsv[2] < 0.4f && name != "Black" -> "Dark "
                hsv[2] > 0.85f && hsv[1] < 0.5f && name != "White" && name != "Grey" -> "Light "
                else -> ""
            }
            val words = if (shade.isEmpty()) name else shade + name.lowercase()
            return "$words ${code(colour)}"
        }
    }
}

/** A round hue and saturation wheel. Touch or drag to pick. */
class ColourWheelView(context: Context) : View(context) {
    var onPick: ((hue: Float, saturation: Float) -> Unit)? = null
    private var hue = 0f
    private var saturation = 0f
    private val wheelPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val markerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3 * context.resources.displayMetrics.density
    }

    fun setPicked(hue: Float, saturation: Float) {
        this.hue = hue
        this.saturation = saturation
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        val cx = w / 2f
        val cy = h / 2f
        val radius = min(cx, cy)
        val colours = IntArray(13) { Color.HSVToColor(floatArrayOf((it * 30f) % 360f, 1f, 1f)) }
        val sweep = SweepGradient(cx, cy, colours, null)
        val radial = RadialGradient(cx, cy, radius, Color.WHITE, 0x00FFFFFF, Shader.TileMode.CLAMP)
        wheelPaint.shader = ComposeShader(sweep, radial, PorterDuff.Mode.SRC_OVER)
    }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val radius = min(cx, cy)
        canvas.drawCircle(cx, cy, radius, wheelPaint)
        val angle = Math.toRadians(hue.toDouble())
        val x = cx + (cos(angle) * saturation * radius).toFloat()
        val y = cy + (sin(angle) * saturation * radius).toFloat()
        markerPaint.color = Color.BLACK
        canvas.drawCircle(x, y, radius * 0.08f, markerPaint)
        markerPaint.color = Color.WHITE
        canvas.drawCircle(x, y, radius * 0.08f - markerPaint.strokeWidth, markerPaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val cx = width / 2f
        val cy = height / 2f
        val radius = min(cx, cy)
        val dx = event.x - cx
        val dy = event.y - cy
        hue = ((Math.toDegrees(atan2(dy, dx).toDouble()) + 360) % 360).toFloat()
        saturation = (hypot(dx, dy) / radius).coerceIn(0f, 1f)
        invalidate()
        onPick?.invoke(hue, saturation)
        parent?.requestDisallowInterceptTouchEvent(event.action != MotionEvent.ACTION_UP)
        if (event.action == MotionEvent.ACTION_UP) performClick()
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }
}
