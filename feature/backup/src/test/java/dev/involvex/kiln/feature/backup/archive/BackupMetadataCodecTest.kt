package dev.involvex.kiln.feature.backup.archive

import dev.involvex.kiln.core.model.BackupArchiveMetadata
import dev.involvex.kiln.core.model.BackupContentTier
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class BackupMetadataCodecTest {
    @Test
    fun encode_decode_round_trip() {
        val original = BackupArchiveMetadata(
            packageName = "dev.involvex.demo",
            label = "Demo",
            versionName = "0.1.0",
            versionCode = 1,
            signerSha256 = listOf("AB:CD"),
            tier = BackupContentTier.NONE,
            createdAtEpochMs = 99L,
            includesAppData = false,
            includesAndroidData = false,
            apkEntries = listOf("base.apk"),
            hasSplits = false,
            targetUserId = 10,
        )
        val decoded = BackupMetadataCodec.decode(BackupMetadataCodec.encode(original))
        assertEquals(original, decoded)
    }

    @Test
    fun decode_without_targetUserId_defaults_null() {
        val legacy = """
            {
              "formatVersion": 1,
              "packageName": "dev.involvex.demo",
              "label": "Demo",
              "versionCode": 1,
              "tier": "NONE",
              "createdAtEpochMs": 1,
              "includesAppData": false,
              "includesAndroidData": false,
              "apkEntries": ["base.apk"],
              "hasSplits": false
            }
        """.trimIndent().toByteArray(Charsets.UTF_8)
        val decoded = BackupMetadataCodec.decode(legacy)
        assertEquals(null, decoded.targetUserId)
        assertEquals(null, decoded.appDeDataEntry)
        assertEquals(false, decoded.includesRuntimePermissions)
        assertEquals(emptyList<String>(), decoded.grantedRuntimePermissions)
        assertEquals("dev.involvex.demo", decoded.packageName)
    }

    @Test
    fun encode_decode_preserves_runtime_permissions() {
        val original = BackupArchiveMetadata(
            packageName = "dev.involvex.demo",
            label = "Demo",
            versionName = "0.3.0",
            versionCode = 3,
            signerSha256 = listOf("AB:CD"),
            tier = BackupContentTier.ROOT,
            createdAtEpochMs = 7L,
            includesAppData = true,
            includesAndroidData = false,
            apkEntries = listOf("base.apk"),
            hasSplits = false,
            includesRuntimePermissions = true,
            grantedRuntimePermissions = listOf(
                "android.permission.CAMERA",
                "android.permission.RECORD_AUDIO",
            ),
        )
        val decoded = BackupMetadataCodec.decode(BackupMetadataCodec.encode(original))
        assertEquals(original, decoded)
        assertEquals(true, decoded.includesRuntimePermissions)
        assertEquals(
            listOf("android.permission.CAMERA", "android.permission.RECORD_AUDIO"),
            decoded.grantedRuntimePermissions,
        )
    }

    @Test
    fun encode_decode_preserves_app_de_data_entry() {
        val original = BackupArchiveMetadata(
            packageName = "dev.involvex.demo",
            label = "Demo",
            versionName = "0.2.0",
            versionCode = 2,
            signerSha256 = listOf("AB:CD"),
            tier = BackupContentTier.ROOT,
            createdAtEpochMs = 42L,
            includesAppData = true,
            includesAndroidData = false,
            apkEntries = listOf("base.apk"),
            hasSplits = false,
            appDataEntry = BackupMetadataCodec.APP_DATA_ENTRY,
            appDeDataEntry = BackupMetadataCodec.APP_DE_DATA_ENTRY,
        )
        val decoded = BackupMetadataCodec.decode(BackupMetadataCodec.encode(original))
        assertEquals(original, decoded)
        assertEquals(BackupMetadataCodec.APP_DE_DATA_ENTRY, decoded.appDeDataEntry)
    }
}
