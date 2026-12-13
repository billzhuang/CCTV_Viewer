package com.eanyatonic.cctvViewer;

/**
 * JavaScript snippets injected into the system WebView to strip clutter,
 * animations, and non-video DOM nodes on yangshipin.cn and tv.cctv.com,
 * and to report playback readiness, heartbeats, and token-expiry stalls.
 */
public final class PageScripts {

    private PageScripts() {
    }

    public static String genAssignment(int gen) {
        return "window.__gen=" + gen + ";";
    }

    /**
     * Hot-switches channels inside Yangshipin's already-loaded Vue SPA via {@code TVA.changeTV},
     * avoiding full page reloads and WASM recompilation (2x+ faster channel zapping).
     * Returns {@code "ok"} if hot switch was initiated, or {@code "fallback"} to trigger full loadUrl.
     */
    public static String yspHotSwitchJs(String pid, int gen) {
        String safePid = pid == null ? "" : pid.replace("'", "");
        return "(function(){"
                + "try{"
                + "var app=document.querySelector('#app');"
                + "var root=app&&app.__vue__;"
                + "if(!root)return 'fallback';"
                + "var tva=null;"
                + "function walk(vm){if(!vm||tva)return;"
                + "if(vm.$options&&vm.$options.methods&&vm.$options.methods.changeTV){tva=vm;return;}"
                + "var ch=vm.$children||[];for(var i=0;i<ch.length;i++)walk(ch[i]);}"
                + "walk(root);"
                + "if(!tva||!Array.isArray(tva.tvTabs))return 'fallback';"
                + "var target=null;"
                + "for(var i=0;i<tva.tvTabs.length&&!target;i++){"
                + "var arr=tva.tvTabs[i]||[];"
                + "for(var j=0;j<arr.length;j++){"
                + "if(arr[j]&&String(arr[j].pid)==='" + safePid + "'){target=arr[j];break;}"
                + "}}"
                + "if(!target)return 'fallback';"
                + "var oldV=document.querySelector('video');"
                + "var oldSrc=oldV?oldV.src:'';"
                + "if(window.__silentRenewTimer){clearInterval(window.__silentRenewTimer);window.__silentRenewTimer=null;}"
                + "window.__silentRenewing=false;"
                + "window.__hotSwitching=true;"
                + "window.__gen=" + gen + ";"
                + "tva.changeTV(target);"
                + "if(window.__hotSwitchTimer)clearInterval(window.__hotSwitchTimer);"
                + "var t0=Date.now();var done=false;"
                + "function finish(v,hasReal){"
                + "if(done)return;done=true;"
                + "if(v)window.__tvActiveVideo=v;"
                + "window.__hotSwitching=false;"
                + "if(window.__hotSwitchTimer){clearInterval(window.__hotSwitchTimer);window.__hotSwitchTimer=null;}"
                + "if(hasReal&&v){"
                + "try{v.muted=false;v.volume=1;"
                + "v.style.setProperty('position','fixed','important');"
                + "v.style.setProperty('top','0','important');"
                + "v.style.setProperty('left','0','important');"
                + "v.style.setProperty('width','100vw','important');"
                + "v.style.setProperty('height','100vh','important');"
                + "v.style.setProperty('object-fit','contain','important');"
                + "v.style.setProperty('background','#000','important');"
                + "v.style.setProperty('z-index','2147483647','important');"
                + "if(!v.__cctvHooked){v.__cctvHooked=true;"
                + "['error','ended'].forEach(function(ev){v.addEventListener(ev,function(){"
                + "if(window.__hotSwitching||window.__silentRenewing)return;"
                + "try{if(window.CctvBridge)window.CctvBridge.onStreamStalled(String(window.__gen),ev);}catch(e){}"
                + "});});}"
                + "}catch(e){}}"
                + "try{if(window.CctvBridge)window.CctvBridge.onVideoReady(String(window.__gen));}catch(e){}"
                + "}"
                + "window.__hotSwitchTimer=setInterval(function(){"
                + "if(window.__gen!==" + gen + "){"
                + "if(window.__hotSwitchTimer){clearInterval(window.__hotSwitchTimer);window.__hotSwitchTimer=null;}"
                + "window.__hotSwitching=false;done=true;return;}"
                + "var vs=document.querySelectorAll('video');var v=null;"
                + "for(var i=0;i<vs.length;i++){if(vs[i].src&&vs[i].src!==oldSrc){v=vs[i];break;}}"
                + "if(!v)v=vs[0]||null;"
                + "var changed=v&&v.src&&v.src!==oldSrc;"
                + "if(changed&&v.videoWidth>0&&v.currentTime>0&&!v.paused&&v.readyState>=1){finish(v,true);return;}"
                + "var elapsed=Date.now()-t0;"
                + "if(!changed&&elapsed>6000){"
                + "if(done)return;done=true;"
                + "window.__hotSwitching=false;"
                + "if(window.__hotSwitchTimer){clearInterval(window.__hotSwitchTimer);window.__hotSwitchTimer=null;}"
                + "try{if(window.CctvBridge)window.CctvBridge.onHotSwitchFallback(String(window.__gen));}catch(e){}"
                + "return;}"
                + "if(elapsed>12000){finish(v,!!(v&&v.videoWidth>0));}"
                + "},150);"
                + "return 'ok';"
                + "}catch(e){return 'fallback';}"
                + "})();";
    }

