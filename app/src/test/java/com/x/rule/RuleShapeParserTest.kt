package com.x.rule

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** 完整条件字段的解析与校验。 */
class RuleShapeParserTest {

    private fun rule(json: String): AnchorRule =
            RuleSetParser.parse("""{"hostId":"qq","rulesVersion":1,"rules":[$json]}""", "test").rules.single()

    @Test
    fun methodShapeParsesEveryField() {
        val rule = rule(
                """
                {
                  "id": "t.method",
                  "methodShape": {
                    "name": {"value": "onMsg", "match": "startsWith"},
                    "descriptor": "Lcom/x/A;->onMsg(Ljava/util/ArrayList;)V",
                    "declaredClass": "Lcom/x/A;",
                    "declaredClassShape": {"name": "A"},
                    "protoShorty": "VL",
                    "returnType": "void",
                    "returnTypeShape": {"name": "void"},
                    "paramTypes": ["Ljava/util/ArrayList;"],
                    "paramCount": 1,
                    "params": {
                      "count": [1, 1],
                      "positional": [
                        {"type": "Lcom/x/A;", "annotations": ["Lcom/x/P;"], "annotationCount": 1, "annotationMode": "equals"}
                      ]
                    },
                    "accessFlags": {"mask": 1, "contains": true},
                    "usingStrings": [{"value": "msg", "match": "contains", "ignoreCase": true}],
                    "usingNumbers": [1, {"value": 2, "type": "int"}],
                    "usingFields": [{
                      "type": "Lcom/x/B;",
                      "name": "f",
                      "accessFlags": 1,
                      "annotations": ["Lcom/x/FA;"],
                      "annotationCount": 1,
                      "annotationMode": "equals",
                      "readMethods": {"methods": [{"name": "r"}]},
                      "writeMethods": {"methods": [{"name": "w"}], "count": [1, 2], "mode": "equals"},
                      "usingType": "read"
                    }],
                    "invokes": [{"descriptor": "Lcom/x/C;->d()V"}],
                    "invokeCount": [1, 5],
                    "invokeMode": "equals",
                    "callers": [{"name": "caller"}],
                    "callerCount": [1, 3],
                    "callerMode": "equals",
                    "annotations": ["Lcom/x/Ann;"],
                    "annotationCount": 2,
                    "annotationMode": "equals",
                    "opNames": ["invoke-virtual"],
                    "opCodes": [110],
                    "opCodeMode": "startsWith",
                    "opCodeCount": [2, 4],
                    "allOf": [{"name": "a"}],
                    "anyOf": [{"name": "b"}],
                    "noneOf": [{"name": "c"}],
                    "not": {"name": "d"}
                  }
                }
                """
        )
        val shape = requireNotNull(rule.methodShape)
        assertEquals(MatchMode.STARTS_WITH, shape.name?.mode)
        assertEquals("Lcom/x/A;->onMsg(Ljava/util/ArrayList;)V", shape.descriptor)
        assertEquals("Lcom/x/A;", shape.declaredClass?.value)
        assertTrue(shape.accessFlags?.contains == true)
        assertEquals(MatchMode.CONTAINS, shape.usingStrings.single().mode)
        assertTrue(shape.usingStrings.single().ignoreCase)
        assertEquals(listOf(1L, 2L), shape.usingNumbers.map { it.value })
        assertEquals(null, shape.usingNumbers[0].type)
        assertEquals("int", shape.usingNumbers[1].type)
        assertEquals("read", shape.usingFields.single().usingType)
        assertEquals(SetMode.EQUALS, shape.usingFields.single().annotationMode)
        assertNotNull(shape.usingFields.single().readMethods)
        assertNotNull(shape.usingFields.single().writeMethods)
        assertEquals(1..3, shape.callerCount)
        assertEquals(SetMode.EQUALS, shape.callerMode)
        assertEquals(SetMode.EQUALS, shape.invokeMode)
        assertEquals(2..2, shape.annotationCount)
        assertEquals(SetMode.EQUALS, shape.annotationMode)
        assertEquals(listOf(110), shape.opCodes)
        assertEquals(MatchMode.STARTS_WITH, shape.opCodeMode)
        assertEquals(2..4, shape.opCodeCount)
        assertEquals(SetMode.EQUALS, shape.params!!.positional.single().annotationMode)
        assertNotNull(shape.declaredClassShape)
        assertNotNull(shape.returnTypeShape)
        assertEquals(1, shape.allOf.size)
        assertEquals(1, shape.anyOf.size)
        assertEquals(1, shape.noneOf.size)
        assertNotNull(shape.not)
    }

