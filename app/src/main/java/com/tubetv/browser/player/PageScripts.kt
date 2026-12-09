package com.tubetv.browser.player

/**
 * Injected JavaScript running in WebView's page world (unaffected by external CSP policies) for:
 * 1. Suppressing popunders (`window.open`)
 * 2. Deep extraction of `<video>` / `<source>` / HLS / DASH / MP4 streams, inline configs, and `/get_media` APIs
 * 3. Instant auto-launch handoff to fullscreen ExoPlayer as soon as a video page loads
 * 4. Injecting cosmetic ad-hiding CSS safely
 */
object PageScripts {

    const val JS_BRIDGE_NAME = "TubeTvBridge"

    const val TUBE_HELPER_JS = """
(function() {
  if (window.__tubeTvInstalled) {
    if (window.__tubeTvScanNow) window.__tubeTvScanNow();
    return;
  }
  window.__tubeTvInstalled = true;

  var bridge = window.TubeTvBridge;
  var seenUrls = Object.create(null);
  var fetchedApis = Object.create(null);
  var postedCount = 0;
  var nudgedPlay = false;
  var scanTimers = [];

  var PLAYER_OBJ_KEYS = {
    mediaDefinitions: true, sources: true, files: true, qualities: true, qualityItems: true,
    xplayerSettings: true, hls: true, standard: true, h264: true, av1: true, mp4: true,
    fallback: true, videoModel: true, player: true, video: true, stream: true, streams: true,
    stream_data: true, playlist: true, formats: true, urls: true, media: true, defaultQuality: true
  };

  var INLINE_MEDIA_REGEX = /https?:(?:\/|\\\/){2}[^"'\s<>\\]+?\.(?:m3u8|mpd|mp4)(?:\?[^"'\s<>\\]*)?/gi;
  var INLINE_API_REGEX = /(?:https?:(?:\/|\\\/){2}[^"'\s<>\\]+)?(?:\/|\\\/)(?:video(?:\/|\\\/))?get_?media\?[^"'\s<>\\]+/gi;

  function cleanUrl(u) {
    if (!u || typeof u !== 'string') return '';
    return u
      .replace(/\\\//g, '/')
      .replace(/\\u002f/gi, '/')
      .replace(/\\u0026/gi, '&')
      .replace(/&amp;/g, '&')
      .trim()
      .replace(/[\\"'\)\]\};,]+$/, '');
  }

  function isMediaUrl(u) {
    if (!u || typeof u !== 'string') return false;
    var low = u.toLowerCase();
    if (low.indexOf('http://') !== 0 && low.indexOf('https://') !== 0) return false;
    var path = low.split('?')[0].split('#')[0];
    if (path.endsWith('.ts') || path.endsWith('.m4s') || path.endsWith('.cmfv') || path.endsWith('.cmfa') ||
        path.endsWith('.jpg') || path.endsWith('.jpeg') || path.endsWith('.png') || path.endsWith('.webp') ||
        path.endsWith('.gif') || path.endsWith('.css') || path.endsWith('.js') || path.endsWith('.json') ||
        path.endsWith('.html') || path.endsWith('.htm') || path.endsWith('.xml')) return false;
    if (low.indexOf('/get_media') >= 0 || low.indexOf('/getmedia') >= 0 ||
        low.indexOf('preview') >= 0 || low.indexOf('videopreview') >= 0 || low.indexOf('mp4_preview') >= 0 ||
        low.indexOf('t-preview') >= 0 || low.indexOf('/previews/') >= 0 || low.indexOf('small.mp4') >= 0 ||
        low.indexOf('trailer') >= 0 || low.indexOf('_mini') >= 0 || low.indexOf('thumb') >= 0 ||
        low.indexOf('sprite') >= 0 || low.indexOf('preroll') >= 0 || low.indexOf('vast') >= 0 ||
        low.indexOf('vmap') >= 0) return false;
    return path.endsWith('.m3u8') || path.endsWith('.mpd') || path.endsWith('.mp4') ||
      path.endsWith('.webm') || path.endsWith('.mkv') || path.endsWith('.mov') ||
      low.indexOf('.m3u8?') >= 0 || low.indexOf('.mpd?') >= 0 || low.indexOf('.mp4?') >= 0 ||
      low.indexOf('format=hls') >= 0 || low.indexOf('format=dash') >= 0 || low.indexOf('mime=video') >= 0;
  }

  function report(url, label, isPlay) {
    if (!bridge || !url || typeof url !== 'string') return;
    var clean = cleanUrl(url);
    if (!isMediaUrl(clean)) return;
    var lbl = String(label || '');
    var key = clean + '|' + lbl;
    if (seenUrls[key] && !isPlay) return;
    seenUrls[key] = true;
    postedCount++;
    try {
      var title = document.title || '';
      bridge.onStreamFound(clean, lbl, title, !!isPlay);
    } catch (e) {}
  }

  function maybeFetchMediaApi(rawUrl) {
    var clean = cleanUrl(rawUrl);
    if (!clean) return;
    if (clean.indexOf('/') === 0) {
      clean = location.origin + clean;
    }
    if (clean.indexOf('http://') !== 0 && clean.indexOf('https://') !== 0) return;
    var low = clean.toLowerCase();
    if (low.indexOf('/get_media') < 0 && low.indexOf('/getmedia') < 0) return;
    if (fetchedApis[clean]) return;
    try {
      if (new URL(clean).origin !== location.origin) return;
    } catch (e) { return; }
    fetchedApis[clean] = true;
    if (window.fetch) {
      window.fetch(clean, { credentials: 'include' }).then(function(resp) {
        if (!resp || !resp.ok) return null;
        return resp.text();
      }).then(function(txt) {
        if (txt) scanResponsePayload(txt);
      }).catch(function() {});
    }
  }

  function scanTextForUrls(text) {
    if (!text || typeof text !== 'string' || text.length > 1500000) return;
    var hasMedia = text.indexOf('.m3u8') >= 0 || text.indexOf('.mpd') >= 0 || text.indexOf('.mp4') >= 0;
    var hasApi = text.indexOf('get_media') >= 0 || text.indexOf('getmedia') >= 0;
    if (!hasMedia && !hasApi) return;

    if (hasMedia) {
      INLINE_MEDIA_REGEX.lastIndex = 0;
      var m;
      var hits = 0;
      while ((m = INLINE_MEDIA_REGEX.exec(text)) !== null && hits < 35) {
        report(m[0], '', false);
        hits++;
      }
    }
    if (hasApi) {
      INLINE_API_REGEX.lastIndex = 0;
      var am;
      var apiHits = 0;
      while ((am = INLINE_API_REGEX.exec(text)) !== null && apiHits < 10) {
        maybeFetchMediaApi(am[0]);
        apiHits++;
      }
    }
  }

  function scanResponsePayload(txt) {
    if (!txt || typeof txt !== 'string') return;
    var trimmed = txt.trim();
    if (trimmed.indexOf('{') === 0 || trimmed.indexOf('[') === 0) {
      try {
        scanObject(JSON.parse(trimmed), 0);
      } catch (e) {}
    }
    scanTextForUrls(trimmed);
  }

  function scanObject(obj, depth, visited) {
    if (!obj || typeof obj !== 'object' || depth > 5) return;
    if (!visited && typeof WeakSet === 'function') visited = new WeakSet();
    if (visited) {
      try {
        if (visited.has(obj)) return;
        visited.add(obj);
      } catch (e) {}
    }

    try {
      if (Array.isArray(obj)) {
        for (var i = 0; i < Math.min(obj.length, 35); i++) {
          scanObject(obj[i], depth + 1, visited);
        }
        return;
      }
      var candUrl = obj.videoUrl || obj.url || obj.src || obj.file ||
        obj.hls_url || obj.video_hls || obj.video_url_high || obj.video_url_low ||
        obj.contentUrl || obj.mp4 || obj.hls;
      var candLabel = obj.quality || obj.label || obj.resolution || '';
      if (typeof candUrl === 'string') {
        if (candUrl.indexOf('/get_media') >= 0 || candUrl.indexOf('/getmedia') >= 0) {
          maybeFetchMediaApi(candUrl);
        } else {
          report(candUrl, candLabel, false);
        }
      }
      var keys = Object.keys(obj);
      for (var k = 0; k < Math.min(keys.length, 65); k++) {
        var key = keys[k];
        var val = obj[key];
        if (typeof val === 'string') {
          if (val.indexOf('/get_media') >= 0 || val.indexOf('/getmedia') >= 0) {
            maybeFetchMediaApi(val);
          } else if (val.indexOf('http') === 0 &&
            (key.indexOf('video') >= 0 || key.indexOf('url') >= 0 || key.indexOf('hls') >= 0 ||
             val.indexOf('.m3u8') >= 0 || val.indexOf('.mpd') >= 0 || val.indexOf('.mp4') >= 0)) {
            report(val, '', false);
          }
        } else if (val && typeof val === 'object' && PLAYER_OBJ_KEYS[key]) {
          scanObject(val, depth + 1, visited);
        }
      }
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

  // 2. Inspect <video> and <source> elements (ignoring preview hover loops)
  function isLikelyPreviewClip(video) {
    if (!video) return false;
    try {
      if (video.muted && video.loop) return true;
      if (video.duration && isFinite(video.duration) && video.duration > 0 && video.duration < 8) return true;
      var cls = ((video.className || '') + ' ' + (video.id || '')).toLowerCase();
      if (cls.indexOf('preview') >= 0 || cls.indexOf('thumb') >= 0 || cls.indexOf('hover') >= 0) return true;
    } catch (e) {}
    return false;
  }

  function scanVideoElement(video, isPlay) {
    if (!video || isLikelyPreviewClip(video)) return;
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
        var lbl = s.getAttribute('label') || s.getAttribute('title') || s.getAttribute('res') || s.getAttribute('size') || s.getAttribute('data-res') || s.getAttribute('data-quality') || '';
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

  function scanAll() {
    scanAllVideos();
    try {
      var metas = document.querySelectorAll('meta[property="og:video"], meta[property="og:video:url"], meta[property="og:video:secure_url"]');
      for (var m = 0; m < metas.length; m++) {
        var c = metas[m].getAttribute('content');
        if (c) report(c, '', false);
      }
    } catch (e) {}
    try {
      var ldScripts = document.querySelectorAll('script[type="application/ld+json"]');
      for (var l = 0; l < Math.min(ldScripts.length, 10); l++) {
        scanResponsePayload(ldScripts[l].textContent);
      }
    } catch (e) {}
    try {
      var globals = ['flashvars', 'initials', 'html5player', 'video_player', 'qualityItems', 'stream_data', 'playerObjList'];
      for (var g = 0; g < globals.length; g++) {
        if (window[globals[g]]) scanObject(window[globals[g]], 0);
      }
      if (window.html5player && typeof window.html5player === 'object') {
        var hp = window.html5player;
        var props = ['video_hls', 'video_url_high', 'video_url_low', 'hls_url'];
        for (var p = 0; p < props.length; p++) {
          if (typeof hp[props[p]] === 'string') report(hp[props[p]], '', false);
        }
      }
      var wKeys = Object.keys(window);
      for (var i = 0; i < wKeys.length; i++) {
        var k = wKeys[i];
        if (k.indexOf('flashvars') === 0 || k.indexOf('player') >= 0 || k.indexOf('video') >= 0) {
          var v = window[k];
          if (v && typeof v === 'object' && v !== window && !v.nodeType) scanObject(v, 0);
        }
      }
    } catch (e) {}
    try {
      var scripts = document.querySelectorAll('script:not([src])');
      var limit = Math.min(scripts.length, 45);
      for (var s = 0; s < limit; s++) {
        scanTextForUrls(scripts[s].textContent);
      }
    } catch (e) {}
  }

  function nudgeMainVideo() {
    if (postedCount > 0) return;
    try {
      var videos = document.querySelectorAll('video');
      if (!videos || videos.length === 0 || videos.length > 3) return;
      for (var i = 0; i < videos.length; i++) {
        var v = videos[i];
        if (!v || isLikelyPreviewClip(v)) continue;
        var rect = v.getBoundingClientRect ? v.getBoundingClientRect() : null;
        var bigEnough = rect && rect.width >= 260 && rect.height >= 140;
        var inPlayer = !!(v.closest && v.closest('#player, #html5video, .video-player, .mgp_videoWrapper, .video-js, .jwplayer, .plyr'));
        if (bigEnough || inPlayer) {
          if (v.paused) {
            var p = v.play();
            if (p && p.catch) {
              p.catch(function() {
                try { v.muted = true; v.play().catch(function() {}); } catch (e) {}
              });
            }
          }
          if ((v.paused || !v.currentSrc) && !nudgedPlay) {
            var playBtns = document.querySelectorAll('.vjs-big-play-button, .mgp_bigPlay, .jw-display-icon-container, .plyr__control--overlaid, [class*="big-play"], [class*="bigPlay"]');
            for (var b = 0; b < playBtns.length; b++) {
              var btn = playBtns[b];
              if (btn && btn.offsetWidth > 0 && btn.offsetHeight > 0) {
                nudgedPlay = true;
                btn.click();
                break;
              }
            }
          }
          break;
        }
      }
    } catch (e) {}
  }

  function scheduleScanPass() {
    while (scanTimers.length > 0) clearTimeout(scanTimers.pop());
    scanAll();
    scanTimers.push(setTimeout(scanAll, 300));
    scanTimers.push(setTimeout(nudgeMainVideo, 600));
    scanTimers.push(setTimeout(scanAll, 1000));
    scanTimers.push(setTimeout(nudgeMainVideo, 1400));
    scanTimers.push(setTimeout(scanAll, 2400));
  }

  window.__tubeTvScanNow = scanAll;
  window.__tubeTvRescan = function() {
    seenUrls = Object.create(null);
    fetchedApis = Object.create(null);
    postedCount = 0;
    nudgedPlay = false;
    scheduleScanPass();
  };

  // 3. Hook HTMLMediaElement.prototype.play for instant native player handoff
  try {
    var origPlay = HTMLMediaElement.prototype.play;
    HTMLMediaElement.prototype.play = function() {
      var el = this;
      try {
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

  // 4. Sniff fetch & XHR URLs and JSON/playlist responses
  function shouldInspectUrl(u) {
    if (!u || typeof u !== 'string') return false;
    var low = u.toLowerCase();
    return low.indexOf('get_media') >= 0 || low.indexOf('getmedia') >= 0 ||
      low.indexOf('media') >= 0 || low.indexOf('playlist') >= 0 ||
      low.indexOf('source') >= 0 || low.indexOf('stream') >= 0 ||
      low.indexOf('video') >= 0 || low.indexOf('player') >= 0 || low.indexOf('config') >= 0;
  }

  try {
    if (window.fetch) {
      var origFetch = window.fetch;
      window.fetch = function(input) {
        var u = typeof input === 'string' ? input : (input && input.url) || '';
        try { report(u, '', false); } catch (e) {}
        var p = origFetch.apply(this, arguments);
        if (shouldInspectUrl(u)) {
          p.then(function(resp) {
            try {
              if (!resp || !resp.clone) return;
              var ct = (resp.headers && resp.headers.get && resp.headers.get('content-type')) || '';
              if (ct.indexOf('json') >= 0 || ct.indexOf('text') >= 0 || ct.indexOf('mpegurl') >= 0 || ct === '') {
                resp.clone().text().then(scanResponsePayload).catch(function() {});
              }
            } catch (e) {}
          }).catch(function() {});
        }
        return p;
      };
    }
  } catch (e) {}

  try {
    var origOpen = XMLHttpRequest.prototype.open;
    var origSend = XMLHttpRequest.prototype.send;
    XMLHttpRequest.prototype.open = function(method, url) {
      this.__tubeTvUrl = url || '';
      try { report(url, '', false); } catch (e) {}
      return origOpen.apply(this, arguments);
    };
    XMLHttpRequest.prototype.send = function() {
      var xhr = this;
      if (shouldInspectUrl(xhr.__tubeTvUrl)) {
        xhr.addEventListener('load', function() {
          try {
            if (!xhr.responseType || xhr.responseType === 'text') {
              scanResponsePayload(xhr.responseText);
            } else if (xhr.responseType === 'json' && xhr.response) {
              scanObject(xhr.response, 0);
            }
          } catch (e) {}
        });
      }
      return origSend.apply(this, arguments);
    };
  } catch (e) {}

  // 5. Watch for dynamically added <video> / <source> / <script>
  try {
    var lastMutMs = 0;
    var mutTimer = null;
    var observer = new MutationObserver(function(mutations) {
      var hit = false;
      for (var i = 0; i < mutations.length; i++) {
        var added = mutations[i].addedNodes;
        for (var j = 0; j < added.length; j++) {
          var node = added[j];
          if (!node || node.nodeType !== 1) continue;
          if (node.tagName === 'VIDEO' || node.tagName === 'SOURCE' || node.tagName === 'SCRIPT' ||
              (node.querySelector && node.querySelector('video, source, script'))) {
            hit = true;
            break;
          }
        }
        if (hit) break;
      }
      if (!hit || mutTimer) return;
      var wait = Math.max(0, 350 - (Date.now() - lastMutMs));
      mutTimer = setTimeout(function() {
        mutTimer = null;
        lastMutMs = Date.now();
        scanAll();
      }, wait);
    });
    if (document.documentElement) {
      observer.observe(document.documentElement, { childList: true, subtree: true });
    }
  } catch (e) {}

  scheduleScanPass();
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
