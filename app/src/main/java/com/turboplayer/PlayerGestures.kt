package com.turboplayer

import android.content.Context
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import kotlin.math.abs

/** Translates raw touches on the video surface into player actions. */
class PlayerGestures(context: Context, private val host: Host) : View.OnTouchListener {

    enum class Zone { START, CENTER, END }

    interface Host {
        fun isZoomed(): Boolean
        fun onSingleTap()
        fun onDoubleTap(zone: Zone)
        fun onSeekStart()
        fun onSeekDrag(fraction: Float)
        fun onSeekEnd()
        fun onVolumeDrag(delta: Float)
        fun onBrightnessDrag(delta: Float)
        fun onLongPressStart()
        fun onLongPressEnd()
        fun onZoom(factor: Float)
        fun onPan(dx: Float, dy: Float)
        fun onGestureEnd()
    }

    private enum class Mode { NONE, SEEK, VOLUME, BRIGHTNESS, PAN }

    private var mode = Mode.NONE
    private var longPressActive = false
    private var viewWidth = 1
    private var viewHeight = 1

    private val scaleDetector = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                host.onZoom(detector.scaleFactor)
                return true
            }
        },
    )

    private val gestureDetector = GestureDetector(
        context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent): Boolean = true

            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                host.onSingleTap()
                return true
            }

            override fun onDoubleTap(e: MotionEvent): Boolean {
                host.onDoubleTap(zoneOf(e.x))
                return true
            }

            override fun onLongPress(e: MotionEvent) {
                if (mode == Mode.NONE && !scaleDetector.isInProgress) {
                    longPressActive = true
                    host.onLongPressStart()
                }
            }

            override fun onScroll(
                e1: MotionEvent?,
                e2: MotionEvent,
                distanceX: Float,
                distanceY: Float,
            ): Boolean {
                if (e1 == null || e2.pointerCount > 1 || scaleDetector.isInProgress || longPressActive) {
                    return false
                }
                if (mode == Mode.NONE) {
                    mode = pickMode(e1, e2)
                    if (mode == Mode.SEEK) host.onSeekStart()
                }
                when (mode) {
                    Mode.SEEK -> host.onSeekDrag((e2.x - e1.x) / viewWidth)
                    Mode.VOLUME -> host.onVolumeDrag(distanceY / viewHeight)
                    Mode.BRIGHTNESS -> host.onBrightnessDrag(distanceY / viewHeight)
                    Mode.PAN -> host.onPan(-distanceX, -distanceY)
                    Mode.NONE -> Unit
                }
                return true
            }
        },
    )

    override fun onTouch(v: View, event: MotionEvent): Boolean {
        viewWidth = v.width.coerceAtLeast(1)
        viewHeight = v.height.coerceAtLeast(1)
        scaleDetector.onTouchEvent(event)
        gestureDetector.onTouchEvent(event)
        if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
            finishGesture()
        }
        return true
    }

    private fun finishGesture() {
        if (mode == Mode.SEEK) host.onSeekEnd()
        if (longPressActive) host.onLongPressEnd()
        mode = Mode.NONE
        longPressActive = false
        host.onGestureEnd()
    }

    private fun pickMode(start: MotionEvent, current: MotionEvent): Mode = when {
        host.isZoomed() -> Mode.PAN
        abs(current.x - start.x) > abs(current.y - start.y) -> Mode.SEEK
        start.x < viewWidth / 2f -> Mode.BRIGHTNESS
        else -> Mode.VOLUME
    }

    private fun zoneOf(x: Float): Zone = when {
        x < viewWidth * SIDE_ZONE -> Zone.START
        x > viewWidth * (1f - SIDE_ZONE) -> Zone.END
        else -> Zone.CENTER
    }

    private companion object {
        const val SIDE_ZONE = 0.35f
    }
}
