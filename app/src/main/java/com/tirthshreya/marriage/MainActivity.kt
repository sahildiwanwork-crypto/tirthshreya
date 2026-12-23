package com.tirthshreya.marriage

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import org.json.JSONArray
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    companion object {
        private const val TARGET_URL = "https://tirthshreya.onrender.com/"
        private const val TARGET_HOST = "tirthshreya.onrender.com"
        private const val WAKEUP_HINT_DELAY_MS = 4000L
    }

    private lateinit var webView: WebView
    private lateinit var splashOverlay: LinearLayout
    private lateinit var splashStatusText: TextView
    private lateinit var offlineOverlay: LinearLayout
    private lateinit var offlineMessage: TextView
    private lateinit var btnFastGallery: LinearLayout

    private val mainHandler = Handler(Looper.getMainLooper())
    private val jsonExecutor = Executors.newSingleThreadExecutor()
    private var pendingPermissionRequest: PermissionRequest? = null
    private var fileChooserCallback: ValueCallback<Array<Uri>>? = null
    private var galleryDialog: GalleryViewerDialog? = null
    private var pageLoadedOnce = false
    private var mainFrameFailed = false

    private val wakeupHintRunnable = Runnable {
        if (splashOverlay.visibility == View.VISIBLE) {
            splashStatusText.text = getString(R.string.loading_wakeup)
        }
    }

    private val cameraPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val req = pendingPermissionRequest
        pendingPermissionRequest = null
        if (req == null) return@registerForActivityResult

        if (granted) {
            try {
                req.grant(arrayOf(PermissionRequest.RESOURCE_VIDEO_CAPTURE))
            } catch (_: Exception) {
                req.deny()
            }
        } else {
            req.deny()
            Toast.makeText(
                this,
                getString(R.string.camera_permission_needed),
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private val fileChooserLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val callback = fileChooserCallback
        fileChooserCallback = null
        if (callback == null) return@registerForActivityResult

        val results: Array<Uri>? = WebChromeClient.FileChooserParams.parseResult(
            result.resultCode,
            result.data
        )
        callback.onReceiveValue(results)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        ImageLoader.init(this)

        val root = findViewById<View>(R.id.rootContainer)
        webView = findViewById(R.id.webView)
        splashOverlay = findViewById(R.id.splashOverlay)
        splashStatusText = findViewById(R.id.splashStatusText)
        offlineOverlay = findViewById(R.id.offlineOverlay)
        offlineMessage = findViewById(R.id.offlineMessage)
        btnFastGallery = findViewById(R.id.btnFastGallery)

        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        btnFastGallery.setOnClickListener {
            openNativeAllGallery(PhotoApiClient.DEFAULT_EVENT_ID, "ALL")
        }

        findViewById<TextView>(R.id.retryButton).setOnClickListener {
            offlineOverlay.visibility = View.GONE
            showSplash()
            mainFrameFailed = false
            webView.loadUrl(TARGET_URL)
        }

        configureWebView()
        setupBackNavigation()

        showSplash()
        if (savedInstanceState == null) {
            webView.loadUrl(TARGET_URL)
        } else {
            webView.restoreState(savedInstanceState)
            hideSplash()
        }
    }

    private fun openNativeAllGallery(eventId: String, album: String) {
        val intent = Intent(this, NativeGalleryActivity::class.java).apply {
            putExtra(NativeGalleryActivity.EXTRA_EVENT_ID, eventId.ifBlank { PhotoApiClient.DEFAULT_EVENT_ID })
            putExtra(NativeGalleryActivity.EXTRA_INITIAL_ALBUM, album.ifBlank { "ALL" })
        }
        startActivity(intent)
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun configureWebView() {
        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(webView, true)
        }

        webView.apply {
            setBackgroundColor(ContextCompat.getColor(this@MainActivity, R.color.bg_dark))
            setLayerType(View.LAYER_TYPE_HARDWARE, null)
            isVerticalScrollBarEnabled = false
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS

            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                cacheMode = WebSettings.LOAD_DEFAULT
                mediaPlaybackRequiresUserGesture = false
                loadWithOverviewMode = true
                useWideViewPort = true
                setSupportZoom(true)
                builtInZoomControls = true
                displayZoomControls = false
                mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                allowFileAccess = false
                allowContentAccess = true
                javaScriptCanOpenWindowsAutomatically = false
            }

            addJavascriptInterface(AndroidBridge(), "AndroidBridge")

            setDownloadListener { url, _, contentDisposition, mimeType, _ ->
                val guessedName = URLUtil.guessFileName(url, contentDisposition, mimeType)
                    .ifBlank { "TS_${System.currentTimeMillis()}.jpg" }
                MediaSaver.saveToGallery(this@MainActivity, url, guessedName)
            }

            webViewClient = object : WebViewClient() {
                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                    super.onPageStarted(view, url, favicon)
                    mainFrameFailed = false
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    if (!mainFrameFailed && url != null && url.contains(TARGET_HOST)) {
                        pageLoadedOnce = true
                        offlineOverlay.visibility = View.GONE
                        injectEnhancements(view)
                        hideSplash()
                        btnFastGallery.visibility = View.VISIBLE
                    }
                }

                override fun shouldOverrideUrlLoading(
                    view: WebView?,
                    request: WebResourceRequest?
                ): Boolean {
                    val uri = request?.url ?: return false
                    val host = uri.host ?: return false

                    if (uri.path?.contains("/api/v1/drive/download/") == true) {
                        val fileName = uri.getQueryParameter("name")
                            ?: "TS_${System.currentTimeMillis()}.jpg"
                        MediaSaver.saveToGallery(this@MainActivity, uri.toString(), fileName)
                        return true
                    }

                    if (host == TARGET_HOST || host.endsWith(".$TARGET_HOST")) {
                        return false
                    }

                    return try {
                        startActivity(Intent(Intent.ACTION_VIEW, uri))
                        true
                    } catch (_: Exception) {
                        true
                    }
                }

                override fun onReceivedError(
                    view: WebView?,
                    request: WebResourceRequest?,
                    error: WebResourceError?
                ) {
                    super.onReceivedError(view, request, error)
                    if (request?.isForMainFrame == true) {
                        mainFrameFailed = true
                        hideSplash()
                        btnFastGallery.visibility = View.GONE
                        offlineMessage.text = getString(R.string.offline_desc)
                        offlineOverlay.visibility = View.VISIBLE
                    }
                }
            }

            webChromeClient = object : WebChromeClient() {
                override fun onPermissionRequest(request: PermissionRequest?) {
                    val req = request ?: return
                    runOnUiThread {
                        val wantsVideo = req.resources.contains(PermissionRequest.RESOURCE_VIDEO_CAPTURE)
                        if (!wantsVideo) {
                            req.deny()
                            return@runOnUiThread
                        }
                        val granted = ContextCompat.checkSelfPermission(
                            this@MainActivity,
                            Manifest.permission.CAMERA
                        ) == PackageManager.PERMISSION_GRANTED

                        if (granted) {
                            try {
                                req.grant(arrayOf(PermissionRequest.RESOURCE_VIDEO_CAPTURE))
                            } catch (_: Exception) {
                                req.deny()
                            }
                        } else {
                            pendingPermissionRequest?.deny()
                            pendingPermissionRequest = req
                            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                        }
                    }
                }

                override fun onPermissionRequestCanceled(request: PermissionRequest?) {
                    if (pendingPermissionRequest == request) {
                        pendingPermissionRequest = null
                    }
                }

                override fun onShowFileChooser(
                    webView: WebView?,
                    filePathCallback: ValueCallback<Array<Uri>>?,
                    fileChooserParams: FileChooserParams?
                ): Boolean {
                    fileChooserCallback?.onReceiveValue(null)
                    fileChooserCallback = filePathCallback
                    return try {
                        val intent = fileChooserParams?.createIntent() ?: return false
                        fileChooserLauncher.launch(intent)
                        true
                    } catch (_: Exception) {
                        fileChooserCallback = null
                        false
                    }
                }
            }
        }
    }

    private fun setupBackNavigation() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                val dlg = galleryDialog
                if (dlg != null && dlg.isShowing) {
                    dlg.dismiss()
                    return
                }

                if (!pageLoadedOnce) {
                    finish()
                    return
                }

                webView.evaluateJavascript(
                    """
                    (function(){
                      var cam = document.getElementById('cameraBox');
                      if (cam && cam.classList.contains('open')) {
                        if (typeof closeCamera === 'function') closeCamera();
                        else cam.classList.remove('open');
                        return 'handled';
                      }
                      var lb = document.getElementById('lightbox');
                      if (lb && lb.classList.contains('open')) {
                        if (typeof closeLightbox === 'function') closeLightbox();
                        else lb.classList.remove('open');
                        return 'handled';
                      }
                      return 'none';
                    })();
                    """.trimIndent()
                ) { result ->
                    if (result != null && result.contains("handled")) {
                        return@evaluateJavascript
                    }
                    if (webView.canGoBack()) {
                        webView.goBack()
                    } else {
                        isEnabled = false
                        onBackPressedDispatcher.onBackPressed()
                    }
                }
            }
        })
    }

    private fun showSplash() {
        mainHandler.removeCallbacks(wakeupHintRunnable)
        splashStatusText.text = getString(R.string.loading_default)
        splashOverlay.alpha = 1f
        splashOverlay.visibility = View.VISIBLE
        btnFastGallery.visibility = View.GONE
        mainHandler.postDelayed(wakeupHintRunnable, WAKEUP_HINT_DELAY_MS)
    }

    private fun hideSplash() {
        mainHandler.removeCallbacks(wakeupHintRunnable)
        if (splashOverlay.visibility == View.VISIBLE) {
            splashOverlay.animate()
                .alpha(0f)
                .setDuration(260L)
                .withEndAction { splashOverlay.visibility = View.GONE }
                .start()
        }
    }

    private fun injectEnhancements(view: WebView?) {
        val js = """
            (function() {
              if (window.__tsAppEnhanced) return;
              window.__tsAppEnhanced = true;

              // 1. Reduce GPU blur overhead, show full uncropped photos & smooth scrolling
              var style = document.createElement('style');
              style.textContent = [
                'html, body { -webkit-tap-highlight-color: transparent; overscroll-behavior-y: contain; padding-bottom: 78px !important; }',
                '.card { backdrop-filter: none !important; -webkit-backdrop-filter: none !important; background: rgba(20, 23, 36, 0.92) !important; }',
                '.photo-card { content-visibility: auto; contain-intrinsic-size: 230px; will-change: auto; transform: translateZ(0); }',
                '.photo-wrap { background: #111420 !important; aspect-ratio: 4 / 3 !important; display: flex !important; align-items: center !important; justify-content: center !important; }',
                '.photo-wrap img { width: 100% !important; height: 100% !important; object-fit: contain !important; transition: opacity 0.2s ease; }',
                'button, a, .filter-pill { touch-action: manipulation; }'
              ].join('\n');
              document.head.appendChild(style);

              var vp = document.querySelector('meta[name="viewport"]');
              if (vp) {
                vp.setAttribute('content', 'width=device-width, initial-scale=1.0, user-scalable=yes');
              }

              function absUrl(u) {
                try { return new URL(u, window.location.href).href; }
                catch (e) { return u || ''; }
              }

              function toThumb(u) {
                if (u && u.indexOf('drive.google.com/thumbnail') !== -1 && u.indexOf('sz=w1600') !== -1) {
                  return u.replace('sz=w1600', 'sz=w400');
                }
                return u;
              }

              // 2. Optimize small card thumbnails (w400 = 10x faster!) while keeping w1600 for fullscreen
              function optimizeThumbs() {
                var imgs = document.querySelectorAll('#gallery .photo-card .photo-wrap img');
                for (var i = 0; i < imgs.length; i++) {
                  var im = imgs[i];
                  if (im.dataset.tsOptimized) continue;
                  im.dataset.tsOptimized = '1';
                  var raw = im.getAttribute('src') || '';
                  if (raw.indexOf('sz=w1600') !== -1) {
                    im.dataset.tsFull = raw;
                    im.setAttribute('src', toThumb(raw));
                  }
                }
              }

              // 3. Auto-load next batch seamlessly when scrolling near Load More button
              var autoLoadLocked = false;
              function setupAutoLoad() {
                var btn = document.getElementById('loadMoreBtn');
                if (!btn || btn.dataset.tsObserved || !('IntersectionObserver' in window)) return;
                btn.dataset.tsObserved = '1';
                var io = new IntersectionObserver(function(entries) {
                  for (var i = 0; i < entries.length; i++) {
                    if (entries[i].isIntersecting && !autoLoadLocked && !btn.disabled && btn.offsetParent !== null) {
                      autoLoadLocked = true;
                      btn.click();
                      setTimeout(function() { autoLoadLocked = false; }, 1200);
                    }
                  }
                }, { rootMargin: '400px 0px' });
                io.observe(btn);
              }

              var mo = new MutationObserver(function() {
                optimizeThumbs();
                setupAutoLoad();
              });
              mo.observe(document.body, { childList: true, subtree: true });
              optimizeThumbs();
              setupAutoLoad();

              function getActiveEventId() {
                var sel = document.querySelector('select');
                return (sel && sel.value) ? sel.value : 'wedding_2026';
              }

              function collectGalleryItems(fallbackPreview, fallbackDownload, fallbackName) {
                var cards = Array.prototype.slice.call(document.querySelectorAll('#gallery .photo-card'));
                var items = [];
                var fp = fallbackPreview ? absUrl(fallbackPreview) : '';
                var fd = fallbackDownload ? absUrl(fallbackDownload) : '';

                for (var i = 0; i < cards.length; i++) {
                  var card = cards[i];
                  var img = card.querySelector('.photo-wrap img') || card.querySelector('img');
                  var dl = card.querySelector('a[href*="/download/"]') || card.querySelector('a[download]');
                  var tag = card.querySelector('.album-tag');
                  var rawSrc = img ? (img.dataset.tsFull || img.getAttribute('src') || img.getAttribute('data-src') || img.currentSrc || '') : '';
                  var pUrl = rawSrc ? absUrl(rawSrc) : '';
                  var dUrl = dl ? absUrl(dl.getAttribute('href') || '') : pUrl;
                  var name = (dl && dl.getAttribute('download')) || (img && img.getAttribute('alt')) || ('photo_' + (i + 1) + '.jpg');
                  var album = tag ? (tag.getAttribute('title') || tag.textContent || '') : '';

                  if (!pUrl) continue;
                  items.push({ previewUrl: pUrl, downloadUrl: dUrl, fileName: name, albumName: album });
                }

                var matchedIdx = -1;
                if (fd) {
                  for (var j = 0; j < items.length; j++) {
                    if (items[j].downloadUrl === fd) { matchedIdx = j; break; }
                  }
                }
                if (matchedIdx === -1 && fp) {
                  for (var k = 0; k < items.length; k++) {
                    if (items[k].previewUrl === fp || toThumb(items[k].previewUrl) === fp) { matchedIdx = k; break; }
                  }
                }
                if (matchedIdx === -1 && fallbackName) {
                  for (var m = 0; m < items.length; m++) {
                    if (items[m].fileName === fallbackName) { matchedIdx = m; break; }
                  }
                }

                if (items.length === 0 && fp) {
                  items.push({
                    previewUrl: fp,
                    downloadUrl: fd || fp,
                    fileName: fallbackName || 'wedding_photo.jpg',
                    albumName: ''
                  });
                  matchedIdx = 0;
                }
                return { items: items, index: matchedIdx >= 0 ? matchedIdx : 0 };
              }

              // Detect whether we're browsing All Photos (enable full 8,558 pagination in native viewer)
              function detectPaginationInfo() {
                var btn = document.getElementById('loadMoreBtn');
                if (!btn) return { paginate: false, eventId: getActiveEventId(), album: 'ALL', total: 0 };
                var titleEl = document.querySelector('#galleryCard h2, .gallery-title, h2');
                var totalMatch = document.body.innerText.match(/All Photos\s*\((\d+)\)/i);
                var total = totalMatch ? parseInt(totalMatch[1], 10) : 0;
                var activePill = document.querySelector('#albumFilters .filter-pill.active');
                var rawAlbum = activePill ? (activePill.dataset.album || activePill.textContent || '') : 'ALL';
                if (rawAlbum === 'All Folders' || !rawAlbum) rawAlbum = 'ALL';
                return {
                  paginate: true,
                  eventId: getActiveEventId(),
                  album: rawAlbum,
                  total: total
                };
              }

              // 4. Override openLightbox -> native ViewPager2 swipe & pinch viewer (with full 8,558 auto-pagination!)
              var origOpenLightbox = window.openLightbox;
              window.openLightbox = function(previewUrl, downloadUrl, fileName) {
                if (window.AndroidBridge && typeof window.AndroidBridge.openGalleryWithPaging === 'function') {
                  var payload = collectGalleryItems(previewUrl, downloadUrl, fileName);
                  var meta = detectPaginationInfo();
                  if (payload.items.length > 0) {
                    window.AndroidBridge.openGalleryWithPaging(
                      JSON.stringify(payload.items),
                      payload.index,
                      meta.paginate,
                      meta.eventId,
                      meta.album,
                      meta.total
                    );
                    return;
                  }
                }
                if (typeof origOpenLightbox === 'function') {
                  origOpenLightbox.apply(this, arguments);
                }
              };

              // 5. Route footer "Save" links directly to Phone Gallery with w1600 fallback
              document.addEventListener('click', function(e) {
                var a = e.target.closest && e.target.closest('a[href*="/api/v1/drive/download/"], a[download]');
                if (!a) return;
                var href = a.getAttribute('href');
                if (!href) return;
                var card = a.closest && a.closest('.photo-card');
                var img = card ? (card.querySelector('.photo-wrap img') || card.querySelector('img')) : null;
                var fallback = img ? absUrl(img.dataset.tsFull || img.getAttribute('src') || '') : '';
                var fileName = a.getAttribute('download') || (img && img.getAttribute('alt')) || 'TS_photo.jpg';
                if (window.AndroidBridge && typeof window.AndroidBridge.downloadPhotoWithFallback === 'function') {
                  e.preventDefault();
                  e.stopPropagation();
                  window.AndroidBridge.downloadPhotoWithFallback(absUrl(href), fallback, fileName);
                } else if (window.AndroidBridge && typeof window.AndroidBridge.downloadPhoto === 'function') {
                  e.preventDefault();
                  e.stopPropagation();
                  window.AndroidBridge.downloadPhoto(absUrl(href), fileName);
                }
              }, true);
            })();
        """.trimIndent()
        view?.evaluateJavascript(js, null)
    }

    inner class AndroidBridge {
        @JavascriptInterface
        fun openGalleryWithPaging(
            itemsJson: String,
            startIndex: Int,
            paginate: Boolean,
            eventId: String,
            album: String,
            totalHint: Int
        ) {
            // Parse potentially large JSON off the UI thread
            jsonExecutor.execute {
                try {
                    val arr = JSONArray(itemsJson)
                    val list = ArrayList<PhotoItem>(arr.length())
                    for (i in 0 until arr.length()) {
                        val obj = arr.getJSONObject(i)
                        val preview = obj.optString("previewUrl")
                        val download = obj.optString("downloadUrl").ifBlank { preview }
                        val fileName = obj.optString("fileName").ifBlank { "TS_${i + 1}.jpg" }
                        val albumName = obj.optString("albumName")
                        if (preview.isNotBlank()) {
                            list.add(
                                PhotoItem(
                                    previewUrl = preview,
                                    downloadUrl = download,
                                    fileName = fileName,
                                    albumName = albumName,
                                    thumbUrl = PhotoItem.toThumbUrl(preview)
                                )
                            )
                        }
                    }
                    if (list.isEmpty()) return@execute

                    mainHandler.post {
                        galleryDialog?.dismiss()
                        val safeEvent = eventId.ifBlank { PhotoApiClient.DEFAULT_EVENT_ID }
                        val safeAlbum = album.ifBlank { "ALL" }
                        val dlg = if (paginate) {
                            GalleryViewerDialog(
                                context = this@MainActivity,
                                initialPhotos = list,
                                startIndex = startIndex,
                                totalCountOverride = maxOf(totalHint, list.size),
                                onNeedMore = { currentCount, callback ->
                                    PhotoApiClient.fetchPhotosPage(
                                        context = this@MainActivity,
                                        eventId = safeEvent,
                                        album = safeAlbum,
                                        offset = currentCount,
                                        limit = PhotoApiClient.PAGE_LIMIT
                                    ) { result ->
                                        if (result == null) {
                                            callback(emptyList(), totalHint)
                                        } else {
                                            callback(result.photos, result.total)
                                        }
                                    }
                                }
                            )
                        } else {
                            GalleryViewerDialog(this@MainActivity, list, startIndex)
                        }
                        galleryDialog = dlg
                        dlg.show()
                    }
                } catch (_: Exception) {
                    mainHandler.post {
                        Toast.makeText(
                            this@MainActivity,
                            "Could not open viewer",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            }
        }

        @JavascriptInterface
        fun openAllGallery(eventId: String, album: String) {
            mainHandler.post { openNativeAllGallery(eventId, album) }
        }

        @JavascriptInterface
        fun downloadPhoto(url: String, fileName: String) {
            mainHandler.post {
                MediaSaver.saveToGallery(this@MainActivity, url, fileName)
            }
        }

        @JavascriptInterface
        fun downloadPhotoWithFallback(url: String, fallbackUrl: String, fileName: String) {
            mainHandler.post {
                MediaSaver.saveToGallery(
                    this@MainActivity,
                    primaryUrl = url,
                    rawFileName = fileName,
                    fallbackUrl = fallbackUrl.takeIf { it.isNotBlank() }
                )
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        webView.saveState(outState)
    }

    override fun onResume() {
        super.onResume()
        webView.onResume()
    }

    override fun onPause() {
        webView.onPause()
        CookieManager.getInstance().flush()
        super.onPause()
    }

    override fun onDestroy() {
        mainHandler.removeCallbacksAndMessages(null)
        galleryDialog?.dismiss()
        galleryDialog = null
        pendingPermissionRequest?.deny()
        pendingPermissionRequest = null
        webView.destroy()
        super.onDestroy()
    }
}
