package dev.involvex.kiln.core.common

/**
 * Picks among multi-ABI APK / artifact names (device ABI → universal → first).
 * Understands RustDesk-style tokens (`aarch64`, `armv7`) as well as AOSP ABI ids.
 */
object ApkAbiPreference {
    val KNOWN_ABIS = listOf("arm64-v8a", "armeabi-v7a", "x86_64", "x86")

    /** Longer / more specific tokens first so `x86_64` wins over `x86`. */
    private val CANONICAL_BY_TOKEN: List<Pair<String, String>> = listOf(
        "arm64-v8a" to "arm64-v8a",
        "aarch64" to "arm64-v8a",
        "arm64" to "arm64-v8a",
        "armeabi-v7a" to "armeabi-v7a",
        "armv7" to "armeabi-v7a",
        "armeabi" to "armeabi-v7a",
        "x86_64" to "x86_64",
        "x86-64" to "x86_64",
        "amd64" to "x86_64",
        "x86" to "x86",
        "i686" to "x86",
    )

    private val ALIASES_BY_ABI: Map<String, List<String>> = mapOf(
        "arm64-v8a" to listOf("arm64-v8a", "aarch64", "arm64"),
        "armeabi-v7a" to listOf("armeabi-v7a", "armv7", "armeabi"),
        "x86_64" to listOf("x86_64", "x86-64", "amd64"),
        "x86" to listOf("x86", "i686"),
    )

    /** Canonical AOSP ABI if [name] contains a known arch token; null when universal / unknown. */
    fun abiFromAssetName(name: String): String? {
        val lower = name.lowercase()
        return CANONICAL_BY_TOKEN.firstOrNull { (token, _) ->
            lower.contains(token.lowercase())
        }?.second
    }

    fun looksUniversal(name: String): Boolean {
        if (name.contains("universal", ignoreCase = true)) return true
        return abiFromAssetName(name) == null
    }

    fun nameMatchesAbi(name: String, deviceAbi: String): Boolean {
        val aliases = ALIASES_BY_ABI[deviceAbi] ?: listOf(deviceAbi)
        val lower = name.lowercase()
        return aliases.any { alias ->
            // Prefer exact-token contains; for "x86" require not matching x86_64 first.
            if (alias.equals("x86", ignoreCase = true)) {
                lower.contains("x86") && !lower.contains("x86_64") && !lower.contains("x86-64")
            } else {
                lower.contains(alias.lowercase())
            }
        }
    }

    /**
     * Preference: device ABI (in [preferredAbis] order) → universal → first candidate.
     * Never prefers a known foreign arch when a device-ABI or universal candidate exists.
     */
    fun <T> prefer(candidates: List<T>, preferredAbis: List<String>, nameOf: (T) -> String): T? {
        if (candidates.isEmpty()) return null
        for (abi in preferredAbis) {
            if (abi.isBlank()) continue
            candidates.firstOrNull { nameMatchesAbi(nameOf(it), abi) }?.let { return it }
        }
        candidates.firstOrNull { looksUniversal(nameOf(it)) }?.let { return it }
        return candidates.first()
    }

    fun preferName(names: List<String>, preferredAbis: List<String>): String? = prefer(names, preferredAbis) { it }
}
