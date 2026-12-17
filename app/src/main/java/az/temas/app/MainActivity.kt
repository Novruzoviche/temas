package az.temas.app

import android.Manifest
import android.app.DownloadManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.PowerManager
import android.provider.MediaStore
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.ProgressBar
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.google.android.material.bottomnavigation.BottomNavigationView
import java.io.File

class MainActivity : AppCompatActivity() {

    private lateinit var web: WebView
    private lateinit var swipe: SwipeRefreshLayout
    private lateinit var errorView: View
    private lateinit var progress: ProgressBar
    private lateinit var nav: BottomNavigationView

    private var currentKey = Config.TABS.first().key
    private var hadError = false
    private var fileCallback: ValueCallback<Array<Uri>>? = null
    private var cameraUri: Uri? = null

    private val fileLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
            val cb = fileCallback
            fileCallback = null
            if (cb != null) {
                var uris: Array<Uri>? = null
                if (res.resultCode == RESULT_OK) {
                    val d = res.data
                    uris = if (d == null || (d.data == null && d.clipData == null)) {
                        cameraUri?.let { arrayOf(it) }
                    } else {
                        WebChromeClient.FileChooserParams.parseResult(res.resultCode, d)
                    }
                }
                cb.onReceiveValue(uris)
            }
        }

    private val notifPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        web = findViewById(R.id.web)
        swipe = findViewById(R.id.swipe)
        errorView = findViewById(R.id.errorView)
        progress = findViewById(R.id.progress)
        nav = findViewById(R.id.nav)

        currentKey = Config.tab(intent.getStringExtra("tab"))?.key ?: Config.TABS.first().key

        setupWebView()

        swipe.setColorSchemeResources(R.color.brand)
        swipe.setOnRefreshListener { reloadCurrent() }
        swipe.setOnChildScrollUpCallback { _, _ -> web.scrollY > 0 }

        findViewById<View>(R.id.btnRefresh).setOnClickListener { reloadCurrent() }
        findViewById<View>(R.id.btnBackground).setOnClickListener { showBackgroundDialog() }
        findViewById<Button>(R.id.btnRetry).setOnClickListener { reloadCurrent() }

        nav.setOnItemSelectedListener { item ->
            val tab = Config.tabByMenu(item.itemId)
            if (tab != null) {
                selectTab(tab)
                true
            } else false
        }
        nav.setOnItemReselectedListener { item ->
            Config.tabByMenu(item.itemId)?.let {
                hideError()
                web.loadUrl(it.url)
            }
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (web.canGoBack()) {
                    web.goBack()
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })

        Notifier.ensureChannels(this)
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        val first = Config.tab(currentKey)!!
        nav.menu.findItem(first.menuId).isChecked = true
        selectTab(first)

        val prefs = getSharedPreferences("temas", MODE_PRIVATE)
        if (!prefs.getBoolean("bg_prompt", false)) {
            prefs.edit().putBoolean("bg_prompt", true).apply()
            showBackgroundDialog()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        Config.tab(intent.getStringExtra("tab"))?.let { nav.selectedItemId = it.menuId }
    }

    override fun onStart() {
        super.onStart()
        AppState.visibleTab = currentKey
        Notifier.cancel(this, currentKey)
        PollService.start(this)
    }

    override fun onStop() {
        super.onStop()
        val k = currentKey
        AppState.visibleTab = null
        if (Config.tab(k)?.monitored == true) PollService.baseline(this, k)
    }

    override fun onResume() {
        super.onResume()
        web.onResume()
    }

    override fun onPause() {
        web.onPause()
        CookieManager.getInstance().flush()
        super.onPause()
    }

    override fun onDestroy() {
        (web.parent as? ViewGroup)?.removeView(web)
        web.destroy()
        super.onDestroy()
    }

    private fun selectTab(tab: Config.Tab) {
        val old = currentKey
        currentKey = tab.key
        AppState.visibleTab = tab.key
        if (old != tab.key && Config.tab(old)?.monitored == true) {
            PollService.baseline(this, old)
        }
        Notifier.cancel(this, tab.key)
        hideError()
        web.loadUrl(tab.url)
    }

    private fun reloadCurrent() {
        hideError()
        val tab = Config.tab(currentKey)!!
        if (hadError || web.url.isNullOrBlank() || web.url == "about:blank") {
            web.loadUrl(tab.url)
        } else {
            web.reload()
        }
    }

    private fun showError() {
        errorView.visibility = View.VISIBLE
        swipe.isRefreshing = false
        progress.visibility = View.GONE
    }

    private fun hideError() {
        errorView.visibility = View.GONE
    }

    private fun setupWebView() {
        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(web, true)
        }
        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
        }

        web.setDownloadListener { url, userAgent, contentDisposition, mime, _ ->
            try {
                val req = DownloadManager.Request(Uri.parse(url)).apply {
                    setMimeType(mime)
                    CookieManager.getInstance().getCookie(url)?.let { addRequestHeader("Cookie", it) }
                    addRequestHeader("User-Agent", userAgent)
                    setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                    setDestinationInExternalPublicDir(
                        Environment.DIRECTORY_DOWNLOADS,
                        URLUtil.guessFileName(url, contentDisposition, mime)
                    )
                }
                (getSystemService(DOWNLOAD_SERVICE) as DownloadManager).enqueue(req)
                Toast.makeText(this, "Yükləmə başladı", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                Toast.makeText(this, "Yükləmək alınmadı", Toast.LENGTH_SHORT).show()
            }
        }

        web.webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                hadError = false
                progress.visibility = View.VISIBLE
            }

            override fun onPageFinished(view: WebView, url: String) {
                progress.visibility = View.GONE
                swipe.isRefreshing = false
                CookieManager.getInstance().flush()
                if (!hadError) hideError()
            }

            override fun onReceivedError(
                view: WebView, request: WebResourceRequest, error: WebResourceError
            ) {
                if (request.isForMainFrame) {
                    hadError = true
                    showError()
                }
            }

            override fun onReceivedHttpError(
                view: WebView, request: WebResourceRequest, errorResponse: WebResourceResponse
            ) {
                if (request.isForMainFrame && errorResponse.statusCode >= 500) {
                    hadError = true
                    showError()
                }
            }

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val scheme = request.url.scheme ?: return false
                if (scheme == "http" || scheme == "https") return false
                try {
                    startActivity(Intent(Intent.ACTION_VIEW, request.url))
                } catch (_: Exception) {
                }
                return true
            }
        }

        web.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, newProgress: Int) {
                progress.progress = newProgress
            }

            override fun onShowFileChooser(
                webView: WebView,
                callback: ValueCallback<Array<Uri>>,
                params: FileChooserParams
            ): Boolean {
                fileCallback?.onReceiveValue(null)
                fileCallback = callback
                cameraUri = null

                val initial = mutableListOf<Intent>()
                val wantsImage = params.acceptTypes.isEmpty() ||
                    params.acceptTypes.any { it.isEmpty() || it.startsWith("image") || it == "*/*" }
                if (wantsImage) {
                    try {
                        val dir = File(cacheDir, "images").apply { mkdirs() }
                        val f = File.createTempFile("IMG_", ".jpg", dir)
                        val uri = FileProvider.getUriForFile(
                            this@MainActivity, "$packageName.fileprovider", f
                        )
                        cameraUri = uri
                        initial.add(
                            Intent(MediaStore.ACTION_IMAGE_CAPTURE)
                                .putExtra(MediaStore.EXTRA_OUTPUT, uri)
                        )
                    } catch (_: Exception) {
                    }
                }

                val content = params.createIntent()
                val chooser = Intent(Intent.ACTION_CHOOSER)
                    .putExtra(Intent.EXTRA_INTENT, content)
                    .putExtra(Intent.EXTRA_TITLE, "Şəkil / fayl seç")
                    .putExtra(Intent.EXTRA_INITIAL_INTENTS, initial.toTypedArray())

                return try {
                    fileLauncher.launch(chooser)
                    true
                } catch (e: Exception) {
                    fileCallback = null
                    callback.onReceiveValue(null)
                    false
                }
            }
        }
    }

    private fun showBackgroundDialog() {
        AlertDialog.Builder(this)
            .setTitle("Arxa fonda işləmə")
            .setMessage(
                "Bildirişlərin vaxtında gəlməsi üçün:\n\n" +
                    "1) Batareya ayarında Təmas üçün məhdudiyyəti ləğv edin.\n" +
                    "2) Xiaomi telefonlarda \"Avtomatik başlama\" icazəsini verin."
            )
            .setPositiveButton("Batareya ayarı") { _, _ -> requestIgnoreBattery() }
            .setNeutralButton("Avtomatik başlama") { _, _ -> openAutostart() }
            .setNegativeButton("Sonra", null)
            .show()
    }

    private fun requestIgnoreBattery() {
        val pm = getSystemService(POWER_SERVICE) as PowerManager
        if (pm.isIgnoringBatteryOptimizations(packageName)) {
            Toast.makeText(this, "Batareya məhdudiyyəti artıq ləğv olunub", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            startActivity(
                Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
                    .setData(Uri.parse("package:$packageName"))
            )
        } catch (_: Exception) {
            openAppSettings()
        }
    }

    private fun openAutostart() {
        try {
            startActivity(
                Intent().setComponent(
                    ComponentName(
                        "com.miui.securitycenter",
                        "com.miui.permcenter.autostart.AutoStartManagementActivity"
                    )
                )
            )
        } catch (_: Exception) {
            openAppSettings()
        }
    }

    private fun openAppSettings() {
        try {
            startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                    .setData(Uri.parse("package:$packageName"))
            )
        } catch (_: Exception) {
        }
    }
}