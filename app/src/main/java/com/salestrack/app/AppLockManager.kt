package com.salestrack.app

import android.animation.ObjectAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import org.json.JSONObject
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * Native app lock overlay supporting a 4-digit PIN (always required as fallback)
 * and optional fingerprint / biometric unlock.
 */
class AppLockManager(private val activity: AppCompatActivity) {

    private var overlayView: FrameLayout? = null
    private var dotViews: List<View> = emptyList()
    private var errorView: TextView? = null
    private var enteredPin = StringBuilder()
    private var isLocked = false
    private var suppressNextLock = false
    private var backgroundedAt = 0L
    private var lastBiometricAttemptAt = 0L
    private var darkMode = false

    private fun prefs() = activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isEnabled(): Boolean = prefs().getBoolean(KEY_ENABLED, false) && prefs().getString(KEY_HASH, "").orEmpty().isNotEmpty()
    fun isBiometricEnabled(): Boolean = prefs().getBoolean(KEY_BIOMETRIC, true)

    fun canUseBiometric(): Boolean {
        val mgr = BiometricManager.from(activity)
        val res = mgr.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.BIOMETRIC_WEAK)
        return res == BiometricManager.BIOMETRIC_SUCCESS
    }

    fun getStatusJson(): String {
        return JSONObject()
            .put("enabled", isEnabled())
            .put("biometricEnabled", isBiometricEnabled())
            .put("biometricAvailable", canUseBiometric())
            .toString()
    }

    fun setupPin(pin: String): Boolean {
        if (!pin.matches(Regex("^\\d{4}$"))) return false
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
        val hash = hashPin(salt, pin)
        val bio = canUseBiometric()
        prefs().edit()
            .putBoolean(KEY_ENABLED, true)
            .putString(KEY_SALT, salt)
            .putString(KEY_HASH, hash)
            .putBoolean(KEY_BIOMETRIC, bio)
            .apply()
        applyWindowSecurity()
        return true
    }

    fun verifyPin(pin: String): Boolean {
        val salt = prefs().getString(KEY_SALT, "") ?: ""
        val expected = prefs().getString(KEY_HASH, "") ?: ""
        if (salt.isEmpty() || expected.isEmpty()) return false
        return hashPin(salt, pin) == expected
    }

    fun changePin(oldPin: String, newPin: String): Boolean {
        if (!verifyPin(oldPin)) return false
        if (!newPin.matches(Regex("^\\d{4}$"))) return false
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
        val hash = hashPin(salt, newPin)
        prefs().edit()
            .putString(KEY_SALT, salt)
            .putString(KEY_HASH, hash)
            .apply()
        return true
    }

    fun disableLock(pin: String): Boolean {
        if (isEnabled() && !verifyPin(pin)) return false
        prefs().edit()
            .putBoolean(KEY_ENABLED, false)
            .remove(KEY_SALT)
            .remove(KEY_HASH)
            .apply()
        unlock()
        applyWindowSecurity()
        return true
    }

    fun setBiometricEnabled(enabled: Boolean) {
        prefs().edit().putBoolean(KEY_BIOMETRIC, enabled).apply()
    }

    fun setTheme(isDark: Boolean) {
        darkMode = isDark
        if (isLocked) {
            val parent = overlayView?.parent as? FrameLayout
            if (parent != null) {
                parent.removeView(overlayView)
                overlayView = null
                attachOverlay(parent)
            }
        }
    }

    fun suppressNextAutoLock() {
        suppressNextLock = true
    }

    fun applyWindowSecurity() {
        activity.runOnUiThread {
            if (isEnabled()) {
                activity.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            } else {
                activity.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
        }
    }

    fun onAppStart(root: FrameLayout, coldStart: Boolean) {
        applyWindowSecurity()
        if (!isEnabled()) return
        if (suppressNextLock) {
            suppressNextLock = false
            backgroundedAt = 0L
            return
        }
        val elapsed = if (backgroundedAt > 0L) System.currentTimeMillis() - backgroundedAt else 0L
        backgroundedAt = 0L
        if (coldStart || elapsed > LOCK_GRACE_MS || isLocked) {
            lock(root)
        }
    }

    fun onAppStop() {
        if (isEnabled()) {
            backgroundedAt = System.currentTimeMillis()
        }
    }

    fun lock(root: FrameLayout) {
        if (!isEnabled()) return
        isLocked = true
        enteredPin.setLength(0)
        activity.runOnUiThread {
            attachOverlay(root)
            updateDots(error = false)
            errorView?.text = ""
            if (isBiometricEnabled() && canUseBiometric() && System.currentTimeMillis() - lastBiometricAttemptAt > 1500L) {
                lastBiometricAttemptAt = System.currentTimeMillis()
                promptBiometric()
            }
        }
    }

    private fun unlock() {
        isLocked = false
        enteredPin.setLength(0)
        activity.runOnUiThread {
            val ov = overlayView ?: return@runOnUiThread
            overlayView = null
            ov.animate()
                .alpha(0f)
                .scaleX(1.03f)
                .scaleY(1.03f)
                .setDuration(200L)
                .withEndAction {
                    (ov.parent as? ViewGroup)?.removeView(ov)
                }
                .start()
        }
    }

    fun isCurrentlyLocked(): Boolean = isLocked

    private fun attachOverlay(root: FrameLayout) {
        if (overlayView != null) {
            overlayView?.alpha = 1f
            overlayView?.scaleX = 1f
            overlayView?.scaleY = 1f
            overlayView?.visibility = View.VISIBLE
            overlayView?.bringToFront()
            return
        }
        val bg = if (darkMode) Color.parseColor("#080E1A") else Color.parseColor("#F3F6F9")
        val card = if (darkMode) Color.parseColor("#111A2B") else Color.parseColor("#FFFFFF")
        val textCol = if (darkMode) Color.parseColor("#F1F5F9") else Color.parseColor("#0C1424")
        val mutedCol = if (darkMode) Color.parseColor("#8EA0B8") else Color.parseColor("#64748B")
        val brand = if (darkMode) Color.parseColor("#2DD4BF") else Color.parseColor("#0D7A70")
        val border = if (darkMode) Color.parseColor("#223047") else Color.parseColor("#DDE5EE")
        val rippleCol = if (darkMode) Color.parseColor("#332DD4BF") else Color.parseColor("#220D7A70")

        val container = FrameLayout(activity).apply {
            setBackgroundColor(bg)
            isClickable = true
            isFocusable = true
            alpha = 0f
        }

        val col = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            val pad = dp(24)
            setPadding(pad, pad, pad, pad)
        }

        val badge = TextView(activity).apply {
            text = "ST"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            elevation = dp(6).toFloat()
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.parseColor("#0D7A70"), Color.parseColor("#14B8A6"))
            ).apply {
                cornerRadius = dp(18).toFloat()
            }
        }
        col.addView(badge, LinearLayout.LayoutParams(dp(60), dp(60)).apply {
            bottomMargin = dp(18)
        })

        val title = TextView(activity).apply {
            text = "SalesTrack Locked"
            setTextColor(textCol)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 21f)
            typeface = Typeface.DEFAULT_BOLD
            letterSpacing = -0.02f
            gravity = Gravity.CENTER
        }
        col.addView(title)

        val sub = TextView(activity).apply {
            text = "Enter your 4-digit PIN to continue"
            setTextColor(mutedCol)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            gravity = Gravity.CENTER
        }
        col.addView(sub, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(4); bottomMargin = dp(22) })

        val dotsRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            tag = "dotsRow"
        }
        val dots = ArrayList<View>()
        for (i in 0 until 4) {
            val dot = View(activity)
            val lp = LinearLayout.LayoutParams(dp(15), dp(15)).apply {
                leftMargin = dp(11)
                rightMargin = dp(11)
            }
            dotsRow.addView(dot, lp)
            dots.add(dot)
        }
        dotViews = dots
        col.addView(dotsRow)

        val err = TextView(activity).apply {
            text = ""
            setTextColor(Color.parseColor("#DC2626"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
        }
        errorView = err
        col.addView(err, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, dp(28)
        ).apply { topMargin = dp(12); bottomMargin = dp(10) })

        val grid = GridLayout(activity).apply {
            columnCount = 3
            rowCount = 4
            alignmentMode = GridLayout.ALIGN_BOUNDS
        }

        val showBio = isBiometricEnabled() && canUseBiometric()
        val keys = listOf(
            "1", "2", "3",
            "4", "5", "6",
            "7", "8", "9",
            if (showBio) "BIO" else "", "0", "DEL"
        )
        for (k in keys) {
            val btn = TextView(activity).apply {
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, if (k == "BIO") 13f else 23f)
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(if (k == "BIO") brand else textCol)
                text = when (k) {
                    "BIO" -> "FP"
                    "DEL" -> "⌫"
                    else -> k
                }
                if (k.isNotEmpty()) {
                    val shape = GradientDrawable().apply {
                        setColor(card)
                        setStroke(dp(1), border)
                        cornerRadius = dp(36).toFloat()
                    }
                    background = RippleDrawable(ColorStateList.valueOf(rippleCol), shape, shape)
                    elevation = if (darkMode) 0f else dp(2).toFloat()
                    isClickable = true
                    isFocusable = true
                    setOnClickListener {
                        when (k) {
                            "BIO" -> promptBiometric()
                            "DEL" -> {
                                if (enteredPin.isNotEmpty()) {
                                    enteredPin.deleteCharAt(enteredPin.length - 1)
                                    errorView?.text = ""
                                    updateDots(error = false)
                                }
                            }
                            else -> onDigit(k)
                        }
                    }
                }
            }
            val lp = GridLayout.LayoutParams().apply {
                width = dp(72)
                height = dp(72)
                setMargins(dp(8), dp(8), dp(8), dp(8))
            }
            grid.addView(btn, lp)
        }
        col.addView(grid)

        if (showBio) {
            val bioLink = TextView(activity).apply {
                text = "Use Fingerprint / Biometric"
                setTextColor(brand)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                typeface = Typeface.DEFAULT_BOLD
                setPadding(dp(18), dp(16), dp(18), dp(8))
                setOnClickListener { promptBiometric() }
            }
            col.addView(bioLink)
        }

        container.addView(col, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ))
        root.addView(container, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ))
        overlayView = container
        updateDots(error = false)
        container.animate().alpha(1f).setDuration(180L).start()
    }

    private fun onDigit(digit: String) {
        if (enteredPin.length >= 4) return
        enteredPin.append(digit)
        errorView?.text = ""
        updateDots(error = false, popIndex = enteredPin.length - 1)
        if (enteredPin.length == 4) {
            if (verifyPin(enteredPin.toString())) {
                unlock()
            } else {
                updateDots(error = true)
                errorView?.text = "Wrong PIN. Try again."
                overlayView?.findViewWithTag<View>("dotsRow")?.let { row ->
                    ObjectAnimator.ofFloat(row, "translationX", 0f, -18f, 18f, -12f, 12f, -6f, 6f, 0f).apply {
                        duration = 360L
                        start()
                    }
                }
                overlayView?.postDelayed({
                    enteredPin.setLength(0)
                    updateDots(error = false)
                }, 420L)
            }
        }
    }

    private fun updateDots(error: Boolean, popIndex: Int = -1) {
        val brand = if (darkMode) Color.parseColor("#2DD4BF") else Color.parseColor("#0D7A70")
        val muted = if (darkMode) Color.parseColor("#475569") else Color.parseColor("#94A3B8")
        val danger = Color.parseColor("#DC2626")
        dotViews.forEachIndexed { i, v ->
            val filled = i < enteredPin.length
            v.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                when {
                    error -> setColor(danger)
                    filled -> setColor(brand)
                    else -> {
                        setColor(Color.TRANSPARENT)
                        setStroke(dp(2), muted)
                    }
                }
            }
            if (i == popIndex) {
                v.scaleX = 0.6f
                v.scaleY = 0.6f
                v.animate()
                    .scaleX(1f)
                    .scaleY(1f)
                    .setDuration(220L)
                    .setInterpolator(OvershootInterpolator(2.2f))
                    .start()
            }
        }
    }

    private fun promptBiometric() {
        if (!canUseBiometric()) return
        val executor = ContextCompat.getMainExecutor(activity)
        val prompt = BiometricPrompt(activity, executor, object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                unlock()
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                // Keep PIN overlay visible so user can fall back to PIN
            }
        })
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Unlock SalesTrack")
            .setSubtitle("Verify your fingerprint or face")
            .setNegativeButtonText("Use PIN")
            .build()
        try {
            prompt.authenticate(info)
        } catch (_: Exception) {
            // fallback to PIN
        }
    }

    private fun hashPin(salt: String, pin: String): String {
        val md = MessageDigest.getInstance("SHA-256")
        val bytes = md.digest("$salt:$pin".toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }

    private fun dp(v: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), activity.resources.displayMetrics).toInt()

    companion object {
        private const val PREFS = "salestrack_app_lock"
        private const val KEY_ENABLED = "enabled"
        private const val KEY_SALT = "pin_salt"
        private const val KEY_HASH = "pin_hash"
        private const val KEY_BIOMETRIC = "biometric"
        private const val LOCK_GRACE_MS = 2500L

        fun isEnabled(ctx: Context): Boolean {
            val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            return p.getBoolean(KEY_ENABLED, false) && p.getString(KEY_HASH, "").orEmpty().isNotEmpty()
        }
    }
}
