package com.dc2f.richtext.markdown

import com.dc2f.*
import com.dc2f.render.*
import com.dc2f.richtext.Pebble
import com.fasterxml.jackson.annotation.JacksonInject
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.*

/** Links to a section of a page, checked against content which is actually loaded from disk. */
class MarkdownSectionLinkTest {

    interface SectionTestSite : Website<SectionTestPage>

    @Nestable("page")
    interface SectionTestPage : ContentBranchDef<SectionTestPage>, WithContentSymlink, WithRedirect {
        val title: String?
        @set:JacksonInject("body")
        var body: Markdown?
        @set:JacksonInject("html")
        var html: Pebble?
        @set:JacksonInject("index")
        var index: SectionTestPage?

        override fun contentSymlink(): ContentDef? = index
    }

    private object TestTheme : Theme() {
        override fun configure(config: ThemeConfig) {}

        override fun renderLinkTitle(content: ContentDef): String? =
            (content as SectionTestPage).title
    }

    @TempDir
    lateinit var root: Path

    private fun write(file: String, content: String) {
        val path = root.resolve(file)
        Files.createDirectories(path.parent)
        Files.write(path, content.toByteArray())
    }

    /** Creates a site with a page `guide` which contains [markdown], and the page `manual` to link to. */
    private fun writeSite(markdown: String) {
        write("_index.yml", "name: Test")
        // `guide` is loaded and validated before `manual`.
        write("001.guide.page/_index.yml", "title: Guide")
        write("001.guide.page/@body.md", markdown)
        write("002.manual.page/_index.yml", "title: Manual")
        write(
            "002.manual.page/@body.md", """
            # Manual

            ## Update it

            ## Update it

            ## What's *new* in Übersicht?

            <a id="custom-anchor"></a>
            """.trimIndent()
        )
    }

    private fun <T> load(process: (LoaderContext) -> T): T =
        ContentLoader(SectionTestSite::class).load(root) { _, context -> process(context) }

    private fun LoaderContext.page(path: String) =
        contentByPath.getValue(ContentPath.parse(path)) as SectionTestPage

    private fun LoaderContext.renderContext(node: ContentDef): RenderContext<ContentDef> {
        val out = AppendableOutput(StringBuilder())
        return InMemoryRenderContext(
            BaseRenderContextData(
                node = node,
                metadata = metadata.getValue(node),
                theme = TestTheme,
                out = out,
                renderer = SinglePageStreamRenderer(TestTheme, this, UrlConfig(), out, root),
                forOutputType = OutputType.html
            ),
            null
        )
    }

    private fun renderGuide(markdown: String): String {
        writeSite(markdown)
        return load { context ->
            val guide = context.page("guide")
            guide.body!!.renderedContent(context.renderContext(guide)).trim()
        }
    }

    private fun validationError(markdown: String): String {
        writeSite(markdown)
        return assertFailsWith<IllegalArgumentException> { load { } }.message.orEmpty()
    }

    private fun assertMessage(message: String, vararg expected: String) =
        expected.forEach { assertTrue(message.contains(it), "expected '$it' in: $message") }

    @Test
    fun linkWithoutSection() {
        assertEquals(
            """<p><a href="/manual/" title="Manual">Update</a></p>""",
            renderGuide("[Update](../manual)")
        )
    }

    @Test
    fun sectionOfAnotherPage() {
        assertEquals(
            """<p><a href="/manual/#update-it" title="Manual">Update</a></p>""",
            renderGuide("[Update](../manual#update-it)")
        )
        assertEquals(
            """<p><a href="/manual/#update-it" title="Manual">Update</a></p>""",
            renderGuide("[Update](/manual#update-it)")
        )
    }

    @Test
    fun sectionIdsAreTheRenderedOnes() {
        writeSite("Nothing")
        val rendered = load { context ->
            val manual = context.page("manual")
            manual.body!!.renderedContent(context.renderContext(manual))
        }
        val ids = Regex("id=\"([^\"]+)\"").findAll(rendered).map { it.groupValues[1] }.toList()
        assertEquals(5, ids.size, rendered)

        ids.forEach { id ->
            assertMessage(renderGuide("[link](../manual#$id)"), "href=\"/manual/#$id\"")
        }
    }

    @Test
    fun percentEncodedSection() {
        assertMessage(
            renderGuide("[link](../manual#whats-new-in-%C3%BCbersicht)"),
            "href=\"/manual/#whats-new-in-%C3%BCbersicht\""
        )
    }

