package com.dc2f.loader

import com.dc2f.ContentDef
import com.dc2f.ContentLoader
import com.dc2f.ContentReference
import com.dc2f.Slug
import com.dc2f.richtext.Pebble
import com.dc2f.richtext.markdown.Markdown
import com.fasterxml.jackson.databind.exc.ValueInstantiationException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test

internal class ContentDefReflectionTest {
    @Test
    fun scalarSlugUsesTheValidatingConstructor() {
        val mapper = ContentLoader.objectMapper
        assertEquals("windows-installation", mapper.readValue("windows-installation", Slug::class.java).slug)
        assertThrows(ValueInstantiationException::class.java) {
            mapper.readValue("invalid/slug", Slug::class.java)
        }
    }

    interface Dimensions : ContentDef {
        val width: Int?
        val height: Int
        val sizes: List<Int>
    }

    @Test
    fun readsScalarReferencesAndInlineText() {
        val mapper = ContentLoader.objectMapper
        mapper.readValue("/docs", ContentReference::class.java)
        assertEquals("**body**", mapper.readValue("'**body**'", Markdown::class.java).rawContent())
        assertEquals("{{ title }}", mapper.readValue("'{{ title }}'", Pebble::class.java).rawContent())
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
