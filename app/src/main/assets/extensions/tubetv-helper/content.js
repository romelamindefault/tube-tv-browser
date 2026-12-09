(function () {
    'use strict';
    if (window.__tubeTvHelperLoaded) return;
    window.__tubeTvHelperLoaded = true;

    var adBlockEnabled = true;
    var COSMETIC_STYLE_ID = '__tubetv_adblock_css';
    var FS_STYLE_ID = '__tubetv_fs_css';
    var FS_CLASS = '__tubetv_auto_fs';

    var COSMETIC_CSS = [
        'ins.adsbyexoclick,',
        '[class*="trafficjunky"], [class*="exoclick"], [class*="juicyads"],',
        'iframe[src*="trafficjunky"], iframe[src*="exoclick"], iframe[src*="juicyads"],',
        'iframe[src*="tsyndicate"], iframe[src*="magsrv"], iframe[src*="realsrv"],',
        'iframe[src*="pemsrv"], iframe[src*="adtng"], iframe[src*="doublepimp"],',
        'iframe[src*="stripchat"], iframe[src*="chaturbate"], iframe[src*="livejasmin"],',
        'iframe[src*="bongacams"], iframe[src*="camsoda"], iframe[src*="xlirdr"],',
        'iframe[src*="bngprm"], iframe[src*="strpjmp"],',
        'a[href*="chaturbate"], a[href*="stripchat"], a[href*="livejasmin"],',
        'a[href*="jerkmate"], a[href*="bongacams"], a[href*="camsoda"],',
        'a[href*="crakrevenue"], a[href*="xlirdr"], a[href*="strpjmp"], a[href*="bngprm"],',
        '.ad-banner, .ad-container, .ad-wrapper, .ads-container, .ads-wrapper,',
        '.banner-ad, .sidebar-ad, .footer-ad, .header-ad, .sticky-ad, .floating-ad,',
        '.overlay-ad, .ad-overlay, .ad_overlay, .popunder, .preroll-overlay, .preroll-ad,',
        '.mgp_adOverlay, .removeAdsLink, [data-zoneid], #ad-footer, #ads-footer {',
        '  display: none !important;',
        '  visibility: hidden !important;',
        '  pointer-events: none !important;',
        '}'
    ].join('\n');

    var FS_CSS = [
        'video.__tubetv_auto_fs {',
        '  position: fixed !important;',
        '  inset: 0 !important;',
        '  width: 100vw !important;',
        '  height: 100vh !important;',
        '  max-width: 100vw !important;',
        '  max-height: 100vh !important;',
        '  z-index: 2147483647 !important;',
        '  background: #000 !important;',
        '  object-fit: contain !important;',
        '}'
    ].join('\n');

    var seenUrls = Object.create(null);
    var fetchedApis = Object.create(null);
    var postedCount = 0;
    var nudgedPlayClick = false;
    var autoFullscreenApplied = false;
    var scanTimers = [];
    var lastMutationScanMs = 0;
    var mutationTimer = null;

    var PLAYER_OBJ_KEYS = {
        mediaDefinitions: true, sources: true, files: true, qualities: true, qualityItems: true,
        xplayerSettings: true, hls: true, standard: true, h264: true, av1: true, mp4: true,
        fallback: true, videoModel: true, player: true, video: true, stream: true, streams: true,
        stream_data: true, playlist: true, formats: true, urls: true, media: true, defaultQuality: true
    };

    var INLINE_MEDIA_REGEX = /https?:(?:\/|\\\/){2}[^"'\s<>\\]+?\.(?:m3u8|mpd|mp4)(?:\?[^"'\s<>\\]*)?/gi;
    var INLINE_API_REGEX = /(?:https?:(?:\/|\\\/){2}[^"'\s<>\\]+)?(?:\/|\\\/)(?:video(?:\/|\\\/))?get_?media\?[^"'\s<>\\]+/gi;

    function ensureStyle(id, cssText) {
        try {
            if (!document.getElementById(id)) {
                var style = document.createElement('style');
                style.id = id;
                style.textContent = cssText;
                (document.head || document.documentElement).appendChild(style);
            }
        } catch (e) {}
    }

    function applyCosmeticCss(enabled) {
        adBlockEnabled = !!enabled;
        try {
            window.dispatchEvent(new CustomEvent('__tubetv_adblock', { detail: { enabled: adBlockEnabled } }));
        } catch (e) {}
        try {
            var existing = document.getElementById(COSMETIC_STYLE_ID);
            if (!adBlockEnabled) {
                if (existing) existing.remove();
            } else if (!existing) {
                ensureStyle(COSMETIC_STYLE_ID, COSMETIC_CSS);
            }
        } catch (e) {}
    }

    function send(payload) {
        try {
            browser.runtime.sendMessage(payload).catch(() => {});
        } catch (e) {}
    }

    try {
        browser.runtime.sendMessage({ type: 'getAdBlockState' }).then(res => {
            if (res && typeof res.enabled === 'boolean') {
                applyCosmeticCss(res.enabled);
            }
        }).catch(() => {});
    } catch (e) {}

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

    function reportStream(url, label, isPlay, ua) {
        var clean = cleanUrl(url);
        if (!isMediaUrl(clean)) return;
        var lbl = String(label || '');
        var key = clean + '|' + lbl;
        if (seenUrls[key] && !isPlay) return;
        seenUrls[key] = true;
        postedCount++;
        send({
            type: 'streamFound',
            url: clean,
            label: lbl,
            title: document.title || '',
            mimeType: '',
            contentLength: 0,
            isPlay: !!isPlay,
            fromNetwork: false,
            userAgent: ua || navigator.userAgent || ''
        });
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
        if (typeof fetch === 'function') {
            fetch(clean, { credentials: 'include' }).then(function (resp) {
                if (!resp || !resp.ok) return null;
                return resp.text();
            }).then(function (txt) {
                if (txt) scanResponsePayload(txt);
            }).catch(function () {});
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
                reportStream(m[0], '', false);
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
        if (!visited) visited = new WeakSet();
        try {
            if (visited.has(obj)) return;
            visited.add(obj);
        } catch (e) {}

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
                    reportStream(candUrl, candLabel, false);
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
                        reportStream(val, '', false);
                    }
                } else if (val && typeof val === 'object' && PLAYER_OBJ_KEYS[key]) {
                    scanObject(val, depth + 1, visited);
                }
            }
        } catch (e) {}
    }

    function scanWrappedGlobals() {
        try {
            var win = window.wrappedJSObject || window;
            var globals = ['flashvars', 'initials', 'html5player', 'video_player', 'qualityItems', 'stream_data', 'playerObjList'];
            for (var g = 0; g < globals.length; g++) {
                var obj = win[globals[g]];
                if (obj && typeof obj === 'object') {
                    scanObject(obj, 0);
                }
            }
            var html5p = win.html5player;
            if (html5p && typeof html5p === 'object') {
                var hProps = ['video_hls', 'video_url_high', 'video_url_low', 'hls_url'];
                for (var p = 0; p < hProps.length; p++) {
                    if (typeof html5p[hProps[p]] === 'string') {
                        reportStream(html5p[hProps[p]], '', false);
                    }
                }
            }
            var wKeys = Object.keys(win);
            for (var i = 0; i < wKeys.length; i++) {
                var k = wKeys[i];
                if (k.indexOf('flashvars') === 0 || k.indexOf('player') >= 0 || k.indexOf('video') >= 0) {
                    var v = win[k];
                    if (v && typeof v === 'object' && v !== win && !v.nodeType) {
                        scanObject(v, 0);
                    }
                }
            }
        } catch (e) {}
    }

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
                reportStream(video.currentSrc, video.getAttribute('label') || video.getAttribute('data-quality') || '', isPlay);
            }
            if (video.src) {
                reportStream(video.src, video.getAttribute('label') || video.getAttribute('data-quality') || '', isPlay);
            }
            var sources = video.querySelectorAll('source');
            for (var i = 0; i < sources.length; i++) {
                var s = sources[i];
                var lbl = s.getAttribute('label') || s.getAttribute('title') || s.getAttribute('res') ||
                    s.getAttribute('size') || s.getAttribute('data-res') || s.getAttribute('data-quality') || '';
                reportStream(s.src || s.getAttribute('src'), lbl, false);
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

    function scanDomAndScripts() {
        scanAllVideos();
        try {
            var metas = document.querySelectorAll('meta[property="og:video"], meta[property="og:video:url"], meta[property="og:video:secure_url"]');
            for (var m = 0; m < metas.length; m++) {
                var c = metas[m].getAttribute('content');
                if (c) reportStream(c, '', false);
            }
        } catch (e) {}
        try {
            var ldScripts = document.querySelectorAll('script[type="application/ld+json"]');
            for (var l = 0; l < Math.min(ldScripts.length, 10); l++) {
                scanResponsePayload(ldScripts[l].textContent);
            }
        } catch (e) {}
        try {
            var scripts = document.querySelectorAll('script:not([src])');
            var limit = Math.min(scripts.length, 45);
            for (var i = 0; i < limit; i++) {
                scanTextForUrls(scripts[i].textContent);
            }
        } catch (e) {}
        scanWrappedGlobals();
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
                var inPlayer = !!(v.closest && v.closest('#player, #html5video, .video-player, .mgp_videoWrapper, .video-js, .jwplayer, .plyr'));
                if (bigEnough || inPlayer) {
                    return v;
                }
            }
        } catch (e) {}
        return null;
    }

    function nudgeAutoPlayAndFullscreen(allowCssFallback) {
        if (postedCount > 0) return;
        var mainVideo = findMainWatchVideo();
        if (!mainVideo) return;

        try {
            if (mainVideo.paused) {
                var p = mainVideo.play();
                if (p && p.catch) {
                    p.catch(function () {
                        try {
                            mainVideo.muted = true;
                            mainVideo.play().catch(function () {});
                        } catch (e) {}
                    });
                }
            }
        } catch (e) {}

        if ((mainVideo.paused || !mainVideo.currentSrc) && !nudgedPlayClick) {
            try {
                var playBtns = document.querySelectorAll('.vjs-big-play-button, .mgp_bigPlay, .jw-display-icon-container, .plyr__control--overlaid, [class*="big-play"], [class*="bigPlay"]');
                for (var i = 0; i < playBtns.length; i++) {
                    var btn = playBtns[i];
                    if (btn && btn.offsetWidth > 0 && btn.offsetHeight > 0) {
                        nudgedPlayClick = true;
                        btn.click();
                        break;
                    }
                }
            } catch (e) {}
        }

        if (allowCssFallback && !autoFullscreenApplied && postedCount === 0) {
            var srcStr = mainVideo.currentSrc || mainVideo.src || '';
            var readyOrPlaying = !mainVideo.paused || (mainVideo.readyState >= 1 && srcStr.indexOf('blob:') === 0);
            if (readyOrPlaying) {
                ensureStyle(FS_STYLE_ID, FS_CSS);
                try {
                    if (mainVideo.requestFullscreen) {
                        mainVideo.requestFullscreen().catch(function () {});
                    }
                } catch (e) {}
                if (!document.fullscreenElement) {
                    mainVideo.classList.add(FS_CLASS);
                    autoFullscreenApplied = true;
                }
            }
        }
    }

    function clearScanTimers() {
        while (scanTimers.length > 0) {
            clearTimeout(scanTimers.pop());
        }
    }

    function scheduleScanPass() {
        clearScanTimers();
        if (document.readyState === 'loading') {
            document.addEventListener('DOMContentLoaded', scanDomAndScripts, { once: true });
        } else {
            scanDomAndScripts();
        }
        scanTimers.push(setTimeout(scanDomAndScripts, 250));
        scanTimers.push(setTimeout(function () { nudgeAutoPlayAndFullscreen(false); }, 500));
        scanTimers.push(setTimeout(scanDomAndScripts, 800));
        scanTimers.push(setTimeout(function () { nudgeAutoPlayAndFullscreen(false); }, 1300));
        scanTimers.push(setTimeout(scanDomAndScripts, 1600));
        scanTimers.push(setTimeout(function () { nudgeAutoPlayAndFullscreen(true); }, 2400));
        scanTimers.push(setTimeout(scanDomAndScripts, 3000));
    }

    document.addEventListener('loadedmetadata', function (e) {
        var t = e && e.target;
        if (t && t.tagName === 'VIDEO') {
            scanVideoElement(t, false);
        } else {
            scanAllVideos();
        }
    }, true);

    function onPlayEvent(e) {
        var t = e && e.target;
        if (!t || t.tagName !== 'VIDEO') return;
        if (isLikelyPreviewClip(t)) return;
        scanDomAndScripts();
        scanVideoElement(t, true);
        send({
            type: 'videoPlayStarted',
            url: t.currentSrc || t.src || '',
            title: document.title || ''
        });
    }

    document.addEventListener('play', onPlayEvent, true);
    document.addEventListener('playing', onPlayEvent, true);

    window.addEventListener('message', function (ev) {
        if (!ev || ev.source !== window || !ev.data || ev.data.__tubetv !== true) return;
        var d = ev.data;
        if (d.kind === 'stream') {
            reportStream(d.url, d.label || '', !!d.isPlay, d.userAgent);
        } else if (d.kind === 'apiText') {
            scanResponsePayload(d.text);
        } else if (d.kind === 'play') {
            send({ type: 'videoPlayStarted', url: d.url || '', title: document.title || '' });
        }
    });

    function injectPageHook() {
        try {
            var code = `
(function() {
  if (window.__tubeTvPageHook) return;
  window.__tubeTvPageHook = true;
  window.__tubeTvAdBlockEnabled = ${adBlockEnabled ? 'true' : 'false'};
  window.addEventListener('__tubetv_adblock', function(ev) {
    if (ev && ev.detail && typeof ev.detail.enabled === 'boolean') {
      window.__tubeTvAdBlockEnabled = ev.detail.enabled;
    }
  });

  var adDomainRegex = /exoclick|exosrv|realsrv|pemsrv|orbsrv|magsrv|oclasrv|trafficjunky|juicyads|tsyndicate|chaturbate|stripchat|livejasmin|bongacams|camsoda|jerkmate|crakrevenue|popads|popcash|propeller|adsterra|clickadu|hilltopads|xlirdr|xlivrdr|strpjmp|bngprm|doublepimp/i;
  var origOpen = window.open;
  if (typeof origOpen === 'function') {
    window.open = function(url) {
      if (window.__tubeTvAdBlockEnabled) {
        var s = url ? String(url) : '';
        if (!s || s === 'about:blank' || adDomainRegex.test(s)) {
          return null;
        }
      }
      return origOpen.apply(window, arguments);
    };
  }

  function forwardStream(u) {
    if (typeof u === 'string' && (u.indexOf('.m3u8') >= 0 || u.indexOf('.mpd') >= 0 || u.indexOf('.mp4') >= 0)) {
      window.postMessage({ __tubetv: true, kind: 'stream', url: u, label: '', isPlay: false, userAgent: navigator.userAgent || '' }, '*');
    }
  }
  function shouldInspect(u) {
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
        var reqUrl = typeof input === 'string' ? input : (input && input.url) || '';
        try { forwardStream(reqUrl); } catch (e) {}
        var p = origFetch.apply(this, arguments);
        if (shouldInspect(reqUrl)) {
          p.then(function(resp) {
            try {
              if (!resp || !resp.clone) return;
              var ct = (resp.headers && resp.headers.get && resp.headers.get('content-type')) || '';
              if (ct.indexOf('json') >= 0 || ct.indexOf('text') >= 0 || ct.indexOf('mpegurl') >= 0 || ct === '') {
                resp.clone().text().then(function(txt) {
                  if (txt) window.postMessage({ __tubetv: true, kind: 'apiText', text: txt }, '*');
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
    var origXhrOpen = XMLHttpRequest.prototype.open;
    var origXhrSend = XMLHttpRequest.prototype.send;
    XMLHttpRequest.prototype.open = function(m, u) {
      this.__tubeTvUrl = u || '';
      try { forwardStream(u); } catch (e) {}
      return origXhrOpen.apply(this, arguments);
    };
    XMLHttpRequest.prototype.send = function() {
      var xhr = this;
      if (shouldInspect(xhr.__tubeTvUrl)) {
        xhr.addEventListener('load', function() {
          try {
            var txt = !xhr.responseType || xhr.responseType === 'text'
              ? xhr.responseText
              : (xhr.responseType === 'json' && xhr.response ? JSON.stringify(xhr.response) : '');
            if (txt) window.postMessage({ __tubetv: true, kind: 'apiText', text: txt }, '*');
          } catch (e) {}
        });
      }
      return origXhrSend.apply(this, arguments);
    };
  } catch (e) {}
})();`;
            var s = document.createElement('script');
            s.textContent = code;
            (document.head || document.documentElement).appendChild(s);
            s.remove();
        } catch (e) {}
    }

    function setupMutationObserver() {
        if (!document.documentElement || typeof MutationObserver !== 'function') return;
        try {
            var obs = new MutationObserver(function (mutations) {
                var relevant = false;
                for (var i = 0; i < mutations.length; i++) {
                    var added = mutations[i].addedNodes;
                    if (!added) continue;
                    for (var j = 0; j < added.length; j++) {
                        var n = added[j];
                        if (!n || n.nodeType !== 1) continue;
                        var tag = n.tagName;
                        if (tag === 'VIDEO' || tag === 'SOURCE' || tag === 'SCRIPT' ||
                            (n.querySelector && n.querySelector('video, source, script'))) {
                            relevant = true;
                            break;
                        }
                    }
                    if (relevant) break;
                }
                if (!relevant) return;

                var now = Date.now();
                var wait = Math.max(0, 400 - (now - lastMutationScanMs));
                if (mutationTimer) return;
                mutationTimer = setTimeout(function () {
                    mutationTimer = null;
                    lastMutationScanMs = Date.now();
                    scanDomAndScripts();
                }, wait);
            });
            obs.observe(document.documentElement, { childList: true, subtree: true });
        } catch (e) {}
    }

    function init() {
        applyCosmeticCss(adBlockEnabled);
        ensureStyle(FS_STYLE_ID, FS_CSS);
        injectPageHook();
        setupMutationObserver();
        scheduleScanPass();
    }

    if (document.documentElement) {
        init();
    } else {
        document.addEventListener('DOMContentLoaded', init, { once: true });
    }

    browser.runtime.onMessage.addListener(msg => {
        if (!msg || typeof msg !== 'object') return;
        if (msg.cmd === 'setAdBlock') {
            applyCosmeticCss(msg.enabled !== false);
            return;
        }
        if (msg.cmd === 'rescan') {
            seenUrls = Object.create(null);
            fetchedApis = Object.create(null);
            postedCount = 0;
            nudgedPlayClick = false;
            autoFullscreenApplied = false;
            try {
                document.querySelectorAll('video.' + FS_CLASS).forEach(function (v) {
                    v.classList.remove(FS_CLASS);
                });
            } catch (e) {}
            scheduleScanPass();
            return;
        }
        if (msg.cmd === 'pauseMedia') {
            try {
                document.querySelectorAll('video,audio').forEach(function (m) {
                    try {
                        m.classList.remove(FS_CLASS);
                        m.muted = true;
                        m.pause();
                    } catch (e) {}
                });
                if (document.fullscreenElement && document.exitFullscreen) {
                    document.exitFullscreen().catch(() => {});
                }
            } catch (e) {}
        }
    });
})();
