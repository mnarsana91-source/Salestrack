package com.salestrack.app

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.app.AlertDialog
import android.webkit.JavascriptInterface
import android.webkit.JsResult
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.graphics.Color
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.webkit.WebViewAssetLoader

class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private lateinit var rootView: FrameLayout
    private var filePathCallback: ValueCallback<Array<Uri>>? = null
    private var pendingExportContent: String? = null
    private var lastBackPress = 0L
    private var pendingTab: String? = null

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
        applyBarTheme(isDark = (resources.configuration.uiMode and
            android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES)

        // Pad the root (not the WebView) by status bar, nav bar, display cutout and keyboard.
        // The WebView then shrinks above the keyboard and the page's own viewport follows.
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
                val intent = Intent(Intent.ACTION_GET_CONTENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "*/*"
                    putExtra(
                        Intent.EXTRA_MIME_TYPES,
                        arrayOf("application/json", "text/plain", "application/octet-stream")
                    )
                }
                return try {
                    fileImportLauncher.launch(Intent.createChooser(intent, "Select JSON Backup"))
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
                // Back closes an open form/modal first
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
        pendingTab = intent?.getStringExtra("open_tab")
        webView.loadUrl("https://appassets.androidplatform.net/assets/index.html")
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
    }

    inner class AndroidBridge {
        @JavascriptInterface
        fun setReminders(json: String) {
            ReminderScheduler.replaceAll(applicationContext, json)
        }

        @JavascriptInterface
        fun notificationsEnabled(): Boolean =
            NotificationManagerCompat.from(applicationContext).areNotificationsEnabled()

        @JavascriptInterface
        fun requestNotificationPermission() {
            runOnUiThread {
                if (android.os.Build.VERSION.SDK_INT >= 33 &&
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