    @Test
    fun classShapeParsesEveryField() {
        val rule = rule(
                """
                {
                  "id": "t.class",
                  "kind": "class",
                  "classShape": {
                    "name": {"value": "MsgService", "match": "contains"},
                    "descriptor": "Lcom/x/A;",
                    "source": "A.java",
                    "superClass": "Lcom/x/Base;",
                    "superClassShape": {"name": "Base"},
                    "interfaces": ["Lcom/x/I;"],
                    "interfaceShapes": [{"name": "I2"}],
                    "interfaceCount": [1, 3],
                    "interfaceMode": "equals",
                    "accessFlags": 1,
                    "annotations": ["Lcom/x/Ann;"],
                    "annotationCount": 1,
                    "annotationMode": "equals",
                    "usingStrings": ["msg"],
                    "fieldTypes": ["Lcom/x/F;"],
                    "fieldNames": ["target"],
                    "fields": [{
                      "name": "f",
                      "typeShape": {"name": "T"},
                      "accessFlags": 8,
                      "annotations": ["Lcom/x/FA;"],
                      "annotationCount": 1,
                      "readMethods": {"methods": [{"name": "r"}]},
                      "writeMethods": {"methods": [{"name": "w"}]}
                    }],
                    "fieldMode": "equals",
                    "fieldCount": [2, 5],
                    "methods": [{"name": "m"}],
                    "methodMode": "equals",
                    "methodCount": 2,
                    "anyOf": [{"name": "a"}],
                    "noneOf": [{"name": "b"}],
                    "not": {"name": "c"}
                  }
                }
                """
        )
        val shape = rule.classShape!!
        assertEquals(MatchMode.CONTAINS, shape.name?.mode)
        assertEquals("Lcom/x/A;", shape.descriptor)
        assertEquals("Lcom/x/Base;", shape.superClass?.value)
        assertNotNull(shape.superClassShape)
        assertEquals(1, shape.interfaces.size)
        assertEquals(1, shape.interfaceShapes.size)
        assertEquals(1..3, shape.interfaceCount)
        assertEquals(SetMode.EQUALS, shape.interfaceMode)
        assertEquals(1..1, shape.annotationCount)
        assertEquals(SetMode.EQUALS, shape.annotationMode)
        assertEquals(1, shape.fieldTypes.size)
        assertEquals(1, shape.fieldNames.size)
        assertEquals(1, shape.fields.size)
        assertEquals(SetMode.EQUALS, shape.fieldMode)
        assertEquals(2..5, shape.fieldCount)
        assertEquals(1, shape.methods.size)
        assertEquals(SetMode.EQUALS, shape.methodMode)
        assertEquals(2..2, shape.methodCount)
        assertNotNull(shape.not)
        assertTrue(rule.usable())
    }

    @Test
    fun annotationShapeParsesEveryField() {
        val rule = rule(
                """
                {
                  "id": "t.ann",
                  "methodShape": {
                    "annotations": [{
                      "type": "Lcom/x/Ann;",
                      "typeShape": {"name": "Ann"},
                      "policy": "runtime",
                      "targetElementTypes": ["type", "method"],
                      "targetMode": "equals",
                      "usingStrings": ["flag"],
                      "elements": [{
                        "name": "v",
                        "value": {
                          "kind": "array",
                          "valueMode": "equals",
                          "valueCount": [1, 3],
                          "values": [
                            {"kind": "string", "text": "a", "textMode": "contains"},
                            {"kind": "enum", "enumValue": {"name": "E", "typeShape": {"name": "E"}}},
                            {"kind": "method", "methodValue": {"name": "m"}},
                            {"kind": "annotation", "annotationValue": {"type": "Lcom/x/Inner;"}},
                            {"kind": "null"}
                          ]
                        }
                      }, {
                        "name": "flag",
                        "value": {"kind": "bool", "flag": true}
                      }],
                      "elementMode": "equals",
                      "elementCount": 2
                    }]
                  }
                }
                """
        )
        val annotation = rule.methodShape!!.annotations.single()
        assertEquals("Lcom/x/Ann;", annotation.type?.value)
        assertNotNull(annotation.typeShape)
        assertEquals("runtime", annotation.policy)
        assertEquals(listOf("type", "method"), annotation.targetElementTypes)
        assertEquals(SetMode.EQUALS, annotation.targetMode)
        assertEquals(1, annotation.usingStrings.size)
        assertEquals(SetMode.EQUALS, annotation.elementMode)
        assertEquals(2..2, annotation.elementCount)
        assertEquals("v", annotation.elements.first().name?.value)
        val array = annotation.elements.first().value!!
        assertEquals("array", array.kind)
        assertEquals(SetMode.EQUALS, array.valueMode)
        assertEquals(1..3, array.valueCount)
        assertEquals(
                listOf("string", "enum", "method", "annotation", "null"),
                array.values.map { it.kind })
        assertEquals(MatchMode.CONTAINS, array.values.first().textMode)
        assertEquals(true, annotation.elements[1].value!!.flag)
    }

