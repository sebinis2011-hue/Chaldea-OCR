package dev.chaldea.ocr.demo.capture

import android.content.Context
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import dev.chaldea.ocr.demo.TranslatedBlock
import kotlin.math.max
import kotlin.math.min

/** Small draggable translation panel kept above the OCR capture ROI. */
internal class FloatingTranslationOverlay(
    private val context: Context,
    private val windowManager: WindowManager,
) {
    private var root: LinearLayout? = null
    private var body: TextView? = null
    private var params: WindowManager.LayoutParams? = null
    private var attached = false
    private var paused = false
    private var lastText = ""

    fun show(blocks: List<TranslatedBlock>) {
        if (paused || blocks.isEmpty()) return
        lastText = blocks.filter { it.translation.isNotBlank() }
            .joinToString("\n\n") { it.translation }
            .take(MAX_OVERLAY_CHARS)
        if (lastText.isBlank()) return
        ensureAttached()
        body?.text = lastText
        root?.visibility = View.VISIBLE
    }

    fun hide() {
        root?.visibility = View.GONE
    }

    fun close() {
        val view = root
        if (view != null && attached) runCatching { windowManager.removeView(view) }
        attached = false
        root = null
        body = null
        params = null
    }

    fun isPaused(): Boolean = paused

    private fun ensureAttached() {
        if (attached) return
        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(10))
            background = GradientDrawable().apply {
                setColor(0xEE171923.toInt())
                cornerRadius = dp(14).toFloat()
                setStroke(dp(1), 0x885F6680.toInt())
            }
            elevation = dp(10).toFloat()
        }
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val title = TextView(context).apply {
            text = "CHALDEA · TRADUCCIÓN"
            textSize = 11f
            setTextColor(0xFFB8C4FF.toInt())
            setPadding(0, 0, dp(8), 0)
        }
        val spacer = View(context)
        val pauseButton = Button(context).apply {
            text = "Ⅱ"
            textSize = 12f
            minWidth = dp(40)
            setPadding(0, 0, 0, 0)
            setOnClickListener {
                paused = !paused
                text = if (paused) "▶" else "Ⅱ"
                if (paused) hide() else showTextAgain()
            }
        }
        val closeButton = Button(context).apply {
            text = "×"
            textSize = 16f
            minWidth = dp(40)
            setPadding(0, 0, 0, 0)
            setOnClickListener { hide() }
        }
        header.addView(title)
        header.addView(spacer, LinearLayout.LayoutParams(0, dp(36), 1f))
        header.addView(pauseButton)
        header.addView(closeButton)
        val text = TextView(context).apply {
            textSize = 15f
            setTextColor(0xFFFFFFFF.toInt())
            setLineSpacing(dp(2).toFloat(), 1f)
            maxLines = 7
            setPadding(dp(2), dp(4), dp(2), dp(2))
        }
        panel.addView(header)
        panel.addView(text)
        header.setOnTouchListener(DragListener(panel))
        root = panel
        body = text

        val metrics = context.resources.displayMetrics
        val width = min(metrics.widthPixels - dp(24), dp(520)).coerceAtLeast(dp(220))
        val windowType = if (android.os.Build.VERSION.SDK_INT >= 26) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
        val layout = WindowManager.LayoutParams(
            width,
            WindowManager.LayoutParams.WRAP_CONTENT,
            windowType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            x = 0
            y = dp(44)
        }
        params = layout
        windowManager.addView(panel, layout)
        attached = true
    }

    private fun showTextAgain() {
        if (lastText.isBlank()) return
        ensureAttached()
        body?.text = lastText
        root?.visibility = View.VISIBLE
    }

    private inner class DragListener(private val target: View) : View.OnTouchListener {
        private var startX = 0f
        private var startY = 0f
        private var initialX = 0
        private var initialY = 0

        override fun onTouch(view: View, event: MotionEvent): Boolean {
            val layout = params ?: return false
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    startX = event.rawX
                    startY = event.rawY
                    initialX = layout.x
                    initialY = layout.y
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    val horizontalLimit = max(0, (context.resources.displayMetrics.widthPixels - target.width) / 2)
                    layout.x = (initialX + (event.rawX - startX).toInt()).coerceIn(-horizontalLimit, horizontalLimit)
                    val maxTop = (context.resources.displayMetrics.heightPixels * 0.58f).toInt() -
                        target.height - dp(16)
                    layout.y = (initialY + (event.rawY - startY).toInt())
                        .coerceIn(dp(8), max(dp(8), maxTop))
                    runCatching { windowManager.updateViewLayout(target, layout) }
                    return true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> return true
            }
            return false
        }
    }

    private fun dp(value: Int): Int =
        (value * context.resources.displayMetrics.density).toInt()
    
    companion object {
        private const val MAX_OVERLAY_CHARS = 1800
    }
}
