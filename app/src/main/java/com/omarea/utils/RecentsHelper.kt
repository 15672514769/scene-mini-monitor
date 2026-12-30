package com.omarea.utils

import android.app.ActivityManager
import android.content.Context
import com.omarea.store.SpfConfig

/**
 * 最近任务列表显示控制。
 * 开关保存在 GLOBAL_SPF 中（默认开启 = 不在最近任务里显示）。
 * 注意：真正的任务卡片归属由任务根 Activity（ActivityMain）决定，
 * 单改子页面的 android:excludeFromRecents 不会隐藏主任务，所以这里统一在运行时对 AppTask 设置。
 */
object RecentsHelper {
    const val SPF_KEY = "scene_hide_from_recents"

    @JvmStatic
    fun isHideFromRecents(context: Context): Boolean {
        return try {
            val appCtx = context.applicationContext ?: context
            appCtx.getSharedPreferences(SpfConfig.GLOBAL_SPF, Context.MODE_PRIVATE)
                .getBoolean(SPF_KEY, true)
        } catch (ex: Exception) {
            true
        }
    }

    @JvmStatic
    fun setHideFromRecents(context: Context, hide: Boolean) {
        try {
            val appCtx = context.applicationContext ?: context
            appCtx.getSharedPreferences(SpfConfig.GLOBAL_SPF, Context.MODE_PRIVATE)
                .edit().putBoolean(SPF_KEY, hide).apply()
        } catch (ex: Exception) {
        }
        apply(context, hide)
    }

    @JvmStatic
    fun apply(context: Context) {
        apply(context, isHideFromRecents(context))
    }

    @JvmStatic
    fun apply(context: Context, hide: Boolean) {
        try {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val tasks = am.appTasks
            if (tasks != null) {
                for (task in tasks) {
                    try {
                        task.setExcludeFromRecents(hide)
                    } catch (ex: Exception) {
                    }
                }
            }
        } catch (ex: Exception) {
        }
    }
}
