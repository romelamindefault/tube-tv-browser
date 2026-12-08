(function () {
    'use strict';
    if (window.__tubeTvHelperLoaded) return;
    window.__tubeTvHelperLoaded = true;

    function report(url, label, isPlay) {
        if (!url || typeof url !== 'string') return;
        if (url.indexOf('http://') !== 0 && url.indexOf('https://') !== 0) return;
        try {
            browser.runtime.sendMessage({
                type: 'streamFound',
                url: url,
                label: label || '',
                title: document.title || '',
                isPlay: !!isPlay
            }).catch(() => {});
        } catch (e) {}
    }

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

    try {
        var origPlay = HTMLMediaElement.prototype.play;
        HTMLMediaElement.prototype.play = function () {
            try { scanVideoElement(this, true); } catch (e) {}
            return origPlay.apply(this, arguments);
        };
    } catch (e) {}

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
            window.fetch = function (input) {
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
        XMLHttpRequest.prototype.open = function (method, url) {
            try { checkNetworkStr(url); } catch (e) {}
            return origOpen.apply(this, arguments);
        };
    } catch (e) {}

    browser.runtime.onMessage.addListener((msg) => {
        if (msg && msg.cmd === 'pauseMedia') {
            try {
                document.querySelectorAll('video,audio').forEach(function (m) {
                    try { m.pause(); } catch (e) {}
                });
            } catch (e) {}
        }
    });

    if (document.readyState === 'loading') {
        document.addEventListener('DOMContentLoaded', () => {
            document.querySelectorAll('video').forEach(v => scanVideoElement(v, false));
        });
    } else {
        document.querySelectorAll('video').forEach(v => scanVideoElement(v, false));
    }
})();
