package com.x.feature.wechat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class AccountDataTest {
    @Test
    fun dataNamespaceSeparatesAccountsAndFeatureStores() {
        val first = AccountData.namespace("x_conversations", "wxid_first")
        assertEquals(first, AccountData.namespace("x_conversations", "wxid_first"))
        assertNotEquals(first, AccountData.namespace("x_conversations", "wxid_second"))
        assertNotEquals(first, AccountData.namespace("x_script_plugins", "wxid_first"))
    }
}
