(function () {
    'use strict';
    if (window.__tubeTvHelperLoaded) return;
    window.__tubeTvHelperLoaded = true;

    var adBlockEnabled = true;
    var COSMETIC_STYLE_ID = '__tubetv_adblock_css';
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

    function applyCosmeticCss(enabled) {
        adBlockEnabled = !!enabled;
        try {
            window.dispatchEvent(new CustomEvent('__tubetv_adblock', { detail: { enabled: adBlockEnabled } }));
        } catch (e) {}
        try {
            var existing = document.getElementById(COSMETIC_STYLE_ID);
            if (!adBlockEnabled) {
                if (existing) existing.remove();
                return;
            }
            if (!existing) {
                var style = document.createElement('style');
                style.id = COSMETIC_STYLE_ID;
                style.textContent = COSMETIC_CSS;
                (document.head || document.documentElement).appendChild(style);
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

    function reportStream(url, label, isPlay, ua) {
        if (!url || typeof url !== 'string') return;
        if (url.indexOf('http://') !== 0 && url.indexOf('https://') !== 0) return;
        send({
            type: 'streamFound',
            url: url,
            label: label || '',
            title: document.title || '',
            mimeType: '',
            contentLength: 0,
            isPlay: !!isPlay,
            fromNetwork: false,
            userAgent: ua || navigator.userAgent || ''
        });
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
        try { window.dispatchEvent(new CustomEvent('__tubetv_scan')); } catch (err) {}
        scanVideoElement(t, true);
        scanAllVideos();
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

  var seenUrls = Object.create(null);
  var fetchedApis = Object.create(null);
  var postedCount = 0;

  function cleanUrl(u) {
    if (!u || typeof u !== 'string') return '';
    return u
      .replace(/\\\\\\//g, '/')
      .replace(/\\\\u002f/gi, '/')
      .replace(/\\\\u0026/gi, '&')
      .replace(/&amp;/g, '&')
      .trim()
      .replace(/[\\\\"'\\)\\]\\};,]+$/, '');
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

  function postStream(url, label, isPlay) {
    var clean = cleanUrl(url);
    if (!isMediaUrl(clean)) return;
    var lbl = String(label || '');
    var key = clean + '|' + lbl;
    if (seenUrls[key] && !isPlay) return;
    seenUrls[key] = true;
    postedCount++;
    window.postMessage({
      __tubetv: true,
      kind: 'stream',
      url: clean,
      label: lbl,
      isPlay: !!isPlay,
      userAgent: navigator.userAgent || ''
    }, '*');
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

  var inlineUrlRegex = /https?:(?:\\/|\\\\\\/){2}[^"'\\s<>\\\\]+?\\.(?:m3u8|mpd|mp4)(?:\\?[^"'\\s<>\\\\]*)?/gi;

  function scanTextForUrls(text) {
    if (!text || typeof text !== 'string' || text.length > 250000) return;
    if (text.indexOf('.m3u8') < 0 && text.indexOf('.mpd') < 0 && text.indexOf('.mp4') < 0) return;
    inlineUrlRegex.lastIndex = 0;
    var m;
    var hits = 0;
    while ((m = inlineUrlRegex.exec(text)) !== null && hits < 30) {
      postStream(m[0], '', false);
      hits++;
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

  function scanObject(obj, depth) {
    if (!obj || typeof obj !== 'object' || depth > 4) return;
    try {
      if (Array.isArray(obj)) {
        for (var i = 0; i < Math.min(obj.length, 30); i++) scanObject(obj[i], depth + 1);
        return;
      }
      var candUrl = obj.videoUrl || obj.url || obj.src || obj.file || obj.hls_url;
      var candLabel = obj.quality || obj.label || obj.resolution || '';
      if (typeof candUrl === 'string') {
        if (candUrl.indexOf('/get_media') >= 0 || candUrl.indexOf('/getmedia') >= 0) {
          maybeFetchMediaApi(candUrl);
        } else {
          postStream(candUrl, candLabel, false);
        }
      }
      var keys = Object.keys(obj);
      for (var k = 0; k < Math.min(keys.length, 55); k++) {
        var key = keys[k];
        var val = obj[key];
        if (typeof val === 'string') {
          if (val.indexOf('/get_media') >= 0 || val.indexOf('/getmedia') >= 0) {
            maybeFetchMediaApi(val);
          } else if (val.indexOf('http') === 0 &&
            (key.indexOf('video') >= 0 || key.indexOf('url') >= 0 || key.indexOf('hls') >= 0 ||
             val.indexOf('.m3u8') >= 0 || val.indexOf('.mpd') >= 0 || val.indexOf('.mp4') >= 0)) {
            postStream(val, '', false);
          }
        } else if (val && typeof val === 'object' &&
          (key === 'mediaDefinitions' || key === 'sources' || key === 'files' ||
           key === 'qualities' || key === 'qualityItems' || key === 'defaultQuality')) {
          scanObject(val, depth + 1);
        }
      }
    } catch (e) {}
  }

  function shouldInspectNetworkResponse(u) {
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
        try { postStream(reqUrl, '', false); } catch (e) {}
        var p = origFetch.apply(this, arguments);
        if (shouldInspectNetworkResponse(reqUrl)) {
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
    var origXhrOpen = XMLHttpRequest.prototype.open;
    var origXhrSend = XMLHttpRequest.prototype.send;
    XMLHttpRequest.prototype.open = function(m, u) {
      this.__tubeTvUrl = u || '';
      try { postStream(u, '', false); } catch (e) {}
      return origXhrOpen.apply(this, arguments);
    };
    XMLHttpRequest.prototype.send = function() {
      var xhr = this;
      if (shouldInspectNetworkResponse(xhr.__tubeTvUrl)) {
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
      return origXhrSend.apply(this, arguments);
    };
  } catch (e) {}

  function scanInlineScripts() {
    try {
      var scripts = document.querySelectorAll('script:not([src])');
      var limit = Math.min(scripts.length, 35);
      for (var i = 0; i < limit; i++) {
        scanTextForUrls(scripts[i].textContent);
      }
    } catch (e) {}
  }

  function scanPageConfigs() {
    try {
      var globals = ['flashvars', 'initials', 'html5player', 'video_player', 'qualityItems'];
      for (var g = 0; g < globals.length; g++) {
        var obj = window[globals[g]];
        if (obj) {
          scanObject(obj, 0);
          if (globals[g] === 'html5player') {
            var props = ['video_hls', 'video_url_high', 'video_url_low', 'hls_url'];
            for (var p = 0; p < props.length; p++) {
              if (typeof obj[props[p]] === 'string') postStream(obj[props[p]], '', false);
            }
          }
        }
      }
      var metas = document.querySelectorAll('meta[property="og:video"], meta[property="og:video:url"], meta[property="og:video:secure_url"]');
      for (var m = 0; m < metas.length; m++) {
        var c = metas[m].getAttribute('content');
        if (c) postStream(c, '', false);
      }
      var wKeys = Object.keys(window);
      for (var i = 0; i < wKeys.length; i++) {
        var k = wKeys[i];
        if (k.indexOf('flashvars') === 0 || k.indexOf('player') >= 0 || k.indexOf('video') >= 0) {
          var v = window[k];
          if (v && typeof v === 'object' && v !== window && !v.nodeType) scanObject(v, 0);
        }
      }
      scanInlineScripts();
    } catch (e) {}
  }

  function nudgeMainVideoForStream() {
    if (postedCount > 0) return;
    try {
      var videos = document.querySelectorAll('video');
      if (!videos || videos.length === 0 || videos.length > 3) return;
      for (var i = 0; i < videos.length; i++) {
        var v = videos[i];
        if (!v || (v.muted && v.loop)) continue;
        var cls = ((v.className || '') + ' ' + (v.id || '')).toLowerCase();
        if (cls.indexOf('preview') >= 0 || cls.indexOf('thumb') >= 0 || cls.indexOf('hover') >= 0) continue;
        var rect = v.getBoundingClientRect ? v.getBoundingClientRect() : null;
        if (rect && rect.width >= 280 && rect.height >= 160) {
          v.muted = true;
          var playPromise = v.play();
          if (playPromise && playPromise.catch) playPromise.catch(function() {});
          break;
        }
      }
    } catch (e) {}
  }

  window.addEventListener('__tubetv_scan', scanPageConfigs);
  if (document.readyState === 'loading') {
    document.addEventListener('DOMContentLoaded', scanPageConfigs, { once: true });
  } else {
    scanPageConfigs();
  }
  setTimeout(scanPageConfigs, 300);
  setTimeout(nudgeMainVideoForStream, 700);
  setTimeout(scanPageConfigs, 1200);
  setTimeout(nudgeMainVideoForStream, 1800);
  setTimeout(scanPageConfigs, 2500);
})();`;
            var s = document.createElement('script');
            s.textContent = code;
            (document.head || document.documentElement).appendChild(s);
            s.remove();
        } catch (e) {}
    }

    if (document.documentElement) {
        applyCosmeticCss(adBlockEnabled);
        injectPageHook();
    } else {
        document.addEventListener('DOMContentLoaded', function () {
            applyCosmeticCss(adBlockEnabled);
            injectPageHook();
        }, { once: true });
    }

    if (document.readyState === 'loading') {
        document.addEventListener('DOMContentLoaded', scanAllVideos, { once: true });
    } else {
        scanAllVideos();
    }
    setTimeout(scanAllVideos, 300);
    setTimeout(scanAllVideos, 1000);
    setTimeout(scanAllVideos, 2500);

    browser.runtime.onMessage.addListener(msg => {
        if (!msg || typeof msg !== 'object') return;
        if (msg.cmd === 'setAdBlock') {
            applyCosmeticCss(msg.enabled !== false);
            return;
        }
        if (msg.cmd === 'pauseMedia') {
            try {
                document.querySelectorAll('video,audio').forEach(function (m) {
                    try {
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
