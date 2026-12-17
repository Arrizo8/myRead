package com.huqp.read.reader.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isFinite
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

/** 翻页方向 */
enum class TurnDirection { NONE, NEXT, PREV }

/** 纸背淡化罩层的不透明度（越大镜像文字越淡） */
private const val BACK_FADE_ALPHA = 0.72f

/**
 * 仿真卷页状态机 + 曲面数学，移植自 legado：
 * `sharedUiMain/.../delegate/SimulationPageDelegateCompose.kt`
 * （贝塞尔控制点、区域路径、镜像矩阵、四组阴影渐变均为逐行照搬）。
 *
 * 与 legado 原版的三处差异（有意为之的简化）：
 * 1. 不依赖 legado 的 ViewModel / autoPager / 触摸分发层，手势由 Compose 侧直接喂入；
 * 2. 动画进行中被打断时直接回弹当前页（原版是 fillPage 补页），实现更简单；
 * 3. 拖动中强制页脚位置的逻辑改为赋值后覆盖（原版在 KMP 移植里被基类覆盖成了死代码）。
 */
class CurlPageState(
    private val scope: CoroutineScope,
    private val animationSpeed: Int = 400,
) {
    // ---- 视图尺寸 ----
    var viewWidth = 0; private set
    var viewHeight = 0; private set

    fun setViewSize(width: Int, height: Int) {
        if (width == viewWidth && height == viewHeight) return
        viewWidth = width
        viewHeight = height
        mMaxLength = hypot(width.toDouble(), height.toDouble()).toFloat()
    }

    // ---- 对外可观察状态（Compose state，驱动重绘） ----
    var touchX by mutableStateOf(0.1f); private set
    var touchY by mutableStateOf(0.1f); private set
    var direction by mutableStateOf(TurnDirection.NONE); private set
    /** 是否正在翻页（拖动中或动画中）；false 时直接渲染当前页 */
    var turning by mutableStateOf(false); private set

    // ---- 由 ReaderScreen 装配的回调 ----
    var hasNext: () -> Boolean = { false }
    var hasPrev: () -> Boolean = { false }
    /** 动画完成且非取消：调用方真正换页 */
    var onCommit: (TurnDirection) -> Unit = {}

    // ---- 手势内部状态 ----
    private var startX = 0f
    private var startY = 0f
    private var lastX = 0f
    private var isMoved = false
    private var isCancel = false
    private var animJob: Job? = null
    /** 在途动画是否为「回弹取消」性质（true 时收尾不提交翻页） */
    private var animIsCancel = false

    // ---- 贝塞尔曲线状态字段（照搬 legado） ----
    private var mTouchX = 0.1f
    private var mTouchY = 0.1f
    private var mCornerX = 1
    private var mCornerY = 1

    val path0 = Path()      // 翻起区域边界（当前页用它挖空）
    val pathNext = Path()   // 露出的下一页区域
    val pathBack = Path()   // 翻起页背面区域
    private val pathShadow = Path() // 前面阴影区域

    val mirrorMatrix = Matrix()

    private var mBezierStart1 = Offset.Zero
    private var mBezierControl1 = Offset.Zero
    private var mBezierVertex1 = Offset.Zero
    private var mBezierEnd1 = Offset.Zero
    private var mBezierStart2 = Offset.Zero
    private var mBezierControl2 = Offset.Zero
    private var mBezierVertex2 = Offset.Zero
    private var mBezierEnd2 = Offset.Zero

    private var mDegrees = 0f
    private var mTouchToCornerDis = 0f
    private var mIsRtOrLb = false
    private var mMaxLength = 0f

    /** calcPoints 产出是否有效（交点求解可能除零，无效时退化为整页直出） */
    var pointsValid = false; private set

    // ==================== 手势入口 ====================

    /** 手指按下（detectDragGestures.onDragStart，参数为按下点） */
    fun onPress(x: Float, y: Float) {
        // 快速连续滑动：先把在途翻页动画落账（提交其翻页结果），再开始新手势。
        // 与 tapNext/tapPrev 的连点处理同理：只取消不提交的话，每一滑都会吞掉
        // 上一次的翻页结果，只有最后一滑生效，看起来就是一直卡在同一页。
        commitPendingAnimation()
        isMoved = false
        isCancel = false
        direction = TurnDirection.NONE
        turning = false
        startX = x
        startY = y
        lastX = x
        touchX = x
        touchY = y
        calcCornerXY(x, y)
    }

    /** 拖动中（change.position，元素内绝对坐标） */
    fun onDrag(x: Float, y: Float) {
        if (!isMoved) {
            val deltaX = x - startX
            val deltaY = y - startY
            isMoved = deltaX * deltaX + deltaY * deltaY > 0f
            if (isMoved) {
                if (deltaX > 0) {
                    if (!hasPrev()) { isMoved = false; return }
                    applyDirection(TurnDirection.PREV)
                } else {
                    if (!hasNext()) { isMoved = false; return }
                    applyDirection(TurnDirection.NEXT)
                }
                startX = x
                lastX = x
            }
        }
        if (isMoved) {
            isCancel = if (direction == TurnDirection.NEXT) x > lastX else x < lastX
            touchX = x
            touchY = y
            // 强制页脚位置（legado 意图：中段横滑从下角卷起；上一页一律下角）
            if ((startY > viewHeight / 3 && startY < viewHeight * 2 / 3) ||
                direction == TurnDirection.PREV
            ) {
                touchY = viewHeight.toFloat()
            }
            if (startY > viewHeight / 3 && startY < viewHeight / 2 &&
                direction == TurnDirection.NEXT
            ) {
                touchY = 1f
            }
            turning = true
            lastX = x
        }
    }

    /** 松手：按当前方向/取消态起收尾动画 */
    fun onRelease() {
        if (!isMoved || direction == TurnDirection.NONE) return
        var dx: Float
        val dy: Float
        if (isCancel) {
            dx = if (mCornerX > 0 && direction == TurnDirection.NEXT) {
                viewWidth - touchX
            } else {
                -touchX
            }
            if (direction != TurnDirection.NEXT) dx = -(viewWidth + touchX)
            dy = if (mCornerY > 0) viewHeight - touchY else -touchY
        } else {
            dx = if (mCornerX > 0 && direction == TurnDirection.NEXT) {
                -(viewWidth + touchX)
            } else {
                viewWidth - touchX
            }
            // 防止 touchY 最终变为 0
            dy = if (mCornerY > 0) viewHeight - touchY else 1 - touchY
        }
        animateTouch(dx, dy)
    }

    /** 拖动被打断（如被其他手势抢走）：立即回弹 */
    fun cancelImmediately() {
        animJob?.cancel()
        turning = false
        direction = TurnDirection.NONE
    }

    /** 点击右侧：从右下角/右上角自动卷起翻到下一页 */
    fun tapNext(tapY: Float = viewHeight * 0.9f) {
        // 快速连点：先把在途翻页落账（提交其翻页结果），再响应本次点击。
        // 否则每次点击都只是取消并重启动画，动画永远走不到提交点，卡死在同一页。
        commitPendingAnimation()
        if (!hasNext()) return
        val y = if (tapY > viewHeight / 2) viewHeight * 0.9f else 1f
        startX = viewWidth * 0.9f
        startY = y
        lastX = startX
        touchX = startX
        touchY = y
        isMoved = true
        isCancel = false
        direction = TurnDirection.NEXT
        calcCornerXY(startX, y)
        animateTouch(
            dx = -(viewWidth + touchX),
            dy = if (mCornerY > 0) viewHeight - touchY else 1 - touchY,
        )
    }

    /** 点击左侧：上一页从右下角卷回 */
    fun tapPrev() {
        commitPendingAnimation() // 同 tapNext：快速连点先落账
        if (!hasPrev()) return
        startX = 0f
        startY = viewHeight.toFloat()
        lastX = 0f
        touchX = 0f
        touchY = viewHeight.toFloat()
        isMoved = true
        isCancel = false
        direction = TurnDirection.PREV
        calcCornerXY(viewWidth.toFloat(), viewHeight.toFloat())
        animateTouch(
            dx = viewWidth - touchX,
            dy = if (mCornerY > 0) viewHeight - touchY else 1 - touchY,
        )
    }

    private fun animateTouch(dx: Float, dy: Float) {
        val fromX = touchX
        val fromY = touchY
        val dir = direction
        animIsCancel = isCancel
        turning = true
        animJob = scope.launch {
            Animatable(0f).animateTo(1f, tween(animationSpeed, easing = LinearEasing)) {
                touchX = fromX + dx * value
                touchY = fromY + dy * value
            }
            turning = false
            direction = TurnDirection.NONE
            if (!animIsCancel && dir != TurnDirection.NONE) onCommit(dir)
        }
    }

    /**
     * 有在途翻页动画时立即收尾：取消其动画并同步提交翻页结果（回弹性质除外）。
     * 让快速连点逐页生效 —— 每次点击 = 上一动画落账 + 新动画起步。
     */
    private fun commitPendingAnimation() {
        val job = animJob ?: return
        if (!job.isActive) return
        job.cancel()
        turning = false
        val dir = direction
        direction = TurnDirection.NONE
        if (!animIsCancel && dir != TurnDirection.NONE) onCommit(dir)
    }

    private fun applyDirection(dir: TurnDirection) {
        direction = dir
        when (dir) {
            TurnDirection.PREV -> {
                // 上一页滑动不出现对角
                if (startX > viewWidth / 2) {
                    calcCornerXY(startX, viewHeight.toFloat())
                } else {
                    calcCornerXY(viewWidth - startX, viewHeight.toFloat())
                }
            }
            TurnDirection.NEXT -> {
                if (viewWidth / 2 > startX) {
                    calcCornerXY(viewWidth - startX, startY)
                }
            }
            else -> Unit
        }
    }

    // ==================== 曲面数学（照搬 legado） ====================

    private fun calcCornerXY(x: Float, y: Float) {
        mCornerX = if (x <= viewWidth / 2) 0 else viewWidth
        mCornerY = if (y <= viewHeight / 2) 0 else viewHeight
        mIsRtOrLb = (mCornerX == 0 && mCornerY == viewHeight) ||
            (mCornerY == 0 && mCornerX == viewWidth)
    }

    /** 每帧调用：按 touchX/touchY 计算贝塞尔控制点与三条区域路径 */
    fun calcPoints() {
        mTouchX = touchX
        mTouchY = touchY

        val middleX = (mTouchX + mCornerX) / 2
        val middleY = (mTouchY + mCornerY) / 2
        mBezierControl1 = Offset(
            x = middleX - (mCornerY - middleY) * (mCornerY - middleY) / (mCornerX - middleX),
            y = mCornerY.toFloat(),
        )
        mBezierControl2 = Offset(
            x = mCornerX.toFloat(),
            y = middleY - (mCornerX - middleX) * (mCornerX - middleX) /
                (if (mCornerY - middleY == 0f) 0.1f else (mCornerY - middleY)),
        )
        mBezierStart1 = Offset(
            x = mBezierControl1.x - (mCornerX - mBezierControl1.x) / 2,
            y = mCornerY.toFloat(),
        )

        // 固定左边上下两个点
        if (mTouchX > 0 && mTouchX < viewWidth) {
            if (mBezierStart1.x < 0 || mBezierStart1.x > viewWidth) {
                if (mBezierStart1.x < 0) {
                    mBezierStart1 = Offset(viewWidth - mBezierStart1.x, mBezierStart1.y)
                }
                val f1 = abs(mCornerX - mTouchX)
                val f2 = viewWidth * f1 / mBezierStart1.x
                mTouchX = abs(mCornerX - f2)
                val f3 = abs(mCornerX - mTouchX) * abs(mCornerY - mTouchY) / f1
                mTouchY = abs(mCornerY - f3)
                val midX2 = (mTouchX + mCornerX) / 2
                val midY2 = (mTouchY + mCornerY) / 2
                mBezierControl1 = Offset(
                    x = midX2 - (mCornerY - midY2) * (mCornerY - midY2) / (mCornerX - midX2),
                    y = mCornerY.toFloat(),
                )
                mBezierControl2 = Offset(
                    x = mCornerX.toFloat(),
                    y = midY2 - (mCornerX - midX2) * (mCornerX - midX2) /
                        (if (mCornerY - midY2 == 0f) 0.1f else (mCornerY - midY2)),
                )
                mBezierStart1 = Offset(
                    x = mBezierControl1.x - (mCornerX - mBezierControl1.x) / 2,
                    y = mCornerY.toFloat(),
                )
            }
        }
        mBezierStart2 = Offset(
            x = mCornerX.toFloat(),
            y = mBezierControl2.y - (mCornerY - mBezierControl2.y) / 2,
        )

        mTouchToCornerDis = hypot(
            (mTouchX - mCornerX).toDouble(),
            (mTouchY - mCornerY).toDouble(),
        ).toFloat()

        mBezierEnd1 = getCross(
            Offset(mTouchX, mTouchY), mBezierControl1, mBezierStart1, mBezierStart2,
        )
        mBezierEnd2 = getCross(
            Offset(mTouchX, mTouchY), mBezierControl2, mBezierStart1, mBezierStart2,
        )

        mBezierVertex1 = Offset(
            x = (mBezierStart1.x + 2 * mBezierControl1.x + mBezierEnd1.x) / 4,
            y = (2 * mBezierControl1.y + mBezierStart1.y + mBezierEnd1.y) / 4,
        )
        mBezierVertex2 = Offset(
            x = (mBezierStart2.x + 2 * mBezierControl2.x + mBezierEnd2.x) / 4,
            y = (2 * mBezierControl2.y + mBezierStart2.y + mBezierEnd2.y) / 4,
        )

        mDegrees = (
            atan2(
                (mBezierControl1.x - mCornerX).toDouble(),
                (mBezierControl2.y - mCornerY).toDouble(),
            ) * 180.0 / PI
            ).toFloat()

        pointsValid = mBezierEnd1.isFinite && mBezierEnd2.isFinite &&
            mBezierVertex1.isFinite && mBezierVertex2.isFinite &&
            mBezierStart1.isFinite && mBezierStart2.isFinite &&
            mBezierControl1.isFinite && mBezierControl2.isFinite
        if (pointsValid) buildPaths()
    }

    private fun buildPaths() {
        path0.reset()
        path0.moveTo(mBezierStart1.x, mBezierStart1.y)
        path0.quadraticTo(
            mBezierControl1.x, mBezierControl1.y,
            mBezierEnd1.x, mBezierEnd1.y,
        )
        path0.lineTo(mTouchX, mTouchY)
        path0.lineTo(mBezierEnd2.x, mBezierEnd2.y)
        path0.quadraticTo(
            mBezierControl2.x, mBezierControl2.y,
            mBezierStart2.x, mBezierStart2.y,
        )
        path0.lineTo(mCornerX.toFloat(), mCornerY.toFloat())
        path0.close()

        pathNext.reset()
        pathNext.moveTo(mBezierStart1.x, mBezierStart1.y)
        pathNext.lineTo(mBezierVertex1.x, mBezierVertex1.y)
        pathNext.lineTo(mBezierVertex2.x, mBezierVertex2.y)
        pathNext.lineTo(mBezierStart2.x, mBezierStart2.y)
        pathNext.lineTo(mCornerX.toFloat(), mCornerY.toFloat())
        pathNext.close()

        pathBack.reset()
        pathBack.moveTo(mBezierVertex2.x, mBezierVertex2.y)
        pathBack.lineTo(mBezierVertex1.x, mBezierVertex1.y)
        pathBack.lineTo(mBezierEnd1.x, mBezierEnd1.y)
        pathBack.lineTo(mTouchX, mTouchY)
        pathBack.lineTo(mBezierEnd2.x, mBezierEnd2.y)
        pathBack.close()
    }

    /** 背面镜像矩阵：绕 mBezierControl1 的反射变换（平移量直接算进 4x4 矩阵） */
    fun updateMirrorMatrix() {
        val dis = hypot(
            (mCornerX - mBezierControl1.x).toDouble(),
            (mBezierControl2.y - mCornerY).toDouble(),
        ).toFloat()
        if (dis == 0f) {
            mirrorMatrix.reset()
            return
        }
        val f8 = (mCornerX - mBezierControl1.x) / dis
        val f9 = (mBezierControl2.y - mCornerY) / dis
        val scaleX = 1 - 2 * f9 * f9
        val skew = 2 * f8 * f9
        val scaleY = 1 - 2 * f8 * f8
        val cx = mBezierControl1.x
        val cy = mBezierControl1.y
        mirrorMatrix.reset()
        mirrorMatrix.values[Matrix.ScaleX] = scaleX
        mirrorMatrix.values[Matrix.SkewX] = skew
        mirrorMatrix.values[Matrix.SkewY] = skew
        mirrorMatrix.values[Matrix.ScaleY] = scaleY
        mirrorMatrix.values[Matrix.TranslateX] = cx - (scaleX * cx + skew * cy)
        mirrorMatrix.values[Matrix.TranslateY] = cy - (skew * cx + scaleY * cy)
    }

    private fun getCross(P1: Offset, P2: Offset, P3: Offset, P4: Offset): Offset {
        val a1 = (P2.y - P1.y) / (P2.x - P1.x)
        val b1 = (P1.x * P2.y - P2.x * P1.y) / (P1.x - P2.x)
        val a2 = (P4.y - P3.y) / (P4.x - P3.x)
        val b2 = (P3.x * P4.y - P4.x * P3.y) / (P3.x - P4.x)
        val crossX = (b2 - b1) / (a1 - a2)
        val crossY = a1 * crossX + b1
        return Offset(crossX, crossY)
    }

    // ==================== 阴影（照搬 legado 的渐变带绘制） ====================

    /** 背面阴影：露出页剪裁区内绕 mBezierStart1 旋转 mDegrees 的渐变带 */
    fun drawBackShadow(scope: DrawScope) = with(scope) {
        val left: Float
        val right: Float
        val colors: List<Color>
        if (mIsRtOrLb) {
            left = mBezierStart1.x
            right = mBezierStart1.x + mTouchToCornerDis / 4
            colors = BACK_SHADOW_LR
        } else {
            left = mBezierStart1.x - mTouchToCornerDis / 4
            right = mBezierStart1.x
            colors = BACK_SHADOW_RL
        }
        if (right <= left) return@with
        withTransform({ rotate(mDegrees, Offset(mBezierStart1.x, mBezierStart1.y)) }) {
            drawRect(
                brush = Brush.horizontalGradient(colors, startX = left, endX = right),
                topLeft = Offset(left, mBezierStart1.y),
                size = Size(right - left, mMaxLength),
            )
        }
    }

    /** 折痕阴影：宽度取两条贝塞尔弦长的较小值 */
    fun drawFolderShadow(scope: DrawScope) = with(scope) {
        val f1 = abs((mBezierStart1.x + mBezierControl1.x) / 2 - mBezierControl1.x)
        val f2 = abs((mBezierStart2.y + mBezierControl2.y) / 2 - mBezierControl2.y)
        val f3 = min(f1, f2)
        val left: Float
        val right: Float
        val colors: List<Color>
        if (mIsRtOrLb) {
            left = mBezierStart1.x - 1
            right = mBezierStart1.x + f3 + 1
            colors = FOLDER_SHADOW_LR
        } else {
            left = mBezierStart1.x - f3 - 1
            right = mBezierStart1.x + 1
            colors = FOLDER_SHADOW_RL
        }
        withTransform({ rotate(mDegrees, Offset(mBezierStart1.x, mBezierStart1.y)) }) {
            drawRect(
                brush = Brush.horizontalGradient(colors, startX = left, endX = right),
                topLeft = Offset(left, mBezierStart1.y),
                size = Size(right - left, mMaxLength),
            )
        }
    }

    /** 翻起页正面的两道阴影（当前页未翻起区域 × 阴影三角形的交集） */
    fun drawFrontShadows(scope: DrawScope) = with(scope) {
        if (direction == TurnDirection.NONE || !pointsValid) return@with

        val degree = if (mIsRtOrLb) {
            PI / 4 - atan2(
                (mBezierControl1.y - mTouchY).toDouble(),
                (mTouchX - mBezierControl1.x).toDouble(),
            )
        } else {
            PI / 4 - atan2(
                (mTouchY - mBezierControl1.y).toDouble(),
                (mTouchX - mBezierControl1.x).toDouble(),
            )
        }
        val d1 = SHADOW_SIZE * 1.414 * cos(degree)
        val d2 = SHADOW_SIZE * 1.414 * sin(degree)
        val x = (mTouchX + d1).toFloat()
        val y = if (mIsRtOrLb) (mTouchY + d2).toFloat() else (mTouchY - d2).toFloat()

        // 第一道：绕 mBezierControl1 旋转的竖向渐变带
        pathShadow.reset()
        pathShadow.moveTo(x, y)
        pathShadow.lineTo(mTouchX, mTouchY)
        pathShadow.lineTo(mBezierControl1.x, mBezierControl1.y)
        pathShadow.lineTo(mBezierStart1.x, mBezierStart1.y)
        pathShadow.close()
        clipPath(path0, ClipOp.Difference) {
            clipPath(pathShadow) {
                val left: Float
                val right: Float
                val colors: List<Color>
                if (mIsRtOrLb) {
                    left = mBezierControl1.x
                    right = mBezierControl1.x + SHADOW_SIZE
                    colors = FRONT_SHADOW_LR
                } else {
                    left = mBezierControl1.x - SHADOW_SIZE
                    right = mBezierControl1.x + 1
                    colors = FRONT_SHADOW_RL
                }
                val rotateDegrees = (
                    atan2(
                        (mTouchX - mBezierControl1.x).toDouble(),
                        (mBezierControl1.y - mTouchY).toDouble(),
                    ) * 180.0 / PI
                    ).toFloat()
                withTransform({
                    rotate(rotateDegrees, Offset(mBezierControl1.x, mBezierControl1.y))
                }) {
                    drawRect(
                        brush = Brush.horizontalGradient(colors, startX = left, endX = right),
                        topLeft = Offset(left, mBezierControl1.y - mMaxLength),
                        size = Size(right - left, mMaxLength),
                    )
                }
            }
        }

        // 第二道：绕 mBezierControl2 旋转的横向渐变带
        pathShadow.reset()
        pathShadow.moveTo(x, y)
        pathShadow.lineTo(mTouchX, mTouchY)
        pathShadow.lineTo(mBezierControl2.x, mBezierControl2.y)
        pathShadow.lineTo(mBezierStart2.x, mBezierStart2.y)
        pathShadow.close()
        clipPath(path0, ClipOp.Difference) {
            clipPath(pathShadow) {
                val top: Float
                val bottom: Float
                val colors: List<Color>
                if (mIsRtOrLb) {
                    top = mBezierControl2.y
                    bottom = mBezierControl2.y + SHADOW_SIZE
                    colors = FRONT_SHADOW_TB
                } else {
                    top = mBezierControl2.y - SHADOW_SIZE
                    bottom = mBezierControl2.y + 1
                    colors = FRONT_SHADOW_BT
                }
                val rotateDegrees = (
                    atan2(
                        (mBezierControl2.y - mTouchY).toDouble(),
                        (mBezierControl2.x - mTouchX).toDouble(),
                    ) * 180.0 / PI
                    ).toFloat()
                val temp = if (mBezierControl2.y < 0) {
                    (mBezierControl2.y - viewHeight).toDouble()
                } else {
                    mBezierControl2.y.toDouble()
                }
                val hmg = hypot(mBezierControl2.x.toDouble(), temp).toFloat()
                val left = if (hmg > mMaxLength) {
                    mBezierControl2.x - SHADOW_SIZE - hmg
                } else {
                    mBezierControl2.x - mMaxLength
                }
                val right = if (hmg > mMaxLength) {
                    mBezierControl2.x + mMaxLength - hmg
                } else {
                    mBezierControl2.x
                }
                withTransform({
                    rotate(rotateDegrees, Offset(mBezierControl2.x, mBezierControl2.y))
                }) {
                    drawRect(
                        brush = Brush.verticalGradient(colors, startY = top, endY = bottom),
                        topLeft = Offset(left, top),
                        size = Size(right - left, bottom - top),
                    )
                }
            }
        }
    }

    private companion object {
        const val SHADOW_SIZE = 25f

        // 与 legado GradientDrawable 颜色组一一对应
        val BACK_SHADOW_LR = listOf(Color(0xFF111111), Color(0x00111111))
        val BACK_SHADOW_RL = BACK_SHADOW_LR.asReversed()
        val FOLDER_SHADOW_LR = listOf(Color(0x00333333), Color(0xB0333333))
        val FOLDER_SHADOW_RL = FOLDER_SHADOW_LR.asReversed()
        val FRONT_SHADOW_LR = listOf(Color(0x80111111), Color(0x00111111))
        val FRONT_SHADOW_RL = FRONT_SHADOW_LR.asReversed()
        val FRONT_SHADOW_TB = FRONT_SHADOW_LR
        val FRONT_SHADOW_BT = FRONT_SHADOW_RL
    }
}

