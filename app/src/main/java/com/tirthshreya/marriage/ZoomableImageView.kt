package com.tirthshreya.marriage

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.RectF
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.ViewConfiguration
import android.view.animation.DecelerateInterpolator
import androidx.appcompat.widget.AppCompatImageView
import kotlin.math.abs

class ZoomableImageView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : AppCompatImageView(context, attrs, defStyleAttr) {

    var onSingleTapListener: (() -> Unit)? = null
    var onDismissDragListener: ((translationY: Float, progress: Float) -> Unit)? = null
    var onDismissReleaseListener: ((shouldDismiss: Boolean) -> Unit)? = null

    private val matrixValues = FloatArray(9)
    private val imageMatrixLocal = Matrix()
    private var baseScale = 1f
    private var currentScale = 1f
    private var rotationDegrees = 0f

    private var minScale = 1f
    private val maxScale = 4.5f
    private val doubleTapScale = 2.6f

    private var lastTouchX = 0f
    private var lastTouchY = 0f
    private var downTouchX = 0f
    private var downTouchY = 0f
    private var activePointerId = MotionEvent.INVALID_POINTER_ID
    private var isDragging = false
    private var isDismissDragging = false
    private var dismissOffsetY = 0f

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var zoomAnimator: ValueAnimator? = null

