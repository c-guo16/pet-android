package com.example.pet_android.widget

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.os.Handler
import android.os.Looper
import android.util.Log

/**
 * Detects whether the current foreground app is a Launcher (home screen)
 * using UsageStatsManager, and controls the widget animation accordingly.
 *
 * **Polling strategy**: Uses Handler.postDelayed for 1-second polling.
 * The process is kept alive by the user granting battery optimization exemption
 * and auto-start permission in system settings. This means Handler callbacks
 * are always delivered reliably.
 *
 * - On launcher → start widget animation.
 * - On other app → pause widget animation (zero CPU/GPU).
 * - On screen off → animation stopped (zero CPU/GPU).
 */
object PetLauncherDetector {

    private const val TAG = "PetLauncherDetector"

    /** Handler poll interval — 1 second for responsive detection */
    private const val HANDLER_POLL_INTERVAL_MS = 1000L

    /** Fallback query window for UsageEvents (10 minutes) */
    private const val USAGE_FALLBACK_WINDOW_MS = 600_000L

    /** Handler for posting UI operations and poll loop on the main thread */
    private val mainHandler = Handler(Looper.getMainLooper())

    private var isRunning = false
    private var appContext: Context? = null

    /** Cache of known launcher package names */
    private var launcherPackages: Set<String> = emptySet()

    /** Last detected foreground package — avoid redundant calls */
    private var lastForegroundPackage: String? = null

    /** Count of consecutive null results from getForegroundPackage */
    private var consecutiveNullCount = 0
    private const val MAX_CONSECUTIVE_NULLS = 5

    /** Timestamp of the last successful poll — used for heartbeat monitoring */
    @Volatile
    var lastHeartbeatMs: Long = 0L
        private set

    /** Whether the detector considers the user to be on the launcher */
    @Volatile
    var isOnLauncher = false
        private set

    /** Check if the detector is currently running */
    fun isRunning(): Boolean = isRunning

    /**
     * Check if the poll loop is actually alive (not just flagged as running).
     * The loop is considered alive if we received a heartbeat within the last
     * 10 seconds (generous margin over 1s interval).
     */
    fun isAlive(): Boolean {
        if (!isRunning) return false
        if (lastHeartbeatMs == 0L) return true // Just started, no heartbeat yet
        return (System.currentTimeMillis() - lastHeartbeatMs) < 10_000L
    }

    /**
     * The Handler-based poll loop runnable.
     * Runs every HANDLER_POLL_INTERVAL_MS (1 second).
     * Battery optimization exemption keeps the process alive,
     * so Handler callbacks are always delivered.
     */
    private val handlerPollRunnable = object : Runnable {
        override fun run() {
            if (!isRunning) return
            executePollCycle()
            mainHandler.postDelayed(this, HANDLER_POLL_INTERVAL_MS)
        }
    }

