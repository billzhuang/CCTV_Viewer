package com.eanyatonic.cctvViewer;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class PageScriptsTest {

    @Test
    public void scriptsContainExpectedHooksAndOptimizations() {
        assertEquals("window.__gen=5;", PageScripts.genAssignment(5));
        assertTrue(PageScripts.LEGACY_MSE_DTS_FIX_JS.contains("timestampOffset"));
        assertTrue(PageScripts.PAGE_CLEANUP_JS.contains("cctv.com"));
        assertTrue(PageScripts.PAGE_CLEANUP_JS.contains("yangshipin.cn"));
        assertTrue(PageScripts.PAGE_CLEANUP_JS.contains("animation:none!important"));
        assertFalse(PageScripts.PAGE_CLEANUP_JS.contains("innerHTML = ''"));
        assertTrue(PageScripts.VIDEO_READY_JS.contains("pruneNonVideoDom"));
        assertTrue(PageScripts.VIDEO_READY_JS.contains("CctvBridge.onVideoReady"));
        assertTrue(PageScripts.VIDEO_READY_JS.contains("if (window.__hotSwitching || window.__silentRenewing) return;"));
        assertTrue(PageScripts.VIDEO_READY_JS.contains("window.__tvActiveVideo"));
        assertTrue(PageScripts.YSP_RENEW_OBSERVER_JS.contains("get_live_info"));
        assertTrue(PageScripts.YSP_RENEW_OBSERVER_JS.contains("vkey_renew_interval"));
        assertTrue(PageScripts.YSP_RENEW_OBSERVER_JS.contains("XMLHttpRequest"));
        assertTrue(PageScripts.YSP_RENEW_OBSERVER_JS.contains("window.fetch"));
        assertTrue(PageScripts.YSP_RENEW_OBSERVER_JS.contains("CctvBridge.onStreamRenewInterval"));
        assertTrue(PageScripts.YSP_RENEW_OBSERVER_JS.contains("this.__yspReqGen = window.__gen"));
        assertTrue(PageScripts.YSP_RENEW_OBSERVER_JS.contains("var reqGen = window.__gen"));
        assertFalse(PageScripts.YSP_RENEW_OBSERVER_JS.contains("14400"));
        assertTrue(PageScripts.YSP_TOGGLE_PLAY_JS.contains("querySelector('video')"));
        assertTrue(PageScripts.CCTV_FULLSCREEN_JS.contains("player_pagefullscreen_yes_player"));
        assertTrue(PageScripts.YSP_FULLSCREEN_JS.contains("videoFull"));
        String hot = PageScripts.yspHotSwitchJs("600001800", 1);
        assertTrue(hot.contains("changeTV"));
        assertTrue(hot.contains("600001800"));
        assertTrue(hot.contains("window.__gen=1;"));
        assertTrue(hot.contains("if(window.__gen!==1){"));
        assertTrue(hot.indexOf("window.__hotSwitching=true;") < hot.indexOf("window.__gen=1;"));
        assertTrue(hot.contains("window.__tvActiveVideo=v;"));
        assertTrue(PageScripts.yspHotSwitchJs(null, 0).contains("''"));
        String renew = PageScripts.yspSilentRenewJs(7);
        assertTrue(renew.contains("tva.init"));
        assertTrue(renew.contains("window.__silentRenewing=true;"));
        assertTrue(renew.contains("window.__gen=7;"));
        assertTrue(renew.contains("CctvBridge.onSilentRenewResult"));
        assertFalse(renew.contains("14400"));
        assertTrue(PageScripts.TEARDOWN_JS.contains("__tvHealthTimer"));
        assertTrue(PageScripts.TEARDOWN_JS.contains("__hotSwitchTimer"));
        assertTrue(PageScripts.TEARDOWN_JS.contains("__silentRenewTimer"));
        assertTrue(PageScripts.TEARDOWN_JS.contains("removeAttribute('src')"));
    }
}
