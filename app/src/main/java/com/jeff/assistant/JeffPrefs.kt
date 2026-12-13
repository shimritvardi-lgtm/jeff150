package com.jeff.assistant

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.net.Uri
import android.provider.AlarmClock
import android.provider.ContactsContract
import android.provider.Settings
import androidx.core.content.ContextCompat

data class InstalledAppInfo(
    val packageName: String,
    val label: String,
    val icon: Drawable
)

object JeffPrefs {
    private const val PREFS_NAME = "jeff_vision_prefs"
    private const val KEY_PREFIX = "allow_"
    private const val KEY_VOICE = "voice_name_v2"
    private const val KEY_SCREEN_LOCK = "screen_privacy_lock_v1"
    private const val KEY_BG_WAKE = "bg_wake_enabled_v2"
    private const val KEY_ALLOW_CALLS = "allow_phone_calls_v1"

    fun isScreenPrivacyLocked(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getBoolean(KEY_SCREEN_LOCK, true)
    }

    fun setScreenPrivacyLocked(context: Context, locked: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_SCREEN_LOCK, locked)
            .apply()
        context.sendBroadcast(
            Intent(JeffOverlayService.ACTION_CONTEXT_REFRESH).setPackage(context.packageName)
        )
    }

    fun isBackgroundWakeEnabled(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getBoolean(KEY_BG_WAKE, true)
    }

    fun setBackgroundWakeEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_BG_WAKE, enabled)
            .apply()
    }

    fun isCallsAllowed(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getBoolean(KEY_ALLOW_CALLS, false)
    }

    fun setCallsAllowed(context: Context, allowed: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_ALLOW_CALLS, allowed)
            .apply()
        context.sendBroadcast(
            Intent(JeffOverlayService.ACTION_CONTEXT_REFRESH).setPackage(context.packageName)
        )
    }

    fun getVoiceName(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getString(KEY_VOICE, "Algieba") ?: "Algieba"
    }

    fun setVoiceName(context: Context, voice: String) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_VOICE, voice)
            .apply()
    }

    fun isAppAllowed(context: Context, packageName: String?): Boolean {
        if (isScreenPrivacyLocked(context)) return false
        if (packageName.isNullOrBlank()) return false
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getBoolean(KEY_PREFIX + packageName, false)
    }

    fun setAppAllowed(context: Context, packageName: String?, allowed: Boolean) {
        if (packageName.isNullOrBlank()) return
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_PREFIX + packageName, allowed)
            .apply()
        context.sendBroadcast(
            Intent(JeffOverlayService.ACTION_CONTEXT_REFRESH).setPackage(context.packageName)
        )
    }

    fun setAllAppsAllowed(context: Context, packages: List<String>, allowed: Boolean) {
        val editor = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
        for (pkg in packages) {
            if (pkg.isNotBlank()) {
                editor.putBoolean(KEY_PREFIX + pkg, allowed)
            }
        }
        editor.apply()
        context.sendBroadcast(
            Intent(JeffOverlayService.ACTION_CONTEXT_REFRESH).setPackage(context.packageName)
        )
    }

    fun getAppLabel(context: Context, packageName: String?): String {
        if (packageName.isNullOrBlank()) return "מסך הבית"
        return try {
            val pm = context.packageManager
            val info = pm.getApplicationInfo(packageName, 0)
            pm.getApplicationLabel(info).toString()
        } catch (_: Exception) {
            packageName
        }
    }

    fun getInstalledApps(context: Context): List<InstalledAppInfo> {
        val pm = context.packageManager
        val mainIntent = Intent(Intent.ACTION_MAIN, null).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }
        @Suppress("DEPRECATION")
        val resolved = pm.queryIntentActivities(mainIntent, 0)
        val seen = HashSet<String>()
        val result = ArrayList<InstalledAppInfo>()

        for (ri in resolved) {
            val pkg = ri.activityInfo?.packageName ?: continue
            if (pkg == context.packageName || !seen.add(pkg)) continue
            val label = ri.loadLabel(pm)?.toString()?.trim().takeUnless { it.isNullOrEmpty() } ?: pkg
            val icon = try {
                ri.loadIcon(pm)
            } catch (_: Exception) {
                pm.defaultActivityIcon
            }
            result.add(InstalledAppInfo(pkg, label, icon))
        }

        result.sortBy { it.label.lowercase() }
        return result
    }

    private val appAliases: Map<String, List<String>> = mapOf(
        "וואטסאפ" to listOf("whatsapp", "וואטסאפ"),
        "ווטסאפ" to listOf("whatsapp", "וואטסאפ"),
        "וטסאפ" to listOf("whatsapp", "וואטסאפ"),
        "whatsapp" to listOf("whatsapp", "וואטסאפ"),
        "יוטיוב" to listOf("youtube", "יוטיוב"),
        "youtube" to listOf("youtube", "יוטיוב"),
        "כרום" to listOf("chrome", "כרום"),
        "דפדפן" to listOf("chrome", "samsung internet", "browser", "דפדפן"),
        "chrome" to listOf("chrome", "כרום"),
        "הגדרות" to listOf("settings", "הגדרות"),
        "settings" to listOf("settings", "הגדרות"),
        "מצלמה" to listOf("camera", "מצלמה"),
        "camera" to listOf("camera", "מצלמה"),
        "אינסטגרם" to listOf("instagram", "אינסטגרם"),
        "instagram" to listOf("instagram", "אינסטגרם"),
        "פייסבוק" to listOf("facebook", "פייסבוק"),
        "facebook" to listOf("facebook", "פייסבוק"),
        "טיקטוק" to listOf("tiktok", "טיקטוק"),
        "tiktok" to listOf("tiktok", "טיקטוק"),
        "טלגרם" to listOf("telegram", "טלגרם"),
        "telegram" to listOf("telegram", "טלגרם"),
        "וייז" to listOf("waze", "וייז"),
        "וויז" to listOf("waze", "וייז"),
        "waze" to listOf("waze", "וייז"),
        "מפות" to listOf("maps", "מפות"),
        "maps" to listOf("maps", "מפות"),
        "ג'ימייל" to listOf("gmail", "ג'ימייל"),
        "גמייל" to listOf("gmail", "ג'ימייל"),
        "מייל" to listOf("gmail", "email", "mail", "דוא\"ל"),
        "gmail" to listOf("gmail", "ג'ימייל"),
        "הודעות" to listOf("messages", "messaging", "הודעות"),
        "סמס" to listOf("messages", "messaging", "הודעות"),
        "messages" to listOf("messages", "הודעות"),
        "טלפון" to listOf("phone", "dialer", "טלפון", "חייגן"),
        "שיחות" to listOf("phone", "dialer", "טלפון"),
        "חייגן" to listOf("phone", "dialer", "טלפון"),
        "אנשי קשר" to listOf("contacts", "אנשי קשר"),
        "גלריה" to listOf("gallery", "photos", "גלריה", "תמונות"),
        "תמונות" to listOf("photos", "gallery", "תמונות", "גלריה"),
        "שעון" to listOf("clock", "שעון"),
        "מחשבון" to listOf("calculator", "מחשבון"),
        "יומן" to listOf("calendar", "יומן", "לוח שנה"),
        "לוח שנה" to listOf("calendar", "לוח שנה", "יומן"),
        "ספוטיפיי" to listOf("spotify", "ספוטיפיי"),
        "spotify" to listOf("spotify", "ספוטיפיי"),
        "חנות" to listOf("play store", "vending", "חנות play"),
        "גוגל פליי" to listOf("play store", "vending", "חנות play"),
        "פתקים" to listOf("notes", "keep", "פתקים"),
        "קבצים" to listOf("files", "myfiles", "קבצים")
    )

    fun goHome(context: Context): Boolean {
        val acc = JeffAccessibilityService.instance
        if (acc != null && acc.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME)) {
            return true
        }
        return try {
            val homeIntent = Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_HOME)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            context.startActivity(homeIntent)
            true
        } catch (_: Exception) {
            false
        }
    }

    fun findAndLaunchApp(context: Context, rawQuery: String): Boolean {
        val cleaned = rawQuery.trim()
            .lowercase()
            .removePrefix("את ")
            .removePrefix("אפליקציית ")
            .removePrefix("אפליקציה ")
            .removePrefix("ל")
            .trim()
        if (cleaned.isEmpty()) return false

        if (cleaned == "בית" || cleaned == "הבית" || cleaned == "מסך הבית" || cleaned == "home" || cleaned.contains("מסך הבית")) {
            return goHome(context)
        }

        val candidates = LinkedHashSet<String>()
        candidates.add(cleaned)
        if (cleaned.startsWith("ה") && cleaned.length > 2) {
            candidates.add(cleaned.substring(1))
        }
        for ((alias, targets) in appAliases) {
            if (cleaned == alias || cleaned.contains(alias)) {
                candidates.addAll(targets)
            }
        }

        val apps = getInstalledApps(context)
        val matched = apps.firstOrNull { app ->
            val lbl = app.label.lowercase()
            candidates.any { c -> lbl == c }
        } ?: apps.firstOrNull { app ->
            val lbl = app.label.lowercase()
            val pkg = app.packageName.lowercase()
            candidates.any { c -> lbl.contains(c) || pkg.contains(c) }
        }

        if (matched != null) {
            val launch = context.packageManager.getLaunchIntentForPackage(matched.packageName)
            if (launch != null) {
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
                context.startActivity(launch)
                return true
            }
        }

        if (candidates.any { it == "settings" || it == "הגדרות" }) {
            val settingsIntent = Intent(Settings.ACTION_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(settingsIntent)
            return true
        }

        return false
    }

    fun setAlarm(context: Context, hour: Int, minute: Int, label: String?): Boolean {
        val safeHour = hour.coerceIn(0, 23)
        val safeMinute = minute.coerceIn(0, 59)
        val silentIntent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
            putExtra(AlarmClock.EXTRA_HOUR, safeHour)
            putExtra(AlarmClock.EXTRA_MINUTES, safeMinute)
            putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            if (!label.isNullOrBlank()) {
                putExtra(AlarmClock.EXTRA_MESSAGE, label.trim())
            }
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            context.startActivity(silentIntent)
            true
        } catch (_: Exception) {
            try {
                val uiIntent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
                    putExtra(AlarmClock.EXTRA_HOUR, safeHour)
                    putExtra(AlarmClock.EXTRA_MINUTES, safeMinute)
                    putExtra(AlarmClock.EXTRA_SKIP_UI, false)
                    if (!label.isNullOrBlank()) {
                        putExtra(AlarmClock.EXTRA_MESSAGE, label.trim())
                    }
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(uiIntent)
                true
            } catch (_: Exception) {
                false
            }
        }
    }

    fun callContact(context: Context, rawName: String): String {
        if (!isCallsAllowed(context)) return "DENIED_SETTING"
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            return "NO_CONTACTS_PERMISSION"
        }

        val cleaned = rawName.trim()
            .replace("\"", "")
            .replace("'", "")
            .trim()
        if (cleaned.isEmpty()) return "NOT_FOUND"

        val primaryQuery = when {
            cleaned.startsWith("אל ") -> cleaned.substring(3).trim()
            cleaned.startsWith("את ") -> cleaned.substring(3).trim()
            cleaned.startsWith("של ") -> cleaned.substring(3).trim()
            else -> cleaned
        }.lowercase()

        val candidates = mutableListOf<String>()
        if (primaryQuery.isNotEmpty()) candidates.add(primaryQuery)
        if (primaryQuery.startsWith("ל") && primaryQuery.length > 2) {
            candidates.add(primaryQuery.substring(1).trim())
        }

        var bestName = ""
        var bestNumber = ""
        var bestScore = 0

        try {
            context.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                    ContactsContract.CommonDataKinds.Phone.NUMBER
                ),
                null,
                null,
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " ASC"
            )?.use { cursor ->
                val nameIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val numIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                if (nameIdx >= 0 && numIdx >= 0) {
                    while (cursor.moveToNext()) {
                        val displayName = cursor.getString(nameIdx)?.trim() ?: continue
                        val phoneNumber = cursor.getString(numIdx)?.trim() ?: continue
                        if (displayName.isEmpty() || phoneNumber.isEmpty()) continue
                        val normName = displayName.lowercase()

                        for (idx in candidates.indices) {
                            val q = candidates[idx]
                            val bonus = if (idx == 0) 10 else 0
                            val score = when {
                                normName == q -> 100 + bonus
                                normName.split(" ", "-").any { it == q } -> 80 + bonus
                                normName.startsWith(q) -> 70 + bonus
                                normName.contains(q) -> 55 + bonus
                                q.contains(normName) && normName.length >= 2 -> 40 + bonus
                                else -> 0
                            }
                            if (score > bestScore) {
                                bestScore = score
                                bestName = displayName
                                bestNumber = phoneNumber
                            }
                        }
                    }
                }
            }
        } catch (_: Exception) {
            return "NOT_FOUND"
        }

        if (bestScore <= 0 || bestNumber.isBlank()) {
            return "NOT_FOUND"
        }

        val telUri = Uri.parse("tel:" + Uri.encode(bestNumber))
        val hasCallPerm = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CALL_PHONE
        ) == PackageManager.PERMISSION_GRANTED

        return try {
            val action = if (hasCallPerm) Intent.ACTION_CALL else Intent.ACTION_DIAL
            val callIntent = Intent(action, telUri).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(callIntent)
            "OK:" + bestName
        } catch (_: Exception) {
            try {
                val dialIntent = Intent(Intent.ACTION_DIAL, telUri).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(dialIntent)
                "OK:" + bestName
            } catch (_: Exception) {
                "NOT_FOUND"
            }
        }
    }

    fun openWebsite(context: Context, rawUrl: String): Boolean {
        val trimmed = rawUrl.trim()
        if (!trimmed.startsWith("http://") && !trimmed.startsWith("https://")) {
            return false
        }
        return try {
            val viewIntent = Intent(Intent.ACTION_VIEW, Uri.parse(trimmed)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(viewIntent)
            true
        } catch (_: Exception) {
            false
        }
    }
}
