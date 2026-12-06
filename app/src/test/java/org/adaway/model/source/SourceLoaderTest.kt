package org.adaway.model.source

import org.adaway.db.dao.HostListItemDao
import org.adaway.db.entity.HostListItem
import org.adaway.db.entity.HostsSource
import org.adaway.db.entity.ListType
import org.adaway.model.source.SourceLoader.Companion.HOSTS_PARSER_PATTERN
import org.adaway.util.RegexUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.BufferedReader
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.Reader
import java.io.StringReader
import java.lang.reflect.Proxy
import java.nio.charset.StandardCharsets

class SourceLoaderTest {

    @Test(timeout = 5000)
    fun streamsRawInputStreamAcrossChunkBoundaries() {
        val sb = StringBuilder(320 * 1024)
        val expectedCount = 12_000
        for (i in 0 until expectedCount) {
            sb.append("0.0.0.0 host").append(i).append(".chunk-test.example\n")
        }
        val bytes = sb.toString().toByteArray(StandardCharsets.UTF_8)
        assertTrue("Test payload should exceed 256 KiB chunk size", bytes.size > 256 * 1024)

        val recording = RecordingDao()
        SourceLoader(source(allowEnabled = false, redirectEnabled = false))
            .parse(ByteArrayInputStream(bytes), recording.dao)

        assertEquals(expectedCount, recording.items.size)
        assertEquals("host0.chunk-test.example", recording.items.first().host)
        assertEquals("host${expectedCount - 1}.chunk-test.example", recording.items.last().host)
    }

    @Test(timeout = 5000)
    fun importsPlainDomainLists() {
        val recording = parse(
            source(allowEnabled = false, redirectEnabled = false),
            "# Title: domain list\n" +
                "Ads.Example.com\n" +
                "tracker.example.org # trailing comment\n" +
                "  spaced.example.net  \n" +
                "localhost\n" +
                "0.0.0.0\n" +
                "example.com##.banner\n" +
                "two.example.com three.example.com\n" +
                "/ads/banner.js\n" +
                "*.wild.example.com\n"
        )

        assertHosts(recording, "ads.example.com", "tracker.example.org", "spaced.example.net")
        assertItems(recording, ListType.BLOCKED, null)
    }

    @Test(timeout = 5000)
    fun importsEveryAliasForSupportedBlockAddresses() {
        val recording = parse(
            source(allowEnabled = false, redirectEnabled = false),
            "127.0.0.1 first.example second.example\n" +
                "0.0.0.0 third.example fourth.example\n" +
                "::1 fifth.example sixth.example"
        )

        assertHosts(
            recording,
            "first.example", "second.example", "third.example",
            "fourth.example", "fifth.example", "sixth.example"
        )
        assertItems(recording, ListType.BLOCKED, null)
    }

    @Test(timeout = 5000)
    fun importsAliasesAcrossWhitespaceAndStopsAtFirstComment() {
        val recording = parse(
            source(allowEnabled = false, redirectEnabled = false),
            " \t0.0.0.0\tFirst.example  second.example\tthird.example# ignored.example\n" +
                "127.0.0.1 fourth.example\t # fifth.example\n" +
                "  # comment.example\n"
        )

        assertHosts(recording, "First.example", "second.example", "third.example", "fourth.example")
        assertItems(recording, ListType.BLOCKED, null)
    }

    @Test(timeout = 5000)
    fun invalidAliasesDoNotDiscardOtherAliases() {
        val recording = parse(
            source(allowEnabled = false, redirectEnabled = false),
            "0.0.0.0 bad!first.example valid.example *.invalid.example final.example\n" +
                "0.0.0.0 another.example bad!last.example"
        )

        assertHosts(recording, "valid.example", "final.example", "another.example")
        assertItems(recording, ListType.BLOCKED, null)
    }

    @Test(timeout = 5000)
    fun skipsLocalhostWithoutDiscardingAliases() {
        val recording = parse(
            source(allowEnabled = false, redirectEnabled = false),
            "127.0.0.1 localhost ads.example localhost more-ads.example"
        )

        assertHosts(recording, "ads.example", "more-ads.example")
        assertItems(recording, ListType.BLOCKED, null)
    }

