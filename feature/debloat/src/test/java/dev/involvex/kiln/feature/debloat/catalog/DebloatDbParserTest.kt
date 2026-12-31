package dev.involvex.kiln.feature.debloat.catalog

import dev.involvex.kiln.core.model.DebloatRating
import dev.involvex.kiln.core.model.ProtectedPackages
import java.io.File
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class DebloatDbParserTest {
    private fun shippedAssetText(): String {
        val candidates =
            listOf(
                File("src/main/assets/debloat-db.json"),
                File("feature/debloat/src/main/assets/debloat-db.json"),
            )
        val file = candidates.firstOrNull { it.isFile }
            ?: error("debloat-db.json not found under ${candidates.map { it.path }}")
        return file.readText()
    }

    @Test
    fun empty_packages_keeps_metadata() {
        val doc = DebloatDbParser.parse(
            """
            {
              "version": 1,
              "source": "kiln-empty",
              "notes": "No invented ratings.",
              "packages": []
            }
            """.trimIndent(),
        )
        assertEquals(1, doc.version)
        assertEquals("kiln-empty", doc.source)
        assertEquals("No invented ratings.", doc.notes)
        assertTrue(doc.entries.isEmpty())
        assertEquals(0, doc.packageCount)
    }

    @Test
    fun fixture_maps_ratings_and_defaults() {
        val doc = DebloatDbParser.parse(
            """
            {
              "version": 2,
              "source": "test-fixture",
              "packages": [
                {
                  "pkg": "com.example.safe",
                  "label": "Safe",
                  "vendor": "AOSP",
                  "category": "demo",
                  "rating": "RECOMMENDED",
                  "description": "Fixture only",
                  "breaks": ["nothing"]
                },
                {
                  "pkg": "com.example.weird",
                  "rating": "NOT_A_REAL_RATING"
                }
              ]
            }
            """.trimIndent(),
        )
        assertEquals(2, doc.packageCount)
        val safe = doc.entries.getValue("com.example.safe")
        assertEquals(DebloatRating.RECOMMENDED, safe.rating)
        assertEquals("Safe", safe.label)
        assertEquals(listOf("nothing"), safe.breaks)
        assertEquals(0, safe.minSdk)
        assertEquals(99, safe.maxSdk)
        assertEquals(DebloatRating.UNKNOWN, doc.entries.getValue("com.example.weird").rating)
    }

    @Test
    fun shipped_asset_is_first_party_unsafe_denylist() {
        val text = shippedAssetText()
        val doc = DebloatDbParser.parse(text)
        assertEquals(3, doc.version)
        assertEquals("kiln-first-party-denylist", doc.source)
        assertEquals(ProtectedPackages.HARD_PACKAGES.size + 1, doc.packageCount)
        // Bijection: catalog rows are exactly HARD_PACKAGES plus Kiln itself (M71/M73 license gate).
        val expectedPackages = ProtectedPackages.HARD_PACKAGES + "dev.involvex.kiln"
        assertEquals(expectedPackages, doc.entries.keys)
        assertTrue(doc.entries.containsKey("dev.involvex.kiln"))
        for (pkg in ProtectedPackages.HARD_PACKAGES) {
            val entry = doc.entries.getValue(pkg)
            assertEquals(DebloatRating.UNSAFE, entry.rating, pkg)
            assertEquals("protected", entry.category, pkg)
        }
        assertEquals(DebloatRating.UNSAFE, doc.entries.getValue("dev.involvex.kiln").rating)
        assertEquals("protected", doc.entries.getValue("dev.involvex.kiln").category)
        // No invented ratings: the first-party catalog may only ever block (UNSAFE).
        assertTrue(doc.entries.values.none { it.rating == DebloatRating.RECOMMENDED })
        assertTrue(doc.entries.values.none { it.rating == DebloatRating.ADVANCED })
        assertTrue(doc.entries.values.none { it.rating == DebloatRating.EXPERT })
        assertTrue(doc.entries.values.none { it.rating == DebloatRating.UNKNOWN })
        // Every row is fully described (provenance stays reviewable per entry).
        for ((pkg, entry) in doc.entries) {
            assertTrue(!entry.label.isNullOrBlank(), pkg)
            assertTrue(!entry.vendor.isNullOrBlank(), pkg)
            assertTrue(!entry.description.isNullOrBlank(), pkg)
            assertTrue(entry.breaks.isNotEmpty() && entry.breaks.all { it.isNotBlank() }, pkg)
            assertTrue(entry.minSdk <= entry.maxSdk, pkg)
        }
        // Duplicate "pkg" rows in raw JSON would silently collapse in the parsed map.
        val rawPkgOccurrences = "\"pkg\":".toRegex().findAll(text).count()
        assertEquals(doc.packageCount, rawPkgOccurrences)
        // M73: AOSP platform providers + core services are present and SDK-scoped where split.
        val m73Packages =
            setOf(
                "com.android.providers.contacts",
                "com.android.providers.telephony",
                "com.android.providers.calendar",
                "com.android.providers.downloads",
                "com.android.providers.media.module",
                "com.android.providers.media",
                "com.android.keychain",
                "com.android.bluetooth",
                "com.google.android.bluetooth",
                "com.android.nfc",
                "com.android.networkstack",
                "com.android.tethering",
                "com.android.cellbroadcastservice",
                "com.android.cellbroadcastreceiver",
            )
        assertTrue(doc.entries.keys.containsAll(m73Packages))
        // 15 M71 hard packages + 14 M73 platform packages; removing a row must fail here.
        assertEquals(29, ProtectedPackages.HARD_PACKAGES.size)
        assertEquals(30, doc.packageCount)
        assertEquals(30, doc.entries.getValue("com.android.providers.media.module").minSdk)
        assertEquals(29, doc.entries.getValue("com.android.providers.media").maxSdk)
        assertEquals(31, doc.entries.getValue("com.android.cellbroadcastservice").minSdk)
        assertEquals(30, doc.entries.getValue("com.android.cellbroadcastreceiver").maxSdk)
    }
}
