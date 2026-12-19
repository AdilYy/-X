package com.x.feature.wechat

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KeepAliveRootAccessTest {
    @Test
    fun onlyAcceptsUidZeroAsGrantedRoot() {
        assertTrue(KeepAliveRootAccess.isRootIdentity("uid=0(root) gid=0(root)", 0))
        assertFalse(KeepAliveRootAccess.isRootIdentity("uid=2000(shell) gid=2000(shell)", 0))
        assertFalse(KeepAliveRootAccess.isRootIdentity("uid=0(root)", 1))
        assertFalse(KeepAliveRootAccess.isRootIdentity("", 0))
    }
}
