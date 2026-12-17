package com.huqp.read.reader.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * 平移翻页状态机（iOS 图书「滚动」翻页同款）：
 * 整页水平滑动 —— 拖动向左露出下一页，向右露出上一页；松手按滑动距离/方向决定翻页或回弹。
 *
 * 与 [CurlPageState] 同一套对外契约（hasNext/hasPrev/onCommit + tap/tap 触发 + turning 状态），
 * ReaderScreen 按 PageTurnMode 二选一装配。
 */
class SlidePageState(
    private val scope: CoroutineScope,
    private val animationSpeed: Int = 280,
) {
    var viewWidth = 0; private set

    fun setViewSize(width: Int) {
        viewWidth = width
    }

    /** 当前偏移（px）：0=当前页居中，负=向左滑出（下一页露出），正=向右滑出 */
    var offsetX by mutableStateOf(0f); private set
    var direction by mutableStateOf(TurnDirection.NONE); private set
    var turning by mutableStateOf(false); private set

    var hasNext: () -> Boolean = { false }
    var hasPrev: () -> Boolean = { false }
    var onCommit: (TurnDirection) -> Unit = {}

    private var startX = 0f
    private var isMoved = false
    private var animJob: Job? = null
    private var animIsCancel = false

    fun onPress(x: Float) {
        commitPendingAnimation()
        isMoved = false
        direction = TurnDirection.NONE
        startX = x
        offsetX = 0f
    }

    fun onDrag(x: Float) {
        if (!isMoved) {
            val deltaX = x - startX
            if (abs(deltaX) < 4f) return
            if (deltaX < 0) {
                if (!hasNext()) return
                direction = TurnDirection.NEXT
            } else {
                if (!hasPrev()) return
                direction = TurnDirection.PREV
            }
            isMoved = true
            turning = true
        }
        // 拖动跟手：只允许朝既定方向偏移
        offsetX = when (direction) {
            TurnDirection.NEXT -> (x - startX).coerceIn(-viewWidth.toFloat(), 0f)
            TurnDirection.PREV -> (x - startX).coerceIn(0f, viewWidth.toFloat())
            TurnDirection.NONE -> 0f
        }
    }

    fun onRelease() {
        if (!isMoved || direction == TurnDirection.NONE) return
        val w = viewWidth.toFloat().coerceAtLeast(1f)
        when (direction) {
            // 滑过 25% 或松手速度足够（简化为距离阈值）即翻过去，否则回弹
            TurnDirection.NEXT -> {
                if (offsetX < -w * 0.25f) animateTo(-w, cancel = false)
                else animateTo(0f, cancel = true)
            }
            TurnDirection.PREV -> {
                if (offsetX > w * 0.25f) animateTo(w, cancel = false)
                else animateTo(0f, cancel = true)
            }
            TurnDirection.NONE -> Unit
        }
    }

    fun cancelImmediately() {
        animJob?.cancel()
        turning = false
        direction = TurnDirection.NONE
        offsetX = 0f
    }

    fun tapNext() {
        commitPendingAnimation()
        if (!hasNext()) return
        direction = TurnDirection.NEXT
        // 从当前页向左滑出整屏（目标 = -屏宽）
        animateTo(-(viewWidth.toFloat().coerceAtLeast(1f)), cancel = false)
    }

    fun tapPrev() {
        commitPendingAnimation()
        if (!hasPrev()) return
        direction = TurnDirection.PREV
        animateTo(viewWidth.toFloat(), cancel = false)
    }

    private fun animateTo(target: Float, cancel: Boolean) {
        val from = offsetX
        val dir = direction
        animIsCancel = cancel
        turning = true
        animJob = scope.launch {
            Animatable(from).animateTo(
                target,
                tween(animationSpeed, easing = LinearEasing),
            ) { offsetX = value }
            turning = false
            offsetX = 0f
            direction = TurnDirection.NONE
            if (!animIsCancel && dir != TurnDirection.NONE) onCommit(dir)
        }
    }

    private fun commitPendingAnimation() {
        val job = animJob ?: return
        if (!job.isActive) return
        job.cancel()
        turning = false
        offsetX = 0f
        val dir = direction
        direction = TurnDirection.NONE
        if (!animIsCancel && dir != TurnDirection.NONE) onCommit(dir)
    }
}

/**
 * 平移翻页三页骨架：用 Layout 手工布局，把当前页与相邻页排在同一横带上整体偏移。
 * NEXT：当前页左移，下一页从右进入；PREV：当前页右移，上一页从左进入。
 */
@Composable
fun SlidePageStack(
    state: SlidePageState,
    backgroundColor: Color,
    prevContent: @Composable () -> Unit,
    curContent: @Composable () -> Unit,
    nextContent: @Composable () -> Unit,
) {
    if (!state.turning || state.direction == TurnDirection.NONE) {
        curContent()
        return
    }
    val dir = state.direction
    Layout(
        content = {
            // 0=prev, 1=cur, 2=next
            prevContent()
            curContent()
            nextContent()
        },
        modifier = Modifier
            .fillMaxSize()
            .background(backgroundColor),
    ) { measurables, constraints ->
        val w = constraints.maxWidth
        val placeables = measurables.map { it.measure(constraints) }
        val offset = state.offsetX.toInt()
        layout(w, constraints.maxHeight) {
            when (dir) {
                TurnDirection.NEXT -> {
                    placeables[1].place(offset, 0)
                    placeables[2].place(w + offset, 0)
                }
                TurnDirection.PREV -> {
                    placeables[0].place(-w + offset, 0)
                    placeables[1].place(offset, 0)
                }
                TurnDirection.NONE -> placeables[1].place(0, 0)
            }
        }
    }
}
