package com.example.mania4k.ui.widget

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ComposeShader
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View

class HsvColorPickerView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val hsv = floatArrayOf(188f, 0.83f, 1.0f) // Default cyan
    private var onColorChanged: ((color: Int) -> Unit)? = null

    private val svRect = RectF()
    private val hueRect = RectF()

    private val svPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val huePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f
        color = Color.parseColor("#334155")
    }
    private val selectorOuterPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f
        color = Color.WHITE
    }
    private val selectorInnerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.5f
        color = Color.parseColor("#0B0F1A")
    }

    private var svShaderCache: Shader? = null
    private var lastHueForShader: Float = -1f
    private var activeDragZone: Int = 0 // 1 = SV box, 2 = Hue bar

    private val hueSpectrum = intArrayOf(
        Color.RED, Color.YELLOW, Color.GREEN,
        Color.CYAN, Color.BLUE, Color.MAGENTA, Color.RED
    )

    init {
        setLayerType(LAYER_TYPE_SOFTWARE, null)
    }

    fun setOnColorChangedListener(listener: (Int) -> Unit) {
        onColorChanged = listener
    }

    fun setColor(color: Int) {
        Color.colorToHSV(color, hsv)
        lastHueForShader = -1f
        invalidate()
    }

    fun getColor(): Int = Color.HSVToColor(hsv)

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || h <= 0) return

        val pad = 4f
        val gap = 14f
        val hueWidth = 26f.coerceAtMost(w * 0.14f)

        svRect.set(
            pad,
            pad,
            (w - pad - gap - hueWidth).coerceAtLeast(pad + 20f),
            h - pad
        )
        hueRect.set(
            svRect.right + gap,
            pad,
            w - pad,
            h - pad
        )

        huePaint.shader = LinearGradient(
            hueRect.left, hueRect.top,
            hueRect.left, hueRect.bottom,
            hueSpectrum, null, Shader.TileMode.CLAMP
        )
        lastHueForShader = -1f
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (svRect.width() <= 0f || svRect.height() <= 0f) return

        if (svShaderCache == null || lastHueForShader != hsv[0]) {
            val pureHueColor = Color.HSVToColor(floatArrayOf(hsv[0], 1f, 1f))
            val satShader = LinearGradient(
                svRect.left, svRect.top,
                svRect.right, svRect.top,
                Color.WHITE, pureHueColor, Shader.TileMode.CLAMP
            )
            val valShader = LinearGradient(
                svRect.left, svRect.top,
                svRect.left, svRect.bottom,
                Color.TRANSPARENT, Color.BLACK, Shader.TileMode.CLAMP
            )
            svShaderCache = ComposeShader(satShader, valShader, PorterDuff.Mode.SRC_OVER)
            svPaint.shader = svShaderCache
            lastHueForShader = hsv[0]
        }

        val radius = 12f
        // 1. Saturation / Value 2D Canvas
        canvas.drawRoundRect(svRect, radius, radius, svPaint)
        canvas.drawRoundRect(svRect, radius, radius, borderPaint)

        // 2. Hue Spectrum Bar
        canvas.drawRoundRect(hueRect, radius, radius, huePaint)
        canvas.drawRoundRect(hueRect, radius, radius, borderPaint)

        // 3. SV Selector Ring
        val selX = svRect.left + hsv[1].coerceIn(0f, 1f) * svRect.width()
        val selY = svRect.top + (1f - hsv[2].coerceIn(0f, 1f)) * svRect.height()
        canvas.drawCircle(selX, selY, 10f, selectorOuterPaint)
        canvas.drawCircle(selX, selY, 8f, selectorInnerPaint)

        // 4. Hue Indicator Pill
        val hueY = hueRect.top + (hsv[0].coerceIn(0f, 360f) / 360f) * hueRect.height()
        canvas.drawRoundRect(
            hueRect.left - 3f, hueY - 4f,
            hueRect.right + 3f, hueY + 4f,
            4f, 4f, selectorOuterPaint
        )
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                activeDragZone = when {
                    event.x >= hueRect.left - 10f -> 2
                    svRect.contains(event.x, event.y) || event.x < hueRect.left -> 1
                    else -> 0
                }
                if (activeDragZone != 0) {
                    handleTouchPoint(event.x, event.y)
                    return true
                }
            }

            MotionEvent.ACTION_MOVE -> {
                if (activeDragZone != 0) {
                    parent?.requestDisallowInterceptTouchEvent(true)
                    handleTouchPoint(event.x, event.y)
                    return true
                }
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (activeDragZone != 0) {
                    performClick()
                }
                activeDragZone = 0
                parent?.requestDisallowInterceptTouchEvent(false)
            }
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private fun handleTouchPoint(x: Float, y: Float) {
        if (activeDragZone == 1) {
            val s = ((x - svRect.left) / svRect.width()).coerceIn(0f, 1f)
            val v = (1f - (y - svRect.top) / svRect.height()).coerceIn(0f, 1f)
            hsv[1] = s
            hsv[2] = v
        } else if (activeDragZone == 2) {
            val h = (((y - hueRect.top) / hueRect.height()) * 360f).coerceIn(0f, 360f)
            hsv[0] = h
        }
        invalidate()
        onColorChanged?.invoke(getColor())
    }
}