    private val scaleDetector = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
                zoomAnimator?.cancel()
                parent?.requestDisallowInterceptTouchEvent(true)
                return true
            }

            override fun onScale(detector: ScaleGestureDetector): Boolean {
                val desiredScale = (currentScale * detector.scaleFactor)
                    .coerceIn(minScale * 0.85f, maxScale)
                val factor = desiredScale / currentScale
                currentScale = desiredScale
                imageMatrixLocal.postScale(factor, factor, detector.focusX, detector.focusY)
                fixTranslation()
                imageMatrix = imageMatrixLocal
                return true
            }

            override fun onScaleEnd(detector: ScaleGestureDetector) {
                if (currentScale < minScale) {
                    animateScale(currentScale, minScale, width / 2f, height / 2f)
                }
            }
        }
    )

    private val gestureDetector = GestureDetector(
        context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                onSingleTapListener?.invoke()
                return true
            }

            override fun onDoubleTap(e: MotionEvent): Boolean {
                val target = if (currentScale > minScale + 0.15f) minScale else doubleTapScale
                animateScale(currentScale, target, e.x, e.y)
                return true
            }
        }
    )

    init {
        scaleType = ScaleType.MATRIX
        isClickable = true
        isFocusable = true
    }

    override fun setImageBitmap(bm: Bitmap?) {
        super.setImageBitmap(bm)
        fitImageToView()
    }

    fun setExtraRotation(degrees: Float) {
        rotationDegrees = ((degrees % 360f) + 360f) % 360f
        fitImageToView()
    }

    fun getExtraRotation(): Float = rotationDegrees

    fun resetZoomAndPosition() {
        zoomAnimator?.cancel()
        dismissOffsetY = 0f
        isDismissDragging = false
        translationY = 0f
        scaleX = 1f
        scaleY = 1f
        fitImageToView()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 0 && h > 0) fitImageToView()
    }

    private fun fitImageToView() {
        val d = drawable ?: return
        val vw = width.toFloat()
        val vh = height.toFloat()
        val dw = d.intrinsicWidth.toFloat()
        val dh = d.intrinsicHeight.toFloat()
        if (vw <= 0f || vh <= 0f || dw <= 0f || dh <= 0f) return

        val rotated = (rotationDegrees % 180f) != 0f
        val effectiveW = if (rotated) dh else dw
        val effectiveH = if (rotated) dw else dh

        baseScale = minOf(vw / effectiveW, vh / effectiveH)
        minScale = 1f
        currentScale = 1f

        imageMatrixLocal.reset()
        imageMatrixLocal.postTranslate(-dw / 2f, -dh / 2f)
        if (rotationDegrees != 0f) {
            imageMatrixLocal.postRotate(rotationDegrees)
        }
        imageMatrixLocal.postScale(baseScale, baseScale)
        imageMatrixLocal.postTranslate(vw / 2f, vh / 2f)
        imageMatrix = imageMatrixLocal
    }

    private fun getMappedRect(): RectF? {
        val d = drawable ?: return null
        val rect = RectF(0f, 0f, d.intrinsicWidth.toFloat(), d.intrinsicHeight.toFloat())
        imageMatrixLocal.mapRect(rect)
        return rect
    }

    private fun fixTranslation() {
        val rect = getMappedRect() ?: return
        val vw = width.toFloat()
        val vh = height.toFloat()
        var dx = 0f
        var dy = 0f

        when {
            rect.width() <= vw -> dx = (vw - rect.width()) / 2f - rect.left
            rect.left > 0f -> dx = -rect.left
            rect.right < vw -> dx = vw - rect.right
        }
        when {
            rect.height() <= vh -> dy = (vh - rect.height()) / 2f - rect.top
            rect.top > 0f -> dy = -rect.top
            rect.bottom < vh -> dy = vh - rect.bottom
        }
        imageMatrixLocal.postTranslate(dx, dy)
    }

    private fun animateScale(from: Float, to: Float, focusX: Float, focusY: Float) {
        zoomAnimator?.cancel()
        zoomAnimator = ValueAnimator.ofFloat(from, to).apply {
            duration = 230L
            interpolator = DecelerateInterpolator()
            var last = from
            addUpdateListener { anim ->
                val value = anim.animatedValue as Float
                val factor = value / last
                last = value
                currentScale = value
                imageMatrixLocal.postScale(factor, factor, focusX, focusY)
                fixTranslation()
                imageMatrix = imageMatrixLocal
            }
            start()
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (drawable == null) return super.onTouchEvent(event)

        scaleDetector.onTouchEvent(event)
        gestureDetector.onTouchEvent(event)

        val action = event.actionMasked
        when (action) {
            MotionEvent.ACTION_DOWN -> {
                activePointerId = event.getPointerId(0)
                lastTouchX = event.x
                lastTouchY = event.y
                downTouchX = event.x
                downTouchY = event.y
                isDragging = false
                isDismissDragging = false
                dismissOffsetY = 0f
                if (currentScale > minScale + 0.05f) {
                    parent?.requestDisallowInterceptTouchEvent(true)
                }
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
            }

            MotionEvent.ACTION_MOVE -> {
                if (scaleDetector.isInProgress || event.pointerCount > 1) {
                    parent?.requestDisallowInterceptTouchEvent(true)
                    isDismissDragging = false
                    return true
                }

                val idx = event.findPointerIndex(activePointerId)
                if (idx == -1) return true
                val x = event.getX(idx)
                val y = event.getY(idx)
                val dx = x - lastTouchX
                val dy = y - lastTouchY
                val totalDx = x - downTouchX
                val totalDy = y - downTouchY

                if (currentScale > minScale + 0.05f) {
                    val rect = getMappedRect()
                    if (rect != null) {
                        val canScrollLeft = rect.right > width + 2f
                        val canScrollRight = rect.left < -2f
                        val hittingLeftEdge = dx > 0f && !canScrollRight
                        val hittingRightEdge = dx < 0f && !canScrollLeft

                        if (abs(totalDx) > abs(totalDy) && (hittingLeftEdge || hittingRightEdge)) {
                            parent?.requestDisallowInterceptTouchEvent(false)
                        } else {
                            parent?.requestDisallowInterceptTouchEvent(true)
                            imageMatrixLocal.postTranslate(dx, dy)
                            fixTranslation()
                            imageMatrix = imageMatrixLocal
                        }
                    }
                } else {
                    // At 1x zoom: check if dragging vertically to dismiss
                    if (!isDragging && (abs(totalDx) > touchSlop || abs(totalDy) > touchSlop)) {
                        isDragging = true
                        if (totalDy > 0f && abs(totalDy) > abs(totalDx) * 1.25f) {
                            isDismissDragging = true
                            parent?.requestDisallowInterceptTouchEvent(true)
                        } else {
                            isDismissDragging = false
                            parent?.requestDisallowInterceptTouchEvent(false)
                        }
                    }

                    if (isDismissDragging) {
                        dismissOffsetY = (y - downTouchY).coerceAtLeast(0f)
                        val progress = (dismissOffsetY / (height * 0.35f)).coerceIn(0f, 1f)
                        val shrink = 1f - progress * 0.14f
                        translationY = dismissOffsetY
                        scaleX = shrink
                        scaleY = shrink
                        onDismissDragListener?.invoke(dismissOffsetY, progress)
                    }
                }

                lastTouchX = x
                lastTouchY = y
            }

            MotionEvent.ACTION_POINTER_UP -> {
                val pointerIndex = event.actionIndex
                val pointerId = event.getPointerId(pointerIndex)
                if (pointerId == activePointerId) {
                    val newIndex = if (pointerIndex == 0) 1 else 0
                    if (newIndex < event.pointerCount) {
                        activePointerId = event.getPointerId(newIndex)
                        lastTouchX = event.getX(newIndex)
                        lastTouchY = event.getY(newIndex)
                    }
                }
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                activePointerId = MotionEvent.INVALID_POINTER_ID
                if (isDismissDragging) {
                    val shouldDismiss = dismissOffsetY > height * 0.20f
                    isDismissDragging = false
                    if (shouldDismiss) {
                        onDismissReleaseListener?.invoke(true)
                    } else {
                        animate().translationY(0f).scaleX(1f).scaleY(1f)
                            .setDuration(180L).start()
                        onDismissReleaseListener?.invoke(false)
                    }
                }
                isDragging = false
                parent?.requestDisallowInterceptTouchEvent(false)
            }
        }
        return true
    }

    override fun canScrollHorizontally(direction: Int): Boolean {
        if (currentScale <= minScale + 0.05f) return false
        val rect = getMappedRect() ?: return false
        return if (direction < 0) {
            rect.left < -2f
        } else {
            rect.right > width + 2f
        }
    }
}
