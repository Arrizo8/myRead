package splitties.init

import android.content.Context

/**
 * splitties-appctx 兼容 shim：classic 代码大量 import splitties.init.appCtx，
 * engine 不引 splitties 依赖，由 LegadoEngine.init(context)（A3）填充实例。
 */
internal object AppContextHolder {
    @Volatile
    var ctx: Context? = null
}

val appCtx: Context
    get() = AppContextHolder.ctx
        ?: error("LegadoEngine.init(context) 未调用，splitties.appCtx 不可用")
