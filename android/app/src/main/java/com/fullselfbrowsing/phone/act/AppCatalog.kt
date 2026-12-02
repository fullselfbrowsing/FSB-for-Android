package com.fullselfbrowsing.phone.act

import android.content.Intent
import android.content.pm.PackageManager

data class Launchable(
    val packageName: String,
    val label: String,
)

class AppCatalog(
    private var activities: List<Launchable> = emptyList(),
) {
    fun list(): List<Launchable> = activities

    fun refresh(packageManager: PackageManager) {
        activities = query(packageManager)
    }

    fun query(packageManager: PackageManager): List<Launchable> {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return packageManager.queryIntentActivities(intent, 0).map { info ->
            Launchable(
                packageName = info.activityInfo.packageName,
                label = info.loadLabel(packageManager).toString(),
            )
        }
    }
}