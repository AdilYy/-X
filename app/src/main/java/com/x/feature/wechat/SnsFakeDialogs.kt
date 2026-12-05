package com.x.feature.wechat

import android.app.Activity
import com.x.ui.SnsFakeOverlay
import java.util.Collections

/** 伪集赞 / 伪评论的入口：界面交给 Miuix 弹窗，这里只做账本读写与摘要文案。 */
internal object SnsFakeDialogs {

    /** 一次最多加多少条。 */
    private const val MAX_COMMENTS_PER_SUBMIT = 20

    /**
     * 伪集赞弹窗：选人数后「随机生成」，或直接「清空」这条动态的全部伪点赞。
     * 生成与清空的实际动作由调用方注入，弹窗本身不碰通讯录和 SnsObject。
     */
    fun showLike(
            activity: Activity?,
            snsId: String,
            defaultCount: Int,
            onGenerate: SnsFakeOverlay.LikeCallback,
            onClear: Runnable
    ) {
        if (activity == null || activity.isFinishing) return
        val entry = SnsFakeStore.read(activity, snsId)
        SnsFakeOverlay.showLike(
                activity,
                existingLikeSummary(entry),
                entry.likes.isNotEmpty(),
                defaultCount,
                onGenerate,
                SnsFakeOverlay.ClearCallback { onClear.run() }
        )
    }

    /**
     * 伪评论弹窗。[friends] 是真好友池，昵称留空的行按池子顺序取名；
     * [onChanged] 收到的是本次操作的结果文案（新增或清空），由调用方刷新后提示。
     */
    fun showComment(
            activity: Activity?,
            snsId: String,
            friends: Array<Array<String>>,
            onChanged: (String) -> Unit
    ) {
        if (activity == null || activity.isFinishing) return
        val entry = SnsFakeStore.read(activity, snsId)
        SnsFakeOverlay.showComment(
                activity,
                existingCommentSummary(entry),
                entry.comments.isNotEmpty(),
                SnsFakeOverlay.CommentCallback { namesRaw, contentsRaw ->
                    val names = splitLines(namesRaw)
                    val contents = splitLines(contentsRaw)
                    val now = System.currentTimeMillis()
                    // 已经伪评论过的昵称不再重复用，剩下的洗牌后按行取名。
                    val used = HashSet<String>()
                    for (comment in entry.comments) used.add(comment.authorName)
                    val pool = ArrayList<Array<String>>()
                    for (row in friends) {
                        if (!used.contains(row[1])) pool.add(row)
                    }
                    Collections.shuffle(pool)
                    var poolIndex = 0
                    var added = 0
                    var real = 0
                    var index = 0
                    while (index < contents.size && added < MAX_COMMENTS_PER_SUBMIT) {
                        val content = contents[index]
                        if (content.isNotEmpty()) {
                            val typed = if (index < names.size) names[index] else ""
                            val friend = if (typed.isEmpty() && poolIndex < pool.size) {
                                pool[poolIndex++]
                            } else {
                                null
                            }
                            // 用户自己填的昵称、或好友池不够用时，都是假人；
                            // 只有从好友池取名的才算真好友。
                            val name = when {
                                friend != null -> friend[1]
                                typed.isNotEmpty() -> typed
                                else -> SnsFakePersonas.randomName()
                            }
                            val wxId = if (friend != null) friend[0] else SnsFakePersonas.randomWxId()
                            if (friend != null) real++
                            entry.comments.add(
                                    SnsFakeStore.Comment(
                                            "x_fake_comment_" + now + "_" + index,
                                            wxId,
                                            name,
                                            content,
                                            now + index
                                    )
                            )
                            added++
                        }
                        index++
                    }
                    if (added == 0) {
                        return@CommentCallback false
                    }
                    if (!SnsFakeStore.write(activity, snsId, entry)) {
                        toast(activity, "保存账本失败，请重试")
                        return@CommentCallback false
                    }
                    onChanged(
                            if (added > real) {
                                "已添加 $added 条伪评论（真好友 $real、假人 ${added - real}）"
                            } else {
                                "已添加 $added 条伪评论"
                            }
                    )
                    true
                },
                SnsFakeOverlay.ClearCallback {
                    val cleared = entry.comments.size
                    if (cleared == 0) {
                        toast(activity, "这条动态没有伪评论")
                        return@ClearCallback
                    }
                    SnsFakeSupport.clearComments(activity, snsId)
                }
        )
    }

    /** 按行拆：昵称第 N 行配评论第 N 行，保留中间空行，只裁掉末尾空行。 */
    private fun splitLines(raw: String?): List<String> {
        val lines = ArrayList<String>()
        if (raw == null) return lines
        for (line in raw.split(Regex("\r\n|\r|\n"))) {
            lines.add(line.trim())
        }
        while (lines.isNotEmpty() && lines[lines.size - 1].isEmpty()) {
            lines.removeAt(lines.size - 1)
        }
        return lines
    }

    private fun existingCommentSummary(entry: SnsFakeStore.Entry): String {
        if (entry.comments.isEmpty()) return ""
        val builder = StringBuilder("已有伪评论 ")
                .append(entry.comments.size)
                .append(" 条（点「清空」全删）：")
        var shown = 0
        for (comment in entry.comments) {
            if (shown >= 3) break
            builder.append('\n').append(comment.authorName).append("：").append(comment.content)
            shown++
        }
        return builder.toString()
    }

    private fun existingLikeSummary(entry: SnsFakeStore.Entry): String {
        if (entry.likes.isEmpty()) return ""
        val builder = StringBuilder("已有伪点赞 ")
                .append(entry.likes.size)
                .append(" 人（点「清空」全删）：")
        var shown = 0
        for (like in entry.likes) {
            builder.append(if (shown == 0) "" else "、").append(like.displayName)
            shown++
            if (shown >= 8) {
                builder.append(" 等")
                break
            }
        }
        return builder.toString()
    }

    private fun toast(activity: Activity, text: String) {
        com.x.core.XToast.show(activity, text)
    }
}
