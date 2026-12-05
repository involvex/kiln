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
        val doc = DebloatDbParser.parse(shippedAssetText())
        assertEquals(2, doc.version)
        assertEquals("kiln-first-party-denylist", doc.source)
        assertEquals(ProtectedPackages.HARD_PACKAGES.size + 1, doc.packageCount)
        assertTrue(doc.entries.containsKey("dev.involvex.kiln"))
        for (pkg in ProtectedPackages.HARD_PACKAGES) {
            val entry = doc.entries.getValue(pkg)
            assertEquals(DebloatRating.UNSAFE, entry.rating, pkg)
            assertEquals("protected", entry.category, pkg)
        }
        assertEquals(DebloatRating.UNSAFE, doc.entries.getValue("dev.involvex.kiln").rating)
        assertTrue(doc.entries.values.none { it.rating == DebloatRating.RECOMMENDED })
        assertTrue(doc.entries.values.none { it.rating == DebloatRating.ADVANCED })
        assertTrue(doc.entries.values.none { it.rating == DebloatRating.EXPERT })
    }
}
