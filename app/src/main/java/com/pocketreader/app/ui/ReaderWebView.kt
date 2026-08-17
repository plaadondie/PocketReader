package com.pocketreader.app.ui

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.webkit.WebView
import kotlin.math.abs
import kotlin.math.hypot

/**
 * 阅读用 WebView：
 * - 快速单击 → 延迟 onWordTap(x, y)（查词）
 * - 快速连续双击（380ms 内、位移 <70px）→ 取消单击，触发 onSentenceTap(x, y)（译句）
 * - 滑动/长按不干扰
 */
class ReaderWebView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : WebView(context, attrs) {

    /** 单击回调（触发在 330ms 延迟后，若期间被判定为双击则取消） */
    var onWordTap: ((Int, Int) -> Unit)? = null

    /** 双击回调 */
    var onSentenceTap: ((Int, Int) -> Unit)? = null

    /** 滚动回调（用于滑动时自动进入沉浸） */
    var onScroll: ((Int, Int) -> Unit)? = null

    private val doubleTapWindowMs = 380L
    private val doubleTapSlopPx = 70f
    private val singleTapDelayMs = 330L
    private val maxTapDurationMs = 300L

    private val handler = Handler(Looper.getMainLooper())
    private var downX = 0f
    private var downY = 0f
    private var moved = false
    private var lastTapTime = 0L
    private var lastTapX = 0f
    private var lastTapY = 0f
    private var pendingSingle: Runnable? = null

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                moved = false
            }

            MotionEvent.ACTION_MOVE -> {
                if (!moved) {
                    val slop = ViewConfiguration.get(context).scaledTouchSlop
                    if (abs(event.x - downX) > slop || abs(event.y - downY) > slop) {
                        moved = true
                        cancelPendingSingle()
                    }
                }
            }

            MotionEvent.ACTION_UP -> {
                val quick = event.eventTime - event.downTime < maxTapDurationMs
                if (!moved && quick) {
                    val now = System.currentTimeMillis()
                    cancelPendingSingle()
                    val isDouble = lastTapTime != 0L &&
                        now - lastTapTime < doubleTapWindowMs &&
                        hypot(event.x - lastTapX, event.y - lastTapY) < doubleTapSlopPx
                    if (isDouble) {
                        lastTapTime = 0L
                        performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                        onSentenceTap?.invoke(event.x.toInt(), event.y.toInt())
                    } else {
                        lastTapTime = now
                        lastTapX = event.x
                        lastTapY = event.y
                        val x = event.x.toInt()
                        val y = event.y.toInt()
                        val r = Runnable {
                            pendingSingle = null
                            onWordTap?.invoke(x, y)
                        }
                        pendingSingle = r
                        handler.postDelayed(r, singleTapDelayMs)
                    }
                } else {
                    cancelPendingSingle()
                }
            }

            MotionEvent.ACTION_CANCEL -> cancelPendingSingle()
        }
        return super.onTouchEvent(event)
    }

    override fun onScrollChanged(l: Int, t: Int, oldl: Int, oldt: Int) {
        super.onScrollChanged(l, t, oldl, oldt)
        onScroll?.invoke(t, oldt)
    }

    override fun onDetachedFromWindow() {
        cancelPendingSingle()
        super.onDetachedFromWindow()
    }

    private fun cancelPendingSingle() {
        pendingSingle?.let {
            handler.removeCallbacks(it)
            pendingSingle = null
        }
    }
}