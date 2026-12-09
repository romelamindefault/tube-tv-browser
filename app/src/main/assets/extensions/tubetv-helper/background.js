(function () {
    'use strict';

    const port = browser.runtime.connectNative('tubetv_helper');

    function isCandidateStreamUrl(url) {
        if (!url || typeof url !== 'string') return false;
        if (url.indexOf('http://') !== 0 && url.indexOf('https://') !== 0) return false;
        const low = url.toLowerCase();
        const path = low.split('?')[0].split('#')[0];

        if (path.endsWith('.ts') || path.endsWith('.m4s') || path.endsWith('.cmfv') || path.endsWith('.cmfa') ||
            path.endsWith('.jpg') || path.endsWith('.jpeg') || path.endsWith('.png') || path.endsWith('.webp') ||
            path.endsWith('.gif') || path.endsWith('.vtt') || path.endsWith('.css') || path.endsWith('.js')) {
            return false;
        }
        if (low.indexOf('preview') >= 0 || low.indexOf('thumb') >= 0 || low.indexOf('sprite') >= 0 ||
            low.indexOf('preroll') >= 0 || low.indexOf('vast') >= 0 || low.indexOf('vmap') >= 0 ||
            low.indexOf('doubleclick') >= 0 || low.indexOf('exoclick') >= 0 ||
            low.indexOf('trafficjunky') >= 0 || low.indexOf('juicyads') >= 0) {
            return false;
        }
        return path.endsWith('.m3u8') || path.endsWith('.mpd') || path.endsWith('.mp4') ||
            path.endsWith('.webm') || path.endsWith('.mkv') ||
            low.indexOf('.m3u8?') >= 0 || low.indexOf('.mpd?') >= 0 || low.indexOf('.mp4?') >= 0 ||
            low.indexOf('format=hls') >= 0 || low.indexOf('format=dash') >= 0 || low.indexOf('mime=video') >= 0;
    }

    if (browser.webRequest && browser.webRequest.onBeforeSendHeaders) {
        browser.webRequest.onBeforeSendHeaders.addListener(
            details => {
                if (!details || !isCandidateStreamUrl(details.url)) return;
                const headers = {};
                if (Array.isArray(details.requestHeaders)) {
                    for (const h of details.requestHeaders) {
                        if (!h || !h.name || !h.value) continue;
                        const n = h.name.toLowerCase();
                        if (n === 'cookie' || n === 'referer' || n === 'origin' || n === 'user-agent' || n === 'authorization') {
                            headers[h.name] = h.value;
                        }
                    }
                }
                if (!headers.Referer && !headers.referer && details.originUrl) {
                    headers.Referer = details.originUrl;
                }
                try {
                    port.postMessage({
                        type: 'streamFound',
                        url: details.url,
                        label: '',
                        title: '',
                        isPlay: false,
                        headers: headers
                    });
                } catch (e) {}
            },
            { urls: ['<all_urls>'] },
            ['requestHeaders']
        );
    }

    port.onMessage.addListener(async msg => {
        if (!msg || typeof msg !== 'object') return;
        if (msg.cmd === 'pauseMedia') {
            try {
                const tabs = await browser.tabs.query({ active: true });
                for (const tab of tabs) {
                    browser.tabs.sendMessage(tab.id, { cmd: 'pauseMedia' }).catch(() => {});
                }
            } catch (e) {}
        }
    });

    browser.runtime.onMessage.addListener(msg => {
        if (!msg || typeof msg !== 'object') return;
        if (msg.type === 'streamFound' || msg.type === 'videoPlayStarted') {
            try {
                port.postMessage(msg);
            } catch (e) {}
        }
    });
})();
