package com.tencent.qqnt.kernel.nativeinterface

class MsgRecord {
    @JvmField var msgId = 0L
    @JvmField var msgSeq = 0L
    @JvmField var msgType = 0L
    @JvmField var subMsgType = 0L
    @JvmField var peerUid = ""
    @JvmField var chatType = 1
    @JvmField var senderUid = "u_sender_test"
    @JvmField var senderUin = 20002L
    @JvmField var sendType = 2
    @JvmField var msgTime = 1796033355L
    @JvmField var sendNickName = "测试"
    @JvmField var elements = arrayListOf<MsgElement>()
}
