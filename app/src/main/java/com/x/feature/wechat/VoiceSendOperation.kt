package com.x.feature.wechat

/** 一次语音发送使用的宿主操作与专属文件。 */
internal interface VoiceSendWork {
    fun allowed(): Boolean
    fun sameAccount(): Boolean
    fun insert(): Boolean
    fun copy()
    fun record(): Boolean
    fun submit(): Boolean
    fun remove(): Boolean
    fun deleteCopy(): Boolean
    fun markFailed(): Boolean
}

/** 语音提交阶段及失败资源的处理结果。 */
internal object VoiceSendOperation {
    enum class Stage { READY, INSERT, COPY, RECORD, SUBMIT, QUEUED }
    enum class Recovery { NONE, REMOVED, MARKED_FAILED, RETAINED }
    data class Result(
            val stage: Stage,
            val recovery: Recovery = Recovery.NONE,
            val error: Throwable? = null
    ) {
        val queued: Boolean get() = stage == Stage.QUEUED
    }

    fun run(work: VoiceSendWork): Result {
        var stage = Stage.READY
        try {
            check(work.allowed()) { "语音发送已取消" }
            stage = Stage.INSERT
            check(work.insert()) { "语音信息入库失败" }
            check(work.allowed()) { "语音发送已取消" }
            stage = Stage.COPY
            work.copy()
            check(work.allowed()) { "语音发送已取消" }
            stage = Stage.RECORD
            check(work.record()) { "语音消息写入失败" }
            check(work.allowed()) { "语音发送已取消" }
            stage = Stage.SUBMIT
            check(work.submit()) { "语音队列拒绝提交" }
            return Result(Stage.QUEUED)
        } catch (error: Throwable) {
            val recovery = if (stage == Stage.READY) Recovery.NONE else runCatching {
                if (!work.sameAccount()) Recovery.RETAINED
                else if (stage >= Stage.RECORD) {
                    if (work.markFailed()) Recovery.MARKED_FAILED else Recovery.RETAINED
                } else if (work.remove() && work.deleteCopy()) Recovery.REMOVED
                else Recovery.RETAINED
            }.getOrDefault(Recovery.RETAINED)
            return Result(stage, recovery, error)
        }
    }
}

/** 转发结果的接管与单次宿主调用。 */
internal object VoiceForwardDispatch {
    fun run(proceed: () -> Any?, claim: () -> (() -> Unit)?, failed: (Throwable) -> Unit): Any? {
        val action = try { claim() } catch (error: Throwable) { failed(error); null }
        if (action == null) return proceed()
        try { action() } catch (error: Throwable) { failed(error) }
        return null
    }
}
