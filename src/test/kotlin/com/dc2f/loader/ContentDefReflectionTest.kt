package com.dc2f.loader

import com.dc2f.ContentDef
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

internal class ContentDefReflectionTest {
    interface Dimensions : ContentDef {
        val width: Int?
        val height: Int
        val sizes: List<Int>
    }

    @Test
    fun reflectsIntegerFieldsWithoutLosingOptionalityOrMultiplicity() {
        val fields = ContentDefReflection(Dimensions::class).property
        fun checkInteger(name: String, optional: Boolean, multiValue: Boolean) {
            val field = fields.getValue(name) as ContentDefPropertyReflectionPrimitive
            assertEquals(PrimitiveType.Integer, field.type, name)
            assertEquals(optional, field.optional, name)
            assertEquals(multiValue, field.multiValue, name)
        }

        checkInteger("width", optional = true, multiValue = false)
        checkInteger("height", optional = false, multiValue = false)
        checkInteger("sizes", optional = false, multiValue = true)
    }
}
