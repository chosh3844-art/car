package kr.chosh.inspect

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.util.Base64
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import org.json.JSONObject
import java.io.ByteArrayOutputStream

/**
 * 포장자재 입고검사 앱
 *  - 화면은 인터넷 앱(inspect2)을 그대로 보여 줌 (앱 내용이 바뀌면 설치 파일을 다시 받지 않아도 바로 반영)
 *  - 촬영은 구글 문서 스캔 기능을 씀 (모서리 자동 찾기·자동 촬영·반듯하게 자르기)
 */
class MainActivity : ComponentActivity() {

    private val appUrl = "https://chosh3844-art.github.io/car/inspect2/?app=1"
    private val allowHosts = listOf("chosh3844-art.github.io", "script.google.com", "script.googleusercontent.com")

    private lateinit var web: WebView
    @Volatile private var scanResult: String? = null
    private var fileCb: ValueCallback<Array<Uri>>? = null
    private var pendingPerm: PermissionRequest? = null
    private var scanning = false

    // 문서 스캔 결과
    private val scanLauncher = registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        scanning = false
        if (r.resultCode == Activity.RESULT_OK) {
            val res = GmsDocumentScanningResult.fromActivityResultIntent(r.data)
            val uri = res?.pages?.firstOrNull()?.imageUri
            if (uri == null) { done("error:사진을 받지 못했습니다"); return@registerForActivityResult }
            Thread {
                val s = try { encode(uri) } catch (e: Throwable) { null }
                runOnUiThread {
                    if (s != null) { scanResult = s; done("ok") } else done("error:사진을 읽지 못했습니다")
                }
            }.start()
        } else done("cancel")
    }

    // 사진 고르기 (앨범)
    private val fileLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        fileCb?.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(r.resultCode, r.data))
        fileCb = null
    }

    // 카메라 권한 (앱 안 카메라를 쓸 때)
    private val camPerm = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        val p = pendingPerm; pendingPerm = null
        if (p != null) { if (ok) p.grant(p.resources) else p.deny() }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        web = WebView(this)
        setContentView(web)
        val st = web.settings
        st.javaScriptEnabled = true
        st.domStorageEnabled = true
        st.mediaPlaybackRequiresUserGesture = false
        st.allowFileAccess = false
        st.cacheMode = WebSettings.LOAD_DEFAULT
        st.userAgentString = st.userAgentString + " InspectApp/" + appVersion()
        web.addJavascriptInterface(Bridge(), "InspectNative")

        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, req: WebResourceRequest): Boolean {
                val u = req.url
                val host = u.host ?: ""
                if ((u.scheme == "https" || u.scheme == "http") && allowHosts.any { host == it || host.endsWith(".$it") }) return false
                if (u.scheme == "intent") return true   // 인터넷 창용 종료 방법은 앱에서는 쓰지 않음
                try { startActivity(Intent(Intent.ACTION_VIEW, u)) } catch (_: Throwable) { }
                return true
            }
        }
        web.webChromeClient = object : WebChromeClient() {
            override fun onPermissionRequest(request: PermissionRequest) {
                runOnUiThread {
                    if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) request.grant(request.resources)
                    else { pendingPerm = request; camPerm.launch(Manifest.permission.CAMERA) }
                }
            }
            override fun onShowFileChooser(view: WebView, cb: ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean {
                fileCb?.onReceiveValue(null)
                fileCb = cb
                return try { fileLauncher.launch(params.createIntent()); true } catch (_: Throwable) { fileCb = null; false }
            }
        }

        // 뒤로 버튼 : 앱 화면의 뒤로 가기 (처음 화면에서는 앱이 「종료하시겠습니까」를 띄움)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (web.canGoBack()) web.goBack() else finish()
            }
        })

        if (savedInstanceState != null) web.restoreState(savedInstanceState) else web.loadUrl(appUrl)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        web.saveState(outState)
    }

    private fun appVersion(): String = try { packageManager.getPackageInfo(packageName, 0).versionName ?: "1" } catch (_: Throwable) { "1" }

    private fun done(status: String) {
        web.evaluateJavascript("window.__nativeScanDone && window.__nativeScanDone(" + JSONObject.quote(status) + ")", null)
    }

    private fun startScan() {
        if (scanning) return
        scanning = true
        val opts = GmsDocumentScannerOptions.Builder()
            .setGalleryImportAllowed(true)
            .setPageLimit(1)
            .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_JPEG)
            .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_BASE)   // 글자·색을 고치는 보정은 하지 않음 (비교가 정확하도록)
            .build()
        GmsDocumentScanning.getClient(opts).getStartScanIntent(this)
            .addOnSuccessListener { sender -> scanLauncher.launch(IntentSenderRequest.Builder(sender).build()) }
            .addOnFailureListener { e ->
                scanning = false
                done("error:" + (e.message ?: "문서 스캔을 시작하지 못했습니다"))
            }
    }

    /** 제품 바코드 읽기 : 구글 바코드 스캔 화면 (카메라 권한 없이 동작) */
    private var codeScanning = false
    private fun codeDone(status: String, value: String) {
        codeScanning = false
        web.evaluateJavascript("window.__nativeCodeDone && window.__nativeCodeDone(" + JSONObject.quote(status) + "," + JSONObject.quote(value) + ")", null)
    }
    private fun startCodeScan() {
        if (codeScanning) return
        codeScanning = true
        val opts = GmsBarcodeScannerOptions.Builder()
            .setBarcodeFormats(
                Barcode.FORMAT_EAN_13, Barcode.FORMAT_EAN_8, Barcode.FORMAT_UPC_A, Barcode.FORMAT_UPC_E,
                Barcode.FORMAT_ITF, Barcode.FORMAT_CODE_128, Barcode.FORMAT_CODE_39, Barcode.FORMAT_CODE_93,
                Barcode.FORMAT_CODABAR, Barcode.FORMAT_QR_CODE, Barcode.FORMAT_DATA_MATRIX
            )
            .enableAutoZoom()
            .build()
        GmsBarcodeScanning.getClient(this, opts).startScan()
            .addOnSuccessListener { b -> codeDone("ok", b.rawValue ?: "") }
            .addOnCanceledListener { codeDone("cancel", "") }
            .addOnFailureListener { e -> codeDone("error:" + (e.message ?: "바코드 스캔을 시작하지 못했습니다"), "") }
    }

    /** 스캔한 사진 → 긴 쪽 최대 3200픽셀 JPEG → 글자로 바꿔 앱 화면에 넘김 */
    private fun encode(uri: Uri): String {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        contentResolver.openInputStream(uri).use { BitmapFactory.decodeStream(it, null, o) }
        var sample = 1
        while (maxOf(o.outWidth, o.outHeight) / (sample * 2) >= 3200) sample *= 2
        val o2 = BitmapFactory.Options().apply { inSampleSize = sample }
        var bm = contentResolver.openInputStream(uri).use { BitmapFactory.decodeStream(it, null, o2) }
            ?: throw IllegalStateException("사진 없음")
        val big = maxOf(bm.width, bm.height)
        if (big > 3200) {
            val k = 3200f / big
            val sc = Bitmap.createScaledBitmap(bm, (bm.width * k).toInt(), (bm.height * k).toInt(), true)
            if (sc != bm) bm.recycle()
            bm = sc
        }
        val out = ByteArrayOutputStream()
        bm.compress(Bitmap.CompressFormat.JPEG, 93, out)
        bm.recycle()
        return "data:image/jpeg;base64," + Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }

    /** 앱 화면(자바스크립트)에서 부르는 기능 */
    inner class Bridge {
        @JavascriptInterface fun scan(kind: String) { runOnUiThread { startScan() } }
        @JavascriptInterface fun scanCode() { runOnUiThread { startCodeScan() } }
        @JavascriptInterface fun takeResult(): String { val s = scanResult ?: ""; scanResult = null; return s }
        @JavascriptInterface fun exitApp() { runOnUiThread { finishAndRemoveTask() } }
        @JavascriptInterface fun version(): String = appVersion()
        @JavascriptInterface fun toast(msg: String) { runOnUiThread { Toast.makeText(this@MainActivity, msg, Toast.LENGTH_LONG).show() } }
    }
}
