package com.wraith.pigspotter

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Process

enum class KillSwitchTarget(
    val prefValue: String,
    val label: String,
    val packageName: String?,
    val fallbackUrl: String?
) {
    NONE(
        prefValue = "NONE",
        label = "CLOSE ONLY",
        packageName = null,
        fallbackUrl = null
    ),
    GOOGLE_MAPS(
        prefValue = "GOOGLE_MAPS",
        label = "GOOGLE MAPS",
        packageName = "com.google.android.apps.maps",
        fallbackUrl = "https://maps.google.com/"
    ),
    MAPQUEST(
        prefValue = "MAPQUEST",
        label = "MAPQUEST",
        packageName = "com.mapquest.android.ace",
        fallbackUrl = "https://www.mapquest.com/"
    );

    companion object {
        const val PREF_KEY = "kill_switch_action"

        fun fromPref(value: String?): KillSwitchTarget =
            entries.firstOrNull { it.prefValue == value } ?: NONE
    }
}

fun buildKillSwitchLaunchIntent(context: Context, target: KillSwitchTarget): Intent? {
    val pkg = target.packageName ?: return null
    val launchIntent = context.packageManager.getLaunchIntentForPackage(pkg)
    if (launchIntent != null) {
        return launchIntent.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
    }
    val url = target.fallbackUrl ?: return null
    return Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}

fun executeKillSwitch(
    activity: Activity,
    target: KillSwitchTarget,
    onCleanup: () -> Unit
) {
    try {
        onCleanup()
    } catch (_: Exception) {
    }

    buildKillSwitchLaunchIntent(activity, target)?.let { intent ->
        try {
            activity.startActivity(intent)
        } catch (_: Exception) {
        }
    }

    activity.finishAndRemoveTask()
    Process.killProcess(Process.myPid())
}
