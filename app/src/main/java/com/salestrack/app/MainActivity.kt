package com.salestrack.app

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.webkit.JavascriptInterface
import android.webkit.JsResult
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.webkit.WebViewAssetLoader
import org.json.JSONObject

class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private lateinit var rootView: FrameLayout
    private lateinit var appLock: AppLockManager
    private var filePathCallback: ValueCallback<Array<Uri>>? = null
    private var pendingExportContent: String? = null
    private var lastBackPress = 0L
    private var pendingTab: String? = null
    private var isColdStart = true

    private val notifPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (!granted) {
            Toast.makeText(
                this,
                "Notifications are off. Turn them on in phone Settings to get reminders.",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private val fileImportLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val uris = if (result.resultCode == RESULT_OK) {
            result.data?.data?.let { arrayOf(it) }
        } else {
            null
        }
        filePathCallback?.onReceiveValue(uris)
        filePathCallback = null
    }

    private val dealerImportLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode != RESULT_OK) return@registerForActivityResult
        val uri = result.data?.data ?: return@registerForActivityResult
        Thread {
            val json = ExcelCsvImporter.readRowsAsJson(applicationContext, uri)
            val quoted = JSONObject.quote(json)
            runOnUiThread {
                webView.evaluateJavascript(
                    "if(window.__onDealerRowsImported){window.__onDealerRowsImported($quoted);}",
                    null
                )
            }
        }.start()
    }

    private val quoteCalcLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        webView.evaluateJavascript(
            "if(window.__applyPendingNativeActions){window.__applyPendingNativeActions();}",
            null
        )
    }

    private val fileExportLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val content = pendingExportContent
        pendingExportContent = null
        if (result.resultCode == RESULT_OK && content != null) {
            result.data?.data?.let { uri ->
                try {
                    contentResolver.openOutputStream(uri)?.use { stream ->
                        stream.write(content.toByteArray(Charsets.UTF_8))
                    }
                    Toast.makeText(this, "Saved successfully", Toast.LENGTH_SHORT).show()
                } catch (e: Exception) {
                    Toast.makeText(this, "Save failed: ${e.localizedMessage}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        appLock = AppLockManager(this)
        webView = WebView(this)
        rootView = FrameLayout(this)
        rootView.addView(
            webView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        setContentView(rootView)

        val sysDark = (resources.configuration.uiMode and
            android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        applyBarTheme(sysDark)

        ViewCompat.setOnApplyWindowInsetsListener(rootView) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or
                    WindowInsetsCompat.Type.displayCutout() or
                    WindowInsetsCompat.Type.ime()
            )
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            WindowInsetsCompat.CONSUMED
        }

        val assetLoader = WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this))
            .build()

        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            javaScriptCanOpenWindowsAutomatically = true
            setSupportMultipleWindows(false)
            allowFileAccess = false
            allowContentAccess = false
        }

        webView.addJavascriptInterface(AndroidBridge(), "AndroidBridge")

        webView.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(
                view: WebView?,
                request: WebResourceRequest?
            ): WebResourceResponse? {
                return request?.url?.let { assetLoader.shouldInterceptRequest(it) }
            }

            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean {
                val uri = request?.url ?: return false
                if (uri.host == "appassets.androidplatform.net") {
                    return false
                }
                return try {
                    appLock.suppressNextAutoLock()
                    startActivity(Intent(Intent.ACTION_VIEW, uri))
                    true
                } catch (e: Exception) {
                    Toast.makeText(
                        this@MainActivity,
                        "No app found to open this link",
                        Toast.LENGTH_SHORT
                    ).show()
                    true
                }
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                val bridgePatchJs = """
                    (function() {
                      if (window.__androidPatched) return;
                      window.__androidPatched = true;

                      const origRevoke = URL.revokeObjectURL;
                      URL.revokeObjectURL = function(u) {
                        setTimeout(function() { origRevoke.call(URL, u); }, 3000);
                      };

                      const origClick = HTMLAnchorElement.prototype.click;
                      HTMLAnchorElement.prototype.click = function() {
                        const anchor = this;
                        if (anchor.download && anchor.href && anchor.href.startsWith('blob:')) {
                          const filename = anchor.download;
                          fetch(anchor.href)
                            .then(function(r) { return r.text(); })
                            .then(function(text) {
                              const lower = filename.toLowerCase();
                              const mime = lower.endsWith('.csv')
                                ? 'text/csv'
                                : (lower.endsWith('.json') ? 'application/json' : 'text/plain');
                              AndroidBridge.saveFile(filename, text, mime);
                            })
                            .catch(function() { origClick.call(anchor); });
                          return;
                        }
                        return origClick.call(anchor);
                      };

                      try {
                        if (navigator.clipboard && typeof navigator.clipboard.writeText === 'function') {
                          navigator.clipboard.writeText = function(text) {
                            AndroidBridge.copyText(String(text));
                            return Promise.resolve();
                          };
                        } else {
                          Object.defineProperty(navigator, 'clipboard', {
                            value: {
                              writeText: function(text) {
                                AndroidBridge.copyText(String(text));
                                return Promise.resolve();
                              }
                            },
                            configurable: true
                          });
                        }
                      } catch (e) {}
                    })();
                """.trimIndent()
                view?.evaluateJavascript(bridgePatchJs, null)
                view?.evaluateJavascript("if(window.__applyPendingNativeActions){window.__applyPendingNativeActions();}", null)
                this@MainActivity.applyPendingTab()
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onJsConfirm(view: WebView?, url: String?, message: String?, result: JsResult?): Boolean {
                AlertDialog.Builder(this@MainActivity)
                    .setMessage(message)
                    .setPositiveButton("OK") { _, _ -> result?.confirm() }
                    .setNegativeButton("Cancel") { _, _ -> result?.cancel() }
                    .setOnCancelListener { result?.cancel() }
                    .show()
                return true
            }

            override fun onJsAlert(view: WebView?, url: String?, message: String?, result: JsResult?): Boolean {
                AlertDialog.Builder(this@MainActivity)
                    .setMessage(message)
                    .setPositiveButton("OK") { _, _ -> result?.confirm() }
                    .setOnCancelListener { result?.confirm() }
                    .show()
                return true
            }

            override fun onShowFileChooser(
                view: WebView?,
                callback: ValueCallback<Array<Uri>>?,
                params: FileChooserParams?
            ): Boolean {
                filePathCallback?.onReceiveValue(null)
                filePathCallback = callback
                val accepts = params?.acceptTypes?.filter { !it.isNullOrBlank() }.orEmpty()
                val wantsCsvOrExcel = accepts.any {
                    it.contains("csv", true) || it.contains("excel", true) || it.contains("spreadsheet", true)
                }
                val mimeTypes = if (wantsCsvOrExcel) {
                    arrayOf(
                        "text/csv",
                        "text/comma-separated-values",
                        "text/tab-separated-values",
                        "text/plain",
                        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                        "application/vnd.ms-excel",
                        "application/octet-stream"
                    )
                } else {
                    arrayOf("application/json", "text/plain", "application/octet-stream")
                }
                val title = if (wantsCsvOrExcel) "Select CSV or Excel File" else "Select JSON Backup"
                val intent = Intent(Intent.ACTION_GET_CONTENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "*/*"
                    putExtra(Intent.EXTRA_MIME_TYPES, mimeTypes)
                }
                return try {
                    appLock.suppressNextAutoLock()
                    fileImportLauncher.launch(Intent.createChooser(intent, title))
                    true
                } catch (e: Exception) {
                    filePathCallback?.onReceiveValue(null)
                    filePathCallback = null
                    false
                }
            }
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (appLock.isCurrentlyLocked()) {
                    finish()
                    return
                }
                webView.evaluateJavascript(
                    "(function(){var m=document.getElementById('modalBackdrop');" +
                        "if(m&&m.classList.contains('open')){closeModal();return true;}return false;})()"
                ) { r ->
                    if (r == "true") return@evaluateJavascript
                    val now = System.currentTimeMillis()
                    if (now - lastBackPress < 2000) {
                        finish()
                    } else {
                        lastBackPress = now
                        Toast.makeText(this@MainActivity, "Press back again to exit", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        })

        ReminderScheduler.ensureChannel(this)
        DigestScheduler.scheduleNext(this)
        AutoBackupManager.scheduleNextWeekly(this)
        pendingTab = intent?.getStringExtra("open_tab")
        webView.loadUrl("https://appassets.androidplatform.net/assets/index.html")
    }

    override fun onStart() {
        super.onStart()
        appLock.onAppStart(rootView, isColdStart)
        isColdStart = false
    }

    override fun onResume() {
        super.onResume()
        webView.evaluateJavascript(
            "if(window.__applyPendingNativeActions){window.__applyPendingNativeActions();}",
            null
        )
        SalesTrackWidgetProvider.updateAll(applicationContext)
    }

    override fun onStop() {
        super.onStop()
        appLock.onAppStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        pendingTab = intent.getStringExtra("open_tab")
        applyPendingTab()
    }

    private fun applyPendingTab() {
        val tab = pendingTab ?: return
        pendingTab = null
        webView.evaluateJavascript("if(window.switchTab){switchTab('$tab')}", null)
    }

    private fun applyBarTheme(isDark: Boolean) {
        val bg = if (isDark) Color.parseColor("#0B1120") else Color.parseColor("#F1F5F9")
        rootView.setBackgroundColor(bg)
        webView.setBackgroundColor(bg)
        window.decorView.setBackgroundColor(bg)
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.isAppearanceLightStatusBars = !isDark
        controller.isAppearanceLightNavigationBars = !isDark
        appLock.setTheme(isDark)
    }

    inner class AndroidBridge {
        @JavascriptInterface
        fun setReminders(json: String) {
            ReminderScheduler.replaceAll(applicationContext, json)
        }

        @JavascriptInterface
        fun syncNativeState(json: String) {
            AppStateStore.saveSnapshot(applicationContext, json)
            DigestScheduler.scheduleNext(applicationContext)
            SalesTrackWidgetProvider.updateAll(applicationContext)
        }

        @JavascriptInterface
        fun consumePendingActions(): String {
            return AppStateStore.consumePendingActions(applicationContext)
        }

        @JavascriptInterface
        fun refreshWidget() {
            SalesTrackWidgetProvider.updateAll(applicationContext)
        }

        @JavascriptInterface
        fun notificationsEnabled(): Boolean =
            NotificationManagerCompat.from(applicationContext).areNotificationsEnabled()

        @JavascriptInterface
        fun requestNotificationPermission() {
            runOnUiThread {
                if (Build.VERSION.SDK_INT >= 33 &&
                    ContextCompat.checkSelfPermission(
                        this@MainActivity, Manifest.permission.POST_NOTIFICATIONS
                    ) != PackageManager.PERMISSION_GRANTED
                ) {
                    notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else if (!NotificationManagerCompat.from(applicationContext).areNotificationsEnabled()) {
                    Toast.makeText(
                        this@MainActivity,
                        "Notifications are off. Turn them on in phone Settings to get reminders.",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }

        @JavascriptInterface
        fun testReminder() {
            ReminderScheduler.scheduleTest(applicationContext)
        }

        @JavascriptInterface
        fun testDigest() {
            DigestScheduler.showDigest(applicationContext, forceShow = true)
        }

        @JavascriptInterface
        fun setDigestSettings(enabled: Boolean, time: String) {
            AppStateStore.setDigestSettings(applicationContext, enabled, time)
            DigestScheduler.scheduleNext(applicationContext)
        }

        @JavascriptInterface
        fun getDigestSettings(): String {
            return JSONObject()
                .put("enabled", AppStateStore.isDigestEnabled(applicationContext))
                .put("time", AppStateStore.getDigestTime(applicationContext))
                .toString()
        }

        @JavascriptInterface
        fun openQuoteCalc(optionsJson: String) {
            runOnUiThread {
                val opts = try { JSONObject(optionsJson) } catch (_: Exception) { JSONObject() }
                val intent = Intent(this@MainActivity, QuoteCalcActivity::class.java).apply {
                    putExtra("open_screen", opts.optInt("openScreen", 2))
                    putExtra("prefill_dealer_name", opts.optString("prefillDealerName", ""))
                    putExtra("load_quote_id", opts.optString("loadQuoteId", ""))
                    putExtra("dealers_json", opts.optString("dealersJson", "[]"))
                    putExtra("linked_quote_ids_json", opts.optString("linkedQuoteIdsJson", "[]"))
                    putExtra("is_dark", opts.optBoolean("isDark", false))
                }
                appLock.suppressNextAutoLock()
                quoteCalcLauncher.launch(intent)
            }
        }

        @JavascriptInterface
        fun consumePendingQuotes(): String {
            return QuoteCalcBridge.consumePendingQuotes(applicationContext)
        }

        @JavascriptInterface
        fun getQuoteCalcBackup(): String {
            return QuoteCalcBridge.exportBackupJson(applicationContext)
        }

        @JavascriptInterface
        fun restoreQuoteCalcBackup(json: String): Boolean {
            return QuoteCalcBridge.importBackupJson(applicationContext, json)
        }

        @JavascriptInterface
        fun cacheBackup(json: String) {
            AutoBackupManager.cacheLatestBackup(applicationContext, json)
            AutoBackupManager.runIfDue(applicationContext, notifyUser = false)
            AutoBackupManager.scheduleNextWeekly(applicationContext)
        }

        @JavascriptInterface
        fun setAutoBackupEnabled(enabled: Boolean) {
            AppStateStore.setAutoBackupEnabled(applicationContext, enabled)
            AutoBackupManager.scheduleNextWeekly(applicationContext)
        }

        @JavascriptInterface
        fun getAutoBackupStatus(): String {
            return AutoBackupManager.getStatusJson(applicationContext)
        }

        @JavascriptInterface
        fun backupNow(json: String): String {
            AutoBackupManager.cacheLatestBackup(applicationContext, json)
            return AutoBackupManager.saveToDownloads(applicationContext, json).toString()
        }

        @JavascriptInterface
        fun shareBackup(json: String): Boolean {
            AutoBackupManager.cacheLatestBackup(applicationContext, json)
            var ok = false
            runOnUiThread {
                appLock.suppressNextAutoLock()
                ok = AutoBackupManager.shareLatestBackup(this@MainActivity, json)
                if (!ok) {
                    Toast.makeText(this@MainActivity, "Could not share backup file", Toast.LENGTH_SHORT).show()
                }
            }
            return true
        }

        @JavascriptInterface
        fun pickDealerFile() {
            runOnUiThread {
                val intent = Intent(Intent.ACTION_GET_CONTENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "*/*"
                    putExtra(
                        Intent.EXTRA_MIME_TYPES,
                        arrayOf(
                            "text/csv",
                            "text/comma-separated-values",
                            "text/tab-separated-values",
                            "text/plain",
                            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                            "application/vnd.ms-excel",
                            "application/octet-stream"
                        )
                    )
                }
                try {
                    appLock.suppressNextAutoLock()
                    dealerImportLauncher.launch(Intent.createChooser(intent, "Select CSV or Excel (.xlsx)"))
                } catch (e: Exception) {
                    Toast.makeText(this@MainActivity, "Cannot open file picker", Toast.LENGTH_SHORT).show()
                }
            }
        }

        @JavascriptInterface
        fun getLockStatus(): String = appLock.getStatusJson()

        @JavascriptInterface
        fun setupPin(pin: String): Boolean = appLock.setupPin(pin)

        @JavascriptInterface
        fun changePin(oldPin: String, newPin: String): Boolean = appLock.changePin(oldPin, newPin)

        @JavascriptInterface
        fun disableLock(pin: String): Boolean = appLock.disableLock(pin)

        @JavascriptInterface
        fun setBiometricEnabled(enabled: Boolean) {
            appLock.setBiometricEnabled(enabled)
        }

        @JavascriptInterface
        fun lockNow() {
            appLock.lock(rootView)
        }

        @JavascriptInterface
        fun setTheme(isDark: Boolean) {
            runOnUiThread { applyBarTheme(isDark) }
        }

        @JavascriptInterface
        fun saveFile(fileName: String, content: String, mimeType: String) {
            runOnUiThread {
                pendingExportContent = content
                val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = mimeType
                    putExtra(Intent.EXTRA_TITLE, fileName)
                }
                try {
                    appLock.suppressNextAutoLock()
                    fileExportLauncher.launch(intent)
                } catch (e: Exception) {
                    Toast.makeText(
                        this@MainActivity,
                        "Cannot open file saver",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }

        @JavascriptInterface
        fun copyText(text: String) {
            runOnUiThread {
                val clipboard = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("SalesTrack Summary", text))
                Toast.makeText(this@MainActivity, "Copied to clipboard", Toast.LENGTH_SHORT).show()
            }
        }
    }
}
