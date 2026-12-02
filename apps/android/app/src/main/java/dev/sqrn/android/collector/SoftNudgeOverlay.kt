package dev.sqrn.android.collector

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.CountDownTimer
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import dev.sqrn.android.data.model.Language
import dev.sqrn.android.data.repo.SqrnRepository
import dev.sqrn.android.engine.RuleDecision
import kotlin.math.ceil
import kotlin.math.min
import kotlin.math.roundToInt

object SoftNudgeOverlay {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val stateLock = Any()

    private var overlayView: View? = null
    private var activeTimer: CountDownTimer? = null
    private var activePackageName: String? = null
    private var windowManagerRef: WindowManager? = null

    fun isShowing(): Boolean = synchronized(stateLock) {
        overlayView != null
    }

    fun isShowingFor(packageName: String): Boolean = synchronized(stateLock) {
        overlayView != null && activePackageName == packageName
    }

    fun show(
        context: Context,
        packageName: String,
        appLabel: String,
        decision: RuleDecision.SoftNudge,
        language: Language = Language.EN,
    ) {
        val appContext = context.applicationContext
        if (!Settings.canDrawOverlays(appContext)) return

        synchronized(stateLock) {
            if (overlayView != null && activePackageName == packageName) {
                return
            }
        }

        val repo = SqrnRepository.getInstance(appContext)
        val density = appContext.resources.displayMetrics.density.coerceAtLeast(1f)
        val iconPx = (52f * density).roundToInt().coerceAtLeast(48)
        val iconBitmap = runCatching {
            repo.appInfoCache.getAppIconBitmap(packageName, packageName, iconPx)
        }.getOrNull()

        mainHandler.post {
            showOnMain(
                appContext = appContext,
                packageName = packageName,
                appLabel = appLabel,
                iconBitmap = iconBitmap,
                decision = decision,
                language = language,
                repo = repo,
            )
        }
    }

    fun dismiss() {
        mainHandler.post {
            dismissOnMain()
        }
    }

    private fun showOnMain(
        appContext: Context,
        packageName: String,
        appLabel: String,
        iconBitmap: Bitmap?,
        decision: RuleDecision.SoftNudge,
        language: Language,
        repo: SqrnRepository,
    ) {
        if (!Settings.canDrawOverlays(appContext)) return

        synchronized(stateLock) {
            if (overlayView != null && activePackageName == packageName) {
                return
            }
        }
        dismissOnMain()

        val wm = appContext.getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return
        val density = appContext.resources.displayMetrics.density.coerceAtLeast(1f)
        fun dp(value: Float): Int = (value * density).roundToInt()

        val isRu = language == Language.RU
        val delaySec = decision.delaySec.coerceIn(3, 60)
        val snoozeMin = decision.snoozeMin.coerceAtLeast(1)

        val closeAction: () -> Unit = {
            dismissOnMain()
            if (!SqrnAccessibilityService.performHomeIfAvailable()) {
                FocusEnforcerService.goHomeFallback(appContext)
            }
        }

        // Full-screen translucent obsidian scrim
        val root = object : FrameLayout(appContext) {
            override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                if (event.keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) {
                    closeAction()
                    return true
                }
                return super.dispatchKeyEvent(event)
            }
        }.apply {
            setBackgroundColor(Color.argb(204, 6, 7, 11))
            isFocusable = true
            isFocusableInTouchMode = true
            isClickable = true
            setPadding(dp(24f), dp(32f), dp(24f), dp(32f))
        }

