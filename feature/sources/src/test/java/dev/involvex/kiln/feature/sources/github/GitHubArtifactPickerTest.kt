package dev.involvex.kiln.feature.sources.github

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class GitHubArtifactPickerTest {
    @Test
    fun `picks successful run with matching artifact name`() {
        val runs = listOf(
            GitHubWorkflowRunDto(id = 1, runNumber = 10, conclusion = "failure"),
            GitHubWorkflowRunDto(id = 2, runNumber = 11, conclusion = "success"),
        )
        val artifacts = mapOf(
            2L to listOf(
                GitHubArtifactDto(
                    id = 99,
                    name = "debug-symbols",
                    sizeInBytes = 1,
                    archiveDownloadUrl = "https://api.github.com/a/99/zip",
                ),
                GitHubArtifactDto(
                    id = 100,
                    name = "app-nightly",
                    sizeInBytes = 50,
                    archiveDownloadUrl = "https://api.github.com/a/100/zip",
                ),
            ),
        )
        val pick = GitHubArtifactPicker.pick(runs, artifacts)
        assertEquals(100L, pick?.artifactId)
        assertEquals("nightly-11", pick?.versionLabel)
        assertEquals("https://api.github.com/a/100/zip", pick?.downloadUrl)
    }

    @Test
    fun `falls back to first non-expired artifact when regex misses`() {
        val runs = listOf(GitHubWorkflowRunDto(id = 3, runNumber = 5, conclusion = "success"))
        val artifacts = mapOf(
            3L to listOf(
                GitHubArtifactDto(
                    id = 7,
                    name = "something-else",
                    sizeInBytes = 9,
                    archiveDownloadUrl = "https://api.github.com/a/7/zip",
                ),
            ),
        )
        val pick = GitHubArtifactPicker.pick(runs, artifacts, Regex("(?i).*apk.*"))
        assertEquals(7L, pick?.artifactId)
    }

    @Test
    fun `skips expired artifacts`() {
        val runs = listOf(GitHubWorkflowRunDto(id = 4, runNumber = 1, conclusion = "success"))
        val artifacts = mapOf(
            4L to listOf(
                GitHubArtifactDto(
                    id = 1,
                    name = "apk",
                    sizeInBytes = 1,
                    archiveDownloadUrl = "https://api.github.com/a/1/zip",
                    expired = true,
                ),
            ),
        )
        assertNull(GitHubArtifactPicker.pick(runs, artifacts))
    }

    @Test
    fun `prefers aarch64 artifact for arm64 device over list order`() {
        val runs = listOf(GitHubWorkflowRunDto(id = 5, runNumber = 16459, conclusion = "success"))
        val artifacts = mapOf(
            5L to listOf(
                GitHubArtifactDto(
                    id = 1,
                    name = "rustdesk-1.5.4-x86_64.apk",
                    sizeInBytes = 10,
                    archiveDownloadUrl = "https://api.github.com/a/1/zip",
                ),
                GitHubArtifactDto(
                    id = 2,
                    name = "rustdesk-1.5.4-universal.apk",
                    sizeInBytes = 70,
                    archiveDownloadUrl = "https://api.github.com/a/2/zip",
                ),
                GitHubArtifactDto(
                    id = 3,
                    name = "rustdesk-1.5.4-aarch64.apk",
                    sizeInBytes = 28,
                    archiveDownloadUrl = "https://api.github.com/a/3/zip",
                ),
            ),
        )
        val pick = GitHubArtifactPicker.pick(
            runs = runs,
            artifactsByRunId = artifacts,
            preferredAbis = listOf("arm64-v8a", "armeabi-v7a"),
        )
        assertEquals(3L, pick?.artifactId)
        assertEquals("rustdesk-1.5.4-aarch64.apk", pick?.artifactName)
        assertEquals("nightly-16459", pick?.versionLabel)
    }

    @Test
    fun `prefers universal artifact when no device abi match`() {
        val runs = listOf(GitHubWorkflowRunDto(id = 6, runNumber = 2, conclusion = "success"))
        val artifacts = mapOf(
            6L to listOf(
                GitHubArtifactDto(
                    id = 1,
                    name = "rustdesk-1.5.4-x86_64.apk",
                    sizeInBytes = 10,
                    archiveDownloadUrl = "https://api.github.com/a/1/zip",
                ),
                GitHubArtifactDto(
                    id = 2,
                    name = "rustdesk-1.5.4-universal.apk",
                    sizeInBytes = 70,
                    archiveDownloadUrl = "https://api.github.com/a/2/zip",
                ),
            ),
        )
        val pick = GitHubArtifactPicker.pick(
            runs = runs,
            artifactsByRunId = artifacts,
            preferredAbis = listOf("arm64-v8a"),
        )
        assertEquals("rustdesk-1.5.4-universal.apk", pick?.artifactName)
    }
}
