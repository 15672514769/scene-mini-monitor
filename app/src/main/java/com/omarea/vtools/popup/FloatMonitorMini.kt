package com.omarea.vtools.popup

import android.accessibilityservice.AccessibilityService
import android.app.ActivityManager
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.PixelFormat
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import android.widget.Toast
import com.omarea.common.shell.KeepShellPublic
import com.omarea.library.shell.CpuFrequencyUtils
import com.omarea.library.shell.CpuLoadUtils
import com.omarea.library.shell.FpsUtils
import com.omarea.library.shell.GpuUtils
import com.omarea.store.SpfConfig
import com.omarea.ui.fw.CpuChartBarView
import com.omarea.vtools.R
import com.omarea.vtools.services.KeepAliveService
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/**
 * 迷你监视器（胶囊悬浮窗）
 * 状态全部放在 companion（旧版调用方每次 new FloatMonitorMini(context) 调 show/hide，必须全静态）。
 * 刷新：独立后台调度线程采集（1.5s，不占主线程），结果 post 到主线程刷新 UI；
 * 亮/熄屏用 ApplicationContext 注册的广播控制：熄屏停止采样（保留 view），亮屏立即刷新并重启调度。
 */
class FloatMonitorMini(private val mContext: Context) {

    fun showPopupWindow(): Boolean = showInternal(mContext)

    fun hidePopupWindow() {
        hideInternal(mContext)
    }

