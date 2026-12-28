package dev.involvex.kiln.core.model

/**
 * Runtime permission name checks shared by backup snapshot/restore and the shell allowlist.
 * Rejects free text so privileged `pm grant` / `pm revoke` never see concatenated input.
 */
object RuntimePermissionNames {
    private val PERMISSION_NAME = Regex("^[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+$")

    fun isSafe(value: String): Boolean = value.length in MIN_LENGTH..MAX_LENGTH && PERMISSION_NAME.matches(value)

    /** Trim, drop unsafe tokens, de-dupe, stable sort. */
    fun sanitize(names: Iterable<String>): List<String> = names
        .map { it.trim() }
        .filter(::isSafe)
        .distinct()
        .sorted()

    private const val MIN_LENGTH = 8
    private const val MAX_LENGTH = 255
}
