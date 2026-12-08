package dev.astrobaris.cosmosky

import android.content.Context
import androidx.annotation.VisibleForTesting
import coil.ImageLoader
import coil.disk.DiskCache
import coil.memory.MemoryCache
import dev.astrobaris.cosmosky.data.AtProtoApi
import dev.astrobaris.cosmosky.data.DataStoreSessionStore
import dev.astrobaris.cosmosky.data.LocalPreferencesAndCache
import dev.astrobaris.cosmosky.data.SessionStore
import dev.astrobaris.cosmosky.data.createAtProtoHttpClient
import dev.astrobaris.cosmosky.notifications.NotificationWorker
import dev.astrobaris.cosmosky.notifications.UnifiedPushManager
import dev.astrobaris.cosmosky.oauth.AndroidKeyStoreDpopSigner
import dev.astrobaris.cosmosky.oauth.AtProtoDiscovery
import dev.astrobaris.cosmosky.oauth.AtProtoOAuthClient
import dev.astrobaris.cosmosky.oauth.DpopProofGenerator
import dev.astrobaris.cosmosky.oauth.OAuthConfig
import io.ktor.client.HttpClient
import okhttp3.OkHttpClient
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Process-wide singleton container preventing duplicate HttpClient pools, ImageLoader caches,
 * and concurrent SessionStore/Keystore initialization races between UI and WorkManager.
 */
class AppContainer @VisibleForTesting internal constructor(
    appContext: Context,
    val oauthConfig: OAuthConfig = OAuthConfig.fromBuildConfig(),
    val httpClient: HttpClient = createAtProtoHttpClient(),
    val sessionStore: SessionStore = DataStoreSessionStore(appContext),
    val dpop: DpopProofGenerator = DpopProofGenerator(AndroidKeyStoreDpopSigner()),
) {
    val localCache: LocalPreferencesAndCache = LocalPreferencesAndCache(appContext)
    val discovery: AtProtoDiscovery = AtProtoDiscovery(httpClient)
    val oauthClient: AtProtoOAuthClient = AtProtoOAuthClient(
        config = oauthConfig,
        httpClient = httpClient,
        discovery = discovery,
        dpop = dpop,
        sessionStore = sessionStore,
    )
    val api: AtProtoApi = AtProtoApi(
        httpClient = httpClient,
        oauthClient = oauthClient,
        dpop = dpop,
        sessionStore = sessionStore,
    )

    val mediaOkHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .addInterceptor { chain ->
            val request = chain.request()
            if (!request.url.isHttps) {
                throw IOException("Blocked non-HTTPS media request.")
            }
            chain.proceed(request)
        }
        .build()

    val imageLoader: ImageLoader = ImageLoader.Builder(appContext)
        .okHttpClient(mediaOkHttpClient)
        .memoryCache {
            MemoryCache.Builder(appContext)
                .maxSizePercent(0.25)
                .build()
        }
        .diskCache {
            DiskCache.Builder()
                .directory(appContext.cacheDir.resolve("cosmosky_image_cache"))
                .maxSizeBytes(50L * 1024L * 1024L)
                .build()
        }
        .crossfade(true)
        .respectCacheHeaders(true)
        .build()

    suspend fun signOut(context: Context) {
        NotificationWorker.cancel(context.applicationContext)
        UnifiedPushManager.disable(context.applicationContext)
        localCache.clearUnifiedPushState()
        localCache.clearAccountCache()
        oauthClient.revokeAndSignOut()
    }

    companion object {
        @Volatile
        private var instance: AppContainer? = null

        fun get(context: Context): AppContainer =
            instance ?: synchronized(this) {
                instance ?: AppContainer(context.applicationContext).also { instance = it }
            }

        @VisibleForTesting
        internal fun setForTesting(testContainer: AppContainer?) {
            synchronized(this) {
                instance = testContainer
            }
        }
    }
}
