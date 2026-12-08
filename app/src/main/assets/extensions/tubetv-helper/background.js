(function () {
    'use strict';

    const port = browser.runtime.connectNative('tubetv_helper');

    port.onMessage.addListener(async msg => {
        if (!msg || typeof msg !== 'object') return;
        if (msg.cmd === 'pauseMedia') {
            try {
                const tabs = await browser.tabs.query({ active: true });
                for (const tab of tabs) {
                    browser.tabs.sendMessage(tab.id, { cmd: 'pauseMedia' }).catch(() => {});
                }
            } catch (e) { /* ignore */ }
        }
    });

    browser.runtime.onMessage.addListener((msg) => {
        if (!msg || typeof msg !== 'object') return;
        if (msg.type === 'streamFound') {
            try {
                port.postMessage(msg);
            } catch (e) { /* ignore */ }
        }
    });
})();