    @Test(timeout = 5000)
    fun redirectsEveryValidAliasWhenEnabled() {
        val recording = parse(
            source(allowEnabled = false, redirectEnabled = true),
            "192.0.2.1 first.example *.second.example bad!alias.example third.example\n" +
                "not-an-ip ignored.example ignored-alias.example"
        )

        assertHosts(recording, "first.example", "*.second.example", "third.example")
        assertItems(recording, ListType.REDIRECTED, "192.0.2.1")
    }

    @Test(timeout = 5000)
    fun ignoresRedirectAliasesWhenDisabled() {
        val recording = parse(
            source(allowEnabled = false, redirectEnabled = false),
            "192.0.2.1 ignored.example ignored-alias.example\n" +
                "0.0.0.0 blocked.example blocked-alias.example"
        )

        assertHosts(recording, "blocked.example", "blocked-alias.example")
        assertItems(recording, ListType.BLOCKED, null)
    }

    @Test(timeout = 5000)
    fun insertsAliasesAcrossBatchBoundary() {
        val line = StringBuilder("0.0.0.0")
        val expected = HashSet<String>()
        val count = 2 * SourceLoader.INSERT_BATCH_SIZE + 5
        for (i in 0 until count) {
            val hostname = "alias$i.example"
            line.append(' ').append(hostname)
            expected.add(hostname)
        }
        val recording = parse(source(allowEnabled = false, redirectEnabled = false), line.toString())

        assertEquals(expected, hosts(recording))
        assertEquals(count, recording.items.size)
        assertEquals(
            listOf(SourceLoader.INSERT_BATCH_SIZE, SourceLoader.INSERT_BATCH_SIZE, 5),
            recording.batchSizes
        )
        assertItems(recording, ListType.BLOCKED, null)
    }

    @Test(timeout = 5000)
    fun ordinaryHostsAndDomainOnlyLinesAreImported() {
        val recording = parse(
            source(allowEnabled = false, redirectEnabled = false),
            "127.0.0.1 MixedCase.example\n" +
                "domain-only.example\n" +
                "127.0.0.2 unsupported.example\n" +
                "# comment.example\n"
        )

        assertHosts(recording, "MixedCase.example", "domain-only.example")
        assertItems(recording, ListType.BLOCKED, null)
    }

    @Test(timeout = 5000)
    fun allowSourcesKeepExistingSingleHostnameBehavior() {
        val recording = parse(
            source(allowEnabled = true, redirectEnabled = false),
            "  Allowed.example  \n" +
                "*.wildcard.example\n" +
                "0.0.0.0 first.example second.example\n" +
                "first.example second.example\n" +
                "# comment.example\n"
        )

        assertHosts(recording, "Allowed.example", "*.wildcard.example")
        assertItems(recording, ListType.ALLOWED, null)
    }

    @Test(timeout = 5000)
    fun importsAdblockDomainRulesWithSubdomains() {
        val recording = parse(
            source(allowEnabled = false, redirectEnabled = false),
            "[Adblock Plus 2.0]\n" +
                "! Title: test list\n" +
                "||Ads.Example.com^\n" +
                "||tracker.example.org^\$important\n" +
                "||path.example.net^/banner\n" +
                "||third.example.net^\$third-party\n" +
                "||wild*.example.net^\n" +
                "||example.com/ads.js\n" +
                "example.com##.banner\n"
        )

        assertHosts(
            recording,
            "ads.example.com", "*.ads.example.com",
            "tracker.example.org", "*.tracker.example.org"
        )
        assertItems(recording, ListType.BLOCKED, null)
    }

    @Test(timeout = 5000)
    fun importsAdblockExceptionRulesAsAllowed() {
        val recording = parse(
            source(allowEnabled = false, redirectEnabled = false),
            "@@||good.example.com^\n"
        )

        assertHosts(recording, "good.example.com", "*.good.example.com")
        assertItems(recording, ListType.ALLOWED, null)
    }

    @Test(timeout = 5000)
    fun allowSourcesStripTrailingComments() {
        val recording = parse(
            source(allowEnabled = true, redirectEnabled = false),
            "# allow list\n" +
                "example.com # my bank\n" +
                "  sub.example.org   # indented\n" +
                "plain.example.net\n"
        )

        assertHosts(recording, "example.com", "sub.example.org", "plain.example.net")
        assertItems(recording, ListType.ALLOWED, null)
    }

