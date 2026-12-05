package com.x.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

/** 反射成员缓存的类加载器隔离与父类查找。 */
class ReflectTest {
    @Test
    fun fieldsAndMethodsBelongToTheirOwnLoader() {
        val left = duplicateLoader().loadClass(ReflectionSample::class.java.name)
        val right = duplicateLoader().loadClass(ReflectionSample::class.java.name)
        assertNotSame(left, right)
        val first = Reflect.ctorOrNull(left, String::class.java)!!.newInstance("left")
        val second = Reflect.ctorOrNull(right, String::class.java)!!.newInstance("right")

        assertSame(left, Reflect.field(left, "value")!!.declaringClass)
        assertSame(right, Reflect.field(right, "value")!!.declaringClass)
        assertEquals("left", Reflect.read(first, Reflect.field(left, "value")))
        assertEquals("right", Reflect.read(second, Reflect.field(right, "value")))
        assertEquals("left", Reflect.invoke(first, Reflect.methodOrNull(left, "text")))
        assertEquals("right", Reflect.invoke(second, Reflect.methodOrNull(right, "text")))
        assertSame(left, Reflect.methodByCount(left, "text", 0)!!.declaringClass)
        assertSame(right, Reflect.methodByCount(right, "text", 0)!!.declaringClass)
    }

    @Test
    fun parameterTypesWithTheSameNameRemainDistinct() {
        val loader = duplicateLoader()
        val duplicate = loader.loadClass(ReflectionArgument::class.java.name)
        val owner = ReflectionSample::class.java
        assertEquals("echo", Reflect.methodOrNull(owner, "echo", ReflectionArgument::class.java)!!.name)
        assertNull(Reflect.methodOrNull(owner, "echo", duplicate))
        assertSame(owner, Reflect.ctorOrNull(owner, ReflectionArgument::class.java)!!.declaringClass)
        assertNull(Reflect.ctorOrNull(owner, duplicate))

        val otherOwner = loader.loadClass(owner.name)
        val argument = duplicate.getDeclaredConstructor(String::class.java).newInstance("other")
        val instance = Reflect.ctorOrNull(otherOwner, duplicate)!!.newInstance(argument)
        assertEquals("other", Reflect.invoke(instance, Reflect.methodOrNull(otherOwner, "echo", duplicate), argument))
    }

    @Test
    fun countedLookupRetainsInheritanceAndMissingResults() {
        val child = ReflectionChild()
        val method = Reflect.methodByCount(child.javaClass, "hidden", 1)!!
        assertSame(ReflectionParent::class.java, method.declaringClass)
        assertEquals(7, Reflect.invoke(child, method, 6))
        assertSame(method, Reflect.methodByCount(child.javaClass, "hidden", 1))
        assertNull(Reflect.methodByCount(child.javaClass, "hidden", 0))
        assertNull(Reflect.methodByCount(child.javaClass, "missing", 1))
        assertNull(Reflect.methodByCount(null, "hidden", 1))
    }

    private fun duplicateLoader(): ClassLoader {
        val definitions = listOf(ReflectionSample::class.java, ReflectionArgument::class.java).associate { type ->
            type.name to type.getResourceAsStream("/${type.name.replace('.', '/')}.class")!!.use { it.readBytes() }
        }
        return object : ClassLoader(javaClass.classLoader) {
            override fun loadClass(name: String, resolve: Boolean): Class<*> = synchronized(this) {
                val bytes = definitions[name] ?: return@synchronized super.loadClass(name, resolve)
                val type = findLoadedClass(name) ?: defineClass(name, bytes, 0, bytes.size)
                if (resolve) resolveClass(type)
                type
            }
        }
    }
}

class ReflectionArgument(@JvmField val value: String)

class ReflectionSample(@JvmField val value: String) {
    constructor(argument: ReflectionArgument) : this(argument.value)
    fun text(): String = value
    fun echo(argument: ReflectionArgument): String = argument.value
}

open class ReflectionParent {
    private fun hidden(value: Int): Int = value + 1
}

class ReflectionChild : ReflectionParent()