    @Test
    fun sectionOfTheSamePage() {
        assertMessage(
            renderGuide("[Down](#further-down)\n\n## Further down"),
            """<a href="#further-down">Down</a>"""
        )
    }

    @Test
    fun sectionOfTheSamePageInASummary() {
        writeSite("[Down](#further-down)\n\n## Further down")
        load { context ->
            // Like a list of articles, which is rendered on another page.
            val list = context.renderContext(context.rootNode)
            assertMessage(context.page("guide").body!!.summary(list), "href=\"/guide/#further-down\"")
        }
    }

    @Test
    fun unknownPageWithSection() {
        assertMessage(validationError("[x](../missing#update-it)"), "guide", "Invalid link to {../missing#update-it}")
    }

    @Test
    fun unknownSection() {
        assertMessage(
            validationError("[x](../manual#delete-it)"),
            "guide", "Invalid link to {../manual#delete-it}", "no section 'delete-it' in 'manual'", "update-it, update-it-1"
        )
        assertMessage(
            validationError("[x](#delete-it)\n\n## Something"),
            "Invalid link to {#delete-it}", "no section 'delete-it' in 'guide'", "something"
        )
        assertMessage(validationError("[x](../manual#100%-new)"), "no section '100%-new' in 'manual'")
    }

    @Test
    fun missingSectionName() {
        assertMessage(validationError("[x](../manual#)"), "Invalid link to {../manual#}")
        assertMessage(validationError("[x](#)"), "Invalid link to {#}")
    }

    @Test
    fun sectionOfAFolderIsLookedUpInItsIndex() {
        write("003.folder.page/_index.yml", "title: Folder")
        write("003.folder.page/@index.page/@body.md", "## Overview")

        assertMessage(renderGuide("[x](../folder#overview)"), "href=\"/folder/#overview\"")
        assertMessage(validationError("[x](../folder#missing)"), "no section 'missing' in 'folder'")
    }

    /** Renames the section `overview` in the index page of a folder to `summary`, and reloads it. */
    private fun renameSectionInFolderIndex(guide: String, afterReload: (LoaderContext) -> Unit) {
        writeSite(guide)
        write("003.folder.page/@index.page/@body.md", "## Overview")
        val (_, context) = ContentLoader(SectionTestSite::class).loadWithoutClose(root)
        context.use {
            write("003.folder.page/@index.page/@body.md", "## Summary")
            // Like the development server, which only reloads the page which was changed.
            it.reload(it.page("folder/@index"))
            afterReload(it)
        }
    }

    @Test
    fun removedSectionIsNoticedAfterReload() =
        renameSectionInFolderIndex("[x](../folder#overview)") { context ->
            assertEquals(LoaderContext.LoaderPhase.Error, context.phase)

            // The previous text of the page must not be validated any more.
            write("001.guide.page/@body.md", "[x](../folder#summary)")
            context.reload(context.page("guide"))
            assertEquals(LoaderContext.LoaderPhase.Finished, context.phase)
        }

    @Test
    fun sectionAndLinkOnTheSamePageAreRenamedTogether() {
        writeSite("[x](#before)\n\n## Before")
        val (_, context) = ContentLoader(SectionTestSite::class).loadWithoutClose(root)
        context.use {
            write("001.guide.page/@body.md", "[x](#after)\n\n## After")
            it.reload(it.page("guide"))
            assertEquals(LoaderContext.LoaderPhase.Finished, it.phase)
        }
    }

    @Test
    fun addedSectionIsKnownAfterReload() =
        renameSectionInFolderIndex("Nothing") { context ->
            write("001.guide.page/@body.md", "[x](../folder#summary)")
            context.reload(context.page("guide"))
            assertEquals(LoaderContext.LoaderPhase.Finished, context.phase)
        }

    @Test
    fun sectionOfARedirectIsLookedUpInItsTarget() {
        // The redirects are validated after the links to them.
        write("003.moved.page/_index.yml", "redirect: ../moved-again")
        write("004.moved-again.page/_index.yml", "redirect: /manual")
        assertMessage(renderGuide("[x](../moved#update-it)"), "href=\"/manual/#update-it\"")
        assertMessage(validationError("[x](../moved#missing)"), "no section 'missing' in 'moved'", "update-it")
    }

