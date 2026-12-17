package com.script

/**
 * classic legado 代码使用的 JSR-223 风格绑定容器（原 javax.script.SimpleBindings 的 Map 语义）。
 * A3 缝合后调用点会迁移到 [ScriptBindings]，此 shim 仅保证拷贝期编译收敛。
 */
class SimpleBindings : LinkedHashMap<String, Any?>() {

    override fun put(key: String, value: Any?): Any? {
        require(key.isNotEmpty()) { "key cannot be empty" }
        return super.put(key, value)
    }
}
