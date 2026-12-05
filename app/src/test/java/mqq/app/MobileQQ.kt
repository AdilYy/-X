package mqq.app

open class AppRuntime {
    fun getCurrentUid(): String = "u_recall_test"
    fun getCurrentUin(): String = "10001"
}

class MobileQQ private constructor() {
    fun peekAppRuntime(): AppRuntime = runtime

    companion object {
        private val instance = MobileQQ()
        private val runtime = AppRuntime()
        @JvmStatic fun getMobileQQ(): MobileQQ = instance
    }
}
