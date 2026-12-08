package com.tubetv.browser.player

/**
 * Lightweight injected JavaScript for:
 * 1. Suppressing popunders (`window.open` & target="_blank" hijackers)
 * 2. Detecting `<video>` / `<source>` / HLS / DASH / MP4 streams and multi-quality variants
 * 3. Muting/skipping in-page video ads if user watches inside WebView
 * 4. Injecting cosmetic ad-hiding CSS safely
 */
object PageScripts {

    const val JS_BRIDGE_NAME = "TubeTvBridge"

    const val TUBE_HELPER_JS = """
(function() {
  if (window.__tubeTvInstalled) return;
  window.__tubeTvInstalled = true;

  var bridge = window.TubeTvBridge;
  function report(url, label, isPlay) {
    if (!bridge || !url || typeof url !== 'string') return;
    if (url.indexOf('http') !== 0) return;
    try {
      var title = document.title || '';
      bridge.onStreamFound(url, label || '', title, !!isPlay);
    } catch (e) {}
  }

  // 1. Popunder suppression
  try {
    window.open = function() {
      if (bridge && bridge.onPopupBlocked) {
        try { bridge.onPopupBlocked(); } catch (e) {}
      }
      return null;
    };
  } catch (e) {}

  // 2. Inspect <video> and <source> elements
  function scanVideoElement(video, isPlay) {
    if (!video) return;
    try {
      if (video.currentSrc) {
        report(video.currentSrc, video.getAttribute('label') || video.getAttribute('data-quality') || '', isPlay);
      }
      if (video.src) {
        report(video.src, video.getAttribute('label') || video.getAttribute('data-quality') || '', isPlay);
      }
      var sources = video.querySelectorAll('source');
      for (var i = 0; i < sources.length; i++) {
        var s = sources[i];
        var lbl = s.getAttribute('label') || s.getAttribute('title') || s.getAttribute('res') || s.getAttribute('size') || s.getAttribute('data-res') || '';
        report(s.src || s.getAttribute('src'), lbl, false);
      }
    } catch (e) {}
  }

  function scanAllVideos() {
    try {
      var videos = document.querySelectorAll('video');
      for (var i = 0; i < videos.length; i++) {
        scanVideoElement(videos[i], false);
      }
    } catch (e) {}
  }

  // 3. Hook HTMLMediaElement.prototype.play for instant native player handoff
  try {
    var origPlay = HTMLMediaElement.prototype.play;
    HTMLMediaElement.prototype.play = function() {
      var el = this;
      try {
        // Skip / mute obvious in-page ad video elements
        var cls = ((el.className || '') + ' ' + (el.id || '')).toLowerCase();
        var src = (el.currentSrc || el.src || '').toLowerCase();
        if (cls.indexOf('preroll') >= 0 || cls.indexOf('vast') >= 0 || src.indexOf('preroll') >= 0) {
          el.muted = true;
          if (el.duration && isFinite(el.duration) && el.duration > 1) {
            el.currentTime = el.duration - 0.1;
          }
          return Promise.resolve();
        }
        scanVideoElement(el, true);
      } catch (e) {}
      return origPlay.apply(this, arguments);
    };
  } catch (e) {}

  // 4. Sniff fetch & XHR for .m3u8 / .mpd / .mp4 manifests
  function checkNetworkStr(url) {
    if (!url || typeof url !== 'string') return;
    var low = url.toLowerCase();
    if (low.indexOf('.m3u8') >= 0 || low.indexOf('.mpd') >= 0 || low.indexOf('.mp4') >= 0) {
      report(url, '', false);
    }
  }

  try {
    if (window.fetch) {
      var origFetch = window.fetch;
      window.fetch = function(input) {
        try {
          var u = typeof input === 'string' ? input : (input && input.url);
          checkNetworkStr(u);
        } catch (e) {}
        return origFetch.apply(this, arguments);
      };
    }
  } catch (e) {}

  try {
    var origOpen = XMLHttpRequest.prototype.open;
    XMLHttpRequest.prototype.open = function(method, url) {
      try { checkNetworkStr(url); } catch (e) {}
      return origOpen.apply(this, arguments);
    };
  } catch (e) {}

  // 5. Watch for dynamically added <video> / <source>
  try {
    var observer = new MutationObserver(function(mutations) {
      for (var i = 0; i < mutations.length; i++) {
        var added = mutations[i].addedNodes;
        for (var j = 0; j < added.length; j++) {
          var node = added[j];
          if (!node || node.nodeType !== 1) continue;
          if (node.tagName === 'VIDEO') {
            scanVideoElement(node, false);
          } else if (node.tagName === 'SOURCE' && node.parentElement) {
            scanVideoElement(node.parentElement, false);
          } else if (node.querySelectorAll) {
            var vids = node.querySelectorAll('video');
            for (var k = 0; k < vids.length; k++) scanVideoElement(vids[k], false);
          }
        }
      }
    });
    if (document.documentElement) {
      observer.observe(document.documentElement, { childList: true, subtree: true });
    }
  } catch (e) {}

  scanAllVideos();
})();
"""

    fun buildCosmeticCssInjectionJs(css: String): String {
        if (css.isBlank()) return ""
        val escaped = css
            .replace("\\", "\\\\")
            .replace("'", "\\'")
            .replace("\n", "\\n")
            .replace("\r", "")
        return """
(function() {
  var id = '__tubetv_adblock_css';
  var existing = document.getElementById(id);
  if (existing) return;
  var style = document.createElement('style');
  style.id = id;
  style.type = 'text/css';
  style.textContent = '$escaped';
  (document.head || document.documentElement).appendChild(style);
})();
""".trimIndent()
    }
}