    /**
     * Observes Yangshipin {@code player-api.yangshipin.cn/v1/player/get_live_info} responses
     * via both XHR and {@code fetch} to extract the server-supplied {@code vkey_renew_interval}
     * (in seconds) and report it to native via {@code CctvBridge.onStreamRenewInterval}.
     * Idempotent and strictly ES5 for legacy Chromium WebView compatibility.
     */
    public static final String YSP_RENEW_OBSERVER_JS =
            """
                    (function () {
                        if (location.hostname.indexOf('yangshipin.cn') < 0) return;
                        if (window.__yspRenewHooked) return;
                        window.__yspRenewHooked = true;
                        function isLiveInfoUrl(u) {
                            return typeof u === 'string' && u.indexOf('get_live_info') >= 0;
                        }
                        function findInterval(obj, depth) {
                            if (!obj || depth > 4) return 0;
                            if (typeof obj === 'string') {
                                if (obj.indexOf('vkey_renew_interval') >= 0) {
                                    try { return findInterval(JSON.parse(obj), depth + 1); } catch (e) {}
                                }
                                return 0;
                            }
                            if (typeof obj !== 'object') return 0;
                            if (obj.vkey_renew_interval !== undefined && obj.vkey_renew_interval !== null) {
                                var n = Number(obj.vkey_renew_interval);
                                if (isFinite(n) && n > 0) return Math.floor(n);
                            }
                            if (obj.data !== undefined && obj.data !== null) {
                                var d = findInterval(obj.data, depth + 1);
                                if (d > 0) return d;
                            }
                            return 0;
                        }
                        function reportText(text, reqGen) {
                            try {
                                if (!text || text.indexOf('vkey_renew_interval') < 0) return;
                                var sec = 0;
                                try { sec = findInterval(JSON.parse(text), 0); } catch (e) {}
                                if (!(sec > 0)) {
                                    var m = text.match(/\\\\?"vkey_renew_interval\\\\?"\\s*:\\s*\\\\?"?(\\d+)\\\\?"?/);
                                    if (m && m[1]) sec = parseInt(m[1], 10);
                                }
                                var g = (reqGen !== undefined && reqGen !== null) ? reqGen : window.__gen;
                                if (sec > 0 && isFinite(sec) && window.CctvBridge
                                        && window.CctvBridge.onStreamRenewInterval
                                        && g !== undefined) {
                                    window.CctvBridge.onStreamRenewInterval(String(g), sec);
                                }
                            } catch (e) {}
                        }
                        if (window.XMLHttpRequest && XMLHttpRequest.prototype) {
                            var origOpen = XMLHttpRequest.prototype.open;
                            var origSend = XMLHttpRequest.prototype.send;
                            XMLHttpRequest.prototype.open = function (method, url) {
                                try { this.__yspUrl = typeof url === 'string' ? url : String(url || ''); } catch (e) {}
                                return origOpen.apply(this, arguments);
                            };
                            XMLHttpRequest.prototype.send = function () {
                                try {
                                    this.__yspReqGen = window.__gen;
                                    if (isLiveInfoUrl(this.__yspUrl) && !this.__yspRenewListening) {
                                        this.__yspRenewListening = true;
                                        this.addEventListener('load', function () {
                                            try {
                                                if (!this.responseType || this.responseType === 'text') {
                                                    reportText(this.responseText, this.__yspReqGen);
                                                } else if (this.responseType === 'json' && this.response) {
                                                    reportText(JSON.stringify(this.response), this.__yspReqGen);
                                                }
                                            } catch (e) {}
                                        });
                                    }
                                } catch (e) {}
                                return origSend.apply(this, arguments);
                            };
                        }
                        if (typeof window.fetch === 'function') {
                            var origFetch = window.fetch;
                            window.fetch = function (input) {
                                var reqUrl = '';
                                var reqGen = window.__gen;
                                try {
                                    reqUrl = typeof input === 'string'
                                        ? input : (input && input.url ? String(input.url) : '');
                                } catch (e) {}
                                var p = origFetch.apply(this, arguments);
                                try {
                                    if (isLiveInfoUrl(reqUrl) && p && typeof p.then === 'function') {
                                        p.then(function (resp) {
                                            try {
                                                if (resp && typeof resp.clone === 'function') {
                                                    resp.clone().text().then(function (txt) {
                                                        reportText(txt, reqGen);
                                                    }, function () {});
                                                }
                                            } catch (e) {}
                                        }, function () {});
                                    }
                                } catch (e) {}
                                return p;
                            };
                        }
                    })();
                    """;