    @Test
    fun failsWhenTheSourceIsCutShort() {
        val recording = RecordingDao()
        // A download that breaks in the middle of the source must not be considered as synchronized
        val failing = object : Reader() {
            private val start = StringReader("0.0.0.0 ads.example.com\n0.0.0.0 track")

            @Throws(IOException::class)
            override fun read(buffer: CharArray, offset: Int, length: Int): Int {
                val read = start.read(buffer, offset, length)
                if (read == -1) {
                    throw IOException("Connection reset")
                }
                return read
            }

            override fun close() = Unit
        }
        try {
            SourceLoader(source(allowEnabled = false, redirectEnabled = false))
                .parse(BufferedReader(failing), recording.dao)
            fail("A cut short source must fail.")
        } catch (_: IOException) {
            // Expected
        }
    }

    @Test
    fun testHostParser() {
        var matcher = HOSTS_PARSER_PATTERN.matcher("# [mocean.mobi]")
        assertFalse(matcher.matches())
        matcher = HOSTS_PARSER_PATTERN.matcher("127.0.0.1 www.domain.com ## some comments #")
        assertTrue(matcher.matches())
        assertEquals("127.0.0.1", matcher.group(1))
        assertEquals("www.domain.com", matcher.group(2))
        matcher = HOSTS_PARSER_PATTERN.matcher("127.0.0.1 ad.domain.net ## some comments")
        assertTrue(matcher.matches())
        assertEquals("127.0.0.1", matcher.group(1))
        assertEquals("ad.domain.net", matcher.group(2))
    }

    @Test
    fun isValidHostname() {
        for (validName in VALID_NAMES) {
            assertTrue(
                "The hostname '$validName' should be valid.",
                RegexUtils.isValidHostname(validName)
            )
        }
    }

    @Test
    fun isValidWhitelistHostname() {
        for (validName in VALID_NAMES) {
            assertTrue(
                "The hostname '$validName' should be a valid white list host name.",
                RegexUtils.isValidWildcardHostname(validName)
            )
        }
        for (wildcardName in VALID_WILDCARD_NAMES) {
            assertTrue(
                "The wildcard hostname '$wildcardName' should be valid.",
                RegexUtils.isValidWildcardHostname(wildcardName)
            )
        }
    }

    @Test
    fun isInvalidHostname() {
        for (invalidName in INVALID_NAMES) {
            assertFalse(
                "The hostname '$invalidName' should not be valid.",
                RegexUtils.isValidHostname(invalidName)
            )
        }
    }

    @Test
    fun isInvalidWhitelistHostname() {
        for (invalidName in INVALID_NAMES) {
            assertFalse(
                "The hostname '$invalidName' should not be valid.",
                RegexUtils.isValidWildcardHostname(invalidName)
            )
        }
        for (invalidWildcardName in INVALID_WILDCARD_NAMES) {
            assertFalse(
                "The wildcard hostname '$invalidWildcardName' should not be valid.",
                RegexUtils.isValidWildcardHostname(invalidWildcardName)
            )
        }
    }

    private class RecordingDao {
        val items = ArrayList<HostListItem>()
        val batchSizes = ArrayList<Int>()
        val clearedSources = ArrayList<Int>()
        val dao: HostListItemDao = Proxy.newProxyInstance(
            HostListItemDao::class.java.classLoader,
            arrayOf(HostListItemDao::class.java)
        ) { _, method, args ->
            when {
                method.name == "clearSourceHosts" -> {
                    clearedSources.add(args[0] as Int)
                    null
                }
                method.name == "insert" && args[0] is Array<*> -> {
                    @Suppress("UNCHECKED_CAST")
                    val batch = args[0] as Array<HostListItem>
                    batchSizes.add(batch.size)
                    items.addAll(batch)
                    null
                }
                else -> throw AssertionError("Unexpected DAO call: ${method.name}")
            }
        } as HostListItemDao
    }

