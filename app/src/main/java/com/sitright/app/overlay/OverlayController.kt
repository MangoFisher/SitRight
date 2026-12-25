package com.sitright.app.overlay

import com.sitright.app.pinKeyLabel
import com.sitright.app.tr

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextWatcher
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.WindowManager.LayoutParams
import android.view.animation.DecelerateInterpolator
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.ImageView
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.sitright.app.R
import com.sitright.app.data.PinManager
import com.sitright.app.model.OverlayKind
import com.sitright.app.model.OverlaySpec
import com.sitright.app.model.ViolationType

/**
 * 应用悬浮窗管理：软提醒 / 强制休息倒计时 / 时长锁（内嵌家长 PIN 数字键盘）/ 到期前横幅。
 * 所有阻塞类遮罩都是全屏、可消费触摸的 TYPE_APPLICATION_OVERLAY 窗口，只在受管应用前台时显示。
 */
class OverlayController(
    context: Context,
    private val pinManager: PinManager,
    private val listener: Listener,
) {

    interface Listener {
        fun onAddTime(minutes: Int)
        fun onUnlockToday()
    }

    private val appContext = context.applicationContext
    private val wm = appContext.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())

    private var currentKind: OverlayKind = OverlayKind.NONE
    private var rootView: View? = null

    private var softTitle: TextView? = null
    private var softShownType: ViolationType? = null
    private var restCountdown: TextView? = null
    private var restShownSecond: Long = -1L

    private var bannerView: View? = null
    private var bannerBody: TextView? = null
    private val bannerHide = Runnable { animateBannerOut() }

    // ---------- 对外接口 ----------

    fun showOverlay(spec: OverlaySpec) {
        if (spec.kind == OverlayKind.NONE) {
            detachOverlay()
            return
        }
        if (spec.kind != currentKind) {
            detachOverlay()
            val view = when (spec.kind) {
                OverlayKind.SOFT_REMINDER -> buildSoftView()
                OverlayKind.FORCED_REST -> buildRestView()
                OverlayKind.TIME_LOCK -> buildTimeLockView()
                OverlayKind.NONE -> return
            }
            if (!attachOverlay(view)) return
            currentKind = spec.kind
            rootView = view
        }
        when (spec.kind) {
            OverlayKind.SOFT_REMINDER -> {
                val type = spec.softType ?: ViolationType.TOO_CLOSE
                if (softShownType != type) {
                    softShownType = type
                    softTitle?.text = type.label
                }
            }
            OverlayKind.FORCED_REST -> {
                val sec = (spec.restRemainingMs + 999L) / 1000L
                if (sec != restShownSecond) {
                    restShownSecond = sec
                    restCountdown?.text = formatMmSs(spec.restRemainingMs)
                }
            }
            else -> Unit
        }
    }

    /**
     * 顶部通知样式横幅（类似手机消息通知）：App Logo + 标题 + 内容，从顶部滑入，
     * 展示数秒后自动滑出消失；不抢焦点、不拦截触摸。
     */
    fun showBanner(text: String) {
        mainHandler.removeCallbacks(bannerHide)
        val bodyText = if (text == tr("还剩 1 分钟", "1 minute left")) tr("观看时间还剩 1 分钟，记得让眼睛休息一下", "1 minute of watch time left. Remember to rest your eyes") else text
        if (bannerView == null) {
            val built = buildBannerView(bodyText)
            val screenW = appContext.resources.displayMetrics.widthPixels
            val width = minOf(screenW - dp(28), dp(460))
            val params = LayoutParams(
                width,
                LayoutParams.WRAP_CONTENT,
                LayoutParams.TYPE_APPLICATION_OVERLAY,
                LayoutParams.FLAG_NOT_FOCUSABLE or LayoutParams.FLAG_NOT_TOUCHABLE or LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT,
            ).apply {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                y = statusBarHeight() + dp(8)
            }
            built.first.translationY = -dp(150).toFloat()
            built.first.alpha = 0f
            try {
                wm.addView(built.first, params)
                bannerView = built.first
                bannerBody = built.second
                built.first.animate()
                    .translationY(0f)
                    .alpha(1f)
                    .setDuration(280)
                    .setInterpolator(DecelerateInterpolator())
                    .start()
            } catch (_: Throwable) {
                return
            }
        } else {
            bannerBody?.text = bodyText
            bannerView?.let { v ->
                if (v.translationY != 0f || v.alpha < 1f) {
                    v.animate().translationY(0f).alpha(1f).setDuration(180).start()
                }
            }
        }
        mainHandler.postDelayed(bannerHide, BANNER_DURATION_MS)
    }

    private fun buildBannerView(bodyText: String): Pair<View, TextView> {
        val card = LinearLayout(appContext).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(12), dp(16), dp(12))
            background = roundBg(0xF21A2433.toInt(), 22f, 0xFF33455C.toInt(), 1f)
            elevation = dp(12).toFloat()
        }
        val icon = ImageView(appContext).apply {
            setImageResource(R.drawable.ic_logo_mark)
            scaleType = ImageView.ScaleType.FIT_CENTER
            setPadding(dp(4), dp(4), dp(4), dp(4))
            background = roundBg(Color.WHITE, 12f)
        }
        card.addView(icon, LinearLayout.LayoutParams(dp(42), dp(42)))
        val col = LinearLayout(appContext).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), 0, 0, 0)
        }
        val title = TextView(appContext).apply {
            text = tr("SitRight · 观看时间提醒", "SitRight · Screen time reminder")
            textSize = 12f
            setTextColor(0xFF93C5FD.toInt())
            typeface = Typeface.DEFAULT_BOLD
        }
        val body = TextView(appContext).apply {
            text = bodyText
            textSize = 15f
            setTextColor(Color.WHITE)
            setPadding(0, dp(3), 0, 0)
            maxLines = 2
        }
        col.addView(title)
        col.addView(body)
        card.addView(col, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        return card to body
    }

    private fun animateBannerOut() {
        mainHandler.removeCallbacks(bannerHide)
        val v = bannerView
        bannerView = null
        bannerBody = null
        if (v == null) return
        v.animate()
            .translationY(-dp(130).toFloat())
            .alpha(0f)
            .setDuration(220)
            .withEndAction { runCatching { wm.removeViewImmediate(v) } }
            .start()
    }

    private fun statusBarHeight(): Int {
        val id = appContext.resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (id > 0) appContext.resources.getDimensionPixelSize(id) else dp(28)
    }

    /** 移除全部悬浮窗（服务停止 / 销毁时调用）。 */
    fun removeAll() {
        detachOverlay()
        detachBanner()
    }

    // ---------- 窗口挂载 ----------

    private fun attachOverlay(view: View): Boolean {
        val params = LayoutParams(
            LayoutParams.MATCH_PARENT,
            LayoutParams.MATCH_PARENT,
            LayoutParams.TYPE_APPLICATION_OVERLAY,
            LayoutParams.FLAG_LAYOUT_IN_SCREEN or LayoutParams.FLAG_LAYOUT_NO_LIMITS or LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                layoutInDisplayCutoutMode = LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            } else {
                @Suppress("DEPRECATION")
                layoutInDisplayCutoutMode = LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        return try {
            wm.addView(view, params)
            true
        } catch (_: Throwable) {
            false
        }
    }

    private fun detachOverlay() {
        hideIme()
        val v = rootView
        rootView = null
        addTimeInput = null
        addTimeError = null
        currentKind = OverlayKind.NONE
        softTitle = null
        softShownType = null
        restCountdown = null
        restShownSecond = -1L
        if (v != null) {
            runCatching { wm.removeViewImmediate(v) }
        }
    }

    private fun detachBanner() {
        mainHandler.removeCallbacks(bannerHide)
        val v = bannerView
        bannerView = null
        bannerBody = null
        if (v != null) {
            v.animate().cancel()
            runCatching { wm.removeViewImmediate(v) }
        }
    }

    // ---------- 软提醒 ----------

    private fun buildSoftView(): View {
        val root = FrameLayout(appContext).apply {
            setBackgroundColor(0x88000000.toInt())
            isClickable = true
            isFocusable = true
        }
        val card = LinearLayout(appContext).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(16), dp(28), dp(16), dp(28))
            background = roundBg(0xEE1B2029.toInt(), 28f, 0x33FFFFFF, 1f)
        }
        val title = textView("", 34f, Color.WHITE, bold = true)
        title.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        val sub = textView(tr("坐好后遮罩会自动消失", "The overlay disappears once posture is corrected"), 17f, 0xFFB8C4D0.toInt())
        sub.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(14)
        }
        card.addView(title)
        card.addView(sub)
        val lp = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER_VERTICAL).apply {
            marginStart = dp(20)
            marginEnd = dp(20)
        }
        root.addView(card, lp)
        softTitle = title
        softShownType = null
        return root
    }

    // ---------- 强制休息 ----------

    private fun buildRestView(): View {
        val root = FrameLayout(appContext).apply {
            setBackgroundColor(0xFA101418.toInt())
            isClickable = true
            isFocusable = true
        }
        val col = LinearLayout(appContext).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(24), dp(24), dp(24), dp(24))
        }
        val t1 = textView(tr("休息一下", "Take a rest"), 40f, Color.WHITE, bold = true)
        t1.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        val t2 = textView(tr("眼睛看看远处，放松一下", "Look into the distance and relax your eyes"), 20f, 0xFFB8C4D0.toInt())
        t2.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12) }
        val countdown = textView("05:00", 68f, 0xFF8BD5FF.toInt(), bold = true)
        countdown.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(28)
            bottomMargin = dp(20)
        }
        val t3 = textView(tr("休息期间暂停观看计时", "Watch time is paused during the rest"), 15f, 0xFF8A97A6.toInt())
        t3.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        col.addView(t1)
        col.addView(t2)
        col.addView(countdown)
        col.addView(t3)
        root.addView(col, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER_VERTICAL))
        restCountdown = countdown
        restShownSecond = -1L
        return root
    }

    // ---------- 时长锁（含 PIN 数字键盘） ----------

    private var lockPanel: LinearLayout? = null
    private var pinPanel: LinearLayout? = null
    private var actionPanel: LinearLayout? = null
    private var addTimeInput: EditText? = null
    private var addTimeError: TextView? = null
    private var pinDots: TextView? = null
    private var pinError: TextView? = null
    private val pinInput = StringBuilder()

    private fun buildTimeLockView(): View {
        val root = FrameLayout(appContext).apply {
            setBackgroundColor(0xFF0E1116.toInt())
            isClickable = true
            isFocusable = true
        }
        val fullWidthLp = { topMargin: Int ->
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                this.topMargin = dp(topMargin)
            }
        }

        // 1) 锁定主面板
        val lock = LinearLayout(appContext).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(24), dp(24), dp(24), dp(24))
        }
        lock.addView(textView(tr("今天的观看时间已用完", "Today's screen time is used up"), 30f, Color.WHITE, bold = true).apply {
            layoutParams = fullWidthLp(0)
        })
        lock.addView(textView(tr("已自动静音 · 请找家长输入密码解锁", "Sound muted · Ask your parent to unlock with the PIN"), 18f, 0xFFB8C4D0.toInt()).apply {
            layoutParams = fullWidthLp(16)
        })
        val unlockBtn = tapButton(tr("家长解锁", "Parent unlock"), 0xFF2563EB.toInt(), Color.WHITE, bold = true)
        unlockBtn.layoutParams = LinearLayout.LayoutParams(dp(220), dp(56)).apply { topMargin = dp(32) }
        unlockBtn.setOnClickListener { showPinPanel() }
        lock.addView(unlockBtn)

        // 2) PIN 验证面板
        val pin = LinearLayout(appContext).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(24), dp(24), dp(24), dp(24))
            visibility = View.GONE
        }
        pin.addView(textView(tr("家长验证", "Parent verification"), 24f, Color.WHITE, bold = true).apply {
            layoutParams = fullWidthLp(0)
        })
        val dots = textView("", 30f, Color.WHITE, bold = true)
        dots.layoutParams = fullWidthLp(18)
        pin.addView(dots)
        val err = textView("", 14f, 0xFFFF6B6B.toInt())
        err.layoutParams = fullWidthLp(6)
        pin.addView(err)
        pin.addView(buildKeypad().apply {
            layoutParams = fullWidthLp(8)
        })
        val cancel = tapButton(tr("取消", "Cancel"), 0xFF2A303B.toInt(), 0xFFE5E7EB.toInt(), bold = false)
        cancel.layoutParams = LinearLayout.LayoutParams(dp(180), dp(46)).apply { topMargin = dp(10) }
        cancel.setOnClickListener { showLockPanel() }
        pin.addView(cancel)

        // 3) 解锁后的操作面板
        val action = LinearLayout(appContext).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(24), dp(24), dp(24), dp(24))
            visibility = View.GONE
        }
        action.addView(textView(tr("密码正确", "PIN correct"), 24f, Color.WHITE, bold = true).apply {
            layoutParams = fullWidthLp(0)
        })
        action.addView(textView(tr("输入要加时的分钟数（1–60）", "Enter minutes to add (1–60)"), 16f, 0xFFB8C4D0.toInt()).apply {
            layoutParams = fullWidthLp(10)
        })
        val inputRow = LinearLayout(appContext).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutParams = fullWidthLp(18)
        }
        val et = EditText(appContext).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            filters = arrayOf(InputFilter.LengthFilter(2))
            setText(DEFAULT_ADD_MINUTES.toString())
            setSelection(text.length)
            textSize = 24f
            setTextColor(Color.WHITE)
            setHintTextColor(0xFF8A97A6.toInt())
            gravity = Gravity.CENTER
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_DONE
            setPadding(dp(8), dp(4), dp(8), dp(4))
            background = roundBg(0xFF232A36.toInt(), 12f, 0xFF4B5563.toInt(), 1.5f)
        }
        val etLp = LinearLayout.LayoutParams(dp(120), dp(54))
        inputRow.addView(et, etLp)
        inputRow.addView(textView(tr("分钟", "min"), 20f, Color.WHITE, bold = false).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                marginStart = dp(10)
            }
        })
        action.addView(inputRow)
        val addErr = textView("", 14f, 0xFFFF6B6B.toInt())
        addErr.layoutParams = fullWidthLp(6)
        action.addView(addErr)

        val confirmAdd = {
            val minutes = et.text?.toString()?.trim()?.toIntOrNull()
            if (minutes == null || minutes < MIN_ADD_MINUTES || minutes > MAX_ADD_MINUTES) {
                addErr.text = tr("请输入 %d–%d 之间的整数分钟数", "Enter a whole number of minutes between %d and %d", MIN_ADD_MINUTES, MAX_ADD_MINUTES)
                false
            } else {
                addErr.text = ""
                listener.onAddTime(minutes)
                showLockPanel()
                true
            }
        }
        et.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                addErr.text = ""
            }
        })
        et.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) confirmAdd() else false
        }
        val addConfirm = tapButton(tr("确认加时", "Add time"), 0xFF2563EB.toInt(), Color.WHITE, bold = true)
        addConfirm.layoutParams = LinearLayout.LayoutParams(dp(300), dp(54)).apply { topMargin = dp(14) }
        addConfirm.setOnClickListener { confirmAdd() }

        val unlockToday = tapButton(tr("解除今日限制（今日不再锁定）", "Unlock today (no more lock today)"), 0xFF374151.toInt(), 0xFFF3F4F6.toInt(), bold = false)
        unlockToday.layoutParams = LinearLayout.LayoutParams(dp(300), dp(54)).apply { topMargin = dp(12) }
        unlockToday.setOnClickListener {
            listener.onUnlockToday()
            showLockPanel()
        }
        val backToLock = tapButton(tr("返回", "Back"), 0xFF2A303B.toInt(), 0xFFE5E7EB.toInt(), bold = false)
        backToLock.layoutParams = LinearLayout.LayoutParams(dp(180), dp(44)).apply { topMargin = dp(12) }
        backToLock.setOnClickListener { showLockPanel() }

        action.addView(addConfirm)
        action.addView(unlockToday)
        action.addView(backToLock)

        val panelLp = {
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER_VERTICAL)
        }
        root.addView(lock, panelLp())
        root.addView(pin, panelLp())
        root.addView(action, panelLp())

        lockPanel = lock
        pinPanel = pin
        actionPanel = action
        addTimeInput = et
        addTimeError = addErr
        pinDots = dots
        pinError = err
        showLockPanel()
        return root
    }

    private fun buildKeypad(): View {
        val grid = LinearLayout(appContext).apply { orientation = LinearLayout.VERTICAL }
        val rows = listOf(
            listOf("1", "2", "3"),
            listOf("4", "5", "6"),
            listOf("7", "8", "9"),
            listOf("清空", "0", "删除"),
        )
        for (row in rows) {
            val rowView = LinearLayout(appContext).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            }
            for (label in row) {
                val isDigit = label.length == 1
                val key = tapButton(
                    pinKeyLabel(label),
                    0xFF232A36.toInt(),
                    0xFFF3F4F6.toInt(),
                    bold = isDigit,
                )
                key.textSize = if (isDigit) 24f else 16f
                val lp = LinearLayout.LayoutParams(0, dp(60), 1f).apply {
                    marginStart = dp(5)
                    marginEnd = dp(5)
                    topMargin = dp(6)
                    bottomMargin = dp(6)
                }
                key.layoutParams = lp
                key.setOnClickListener { onKey(label) }
                rowView.addView(key)
            }
            grid.addView(rowView)
        }
        return grid
    }

    private fun onKey(label: String) {
        when (label) {
            "清空" -> pinInput.setLength(0)
            "删除" -> if (pinInput.isNotEmpty()) pinInput.setLength(pinInput.length - 1)
            else -> if (pinInput.length < PIN_LENGTH) pinInput.append(label)
        }
        pinError?.text = ""
        updateDots()
        if (pinInput.length == PIN_LENGTH) {
            val ok = pinManager.verify(pinInput.toString())
            pinInput.setLength(0)
            if (ok) {
                updateDots()
                showActionPanel()
            } else {
                updateDots()
                pinError?.text = tr("密码不对，请再试一次", "Wrong PIN. Please try again")
            }
        }
    }

    private fun updateDots() {
        val n = pinInput.length
        pinDots?.text = buildString {
            for (i in 0 until PIN_LENGTH) {
                if (i > 0) append(' ')
                append(if (i < n) '●' else '○')
            }
        }
    }

    private fun hideIme() {
        val et = addTimeInput ?: return
        runCatching {
            val imm = appContext.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.hideSoftInputFromWindow(et.windowToken, 0)
        }
    }

    private fun showLockPanel() {
        hideIme()
        pinInput.setLength(0)
        pinError?.text = ""
        addTimeError?.text = ""
        updateDots()
        lockPanel?.visibility = View.VISIBLE
        pinPanel?.visibility = View.GONE
        actionPanel?.visibility = View.GONE
    }

    private fun showPinPanel() {
        hideIme()
        pinInput.setLength(0)
        pinError?.text = ""
        updateDots()
        lockPanel?.visibility = View.GONE
        pinPanel?.visibility = View.VISIBLE
        actionPanel?.visibility = View.GONE
    }

    private fun showActionPanel() {
        lockPanel?.visibility = View.GONE
        pinPanel?.visibility = View.GONE
        actionPanel?.visibility = View.VISIBLE
        val et = addTimeInput
        addTimeError?.text = ""
        if (et != null) {
            et.setText(DEFAULT_ADD_MINUTES.toString())
            et.setSelection(et.text.length)
            et.post {
                et.requestFocus()
                runCatching {
                    val imm = appContext.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                    imm?.showSoftInput(et, InputMethodManager.SHOW_IMPLICIT)
                }
            }
        }
    }

    // ---------- 小工具 ----------

    private fun textView(text: String, sizeSp: Float, color: Int, bold: Boolean = false): TextView =
        TextView(appContext).apply {
            this.text = text
            textSize = sizeSp
            setTextColor(color)
            gravity = Gravity.CENTER
            if (bold) typeface = Typeface.DEFAULT_BOLD
        }

    private fun tapButton(label: String, bgColor: Int, textColor: Int, bold: Boolean): TextView =
        TextView(appContext).apply {
            text = label
            textSize = 17f
            setTextColor(textColor)
            gravity = Gravity.CENTER
            if (bold) typeface = Typeface.DEFAULT_BOLD
            background = roundBg(bgColor, 14f)
            isClickable = true
            isFocusable = true
        }

    private fun roundBg(color: Int, radiusDp: Float, strokeColor: Int? = null, strokeDp: Float = 0f): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            setColor(color)
            cornerRadius = dp(radiusDp.toInt()).toFloat()
            if (strokeColor != null) setStroke(dp(strokeDp.toInt()).coerceAtLeast(1), strokeColor)
        }

    private fun dp(v: Int): Int = (v * appContext.resources.displayMetrics.density + 0.5f).toInt()

    private fun formatMmSs(ms: Long): String {
        val totalSec = ((ms + 999L) / 1000L).coerceAtLeast(0L)
        val m = totalSec / 60
        val s = totalSec % 60
        return "%02d:%02d".format(m, s)
    }

    companion object {
        private const val PIN_LENGTH = 6
        private const val BANNER_DURATION_MS = 5_000L
        private const val DEFAULT_ADD_MINUTES = 5
        private const val MIN_ADD_MINUTES = 1
        private const val MAX_ADD_MINUTES = 60
    }
}