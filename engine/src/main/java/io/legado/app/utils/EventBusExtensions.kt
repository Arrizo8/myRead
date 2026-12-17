@file:Suppress("unused")

package io.legado.app.utils

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/**
 * engine 版事件总线：classic 用 LiveEventBus（jitpack 依赖），此处以 SharedFlow 直发替代。
 * 仅保留引擎侧用到的 post 系列；observe 系（Activity/Fragment/Service）UI 专用已删。
 */
object EventBusFlow {
    private val flows = ConcurrentHashMap<String, MutableSharedFlow<Any>>()

    fun channel(key: String): MutableSharedFlow<Any> = flows.getOrPut(key) {
        MutableSharedFlow(extraBufferCapacity = 64, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    }
}

inline fun <reified EVENT> postEvent(tag: String, event: EVENT) {
    EventBusFlow.channel(tag).tryEmit(event ?: return)
}

inline fun <reified EVENT> postEventDelay(tag: String, event: EVENT, delay: Long) {
    CoroutineScope(Dispatchers.Default).launch {
        kotlinx.coroutines.delay(delay)
        postEvent(tag, event)
    }
}

inline fun <reified EVENT> postEventOrderly(tag: String, event: EVENT) {
    postEvent(tag, event)
}
