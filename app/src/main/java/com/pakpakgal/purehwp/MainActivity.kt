package com.pakpakgal.purehwp

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.print.PrintAttributes
import android.print.PrintManager
import android.provider.OpenableColumns
import android.provider.Settings
import android.util.Base64
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.webkit.WebViewAssetLoader
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import kotlin.concurrent.thread

class MainActivity : AppCompatActivity() {

    companion object {
        private const val KAKAO_PACKAGE = "com.kakao.talk"
        private const val GITHUB_LATEST_RELEASE_API =
            "https://api.github.com/repos/Pakpakgal/pure-hwp-viewer/releases/latest"
        private val PNG_MAGIC = byteArrayOf(
            0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A
        )
    }

    private data class SharePageEntry(
        val seqIdx: Int,
        val pageNum: Int,
        val file: File
    )

    private lateinit var webView: WebView
    private lateinit var userFontsDir: File
    private lateinit var currentDocFile: File
    private lateinit var sharedPagesDir: File
    private lateinit var updatesDir: File

    private var viewerReady = false
    private var pendingDocName: String? = null
    private var docVersion = 0

    // 톡방 공유용 순차 PNG 세션 상태
    private val shareEntries = mutableListOf<SharePageEntry>()
    private var shareSessionBaseTime = 0L

    // 업데이트 APK 대기 파일 (권한 허용 후 재실행용)
    private var pendingUpdateApk: File? = null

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

