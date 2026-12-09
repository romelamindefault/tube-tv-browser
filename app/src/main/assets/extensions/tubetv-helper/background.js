(function () {
    'use strict';

    const NATIVE_APP = 'tubetv_helper';
    const MAX_QUEUE = 64;

    let port = null;
    let portAcked = false;
    let reconnectTimer = null;
    const outboundQueue = [];
    const requestHeadersById = new Map();

    function flushQueue() {
        if (!port || !portAcked) return;
        while (outboundQueue.length > 0) {
            const msg = outboundQueue.shift();
            try {
                port.postMessage(msg);
            } catch (e) {
                outboundQueue.unshift(msg);
                scheduleReconnect();
                return;
            }
        }
    }

    function postToNative(msg) {
        if (port && portAcked) {
            try {
                port.postMessage(msg);
                return;
            } catch (e) {
                scheduleReconnect();
            }
        }
        if (outboundQueue.length >= MAX_QUEUE) {
            outboundQueue.shift();
        }
        outboundQueue.push(msg);
        if (!port) connectPort();
    }

    function scheduleReconnect() {
        port = null;
        portAcked = false;
        if (reconnectTimer) return;
        reconnectTimer = setTimeout(() => {
            reconnectTimer = null;
            connectPort();
        }, 500);
    }

    function connectPort() {
        if (port) return;
        try {
            const p = browser.runtime.connectNative(NATIVE_APP);
            port = p;
            portAcked = false;

            p.onDisconnect.addListener(() => {
                if (port === p) {
                    scheduleReconnect();
                }
            });

            p.onMessage.addListener(async msg => {
                if (!msg || typeof msg !== 'object') return;
                if (msg.cmd === 'ack') {
                    portAcked = true;
                    flushQueue();
                    return;
                }
                if (msg.cmd === 'pauseMedia') {
                    try {
                        const tabs = await browser.tabs.query({ active: true });
                        for (const tab of tabs) {
                            browser.tabs.sendMessage(tab.id, { cmd: 'pauseMedia' }).catch(() => {});
                        }
                    } catch (e) {}
                }
            });

            p.postMessage({ type: 'helperReady' });
        } catch (e) {
            scheduleReconnect();
        }
    }

    function isIgnoredAdOrPreview(url) {
        const low = url.toLowerCase();
        const path = low.split('?')[0].split('#')[0];
        if (path.endsWith('.ts') || path.endsWith('.m4s') || path.endsWith('.cmfv') || path.endsWith('.cmfa') ||
            path.endsWith('.jpg') || path.endsWith('.jpeg') || path.endsWith('.png') || path.endsWith('.webp') ||
            path.endsWith('.gif') || path.endsWith('.vtt') || path.endsWith('.css') || path.endsWith('.js')) {
            return true;
        }
        return low.indexOf('preview') >= 0 || low.indexOf('thumb') >= 0 || low.indexOf('sprite') >= 0 ||
            low.indexOf('preroll') >= 0 || low.indexOf('vast') >= 0 || low.indexOf('vmap') >= 0 ||
            low.indexOf('doubleclick') >= 0 || low.indexOf('exoclick') >= 0 ||
            low.indexOf('trafficjunky') >= 0 || low.indexOf('juicyads') >= 0;
    }

    function isCandidateStreamUrl(url) {
        if (!url || typeof url !== 'string') return false;
        if (url.indexOf('http://') !== 0 && url.indexOf('https://') !== 0) return false;
        if (isIgnoredAdOrPreview(url)) return false;

        const low = url.toLowerCase();
        const path = low.split('?')[0].split('#')[0];
        return path.endsWith('.m3u8') || path.endsWith('.mpd') || path.endsWith('.mp4') ||
            path.endsWith('.webm') || path.endsWith('.mkv') ||
            low.indexOf('.m3u8?') >= 0 || low.indexOf('.mpd?') >= 0 || low.indexOf('.mp4?') >= 0 ||
            low.indexOf('format=hls') >= 0 || low.indexOf('format=dash') >= 0 || low.indexOf('mime=video') >= 0;
    }

    function normalizeMimeFromContentType(ct) {
        if (!ct) return '';
        const low = ct.toLowerCase().split(';')[0].trim();
        if (low === 'application/vnd.apple.mpegurl' || low === 'application/x-mpegurl' || low === 'audio/mpegurl') {
            return 'application/vnd.apple.mpegurl';
        }
        if (low === 'application/dash+xml') return 'application/dash+xml';
        if (low === 'video/mp4') return 'video/mp4';
        if (low === 'video/webm') return 'video/webm';
        if (low === 'video/x-matroska') return 'video/x-matroska';
        return '';
    }

    if (browser.webRequest) {
        if (browser.webRequest.onBeforeSendHeaders) {
            browser.webRequest.onBeforeSendHeaders.addListener(
                details => {
                    if (!details || !details.url) return;
                    if (details.url.indexOf('http://') !== 0 && details.url.indexOf('https://') !== 0) return;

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
                    if (details.requestId) {
                        requestHeadersById.set(details.requestId, headers);
                        if (requestHeadersById.size > 300) {
                            const oldest = requestHeadersById.keys().next().value;
                            if (oldest !== undefined) requestHeadersById.delete(oldest);
                        }
                    }

                    if (isCandidateStreamUrl(details.url)) {
                        postToNative({
                            type: 'streamFound',
                            url: details.url,
                            label: '',
                            title: '',
                            mimeType: '',
                            isPlay: false,
                            headers: headers
                        });
                    }
                },
                { urls: ['<all_urls>'] },
                ['requestHeaders']
            );
        }

        if (browser.webRequest.onHeadersReceived) {
            browser.webRequest.onHeadersReceived.addListener(
                details => {
                    if (!details || !details.url || !Array.isArray(details.responseHeaders)) return;
                    if (details.url.indexOf('http://') !== 0 && details.url.indexOf('https://') !== 0) return;
                    if (isIgnoredAdOrPreview(details.url)) return;

                    let ct = '';
                    let contentLen = -1;
                    for (const h of details.responseHeaders) {
                        if (!h || !h.name || !h.value) continue;
                        const n = h.name.toLowerCase();
                        if (n === 'content-type') ct = h.value;
                        else if (n === 'content-length') contentLen = parseInt(h.value, 10);
                    }

                    const mime = normalizeMimeFromContentType(ct);
                    if (!mime) return;
                    // Ignore < 1.5 MB MP4 hover previews on channel grids
                    if (mime === 'video/mp4' && contentLen > 0 && contentLen < 1500 * 1024) return;

                    const headers = requestHeadersById.get(details.requestId) || {};
                    postToNative({
                        type: 'streamFound',
                        url: details.url,
                        label: '',
                        title: '',
                        mimeType: mime,
                        contentLength: contentLen > 0 ? contentLen : 0,
                        isPlay: false,
                        headers: headers
                    });
                },
                { urls: ['<all_urls>'] },
                ['responseHeaders']
            );
        }

        const cleanup = details => {
            if (details && details.requestId) {
                requestHeadersById.delete(details.requestId);
            }
        };
        if (browser.webRequest.onCompleted) browser.webRequest.onCompleted.addListener(cleanup, { urls: ['<all_urls>'] });
        if (browser.webRequest.onErrorOccurred) browser.webRequest.onErrorOccurred.addListener(cleanup, { urls: ['<all_urls>'] });
    }

    browser.runtime.onMessage.addListener(msg => {
        if (!msg || typeof msg !== 'object') return;
        if (msg.type === 'streamFound' || msg.type === 'videoPlayStarted') {
            postToNative(msg);
        }
    });

    // Wait briefly so Kotlin's async ensureBuiltIn().accept { setMessageDelegate } finishes first,
    // and auto-reconnect if needed.
    setTimeout(connectPort, 350);
})();