        // Smoked Obsidian Jewel card (#13151B, 24dp rounded corners + subtle border)
        val cardBg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 24f * density
            setColor(Color.parseColor("#13151B"))
            setStroke(dp(1f).coerceAtLeast(1), Color.argb(46, 255, 255, 255))
        }

        val card = LinearLayout(appContext).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = cardBg
            setPadding(dp(24f), dp(26f), dp(24f), dp(24f))
        }

        val maxCardWidth = min(
            dp(344f),
            appContext.resources.displayMetrics.widthPixels - dp(40f),
        ).coerceAtLeast(dp(260f))

        val cardParams = FrameLayout.LayoutParams(
            maxCardWidth,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.CENTER,
        )

        // App icon container
        val iconFrame = FrameLayout(appContext).apply {
            val lp = LinearLayout.LayoutParams(dp(56f), dp(56f))
            layoutParams = lp
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 16f * density
                setColor(Color.parseColor("#1E2230"))
                setStroke(dp(1f).coerceAtLeast(1), Color.argb(36, 255, 255, 255))
            }
            clipToOutline = true
        }
        if (iconBitmap != null) {
            val iconView = ImageView(appContext).apply {
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT,
                )
                scaleType = ImageView.ScaleType.CENTER_CROP
                setImageBitmap(iconBitmap)
                contentDescription = appLabel
            }
            iconFrame.addView(iconView)
        } else {
            val fallbackInitial = TextView(appContext).apply {
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT,
                )
                gravity = Gravity.CENTER
                text = appLabel.firstOrNull()?.uppercaseChar()?.toString() ?: "S"
                setTextColor(Color.parseColor("#F5F7FC"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            }
            iconFrame.addView(fallbackInitial)
        }
        card.addView(iconFrame)

        // Headline
        val titleView = TextView(appContext).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = dp(16f)
            }
            gravity = Gravity.CENTER
            text = if (isRu) "Пауза для осознанности" else "Take a brief pause"
            setTextColor(Color.parseColor("#F5F7FC"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 19f)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        card.addView(titleView)

        // Subtitle with app name + reason
        val reasonLine = decision.reason.takeIf { it.isNotBlank() }?.let { "$appLabel · $it" } ?: appLabel
        val subtitleView = TextView(appContext).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = dp(6f)
            }
            gravity = Gravity.CENTER
            text = reasonLine
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setTextColor(Color.parseColor("#9AA3B8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
        }
        card.addView(subtitleView)

        // Circular 10-second countdown ring
        val ringView = CountdownRingView(appContext).apply {
            layoutParams = LinearLayout.LayoutParams(dp(92f), dp(92f)).apply {
                topMargin = dp(20f)
                bottomMargin = dp(22f)
            }
            updateProgress(1f, delaySec.toString(), finished = false)
        }
        card.addView(ringView)

        // Primary 52dp button: Close <App>
        val closeBtnBg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 14f * density
            setColor(Color.parseColor("#7C6CF6"))
        }
        val closeButton = Button(appContext).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(52f),
            )
            minHeight = dp(52f)
            isAllCaps = false
            background = closeBtnBg
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(16f), 0, dp(16f), 0)
            text = if (isRu) "Закрыть $appLabel" else "Close $appLabel"
            setOnClickListener { closeAction() }
        }
        card.addView(closeButton)

        // Secondary 48dp button (12dp gap): Allow 10m (unlocked at 0s)
        val allowLockedBg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 14f * density
            setColor(Color.parseColor("#1A1E29"))
            setStroke(dp(1f).coerceAtLeast(1), Color.argb(32, 255, 255, 255))
        }
        val allowUnlockedBg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 14f * density
            setColor(Color.parseColor("#1D2230"))
            setStroke(dp(1f).coerceAtLeast(1), Color.argb(72, 255, 255, 255))
        }

        val allowButton = Button(appContext).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(48f),
            ).apply {
                topMargin = dp(12f)
            }
            minHeight = dp(48f)
            isAllCaps = false
            isEnabled = false
            alpha = 0.55f
            background = allowLockedBg
            setTextColor(Color.parseColor("#C7CEE0"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(16f), 0, dp(16f), 0)
            text = if (isRu) "Подождите ${delaySec}с..." else "Wait ${delaySec}s..."
            setOnClickListener {
                repo.snoozes.grantSnooze(decision.ruleId, System.currentTimeMillis(), snoozeMin)
                dismissOnMain()
            }
        }
        card.addView(allowButton)

        root.addView(card, cardParams)

        val windowParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.CENTER
        }

        val added = runCatching {
            wm.addView(root, windowParams)
            root.requestFocus()
        }.isSuccess

        if (!added) return

        val totalMs = delaySec * 1000L
        val timer = object : CountDownTimer(totalMs, 100L) {
            override fun onTick(millisUntilFinished: Long) {
                val secLeft = ceil(millisUntilFinished / 1000.0).toInt().coerceAtLeast(1)
                val progress = (millisUntilFinished.toFloat() / totalMs.toFloat()).coerceIn(0f, 1f)
                ringView.updateProgress(progress, secLeft.toString(), finished = false)
                allowButton.text = if (isRu) "Подождите ${secLeft}с..." else "Wait ${secLeft}s..."
            }

            override fun onFinish() {
                ringView.updateProgress(0f, "✓", finished = true)
                allowButton.isEnabled = true
                allowButton.alpha = 1f
                allowButton.background = allowUnlockedBg
                allowButton.setTextColor(Color.parseColor("#F5F7FC"))
                allowButton.text = if (isRu) "Ещё ${snoozeMin}м" else "Allow ${snoozeMin}m"
            }
        }

        synchronized(stateLock) {
            overlayView = root
            activeTimer = timer
            activePackageName = packageName
            windowManagerRef = wm
        }
        timer.start()
    }

    private fun dismissOnMain() {
        val viewToRemove: View?
        val wm: WindowManager?
        val timerToCancel: CountDownTimer?
        synchronized(stateLock) {
            viewToRemove = overlayView
            wm = windowManagerRef
            timerToCancel = activeTimer
            overlayView = null
            activeTimer = null
            activePackageName = null
            windowManagerRef = null
        }
        timerToCancel?.cancel()
        if (viewToRemove != null && wm != null) {
            runCatching { wm.removeViewImmediate(viewToRemove) }
        }
    }

    private class CountdownRingView(context: Context) : View(context) {
        private var progress: Float = 1f
        private var centerLabel: String = "10"
        private var isFinished: Boolean = false

        private val density = context.resources.displayMetrics.density.coerceAtLeast(1f)
        private val oval = RectF()

        private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 6f * density
            color = Color.parseColor("#242938")
        }

        private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 6f * density
            strokeCap = Paint.Cap.ROUND
            color = Color.parseColor("#7C6CF6")
        }

        private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#F5F7FC")
            textSize = 26f * density
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            fontFeatureSettings = "tnum"
            textAlign = Paint.Align.CENTER
        }

        fun updateProgress(progressFraction: Float, label: String, finished: Boolean) {
            progress = progressFraction.coerceIn(0f, 1f)
            centerLabel = label
            isFinished = finished
            arcPaint.color = if (finished) Color.parseColor("#34D399") else Color.parseColor("#7C6CF6")
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val inset = trackPaint.strokeWidth * 0.5f + 2f * density
            val size = min(width, height).toFloat()
            val left = (width - size) * 0.5f + inset
            val top = (height - size) * 0.5f + inset
            oval.set(left, top, left + size - inset * 2f, top + size - inset * 2f)

            canvas.drawOval(oval, trackPaint)
            if (isFinished) {
                canvas.drawArc(oval, -90f, 360f, false, arcPaint)
            } else if (progress > 0f) {
                canvas.drawArc(oval, -90f, 360f * progress, false, arcPaint)
            }

            val fm = textPaint.fontMetrics
            val baseline = height * 0.5f - (fm.ascent + fm.descent) * 0.5f
            canvas.drawText(centerLabel, width * 0.5f, baseline, textPaint)
        }
    }
}
