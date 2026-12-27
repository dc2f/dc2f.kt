package com.dc2f.git

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTimeoutPreemptively
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.function.ThrowingSupplier
import java.io.File
import java.nio.file.Files
import java.time.Duration

internal class GitInfoLoaderCmdTest {

    @Test
    fun `loads a history that is larger than the buffer of a pipe`() {
        val repository = Files.createTempDirectory("dc2f-git").toFile()
        try {
            createHistory(repository, commits = 2000)
            val info = assertTimeoutPreemptively(Duration.ofSeconds(30), ThrowingSupplier {
                GitInfoLoaderCmd(repository.resolve("content").toPath()).load()
            })
            assertEquals(2000, info.size)
            assertEquals("Author 1", info["page1.md"]?.authorName)
            assertEquals("Author 2000", info["page2000.md"]?.authorName)
        } finally {
            repository.deleteRecursively()
        }
    }

    /** Every commit adds one page, by an author of its own. */
    private fun createHistory(repository: File, commits: Int) {
        git(repository, "init", "--quiet")
        val history = buildString {
            for (i in 1..commits) {
                append("commit refs/heads/test\n")
                append("committer Author $i <author@example.com> ${1700000000 + i} +0000\n")
                append("data 0\n")
                append("M 100644 inline content/page$i.md\n")
                append("data 0\n\n")
            }
        }
        git(repository, "fast-import", "--quiet", input = history)
        git(repository, "symbolic-ref", "HEAD", "refs/heads/test")
        repository.resolve("content").mkdir()
    }

    private fun git(repository: File, vararg args: String, input: String = "") {
        val process = ProcessBuilder("git", *args)
            .directory(repository)
            .redirectOutput(ProcessBuilder.Redirect.INHERIT)
            .redirectError(ProcessBuilder.Redirect.INHERIT)
            .start()
        process.outputStream.use { it.write(input.toByteArray()) }
        assertEquals(0, process.waitFor(), "git ${args.first()}")
    }
}
