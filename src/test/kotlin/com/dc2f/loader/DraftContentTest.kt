package com.dc2f.loader

import com.dc2f.ContentBranchDef
import com.dc2f.ContentDef
import com.dc2f.ContentLoader
import com.dc2f.ContentReference
import com.dc2f.Nestable
import com.dc2f.Website
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path

internal class DraftContentTest {
    interface DraftTestSite : Website<DraftTestPage>

    @Nestable("page")
    interface DraftTestPage : ContentBranchDef<DraftTestPage> {
        val title: String
        val related: ContentReference?
    }

    @TempDir
    lateinit var root: Path

    private fun write(directory: String, yaml: String) {
        val dir = Files.createDirectories(root.resolve(directory))
        Files.write(dir.resolve("_index.yml"), yaml.toByteArray())
    }

    /** All loaded paths, except for the root. */
    private fun load(includeDrafts: Boolean = false) =
        ContentLoader(DraftTestSite::class, includeDrafts).load(root) { _, context ->
            context.contentByPath.keys.map { it.toString() }.filter { it.isNotEmpty() }.sorted()
        }

    private fun messages(error: Throwable) =
        generateSequence(error) { it.cause }.joinToString { it.message.orEmpty() }

    @Test
    fun leavesOutDraftsAndEverythingBelow() {
        write("", "name: Test")
        write("001.published.page", "title: Published\ndraft: false")
        write("002.unfinished.page", "title: Unfinished\ndraft: true")
        write("002.unfinished.page/001.child.page", "title: Child")

        assertEquals(listOf("published"), load())
        assertEquals(
            listOf("published", "unfinished", "unfinished/child"),
            load(includeDrafts = true)
        )
    }

    @Test
    fun draftsMayBeIncomplete() {
        write("", "name: Test")
        write("001.unfinished.page", "draft: true")

        assertEquals(emptyList<String>(), load())
        val error = assertThrows(Exception::class.java) { load(includeDrafts = true) }
        assertTrue(messages(error).contains("title"), messages(error))
    }

    @Test
    fun linkingToADraftFails() {
        write("", "name: Test")
        write("001.published.page", "title: Published\nrelated: /unfinished")
        write("002.unfinished.page", "title: Unfinished\ndraft: true")

        val error = assertThrows(IllegalArgumentException::class.java) { load() }
        assertTrue(messages(error).contains("Invalid content path: unfinished"), messages(error))
        assertEquals(listOf("published", "unfinished"), load(includeDrafts = true))
    }

    @Test
    fun rejectsAnythingButABoolean() {
        write("", "name: Test")
        write("001.unfinished.page", "title: Unfinished\ndraft: yes")
        assertEquals(emptyList<String>(), load())

        write("001.unfinished.page", "title: Unfinished\ndraft: 'true'")
        val error = assertThrows(IllegalArgumentException::class.java) { load() }
        assertTrue(messages(error).contains("draft must be true or false"), messages(error))
    }

    @Test
    fun theRootCannotBeADraft() {
        write("", "name: Test\ndraft: true")

        val error = assertThrows(IllegalArgumentException::class.java) { load() }
        assertTrue(messages(error).contains("root content can't be a draft"), messages(error))
    }
}
