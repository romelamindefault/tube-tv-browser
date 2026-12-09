(function () {
    'use strict';

    const NATIVE_APP = 'tubetv_helper';
    const MAX_QUEUE = 64;

    let port = null;
    let portAcked = false;
    let reconnectTimer = null;
    const outboundQueue = [];
    const requestHeadersById = new Map();

    let adBlockEnabled = true;
    let helperBlockedCount = 0;
    let lastReportedBlocked = 0;
    let lastBlockedPostMs = 0;

    const blockedDomains = new Set([
        'exoclick.com', 'exosrv.com', 'realsrv.com', 'pemsrv.com', 'orbsrv.com', 'labadena.com',
        'magsrv.com', 'oclasrv.com', 'exdynsrv.com', 'syndication.exoclick.com', 'main.exoclick.com',
        'trafficjunky.com', 'trafficjunky.net', 'doublepimp.com', 'juicyads.com', 'jads.co',
        'trafficstars.com', 'trafficfactory.biz', 'tsyndicate.com', 'tsyndicate.net', 'tsyndicate.org',
        'adtng.com', 'popads.net', 'popcash.net', 'propellerads.com', 'propellerclick.com',
        'adsterra.com', 'adsterratools.com', 'highperformanceformat.com', 'profitabledisplaynetwork.com',
        'clickadu.com', 'hilltopads.net', 'hilltopads.com', 'plugrush.com', 'twinred.com',
        'crakrevenue.com', 'crackrevenue.com', 'adxpansion.com', 'eroadvertising.com',
        'ero-advertising.com', 'adnium.com', 'trafficforce.com', 'trafficholder.com',
        'adcash.com', 'acscdn.com', 'onclickalgo.com', 'onclickmax.com', 'onclkds.com',
        'pushame.com', 'pushwhy.com', 'deloplen.com', 'betteradsystem.com', 'adultadworld.com',
        'adserverpub.com', 'clickadilla.com', 'evadav.com', 'galaksion.com', 'richpush.co',
        'richads.com', 'zeropark.com', 'kadam.net', 'monetag.com', 'alwingulla.com',
        'thaudray.com', 'gloaphoo.net', 'xlirdr.com', 'xlivrdr.com', 'xlviirdr.com',
        'strpjmp.com', 'bngpt.com', 'bngprm.com', 'rmhfrtnd.com',
        'doubleclick.net', 'googlesyndication.com', 'googleadservices.com', 'imasdk.googleapis.com',
        'taboola.com', 'outbrain.com', 'mgid.com', 'revcontent.com', 'criteo.com', 'criteo.net',
        'adnxs.com', 'rubiconproject.com', 'pubmatic.com', 'openx.net', 'smartadserver.com',
        'spotxchange.com', 'spotx.tv', 'springserve.com', 'moatads.com', 's0.2mdn.net',
        'fwmrm.net', 'innovid.com', 'doubleverify.com', 'adsafeprotected.com', 'videoadex.com',
        'teads.tv', 'lkqd.net', 'aniview.com', 'connatix.com', 'primis.tech', 'vidazoo.com'
    ]);

    const thirdPartyBlockedDomains = new Set([
        'chaturbate.com', 'stripchat.com', 'stripchatgirls.com', 'bongacams.com',
        'livejasmin.com', 'camsoda.com', 'jerkmate.com', 'awempire.com', 'imlive.com',
        'myfreecams.com', 'cam4.com', 'flirt4free.com', 'xhamsterlive.com', 'liveprivates.com',
        'ero-video.net'
    ]);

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

    async function broadcastAdBlockToTabs() {
        try {
            const tabs = await browser.tabs.query({});
            for (const tab of tabs) {
                browser.tabs.sendMessage(tab.id, {
                    cmd: 'setAdBlock',
                    enabled: adBlockEnabled
                }).catch(() => {});
            }
        } catch (e) {}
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
                    return;
                }
                if (msg.cmd === 'rescan') {
                    try {
                        const tabs = await browser.tabs.query({ active: true });
                        for (const tab of tabs) {
                            browser.tabs.sendMessage(tab.id, { cmd: 'rescan' }).catch(() => {});
                        }
                    } catch (e) {}
                    return;
                }
                if (msg.cmd === 'setAdBlock') {
                    adBlockEnabled = msg.enabled !== false;
                    if (Array.isArray(msg.domains)) {
                        for (const d of msg.domains) {
                            if (typeof d === 'string' && d.trim()) {
                                blockedDomains.add(d.trim().toLowerCase());
                            }
                        }
                    }
                    if (Array.isArray(msg.thirdPartyDomains)) {
                        for (const d of msg.thirdPartyDomains) {
                            if (typeof d === 'string' && d.trim()) {
                                thirdPartyBlockedDomains.add(d.trim().toLowerCase());
                            }
                        }
                    }
                    await broadcastAdBlockToTabs();
                }
            });

            p.postMessage({ type: 'helperReady' });
        } catch (e) {
            scheduleReconnect();
        }
    }

    function extractHost(url) {
        if (!url || typeof url !== 'string') return '';
        try {
            return new URL(url).hostname.toLowerCase();
        } catch (e) {
            const noScheme = url.split('://')[1] || '';
            return noScheme.split('/')[0].split(':')[0].toLowerCase();
        }
    }

    function hostMatchesSet(host, domainSet) {
        if (!host) return false;
        let cur = host;
        while (cur.length > 0) {
            if (domainSet.has(cur)) return true;
            const dot = cur.indexOf('.');
            if (dot < 0) break;
            cur = cur.slice(dot + 1);
        }
        return false;
    }

    function isSameBaseHost(h1, h2) {
        if (!h1 || !h2) return false;
        if (h1 === h2) return true;
        return h1.endsWith('.' + h2) || h2.endsWith('.' + h1);
    }

    function isVideoAdOrPopUrl(low) {
        return low.indexOf('/vast.xml') >= 0 || low.indexOf('/vmap.xml') >= 0 ||
            low.indexOf('/vast/') >= 0 || low.indexOf('/vmap/') >= 0 ||
            low.indexOf('/preroll') >= 0 || low.indexOf('/pre-roll') >= 0 ||
            low.indexOf('/midroll') >= 0 || low.indexOf('/mid-roll') >= 0 ||
            low.indexOf('/adtag') >= 0 || low.indexOf('/video_ad') >= 0 ||
            low.indexOf('/videoad') >= 0 || low.indexOf('ima3.js') >= 0 ||
            low.indexOf('vast.php') >= 0 || low.indexOf('preroll.mp4') >= 0 ||
            low.indexOf('ad_vast') >= 0 || low.indexOf('outstream') >= 0 ||
            low.indexOf('popunder') >= 0 || low.indexOf('pop-under') >= 0 ||
            low.indexOf('/pop.js') >= 0 || low.indexOf('/pops.js') >= 0 ||
            low.indexOf('clicktrack') >= 0 || low.indexOf('trackclick') >= 0;
    }

    function recordHelperBlock() {
        helperBlockedCount++;
        const now = Date.now();
        if (helperBlockedCount === 1 ||
            (helperBlockedCount - lastReportedBlocked >= 5) ||
            (now - lastBlockedPostMs >= 800)) {
            lastReportedBlocked = helperBlockedCount;
            lastBlockedPostMs = now;
            postToNative({ type: 'helperAdBlocked', total: helperBlockedCount });
        }
    }

    function isIgnoredAdOrPreview(url) {
        const low = url.toLowerCase();
        const path = low.split('?')[0].split('#')[0];
        if (path.endsWith('.ts') || path.endsWith('.m4s') || path.endsWith('.cmfv') || path.endsWith('.cmfa') ||
            path.endsWith('.jpg') || path.endsWith('.jpeg') || path.endsWith('.png') || path.endsWith('.webp') ||
            path.endsWith('.gif') || path.endsWith('.vtt') || path.endsWith('.css') || path.endsWith('.js') ||
            path.endsWith('.json') || path.endsWith('.html') || path.endsWith('.htm') || path.endsWith('.xml')) {
            return true;
        }
        return low.indexOf('preview') >= 0 || low.indexOf('videopreview') >= 0 ||
            low.indexOf('mp4_preview') >= 0 || low.indexOf('t-preview') >= 0 ||
            low.indexOf('/previews/') >= 0 || low.indexOf('small.mp4') >= 0 ||
            low.indexOf('/get_media') >= 0 || low.indexOf('/getmedia') >= 0 ||
            low.indexOf('trailer') >= 0 || low.indexOf('_mini') >= 0 ||
            low.indexOf('thumb') >= 0 || low.indexOf('sprite') >= 0 ||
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
            path.endsWith('.webm') || path.endsWith('.mkv') || path.endsWith('.mov') ||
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

    const CANONICAL_HEADER_NAMES = {
        'cookie': 'Cookie',
        'referer': 'Referer',
        'origin': 'Origin',
        'user-agent': 'User-Agent',
        'authorization': 'Authorization'
    };

    if (browser.webRequest) {
        if (browser.webRequest.onBeforeRequest) {
            browser.webRequest.onBeforeRequest.addListener(
                details => {
                    if (!adBlockEnabled || !details || !details.url) return;
                    if (details.type === 'main_frame') return;
                    const url = details.url;
                    if (url.indexOf('http://') !== 0 && url.indexOf('https://') !== 0) return;

                    const reqHost = extractHost(url);
                    const docHost = extractHost(details.documentUrl || details.originUrl || '');
                    const is3p = !!(docHost && reqHost && !isSameBaseHost(reqHost, docHost));
                    const low = url.toLowerCase();

                    if (hostMatchesSet(reqHost, blockedDomains) ||
                        (is3p && hostMatchesSet(reqHost, thirdPartyBlockedDomains)) ||
                        isVideoAdOrPopUrl(low)) {
                        recordHelperBlock();
                        return { cancel: true };
                    }
                },
                { urls: ['<all_urls>'] },
                ['blocking']
            );
        }

        if (browser.webRequest.onBeforeSendHeaders) {
            browser.webRequest.onBeforeSendHeaders.addListener(
                details => {
                    if (!details || !details.url) return;
                    if (details.url.indexOf('http://') !== 0 && details.url.indexOf('https://') !== 0) return;

                    const headers = {};
                    if (Array.isArray(details.requestHeaders)) {
                        for (const h of details.requestHeaders) {
                            if (!h || !h.name || !h.value) continue;
                            const canonical = CANONICAL_HEADER_NAMES[h.name.toLowerCase()];
                            if (canonical) {
                                headers[canonical] = h.value;
                            }
                        }
                    }
                    if (!headers.Referer && details.originUrl) {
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
                            fromNetwork: true,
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
                        fromNetwork: true,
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
        if (msg.type === 'getAdBlockState') {
            return Promise.resolve({ enabled: adBlockEnabled });
        }
        if (msg.type === 'streamFound' || msg.type === 'videoPlayStarted') {
            postToNative(msg);
        }
    });

    setTimeout(connectPort, 350);
})();
