package com.example

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.print.PrintAttributes
import android.print.PrintManager
import android.util.Base64
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.example.ui.theme.ZionAcademyTheme
import com.example.ui.theme.ZionGold
import com.example.ui.theme.ZionNavy
import java.io.ByteArrayInputStream
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val ASSET_HTML_NAME = "ZionAcademy_v11.html"
private const val VIRTUAL_HOST = "zionacademy.local"
private const val ASSET_HTML_URL = "https://$VIRTUAL_HOST/$ASSET_HTML_NAME"

private data class PendingExportFile(
  val fileName: String,
  val mimeType: String,
  val bytes: ByteArray,
)

private class CreateTypedDocument : ActivityResultContract<Pair<String, String>, Uri?>() {
  override fun createIntent(context: Context, input: Pair<String, String>): Intent {
    val (mimeType, fileName) = input
    return Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
      addCategory(Intent.CATEGORY_OPENABLE)
      type = mimeType.ifBlank { "application/octet-stream" }
      putExtra(Intent.EXTRA_TITLE, fileName)
    }
  }

  override fun parseResult(resultCode: Int, intent: Intent?): Uri? =
    if (resultCode == Activity.RESULT_OK) intent?.data else null
}

private class ZionAndroidBridge(
  private val mainHandler: Handler,
  private val onDownloadWebApp: () -> Unit,
  private val onPrintPage: () -> Unit,
  private val onSaveBase64File: (filename: String, mimeType: String, base64Data: String) -> Unit,
) {
  @JavascriptInterface
  fun downloadWebApp() {
    mainHandler.post { onDownloadWebApp() }
  }

  @JavascriptInterface
  fun printPage() {
    mainHandler.post { onPrintPage() }
  }

  @JavascriptInterface
  fun saveBase64File(filename: String, mimeType: String, base64Data: String) {
    mainHandler.post { onSaveBase64File(filename, mimeType, base64Data) }
  }
}

class MainActivity : ComponentActivity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    setContent {
      ZionAcademyTheme {
        ZionAcademyHostScreen()
      }
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun ZionAcademyHostScreen() {
  val context = LocalContext.current
  val snackbarHostState = remember { SnackbarHostState() }
  val coroutineScope = rememberCoroutineScope()
  val mainHandler = remember { Handler(Looper.getMainLooper()) }

  var webViewRef by remember { mutableStateOf<WebView?>(null) }
  var webViewKey by remember { mutableIntStateOf(0) }
  var canGoBack by remember { mutableStateOf(false) }
  var isLoading by remember { mutableStateOf(true) }
  var loadProgress by remember { mutableIntStateOf(0) }

  var pendingFileCallback by remember { mutableStateOf<ValueCallback<Array<Uri>>?>(null) }
  var pendingExportFile by remember { mutableStateOf<PendingExportFile?>(null) }
  var pendingWebPermission by remember { mutableStateOf<PermissionRequest?>(null) }

  val htmlSaverLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/html")) { uri ->
      if (uri == null) return@rememberLauncherForActivityResult
      coroutineScope.launch {
        val saved =
          withContext(Dispatchers.IO) {
            runCatching {
              context.assets.open(ASSET_HTML_NAME).use { input ->
                context.contentResolver.openOutputStream(uri)?.use { output ->
                  input.copyTo(output)
                } ?: error("Output stream unavailable")
              }
            }.isSuccess
          }
        snackbarHostState.showSnackbar(
          context.getString(if (saved) R.string.msg_html_saved else R.string.msg_save_failed)
        )
      }
    }

  val exportSaverLauncher =
    rememberLauncherForActivityResult(CreateTypedDocument()) { uri ->
      val payload = pendingExportFile
      pendingExportFile = null
      if (uri == null || payload == null) return@rememberLauncherForActivityResult
      coroutineScope.launch {
        val saved =
          withContext(Dispatchers.IO) {
            runCatching {
              context.contentResolver.openOutputStream(uri)?.use { output ->
                output.write(payload.bytes)
                output.flush()
              } ?: error("Output stream unavailable")
            }.isSuccess
          }
        snackbarHostState.showSnackbar(
          context.getString(if (saved) R.string.msg_file_saved else R.string.msg_save_failed)
        )
      }
    }

