package az.temas.app

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import org.json.JSONObject
import org.json.JSONTokener

class PageChecker(context: Context) {
    private val appCtx = context.applicationContext
    private val handler = Handler(Looper.getMainLooper())
    private var web: WebView? = null
    private var token = 0

    fun fetch(url: String, js: String, cb: (ok: Boolean, finalUrl: String, text: String) -> Unit) {
        val my = ++token
        var finished = false
        var extract: Runnable? = null
        var timeout: Runnable? = null

        fun finish(ok: Boolean, u: String, t: String) {
            if (finished) return
            finished = true
            extract?.let { handler.removeCallbacks(it) }
            timeout?.let { handler.removeCallbacks(it) }
            cb(ok, u, t)
        }

        val w = web ?: newWebView().also { web = it }
        w.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView, u: String) {
                if (finished || my != token || u.startsWith("about:")) return
                extract?.let { handler.removeCallbacks(it) }
                val r = Runnable {
                    if (finished) return@Runnable
                    view.evaluateJavascript(js) { raw ->
                        if (finished) return@evaluateJavascript
                        try {
                            val inner = JSONTokener(raw).nextValue() as? String
                                ?: throw IllegalStateException("no result")
                            val o = JSONObject(inner)
                            finish(true, o.optString("u"), o.optString("t"))
                        } catch (e: Exception) {
                            finish(false, "", "")
                        }
                    }
                }
                extract = r
                handler.postDelayed(r, Config.RENDER_WAIT_MS)
            }

            override fun onReceivedError(
                view: WebView, request: WebResourceRequest, error: WebResourceError
            ) {
                if (request.isForMainFrame) finish(false, "", "")
            }
        }

        val t = Runnable { finish(false, "", "") }
        timeout = t
        handler.postDelayed(t, Config.TIMEOUT_MS)
        w.loadUrl(url)
    }

    fun destroy() {
        token++
        handler.removeCallbacksAndMessages(null)
        web?.let {
            it.stopLoading()
            it.loadUrl("about:blank")
            it.destroy()
        }
        web = null
    }

    private fun newWebView(): WebView {
        val w = WebView(appCtx)
        w.settings.javaScriptEnabled = true
        w.settings.domStorageEnabled = true
        CookieManager.getInstance().setAcceptThirdPartyCookies(w, true)
        w.layout(0, 0, 1080, 1920)
        return w
    }
}