    // 출처를 알 수 없는 앱 설치 권한 복귀 런처
    private val installPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        val apk = pendingUpdateApk
        if (apk != null && apk.exists() && canInstallPackages()) {
            pendingUpdateApk = null
            launchApkInstaller(apk)
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        userFontsDir = File(filesDir, "user_fonts").apply { mkdirs() }
        currentDocFile = File(cacheDir, "current_doc.bin")
        sharedPagesDir = File(cacheDir, "shared_pages").apply { mkdirs() }
        updatesDir = File(cacheDir, "updates").apply { mkdirs() }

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

    private fun notifyWebStatus(message: String, autoHideMs: Int = 2500) {
        val escaped = JSONObject.quote(message)
        runOnUiThread {
            webView.evaluateJavascript(
                "window.onNativeStatus && window.onNativeStatus($escaped, $autoHideMs);",
                null
            )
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

    private fun getCurrentVersionName(): String {
        return try {
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                packageManager.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                packageManager.getPackageInfo(packageName, 0)
            }
            info.versionName ?: "1.0.0"
        } catch (_: Exception) {
            "1.0.0"
        }
    }

    // ========================
    // 톡방 PNG 공유 및 순서 검증 로직
    // ========================
    private fun isValidPng(bytes: ByteArray): Boolean {
        if (bytes.size < PNG_MAGIC.size) return false
        for (i in PNG_MAGIC.indices) {
            if (bytes[i] != PNG_MAGIC[i]) return false
        }
        return true
    }

    private fun isKakaoTalkInstalled(): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                packageManager.getPackageInfo(KAKAO_PACKAGE, PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                packageManager.getPackageInfo(KAKAO_PACKAGE, 0)
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun verifyAndLaunchKakaoShare(expectedPages: List<Int>): Result<Unit> {
        if (expectedPages.isEmpty()) {
            return Result.failure(IllegalArgumentException("공유할 페이지가 선택되지 않았습니다."))
        }

        // 1차 검증: 요청된 페이지 목록이 앞번호→뒷번호 오름차순인지 검증
        for (i in 1 until expectedPages.size) {
            if (expectedPages[i] <= expectedPages[i - 1]) {
                return Result.failure(IllegalStateException("페이지 순서 검증 실패: 오름차순이 아닙니다."))
            }
        }

        // 2차 검증: 저장된 PNG 개수 및 순서 일치 검증
        val ordered = synchronized(shareEntries) {
            shareEntries.sortedBy { it.pageNum }
        }
        if (ordered.size != expectedPages.size) {
            return Result.failure(
                IllegalStateException("이미지 생성 개수 불일치 (${ordered.size}/${expectedPages.size})")
            )
        }

        val authority = "${packageName}.fileprovider"
        val uris = ArrayList<Uri>(ordered.size)
        var prevFileName = ""
        var prevTimestamp = -1L

        // 3차 검증: 파일 존재, 파일명 사전순, 수정시각 단조증가 모두 검증
        for (i in ordered.indices) {
            val entry = ordered[i]
            if (entry.pageNum != expectedPages[i]) {
                return Result.failure(
                    IllegalStateException("페이지 번호 순서 불일치: 기대=${expectedPages[i]}, 실제=${entry.pageNum}")
                )
            }
            if (!entry.file.exists() || entry.file.length() <= 0L) {
                return Result.failure(
                    IllegalStateException("${entry.pageNum}쪽 PNG 파일이 유효하지 않습니다.")
                )
            }
            if (prevFileName.isNotEmpty() && entry.file.name <= prevFileName) {
                return Result.failure(IllegalStateException("파일명 정렬 순서 검증 실패"))
            }
            val ts = entry.file.lastModified()
            if (prevTimestamp >= 0L && ts < prevTimestamp) {
                return Result.failure(IllegalStateException("타임스탬프 정렬 순서 검증 실패"))
            }
            prevFileName = entry.file.name
            prevTimestamp = ts

            uris.add(FileProvider.getUriForFile(this, authority, entry.file))
        }

        // 공유 Intent 생성 (1장: ACTION_SEND / 여러 장: ACTION_SEND_MULTIPLE)
        val shareIntent = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).apply {
                type = "image/png"
                putExtra(Intent.EXTRA_STREAM, uris[0])
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                clipData = ClipData.newRawUri("page_${expectedPages[0]}", uris[0])
            }
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = "image/png"
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                val clip = ClipData.newRawUri("page_${expectedPages[0]}", uris[0])
                for (idx in 1 until uris.size) {
                    clip.addItem(ClipData.Item(uris[idx]))
                }
                clipData = clip
            }
        }

        runOnUiThread {
            if (isKakaoTalkInstalled()) {
                shareIntent.setPackage(KAKAO_PACKAGE)
                try {
                    startActivity(shareIntent)
                    return@runOnUiThread
                } catch (_: Exception) {
                    shareIntent.setPackage(null)
                }
            }
            startActivity(Intent.createChooser(shareIntent, "톡방에 공유"))
        }

        return Result.success(Unit)
    }

    // ========================
    // GitHub Releases 앱 내 자동 업데이트
    // ========================
    private fun parseVersionTuple(raw: String): List<Int> {
        val cleaned = raw.trim().removePrefix("v").removePrefix("V").substringBefore('-')
        return cleaned.split('.').map { it.toIntOrNull() ?: 0 }
    }

    private fun isRemoteNewer(remoteTag: String, currentVersion: String): Boolean {
        if (remoteTag.equals("latest", ignoreCase = true)) return false
        val r = parseVersionTuple(remoteTag)
        val c = parseVersionTuple(currentVersion)
        val maxLen = maxOf(r.size, c.size)
        for (i in 0 until maxLen) {
            val rv = r.getOrElse(i) { 0 }
            val cv = c.getOrElse(i) { 0 }
            if (rv != cv) return rv > cv
        }
        return false
    }

