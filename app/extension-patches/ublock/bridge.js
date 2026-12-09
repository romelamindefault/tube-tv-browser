/*
 * TubeTV <-> uBlock Origin native messaging bridge.
 * Patched into uBlock Origin's background page at build time (app/build.gradle.kts).
 */
(function () {
    'use strict';

    const NATIVE_APP = 'tubetv_ublock';
    const sleep = ms => new Promise(r => setTimeout(r, ms));

    async function waitForUBlock() {
        for (let i = 0; i < 600; i++) {
            const µb = self.µBlock;
            if (µb && µb.isReadyPromise) {
                await µb.isReadyPromise;
                return µb;
            }
            await sleep(100);
        }
        throw new Error('uBlock Origin did not start');
    }

    async function getPageBlocked(µb) {
        let blocked = 0;
        try {
            const tabs = await browser.tabs.query({ active: true });
            for (const tab of tabs) {
                const ps = µb.pageStoreFromTabId(tab.id);
                if (ps && ps.counts && ps.counts.blocked) {
                    blocked = Math.max(blocked, ps.counts.blocked.any || 0);
                }
            }
        } catch (e) { /* ignore */ }
        return blocked;
    }

    async function syncConfig(µb, msg) {
        const rawStockKeys = Array.isArray(msg.stockKeys) ? msg.stockKeys : [];
        const available = µb.availableFilterLists || {};
        const hasCatalog = Object.keys(available).length > 0;
        const stockKeys = hasCatalog
            ? rawStockKeys.filter(k => Object.prototype.hasOwnProperty.call(available, k))
            : rawStockKeys;

        const externalUrls = Array.isArray(msg.externalUrls)
            ? msg.externalUrls.map(u => String(u).trim()).filter(Boolean)
            : [];
        const customRules = String(msg.customRules || '');

        if (µb.userSettings) {
            µb.userSettings.parseAllABPHideFilters = true;
            if (Object.prototype.hasOwnProperty.call(µb.userSettings, 'noCosmeticFiltering')) {
                µb.userSettings.noCosmeticFiltering = false;
            }
            if (typeof µb.saveUserSettings === 'function') {
                µb.saveUserSettings();
            }
        }

        const existingImported = Array.from((µb.userSettings && µb.userSettings.importedLists) || []);
        const desiredExternalSet = new Set(externalUrls);
        const toRemove = existingImported.filter(u => !desiredExternalSet.has(u));
        const toImport = externalUrls.filter(u => !existingImported.includes(u));

        const selectedBase = stockKeys.length > 0
            ? stockKeys
            : Array.from(µb.selectedFilterLists || []);
        const toSelect = [...selectedBase, ...externalUrls];
        if (customRules.trim().length > 0 && µb.userFiltersPath && !toSelect.includes(µb.userFiltersPath)) {
            toSelect.push(µb.userFiltersPath);
        }

        if (toRemove.length > 0) {
            µb.applyFilterListSelection({ toRemove });
        }
        if (toImport.length > 0) {
            µb.applyFilterListSelection({ toImport: toImport.join('\n') });
        }
        µb.applyFilterListSelection({ toSelect, merge: false });

        if (µb.userFiltersPath) {
            await µb.saveUserFilters(customRules);
        }
        await µb.loadFilterLists();

        const blockedTotal = (µb.requestStats && µb.requestStats.blockedCount) || 0;
        const pageBlocked = await getPageBlocked(µb);
        return {
            blockedTotal,
            pageBlocked,
            selectedCount: (µb.selectedFilterLists || []).length
        };
    }

    const handlers = {
        async ping() { return 'pong'; },

        async syncConfig(µb, msg) {
            return syncConfig(µb, msg);
        },

        async updateLists(µb) {
            µb.scheduleAssetUpdater({ now: true, fetchDelay: 100, auto: true });
            await µb.loadFilterLists();
            return { updated: true };
        },

        async getStats(µb) {
            return {
                blockedTotal: (µb.requestStats && µb.requestStats.blockedCount) || 0,
                pageBlocked: await getPageBlocked(µb)
            };
        }
    };

    let activePort = null;
    let reconnectTimer = null;
    let µBlockRef = null;

    function scheduleReconnect() {
        activePort = null;
        if (reconnectTimer) return;
        reconnectTimer = setTimeout(() => {
            reconnectTimer = null;
            connectPort();
        }, 500);
    }

    function connectPort() {
        if (!µBlockRef || activePort) return;
        try {
            const p = browser.runtime.connectNative(NATIVE_APP);
            activePort = p;

            p.onDisconnect.addListener(() => {
                if (activePort === p) {
                    scheduleReconnect();
                }
            });

            p.onMessage.addListener(async msg => {
                if (!msg || typeof msg !== 'object') return;
                if (msg.cmd === 'ack') return;
                const { id, cmd } = msg;
                const fn = handlers[cmd];
                if (!fn) {
                    try {
                        p.postMessage({ id, ok: false, error: 'Unknown command: ' + cmd });
                    } catch (e) {}
                    return;
                }
                try {
                    const result = await fn(µBlockRef, msg);
                    p.postMessage({ id, ok: true, result });
                } catch (e) {
                    try {
                        p.postMessage({ id, ok: false, error: String(e && e.message || e) });
                    } catch (ignored) {}
                }
            });

            p.postMessage({
                event: 'ready',
                version: browser.runtime.getManifest().version,
                blockedTotal: (µBlockRef.requestStats && µBlockRef.requestStats.blockedCount) || 0
            });
        } catch (e) {
            scheduleReconnect();
        }
    }

    async function main() {
        µBlockRef = await waitForUBlock();
        connectPort();

        let lastTotal = -1;
        setInterval(async () => {
            if (!µBlockRef || !activePort) return;
            try {
                const total = (µBlockRef.requestStats && µBlockRef.requestStats.blockedCount) || 0;
                const page = await getPageBlocked(µBlockRef);
                if (total !== lastTotal) {
                    lastTotal = total;
                    activePort.postMessage({ event: 'stats', blockedTotal: total, pageBlocked: page });
                }
            } catch (e) {
                scheduleReconnect();
            }
        }, 1500);
    }

    main().catch(e => console.error('[tubetv bridge]', e));
})();
