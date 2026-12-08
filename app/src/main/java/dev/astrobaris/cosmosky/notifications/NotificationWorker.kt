package dev.astrobaris.cosmosky.notifications

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import coil.request.ImageRequest
import coil.request.SuccessResult
import coil.transform.CircleCropTransformation
import dev.astrobaris.cosmosky.AppContainer
import dev.astrobaris.cosmosky.MainActivity
import dev.astrobaris.cosmosky.R
import dev.astrobaris.cosmosky.data.AtProtoApiException
import dev.astrobaris.cosmosky.data.sanitizeHttpsUrl
import dev.astrobaris.cosmosky.oauth.OAuthSessionExpiredException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import java.util.concurrent.TimeUnit

class NotificationWorker(
    ctx: Context,
    params: WorkerParameters,
) : CoroutineWorker(ctx, params) {

    override suspend fun doWork(): Result {
        return try {
            val container = AppContainer.get(applicationContext)
            val poller = NotificationPoller(container.api, container.sessionStore)
            poller.pollFormatted(
                canPostNotifications = { canPostNotifications(applicationContext) },
                deliver = { items -> postNotifications(container, items) },
            )
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (_: OAuthSessionExpiredException) {
            Result.failure()
        } catch (e: AtProtoApiException) {
            if (e.statusCode in 400..499 && e.statusCode != 429) {
                Result.failure()
            } else if (runAttemptCount < MAX_RETRY_ATTEMPTS) {
                Result.retry()
            } else {
                Result.failure()
            }
        } catch (_: Exception) {
            if (runAttemptCount < MAX_RETRY_ATTEMPTS) Result.retry() else Result.failure()
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun postNotifications(
        container: AppContainer,
        items: List<FormattedNotification>,
    ) {
        if (items.isEmpty() || !canPostNotifications(applicationContext)) return
        ensureChannel(applicationContext)

        val manager = NotificationManagerCompat.from(applicationContext)
        val publicNotification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("CosmoSky")
            .setContentText("New activity")
            .setAutoCancel(true)
            .build()

        // Cap individual burst notifications so Android does not rate-limit/drop them.
        val toShow = items.takeLast(MAX_INDIVIDUAL_NOTIFICATIONS)
        val avatarCache = HashMap<String, Bitmap?>()

        toShow.forEachIndexed { idx, item ->
            val avatarBitmap = item.avatarUrl?.let { url ->
                avatarCache.getOrPut(url) { loadAvatarBitmap(container, url) }
            }

            val builder = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(item.title)
                .setContentIntent(buildDeepLinkIntent(applicationContext, item))
                .setAutoCancel(true)
                .setGroup(GROUP_KEY)
                .setSortKey(String.format(Locale.ROOT, "%04d_%s", idx, item.indexedAt))
                .setCategory(NotificationCompat.CATEGORY_SOCIAL)
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setPublicVersion(publicNotification)

            if (!item.contentText.isNullOrBlank()) {
                builder.setContentText(item.contentText)
            }
            if (item.useBigText && !item.bigText.isNullOrBlank()) {
                builder.setStyle(
                    NotificationCompat.BigTextStyle()
                        .setBigContentTitle(item.title)
                        .bigText(item.bigText),
                )
            }
            if (avatarBitmap != null) {
                builder.setLargeIcon(avatarBitmap)
            }

            manager.notify(item.notificationKey, NOTIF_ID_ITEM, builder.build())
        }

        if (items.size > 1) {
            val summaryData = NotificationFormatter.formatGroupSummary(items, totalCount = items.size)
            val inboxStyle = NotificationCompat.InboxStyle()
                .setBigContentTitle(summaryData.summaryText)
                .setSummaryText(summaryData.summaryText)
            summaryData.inboxLines.forEach { line ->
                inboxStyle.addLine(line)
            }

            val summary = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(summaryData.title)
                .setContentText(summaryData.summaryText)
                .setNumber(items.size)
                .setStyle(inboxStyle)
                .setContentIntent(buildOpenNotificationsIntent(applicationContext))
                .setAutoCancel(true)
                .setGroup(GROUP_KEY)
                .setGroupSummary(true)
                .setOnlyAlertOnce(true)
                .setCategory(NotificationCompat.CATEGORY_SOCIAL)
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setPublicVersion(publicNotification)
                .build()
            manager.notify(NOTIF_ID_SUMMARY, summary)
        }
    }

    private suspend fun loadAvatarBitmap(container: AppContainer, rawUrl: String): Bitmap? {
        val safeUrl = sanitizeHttpsUrl(rawUrl) ?: return null
        return withTimeoutOrNull(AVATAR_FETCH_TIMEOUT_MS) {
            runCatching {
                val request = ImageRequest.Builder(applicationContext)
                    .data(safeUrl)
                    .size(AVATAR_ICON_PX, AVATAR_ICON_PX)
                    .transformations(CircleCropTransformation())
                    .allowHardware(false)
                    .build()
                val result = container.imageLoader.execute(request)
                if (result is SuccessResult) {
                    (result.drawable as? BitmapDrawable)?.bitmap
                } else {
                    null
                }
            }.getOrNull()
        }
    }

    companion object {
        const val WORK_NAME = "cosmosky-notifications"
        const val IMMEDIATE_WORK_NAME = "cosmosky-notifications-immediate"
        const val CHANNEL_ID = "social"
        private const val GROUP_KEY = "dev.astrobaris.cosmosky.NOTIFICATIONS"
        private const val NOTIF_ID_ITEM = 1
        private const val NOTIF_ID_SUMMARY = 2
        private const val MAX_INDIVIDUAL_NOTIFICATIONS = 10
        private const val MAX_RETRY_ATTEMPTS = 3
        private const val AVATAR_ICON_PX = 128
        private const val AVATAR_FETCH_TIMEOUT_MS = 4_000L

        fun canPostNotifications(context: Context): Boolean {
            if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return false
            return Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        }

        fun ensureChannel(context: Context) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = NotificationChannel(
                CHANNEL_ID,
                "CosmoSky activity",
                NotificationManager.IMPORTANCE_DEFAULT,
            )
            nm.createNotificationChannel(channel)
        }

        private fun buildDeepLinkIntent(context: Context, item: FormattedNotification): PendingIntent {
            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(MainActivity.EXTRA_OPEN_TAB, MainActivity.TAB_NOTIFICATIONS)
                when (val link = item.deepLink) {
                    is NotificationDeepLink.OpenThread -> {
                        putExtra(MainActivity.EXTRA_DEEP_LINK_POST_URI, link.postUri)
                    }
                    is NotificationDeepLink.OpenProfile -> {
                        putExtra(MainActivity.EXTRA_DEEP_LINK_ACTOR_DID, link.actorDid)
                    }
                    NotificationDeepLink.OpenNotifications -> Unit
                }
            }
            val requestCode = (item.notificationKey.hashCode() and 0x7FFF_FFFF).let { if (it == 0) 1 else it }
            return PendingIntent.getActivity(
                context,
                requestCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        private fun buildOpenNotificationsIntent(context: Context): PendingIntent {
            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(MainActivity.EXTRA_OPEN_TAB, MainActivity.TAB_NOTIFICATIONS)
            }
            return PendingIntent.getActivity(
                context,
                0,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<NotificationWorker>(15, TimeUnit.MINUTES)
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build(),
                )
                .build()
            WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.UPDATE,
                request,
            )
        }

        fun triggerImmediatePoll(context: Context) {
            val request = OneTimeWorkRequestBuilder<NotificationWorker>()
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build(),
                )
                .build()
            WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
                IMMEDIATE_WORK_NAME,
                ExistingWorkPolicy.REPLACE,
                request,
            )
        }

        fun cancel(context: Context) {
            val appCtx = context.applicationContext
            WorkManager.getInstance(appCtx).cancelUniqueWork(WORK_NAME)
            WorkManager.getInstance(appCtx).cancelUniqueWork(IMMEDIATE_WORK_NAME)
            NotificationManagerCompat.from(appCtx).cancelAll()
        }
    }
}