    /**
     * Renews the active Yangshipin live stream in-place via {@code tva.init()} without full page
     * reload or WASM recompile, suppressing stall alarms until the renewed video resumes.
     * Returns {@code "ok"} when renewal polling starts, or {@code "fallback"} if {@code tva.init}
     * is unavailable or throws synchronously.
     */
    public static String yspSilentRenewJs(int gen) {
        return "(function(){"
                + "try{"
                + "var app=document.querySelector('#app');"
                + "var root=app&&app.__vue__;"
                + "if(!root)return 'fallback';"
                + "var tva=null;"
                + "function walk(vm){if(!vm||tva)return;"
                + "if(vm.$options&&vm.$options.methods&&vm.$options.methods.changeTV){tva=vm;return;}"
                + "var ch=vm.$children||[];for(var i=0;i<ch.length;i++)walk(ch[i]);}"
                + "walk(root);"
                + "if(!tva||typeof tva.init!=='function')return 'fallback';"
                + "var oldV=window.__tvActiveVideo||document.querySelector('video');"
                + "var oldSrc=oldV?(oldV.src||''):'';"
                + "var oldTime=oldV?Number(oldV.currentTime||0):0;"
                + "if(window.__silentRenewTimer){clearInterval(window.__silentRenewTimer);window.__silentRenewTimer=null;}"
                + "window.__silentRenewing=true;"
                + "window.__gen=" + gen + ";"
                + "try{tva.init();}catch(initErr){window.__silentRenewing=false;return 'fallback';}"
                + "var t0=Date.now();var done=false;"
                + "function styleAndHook(v){"
                + "try{v.muted=false;v.volume=1;"
                + "if(v.currentTime<0.05&&v.buffered&&v.buffered.length>0){"
                + "var bs=v.buffered.start(0);if(bs>0&&bs<0.5){v.currentTime=bs+0.02;}}"
                + "v.style.setProperty('position','fixed','important');"
                + "v.style.setProperty('top','0','important');"
                + "v.style.setProperty('left','0','important');"
                + "v.style.setProperty('width','100vw','important');"
                + "v.style.setProperty('height','100vh','important');"
                + "v.style.setProperty('object-fit','contain','important');"
                + "v.style.setProperty('background','#000','important');"
                + "v.style.setProperty('z-index','2147483647','important');"
                + "if(!v.__cctvHooked){v.__cctvHooked=true;"
                + "['error','ended'].forEach(function(ev){v.addEventListener(ev,function(){"
                + "if(window.__hotSwitching||window.__silentRenewing)return;"
                + "try{if(window.CctvBridge)window.CctvBridge.onStreamStalled(String(window.__gen),ev);}catch(e){}"
                + "});});}"
                + "}catch(e){}}"
                + "function finish(ok,v,reason){"
                + "if(done)return;done=true;"
                + "if(window.__silentRenewTimer){clearInterval(window.__silentRenewTimer);window.__silentRenewTimer=null;}"
                + "window.__silentRenewing=false;"
                + "if(ok&&v){window.__tvActiveVideo=v;styleAndHook(v);}"
                + "try{if(window.CctvBridge&&window.CctvBridge.onSilentRenewResult){"
                + "window.CctvBridge.onSilentRenewResult(String(" + gen + "),!!ok,reason||'');"
                + "}}catch(e){}}"
                + "window.__silentRenewTimer=setInterval(function(){"
                + "if(window.__gen!==" + gen + "){"
                + "if(window.__silentRenewTimer){clearInterval(window.__silentRenewTimer);window.__silentRenewTimer=null;}"
                + "window.__silentRenewing=false;done=true;return;}"
                + "var vs=document.querySelectorAll('video');var v=null;"
                + "for(var i=0;i<vs.length;i++){if(vs[i].src&&vs[i].src!==oldSrc){v=vs[i];break;}}"
                + "if(!v)v=vs[0]||null;"
                + "var changed=!!(v&&((v.src&&v.src!==oldSrc)"
                + "||(oldTime>5&&v.currentTime>0&&v.currentTime<oldTime-2)));"
                + "if(v&&changed){styleAndHook(v);if(v.paused&&v.readyState>=2){try{v.play();}catch(e){}}}"
                + "if(changed&&v.videoWidth>0&&v.currentTime>0&&!v.paused&&v.readyState>=2){"
                + "finish(true,v,'ok');return;}"
                + "if(Date.now()-t0>10000){"
                + "finish(false,v,changed?'resume-timeout':'src-unchanged');}"
                + "},150);"
                + "return 'ok';"
                + "}catch(e){window.__silentRenewing=false;return 'fallback';}"
                + "})();";
    }