    companion object {
        // Test data comes from Guava InternetDomainName unit test
        // https://github.com/google/guava/blob/master/android/guava-tests/test/com/google/common/net/InternetDomainNameTest.java
        private const val ALMOST_TOO_MANY_LEVELS =
            "a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a"
        private const val ALMOST_TOO_LONG =
            "aaaaa.aaaaa.aaaaa.aaaaa.aaaaa.aaaaa.aaaaa.aaaaa.aaaaa.aaaaa.aaaaa.aaaaa.aaaaa.aaaaa.aaaaa.aaaaa.aaaaa.aaaaa.aaaaa.aaaaa.aaaaa.aaaaa.aaaaa.aaaaa.aaaaa.aaaaa.aaaaa.aaaaa.aaaaa.aaaaa.aaaaa.aaaaa.aaaaa.aaaaa.aaaaa.aaaaa.aaaaa.aaaaa.aaaaa.aaaaa.a1234567890.c"

        private val VALID_NAMES = setOf(
            "foo.com",
            "f-_-o.cOM",
            "f--1.com",
            "f11-1.com",
            "www",
            "abc.a23",
            "biz.com.ua",
            "x",
            "fOo",
            "f--o",
            "f_a",
            ALMOST_TOO_MANY_LEVELS,
            ALMOST_TOO_LONG
        )

        private val INVALID_NAMES = setOf(
            "",
            " ",
            "127.0.0.1",
            "::1",
            "13",
            "abc.12c",
            "foo-.com",
            "_bar.quux",
            "foo+bar.com",
            "foo!bar.com",
            ".foo.com",
            "..bar.com",
            "baz..com",
            "..quiffle.com",
            "fleeb.com..",
            ".",
            "..",
            "...",
            "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa.com",
            "$ALMOST_TOO_MANY_LEVELS.com",
            "$ALMOST_TOO_LONG.d"
        )

        // The following are generally valid if the wildcards match at least against a single [a-zA-Z],
        // or even [a-zA-Z0-9] in some circumstances.
        // However, keep in mind that they can also match against invalid host names, like when matching a
        // single [-_.] or empty string. But, because this is a white list, this is not an issue for us.
        private val VALID_WILDCARD_NAMES = setOf(
            "*.example.com",
            "?.example.com",
            "*-example.com",
            "?-example.com",
            "*_example.com",
            "?_example.com",
            "example.*",
            "example.?",
            "example-*",
            "example-?",
            "example_*",
            "example_?",
            "sub.*.example.com",
            "sub.?.example.com",
            "f--?.com",
            "*",
            "?"
        )

        // The following cannot be valid in any circumstance, because they can never match against a valid host name.
        private val INVALID_WILDCARD_NAMES = setOf(
            "abc.12*",
            "abc.12?",
            "foo*-.com",
            "foo?-.com",
            "_*bar.quux",
            "_?bar.quux",
            "foo?+*bar.com",
            "foo?!*bar.com",
            ".*foo.com",
            ".?foo.com",
            "..*bar.com",
            "..?bar.com",
            "*..bar.com",
            "?..bar.com",
            "baz*..com",
            "baz?..com",
            "fleeb.com*..",
            "fleeb.com?..",
            "fleeb.com..*",
            "fleeb.com..?"
        )

        private fun source(allowEnabled: Boolean, redirectEnabled: Boolean): HostsSource =
            HostsSource().apply {
                id = 42
                isAllowEnabled = allowEnabled
                isRedirectEnabled = redirectEnabled
            }

        private fun parse(source: HostsSource, text: String): RecordingDao {
            val recording = RecordingDao()
            try {
                SourceLoader(source).parse(BufferedReader(StringReader(text)), recording.dao)
            } catch (e: IOException) {
                throw AssertionError("Failed to parse source.", e)
            }
            assertEquals(listOf(source.id), recording.clearedSources)
            return recording
        }

        private fun hosts(recording: RecordingDao): Set<String> =
            recording.items.mapTo(HashSet()) { it.host }

        private fun assertHosts(recording: RecordingDao, vararg expected: String) {
            assertEquals(expected.toSet(), hosts(recording))
            assertEquals(expected.size, recording.items.size)
        }

        private fun assertItems(recording: RecordingDao, type: ListType, redirection: String?) {
            for (item in recording.items) {
                assertEquals(type, item.type)
                assertEquals(redirection, item.redirection)
                assertEquals(42, item.sourceId)
                assertTrue(item.isEnabled)
            }
        }
    }
}