    private fun checkGitHubUpdates() {
        notifyWebStatus("최신 버전 확인 중...", 0)
        thread {
            try {
                val conn = (URL(GITHUB_LATEST_RELEASE_API).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 10000
                    readTimeout = 10000
                    setRequestProperty("Accept", "application/vnd.github+json")
                    setRequestProperty("User-Agent", "PureHWP-Android")
                }
                val code = conn.responseCode
                if (code != 200) {
                    notifyWebStatus("업데이트 확인 실패 (HTTP $code)", 3000)
                    return@thread
                }
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                conn.disconnect()

                val json = JSONObject(body)
                val tagName = json.optString("tag_name", "")
                val releaseNotes = json.optString("body", "")
                val assets = json.optJSONArray("assets") ?: JSONArray()

                var apkUrl: String? = null
                var apkName: String? = null
                for (i in 0 until assets.length()) {
                    val asset = assets.getJSONObject(i)
                    val name = asset.optString("name", "")
                    if (name.endsWith(".apk", ignoreCase = true)) {
                        apkUrl = asset.optString("browser_download_url", "")
                        apkName = name
                        break
                    }
                }

                val currentVersion = getCurrentVersionName()
                if (apkUrl.isNullOrBlank()) {
                    notifyWebStatus("릴리즈에서 APK 파일을 찾지 못했습니다.", 3000)
                    return@thread
                }

                val hasUpdate = isRemoteNewer(tagName, currentVersion)
                runOnUiThread {
                    notifyWebStatus("", 1)
                    if (hasUpdate) {
                        AlertDialog.Builder(this)
                            .setTitle("새 버전 업데이트 ($tagName)")
                            .setMessage("현재 버전: v$currentVersion\n최신 버전: $tagName\n\n지금 다운로드하여 업데이트할까요?")
                            .setPositiveButton("업데이트") { _, _ ->
                                downloadAndInstallApk(apkUrl, apkName ?: "update.apk")
                            }
                            .setNegativeButton("나중에", null)
                            .show()
                    } else {
                        AlertDialog.Builder(this)
                            .setTitle("최신 버전입니다")
                            .setMessage("현재 설치된 버전(v$currentVersion)이 최신 버전($tagName)입니다.")
                            .setPositiveButton("확인", null)
                            .setNeutralButton("강제 재설치") { _, _ ->
                                downloadAndInstallApk(apkUrl, apkName ?: "update.apk")
                            }
                            .show()
                    }
                }
            } catch (e: Exception) {
                notifyWebStatus("업데이트 확인 오류: ${e.message}", 3500)
            }
        }
    }

