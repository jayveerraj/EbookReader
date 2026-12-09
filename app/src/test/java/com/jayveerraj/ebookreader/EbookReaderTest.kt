package com.jayveerraj.ebookreader

import org.kxml2.io.KXmlParser
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.StringReader
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private fun parser(xml: String): XmlPullParser = EpubParser.configure(KXmlParser()).apply { setInput(StringReader(xml.trimIndent())) }

class EpubParserTest {
    @Test
    fun containerPointsToThePackageFile() {
        val xml = """
            <?xml version="1.0"?>
            <container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
              <rootfiles><rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/></rootfiles>
            </container>
        """
        assertEquals("OEBPS/content.opf", EpubParser.rootFile(parser(xml)))
    }

    @Test
    fun packageFileGivesMetadataSpineAndTablesOfContents() {
        val xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <package xmlns="http://www.idpf.org/2007/opf" version="3.0">
              <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
                <dc:title>  A   Tale </dc:title>
                <dc:title>Subtitle</dc:title>
                <dc:creator>Ann</dc:creator>
                <dc:creator>Bob</dc:creator>
              </metadata>
              <manifest>
                <item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/>
                <item id="ncx" href="toc.ncx" media-type="application/x-dtbncx+xml"/>
                <item id="c1" href="Text/chapter%201.xhtml" media-type="application/xhtml+xml"/>
                <item id="c2" href="Text/c2.xhtml" media-type="application/xhtml+xml"/>
                <item id="bad" href="../../outside.xhtml" media-type="application/xhtml+xml"/>
              </manifest>
              <spine toc="ncx">
                <itemref idref="c1"/><itemref idref="missing"/><itemref idref="bad"/><itemref idref="c2"/><itemref idref="c1"/>
              </spine>
            </package>
        """
        val opf = EpubParser.opf(parser(xml), "OEBPS/content.opf")
        assertEquals("A Tale", opf.title)
        assertEquals("Ann, Bob", opf.author)
        assertEquals(listOf("OEBPS/Text/chapter 1.xhtml", "OEBPS/Text/c2.xhtml"), opf.spine)
        assertEquals("OEBPS/nav.xhtml", opf.navPath)
        assertEquals("OEBPS/toc.ncx", opf.ncxPath)
        assertEquals("application/xhtml+xml", opf.mediaTypes["OEBPS/Text/c2.xhtml"])
    }

    @Test
    fun navReadsOnlyTheTocWithNesting() {
        val xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops">
            <body>
              <nav epub:type="landmarks"><ol><li><a href="Text/c2.xhtml">Start</a></li></ol></nav>
              <nav epub:type="toc"><h1>Contents</h1>
                <ol>
                  <li><a href="Text/c1.xhtml"><span>One</span></a>
                    <ol><li><a href="Text/c1.xhtml#part%202">Part 2</a></li></ol>
                  </li>
                  <li><a href="http://example.com/">Website</a></li>
                  <li><a href="Text/c2.xhtml">Two &amp; more</a></li>
                </ol>
              </nav>
            </body>
            </html>
        """
        assertEquals(
            listOf(
                TocEntry("One", "OEBPS/Text/c1.xhtml", null, 0),
                TocEntry("Part 2", "OEBPS/Text/c1.xhtml", "part 2", 1),
                TocEntry("Two & more", "OEBPS/Text/c2.xhtml", null, 0),
            ),
            EpubParser.nav(parser(xml), "OEBPS/nav.xhtml"),
        )
    }