    /**
     * Execute a single poll cycle: check foreground app and update widget animation.
     */
    private fun executePollCycle() {
        val ctx = appContext ?: return
        lastHeartbeatMs = System.currentTimeMillis()

        try {
            val foregroundPkg = getForegroundPackage(ctx)

            if (foregroundPkg != null) {
                consecutiveNullCount = 0

                if (foregroundPkg != lastForegroundPackage) {
                    // Foreground app changed
                    lastForegroundPackage = foregroundPkg

                    // Refresh launcher cache if empty
                    if (launcherPackages.isEmpty()) {
                        launcherPackages = queryLauncherPackages(ctx)
                    }

                    val wasOnLauncher = isOnLauncher
                    isOnLauncher = launcherPackages.contains(foregroundPkg)

                    if (isOnLauncher && !wasOnLauncher) {
                        Log.e(TAG, "Foreground: LAUNCHER ($foregroundPkg) — resuming widget animation")
                        mainHandler.post {
                            if (PetWidgetProvider.isPausedState()) {
                                PetWidgetProvider.resumeAnimation()
                            }
                        }
                    } else if (!isOnLauncher) {
                        Log.e(TAG, "Foreground: $foregroundPkg — pausing widget animation")
                        mainHandler.post {
                            if (!PetWidgetProvider.isPausedState()) {
                                PetWidgetProvider.pauseAnimation()
                            }
                        }
                    }
                } else if (isOnLauncher && PetWidgetProvider.isPausedState()) {
                    // On launcher but animation is paused (e.g. after screen on or process unfreeze).
                    // Re-resume it.
                    Log.e(TAG, "On launcher but animation paused — resuming")
                    mainHandler.post {
                        if (PetWidgetProvider.isPausedState()) {
                            PetWidgetProvider.resumeAnimation()
                        }
                    }
                }
            } else {
                consecutiveNullCount++
                if (consecutiveNullCount >= MAX_CONSECUTIVE_NULLS) {
                    Log.w(TAG, "UsageStats returned null $consecutiveNullCount times in a row, resetting state")
                    lastForegroundPackage = null
                    consecutiveNullCount = 0
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error in poll cycle", e)
        }
    }

    /**
     * Start polling for foreground app changes.
     */
    fun start(context: Context) {
        if (isRunning) {
            Log.d(TAG, "Already running, ignoring start()")
            return
        }

        appContext = context.applicationContext
        launcherPackages = queryLauncherPackages(context)
        isRunning = true
        lastForegroundPackage = null
        isOnLauncher = false
        consecutiveNullCount = 0

        Log.e(TAG, "Started. Launcher packages: $launcherPackages")

        // Immediate synchronous check (on calling thread, which is main)
        val foregroundPkg = getForegroundPackage(context.applicationContext)
        if (foregroundPkg != null) {
            lastForegroundPackage = foregroundPkg
            isOnLauncher = launcherPackages.contains(foregroundPkg)
            if (isOnLauncher) {
                Log.e(TAG, "Initial check: on LAUNCHER ($foregroundPkg) — resuming widget animation")
                if (PetWidgetProvider.isPausedState()) {
                    PetWidgetProvider.resumeAnimation()
                }
            } else {
                Log.e(TAG, "Initial check: on $foregroundPkg — pausing widget animation")
                if (!PetWidgetProvider.isPausedState()) {
                    PetWidgetProvider.pauseAnimation()
                }
            }
        } else {
            Log.w(TAG, "Initial check: cannot determine foreground app — keeping paused")
        }

        // Start the Handler-based 1-second poll loop
        mainHandler.removeCallbacks(handlerPollRunnable)
        mainHandler.postDelayed(handlerPollRunnable, HANDLER_POLL_INTERVAL_MS)
        Log.e(TAG, "Handler poll started (interval=${HANDLER_POLL_INTERVAL_MS}ms)")
    }

    /**
     * Stop polling. Call this when the service is destroyed.
     */
    fun stop() {
        isRunning = false
        mainHandler.removeCallbacks(handlerPollRunnable)

        lastForegroundPackage = null
        lastHeartbeatMs = 0L
        consecutiveNullCount = 0
        Log.e(TAG, "Stopped")
    }

    /**
     * Force-restart the poll loop. Used by the service's self-healing logic
     * when it detects the heartbeat has gone stale.
     */
    fun forceRestart(context: Context) {
        Log.e(TAG, "Force-restarting poll loop")
        stop()
        start(context)
    }

    /**
     * Perform a single immediate check and update widget animation state.
     * Called by the service when it receives onStartCommand (e.g. after
     * AlarmManager restart or START_STICKY re-delivery).
     */
    fun immediateCheck() {
        val ctx = appContext ?: return

        try {
            val foregroundPkg = getForegroundPackage(ctx)
            if (foregroundPkg != null) {
                lastForegroundPackage = foregroundPkg
                isOnLauncher = launcherPackages.contains(foregroundPkg)
                if (isOnLauncher) {
                    Log.e(TAG, "Immediate check: on LAUNCHER ($foregroundPkg) — resuming widget animation")
                    mainHandler.post {
                        if (PetWidgetProvider.isPausedState()) {
                            PetWidgetProvider.resumeAnimation()
                        }
                    }
                } else {
                    Log.e(TAG, "Immediate check: on $foregroundPkg — pausing widget animation")
                    mainHandler.post {
                        if (!PetWidgetProvider.isPausedState()) {
                            PetWidgetProvider.pauseAnimation()
                        }
                    }
                }
            } else {
                Log.w(TAG, "Immediate check: cannot determine foreground app")
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error in immediate check", e)
        }
    }

    /**
     * Check if the PACKAGE_USAGE_STATS permission is granted.
     */
    fun hasUsageStatsPermission(context: Context): Boolean {
        val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager
            ?: return false
        val endTime = System.currentTimeMillis()
        val beginTime = endTime - 60_000
        val stats = usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, beginTime, endTime)
        return stats != null && stats.isNotEmpty()
    }

    /**
     * Get the current foreground app package name using UsageEvents.
     * Tries 5-second window first, then falls back to a longer window.
     */
    private fun getForegroundPackage(context: Context): String? {
        val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager
            ?: return null

        val endTime = System.currentTimeMillis()

        // Try short window first (most recent events)
        var result = queryLastResumedPackage(usm, endTime - 5000, endTime)
        if (result != null) return result

        // Fallback to longer window
        result = queryLastResumedPackage(usm, endTime - USAGE_FALLBACK_WINDOW_MS, endTime)
        return result
    }

    private fun queryLastResumedPackage(
        usm: UsageStatsManager,
        beginTime: Long,
        endTime: Long
    ): String? {
        val usageEvents = usm.queryEvents(beginTime, endTime)
        var lastForegroundPkg: String? = null
        val event = UsageEvents.Event()

        while (usageEvents.hasNextEvent()) {
            usageEvents.getNextEvent(event)
            if (event.eventType == UsageEvents.Event.ACTIVITY_RESUMED) {
                lastForegroundPkg = event.packageName
            }
        }

        return lastForegroundPkg
    }

    /**
     * Query the system for all packages that can handle the HOME intent.
     */
    private fun queryLauncherPackages(context: Context): Set<String> {
        val intent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME)
        }
        val resolveInfos: List<ResolveInfo> = context.packageManager.queryIntentActivities(
            intent, PackageManager.MATCH_DEFAULT_ONLY
        )
        return resolveInfos.mapNotNull { it.activityInfo?.packageName }.toSet()
    }
}
