(function () {
    'use strict';
    if (window.__tubeTvHelperLoaded) return;
    window.__tubeTvHelperLoaded = true;

    function send(payload) {
        try {
            browser.runtime.sendMessage(payload).catch(() => {});
        } catch (e) {}
    }

    function reportStream(url, label, isPlay) {
        if (!url || typeof url !== 'string') return;
        if (url.indexOf('http://') !== 0 && url.indexOf('https://') !== 0) return;
        send({
            type: 'streamFound',
            url: url,
            label: label || '',
            title: document.title || '',
            mimeType: '',
            contentLength: 0,
            isPlay: !!isPlay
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
            reportStream(d.url, d.label || '', !!d.isPlay);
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
  var seenUrls = Object.create(null);
  function postStream(url, label, isPlay) {
    if (!url || typeof url !== 'string') return;
    var clean = url.replace(/\\\\\\//g, '/').trim();
    if (clean.indexOf('http://') !== 0 && clean.indexOf('https://') !== 0) return;
    var low = clean.toLowerCase();
    if (low.indexOf('preview') >= 0 || low.indexOf('thumb') >= 0 || low.indexOf('sprite') >= 0 ||
        low.indexOf('preroll') >= 0 || low.indexOf('vast') >= 0) return;
    var key = clean + '|' + String(label || '');
    if (seenUrls[key] && !isPlay) return;
    seenUrls[key] = true;
    window.postMessage({ __tubetv: true, kind: 'stream', url: clean, label: String(label || ''), isPlay: !!isPlay }, '*');
  }
  function checkStr(u) {
    if (!u || typeof u !== 'string') return;
    var low = u.toLowerCase();
    if (low.indexOf('.m3u8') >= 0 || low.indexOf('.mpd') >= 0 || low.indexOf('.mp4') >= 0) {
      postStream(u, '', false);
    }
  }
  try {
    if (window.fetch) {
      var origFetch = window.fetch;
      window.fetch = function(input) {
        try { checkStr(typeof input === 'string' ? input : (input && input.url)); } catch (e) {}
        return origFetch.apply(this, arguments);
      };
    }
  } catch (e) {}
  try {
    var origOpen = XMLHttpRequest.prototype.open;
    XMLHttpRequest.prototype.open = function(m, u) {
      try { checkStr(u); } catch (e) {}
      return origOpen.apply(this, arguments);
    };
  } catch (e) {}
  function scanObject(obj, depth) {
    if (!obj || typeof obj !== 'object' || depth > 3) return;
    try {
      if (Array.isArray(obj)) {
        for (var i = 0; i < Math.min(obj.length, 25); i++) scanObject(obj[i], depth + 1);
        return;
      }
      var candUrl = obj.videoUrl || obj.url || obj.src || obj.file;
      var candLabel = obj.quality || obj.label || obj.resolution || '';
      if (typeof candUrl === 'string' && candUrl.indexOf('http') === 0) {
        checkStr(candUrl);
        if (candLabel) postStream(candUrl, candLabel, false);
      }
      var keys = Object.keys(obj);
      for (var k = 0; k < Math.min(keys.length, 45); k++) {
        var key = keys[k];
        var val = obj[key];
        if (typeof val === 'string' && val.indexOf('http') === 0) {
          if (key.indexOf('video') >= 0 || key.indexOf('url') >= 0 || val.indexOf('.m3u8') >= 0 || val.indexOf('.mp4') >= 0) {
            checkStr(val);
          }
        } else if (val && typeof val === 'object' &&
          (key === 'mediaDefinitions' || key === 'sources' || key === 'files' || key === 'qualities' || key === 'qualityItems')) {
          scanObject(val, depth + 1);
        }
      }
    } catch (e) {}
  }
  var inlineUrlRegex = /https?:(?:\\/|\\\\\\/){2}[^"'\\s<>]+?\\.(?:m3u8|mpd|mp4)(?:\\?[^"'\\s<>]*)?/gi;
  function scanInlineScripts() {
    try {
      var scripts = document.querySelectorAll('script:not([src])');
      var limit = Math.min(scripts.length, 35);
      for (var i = 0; i < limit; i++) {
        var text = scripts[i].textContent;
        if (!text || text.length > 200000) continue;
        if (text.indexOf('.m3u8') < 0 && text.indexOf('.mpd') < 0 && text.indexOf('.mp4') < 0) continue;
        inlineUrlRegex.lastIndex = 0;
        var m;
        var hits = 0;
        while ((m = inlineUrlRegex.exec(text)) !== null && hits < 25) {
          postStream(m[0], '', false);
          hits++;
        }
      }
    } catch (e) {}
  }
  function scanPageConfigs() {
    try {
      var globals = ['flashvars', 'initials', 'html5player', 'video_player', 'qualityItems'];
      for (var g = 0; g < globals.length; g++) {
        if (window[globals[g]]) scanObject(window[globals[g]], 0);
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
  window.addEventListener('__tubetv_scan', scanPageConfigs);
  if (document.readyState === 'loading') {
    document.addEventListener('DOMContentLoaded', scanPageConfigs, { once: true });
  } else {
    scanPageConfigs();
  }
  setTimeout(scanPageConfigs, 300);
  setTimeout(scanPageConfigs, 1200);
  setTimeout(scanPageConfigs, 2500);
})();`;
            var s = document.createElement('script');
            s.textContent = code;
            (document.head || document.documentElement).appendChild(s);
            s.remove();
        } catch (e) {}
    }

    if (document.documentElement) {
        injectPageHook();
    } else {
        document.addEventListener('DOMContentLoaded', injectPageHook, { once: true });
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
        if (msg && msg.cmd === 'pauseMedia') {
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