    private fun downloadAndInstallApk(apkUrl: String, fileName: String) {
        notifyWebStatus("업데이트 APK 다운로드 중...", 0)
        thread {
            try {
                updatesDir.listFiles()?.forEach { it.delete() }
                val destFile = File(updatesDir, fileName)

                val conn = (URL(apkUrl).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = true
                    connectTimeout = 15000
                    readTimeout = 30000
                    setRequestProperty("User-Agent", "PureHWP-Android")
                }
                val totalBytes = conn.contentLengthLong
                conn.inputStream.use { input ->
                    destFile.outputStream().use { output ->
                        val buffer = ByteArray(16 * 1024)
                        var downloaded = 0L
                        var lastPct = -1
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                            downloaded += read
                            if (totalBytes > 0) {
                                val pct = ((downloaded * 100) / totalBytes).toInt()
                                if (pct != lastPct && pct % 10 == 0) {
                                    lastPct = pct
                                    notifyWebStatus("APK 다운로드 중... $pct%", 0)
                                }
                            }
                        }
                    }
                }
                conn.disconnect()

                runOnUiThread {
                    notifyWebStatus("다운로드 완료! 설치를 시작합니다.", 2000)
                    if (!canInstallPackages()) {
                        pendingUpdateApk = destFile
                        Toast.makeText(
                            this,
                            "'이 출처 허용'을 켜시면 업데이트 설치가 진행됩니다.",
                            Toast.LENGTH_LONG
                        ).show()
                        val settingsIntent = Intent(
                            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                            Uri.parse("package:$packageName")
                        )
                        installPermissionLauncher.launch(settingsIntent)
                    } else {
                        launchApkInstaller(destFile)
                    }
                }
            } catch (e: Exception) {
                notifyWebStatus("다운로드 실패: ${e.message}", 3500)
            }
        }
    }

    private fun canInstallPackages(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            packageManager.canRequestPackageInstalls()
        } else {
            true
        }
    }

    private fun launchApkInstaller(apkFile: File) {
        val uri = FileProvider.getUriForFile(this, "${packageName}.fileprovider", apkFile)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        startActivity(intent)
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
        fun getAppVersion(): String = getCurrentVersionName()

        @JavascriptInterface
        fun checkForUpdates() {
            if (BuildConfig.STORE_CHANNEL == "playStore") {
                runOnUiThread {
                    try {
                        startActivity(
                            Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$packageName"))
                        )
                    } catch (_: Exception) {
                        try {
                            startActivity(
                                Intent(
                                    Intent.ACTION_VIEW,
                                    Uri.parse("https://play.google.com/store/apps/details?id=$packageName")
                                )
                            )
                        } catch (__: Exception) {
                            Toast.makeText(
                                this@MainActivity,
                                "Google Play 스토어에서 최신 버전을 확인해 주세요.",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                }
            } else {
                checkGitHubUpdates()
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
                openFontsLauncher.launch(
                    arrayOf("font/ttf", "font/otf", "application/x-font-ttf", "application/octet-stream", "*/*")
                )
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
                val safeTitle = jobName.ifBlank { "엄마HWP뷰어_문서" }
                val printAdapter = webView.createPrintDocumentAdapter(safeTitle)
                val attributes = PrintAttributes.Builder()
                    .setMediaSize(PrintAttributes.MediaSize.ISO_A4)
                    .setMinMargins(PrintAttributes.Margins.NO_MARGINS)
                    .build()
                printManager.print(safeTitle, printAdapter, attributes)
            }
        }

        @JavascriptInterface
        fun beginShareSession(): Boolean {
            synchronized(shareEntries) {
                shareEntries.clear()
                sharedPagesDir.listFiles()?.forEach { it.delete() }
                // 타임스탬프 단조 증가 기준점 (현재 시각 - 60초)
                shareSessionBaseTime = System.currentTimeMillis() - 60_000L
            }
            return true
        }

        @JavascriptInterface
        fun addSharePagePng(seqIdx: Int, pageNum: Int, base64DataUrl: String): Boolean {
            return try {
                val pureBase64 = base64DataUrl.substringAfter("base64,", base64DataUrl)
                val bytes = Base64.decode(pureBase64, Base64.DEFAULT)
                if (!isValidPng(bytes)) return false

                // 앞번호→뒷번호 사전순 정렬을 보장하는 0-padding 파일명
                val fileName = String.format(Locale.US, "%03d_page_%04d.png", seqIdx + 1, pageNum)
                val outFile = File(sharedPagesDir, fileName)
                outFile.writeBytes(bytes)
                // 카카오톡/갤러리 타임스탬프 정렬도 앞번호→뒷번호가 되도록 1초 간격 단조 증가 설정
                outFile.setLastModified(shareSessionBaseTime + (seqIdx + 1) * 1000L)

                synchronized(shareEntries) {
                    shareEntries.add(SharePageEntry(seqIdx, pageNum, outFile))
                }
                true
            } catch (_: Exception) {
                false
            }
        }

        @JavascriptInterface
        fun commitShareToKakao(expectedPagesJson: String): String {
            return try {
                val arr = JSONArray(expectedPagesJson)
                val expected = mutableListOf<Int>()
                for (i in 0 until arr.length()) {
                    expected.add(arr.getInt(i))
                }
                val result = verifyAndLaunchKakaoShare(expected)
                if (result.isSuccess) {
                    JSONObject().put("ok", true).toString()
                } else {
                    JSONObject()
                        .put("ok", false)
                        .put("error", result.exceptionOrNull()?.message ?: "공유 오류")
                        .toString()
                }
            } catch (e: Exception) {
                JSONObject().put("ok", false).put("error", e.message ?: "공유 오류").toString()
            }
        }
    }
}
