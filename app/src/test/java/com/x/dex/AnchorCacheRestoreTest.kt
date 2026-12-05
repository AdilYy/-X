package com.x.dex

import com.x.core.MethodDescriptor
import com.x.rule.AnchorRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Method

/** 完整签名缓存、多结果完整性与类目标还原。 */
class AnchorCacheRestoreTest {
    private val loader = javaClass.classLoader!!
    private val rule = AnchorRule("target", methodName = "convert")
    private val text = Overloads::class.java.getDeclaredMethod("convert", String::class.java)
    private val number = Overloads::class.java.getDeclaredMethod("convert", Int::class.javaPrimitiveType)

    @Test
    fun sameArityOverloadsRestoreWithoutScanning() {
        val store = Store()
        Resolver(store, listOf(Hit(text))).use { assertEquals(text, it.resolve(rule, loader)) }
        Resolver(store, emptyList()).use {
            assertEquals(text, it.resolve(rule, loader))
            assertEquals(0, it.scans)
        }
        assertEquals(MethodDescriptor.of(text), store.data["rule:false:6:target"])
    }

    @Test
    fun typedRuleRejectsWrongSameArityCachedOverloadAndRescans() {
        val store = Store()
        store.data["rule:false:6:target"] = MethodDescriptor.of(number)
        val typed = rule.copy(paramTypes = listOf("java.lang.String"))
        Resolver(store, listOf(Hit(text))).use {
            assertEquals(text, it.resolve(typed, loader))
            assertEquals(1, it.scans)
        }
        Resolver(store, emptyList()).use {
            assertEquals(text, it.resolve(typed, loader))
            assertEquals(0, it.scans)
        }
    }

    @Test
    fun runtimeBindingCannotLoosenExplicitParameterTypes() {
        val store = Store()
        Resolver(store, listOf(Hit(number))).use {
            val typed = rule.copy(paramTypes = listOf("java.lang.String"))
            val failure = runCatching { it.resolve(typed, loader) }.exceptionOrNull()
            assertTrue(failure is DexResolveMismatchException)
            assertFalse(it.canMarkReady)
        }
        assertTrue(store.data.isEmpty())
    }

    @Test
    fun legacyUniqueCacheUpgradesWithoutScanning() {
        val store = Store()
        store.data["rule:false:6:target"] = "java.lang.String#length(0)int"
        Resolver(store, emptyList()).use {
            assertEquals(String::class.java.getDeclaredMethod("length"), it.resolve(rule, loader))
            assertEquals(0, it.scans)
        }
        assertEquals("Ljava/lang/String;->length()I", store.data["rule:false:6:target"])
    }

    @Test
    fun incompleteMultiCacheRescansTheWholeTarget() {
        val store = Store()
        store.data["rule:true:6:target"] = MethodDescriptor.of(text) + "|Lmissing/Class;->convert()V"
        Resolver(store, listOf(Hit(text), Hit(number))).use {
            assertEquals(listOf(text, number), it.resolveAll(rule.copy(all = true), loader))
            assertEquals(1, it.scans)
        }
    }

    @Test
    fun partialRuntimeBindingDoesNotPersistPartialResultOrMissMarker() {
        val store = Store()
        Resolver(store, listOf(Hit(text), Hit(number, false))).use {
            val failure = runCatching { it.resolveAll(rule.copy(all = true), loader) }.exceptionOrNull()
            assertTrue(failure is DexResolveMismatchException)
            assertFalse(it.canMarkReady)
        }
        assertTrue(store.data.isEmpty())
    }

    @Test
    fun classTargetDoesNotNeedDeclaredMethods() {
        val store = Store()
        val classRule = AnchorRule("class_target", classStrings = listOf("class anchor"), kind = "class")
        Resolver(store, emptyList()).use {
            assertEquals(OnlyConstructor::class.java, it.resolveClass(classRule, loader))
            assertEquals(0, it.scans)
            assertEquals(1, it.classScans)
        }
        Resolver(store, emptyList()).use {
            assertNotNull(it.resolveClass(classRule, loader))
            assertEquals(0, it.classScans)
        }
    }

    @Test fun descriptorParameterTypesSurviveScanAndCacheRestore() {
        val store = Store()
        val typed = rule.copy(paramTypes = listOf("Ljava/lang/String;"))
        Resolver(store, listOf(Hit(text))).use { assertEquals(text, it.resolve(typed, loader)) }
        Resolver(store, emptyList()).use {
            assertEquals(text, it.resolve(typed, loader))
            assertEquals(0, it.scans)
        }
    }

    private class Store : DexCacheStore {
        val data = HashMap<String, String>()
        override fun read(key: String) = data[key]
        override fun write(key: String, value: String?) {
            if (value == null) data.remove(key) else data[key] = value
        }
    }

    private data class Hit(val method: Method, val binds: Boolean = true)

    private class Resolver(store: Store, private val hits: List<Hit>) :
            CachedAnchorResolver<Hit>(store, false) {
        var scans = 0
        var classScans = 0
        override val engineName = "test"
        override fun scan(rule: AnchorRule): List<Hit> { scans++; return hits }
        override fun scanClassNames(rule: AnchorRule): List<String> {
            classScans++
            return listOf(OnlyConstructor::class.java.name)
        }
        override fun ownerOf(hit: Hit) = hit.method.declaringClass.name
        override fun nameOf(hit: Hit) = hit.method.name
        override fun paramCountOf(hit: Hit) = hit.method.parameterCount
        override fun returnTypeOf(hit: Hit) = hit.method.returnType.name
        override fun methodOf(hit: Hit, loader: ClassLoader) = hit.method.takeIf { hit.binds }
        override fun closeEngine() {}
    }

    class OnlyConstructor
    class Overloads {
        fun convert(value: String): String = value
        fun convert(value: Int): String = value.toString()
    }
}
