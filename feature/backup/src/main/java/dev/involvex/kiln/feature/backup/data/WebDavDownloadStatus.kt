package dev.involvex.kiln.feature.backup.data

import dev.involvex.kiln.core.common.Result
import java.io.File

/**
 * Maps [dev.involvex.kiln.core.network.KilnHttpClient.downloadToFile] failures onto WebDAV
 * restore error keys. Successful downloads keep the target file.
 */
internal object WebDavDownloadStatus {
    fun interpret(download: Result<File>, target: File): Result<File> = when (download) {
        is Result.Success -> Result.success(download.value)

        is Result.Failure -> {
            target.delete()
            remapFailure(download)
        }
    }

    fun remapFailure(failure: Result.Failure): Result.Failure {
        val code = httpStatus(failure.message) ?: return failure
        return when (code) {
            HTTP_UNAUTHORIZED, HTTP_FORBIDDEN -> Result.Failure("webdav_unauthorized", failure.cause)
            HTTP_NOT_FOUND -> Result.Failure("webdav_not_found", failure.cause)
            HTTP_METHOD_NOT_ALLOWED -> Result.Failure("webdav_method_not_allowed", failure.cause)
            else -> Result.Failure("webdav_http_$code", failure.cause)
        }
    }

    private fun httpStatus(message: String): Int? {
        if (!message.startsWith(HTTP_PREFIX)) return null
        return message.removePrefix(HTTP_PREFIX).toIntOrNull()
    }

    private const val HTTP_PREFIX = "HTTP "
    private const val HTTP_UNAUTHORIZED = 401
    private const val HTTP_FORBIDDEN = 403
    private const val HTTP_NOT_FOUND = 404
    private const val HTTP_METHOD_NOT_ALLOWED = 405
}
