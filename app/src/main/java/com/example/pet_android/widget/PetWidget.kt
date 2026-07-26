package com.example.pet_android.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.RemoteViews
import com.example.pet_android.MainActivity
import com.example.pet_android.R
import com.example.pet_android.notification.ChatNotificationHelper
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlin.random.Random

/**
 * Pet desktop widget that shows a static idle pose most of the time,
 * and periodically plays animated WebP clips.
 *
 * Strategy:
 * 1. Default state: display the static pet_idle.png.
 * 2. Every 2–4 seconds (random), play a blink animation as idle motion.
 * 3. After every 3–5 blinks (random), play the singing animation once.
 * 4. After any animation finishes, return to the static idle image.
 * 5. This dramatically reduces CPU / battery usage compared to the old
 *    always-running 30 fps frame loop.
 */
class PetWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        Log.e(TAG, "=== onUpdate called, widgetIds: ${appWidgetIds.toList()} ===")

        for (appWidgetId in appWidgetIds) {
            try {
                val views = RemoteViews(context.packageName, R.layout.widget_webp)

                // Set click handler for input bar -> open input dialog
                val inputIntent = Intent(context, WidgetInputActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK
                }
                val inputPendingIntent = PendingIntent.getActivity(
                    context, 1, inputIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                views.setOnClickPendingIntent(R.id.widget_input_bar, inputPendingIntent)

                // Set click handler for mic button -> toggle voice recording
                val micIntent = Intent(context, WidgetVoiceReceiver::class.java).apply {
                    action = WidgetVoiceReceiver.ACTION_TOGGLE_VOICE
                }
                val micPendingIntent = PendingIntent.getBroadcast(
                    context, 2, micIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                views.setOnClickPendingIntent(R.id.widget_mic_btn, micPendingIntent)

                // Set click handlers for shortcut buttons
                setupShortcutButtons(context, views)

                // Apply unread music note indicator
                applyUnreadNote(views)

                // Show static idle image as default (cropped)
                if (!isAnimating) {
                    try {
                        val croppedBmp = decodeCroppedIdleBitmap(context)
                        if (croppedBmp != null) {
                            views.setImageViewBitmap(R.id.widget_pet_image, croppedBmp)
                        } else {
                            views.setImageViewResource(R.id.widget_pet_image, R.drawable.pet_idle)
                        }
                    } catch (e: Exception) {
                        Log.e(TAG, "Error cropping idle image in onUpdate", e)
                        views.setImageViewResource(R.id.widget_pet_image, R.drawable.pet_idle)
                    }
                    appWidgetManager.updateAppWidget(appWidgetId, views)
                } else {
                    appWidgetManager.partiallyUpdateAppWidget(appWidgetId, views)
                }
                Log.e(TAG, "onUpdate for widget $appWidgetId, isAnimating=$isAnimating")

            } catch (e: Exception) {
                Log.e(TAG, "Error in onUpdate for widget $appWidgetId", e)
            }
        }

        // Save context and start the idle→animate cycle if not already running
        savedContext = context.applicationContext
        cachedWidgetIds = getWidgetIds(context)
        if (!isCycleRunning && !isPaused) {
            startIdleAnimateCycle(context.applicationContext)
        }

        // Ensure the widget animation service is running
        PetFloatingService.start(context.applicationContext)
    }

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        Log.e(TAG, "onEnabled called")
    }

    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        stopAll()
    }

    override fun onReceive(context: Context, intent: Intent) {
        Log.e(TAG, "onReceive: action=${intent.action}")
        super.onReceive(context, intent)
    }

    companion object {
        private const val TAG = "PetWidget"
        private const val FRAME_INTERVAL_MS = 33L   // ~30 fps during animation
        private const val MAX_BITMAP_SIZE = 400      // px
        private const val WIDGET_ID_REFRESH_INTERVAL = 50

        // Crop ratio: remove the top 30% of the animation canvas (empty space)
        private const val CROP_TOP_RATIO = 0.30f

        // Random interval range for blink idle periods (milliseconds)
        private const val BLINK_MIN_MS = 1500L
        private const val BLINK_MAX_MS = 3000L

        // How many blinks before a special animation (sing / selfie / peace)
        private const val SPECIAL_AFTER_BLINKS_MIN = 3
        private const val SPECIAL_AFTER_BLINKS_MAX = 5

        // Pool of special animations to randomly pick from
        private val SPECIAL_ANIMATIONS = intArrayOf(
            R.drawable.pet_sing,
            R.drawable.pet_selfie,
            R.drawable.pet_peace
        )

        private val handler = Handler(Looper.getMainLooper())

        /** Whether the idle→animate cycle is currently active */
        @Volatile
        private var isCycleRunning = false

        /** Whether we are currently in the animation phase */
        @Volatile
        private var isAnimating = false

        /** Whether the whole system is paused (screen off / not on launcher) */
        @Volatile
        private var isPaused = false

        /** Timestamp of the last successfully pushed frame */
        @Volatile
        var lastFrameTimeMs: Long = 0L
            private set

        private var savedContext: Context? = null
        private var cachedWidgetIds: IntArray = intArrayOf()

        // Animation resources (only alive during animation phase)
        private var animDrawable: AnimatedImageDrawable? = null
        private var frameBitmap: Bitmap? = null
        private var frameCanvas: Canvas? = null
        private var frameRunnable: Runnable? = null

        /** Generation counter to prevent stale loops */
        private val generation = AtomicInteger(0)

        /** The scheduled idle→animate trigger */
        private var idleTriggerRunnable: Runnable? = null

        /** Blink counter: how many blinks since last special animation */
        private var blinkCount = 0

        /** Number of blinks before next special animation (randomized each cycle) */
        private var blinksUntilSpecial = Random.nextInt(SPECIAL_AFTER_BLINKS_MIN, SPECIAL_AFTER_BLINKS_MAX + 1)

        fun getWidgetIds(context: Context): IntArray {
            val mgr = AppWidgetManager.getInstance(context)
            return mgr.getAppWidgetIds(ComponentName(context, PetWidgetProvider::class.java))
        }

        fun isPausedState(): Boolean = isPaused

        // ==================== Pause / Resume ====================

        fun pauseAnimation() {
            if (isPaused) return
            isPaused = true
            // Cancel any pending idle trigger
            idleTriggerRunnable?.let { handler.removeCallbacks(it) }
            // Stop current animation if running
            stopCurrentAnimation()
            isCycleRunning = false
            Log.e(TAG, "Cycle paused (screen off / not visible)")
        }

        fun resumeAnimation() {
            if (!isPaused) return
            isPaused = false
            val ctx = savedContext ?: return
            cachedWidgetIds = getWidgetIds(ctx)
            if (cachedWidgetIds.isEmpty()) {
                Log.e(TAG, "No widgets found on resume, skipping")
                return
            }
            // Show static idle image immediately
            showIdleImage(ctx)
            // Restart the idle→animate cycle
            startIdleAnimateCycle(ctx)
            Log.e(TAG, "Cycle resumed")
        }

        /**
         * Called by PetFloatingService.onCreate to prepare resources.
         * In the new design, we just save context and start the cycle.
         */
        fun prepareAnimation(context: Context) {
            savedContext = context.applicationContext
            cachedWidgetIds = getWidgetIds(context)
            if (!isCycleRunning && !isPaused) {
                showIdleImage(context)
                startIdleAnimateCycle(context)
            }
        }

        // ==================== Idle → Animate Cycle ====================

        /**
         * Start the idle→animate cycle.
         * Shows static image, then schedules the next animation after a random delay.
         */
        private fun startIdleAnimateCycle(context: Context) {
            if (isCycleRunning) return
            isCycleRunning = true
            scheduleNextAnimation(context)
            Log.e(TAG, "Idle→animate cycle started")
        }

        /**
         * Schedule the next animation playback after a random idle delay.
         * Decides whether to blink or sing based on the blink counter.
         */
        private fun scheduleNextAnimation(context: Context) {
            val delay = Random.nextLong(BLINK_MIN_MS, BLINK_MAX_MS + 1)
            Log.e(TAG, "Next animation in ${delay}ms (blinkCount=$blinkCount, blinksUntilSpecial=$blinksUntilSpecial)")

            val trigger = Runnable {
                if (isPaused || !isCycleRunning) return@Runnable

                if (blinkCount >= blinksUntilSpecial) {
                    // Time for a special animation (sing / selfie / peace)!
                    blinkCount = 0
                    blinksUntilSpecial = Random.nextInt(SPECIAL_AFTER_BLINKS_MIN, SPECIAL_AFTER_BLINKS_MAX + 1)
                    val specialAnim = SPECIAL_ANIMATIONS[Random.nextInt(SPECIAL_ANIMATIONS.size)]
                    val animName = context.resources.getResourceEntryName(specialAnim)
                    Log.e(TAG, "Triggering SPECIAL animation: $animName (next special after $blinksUntilSpecial blinks)")
                    playAnimationOnce(context, specialAnim)
                } else {
                    // Blink
                    blinkCount++
                    Log.e(TAG, "Triggering BLINK animation (#$blinkCount)")
                    playAnimationOnce(context, R.drawable.pet_blink)
                }
            }
            idleTriggerRunnable = trigger
            handler.postDelayed(trigger, delay)
        }

        /**
         * Play the specified animated WebP once, then return to idle.
         */
        private fun playAnimationOnce(context: Context, animRes: Int) {
            isAnimating = true
            val myGen = generation.incrementAndGet()

            val animName = context.resources.getResourceEntryName(animRes)
            Log.e(TAG, "[$myGen] Starting animation: $animName")

            // Decode on background thread
            thread(name = "PetWidgetDecode-$myGen") {
                try {
                    if (generation.get() != myGen) return@thread

                    val source = ImageDecoder.createSource(context.resources, animRes)
                    val drawable = ImageDecoder.decodeDrawable(source) { decoder, info, _ ->
                        val w = info.size.width
                        val h = info.size.height
                        if (w > MAX_BITMAP_SIZE || h > MAX_BITMAP_SIZE) {
                            val scale = MAX_BITMAP_SIZE.toFloat() / maxOf(w, h)
                            decoder.setTargetSize((w * scale).toInt(), (h * scale).toInt())
                        }
                    }

                    if (generation.get() != myGen) return@thread

                    if (drawable is AnimatedImageDrawable) {
                        handler.post {
                            if (generation.get() != myGen || isPaused) return@post

                            animDrawable = drawable
                            // Play exactly once (repeatCount = 0 means play once)
                            drawable.repeatCount = 0

                            val w = drawable.intrinsicWidth
                            val h = drawable.intrinsicHeight
                            // Crop top 30%: create a shorter bitmap and offset the drawable upward
                            val cropTop = (h * CROP_TOP_RATIO).toInt()
                            val croppedH = h - cropTop
                            frameBitmap?.recycle()
                            frameBitmap = Bitmap.createBitmap(w, croppedH, Bitmap.Config.ARGB_8888)
                            frameCanvas = Canvas(frameBitmap!!)
                            cachedWidgetIds = getWidgetIds(context)

                            // Register animation end callback
                            drawable.registerAnimationCallback(object : android.graphics.drawable.Animatable2.AnimationCallback() {
                                override fun onAnimationEnd(d: android.graphics.drawable.Drawable?) {
                                    Log.e(TAG, "[$myGen] Animation playback finished")
                                    handler.post {
                                        onAnimationFinished(context, myGen)
                                    }
                                }
                            })

                            drawable.start()
                            Log.e(TAG, "[$myGen] Animation started, size=${w}x${h}")

                            // Start frame-pushing loop
                            val runnable = createFrameRunnable(context, myGen)
                            frameRunnable = runnable
                            handler.post(runnable)
                        }
                    } else {
                        Log.e(TAG, "[$myGen] $animName is NOT AnimatedImageDrawable")
                        isAnimating = false
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "[$myGen] Error decoding animated WebP", e)
                    isAnimating = false
                }
            }
        }

        /**
         * Called when the single animation playback finishes.
         * Returns to idle image and schedules the next animation.
         */
        private fun onAnimationFinished(context: Context, myGen: Int) {
            if (generation.get() != myGen) return
            stopCurrentAnimation()
            isAnimating = false
            showIdleImage(context)
            if (!isPaused && isCycleRunning) {
                scheduleNextAnimation(context)
            }
        }

        /**
         * Create the frame-pushing Runnable for the animation phase.
         */
        private fun createFrameRunnable(context: Context, myGen: Int): Runnable {
            return object : Runnable {
                private var frameCount = 0
                private var consecutiveErrors = 0

                override fun run() {
                    if (generation.get() != myGen || isPaused || !isAnimating) {
                        Log.e(TAG, "[$myGen] Frame loop exiting (gen/pause/done)")
                        return
                    }

                    val d = animDrawable ?: return
                    val bmp = frameBitmap ?: return
                    val cvs = frameCanvas ?: return

                    // Check if the drawable has stopped (animation ended)
                    if (!d.isRunning) {
                        Log.e(TAG, "[$myGen] Drawable stopped, ending frame loop")
                        handler.post { onAnimationFinished(context, myGen) }
                        return
                    }

                    try {
                        if (frameCount % WIDGET_ID_REFRESH_INTERVAL == 0) {
                            cachedWidgetIds = getWidgetIds(context)
                            if (cachedWidgetIds.isEmpty()) {
                                Log.e(TAG, "[$myGen] No widgets found, stopping")
                                stopAll()
                                return
                            }
                        }

                        // Draw current frame with top cropping
                        // The drawable is drawn with a negative top offset so the
                        // top portion falls outside the bitmap and is clipped away.
                        bmp.eraseColor(0)
                        val fullH = d.intrinsicHeight
                        val cropTop = (fullH * CROP_TOP_RATIO).toInt()
                        d.setBounds(0, -cropTop, bmp.width, bmp.height)
                        d.draw(cvs)

                        // Push to all widgets
                        val mgr = AppWidgetManager.getInstance(context)
                        for (id in cachedWidgetIds) {
                            val views = RemoteViews(context.packageName, R.layout.widget_webp)
                            views.setImageViewBitmap(R.id.widget_pet_image, bmp)
                            mgr.partiallyUpdateAppWidget(id, views)
                        }

                        frameCount++
                        consecutiveErrors = 0
                        lastFrameTimeMs = System.currentTimeMillis()

                        if (frameCount % 200 == 0) {
                            Log.e(TAG, "[$myGen] Frame #$frameCount OK")
                        }

                        handler.postDelayed(this, FRAME_INTERVAL_MS)

                    } catch (e: Exception) {
                        consecutiveErrors++
                        Log.e(TAG, "[$myGen] Frame error #$frameCount (consecutive=$consecutiveErrors)", e)
                        if (consecutiveErrors >= 5) {
                            handler.post { onAnimationFinished(context, myGen) }
                        } else {
                            handler.postDelayed(this, FRAME_INTERVAL_MS * 3)
                        }
                    }
                }
            }
        }

        // ==================== Static Image ====================

        /**
         * Decode the static idle PNG and crop the top portion.
         * Uses BitmapFactory for reliable PNG decoding + Bitmap.createBitmap for cropping.
         */
        private fun decodeCroppedIdleBitmap(context: Context): Bitmap? {
            return try {
                // Decode with size limit
                val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeResource(context.resources, R.drawable.pet_idle, opts)
                val origW = opts.outWidth
                val origH = opts.outHeight

                // Calculate sample size if too large
                var sampleSize = 1
                if (origW > MAX_BITMAP_SIZE || origH > MAX_BITMAP_SIZE) {
                    val maxDim = maxOf(origW, origH)
                    while (maxDim / sampleSize > MAX_BITMAP_SIZE * 2) {
                        sampleSize *= 2
                    }
                }

                val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
                val fullBmp = BitmapFactory.decodeResource(context.resources, R.drawable.pet_idle, decodeOpts)
                    ?: return null

                // Scale down if still too large
                val scaledBmp = if (fullBmp.width > MAX_BITMAP_SIZE || fullBmp.height > MAX_BITMAP_SIZE) {
                    val scale = MAX_BITMAP_SIZE.toFloat() / maxOf(fullBmp.width, fullBmp.height)
                    val sw = (fullBmp.width * scale).toInt()
                    val sh = (fullBmp.height * scale).toInt()
                    val scaled = Bitmap.createScaledBitmap(fullBmp, sw, sh, true)
                    if (scaled !== fullBmp) fullBmp.recycle()
                    scaled
                } else {
                    fullBmp
                }

                // Crop top 30%
                val cropTop = (scaledBmp.height * CROP_TOP_RATIO).toInt()
                val croppedH = scaledBmp.height - cropTop
                val cropped = Bitmap.createBitmap(scaledBmp, 0, cropTop, scaledBmp.width, croppedH)
                if (cropped !== scaledBmp) scaledBmp.recycle()

                Log.e(TAG, "Idle image cropped: ${cropped.width}x${cropped.height} (cropTop=$cropTop)")
                cropped
            } catch (e: Exception) {
                Log.e(TAG, "Error decoding/cropping idle bitmap", e)
                null
            }
        }

        /**
         * Push the static idle PNG to all widgets (cropped: top 30% removed).
         */
        private fun showIdleImage(context: Context) {
            try {
                val mgr = AppWidgetManager.getInstance(context)
                val ids = getWidgetIds(context)

                val idleBmp = decodeCroppedIdleBitmap(context)

                for (id in ids) {
                    val views = RemoteViews(context.packageName, R.layout.widget_webp)
                    if (idleBmp != null) {
                        views.setImageViewBitmap(R.id.widget_pet_image, idleBmp)
                    } else {
                        views.setImageViewResource(R.id.widget_pet_image, R.drawable.pet_idle)
                    }

                    // Re-set click handler for input bar
                    val inputIntent = Intent(context, WidgetInputActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK
                    }
                    val inputPendingIntent = PendingIntent.getActivity(
                        context, 1, inputIntent,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )
                    views.setOnClickPendingIntent(R.id.widget_input_bar, inputPendingIntent)

                    // Re-set click handler for mic button
                    val micIntent = Intent(context, WidgetVoiceReceiver::class.java).apply {
                        action = WidgetVoiceReceiver.ACTION_TOGGLE_VOICE
                    }
                    val micPendingIntent = PendingIntent.getBroadcast(
                        context, 2, micIntent,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )
                    views.setOnClickPendingIntent(R.id.widget_mic_btn, micPendingIntent)

                    // Re-set click handlers for shortcut buttons
                    setupShortcutButtons(context, views)

                    // Apply unread music note indicator
                    applyUnreadNote(views)

                    mgr.updateAppWidget(id, views)
                }
                Log.e(TAG, "Idle image set for ${ids.size} widget(s)")
            } catch (e: Exception) {
                Log.e(TAG, "Error setting idle image", e)
            }
        }

        // ==================== Cleanup ====================

        /**
         * Stop the current animation (if running) without stopping the cycle.
         */
        private fun stopCurrentAnimation() {
            frameRunnable?.let { handler.removeCallbacks(it) }
            frameRunnable = null
            animDrawable?.stop()
            animDrawable = null
            frameBitmap?.recycle()
            frameBitmap = null
            frameCanvas = null
        }

        /**
         * Stop everything: animation, cycle, and release all resources.
         */
        fun stopAll() {
            generation.incrementAndGet()
            idleTriggerRunnable?.let { handler.removeCallbacks(it) }
            idleTriggerRunnable = null
            stopCurrentAnimation()
            isCycleRunning = false
            isAnimating = false
            blinkCount = 0
            cachedWidgetIds = intArrayOf()
            Log.e(TAG, "All stopped and resources released")
        }

        // Keep backward compatibility for PetFloatingService
        fun stopAnimationLoop() = stopAll()

        /**
         * Refresh the unread music note indicator on all widgets.
         * Called by ChatNotificationHelper when unread state changes.
         */
        fun refreshUnreadNote(context: Context) {
            try {
                val mgr = AppWidgetManager.getInstance(context)
                val ids = getWidgetIds(context)
                val hasUnread = ChatNotificationHelper.hasUnread()
                val visibility = if (hasUnread) android.view.View.VISIBLE else android.view.View.GONE

                for (id in ids) {
                    val views = RemoteViews(context.packageName, R.layout.widget_webp)
                    views.setViewVisibility(R.id.widget_unread_note, visibility)
                    mgr.partiallyUpdateAppWidget(id, views)
                }
                Log.e(TAG, "Unread note refreshed: hasUnread=$hasUnread for ${ids.size} widget(s)")
            } catch (e: Exception) {
                Log.e(TAG, "Error refreshing unread note", e)
            }
        }

        /**
         * Apply the unread music note visibility to the given RemoteViews.
         */
        private fun applyUnreadNote(views: RemoteViews) {
            val hasUnread = ChatNotificationHelper.hasUnread()
            val visibility = if (hasUnread) android.view.View.VISIBLE else android.view.View.GONE
            views.setViewVisibility(R.id.widget_unread_note, visibility)
        }

        /**
         * Set up click handlers for the three shortcut buttons on the widget.
         * Each button launches MainActivity with a specific widget_action extra.
         */
        private fun setupShortcutButtons(context: Context, views: RemoteViews) {
            // "我的云盘" -> open Kasumi (cloud drive manager) chat
            val kasumiIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(MainActivity.EXTRA_WIDGET_ACTION, MainActivity.ACTION_OPEN_KASUMI)
            }
            val kasumiPending = PendingIntent.getActivity(
                context, 10, kasumiIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_btn_cloud, kasumiPending)

            // "天气查询" -> trigger weather push in background (no need to open app)
            val weatherIntent = Intent(context, WidgetWeatherReceiver::class.java).apply {
                action = WidgetWeatherReceiver.ACTION_WEATHER_PUSH
            }
            val weatherPending = PendingIntent.getBroadcast(
                context, 11, weatherIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_btn_weather, weatherPending)

            // "大家一起聊！" -> open group chat
            val groupChatIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(MainActivity.EXTRA_WIDGET_ACTION, MainActivity.ACTION_GROUP_CHAT)
            }
            val groupChatPending = PendingIntent.getActivity(
                context, 12, groupChatIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_btn_group_chat, groupChatPending)
        }
    }
}
