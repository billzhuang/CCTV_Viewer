package com.eanyatonic.cctvViewer;

/**
 * JavaScript snippets injected into the system WebView to strip clutter,
 * animations, and non-video DOM nodes on yangshipin.cn and tv.cctv.com,
 * and to report playback readiness, heartbeats, and token-expiry stalls.
 */
public final class PageScripts {

    private PageScripts() {
    }

    public static String finAssignment(int fin) {
        return "window.__fin=" + fin + ";";
    }

    public static final String PAGE_CLEANUP_JS =
            """
                    // 事件驱动清理央视网/央视频冗余节点与动画，降低 WebView 渲染负载
                    if (location.hostname.indexOf('cctv.com') >= 0 && !window.__fastLoadingActive) {
                        window.__fastLoadingActive = true;
                        var scriptKeywords = ['login', 'index', 'daohang', 'grey', 'jquery'];
                        var classNames = ['newmap', 'newtopbz', 'newtopbzTV', 'column_wrapper'];
                        function cleanScripts(root) {
                            var list = root.tagName === 'SCRIPT'
                                ? [root]
                                : (root.querySelectorAll ? root.querySelectorAll('script') : []);
                            for (var i = 0; i < list.length; i++) {
                                var s = list[i];
                                try {
                                    if (s.src && scriptKeywords.some(function (k) { return s.src.indexOf(k) >= 0; })) {
                                        s.src = '';
                                    }
                                } catch (e) {}
                            }
                        }
                        function cleanDivs(root) {
                            var divs = [];
                            if (root.tagName === 'DIV') divs.push(root);
                            if (root.querySelectorAll) {
                                for (var c = 0; c < classNames.length; c++) {
                                    var found = root.querySelectorAll('.' + classNames[c]);
                                    for (var j = 0; j < found.length; j++) divs.push(found[j]);
                                }
                            }
                            for (var d = 0; d < divs.length; d++) {
                                try { divs[d].innerHTML = ''; } catch (e) {}
                            }
                        }
                        cleanScripts(document);
                        cleanDivs(document);
                        var mo = new MutationObserver(function (muts) {
                            for (var m = 0; m < muts.length; m++) {
                                var added = muts[m].addedNodes || [];
                                for (var n = 0; n < added.length; n++) {
                                    var node = added[n];
                                    if (node && node.nodeType === 1) {
                                        cleanScripts(node);
                                        cleanDivs(node);
                                    }
                                }
                            }
                            if (document.querySelector('#player_pagefullscreen_yes_player')
                                    || document.querySelector('.videoFull')) {
                                try { mo.disconnect(); } catch (e) {}
                                window.__fastLoadingActive = false;
                            }
                        });
                        try { mo.observe(document.documentElement, { childList: true, subtree: true }); } catch (e) {}
                        setTimeout(function () {
                            try { mo.disconnect(); } catch (e) {}
                            window.__fastLoadingActive = false;
                        }, 10000);
                    } else if (location.hostname.indexOf('yangshipin.cn') >= 0 && !window.__yspOptimized) {
                        window.__yspOptimized = true;
                        try {
                            var st = document.createElement('style');
                            st.id = '__tv_opt_style';
                            st.textContent = '*,*::before,*::after{animation:none!important;'
                                + 'transition:none!important;box-shadow:none!important;'
                                + 'backdrop-filter:none!important;filter:none!important;}'
                                + 'header,footer,aside,.header,.footer,.sidebar,.danmaku,.comment,'
                                + '.recommend,.tv-list,.right-wrap,.bottom-wrap,.download-tip,'
                                + '.login-tip,.barrage,.chat-wrap,.live-chat,.top-nav,.nav-bar'
                                + '{display:none!important;}'
                                + 'body,html{background:#000!important;overflow:hidden!important;}';
                            (document.head || document.documentElement).appendChild(st);
                        } catch (e) {}
                    }
                    """;

