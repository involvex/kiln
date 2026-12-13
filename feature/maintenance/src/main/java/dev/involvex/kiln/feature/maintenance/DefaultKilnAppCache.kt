package dev.involvex.kiln.feature.maintenance

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.involvex.kiln.core.common.CacheDirJanitor
import dev.involvex.kiln.core.common.IoDispatcher
import dev.involvex.kiln.core.model.KilnAppCache
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

@Singleton
class DefaultKilnAppCache @Inject constructor(
    @ApplicationContext private val context: Context,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) : KilnAppCache {
    override suspend fun measure(): Long = withContext(ioDispatcher) {
        CacheDirJanitor.measure(context.cacheDir) +
            (context.externalCacheDir?.let { CacheDirJanitor.measure(it) } ?: 0L)
    }

    override suspend fun clear(): Long = withContext(ioDispatcher) {
        var freed = CacheDirJanitor.deleteContents(context.cacheDir)
        context.externalCacheDir?.let { freed += CacheDirJanitor.deleteContents(it) }
        freed
    }
}