    @Test
    fun redirectLoopIsNotFollowedForever() {
        write("003.a.page/_index.yml", "redirect: /b")
        write("004.b.page/_index.yml", "redirect: /a")
        writeSite("[x](../a#section)")
        load { }
    }

    @Test
    fun trailingSlash() {
        assertMessage(renderGuide("[x](../manual/)"), "href=\"/manual/\"")
        assertMessage(renderGuide("[x](../manual/#update-it)"), "href=\"/manual/#update-it\"")
        assertMessage(renderGuide("[x](/manual/#update-it)"), "href=\"/manual/#update-it\"")
    }

    @Test
    fun relativeLinkInASummary() {
        write("003.folder.page/_index.yml", "title: Folder")
        write("003.folder.page/001.child.page/@body.md", "[x](../sibling)")
        write("003.folder.page/002.sibling.page/_index.yml", "title: Sibling")
        writeSite("Nothing")
        load { context ->
            // Relative to the page the summary belongs to, not to the page which shows it.
            val list = context.renderContext(context.page("folder"))
            assertMessage(
                context.page("folder/child").body!!.summary(list),
                "href=\"/folder/sibling/\""
            )
        }
    }

    @Test
    fun htmlAnchors() {
        assertMessage(renderGuide("[x](#a)\n\n<div id=a>text</div>"), "href=\"#a\"")
        assertMessage(renderGuide("[x](#a)\n\ntext <a class=\"b\" name=\"a\"></a>"), "href=\"#a\"")
        assertMessage(renderGuide("[x](#a)\n\n<DIV ID=\"a\">text</DIV>"), "href=\"#a\"")
        assertMessage(validationError("[x](#a)\n\n<input name=\"a\">"), "no section 'a' in 'guide'")
    }

    @Test
    fun sectionsAreStillKnownAfterAFailedReload() {
        writeSite("Nothing")
        val (_, context) = ContentLoader(SectionTestSite::class).loadWithoutClose(root)
        context.use {
            write("002.manual.page/_index.yml", "title: [")
            it.reload(it.page("manual"))
            assertEquals(LoaderContext.LoaderPhase.Error, it.phase)

            write("001.guide.page/@body.md", "[x](../manual#missing)")
            it.reload(it.page("guide"))
            assertEquals(LoaderContext.LoaderPhase.Error, it.phase)

            write("001.guide.page/@body.md", "[x](../manual#update-it)")
            it.reload(it.page("guide"))
            assertEquals(LoaderContext.LoaderPhase.Finished, it.phase)
        }
    }

    @Test
    fun childCanBeFixedAfterAFailedReloadOfItsFolder() {
        writeSite("Nothing")
        write("003.folder.page/001.first.page/_index.yml", "title: First")
        write("003.folder.page/002.second.page/_index.yml", "title: Second")
        val (_, context) = ContentLoader(SectionTestSite::class).loadWithoutClose(root)
        context.use {
            write("003.folder.page/001.first.page/@body.md", "[x](../second)")
            write("003.folder.page/002.second.page/_index.yml", "title: [")
            it.reload(it.page("folder"))
            assertEquals(LoaderContext.LoaderPhase.Error, it.phase)

            write("003.folder.page/002.second.page/_index.yml", "title: Fixed")
            it.reload(it.page("folder/second"))
            assertEquals(LoaderContext.LoaderPhase.Finished, it.phase)
        }
    }

    @Test
    fun linkWithQuery() {
        assertMessage(validationError("[x](../manual?a=b#update-it)"), "Invalid link to {../manual?a=b#update-it}")
    }

    @Test
    fun sectionIsNotCheckedIfThePageIsNotOnlyMarkdown() {
        write("003.template.page/@html.peb", "<h2 id=\"faq\">FAQ</h2>")
        write("004.empty.page/_index.yml", "title: Built by the theme")

        assertMessage(renderGuide("[x](../template#faq)"), "href=\"/template/#faq\"")
        assertMessage(renderGuide("[x](../empty#faq)"), "href=\"/empty/#faq\"")
    }

    @Test
    fun otherLinksAreKept() {
        assertEquals(
            """<p><a href="https://example.com/a#b">x</a> <a href="mailto:a@example.com">y</a></p>""",
            renderGuide("[x](https://example.com/a#b) [y](mailto:a@example.com)")
        )
        assertMessage(renderGuide("[x](@node.title)"), "<a href=\"Guide\">x</a>")
        assertMessage(renderGuide("[TOC]\n\n# First"), "md-toc", "<a href=\"#first\">First</a>")
    }
}
