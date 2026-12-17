package com.x.feature.wechat

import android.content.Context
import android.content.SharedPreferences
import com.x.data.XDataStore
import com.x.host.SelfAccount
import java.security.MessageDigest

/** 当前微信账号的业务数据分区。 */
internal object AccountData {
    fun key(context: Context): String = SelfAccount.wxid(context).trim()

    fun namespace(base: String, account: String): String = base + ":" +
            MessageDigest.getInstance("SHA-256").digest(account.toByteArray(Charsets.UTF_8))
                    .joinToString("") { "%02x".format(it) }

    fun preferences(context: Context, base: String): SharedPreferences {
        return preferences(context, base, key(context))
    }

    fun preferences(context: Context, base: String, account: String): SharedPreferences {
        val owner = account.trim()
        check(owner.isNotEmpty()) { "当前微信账号尚未就绪" }
        return XDataStore.preferences(context, namespace(base, owner))
    }
}
