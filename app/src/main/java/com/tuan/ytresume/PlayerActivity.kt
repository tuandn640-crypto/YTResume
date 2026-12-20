package com.tuan.ytresume

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Bitmap
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.webkit.*
import android.widget.Toast
import java.io.ByteArrayInputStream

class PlayerActivity : Activity() {
    private lateinit var web: WebView
    private var savedToast = false
    private lateinit var root: FrameLayout
    private var customView: View? = null
    private var customCallback: WebChromeClient.CustomViewCallback? = null

    // Chặn request quảng cáo / theo dõi quảng cáo
    private val blocked = listOf(
        "doubleclick.net", "googlesyndication.com", "googleadservices.com",
        "adservice.google", "/pagead/", "/api/stats/ads", "/ptracking",
        "/get_midroll_info", "/youtubei/v1/player/ad_break", "ad_break",
        "google-analytics.com/collect", "/api/stats/atr"
    )

    private fun isAd(url: String) = blocked.any { url.contains(it) }

    private fun fmt(sec: Double): String {
        val s = sec.toInt()
        return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s % 3600 / 60, s % 60)
        else "%d:%02d".format(s / 60, s % 60)
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent.getStringExtra("id") ?: run { finish(); return }

        web = BgWebView(this)
        root = FrameLayout(this)
        root.addView(web, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        setContentView(root)
        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            userAgentString = userAgentString.replace("; wv", "")
        }
        CookieManager.getInstance().setAcceptCookie(true)

