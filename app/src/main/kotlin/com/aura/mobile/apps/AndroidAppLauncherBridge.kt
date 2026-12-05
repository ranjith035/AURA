package com.aura.mobile.apps

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.MediaStore
import android.provider.Settings
import com.aura.mobile.core.domain.tool.AppLauncherBridge
import com.aura.mobile.core.domain.tool.InstalledAppInfo

class AndroidAppLauncherBridge(
    private val context: Context
) : AppLauncherBridge {

    override fun listLaunchableApps(): List<InstalledAppInfo> {
        val pm = context.packageManager
        val mainIntent = Intent(Intent.ACTION_MAIN, null).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }
        val resolveInfos = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(mainIntent, PackageManager.ResolveInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(mainIntent, 0)
        }

        return resolveInfos
            .map { info ->
                InstalledAppInfo(
                    appName = info.loadLabel(pm).toString(),
                    packageName = info.activityInfo.packageName
                )
            }
            .distinctBy { it.packageName }
            .sortedBy { it.appName.lowercase() }
    }

    override fun launchApp(appNameOrPackage: String): InstalledAppInfo? {
        val query = appNameOrPackage.trim()
        if (query.isEmpty()) return null

        val apps = listLaunchableApps()
        val match = apps.firstOrNull {
            it.packageName.equals(query, ignoreCase = true) ||
                it.appName.equals(query, ignoreCase = true)
        } ?: apps.firstOrNull {
            it.appName.contains(query, ignoreCase = true) ||
                it.packageName.contains(query, ignoreCase = true)
        }

        if (match != null) {
            val launchIntent = context.packageManager.getLaunchIntentForPackage(match.packageName)?.apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (launchIntent != null) {
                context.startActivity(launchIntent)
                return match
            }
        }

        // System intent fallbacks for common built-in apps
        val fallbackAction = when (query.lowercase()) {
            "settings", "android settings" -> Settings.ACTION_SETTINGS
            "camera" -> MediaStore.ACTION_IMAGE_CAPTURE
            "alarm", "alarms", "clock" -> AlarmClock.ACTION_SHOW_ALARMS
            "phone", "dialer" -> Intent.ACTION_DIAL
            else -> null
        }
        if (fallbackAction != null) {
            val started = runCatching {
                context.startActivity(Intent(fallbackAction).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                true
            }.getOrDefault(false)
            if (started) {
                return InstalledAppInfo(appName = query, packageName = fallbackAction)
            }
        }

        return null
    }

    override fun openUrl(url: String): Boolean = runCatching {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        true
    }.getOrDefault(false)

    override fun searchMaps(query: String): Boolean = runCatching {
        val geoUri = Uri.parse("geo:0,0?q=${Uri.encode(query)}")
        val intent = Intent(Intent.ACTION_VIEW, geoUri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        true
    }.getOrDefault(false)

    override fun createCalendarEvent(title: String, startEpochMs: Long, notes: String): Boolean = runCatching {
        val intent = Intent(Intent.ACTION_INSERT).apply {
            data = CalendarContract.Events.CONTENT_URI
            putExtra(CalendarContract.Events.TITLE, title)
            putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, startEpochMs)
            putExtra(CalendarContract.EXTRA_EVENT_END_TIME, startEpochMs + 3_600_000L)
            if (notes.isNotBlank()) putExtra(CalendarContract.Events.DESCRIPTION, notes)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        true
    }.getOrDefault(false)

    override fun shareText(text: String, title: String): Boolean = runCatching {
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
            putExtra(Intent.EXTRA_SUBJECT, title)
        }
        val chooser = Intent.createChooser(sendIntent, title).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
        true
    }.getOrDefault(false)
}