    public static final String VIDEO_READY_JS =
            """
                    (function () {
                        var signaled = false;
                        var domPruned = false;
                        var activeVideo = null;
                        function pruneNonVideoDom(v) {
                            if (domPruned || !v) return;
                            domPruned = true;
                            try {
                                var keep = new Set();
                                var cur = v;
                                while (cur && cur !== document.body && cur !== document.documentElement) {
                                    keep.add(cur);
                                    cur = cur.parentElement;
                                }
                                var stack = [document.body];
                                while (stack.length > 0) {
                                    var el = stack.pop();
                                    if (!el || !el.children) continue;
                                    for (var i = 0; i < el.children.length; i++) {
                                        var c = el.children[i];
                                        if (c.tagName === 'SCRIPT' || c.tagName === 'STYLE') continue;
                                        if (keep.has(c)) {
                                            if (c !== v) stack.push(c);
                                        } else {
                                            c.style.setProperty('display', 'none', 'important');
                                            c.style.setProperty('visibility', 'hidden', 'important');
                                        }
                                    }
                                }
                                v.style.setProperty('position', 'fixed', 'important');
                                v.style.setProperty('top', '0', 'important');
                                v.style.setProperty('left', '0', 'important');
                                v.style.setProperty('width', '100vw', 'important');
                                v.style.setProperty('height', '100vh', 'important');
                                v.style.setProperty('object-fit', 'contain', 'important');
                                v.style.setProperty('background', '#000', 'important');
                                v.style.setProperty('z-index', '2147483647', 'important');
                            } catch (e) {}
                        }
                        function startHealthMonitor() {
                            if (window.__tvHealthTimer) {
                                clearInterval(window.__tvHealthTimer);
                            }
                            window.__tvHealthTimer = setInterval(function () {
                                try {
                                    if (!activeVideo || !activeVideo.isConnected) {
                                        activeVideo = document.querySelector('video');
                                    }
                                    if (!window.CctvBridge) return;
                                    if (!activeVideo) {
                                        window.CctvBridge.onPlaybackHeartbeat(
                                            String(window.__fin), 0, false, false, false);
                                        return;
                                    }
                                    window.CctvBridge.onPlaybackHeartbeat(
                                        String(window.__fin),
                                        Number(activeVideo.currentTime || 0),
                                        !!activeVideo.paused,
                                        !!activeVideo.ended,
                                        !!activeVideo.error);
                                } catch (e) {}
                            }, 5000);
                        }
                        function signal(v, hasRealVideo) {
                            if (hasRealVideo) {
                                pruneNonVideoDom(v);
                            }
                            if (signaled) return;
                            signaled = true;
                            activeVideo = v || document.querySelector('video');
                            startHealthMonitor();
                            try {
                                if (window.CctvBridge) {
                                    window.CctvBridge.onVideoReady(String(window.__fin));
                                }
                            } catch (e) {}
                        }
                        function enforce(v) {
                            try { v.muted = false; v.volume = 1; } catch (e) {}
                        }
                        function isReady(v) {
                            return v && v.readyState >= 2 && !v.paused && v.currentTime > 0 && v.videoWidth > 0;
                        }
                        function attach(v) {
                            if (!v || v.__cctvHooked) return;
                            v.__cctvHooked = true;
                            activeVideo = v;
                            ['loadeddata', 'play', 'playing', 'timeupdate'].forEach(function (ev) {
                                v.addEventListener(ev, function () {
                                    enforce(v);
                                    if (isReady(v)) signal(v, true);
                                });
                            });
                            ['error', 'ended'].forEach(function (ev) {
                                v.addEventListener(ev, function () {
                                    try {
                                        if (window.CctvBridge) {
                                            window.CctvBridge.onStreamStalled(String(window.__fin), ev);
                                        }
                                    } catch (e) {}
                                });
                            });
                        }
                        function scan() {
                            var vs = document.querySelectorAll('video');
                            for (var i = 0; i < vs.length; i++) {
                                attach(vs[i]);
                                enforce(vs[i]);
                                if (isReady(vs[i])) { signal(vs[i], true); return; }
                            }
                        }
                        scan();
                        var fsStart = Date.now();
                        (function autoFullscreen() {
                            var b = document.querySelector('#player_pagefullscreen_yes_player')
                                || document.querySelector('.videoFull');
                            if (b) {
                                try { b.click(); } catch (e) {}
                                scan();
                                return;
                            }
                            if (Date.now() - fsStart < 10000) setTimeout(autoFullscreen, 100);
                        })();
                        var mo = new MutationObserver(function () { scan(); });
                        try { mo.observe(document.documentElement, { childList: true, subtree: true }); } catch (e) {}
                        var start = Date.now();
                        (function tick() {
                            scan();
                            if (signaled || Date.now() - start > 10000) {
                                try { mo.disconnect(); } catch (e) {}
                                if (!signaled) signal(document.querySelector('video'), false);
                                return;
                            }
                            setTimeout(tick, 500);
                        })();
                    })();
                    """;

    public static final String TRY_PLAY_JS =
            "try{var v=document.querySelector('video');if(v&&v.paused){v.play();}}catch(e){}";

    public static final String CCTV_TOGGLE_PLAY_JS =
            """
                    try {
                        var v = document.querySelector('video');
                        if (v) { if (v.paused) v.play(); else v.pause(); }
                        else {
                            var btn = document.querySelector('#play_or_pause_play_player');
                            if (btn) btn.click();
                        }
                    } catch (e) {}
                    """;

    public static final String YSP_TOGGLE_PLAY_JS =
            """
                    try {
                        var v = document.querySelector('video');
                        if (v) { if (v.paused) v.play(); else v.pause(); }
                        else { document.querySelector('.play.play2').click(); }
                    } catch (e) {
                        try { document.querySelector('.play.play1').click(); } catch (e2) {}
                    }
                    """;

    public static final String CCTV_FULLSCREEN_JS =
            "try{document.querySelector('#player_pagefullscreen_yes_player').click();}catch(e){}";

    public static final String YSP_FULLSCREEN_JS =
            "try{var b=document.querySelector('.videoFull');"
                    + "if(b&&b.id===''){b.click();}else{document.querySelector('.videoFull_ac').click();}}catch(e){}";
}