    @Test
    fun ncxReadsNestedNavPoints() {
        val xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <!DOCTYPE ncx PUBLIC "-//NISO//DTD ncx 2005-1//EN" "http://www.daisy.org/z3986/2005/ncx-2005-1.dtd">
            <ncx xmlns="http://www.daisy.org/z3986/2005/ncx/" version="2005-1">
              <docTitle><text>Book</text></docTitle>
              <navMap>
                <navPoint id="p1" playOrder="1">
                  <navLabel><text>Chapter One</text></navLabel>
                  <content src="Text/c1.xhtml"/>
                  <navPoint id="p2" playOrder="2">
                    <navLabel><text>Scene</text></navLabel>
                    <content src="Text/c1.xhtml#s1"/>
                  </navPoint>
                </navPoint>
                <navPoint id="p3" playOrder="3">
                  <navLabel><text>Chapter Two</text></navLabel>
                  <content src="Text/c2.xhtml"/>
                </navPoint>
              </navMap>
            </ncx>
        """
        assertEquals(
            listOf(
                TocEntry("Chapter One", "OEBPS/Text/c1.xhtml", null, 0),
                TocEntry("Scene", "OEBPS/Text/c1.xhtml", "s1", 1),
                TocEntry("Chapter Two", "OEBPS/Text/c2.xhtml", null, 0),
            ),
            EpubParser.ncx(parser(xml), "OEBPS/toc.ncx"),
        )
    }

    @Test
    fun onlyFontObfuscationIsNotDrm() {
        fun encryption(algorithm: String) = """
            <encryption xmlns="urn:oasis:names:tc:opendocument:xmlns:container" xmlns:enc="http://www.w3.org/2001/04/xmlenc#">
              <enc:EncryptedData><enc:EncryptionMethod Algorithm="$algorithm"/></enc:EncryptedData>
            </encryption>
        """
        assertFalse(EpubParser.isDrmProtected(parser(encryption("http://www.idpf.org/2008/embedding"))))
        assertTrue(EpubParser.isDrmProtected(parser(encryption("http://www.w3.org/2001/04/xmlenc#aes128-cbc"))))
    }
}

class BookPathsTest {
    @Test
    fun relativeLinksResolveAgainstTheirFile() {
        assertEquals(BookLink("OEBPS/Images/a b.png", null), BookPaths.resolve("OEBPS/Text/c1.xhtml", "../Images/a%20b.png"))
        assertEquals(BookLink("OEBPS/Text/c2.xhtml", "note"), BookPaths.resolve("OEBPS/Text/c1.xhtml", "./c2.xhtml#note"))
        assertEquals(BookLink("OEBPS/Text/c1.xhtml", "top"), BookPaths.resolve("OEBPS/Text/c1.xhtml", "#top"))
        assertEquals(BookLink("cover.xhtml", null), BookPaths.resolve("OEBPS/Text/c1.xhtml", "/cover.xhtml"))
        assertEquals(BookLink("content.opf", null), BookPaths.resolve("", "content.opf"))
    }

    @Test
    fun linksOutOfTheBookAreRejected() {
        assertNull(BookPaths.resolve("OEBPS/c1.xhtml", "../../etc/passwd"))
        assertNull(BookPaths.resolve("OEBPS/c1.xhtml", "https://example.com/x.css"))
        assertNull(BookPaths.resolve("OEBPS/c1.xhtml", "mailto:a@b.c"))
        assertNull(BookPaths.resolve("OEBPS/c1.xhtml", "bad%zzname.xhtml"))
        assertNull(BookPaths.normalize("..\\evil.xhtml"))
        assertNull(BookPaths.normalize("/abs.xhtml"))
    }
}

class ZipGuardTest {
    @Test
    fun normalBookIsAllowed() {
        assertTrue(ZipGuard.isSafe(sequenceOf("mimetype" to 20L, "OEBPS/" to 0L, "OEBPS/c1.xhtml" to 5_000L)))
    }

    @Test
    fun zipSlipNamesAreRejected() {
        assertFalse(ZipGuard.isSafe(sequenceOf("OEBPS/../../evil.so" to 10L)))
    }

    @Test
    fun tooManyOrTooLargeFilesAreRejected() {
        assertFalse(ZipGuard.isSafe(generateSequence(0) { it + 1 }.map { "f$it" to 1L }.take(ZipGuard.MAX_ENTRIES + 1)))
        assertFalse(ZipGuard.isSafe(sequenceOf("big.png" to ZipGuard.MAX_ENTRY_BYTES + 1)))
        val manyLarge = (0..ZipGuard.MAX_TOTAL_BYTES / ZipGuard.MAX_ENTRY_BYTES).asSequence().map { "f$it" to ZipGuard.MAX_ENTRY_BYTES }
        assertFalse(ZipGuard.isSafe(manyLarge))
    }

    @Test
    fun fileThatUnpacksLargerThanTheLimitFails() {
        val input = LimitedInputStream(ByteArrayInputStream(ByteArray(100)), 99)
        assertFailsWith<IOException> { input.readBytes() }
        assertEquals(100, LimitedInputStream(ByteArrayInputStream(ByteArray(100)), 100).readBytes().size)
    }
}

class RecentBooksTest {
    @Test
    fun booksSurviveSaving() {
        val books = listOf(
            RecentBook("content://a/1", "Tale\tof\nTwo", "Ann", 3, 0.25f, "Chapter\tThree"),
            RecentBook("content://a/2", "Notes", "", 0, 0f, ""),
        )
        assertEquals(
            listOf(
                RecentBook("content://a/1", "Tale of Two", "Ann", 3, 0.25f, "Chapter Three"),
                RecentBook("content://a/2", "Notes", "", 0, 0f, ""),
            ),
            RecentBooks.decode(RecentBooks.encode(books)),
        )
    }

    @Test
    fun brokenLinesAreSkippedAndValuesClamped() {
        assertEquals(
            listOf(RecentBook("content://a/1", "A", "B", 0, 1f, "C")),
            RecentBooks.decode("x\t7.5\tcontent://a/1\tA\tB\tC\nonly-one-part\n3\t0.1\t \tB\t\t"),
        )
    }

    @Test
    fun reopenedBookMovesToTopAndListIsCapped() {
        val books = (1..RecentBooks.MAX).map { RecentBook("content://a/$it", "$it", "", 0, 0f, "") }
        val updated = RecentBooks.add(books, RecentBook("content://a/5", "5", "", 9, 0.5f, ""))
        assertEquals(RecentBook("content://a/5", "5", "", 9, 0.5f, ""), updated.first())
        assertEquals(RecentBooks.MAX, updated.size)
        assertEquals(1, updated.count { it.uri == "content://a/5" })

        val withNew = RecentBooks.add(books, RecentBook("content://b/1", "new", "", 0, 0f, ""))
        assertEquals(RecentBooks.MAX, withNew.size)
        assertTrue(withNew.none { it.uri == "content://a/${RecentBooks.MAX}" })
    }
}

class ReaderCssTest {
    @Test
    fun paperUsesWarmColoursAndSoftensImages() {
        val paper = readerCss(ReaderSettings(theme = ReaderTheme.Paper), 56, 48)
        assertTrue("#F6F1E7" in paper)
        assertTrue("#2E2A24" in paper)
        assertTrue("filter:" in paper)
        assertFalse("filter:" in readerCss(ReaderSettings(), 56, 48))
    }
}