    /**
     * MSE compatibility shim for Chromium WebView &lt; 75 (e.g. Sony BRAVIA Android 9 Chrome 66):
     * old Chromium FrameProcessor rejects fMP4 B-frame segments whose initial DTS is slightly
     * negative (e.g. -20ms). Shifting SourceBuffer.timestampOffset by +0.1s (100ms) keeps
     * audio and video locked in sync and strictly positive without triggering player re-seeks.
     */
    public static final String LEGACY_MSE_DTS_FIX_JS =
            """
                    (function () {
                        if (window.__legacyMsePatched || !window.MediaSource || !window.SourceBuffer) return;
                        window.__legacyMsePatched = true;
                        var SHIFT = 0.1;
                        try { console.log('[tv-mse] legacy Chromium MSE +0.1s shim active'); } catch (e) {}
                        var desc = Object.getOwnPropertyDescriptor(SourceBuffer.prototype, 'timestampOffset');
                        var origAdd = MediaSource.prototype.addSourceBuffer;
                        MediaSource.prototype.addSourceBuffer = function () {
                            var sb = origAdd.apply(this, arguments);
                            try {
                                if (desc && desc.set) desc.set.call(sb, SHIFT);
                                else sb.timestampOffset = SHIFT;
                                sb.__lastWrittenOffset = SHIFT;
                            } catch (e) {}
                            return sb;
                        };
                        if (desc && desc.set && desc.get) {
                            Object.defineProperty(SourceBuffer.prototype, 'timestampOffset', {
                                configurable: true,
                                get: function () {
                                    return desc.get.call(this);
                                },
                                set: function (val) {
                                    var n = Number(val || 0);
                                    var target = (this.__lastWrittenOffset !== undefined
                                            && Math.abs(n - this.__lastWrittenOffset) < 0.001)
                                            ? n : (n + SHIFT);
                                    this.__lastWrittenOffset = target;
                                    desc.set.call(this, target);
                                }
                            });
                        }
                    })();
                    """;

