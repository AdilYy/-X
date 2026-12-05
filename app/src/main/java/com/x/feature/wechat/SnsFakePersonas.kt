package com.x.feature.wechat

import java.util.Random

/**
 * 伪造互动用的假人：随机中文昵称 + 假 wxId。
 *
 * 朋友圈的点赞行、评论行都拿 username 去通讯录取显示名，编出来的 id 查不到人
 * 会统一显示成「微信用户」。所以假 id 统一带 [PREFIX] 前缀，
 * 由 [SnsFakeSupport.hookFakeContactNames] 在通讯录取名时接管，
 * 把假 id 换成这里生成的昵称。
 */
internal object SnsFakePersonas {

    /** 假 wxId 前缀，通讯录 Hook 据此识别。 */
    const val PREFIX = "x_fake_"

    private val SURNAMES = arrayOf(
            "王", "李", "张", "刘", "陈", "杨", "赵", "黄", "周", "吴",
            "徐", "孙", "胡", "朱", "高", "林", "何", "郭", "马", "罗",
            "梁", "宋", "郑", "谢", "韩", "唐", "冯", "于", "董", "萧"
    )

    /** 单字名：两字姓名。 */
    private val GIVEN_SINGLE = arrayOf(
            "伟", "芳", "娜", "敏", "静", "丽", "强", "磊", "军", "洋",
            "勇", "艳", "杰", "娟", "涛", "明", "超", "霞", "平", "刚",
            "琳", "晨", "欣", "宇", "倩", "雪", "鹏", "飞", "龙", "辉"
    )

    /** 双字名：三字姓名。都用生活里最常见的那一类，别取成网名。 */
    private val GIVEN_DOUBLE = arrayOf(
            "建华", "志强", "晓明", "小军", "丽娟", "海燕", "玉兰", "秀英", "桂英", "淑珍",
            "德福", "国强", "文斌", "俊峰", "海涛", "志刚", "秀兰", "凤英", "桂兰", "玉梅",
            "春梅", "红梅", "晓燕", "晓东", "立新", "卫东", "建平", "永强", "振华", "学军"
    )

    private val RANDOM = Random()

    /** 是否假人 id。 */
    fun isFake(wxId: String?): Boolean = wxId != null && wxId.startsWith(PREFIX)

    /** 姓 + 单字名 / 双字名，姓名固定 2~3 字，1800 种组合。 */
    fun randomName(): String {
        val given = if (RANDOM.nextInt(10) < 6) {
            GIVEN_SINGLE[RANDOM.nextInt(GIVEN_SINGLE.size)]
        } else {
            GIVEN_DOUBLE[RANDOM.nextInt(GIVEN_DOUBLE.size)]
        }
        return SURNAMES[RANDOM.nextInt(SURNAMES.size)] + given
    }

    /** 八个随机小写字母，不会和真实 wxId 撞。 */
    fun randomWxId(): String {
        val builder = StringBuilder(PREFIX)
        for (index in 0 until 8) {
            builder.append(('a' + RANDOM.nextInt(26)))
        }
        return builder.toString()
    }
}
