package dev.involvex.kiln.feature.installer

import dev.involvex.kiln.core.common.ApkAbiPreference
import dev.involvex.kiln.core.common.Result
import java.io.File
import java.io.IOException
import java.util.zip.ZipFile

object ArtifactZipExtractor {
    /**
     * Extracts the best zip entry whose basename matches [apkRegex] into [targetApk],
     * preferring [preferredAbis] then universal. Entry paths are sanitized (no `..` / absolute).
     */
    fun extractMatchingApk(zipFile: File, targetApk: File, apkRegex: Regex, preferredAbis: List<String> = emptyList()): Result<File> {
        if (!zipFile.isFile) return Result.failure("zip_missing")
        return try {
            ZipFile(zipFile).use { zip ->
                val candidates = zip.entries().asSequence()
                    .filter { !it.isDirectory }
                    .mapNotNull { entry ->
                        val baseName = entry.name.substringAfterLast('/').substringAfterLast('\\')
                        if (!apkRegex.containsMatchIn(baseName)) {
                            null
                        } else {
                            entry to baseName
                        }
                    }
                    .toList()
                val chosen = ApkAbiPreference.prefer(candidates, preferredAbis) { it.second }
                    ?: return Result.failure("apk_not_in_artifact")
                val entry = chosen.first
                val safeName = entry.name.replace('\\', '/')
                if (safeName.contains("..") || safeName.startsWith("/")) {
                    return Result.failure("unsafe_zip_entry")
                }
                targetApk.parentFile?.mkdirs()
                zip.getInputStream(entry).use { input ->
                    targetApk.outputStream().use { output -> input.copyTo(output) }
                }
                Result.success(targetApk)
            }
        } catch (error: IOException) {
            Result.failure(error.message ?: "zip_extract_failed", error)
        }
    }

    fun looksLikeArtifactZip(downloadUrl: String, requiresGitHubAuth: Boolean): Boolean {
        if (requiresGitHubAuth) return true
        val lower = downloadUrl.lowercase()
        return lower.contains("/actions/") && lower.endsWith("/zip")
    }
}
