package com.x.host

import org.junit.Assert.*
import org.junit.Test

class EarlyPrefsTest {
    @Test fun `单行XML中的其他true不覆盖总开关false`() {
        val xml = "<map><boolean name=\"module\" value=\"false\"/><boolean name=\"tablet\" value=\"true\"/></map>"
        assertFalse(EarlyPrefs.flag(xml, "module", true))
        assertTrue(EarlyPrefs.flag(xml, "tablet"))
    }

    @Test fun `不存在的开关才使用默认值`() {
        assertTrue(EarlyPrefs.flag("<map/>", "module", true))
        assertFalse(EarlyPrefs.flag("<boolean name=\"module\" value=\"invalid\"/>", "module", true))
    }

    @Test fun `属性顺序不同仍读取正确开关`() {
        assertTrue(EarlyPrefs.flag("<boolean value=\"true\" name=\"tablet\" />", "tablet"))
        assertFalse(EarlyPrefs.flag("<boolean name=\"tablet_more\" value=\"true\"/>", "tablet"))
    }

    @Test fun `独立读取多行字符串并还原描述符转义`() {
        val xml = "<map><string name=\"other\">skip</string><string name=\"method\">Ltest;\n-&gt;a()Z</string></map>"
        assertEquals("Ltest;\n->a()Z", EarlyPrefs.string(xml, "method"))
        assertNull(EarlyPrefs.string(xml, "missing"))
    }
}