/**
 * 仿真卷页三页渲染骨架，对应 legado `SimulationPageDelegateCompose.renderPages`：
 *
 * 1. 底页未翻起部分：graphicsLayer 录制一次，`clipPath(path0, Difference)` 挖掉翻起区
 * 2. 翻起后露出的另一页：`clipPath(path0 ∩ pathNext)` + 背面阴影
 * 3. 翻起页背面：阅读底色 + 镜像矩阵画底页 layer + 折痕阴影
 * 4. 翻起页正面两道阴影
 *
 * NEXT：底页=当前页、露出=下一页；PREV：底页=上一页、露出=当前页。
 *
 * 纸背效果：镜像页面 + [BACK_FADE_ALPHA] 底色罩层（淡化）+ 折痕阴影。
 */
@Composable
fun CurlPageStack(
    state: CurlPageState,
    backgroundColor: Color,
    prevContent: @Composable () -> Unit,
    curContent: @Composable () -> Unit,
    nextContent: @Composable () -> Unit,
) {    if (!state.turning || state.direction == TurnDirection.NONE) {
        curContent()
        return
    }

    state.calcPoints()
    state.updateMirrorMatrix()
    if (!state.pointsValid) {
        curContent()
        return
    }

    val dir = state.direction
    val baseContent = if (dir == TurnDirection.NEXT) curContent else prevContent
    val revealContent = if (dir == TurnDirection.NEXT) nextContent else curContent

    val baseLayer = rememberGraphicsLayer()

    Box(Modifier.fillMaxSize()) {
        // 1. 底页未翻起部分
        Box(
            modifier = Modifier
                .fillMaxSize()
                .drawWithContent {
                    // 读 state 触发每帧重绘
                    if (state.touchX.isNaN() || state.touchY.isNaN()) return@drawWithContent
                    baseLayer.record { this@drawWithContent.drawContent() }
                    clipPath(state.path0, ClipOp.Difference) { drawLayer(baseLayer) }
                },
        ) {
            baseContent()
        }

        // 2. 露出的另一页 + 背面阴影
        Box(
            modifier = Modifier
                .fillMaxSize()
                .drawWithContent {
                    if (state.touchX.isNaN() || state.touchY.isNaN()) return@drawWithContent
                    clipPath(state.path0) {
                        clipPath(state.pathNext) {
                            this@drawWithContent.drawContent()
                            state.drawBackShadow(this)
                        }
                    }
                },
        ) {
            revealContent()
        }

        // 3. 翻起页背面：不透明底色 + 镜像页面（淡化）+ 折痕阴影
        Canvas(modifier = Modifier.fillMaxSize()) {
            if (state.touchX.isNaN() || state.touchY.isNaN()) return@Canvas
            clipPath(state.path0) {
                clipPath(state.pathBack) {
                    drawRect(color = backgroundColor.copy(alpha = 1f))
                    withTransform({ transform(state.mirrorMatrix) }) { drawLayer(baseLayer) }
                    // 淡化罩层：镜像文字「透」在纸背上的效果（iOS 图书同款）
                    drawRect(color = backgroundColor.copy(alpha = BACK_FADE_ALPHA))
                    state.drawFolderShadow(this)
                }
            }
        }

        // 4. 翻起页正面两道阴影
        Canvas(modifier = Modifier.fillMaxSize()) {
            if (state.touchX.isNaN() || state.touchY.isNaN()) return@Canvas
            state.drawFrontShadows(this)
        }
    }
}
