package com.mrcuriousmind.duckypad

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {
    private var controllerWebView: WebView? = null
    private lateinit var addressInput: EditText

    private val pageBackground = Color.rgb(11, 18, 32)
    private val cardBackground = Color.rgb(21, 34, 56)
    private val duckYellow = Color.rgb(255, 214, 83)
    private val softText = Color.rgb(170, 185, 211)
    private val brightText = Color.rgb(246, 248, 255)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = pageBackground
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            window.navigationBarColor = pageBackground
        }
        showConnectScreen()
    }

    private fun showConnectScreen() {
        controllerWebView?.let { view ->
            view.stopLoading()
            view.loadUrl("about:blank")
            view.removeAllViews()
            view.destroy()
        }
        controllerWebView = null
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(26), dp(34), dp(26), dp(30))
            setBackgroundColor(pageBackground)
        }

        val icon = ImageView(this).apply {
            setImageResource(R.mipmap.ic_launcher)
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        content.addView(icon, LinearLayout.LayoutParams(dp(112), dp(112)).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            bottomMargin = dp(12)
        })

        content.addView(textView("DuckyPad", 30, duckYellow, true),
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { gravity = Gravity.CENTER_HORIZONTAL })

        content.addView(
            textView("Your Android phone becomes a real wireless gamepad.", 14, softText, false),
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8); bottomMargin = dp(24) }
        )

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(20), dp(18), dp(20))
            setBackgroundColor(cardBackground)
        }
        card.addView(textView("CONNECT TO YOUR WINDOWS PC", 12, duckYellow, true))

        addressInput = EditText(this).apply {
            hint = "PC address, e.g. 192.168.1.2"
            setSingleLine(true)
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_VARIATION_URI
            setTextColor(brightText)
            setHintTextColor(Color.rgb(125, 145, 177))
            textSize = 15f
            setPadding(dp(13), dp(12), dp(13), dp(12))
            backgroundTintList = ColorStateList.valueOf(duckYellow)
        }
        card.addView(addressInput, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(54)
        ).apply { topMargin = dp(15) })

        val connectButton = Button(this).apply {
            text = "CONNECT"
            setTextColor(Color.rgb(30, 38, 55))
            textSize = 14f
            isAllCaps = false
            backgroundTintList = ColorStateList.valueOf(duckYellow)
            setOnClickListener { connectToPc(addressInput.text.toString()) }
        }
        card.addView(connectButton, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(52)
        ).apply { topMargin = dp(14) })

        content.addView(card, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ))

        content.addView(
            textView(
                "Find the local IP address and six-digit PIN in the DuckyPad Windows app. " +
                    "Your phone and PC must use the same Wi-Fi network.",
                12, softText, false
            ),
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(18) }
        )

        content.addView(
            textView("Free • No account • No subscription • No cloud relay", 11, softText, true),
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(20) }
        )

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            setBackgroundColor(pageBackground)
            addView(content, ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ))
        }
        setContentView(scroll)
    }

    private fun connectToPc(rawAddress: String) {
        val address = rawAddress.trim()
            .removePrefix("http://")
            .removePrefix("https://")
            .trimEnd('/')

        val valid = Regex("^[A-Za-z0-9.-]+(:[0-9]{1,5})?$").matches(address)
        if (!valid || address.isBlank()) {
            Toast.makeText(
                this,
                "Enter the IP address shown in DuckyPad on Windows.",
                Toast.LENGTH_LONG
            ).show()
            return
        }

        val authority = if (address.contains(":")) address else "$address:47821"
        val url = "http://$authority/"

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(pageBackground)
        }
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(5), dp(12), dp(5))
            setBackgroundColor(cardBackground)
        }
        val backButton = Button(this).apply {
            text = "←  PC address"
            isAllCaps = false
            setTextColor(brightText)
            backgroundTintList = ColorStateList.valueOf(Color.rgb(39, 57, 86))
            setOnClickListener { showConnectScreen() }
        }
        bar.addView(backButton, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, dp(44)
        ))
        bar.addView(textView("DuckyPad controller", 13, duckYellow, true),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                leftMargin = dp(10)
            })
        root.addView(bar, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ))

        val webView = WebView(this)
        controllerWebView = webView
        webView.setBackgroundColor(pageBackground)
        webView.overScrollMode = View.OVER_SCROLL_NEVER
        webView.isVerticalScrollBarEnabled = false
        webView.isHorizontalScrollBarEnabled = false
        webView.setOnLongClickListener { true }
        webView.settings.javaScriptEnabled = true
        webView.settings.domStorageEnabled = true
        webView.settings.databaseEnabled = false
        webView.settings.setSupportZoom(false)
        webView.settings.builtInZoomControls = false
        webView.settings.displayZoomControls = false
        webView.settings.mediaPlaybackRequiresUserGesture = true
        webView.settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        webView.webChromeClient = WebChromeClient()
        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView,
                request: WebResourceRequest
            ): Boolean {
                return request.url.scheme != "http" && request.url.scheme != "https"
            }

            override fun onReceivedError(
                view: WebView,
                request: WebResourceRequest,
                error: WebResourceError
            ) {
                if (request.isForMainFrame) {
                    Toast.makeText(
                        this@MainActivity,
                        "Cannot reach the PC. Check the IP, Wi-Fi and Windows firewall.",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }

        root.addView(webView, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
        ))
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(root)
        webView.loadUrl(url)
    }

    private fun textView(text: String, size: Int, color: Int, bold: Boolean): TextView {
        return TextView(this).apply {
            this.text = text
            textSize = size.toFloat()
            setTextColor(color)
            if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
            gravity = Gravity.CENTER_VERTICAL
        }
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    @Deprecated("Use the system back gesture")
    override fun onBackPressed() {
        if (controllerWebView != null) showConnectScreen() else super.onBackPressed()
    }

    override fun onDestroy() {
        controllerWebView?.let {
            it.stopLoading()
            it.destroy()
        }
        controllerWebView = null
        super.onDestroy()
    }
}
