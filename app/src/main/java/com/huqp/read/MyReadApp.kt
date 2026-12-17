package com.huqp.read

import android.app.Application
import io.legado.app.LegadoEngine

/**
 * P4 书源引擎初始化：全局唯一入口，尽早填充引擎的 appContext。
 */
class MyReadApp : Application() {
    override fun onCreate() {
        super.onCreate()
        LegadoEngine.init(this)
    }
}
