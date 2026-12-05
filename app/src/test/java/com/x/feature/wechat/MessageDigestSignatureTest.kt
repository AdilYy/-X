package com.x.feature.wechat

import android.content.Context
import com.tencent.mm.pointers.PInt
import com.tencent.mm.pointers.PString
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MessageDigestSignatureTest {
    class Message
    class OtherMessage
    @Suppress("UNUSED_PARAMETER")
    class Targets {
        fun digest(message: Message, body: PString, sender: PString, type: PInt, flag: Boolean): String = ""
        fun formatter(context: Context, text: String, sender: String, type: Int, message: Message): String = ""
        fun wrongPointers(message: Message, body: PString, type: PInt, sender: PString, flag: Boolean): String = ""
        fun wrongFlag(message: Message, body: PString, sender: PString, type: PInt, flag: Int): String = ""
        fun wrongReturn(message: Message, body: PString, sender: PString, type: PInt, flag: Boolean): Int = 0
        fun missingPointer(message: Message, body: PString, type: PInt, flag: Boolean): String = ""
    }

    private fun target(name: String) = Targets::class.java.declaredMethods.single { it.name == name }

    @Test fun messageAndOutputPointerContractIsAccepted() {
        assertTrue(MessageDigestSignature.matches(target("digest"), Message::class.java))
    }

    @Test fun formatterAndIncorrectParameterLayoutsAreRejected() {
        for (name in listOf("formatter", "wrongPointers", "wrongFlag", "missingPointer")) {
            assertFalse(name, MessageDigestSignature.matches(target(name), Message::class.java))
        }
    }

    @Test fun unknownOrDifferentMessageClassIsRejected() {
        assertFalse(MessageDigestSignature.matches(target("digest"), null))
        assertFalse(MessageDigestSignature.matches(target("digest"), OtherMessage::class.java))
    }

    @Test fun nonStringReturnIsRejected() {
        assertFalse(MessageDigestSignature.matches(target("wrongReturn"), Message::class.java))
    }
}