        web.addJavascriptInterface(object {
            @JavascriptInterface
            fun save(vid: String, pos: Double, dur: Double, title: String) {
                if (vid.isNotEmpty() && dur > 0) {
                    Store.update(this@PlayerActivity, vid, pos, dur, title)
                    if (!savedToast) {
                        savedToast = true
                        runOnUiThread {
                            Toast.makeText(this@PlayerActivity, "Đã lưu tiến độ", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }

            @JavascriptInterface
            fun log(msg: String) {
                runOnUiThread { Toast.makeText(this@PlayerActivity, msg, Toast.LENGTH_SHORT).show() }
            }

            @JavascriptInterface
            fun getStart(vid: String): String {
                val p = Store.startPos(this@PlayerActivity, vid)
                if (p > 1) runOnUiThread {
                    Toast.makeText(this@PlayerActivity, "Tiếp tục từ ${fmt(p)}", Toast.LENGTH_SHORT).show()
                }
                return p.toString()
            }
        }, "Android")

        web.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(v: WebView, r: WebResourceRequest): WebResourceResponse? {
                if (isAd(r.url.toString())) {
                    return WebResourceResponse("text/plain", "utf-8", 204, "No Content",
                        emptyMap(), ByteArrayInputStream(ByteArray(0)))
                }
                return null
            }

            override fun onPageFinished(v: WebView, url: String) {
                v.evaluateJavascript(SCRIPT, null)
            }
        }

        // Cho phép nút toàn màn hình của YouTube
        web.webChromeClient = object : WebChromeClient() {
            override fun onShowCustomView(view: View, callback: CustomViewCallback) {
                if (customView != null) { callback.onCustomViewHidden(); return }
                customView = view
                customCallback = callback
                web.visibility = View.GONE
                root.addView(view, FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                hideSystemBars()
                requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            }

            override fun onHideCustomView() = exitFullscreen()
        }

        // Cách 1: nhờ chính YouTube bắt đầu tại mốc đã lưu (tham số t=)
        val start = Store.startPos(this, id).toInt()
        val url = if (start > 5) "https://m.youtube.com/watch?v=$id&t=${start}s"
                  else "https://m.youtube.com/watch?v=$id"
        web.loadUrl(url)
        startForegroundService(Intent(this, PlaybackService::class.java))
    }

    private fun saveNow() {
        web.evaluateJavascript("window.__ytSaveNow && window.__ytSaveNow()", null)
    }

    override fun onPause() {
        saveNow()
        // Không gọi web.onPause() để video vẫn phát khi thu nhỏ / tắt màn hình
        web.evaluateJavascript("window.__bg=true", null)
        web.resumeTimers()
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        web.onResume()
        web.evaluateJavascript("window.__bg=false", null)
    }

    @Suppress("DEPRECATION")
    private fun hideSystemBars() {
        window.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                or View.SYSTEM_UI_FLAG_FULLSCREEN
                or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION)
    }

    @Suppress("DEPRECATION")
    private fun exitFullscreen() {
        val v = customView ?: return
        root.removeView(v)
        customView = null
        customCallback?.onCustomViewHidden()
        customCallback = null
        web.visibility = View.VISIBLE
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_VISIBLE
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    }

    // Thoát hẳn về danh sách (không lùi trong lịch sử WebView) để luôn lưu tiến độ
    override fun onBackPressed() {
        if (customView != null) { exitFullscreen(); return }
        saveNow()
        super.onBackPressed()
    }

    override fun onDestroy() {
        stopService(Intent(this, PlaybackService::class.java))
        web.destroy()
        super.onDestroy()
    }

    companion object {
        private val SCRIPT = """
(function(){
  if (window.__yr) return; window.__yr = true;

  // Giả vờ trang luôn hiển thị để YouTube không tự tạm dừng khi app chạy nền
  try {
    Object.defineProperty(document, 'hidden', {get: function(){ return false; }, configurable: true});
    Object.defineProperty(document, 'webkitHidden', {get: function(){ return false; }, configurable: true});
    Object.defineProperty(document, 'visibilityState', {get: function(){ return 'visible'; }, configurable: true});
    Object.defineProperty(document, 'webkitVisibilityState', {get: function(){ return 'visible'; }, configurable: true});
    ['visibilitychange', 'webkitvisibilitychange'].forEach(function(n){
      window.addEventListener(n, function(e){ e.stopImmediatePropagation(); }, true);
      document.addEventListener(n, function(e){ e.stopImmediatePropagation(); }, true);
    });
  } catch (e) {}

  // Khi app ở nền (window.__bg = true): bỏ qua lệnh pause và tự phát lại nếu video bị dừng
  try {
    var origPause = HTMLMediaElement.prototype.pause;
    HTMLMediaElement.prototype.pause = function(){
      if (window.__bg && !this.ended) return;
      return origPause.apply(this, arguments);
    };
    document.addEventListener('pause', function(e){
      var m = e.target;
      if (window.__bg && m && m.tagName === 'VIDEO' && !m.ended){
        var pr = m.play();
        if (pr && pr.catch) pr.catch(function(){});
      }
    }, true);
  } catch (e) {}

  try {
  var css = document.createElement('style');
  css.textContent =
    'ytm-promoted-sparkles-web-renderer, ytm-companion-slot, ytm-promoted-video-renderer,' +
    'ad-slot-renderer, ytm-statement-banner-renderer, .ytp-ad-overlay-container,' +
    '.ytp-ad-module, .video-ads, ytd-ad-slot-renderer, #player-ads,' +
    '.ytp-featured-product, ytm-brand-video-singleton-renderer' +
    '{display:none !important}';
  (document.head || document.documentElement).appendChild(css);
  } catch (e) {}
  Android.log('Đã bật chặn quảng cáo + tiếp tục xem');

  var curId = '', resumed = false, canSave = false, start = 0, tries = 0, mutedByUs = false, loadedAt = 0;

  function vidId(){
    var m = location.href.match(/[?&]v=([A-Za-z0-9_-]{11})/);
    if (m) return m[1];
    m = location.href.match(/\/shorts\/([A-Za-z0-9_-]{11})/);
    return m ? m[1] : '';
  }

  function title(){ return (document.title || '').replace(/ - YouTube$/, ''); }

  window.__ytSaveNow = function(){
    if (!canSave) return;
    var v = document.querySelector('video'), p = document.querySelector('.html5-video-player');
    if (!v || !curId || !isFinite(v.duration) || v.duration <= 0) return;
    if (p && p.classList.contains('ad-showing')) return;
    if (v.currentTime < 1 && start > 1) return;
    Android.save(curId, v.currentTime, v.duration, title());
  };

  setInterval(function(){
    var id = vidId();
    if (id !== curId){
      curId = id; resumed = false; tries = 0; loadedAt = 0;
      start = id ? (parseFloat(Android.getStart(id)) || 0) : 0;
      canSave = (start <= 1);
    }
    var v = document.querySelector('video');
    if (!v) return;
    var p = document.querySelector('.html5-video-player');
    var ad = p && p.classList.contains('ad-showing');

    if (ad){
      if (!v.muted){ v.muted = true; mutedByUs = true; }
      if (isFinite(v.duration) && v.duration > 0) v.currentTime = v.duration;
      var b = document.querySelector('.ytp-ad-skip-button, .ytp-skip-ad-button, .ytp-ad-skip-button-modern, .ytp-ad-skip-button-container button');
      if (b) b.click();
      var o = document.querySelector('.ytp-ad-overlay-close-button');
      if (o) o.click();
      return;
    }
    if (mutedByUs){ v.muted = false; mutedByUs = false; }

    if (isFinite(v.duration) && v.duration > 0){
      if (start > 1){
        if (!loadedAt) loadedAt = Date.now();
        var near = Math.abs(v.currentTime - start) <= 3;
        if (!resumed){
          if (!near && tries < 30){
            v.currentTime = start;
            tries++;
            return;
          }
          resumed = true;
          Android.log(near ? 'Đã tua tới mốc đã lưu' : 'Không tua được (đang ở ' + Math.floor(v.currentTime) + ' giây)');
          v.play();
        } else if (!canSave && v.currentTime < start - 3 && Date.now() - loadedAt < 20000){
          // YouTube tự đặt lại về đầu: tua lại trong 20 giây đầu
          v.currentTime = start;
        }
      } else if (!resumed){
        resumed = true;
        v.play();
      }
    }

    // Chỉ bắt đầu lưu khi đã tới đúng mốc, tránh ghi đè tiến độ cũ bằng 0
    if (resumed && !canSave && v.currentTime >= start - 3) canSave = true;
  }, 500);

  setInterval(function(){ if (resumed) window.__ytSaveNow(); }, 2000);
})();
""".trimIndent()
    }
}

/** WebView không bị Android coi là "đã ẩn" khi app thu nhỏ / tắt màn hình, để âm thanh không bị ngắt. */
class BgWebView(context: Context) : WebView(context) {
    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(View.VISIBLE)
    }
}
