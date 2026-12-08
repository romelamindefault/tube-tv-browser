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
        const stockKeys = Array.isArray(msg.stockKeys) ? msg.stockKeys : [];
        const externalUrls = Array.isArray(msg.externalUrls)
            ? msg.externalUrls.map(u => String(u).trim()).filter(Boolean)
            : [];
        const customRules = String(msg.customRules || '');

        const existingImported = Array.from(µb.userSettings.importedLists || []);
        const desiredExternalSet = new Set(externalUrls);
        const toRemove = existingImported.filter(u => !desiredExternalSet.has(u));
        const toImport = externalUrls.filter(u => !existingImported.includes(u));

        const toSelect = [...stockKeys, ...externalUrls];
        if (customRules.trim().length > 0 && µb.userFiltersPath) {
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

    async function main() {
        const µb = await waitForUBlock();
        const port = browser.runtime.connectNative(NATIVE_APP);

        port.onMessage.addListener(async msg => {
            if (!msg || typeof msg !== 'object') return;
            const { id, cmd } = msg;
            const fn = handlers[cmd];
            if (!fn) {
                port.postMessage({ id, ok: false, error: 'Unknown command: ' + cmd });
                return;
            }
            try {
                const result = await fn(µb, msg);
                port.postMessage({ id, ok: true, result });
            } catch (e) {
                port.postMessage({ id, ok: false, error: String(e && e.message || e) });
            }
        });

        let lastTotal = -1;
        setInterval(async () => {
            try {
                const total = (µb.requestStats && µb.requestStats.blockedCount) || 0;
                const page = await getPageBlocked(µb);
                if (total !== lastTotal) {
                    lastTotal = total;
                    port.postMessage({ event: 'stats', blockedTotal: total, pageBlocked: page });
                }
            } catch (e) { /* ignore */ }
        }, 1500);

        port.postMessage({
            event: 'ready',
            version: browser.runtime.getManifest().version,
            blockedTotal: (µb.requestStats && µb.requestStats.blockedCount) || 0
        });
    }

    main().catch(e => console.error('[tubetv bridge]', e));
})();
