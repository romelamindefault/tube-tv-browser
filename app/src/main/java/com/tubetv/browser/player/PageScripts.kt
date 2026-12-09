package com.tubetv.browser.player

/**
 * Injected JavaScript running in WebView's page world (unaffected by external CSP policies) for:
 * 1. Suppressing popunders (`window.open`)
 * 2. Deep extraction of `<video>` / `<source>` / HLS / DASH / MP4 streams, extensionless `#EXTM3U`
 *    playlists, inline configs, same-origin iframes, and `/get_media` APIs
 * 3. Polling watch pages for up to 20s to auto-play slow-loading players & request trusted taps
 * 4. Automatic fullscreen CSS/API fallback when a pure MSE `blob:` stream plays directly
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
  var FS_STYLE_ID = '__tubetv_fs_css';
  var FS_CLASS = '__tubetv_auto_fs';

  var seenUrls = Object.create(null);
  var fetchedApis = Object.create(null);
  var postedCount = 0;
  var autoSuppressed = false;
  var playAttempts = 0;
  var lastPlayAttemptMs = 0;
  var trustedTaps = 0;
  var videoPlayingSinceMs = 0;
  var lastUserPlayReportMs = 0;
  var autoFsApplied = false;
  var pollerInterval = null;
  var pollerStartedAtMs = 0;
  var scanTimers = [];

  var PLAYER_OBJ_KEYS = {
    mediaDefinitions: true, sources: true, files: true, qualities: true, qualityItems: true,
    xplayerSettings: true, hls: true, standard: true, h264: true, av1: true, mp4: true,
    fallback: true, videoModel: true, player: true, video: true, stream: true, streams: true,
    stream_data: true, playlist: true, formats: true, urls: true, media: true, defaultQuality: true
  };

  var INLINE_MEDIA_REGEX = /https?:(?:\/|\\\/){2}[^"'\s<>\\]+?\.(?:m3u8|mpd|mp4)(?:\?[^"'\s<>\\]*)?/gi;
  var INLINE_API_REGEX = /(?:https?:(?:\/|\\\/){2}[^"'\s<>\\]+)?(?:\/|\\\/)(?:video(?:\/|\\\/))?get_?media\?[^"'\s<>\\]+/gi;

  var PLAYER_CONTAINER_SELECTORS =
    '#player, #html5video, #video-player, #video_player, .video-player, .player-wrap, ' +
    '.player-container, .mgp_videoWrapper, .video-js, .jwplayer, .plyr, .fp-player, ' +
    '.xplayer, [id*="video-player"], [id*="video_player"], [class*="video-player"]';

  var PLAY_BUTTON_SELECTORS =
    '.vjs-big-play-button, .mgp_bigPlay, .mgp_playPause, .jw-display-icon-container, ' +
    '.jw-icon-display, .plyr__control--overlaid, .fp-play, .fp_play, .play-button, ' +
    '.play-btn, .btn-play, [class*="big-play"], [class*="bigPlay"], [class*="play-overlay"], ' +
    '[class*="playOverlay"], button[aria-label="Play"], button[aria-label*="Play video"], ' +
    'button[title="Play"], [data-testid*="play"]';

  function ensureFsStyle() {
    try {
      if (document.getElementById(FS_STYLE_ID)) return;
      var style = document.createElement('style');
      style.id = FS_STYLE_ID;
      style.textContent =
        'video.__tubetv_auto_fs {' +
        'position:fixed!important;inset:0!important;' +
        'width:100vw!important;height:100vh!important;' +
        'max-width:100vw!important;max-height:100vh!important;' +
        'z-index:2147483647!important;background:#000!important;' +
        'object-fit:contain!important;}';
      (document.head || document.documentElement).appendChild(style);
    } catch (e) {}
  }

  function removeAutoFs() {
    try {
      document.querySelectorAll('video.' + FS_CLASS).forEach(function(v) {
        v.classList.remove(FS_CLASS);
      });
    } catch (e) {}
    autoFsApplied = false;
  }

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

  function isMediaUrl(u, mimeType) {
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
    if (mimeType && (mimeType.indexOf('mpegurl') >= 0 || mimeType.indexOf('dash+xml') >= 0 || mimeType.indexOf('video/') === 0)) {
      return true;
    }
    return path.endsWith('.m3u8') || path.endsWith('.mpd') || path.endsWith('.mp4') ||
      path.endsWith('.webm') || path.endsWith('.mkv') || path.endsWith('.mov') ||
      low.indexOf('.m3u8?') >= 0 || low.indexOf('.mpd?') >= 0 || low.indexOf('.mp4?') >= 0 ||
      low.indexOf('format=hls') >= 0 || low.indexOf('format=dash') >= 0 || low.indexOf('mime=video') >= 0;
  }

  function reportWithMime(url, label, mimeType, isPlay) {
    if (!bridge || !url || typeof url !== 'string') return;
    var clean = cleanUrl(url);
    var mime = mimeType ? String(mimeType) : '';
    if (!isMediaUrl(clean, mime)) return;
    var lbl = String(label || '');
    var key = clean + '|' + lbl + '|' + mime;
    if (seenUrls[key] && !isPlay) return;
    seenUrls[key] = true;
    postedCount++;
    try {
      var title = document.title || '';
      if (typeof bridge.onStreamFoundWithMime === 'function') {
        bridge.onStreamFoundWithMime(clean, lbl, title, mime, !!isPlay);
      } else {
        bridge.onStreamFound(clean, lbl, title, !!isPlay);
      }
    } catch (e) {}
  }

  function report(url, label, isPlay) {
    reportWithMime(url, label, '', isPlay);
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
        if (txt) scanResponsePayload(txt, clean);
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

  function scanResponsePayload(txt, reqUrl) {
    if (!txt || typeof txt !== 'string') return;
    var trimmed = txt.trim();
    if (reqUrl && trimmed.indexOf('#EXTM3U') === 0) {
      reportWithMime(reqUrl, '', 'application/vnd.apple.mpegurl', false);
      return;
    }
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

  function scanDocumentTree(doc) {
    if (!doc) return;
    try {
      var videos = doc.querySelectorAll('video');
      for (var i = 0; i < videos.length; i++) {
        scanVideoElement(videos[i], false);
      }
    } catch (e) {}
    try {
      var metas = doc.querySelectorAll('meta[property="og:video"], meta[property="og:video:url"], meta[property="og:video:secure_url"]');
      for (var m = 0; m < metas.length; m++) {
        var c = metas[m].getAttribute('content');
        if (c) report(c, '', false);
      }
    } catch (e) {}
    try {
      var ldScripts = doc.querySelectorAll('script[type="application/ld+json"]');
      for (var l = 0; l < Math.min(ldScripts.length, 10); l++) {
        scanResponsePayload(ldScripts[l].textContent, '');
      }
    } catch (e) {}
    try {
      var scripts = doc.querySelectorAll('script:not([src])');
      var limit = Math.min(scripts.length, 45);
      for (var s = 0; s < limit; s++) {
        scanTextForUrls(scripts[s].textContent);
      }
    } catch (e) {}
  }

  function scanAll() {
    scanDocumentTree(document);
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
      var frames = document.querySelectorAll('iframe');
      for (var f = 0; f < Math.min(frames.length, 6); f++) {
        try {
          if (frames[f].contentDocument) {
            scanDocumentTree(frames[f].contentDocument);
          }
        } catch (ignored) {}
      }
    } catch (e) {}
  }

  function findMainWatchVideo() {
    try {
      var videos = document.querySelectorAll('video');
      if (!videos || videos.length === 0 || videos.length > 3) return null;
      for (var i = 0; i < videos.length; i++) {
        var v = videos[i];
        if (!v || isLikelyPreviewClip(v)) continue;
        var rect = v.getBoundingClientRect ? v.getBoundingClientRect() : null;
        var bigEnough = rect && rect.width >= 260 && rect.height >= 140;
        var inPlayer = !!(v.closest && v.closest(PLAYER_CONTAINER_SELECTORS));
        if (bigEnough || inPlayer) {
          return v;
        }
      }
    } catch (e) {}
    return null;
  }

  function findMainPlayerContainer() {
    try {
      var containers = document.querySelectorAll(PLAYER_CONTAINER_SELECTORS);
      for (var i = 0; i < containers.length; i++) {
        var el = containers[i];
        if (!el || (el.closest && el.closest('a[href]'))) continue;
        var rect = el.getBoundingClientRect ? el.getBoundingClientRect() : null;
        if (rect && rect.width >= 300 && rect.height >= 160 && rect.top >= -40 && rect.top < 900) {
          return el;
        }
      }
    } catch (e) {}
    return null;
  }

  function isElementVisibleInViewport(el) {
    if (!el || !el.getBoundingClientRect) return null;
    if (el.closest && el.closest('a[href]')) return null;
    try {
      var cs = window.getComputedStyle(el);
      if (cs && (cs.display === 'none' || cs.visibility === 'hidden' || cs.opacity === '0')) return null;
    } catch (e) {}
    var rect = el.getBoundingClientRect();
    if (rect.width < 20 || rect.height < 20) return null;
    var cx = rect.left + rect.width / 2;
    var cy = rect.top + rect.height / 2;
    if (cx < 0 || cy < 0 || cx > window.innerWidth || cy > window.innerHeight) return null;
    return rect;
  }

  function findPlayOverlayButton(container) {
    try {
      var root = container || document;
      var btns = root.querySelectorAll(PLAY_BUTTON_SELECTORS);
      for (var i = 0; i < btns.length; i++) {
        var rect = isElementVisibleInViewport(btns[i]);
        if (rect) return { el: btns[i], rect: rect };
      }
      if (container) {
        var globalBtns = document.querySelectorAll(PLAY_BUTTON_SELECTORS);
        for (var j = 0; j < globalBtns.length; j++) {
          var gRect = isElementVisibleInViewport(globalBtns[j]);
          if (gRect) return { el: globalBtns[j], rect: gRect };
        }
      }
    } catch (e) {}
    return null;
  }

  function dispatchSyntheticAndTrustedClick(el, rect) {
    if (!el) return;
    try {
      ['pointerdown', 'mousedown', 'pointerup', 'mouseup'].forEach(function(type) {
        try {
          el.dispatchEvent(new MouseEvent(type, { bubbles: true, cancelable: true, view: window }));
        } catch (e) {}
      });
      if (typeof el.click === 'function') el.click();
    } catch (e) {}
    if (rect && trustedTaps < 3 && bridge && typeof bridge.requestTrustedTap === 'function' &&
        window.innerWidth > 0 && window.innerHeight > 0) {
      var normX = (rect.left + rect.width / 2) / window.innerWidth;
      var normY = (rect.top + rect.height / 2) / window.innerHeight;
      if (normX >= 0.05 && normX <= 0.95 && normY >= 0.05 && normY <= 0.95) {
        trustedTaps++;
        try { bridge.requestTrustedTap(normX, normY); } catch (e) {}
      }
    }
  }

  function nudgeAutoPlayAndFullscreen() {
    if (autoSuppressed || postedCount > 0) return;

    var mainVideo = findMainWatchVideo();
    var playerContainer = findMainPlayerContainer();
    if (!mainVideo && !playerContainer) return;

    if (mainVideo && !mainVideo.paused && mainVideo.readyState >= 2) {
      if (!videoPlayingSinceMs) videoPlayingSinceMs = Date.now();
      scanVideoElement(mainVideo, true);
      if (postedCount === 0 && !autoFsApplied && (Date.now() - videoPlayingSinceMs >= 1600)) {
        ensureFsStyle();
        try {
          if (mainVideo.requestFullscreen) {
            mainVideo.requestFullscreen().catch(function() {});
          }
        } catch (e) {}
        if (!document.fullscreenElement) {
          mainVideo.classList.add(FS_CLASS);
          autoFsApplied = true;
        }
      }
      return;
    }

    var now = Date.now();
    if (playAttempts >= 10 || (now - lastPlayAttemptMs) < 900) return;
    playAttempts++;
    lastPlayAttemptMs = now;

    if (mainVideo && mainVideo.paused) {
      try {
        var p = mainVideo.play();
        if (p && p.catch) {
          p.catch(function() {
            try { mainVideo.muted = true; mainVideo.play().catch(function() {}); } catch (e) {}
          });
        }
      } catch (e) {}
    }

    var playBtn = findPlayOverlayButton(playerContainer || (mainVideo && mainVideo.parentElement));
    if (playBtn) {
      dispatchSyntheticAndTrustedClick(playBtn.el, playBtn.rect);
    } else if (mainVideo && playAttempts >= 2 && trustedTaps < 2 && bridge &&
        typeof bridge.requestTrustedTap === 'function' && window.innerWidth > 0 && window.innerHeight > 0) {
      var vRect = isElementVisibleInViewport(mainVideo);
      if (vRect) {
        var vx = (vRect.left + vRect.width / 2) / window.innerWidth;
        var vy = (vRect.top + vRect.height / 2) / window.innerHeight;
        if (vx >= 0.05 && vx <= 0.95 && vy >= 0.05 && vy <= 0.95) {
          trustedTaps++;
          try { bridge.requestTrustedTap(vx, vy); } catch (e) {}
        }
      }
    }
  }

  function stopWatchPoller() {
    if (pollerInterval) {
      clearInterval(pollerInterval);
      pollerInterval = null;
    }
  }

  function startWatchPoller() {
    stopWatchPoller();
    if (autoSuppressed || postedCount > 0) return;
    pollerStartedAtMs = Date.now();
    pollerInterval = setInterval(function() {
      if (autoSuppressed || postedCount > 0 || autoFsApplied ||
          (Date.now() - pollerStartedAtMs > 20000)) {
        stopWatchPoller();
        return;
      }
      scanAll();
      nudgeAutoPlayAndFullscreen();
    }, 500);
  }

  function clearScanTimers() {
    while (scanTimers.length > 0) clearTimeout(scanTimers.pop());
  }

  function scheduleScanPass() {
    clearScanTimers();
    if (autoSuppressed) return;
    scanAll();
    nudgeAutoPlayAndFullscreen();
    startWatchPoller();
    scanTimers.push(setTimeout(function() { scanAll(); nudgeAutoPlayAndFullscreen(); }, 300));
    scanTimers.push(setTimeout(function() { scanAll(); nudgeAutoPlayAndFullscreen(); }, 900));
    scanTimers.push(setTimeout(function() { scanAll(); nudgeAutoPlayAndFullscreen(); }, 1800));
  }

  window.__tubeTvScanNow = function() {
    if (!autoSuppressed) {
      scanAll();
      nudgeAutoPlayAndFullscreen();
    }
  };
  window.__tubeTvOnPageFinished = function() {
    if (!autoSuppressed) {
      scanAll();
      startWatchPoller();
      nudgeAutoPlayAndFullscreen();
    }
  };
  window.__tubeTvRescan = function() {
    seenUrls = Object.create(null);
    fetchedApis = Object.create(null);
    postedCount = 0;
    autoSuppressed = false;
    playAttempts = 0;
    lastPlayAttemptMs = 0;
    trustedTaps = 0;
    videoPlayingSinceMs = 0;
    lastUserPlayReportMs = 0;
    removeAutoFs();
    scheduleScanPass();
  };
  window.__tubeTvSuppressAuto = function() {
    autoSuppressed = true;
    clearScanTimers();
    stopWatchPoller();
    removeAutoFs();
  };

  function notifyUserPlayIfSuppressed(el) {
    if (!el || isLikelyPreviewClip(el)) return;
    scanVideoElement(el, true);
    if (autoSuppressed && bridge && typeof bridge.onUserPlayClicked === 'function') {
      var now = Date.now();
      if (now - lastUserPlayReportMs > 1500) {
        lastUserPlayReportMs = now;
        try {
          bridge.onUserPlayClicked(el.currentSrc || el.src || '', document.title || '');
        } catch (e) {}
      }
    }
  }

  document.addEventListener('play', function(e) {
    var t = e && e.target;
    if (t && t.tagName === 'VIDEO') {
      notifyUserPlayIfSuppressed(t);
    }
  }, true);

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
        notifyUserPlayIfSuppressed(el);
      } catch (e) {}
      return origPlay.apply(this, arguments);
    };
  } catch (e) {}

  // 4. Sniff fetch & XHR URLs and JSON/playlist responses (including extensionless #EXTM3U)
  function shouldInspectUrl(u) {
    if (!u || typeof u !== 'string') return false;
    var low = u.toLowerCase();
    return low.indexOf('get_media') >= 0 || low.indexOf('getmedia') >= 0 ||
      low.indexOf('media') >= 0 || low.indexOf('playlist') >= 0 ||
      low.indexOf('source') >= 0 || low.indexOf('stream') >= 0 ||
      low.indexOf('video') >= 0 || low.indexOf('player') >= 0 || low.indexOf('config') >= 0 ||
      low.indexOf('hls') >= 0;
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
                resp.clone().text().then(function(txt) {
                  scanResponsePayload(txt, resp.url || u);
                }).catch(function() {});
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
              scanResponsePayload(xhr.responseText, xhr.responseURL || xhr.__tubeTvUrl);
            } else if (xhr.responseType === 'json' && xhr.response) {
              scanObject(xhr.response, 0);
            }
          } catch (e) {}
        });
      }
      return origSend.apply(this, arguments);
    };
  } catch (e) {}

  // 5. Watch for dynamically added <video> / <source> / <script> / play button nodes
  try {
    var lastMutMs = 0;
    var mutTimer = null;
    var observer = new MutationObserver(function(mutations) {
      if (autoSuppressed) return;
      var hit = false;
      for (var i = 0; i < mutations.length; i++) {
        var added = mutations[i].addedNodes;
        for (var j = 0; j < added.length; j++) {
          var node = added[j];
          if (!node || node.nodeType !== 1) continue;
          if (node.tagName === 'VIDEO' || node.tagName === 'SOURCE' || node.tagName === 'SCRIPT' ||
              node.tagName === 'IFRAME' ||
              (node.querySelector && node.querySelector('video, source, script, iframe, button'))) {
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
        nudgeAutoPlayAndFullscreen();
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