  val fileChooserLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
      val callback = pendingFileCallback
      pendingFileCallback = null
      if (uris.isNotEmpty()) {
        callback?.onReceiveValue(uris.toTypedArray())
      } else {
        callback?.onReceiveValue(null)
      }
    }

  val cameraPermissionLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
      val request = pendingWebPermission
      pendingWebPermission = null
      if (request != null) {
        if (granted) {
          request.grant(arrayOf(PermissionRequest.RESOURCE_VIDEO_CAPTURE))
        } else {
          request.deny()
          coroutineScope.launch {
            snackbarHostState.showSnackbar(context.getString(R.string.msg_camera_denied))
          }
        }
      }
    }

  fun launchDownloadHtml() {
    htmlSaverLauncher.launch(ASSET_HTML_NAME)
  }

  fun launchShareHtml() {
    coroutineScope.launch {
      val sharedUri =
        withContext(Dispatchers.IO) {
          runCatching {
            val outFile = File(context.cacheDir, ASSET_HTML_NAME)
            context.assets.open(ASSET_HTML_NAME).use { input ->
              outFile.outputStream().use { output -> input.copyTo(output) }
            }
            FileProvider.getUriForFile(
              context,
              "${context.packageName}.fileprovider",
              outFile,
            )
          }.getOrNull()
        }
      if (sharedUri == null) {
        snackbarHostState.showSnackbar(context.getString(R.string.msg_share_failed))
        return@launch
      }
      val shareIntent =
        Intent(Intent.ACTION_SEND).apply {
          type = "text/html"
          putExtra(Intent.EXTRA_STREAM, sharedUri)
          putExtra(Intent.EXTRA_SUBJECT, ASSET_HTML_NAME)
          addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
      runCatching {
        context.startActivity(
          Intent.createChooser(shareIntent, context.getString(R.string.share_web_app))
        )
      }.onFailure {
        snackbarHostState.showSnackbar(context.getString(R.string.msg_share_failed))
      }
    }
  }

  fun launchPrintPage() {
    val wv = webViewRef ?: return
    val printManager = context.getSystemService(Context.PRINT_SERVICE) as? PrintManager
    if (printManager == null) {
      coroutineScope.launch {
        snackbarHostState.showSnackbar(context.getString(R.string.msg_printing_not_supported))
      }
      return
    }
    val jobName = "${context.getString(R.string.app_name)} Report"
    val adapter = wv.createPrintDocumentAdapter(jobName)
    printManager.print(jobName, adapter, PrintAttributes.Builder().build())
  }

  fun handleEncodedExport(filename: String, mimeType: String, rawDataUrl: String) {
    runCatching {
      val commaIdx = rawDataUrl.indexOf(',')
      val header = if (commaIdx >= 0) rawDataUrl.substring(0, commaIdx) else ""
      val body = if (commaIdx >= 0) rawDataUrl.substring(commaIdx + 1) else rawDataUrl
      val resolvedMime =
        mimeType.ifBlank {
          header.substringAfter("data:", "").substringBefore(";").ifBlank {
            "application/octet-stream"
          }
        }
      val bytes =
        if (header.contains(";base64", ignoreCase = true) || commaIdx < 0) {
          Base64.decode(body, Base64.DEFAULT)
        } else {
          Uri.decode(body).toByteArray(Charsets.UTF_8)
        }
      val cleanName = filename.ifBlank { "zion_export" }
      pendingExportFile = PendingExportFile(cleanName, resolvedMime, bytes)
      exportSaverLauncher.launch(resolvedMime to cleanName)
    }.onFailure {
      coroutineScope.launch {
        snackbarHostState.showSnackbar(context.getString(R.string.msg_save_failed))
      }
    }
  }

  BackHandler(enabled = canGoBack) {
    webViewRef?.goBack()
  }

  DisposableEffect(webViewKey) {
    onDispose {
      pendingFileCallback?.onReceiveValue(null)
      pendingFileCallback = null
      pendingWebPermission?.deny()
      pendingWebPermission = null
      webViewRef?.destroy()
      webViewRef = null
    }
  }

  Scaffold(
    modifier = Modifier.fillMaxSize(),
    contentWindowInsets = WindowInsets.safeDrawing,
    snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
    topBar = {
      TopAppBar(
        colors =
          TopAppBarDefaults.topAppBarColors(
            containerColor = ZionNavy,
            titleContentColor = Color.White,
            navigationIconContentColor = Color.White,
            actionIconContentColor = Color.White,
          ),
        navigationIcon = {
          if (canGoBack) {
            IconButton(
              onClick = { webViewRef?.goBack() },
              modifier = Modifier.testTag("navigate_back_button"),
            ) {
              Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = stringResource(R.string.cd_navigate_back),
              )
            }
          }
        },
        title = {
          Row(verticalAlignment = Alignment.CenterVertically) {
            Image(
              painter = painterResource(id = R.drawable.zion_academy_crest),
              contentDescription = stringResource(R.string.cd_school_crest),
              modifier = Modifier.size(30.dp).clip(CircleShape),
            )
            Spacer(modifier = Modifier.width(10.dp))
            Column {
              Text(
                text = stringResource(R.string.app_name),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
              Text(
                text = stringResource(R.string.school_subtitle),
                style = MaterialTheme.typography.labelSmall,
                color = ZionGold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }
          }
        },
        actions = {
          IconButton(
            onClick = { launchDownloadHtml() },
            modifier = Modifier.testTag("download_html_button"),
          ) {
            Icon(
              imageVector = Icons.Filled.Download,
              contentDescription = stringResource(R.string.download_web_app),
            )
          }
          IconButton(
            onClick = { launchShareHtml() },
            modifier = Modifier.testTag("share_html_button"),
          ) {
            Icon(
              imageVector = Icons.Filled.Share,
              contentDescription = stringResource(R.string.share_web_app),
            )
          }
          IconButton(
            onClick = { launchPrintPage() },
            modifier = Modifier.testTag("print_page_button"),
          ) {
            Icon(
              imageVector = Icons.Filled.Print,
              contentDescription = stringResource(R.string.print_page),
            )
          }
          IconButton(
            onClick = { webViewRef?.reload() },
            modifier = Modifier.testTag("reload_page_button"),
          ) {
            Icon(
              imageVector = Icons.Filled.Refresh,
              contentDescription = stringResource(R.string.cd_refresh_app),
            )
          }
        },
      )
    },
  ) { innerPadding ->
    Box(
      modifier = Modifier.fillMaxSize().padding(innerPadding),
    ) {
      androidx.compose.runtime.key(webViewKey) {
        AndroidView(
          modifier = Modifier.fillMaxSize().testTag("zion_academy_webview"),
          factory = { ctx ->
          WebView(ctx).apply {
            layoutParams =
              ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
              )

            settings.apply {
              javaScriptEnabled = true
              domStorageEnabled = true
              databaseEnabled = true
              allowFileAccess = false
              allowContentAccess = true
              loadWithOverviewMode = true
              useWideViewPort = true
              builtInZoomControls = true
              displayZoomControls = false
              setSupportMultipleWindows(false)
              mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
              if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                safeBrowsingEnabled = false
              }
            }

            addJavascriptInterface(
              ZionAndroidBridge(
                mainHandler = mainHandler,
                onDownloadWebApp = ::launchDownloadHtml,
                onPrintPage = ::launchPrintPage,
                onSaveBase64File = ::handleEncodedExport,
              ),
              "AndroidHost",
            )

            setDownloadListener { url, _, contentDisposition, mimetype, _ ->
              val guessedName =
                URLUtil.guessFileName(url, contentDisposition, mimetype).ifBlank { "zion_export" }
              val safeMime = mimetype?.ifBlank { "application/octet-stream" } ?: "application/octet-stream"
              when {
                url.startsWith("data:", ignoreCase = true) -> {
                  handleEncodedExport(guessedName, safeMime, url)
                }

                url.startsWith("blob:", ignoreCase = true) -> {
                  val safeUrl = url.replace("'", "\\'")
                  val safeName = guessedName.replace("'", "\\'")
                  val safeType = safeMime.replace("'", "\\'")
                  evaluateJavascript(
                    """
                    (function(){
                      fetch('$safeUrl').then(function(r){ return r.blob(); }).then(function(b){
                        var reader = new FileReader();
                        reader.onloadend = function(){
                          if(window.AndroidHost && window.AndroidHost.saveBase64File){
                            window.AndroidHost.saveBase64File('$safeName', b.type || '$safeType', reader.result || '');
                          }
                        };
                        reader.readAsDataURL(b);
                      });
                    })();
                    """.trimIndent(),
                    null,
                  )
                }

                else -> {
                  runCatching {
                    ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                  }.onFailure {
                    coroutineScope.launch {
                      snackbarHostState.showSnackbar(ctx.getString(R.string.msg_cannot_open_link))
                    }
                  }
                }
              }
            }

            webViewClient =
              object : WebViewClient() {
                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                  isLoading = true
                  canGoBack = view?.canGoBack() ?: false
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                  isLoading = false
                  canGoBack = view?.canGoBack() ?: false
                  view?.evaluateJavascript(
                    """
                    (function(){
                      if(window.__zionAndroidHooked) return;
                      window.__zionAndroidHooked = true;
                      window.print = function(){
                        if(window.AndroidHost && window.AndroidHost.printPage){
                          window.AndroidHost.printPage();
                        }
                      };
                      document.addEventListener('click', function(e){
                        var a = e.target && e.target.closest ? e.target.closest('a[download]') : null;
                        if(!a || !a.href) return;
                        if(a.href.indexOf('blob:') === 0 || a.href.indexOf('data:') === 0){
                          e.preventDefault();
                          var fname = a.getAttribute('download') || 'zion_export';
                          fetch(a.href).then(function(r){ return r.blob(); }).then(function(b){
                            var reader = new FileReader();
                            reader.onloadend = function(){
                              if(window.AndroidHost && window.AndroidHost.saveBase64File){
                                window.AndroidHost.saveBase64File(fname, b.type || 'application/octet-stream', reader.result || '');
                              }
                            };
                            reader.readAsDataURL(b);
                          });
                        }
                      }, true);
                    })();
                    """.trimIndent(),
                    null,
                  )
                }

                override fun shouldInterceptRequest(
                  view: WebView?,
                  request: WebResourceRequest?,
                ): WebResourceResponse? {
                  val uri = request?.url ?: return null
                  if (uri.host.equals(VIRTUAL_HOST, ignoreCase = true)) {
                    val path = uri.path.orEmpty()
                    return when {
                      path == "/" || path == "/$ASSET_HTML_NAME" -> {
                        runCatching {
                          WebResourceResponse(
                            "text/html",
                            "UTF-8",
                            ctx.assets.open(ASSET_HTML_NAME),
                          )
                        }.getOrNull()
                      }

                      path.startsWith("/cdn-cgi/") -> {
                        WebResourceResponse(
                          "application/javascript",
                          "UTF-8",
                          ByteArrayInputStream(ByteArray(0)),
                        )
                      }

                      else -> {
                        WebResourceResponse(
                          "text/plain",
                          "UTF-8",
                          404,
                          "Not Found",
                          emptyMap(),
                          ByteArrayInputStream(ByteArray(0)),
                        )
                      }
                    }
                  }
                  return null
                }

                override fun shouldOverrideUrlLoading(
                  view: WebView?,
                  request: WebResourceRequest?,
                ): Boolean {
                  val uri = request?.url ?: return false
                  val scheme = uri.scheme?.lowercase() ?: return false
                  if (uri.host.equals(VIRTUAL_HOST, ignoreCase = true)) {
                    return false
                  }
                  if (scheme == "blob" || scheme == "data" || scheme == "javascript") {
                    return false
                  }
                  if (scheme == "http" || scheme == "https" || scheme == "tel" || scheme == "sms" || scheme == "mailto" || scheme == "whatsapp") {
                    runCatching {
                      ctx.startActivity(Intent(Intent.ACTION_VIEW, uri))
                    }.onFailure {
                      coroutineScope.launch {
                        snackbarHostState.showSnackbar(ctx.getString(R.string.msg_cannot_open_link))
                      }
                    }
                    return true
                  }
                  return false
                }

                override fun onRenderProcessGone(
                  view: WebView?,
                  detail: RenderProcessGoneDetail?,
                ): Boolean {
                  webViewKey++
                  return true
                }
              }

            webChromeClient =
              object : WebChromeClient() {
                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                  loadProgress = newProgress
                  isLoading = newProgress < 100
                }

                override fun onShowFileChooser(
                  webView: WebView?,
                  filePathCallback: ValueCallback<Array<Uri>>?,
                  fileChooserParams: FileChooserParams?,
                ): Boolean {
                  pendingFileCallback?.onReceiveValue(null)
                  pendingFileCallback = filePathCallback
                  val acceptTypes =
                    fileChooserParams
                      ?.acceptTypes
                      ?.filter { it.isNotBlank() }
                      ?.toTypedArray()
                      ?.takeIf { it.isNotEmpty() }
                      ?: arrayOf("*/*")
                  return runCatching {
                    fileChooserLauncher.launch(acceptTypes)
                    true
                  }.getOrElse {
                    pendingFileCallback = null
                    false
                  }
                }

                override fun onPermissionRequest(request: PermissionRequest?) {
                  if (request == null) return
                  val resources = request.resources ?: emptyArray()
                  if (resources.contains(PermissionRequest.RESOURCE_VIDEO_CAPTURE)) {
                    val hasCamera =
                      ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) ==
                        PackageManager.PERMISSION_GRANTED
                    if (hasCamera) {
                      request.grant(arrayOf(PermissionRequest.RESOURCE_VIDEO_CAPTURE))
                    } else {
                      pendingWebPermission?.deny()
                      pendingWebPermission = request
                      cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                    }
                  } else {
                    request.deny()
                  }
                }
              }

            webViewRef = this
            loadUrl(ASSET_HTML_URL)
          }
        },
          update = { view ->
            canGoBack = view.canGoBack()
          },
        )
      }

      if (isLoading && loadProgress in 1..99) {
        LinearProgressIndicator(
          progress = { loadProgress / 100f },
          modifier = Modifier.fillMaxWidth().align(Alignment.TopCenter),
          color = ZionGold,
        )
      }
    }
  }
}
