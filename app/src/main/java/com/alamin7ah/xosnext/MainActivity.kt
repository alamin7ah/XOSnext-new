package com.alamin7ah.xosnext

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.util.Base64
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream

class MainActivity : ComponentActivity() {

    private lateinit var webView: WebView
    private var pendingIconPkg: String? = null

    private val iconPicker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        val pkg = pendingIconPkg
        if (uri != null && pkg != null) {
            lifecycleScope.launch(Dispatchers.IO) {
                try {
                    val dir = File(filesDir, "custom_icons").apply { mkdirs() }
                    val outFile = File(dir, "$pkg.png")
                    contentResolver.openInputStream(uri)?.use { input ->
                        FileOutputStream(outFile).use { output -> input.copyTo(output) }
                    }
                    val base64 = encodeFileToBase64(outFile)
                    val safePkg = JSONObject.quote(pkg)
                    val safeBase64 = JSONObject.quote(base64)
                    withContext(Dispatchers.Main) {
                        webView.evaluateJavascript("window.onIconUpdated($safePkg, $safeBase64)", null)
                    }
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        webView = WebView(this).apply {
            setBackgroundColor(Color.TRANSPARENT)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = true
            settings.cacheMode = WebSettings.LOAD_DEFAULT
            webViewClient = WebViewClient()
            webChromeClient = WebChromeClient()
            addJavascriptInterface(XosBridge(), "AndroidBridge")
        }
        setContentView(webView)
        webView.loadUrl("file:///android_asset/index.html")

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                webView.evaluateJavascript("window.onBackPressed()", null)
            }
        })
    }

    inner class XosBridge {
        @JavascriptInterface
        fun loadAllApps() {
            lifecycleScope.launch(Dispatchers.IO) {
                try {
                    val pm = packageManager
                    val intent = Intent(Intent.ACTION_MAIN, null).apply {
                        addCategory(Intent.CATEGORY_LAUNCHER)
                    }
                    val infos = pm.queryIntentActivities(intent, 0)
                    val customDir = File(filesDir, "custom_icons")
                    val jsonArray = JSONArray()

                    for (info in infos) {
                        try {
                            val pkg = info.activityInfo?.packageName ?: continue
                            if (pkg == packageName) continue
                            val label = info.loadLabel(pm)?.toString() ?: pkg
                            val customFile = File(customDir, "$pkg.png")
                            val iconBase64 = if (customFile.exists()) {
                                encodeFileToBase64(customFile)
                            } else {
                                drawableToBase64(info.loadIcon(pm))
                            }
                            val obj = JSONObject().apply {
                                put("name", label)
                                put("pkg", pkg)
                                put("icon", iconBase64)
                            }
                            jsonArray.put(obj)
                        } catch (_: Exception) {
                        }
                    }

                    val safeJson = JSONObject.quote(jsonArray.toString())
                    withContext(Dispatchers.Main) {
                        webView.evaluateJavascript("window.receiveApps(JSON.parse($safeJson))", null)
                    }
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }
        }

        @JavascriptInterface
        fun launchApp(pkg: String) {
            try {
                packageManager.getLaunchIntentForPackage(pkg)?.let { startActivity(it) }
            } catch (_: Exception) {
            }
        }

        @JavascriptInterface
        fun openAppInfo(pkg: String) {
            try {
                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg")))
            } catch (_: Exception) {
            }
        }

        @JavascriptInterface
        fun uninstallApp(pkg: String) {
            try {
                startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:$pkg")))
            } catch (_: Exception) {
            }
        }

        @JavascriptInterface
        fun changeIcon(pkg: String) {
            pendingIconPkg = pkg
            runOnUiThread {
                try {
                    iconPicker.launch("image/*")
                } catch (_: Exception) {
                }
            }
        }

        @JavascriptInterface
        fun openWallpaperPicker() {
            try {
                startActivity(Intent(Intent.ACTION_SET_WALLPAPER))
            } catch (_: Exception) {
            }
        }
    }

    private fun drawableToBase64(drawable: Drawable): String {
        val size = 96
        val bitmap = if (drawable is BitmapDrawable && drawable.bitmap != null) {
            Bitmap.createScaledBitmap(drawable.bitmap, size, size, true)
        } else {
            Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).also { bmp ->
                val canvas = Canvas(bmp)
                drawable.setBounds(0, 0, canvas.width, canvas.height)
                drawable.draw(canvas)
            }
        }
        val stream = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.PNG, 80, stream)
        return "data:image/png;base64," + Base64.encodeToString(stream.toByteArray(), Base64.NO_WRAP)
    }

    private fun encodeFileToBase64(file: File): String {
        val bytes = file.readBytes()
        return "data:image/png;base64," + Base64.encodeToString(bytes, Base64.NO_WRAP)
    }
}