    companion object {
        private const val PREF_NAME = "scene_mini_monitor"
        private const val COLOR_ACCENT = -0x782C01
        private const val REFRESH_INTERVAL = 1500L
        private const val KEEPER_SCRIPT = "/data/local/tmp/scene_keeper.sh"

        @Volatile
        var show: Boolean? = false

        private var view: View? = null
        private var windowManagerRef: WindowManager? = null
        private var cpuChart: CpuChartBarView? = null
        private var gpuChart: CpuChartBarView? = null
        private var cpuFreqText: TextView? = null
        private var gpuValueText: TextView? = null
        private var col3Text: TextView? = null
        private var wattText: TextView? = null

        private var appContext: Context? = null
        private var handler: Handler? = null
        private var activityManager: ActivityManager? = null
        private var batteryManager: BatteryManager? = null
        private val memInfo = ActivityManager.MemoryInfo()

        private var cpuLoadUtils: CpuLoadUtils? = null
        private var cpuFrequencyUtils: CpuFrequencyUtils? = null
        private var fpsUtils: FpsUtils? = null

        private var coreCount = -1
        private var clusterCount = -1
        private var lastFps: String? = null
        private var screenReceiverRegistered = false

        private var scheduler: ScheduledExecutorService? = null
        private var pending: ScheduledFuture<*>? = null

        private val screenReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                when (intent?.action) {
                    Intent.ACTION_SCREEN_OFF -> {
                        stopRefreshLoop()
                        context?.let { writeState(it, "scene_screen_on", "0") }
                    }
                    Intent.ACTION_SCREEN_ON -> {
                        context?.let { writeState(it, "scene_screen_on", "1") }
                        startRefreshLoop()
                    }
                }
            }
        }

        private val collectRunnable = Runnable { collectAndPost() }

        private fun showInternal(context: Context): Boolean {
            if (show == true && view != null) {
                return true
            }
            val appCtx = context.applicationContext ?: context
            if (context !is AccessibilityService) {
                if (Build.VERSION.SDK_INT >= 23 && !Settings.canDrawOverlays(appCtx)) {
                    Toast.makeText(appCtx, appCtx.getString(R.string.permission_float), Toast.LENGTH_LONG).show()
                    return false
                }
            }
            val wmCtx: Context = if (context is AccessibilityService) context else appCtx
            val windowManager = wmCtx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            val content = LayoutInflater.from(wmCtx).inflate(R.layout.fw_monitor_mini, null)

            cpuChart = content.findViewById(R.id.fw_cpu_chart)
            gpuChart = content.findViewById(R.id.fw_gpu_chart)
            cpuFreqText = content.findViewById(R.id.fw_cpu_freq)
            gpuValueText = content.findViewById(R.id.fw_gpu_freq)
            col3Text = content.findViewById(R.id.fw_mini_col3_value)
            wattText = content.findViewById(R.id.fw_battery_temp)

            cpuChart?.setAccentColor(COLOR_ACCENT)
            cpuChart?.setMinAlpha(225)
            cpuChart?.setMaxAlpha(225)
            gpuChart?.setAccentColor(COLOR_ACCENT)
            gpuChart?.setMinAlpha(225)
            gpuChart?.setMaxAlpha(225)
            gpuChart?.setMaxHistory(2)

            val params = WindowManager.LayoutParams()
            params.type = if (context is AccessibilityService) {
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_SYSTEM_ALERT
            }
            params.format = PixelFormat.TRANSLUCENT
            params.width = WindowManager.LayoutParams.WRAP_CONTENT
            params.height = WindowManager.LayoutParams.WRAP_CONTENT
            params.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            params.x = 0
            params.y = 0
            params.flags = (WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                    or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                    or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                    or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                    or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                    or WindowManager.LayoutParams.FLAG_LAYOUT_INSET_DECOR)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                params.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
            try {
                windowManager.addView(content, params)
            } catch (ex: Exception) {
                Toast.makeText(appCtx, "FloatMonitorMini Error\n" + ex.message, Toast.LENGTH_SHORT).show()
                return false
            }
            windowManagerRef = windowManager
            view = content
            appContext = appCtx
            activityManager = appCtx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            batteryManager = appCtx.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
            if (handler == null) {
                handler = Handler(Looper.getMainLooper())
            }
            show = true
            saveEnabled(appCtx, true)
            writeState(appCtx, "scene_keepalive_on", "1")
            registerScreenReceiver(appCtx)
            val interactive = isScreenInteractive(appCtx)
            writeState(appCtx, "scene_screen_on", if (interactive) "1" else "0")
            if (interactive) {
                startRefreshLoop()
            }
            startKeepAlive(appCtx)
            return true
        }

        private fun hideInternal(context: Context) {
            stopRefreshLoop()
            val appCtx = appContext ?: (context.applicationContext ?: context)
            if (screenReceiverRegistered) {
                try {
                    appCtx.unregisterReceiver(screenReceiver)
                } catch (ex: Exception) {
                }
                screenReceiverRegistered = false
            }
            handler?.removeCallbacksAndMessages(null)
            val v = view
            if (v != null) {
                try {
                    val wm = windowManagerRef ?: (appCtx.getSystemService(Context.WINDOW_SERVICE) as WindowManager)
                    wm.removeViewImmediate(v)
                } catch (ex: Exception) {
                }
            }
            view = null
            windowManagerRef = null
            cpuChart = null
            gpuChart = null
            cpuFreqText = null
            gpuValueText = null
            col3Text = null
            wattText = null
            show = false
            saveEnabled(appCtx, false)
            writeState(appCtx, "scene_keepalive_on", "0")
            writeState(appCtx, "scene_screen_on", "0")
            try {
                appCtx.stopService(Intent(appCtx, KeepAliveService::class.java))
            } catch (ex: Exception) {
            }
        }

        private fun startRefreshLoop() {
            stopRefreshLoop()
            if (show != true) return
            try {
                val h = handler ?: return
                val ex = Executors.newSingleThreadScheduledExecutor { r ->
                    val t = Thread(r, "FloatMonitorMini")
                    t.isDaemon = true
                    t
                }
                scheduler = ex
                pending = ex.scheduleWithFixedDelay(collectRunnable, 80L, REFRESH_INTERVAL, TimeUnit.MILLISECONDS)
            } catch (ex: Exception) {
            }
        }

        private fun stopRefreshLoop() {
            try {
                pending?.cancel(false)
            } catch (ex: Exception) {
            }
            pending = null
            try {
                scheduler?.shutdownNow()
            } catch (ex: Exception) {
            }
            scheduler = null
        }

        private fun collectAndPost() {
            try {
                if (show != true) return
                val h = handler ?: return
                val ctx = appContext ?: return

                if (coreCount < 1) {
                    val f = cpuFrequencyUtils ?: CpuFrequencyUtils().also { cpuFrequencyUtils = it }
                    coreCount = try {
                        f.coreCount
                    } catch (ex: Exception) {
                        8
                    }
                    clusterCount = try {
                        f.clusterInfo?.size ?: 0
                    } catch (ex: Exception) {
                        0
                    }
                    if (coreCount <= 0) coreCount = 8
                    val cc = coreCount
                    h.post { try { cpuChart?.setMaxHistory(cc) } catch (ex: Exception) { } }
                }

                val arr = IntArray(coreCount)
                try {
                    val cu = cpuLoadUtils ?: CpuLoadUtils().also { cpuLoadUtils = it }
                    val loads = cu.cpuLoad
                    if (loads != null) {
                        for (i in 0 until coreCount) {
                            arr[i] = (loads[i] ?: 0.0).toInt().coerceIn(0, 100)
                        }
                    }
                } catch (ex: Exception) {
                }

                var freqMhz = 0
                try {
                    if (clusterCount > 0) {
                        val f = cpuFrequencyUtils ?: CpuFrequencyUtils().also { cpuFrequencyUtils = it }
                        val cur = f.getCurrentFrequency(clusterCount - 1)
                        val khz = cur?.trim()?.toIntOrNull() ?: 0
                        if (khz > 0) freqMhz = khz / 1000
                    }
                } catch (ex: Exception) {
                }

                val gpu = try {
                    GpuUtils.getGpuLoad()
                } catch (ex: Exception) {
                    -1
                }

                val fps = try {
                    val fu = fpsUtils ?: FpsUtils().also { fpsUtils = it }
                    fu.currentFps
                } catch (ex: Exception) {
                    null
                }
                if (!fps.isNullOrEmpty()) lastFps = fps

                var watt: Double? = null
                try {
                    val cur = batteryManager?.getLongProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
                    val battery = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                    val volt = battery?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1) ?: -1
                    val status = battery?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
                    if (cur != null && cur != Long.MIN_VALUE && volt > 0) {
                        val unit = try {
                            ctx.getSharedPreferences(SpfConfig.GLOBAL_SPF, Context.MODE_PRIVATE)
                                .getInt(SpfConfig.GLOBAL_SPF_CURRENT_NOW_UNIT, SpfConfig.GLOBAL_SPF_CURRENT_NOW_UNIT_DEFAULT)
                        } catch (ex: Exception) {
                            SpfConfig.GLOBAL_SPF_CURRENT_NOW_UNIT_DEFAULT
                        }
                        val divisor = if (Math.abs(unit) == 1) 1.0 else 1000.0
                        val ma = Math.abs(cur / divisor)
                        val w = volt * ma / 1000000.0
                        watt = when (status) {
                            BatteryManager.BATTERY_STATUS_CHARGING -> w
                            BatteryManager.BATTERY_STATUS_DISCHARGING -> -w
                            BatteryManager.BATTERY_STATUS_FULL -> 0.0
                            else -> if (w < 0.05) 0.0 else -w
                        }
                    }
                } catch (ex: Exception) {
                }

                h.post {
                    if (show != true) return@post
                    try {
                        cpuChart?.setData(arr)
                        if (freqMhz > 0) cpuFreqText?.text = freqMhz.toString()
                        if (gpu >= 0) {
                            gpuValueText?.text = gpu.toString()
                            gpuChart?.pushLoad(gpu)
                        } else {
                            gpuValueText?.text = "--"
                        }
                        val w2 = watt
                        if (w2 != null && !w2.isNaN()) {
                            val w3 = if (Math.abs(w2) < 0.005) 0.0 else w2
                            wattText?.text = String.format("%.2fW", w3)
                        }
                        col3Text?.text = lastFps ?: "--"
                    } catch (ex: Exception) {
                    }
                }
            } catch (ex: Exception) {
            }
        }

        private fun registerScreenReceiver(ctx: Context) {
            if (screenReceiverRegistered) return
            try {
                val filter = IntentFilter()
                filter.addAction(Intent.ACTION_SCREEN_ON)
                filter.addAction(Intent.ACTION_SCREEN_OFF)
                ctx.registerReceiver(screenReceiver, filter)
                screenReceiverRegistered = true
            } catch (ex: Exception) {
            }
        }

        private fun saveEnabled(ctx: Context, enabled: Boolean) {
            try {
                ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit().putBoolean("enabled", enabled).apply()
            } catch (ex: Exception) {
            }
        }

        private fun startKeepAlive(ctx: Context) {
            try {
                val intent = Intent(ctx, KeepAliveService::class.java)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    ctx.startForegroundService(intent)
                } else {
                    ctx.startService(intent)
                }
            } catch (ex: Exception) {
            }
            applyRootBoost()
        }

        private fun applyRootBoost() {
            Thread {
                try {
                    val ctx = appContext ?: return@Thread
                    val script = try {
                        ctx.assets.open("scene_keeper.sh").bufferedReader().use { it.readText() }
                    } catch (ex: Exception) {
                        ""
                    }
                    if (script.isEmpty()) return@Thread
                    val b64 = android.util.Base64.encodeToString(script.toByteArray(Charsets.UTF_8), android.util.Base64.NO_WRAP)
                    val cmd = "echo '" + b64 + "' | base64 -d > $KEEPER_SCRIPT 2>/dev/null; chmod 755 $KEEPER_SCRIPT; " +
                            "if command -v setsid >/dev/null 2>&1; then (setsid sh $KEEPER_SCRIPT >/dev/null 2>&1 </dev/null &); " +
                            "else (nohup sh $KEEPER_SCRIPT >/dev/null 2>&1 </dev/null &); fi; echo keeper-started"
                    KeepShellPublic.getInstance("mini-keepalive", true).doCmdSync(cmd)
                } catch (ex: Exception) {
                }
            }.start()
        }

        private fun writeState(ctx: Context, name: String, value: String) {
            try {
                File(ctx.filesDir, name).writeText(value)
            } catch (ex: Exception) {
            }
        }

        private fun isScreenInteractive(ctx: Context): Boolean {
            return try {
                val pm = ctx.getSystemService(Context.POWER_SERVICE) as PowerManager
                pm.isInteractive
            } catch (ex: Exception) {
                true
            }
        }

        @JvmStatic
        fun isEnabled(context: Context): Boolean {
            return try {
                context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).getBoolean("enabled", false)
            } catch (ex: Exception) {
                false
            }
        }
    }
}
