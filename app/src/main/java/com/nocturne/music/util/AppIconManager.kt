package com.nocturne.music.util

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import com.nocturne.music.model.AppIconOption

object AppIconManager {

    fun setAppIcon(context: Context, iconOption: AppIconOption): Boolean {
        return try {
            val pm = context.packageManager
            val packageName = context.packageName

            val allAliases = AppIconOption.entries.mapNotNull { it.activityAliasName }
            val targetAlias = iconOption.activityAliasName ?: return false

            val targetComp = ComponentName(packageName, targetAlias)
            val currentTargetState = pm.getComponentEnabledSetting(targetComp)
            val isTargetDefault = iconOption == AppIconOption.DEFAULT &&
                currentTargetState == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
            if (currentTargetState != PackageManager.COMPONENT_ENABLED_STATE_ENABLED && !isTargetDefault) {
                pm.setComponentEnabledSetting(
                    targetComp,
                    PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                    PackageManager.DONT_KILL_APP
                )
            }

            for (alias in allAliases) {
                if (alias != targetAlias) {
                    val comp = ComponentName(packageName, alias)
                    if (pm.getComponentEnabledSetting(comp) != PackageManager.COMPONENT_ENABLED_STATE_DISABLED) {
                        pm.setComponentEnabledSetting(
                            comp,
                            PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                            PackageManager.DONT_KILL_APP
                        )
                    }
                }
            }
            true
        } catch (_: Exception) {
            false
        }
    }
}