    public static final String PAGE_CLEANUP_JS =
            """
                    // 仅注入轻量 CSS 禁用动画与页面冗余布局，绝不在解析期清空 DOM 节点（避免误删央视网播放器容器）
                    if (location.hostname.indexOf('cctv.com') >= 0 && !window.__cctvOptimized) {
                        window.__cctvOptimized = true;
                        try {
                            var cctvSt = document.createElement('style');
                            cctvSt.id = '__tv_cctv_opt_style';
                            cctvSt.textContent = '*,*::before,*::after{animation:none!important;'
                                + 'transition:none!important;box-shadow:none!important;}'
                                + '.newmap,.newtopbz,.newtopbzTV{display:none!important;}'
                                + 'body,html{background:#000!important;overflow:hidden!important;}';
                            (document.head || document.documentElement).appendChild(cctvSt);
                        } catch (e) {}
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
                        function findActiveVideo() {
                            var cur = window.__tvActiveVideo || activeVideo;
                            if (cur && cur.isConnected && cur.videoWidth > 0 && !cur.paused) {
                                return cur;
                            }
                            var vs = document.querySelectorAll('video');
                            var fallback = null;
                            for (var i = 0; i < vs.length; i++) {
                                if (vs[i].videoWidth > 0 && !vs[i].paused) return vs[i];
                                if (!fallback) fallback = vs[i];
                            }
                            return fallback;
                        }
                        function startHealthMonitor() {
                            if (window.__tvHealthTimer) {
                                clearInterval(window.__tvHealthTimer);
                            }
                            window.__tvHealthTimer = setInterval(function () {
                                try {
                                    if (window.__hotSwitching || window.__silentRenewing) return;
                                    activeVideo = findActiveVideo();
                                    window.__tvActiveVideo = activeVideo;
                                    if (!window.CctvBridge) return;
                                    if (!activeVideo) {
                                        window.CctvBridge.onPlaybackHeartbeat(
                                            String(window.__gen), 0, false, false, false);
                                        return;
                                    }
                                    if (!domPruned && isReady(activeVideo)) {
                                        pruneNonVideoDom(activeVideo);
                                    }
                                    window.CctvBridge.onPlaybackHeartbeat(
                                        String(window.__gen),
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
                                    window.CctvBridge.onVideoReady(String(window.__gen));
                                }
                            } catch (e) {}
                        }
                        function enforce(v) {
                            try {
                                v.muted = false;
                                v.volume = 1;
                                if (!signaled && v.currentTime < 0.05 && v.buffered && v.buffered.length > 0) {
                                    var bStart = v.buffered.start(0);
                                    if (bStart > 0 && bStart < 0.5) {
                                        v.currentTime = bStart + 0.02;
                                    }
                                }
                            } catch (e) {}
                        }
                        function isReady(v) {
                            return v && v.readyState >= 2 && !v.paused && v.currentTime > 0 && v.videoWidth > 0;
                        }
                        function attach(v) {
                            if (!v || v.__cctvHooked) return;
                            v.__cctvHooked = true;
                            activeVideo = v;
                            ['loadedmetadata', 'loadeddata', 'canplay', 'progress', 'play', 'playing', 'timeupdate']
                                .forEach(function (ev) {
                                    v.addEventListener(ev, function () {
                                        enforce(v);
                                        if (isReady(v)) signal(v, true);
                                    });
                                });
                            ['error', 'ended'].forEach(function (ev) {
                                v.addEventListener(ev, function () {
                                    if (window.__hotSwitching || window.__silentRenewing) return;
                                    try {
                                        if (window.CctvBridge) {
                                            window.CctvBridge.onStreamStalled(String(window.__gen), ev);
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
                            if (Date.now() - fsStart < 25000) setTimeout(autoFullscreen, 100);
                        })();
                        var mo = new MutationObserver(function () { scan(); });
                        try { mo.observe(document.documentElement, { childList: true, subtree: true }); } catch (e) {}
                        var start = Date.now();
                        (function tick() {
                            scan();
                            if (signaled || Date.now() - start > 25000) {
                                try { mo.disconnect(); } catch (e) {}
                                if (!signaled) signal(document.querySelector('video'), false);
                                return;
                            }
                            setTimeout(tick, 150);
                        })();
                    })();
                    """;

    public static final String TRY_PLAY_JS =
            "try{var v=document.querySelector('video');if(v&&v.paused){v.play();}}catch(e){}";

    /**
     * Tears down injected page timers and detaches active HTML5 {@code <video>} elements
     * immediately before navigating to {@code about:blank} on backgrounding or native handoff.
     */
    public static final String TEARDOWN_JS =
            "(function(){try{"
                    + "if(window.__tvHealthTimer){clearInterval(window.__tvHealthTimer);window.__tvHealthTimer=null;}"
                    + "if(window.__hotSwitchTimer){clearInterval(window.__hotSwitchTimer);"
                    + "window.__hotSwitchTimer=null;}"
                    + "if(window.__silentRenewTimer){clearInterval(window.__silentRenewTimer);"
                    + "window.__silentRenewTimer=null;}"
                    + "window.__hotSwitching=false;window.__silentRenewing=false;window.__tvActiveVideo=null;"
                    + "var vs=document.querySelectorAll('video');"
                    + "for(var i=0;i<vs.length;i++){try{vs[i].pause();vs[i].removeAttribute('src');vs[i].load();}"
                    + "catch(e){}}"
                    + "}catch(e){}})();";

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
