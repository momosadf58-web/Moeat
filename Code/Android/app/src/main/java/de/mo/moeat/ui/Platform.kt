package de.mo.moeat.ui

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import de.mo.moeat.MainActivity
import de.mo.moeat.R
import de.mo.moeat.core.MoeatState
import de.mo.moeat.core.SeedCatalog
import de.mo.moeat.core.checkState
import de.mo.moeat.data.SeedLoader
import de.mo.moeat.data.Store
import java.io.ByteArrayOutputStream
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.temporal.TemporalAdjusters
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

internal class PhotoReadException : Exception()

/** Reads an image as JPEG with the long edge at most 1600 px, upright according to its EXIF data. */
internal fun photoJpeg(context: Context, uri: Uri): ByteArray {
    val resolver = context.contentResolver
    fun <T> read(block: (java.io.InputStream) -> T): T =
        (resolver.openInputStream(uri) ?: throw PhotoReadException()).use(block)
    try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        read { BitmapFactory.decodeStream(it, null, bounds) }
        val edge = maxOf(bounds.outWidth, bounds.outHeight)
        if (edge <= 0) throw PhotoReadException()
        val options = BitmapFactory.Options().apply {
            inSampleSize = 1
            while (edge / inSampleSize >= 3_200) inSampleSize *= 2
        }
        val decoded = read { BitmapFactory.decodeStream(it, null, options) } ?: throw PhotoReadException()
        val rotation = runCatching {
            read { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) }
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL).let {
            when (it) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
        }
        val scale = (1_600.0 / maxOf(decoded.width, decoded.height)).coerceAtMost(1.0).toFloat()
        val bitmap = if (scale == 1f && rotation == 0f) decoded else Bitmap.createBitmap(
            decoded, 0, 0, decoded.width, decoded.height,
            Matrix().apply { postScale(scale, scale); postRotate(rotation) }, true,
        )
        try {
            return ByteArrayOutputStream().use {
                if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 85, it)) throw PhotoReadException()
                it.toByteArray()
            }
        } finally {
            if (bitmap !== decoded) bitmap.recycle()
            decoded.recycle()
        }
    } catch (e: PhotoReadException) {
        throw e
    } catch (_: Exception) {
        throw PhotoReadException()
    } catch (_: OutOfMemoryError) {
        throw PhotoReadException()
    }
}

private val backupJson = Json { ignoreUnknownKeys = true; coerceInputValues = true; prettyPrint = true }

internal fun writeBackup(context: Context, uri: Uri, state: MoeatState) {
    val output = context.contentResolver.openOutputStream(uri, "wt") ?: error("No output")
    output.use { it.write(backupJson.encodeToString(state).toByteArray(Charsets.UTF_8)) }
}

/**
 * Reads a backup, drops pork and broken entries as on every load and keeps only markets that exist.
 * [report] receives how many own recipes and ingredients were taken over and how many were dropped.
 */
internal fun readBackup(
    context: Context, uri: Uri, catalog: SeedCatalog, current: MoeatState,
    report: (kept: Int, dropped: Int) -> Unit = { _, _ -> },
): MoeatState {
    val bytes = (context.contentResolver.openInputStream(uri) ?: error("No input")).use { input ->
        val buffer = ByteArrayOutputStream()
        val chunk = ByteArray(16 * 1024)
        while (true) {
            val read = input.read(chunk)
            if (read < 0) break
            buffer.write(chunk, 0, read)
            require(buffer.size() <= 32 * 1024 * 1024)
        }
        buffer.toByteArray()
    }
    val known = catalog.ingredients.mapTo(hashSetOf()) { it.id }.takeIf { it.isNotEmpty() }
    val (state, kept, dropped) = checkState(backupJson.decodeFromString<MoeatState>(bytes.toString(Charsets.UTF_8)), known)
    report(kept, dropped)
    val markets = catalog.stores.map { it.id }.toSet()
    val stores = if (markets.isEmpty()) state.settings.stores else state.settings.stores.filter { it in markets }
    return state.copy(
        settings = state.settings.copy(stores = stores.ifEmpty { current.settings.stores }, onboardingDone = true),
        recipePhotos = current.recipePhotos.filterKeys { id -> state.userRecipes.any { it.id == id } || catalog.recipes.any { it.id == id } } +
            state.recipePhotos.filterValues { java.io.File(context.filesDir, it).isFile },
    )
}

