package com.pakpakgal.purehwp

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.print.PrintAttributes
import android.print.PrintManager
import android.provider.OpenableColumns
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.webkit.WebViewAssetLoader
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.net.URLEncoder

class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private lateinit var userFontsDir: File
    private lateinit var currentDocFile: File

    private var viewerReady = false
    private var pendingDocName: String? = null
    private var docVersion = 0

    // HWP / HWPX 파일 선택기
    private val openDocLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            handleIncomingUri(uri)
        }
    }

    // 사용자 폰트(.ttf / .otf) 다중 선택기
    private val openFontsLauncher = registerForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris: List<Uri> ->
        if (uris.isEmpty()) return@registerForActivityResult
        var addedCount = 0
        for (uri in uris) {
            val name = queryDisplayName(uri) ?: continue
            if (!name.endsWith(".ttf", ignoreCase = true) && !name.endsWith(".otf", ignoreCase = true)) {
                continue
            }
            val safeName = name.replace(Regex("[^a-zA-Z0-9._\\-가-힣 ]"), "_")
            val dest = File(userFontsDir, safeName)
            try {
                contentResolver.openInputStream(uri)?.use { input ->
                    dest.outputStream().use { output -> input.copyTo(output) }
                }
                addedCount++
            } catch (_: Exception) {
            }
        }
        if (addedCount > 0) {
            Toast.makeText(this, "폰트 ${addedCount}개를 추가했습니다.", Toast.LENGTH_SHORT).show()
            notifyWebFontsUpdated()
        } else {
            Toast.makeText(this, ".ttf 또는 .otf 폰트 파일을 선택해주세요.", Toast.LENGTH_SHORT).show()
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        userFontsDir = File(filesDir, "user_fonts").apply { mkdirs() }
        currentDocFile = File(cacheDir, "current_doc.bin")

        val root = FrameLayout(this)
        webView = WebView(this)
        root.addView(
            webView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        setContentView(root)

        // Android 15(One UI 7+) Edge-to-Edge 시스템 바 여백 자동 적용
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        val assetLoader = buildAssetLoader()

        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            builtInZoomControls = true
            displayZoomControls = false
            setSupportZoom(true)
            useWideViewPort = true
            loadWithOverviewMode = true
            cacheMode = WebSettings.LOAD_DEFAULT
        }

        webView.addJavascriptInterface(AndroidBridge(), "AndroidBridge")

        webView.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(
                view: WebView,
                request: WebResourceRequest
            ): WebResourceResponse? {
                return assetLoader.shouldInterceptRequest(request.url)
            }
        }

        webView.loadUrl("https://appassets.androidplatform.net/www/index.html")

        handleIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun buildAssetLoader(): WebViewAssetLoader {
        // 1) 앱 내장 웹/WASM/폰트 에셋 핸들러 (WASM MIME 타입 명시)
        val wwwHandler = WebViewAssetLoader.PathHandler { path ->
            try {
                val cleanPath = path.trimStart('/')
                val stream = assets.open("www/$cleanPath")
                val mime = guessMimeType(cleanPath)
                WebResourceResponse(mime, null, stream)
            } catch (_: Exception) {
                null
            }
        }

        // 2) 사용자 추가 로컬 폰트 핸들러
        val userFontHandler = WebViewAssetLoader.PathHandler { path ->
            try {
                val fileName = Uri.decode(path.trimStart('/'))
                val file = File(userFontsDir, fileName)
                if (!file.exists() || !file.canonicalPath.startsWith(userFontsDir.canonicalPath)) {
                    return@PathHandler null
                }
                val mime = guessMimeType(file.name)
                WebResourceResponse(mime, null, FileInputStream(file))
            } catch (_: Exception) {
                null
            }
        }

        // 3) 현재 열린 HWP/HWPX 문서 바이너리 핸들러
        val docHandler = WebViewAssetLoader.PathHandler {
            try {
                if (!currentDocFile.exists()) return@PathHandler null
                WebResourceResponse("application/octet-stream", null, FileInputStream(currentDocFile))
            } catch (_: Exception) {
                null
            }
        }

        return WebViewAssetLoader.Builder()
            .addPathHandler("/www/", wwwHandler)
            .addPathHandler("/userfonts/", userFontHandler)
            .addPathHandler("/doc/", docHandler)
            .build()
    }

    private fun guessMimeType(path: String): String {
        return when (path.substringAfterLast('.', "").lowercase()) {
            "html" -> "text/html"
            "css" -> "text/css"
            "js", "mjs" -> "application/javascript"
            "wasm" -> "application/wasm"
            "ttf" -> "font/ttf"
            "otf" -> "font/otf"
            "woff2" -> "font/woff2"
            "svg" -> "image/svg+xml"
            "json" -> "application/json"
            "png" -> "image/png"
            else -> "application/octet-stream"
        }
    }

    private fun handleIntent(intent: Intent?) {
        if (intent == null) return
        val uri: Uri? = when (intent.action) {
            Intent.ACTION_VIEW -> intent.data
            Intent.ACTION_SEND -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_STREAM)
                }
            }
            else -> null
        }
        if (uri != null) {
            handleIncomingUri(uri)
        }
    }

    private fun handleIncomingUri(uri: Uri) {
        val displayName = queryDisplayName(uri) ?: "문서.hwp"
        try {
            contentResolver.openInputStream(uri)?.use { input ->
                currentDocFile.outputStream().use { output ->
                    input.copyTo(output)
                }
            } ?: throw IllegalStateException("파일 스트림을 열 수 없습니다.")

            docVersion++
            pendingDocName = displayName

            if (viewerReady) {
                dispatchCurrentDocumentToWeb()
            }
        } catch (e: Exception) {
            Toast.makeText(this, "파일을 열 수 없습니다: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun dispatchCurrentDocumentToWeb() {
        val name = pendingDocName ?: return
        val escapedName = JSONObject.quote(name)
        val docUrl = "https://appassets.androidplatform.net/doc/current?v=$docVersion"
        runOnUiThread {
            webView.evaluateJavascript(
                "window.onNativeDocumentReady($escapedName, '$docUrl');",
                null
            )
        }
    }

    private fun notifyWebFontsUpdated() {
        runOnUiThread {
            webView.evaluateJavascript("window.onNativeFontsUpdated();", null)
        }
    }

    private fun queryDisplayName(uri: Uri): String? {
        if (uri.scheme == "content") {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) return cursor.getString(idx)
                }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')
    }

    inner class AndroidBridge {
        @JavascriptInterface
        fun onViewerReady() {
            viewerReady = true
            if (pendingDocName != null) {
                dispatchCurrentDocumentToWeb()
            }
        }

        @JavascriptInterface
        fun openFilePicker() {
            runOnUiThread {
                openDocLauncher.launch(arrayOf("*/*"))
            }
        }

        @JavascriptInterface
        fun openFontPicker() {
            runOnUiThread {
                openFontsLauncher.launch(arrayOf("font/ttf", "font/otf", "application/x-font-ttf", "application/octet-stream", "*/*"))
            }
        }

        @JavascriptInterface
        fun listUserFonts(): String {
            val arr = JSONArray()
            val files = userFontsDir.listFiles()?.sortedBy { it.name.lowercase() } ?: emptyList()
            for (file in files) {
                if (!file.isFile) continue
                val encoded = URLEncoder.encode(file.name, "UTF-8").replace("+", "%20")
                val obj = JSONObject()
                obj.put("filename", file.name)
                obj.put("url", "https://appassets.androidplatform.net/userfonts/$encoded")
                arr.put(obj)
            }
            return arr.toString()
        }

        @JavascriptInterface
        fun deleteUserFont(filename: String) {
            val target = File(userFontsDir, filename)
            if (target.exists() && target.canonicalPath.startsWith(userFontsDir.canonicalPath)) {
                target.delete()
                notifyWebFontsUpdated()
            }
        }

        @JavascriptInterface
        fun exportPdf(jobName: String) {
            runOnUiThread {
                val printManager = getSystemService(Context.PRINT_SERVICE) as PrintManager
                val safeTitle = jobName.ifBlank { "PureHWP_Document" }
                val printAdapter = webView.createPrintDocumentAdapter(safeTitle)
                val attributes = PrintAttributes.Builder()
                    .setMediaSize(PrintAttributes.MediaSize.ISO_A4)
                    .setMinMargins(PrintAttributes.Margins.NO_MARGINS)
                    .build()
                printManager.print(safeTitle, printAdapter, attributes)
            }
        }
    }
}