    @Test
    fun annotationValueUnknownKindFails() {
        failOn("""{"id":"t","methodShape":{"annotations":[{"elements":[{"value":{"kind":"char"}}]}]}}""")
    }

    @Test
    fun annotationValueMissingPayloadFails() {
        failOn("""{"id":"t","methodShape":{"annotations":[{"elements":[{"value":{"kind":"string"}}]}]}}""")
    }

    @Test
    fun nestedAnnotationArrayFails() {
        failOn("""{"id":"t","methodShape":{"annotations":[{"elements":[{"value":{"kind":"array","values":[{"kind":"array","values":[{"kind":"null"}]}]}}]}]}}""")
    }

    @Test
    fun badAnnotationPolicyFails() {
        failOn("""{"id":"t","methodShape":{"annotations":[{"policy":"build"}]}}""")
    }

    @Test
    fun usingFieldsShorthandIsFieldType() {
        val rule = rule("""{"id":"t","strings":["msg"],"usingFields":["Lcom/x/F;"]}""")
        assertEquals("Lcom/x/F;", rule.usingFields.single())
    }

    @Test
    fun unknownTopLevelKeyFails() {
        failOn("""{"id":"t","strings":["msg"],"methodNmae":"x"}""")
    }

    @Test
    fun unknownShapeKeyFails() {
        failOn("""{"id":"t","methodShape":{"nmae":"x"},"methodName":"m"}""")
    }

    @Test
    fun paramTypesCountMismatchFails() {
        failOn("""{"id":"t","methodName":"m","paramCount":2,"paramTypes":["I"]}""")
    }

    @Test
    fun badMatchModeFails() {
        failOn("""{"id":"t","methodShape":{"name":{"value":"a","match":"glob"}}}""")
    }

    @Test
    fun fieldAnnotationsAndFieldsConflictFails() {
        failOn("""{"id":"t","kind":"class","classShape":{"fieldAnnotations":["Lcom/x/FA;"],"fields":[{"name":"f"}]}}""")
    }

    @Test
    fun paramTypesInParamsFails() {
        failOn("""{"id":"t","methodShape":{"params":{"types":["I"],"positional":[{"type":"I"}]}}}""")
    }

    @Test
    fun opCodeModeRegexFails() {
        failOn("""{"id":"t","methodShape":{"opNames":["n"],"opCodeMode":"regex"}}""")
    }

    @Test
    fun badNumberTypeFails() {
        failOn("""{"id":"t","methodShape":{"usingNumbers":[{"value":1,"type":"char"}]}}""")
    }

    @Test
    fun unknownFieldShapeKeyFails() {
        failOn("""{"id":"t","kind":"class","classShape":{"fields":[{"nmae":"f"}]}}""")
    }

    @Test fun topLevelDescriptorBecomesEffectiveShape() {
        assertEquals("Lcom/x/A;->m()V", rule("""{"id":"t","descriptor":"Lcom/x/A;->m()V"}""").methodShape?.descriptor)
        assertEquals("Lcom/x/A;->m()V", rule("""{"id":"t","kind":"method","descriptor":"Lcom/x/A;->m()V"}""").methodShape?.descriptor)
        assertEquals("Lcom/x/A;", rule("""{"id":"t","kind":"class","descriptor":"Lcom/x/A;"}""").classShape?.descriptor)
        failOn("""{"id":"t","descriptor":"Lcom/x/A;->m()V","methodShape":{"descriptor":"Lcom/x/A;->n()V"}}""")
    }

    @Test fun invalidPredicateTypesAreRejectedInsteadOfIgnored() {
        for (body in listOf(""""strings":"text"""", """"strings":[1]""", """"paramCount":"two"""",
                """"methodShape":[]""", """"all":"yes"""", """"kind":"constructor"""",
                """"all":"true"""", """"paramCount":"1"""", """"paramTypes":["V"]""")) {
            failOn("""{"id":"t",$body}""")
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun unknownRuleSetKeyIsRejected() {
        RuleSetParser.parse("""{"hostId":"qq","rules":[],"ruleVersion":1}""", "test")
    }

    private fun failOn(json: String) {
        try {
            rule(json)
            fail("应当解析失败: $json")
        } catch (expected: RuntimeException) {
            assertTrue(expected.message.orEmpty().isNotBlank())
        }
    }
}