/** Local, inexact reminders. Keys live in [MoeatState.reminders]. */
internal object Reminders {
    /** Intent extra: which reminder opened the app, so it lands on the matching screen. */
    const val OPEN = "de.mo.moeat.reminder"
    const val MORNING = "morning"
    const val SHOPPING = "shopping"
    const val PLAN = "plan"
    val keys = listOf(MORNING, SHOPPING, PLAN)
    private const val CHANNEL = "reminders"

    fun schedule(context: Context, state: MoeatState) {
        val alarms = context.getSystemService(AlarmManager::class.java) ?: return
        keys.forEachIndexed { index, key ->
            val intent = PendingIntent.getBroadcast(context, index,
                Intent(context, ReminderReceiver::class.java).setAction(key),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            alarms.cancel(intent)
            if (key in state.reminders) {
                alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next(key).toInstant().toEpochMilli(), intent)
            }
        }
    }

    /** Morning daily at 7:30, shopping on Mondays at 17:00, planning on Sundays at 18:00. */
    internal fun next(key: String, now: ZonedDateTime = ZonedDateTime.now()): ZonedDateTime {
        val (day, time) = when (key) {
            MORNING -> null to LocalTime.of(7, 30)
            SHOPPING -> DayOfWeek.MONDAY to LocalTime.of(17, 0)
            else -> DayOfWeek.SUNDAY to LocalTime.of(18, 0)
        }
        var candidate = now.with(time).withSecond(0).withNano(0)
        if (day != null) candidate = candidate.with(TemporalAdjusters.nextOrSame(day))
        if (!candidate.isAfter(now)) candidate = if (day == null) candidate.plusDays(1) else candidate.plusWeeks(1)
        return candidate
    }

    fun notify(context: Context, key: String, state: MoeatState) {
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val local = context.localized("de")
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(NotificationChannel(CHANNEL, local.getString(R.string.reminders),
            NotificationManager.IMPORTANCE_DEFAULT))
        val start = monday().toString()
        val text = when (key) {
            MORNING -> {
                val today = LocalDate.now().dayOfWeek.value - 1
                val slots = state.weeks[start]?.slots.orEmpty().filter { it.day == today }
                if (slots.isEmpty()) return
                val catalog = runCatching { SeedLoader.load { context.assets.open(it) } }.getOrNull()
                val recipes = (catalog?.recipes.orEmpty() + state.userRecipes).associateBy { it.id }
                val titles = slots.sortedBy { mealLabels.keys.indexOf(it.mealType) }
                    .mapNotNull { recipes[it.recipeId]?.title?.inLanguage("de") }.distinct()
                if (titles.isEmpty()) return
                local.getString(R.string.reminder_today, titles.joinToString(", "))
            }
            SHOPPING -> {
                if (state.weeks[start]?.slots.isNullOrEmpty()) return
                local.getString(R.string.reminder_shopping)
            }
            else -> local.getString(R.string.reminder_plan)
        }
        val open = PendingIntent.getActivity(context, keys.indexOf(key), Intent(context, MainActivity::class.java)
            .putExtra(OPEN, key).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notification = android.app.Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_mono)
            .setContentTitle(local.getString(R.string.app_name))
            .setContentText(text)
            .setStyle(android.app.Notification.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        manager.notify(keys.indexOf(key) + 1, notification)
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        val app = context.applicationContext
        Thread {
            try {
                val state = Store(app.filesDir).load()
                if (intent.action in Reminders.keys && intent.action in state.reminders) {
                    runCatching { Reminders.notify(app, checkNotNull(intent.action), state) }
                }
                Reminders.schedule(app, state)
            } catch (_: Exception) {
            } finally {
                pending.finish()
            }
        }.start()
    }
}

