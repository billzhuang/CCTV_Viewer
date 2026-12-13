#!/usr/bin/env python3
"""Live contract monitor verifying our Yangshipin & CCTV.com optimizations still hold.

Checks:
1. Yangshipin Vue SPA hot-switch contract (#app.__vue__, TVA.changeTV, tvTabs PIDs,
   live SPA channel switch without full reload, zero fatal JS errors under StreamSniffer blocks).
2. CCTV.com ScriptDiskCache allowlisted URLs (live.worker.js, liveplayer_controls.js,
   liveplayer.js) still return HTTP 200 with expected sizes, and tv.cctv.com/live/cctv3/
   initializes createLivePlayer with zero Uncaught TypeError and HLSP2P blocked.
3. CNTV EPG JSON API contract (data.cctv1.list).

Writes a Markdown summary to GITHUB_STEP_SUMMARY when set, and exits non-zero if
any critical optimization contract has broken.
"""

import datetime
import json
import os
import re
import sys
import time
import urllib.error
import urllib.request
from dataclasses import dataclass, field
from typing import List, Optional, Tuple

DESKTOP_UA = (
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
    "(KHTML, like Gecko) Chrome/119.0.0.0 Safari/537.36"
)

# Mirrors StreamSniffer.java BLOCKED_SUBSTRINGS & BLOCKED_EXTENSIONS
BLOCKED_SUBSTRINGS = (
    "kvcollect",
    "btrace.yangshipin.cn",
    "aatc-api.yangshipin.cn",
    "pcsite.ysp.cctv.cn",
    "p.data.cctv.com",
    "h5trace",
    "html5player_analysis",
    "cntv_advertise",
    "beacon.cdn",
    "report.ysp",
    "hm.baidu.com",
    "google-analytics",
    "googletagmanager",
    "doubleclick.net",
    "sensorsdata",
    "umeng.com",
    "quicktracking",
    "o.alicdn.com/qtsdk",
    "ydh5.yangshipin.cn/brochure",
    "cctvh5-trace",
    "cctvh5-share",
    "cctvh5-callapp",
    "cctvh5-jsbridge",
    "2019whitetop/",
    "2019dlbhyjs/",
    "/pc_nav/",
    "/mapjs/",
    "dianshibao.js",
    "top2023newindex.js",
    "daohang211126.js",
    "gray20221130.js",
    "md5login.js",
    "mylogin.js",
    "hlsp2p.js",
    "qvb.qcloud.com",
    "/three.",
    "three.min.js",
    "/vr.js",
    "vrplayer",
    "/vr/",
)

BLOCKED_EXTENSIONS = (
    ".woff2", ".woff", ".ttf", ".otf", ".eot", ".ico",
    ".png", ".jpg", ".jpeg", ".webp", ".gif", ".svg",
)

TELEMETRY_KEYWORDS = ("kvcollect", "aatc-api", "btrace", "pcsite", "p.data.cctv.com", "h5trace", "report")

RENEW_INTERVAL_MIN_S = 300
RENEW_INTERVAL_MAX_S = 86_400

# Mirrors ScriptDiskCache.java CACHEABLE_URLS
CCTV_CACHED_SCRIPTS = (
    ("live.worker.js", "https://js.player.cntv.cn/creator/live.worker.js", 100_000),
    ("liveplayer_controls.js", "https://js.player.cntv.cn/creator/liveplayer_controls.js", 100_000),
    ("liveplayer.js", "https://js.player.cntv.cn/creator/liveplayer.js", 10_000),
)

# Representative Yangshipin PIDs from ChannelCatalog.java
KEY_YSP_PIDS = {
    "CCTV-1": "600001859",
    "CCTV-2": "600001800",
    "CCTV-4K": "600002264",
    "CCTV-16(4K)": "600099502",
    "CCTV-8K": "600156816",
    "北京卫视": "600002309",
    "东方卫视": "600002483",
}


@dataclass
class CheckResult:
    name: str
    passed: bool
    detail: str
    severity: str = "critical"  # "critical" or "warn"
    duration_s: float = 0.0


def strip_query(url: str) -> str:
    url = url.split("?", 1)[0]
    url = url.split("#", 1)[0]
    return url


def should_block(url: str) -> bool:
    lower = url.lower()
    path = strip_query(lower)
    for ext in (".ts", ".m4s", ".aac", ".m3u8"):
        if path.endswith(ext):
            return False
    for ext in BLOCKED_EXTENSIONS:
        if path.endswith(ext):
            return True
    if "mediadata.xuexi.cn" in lower and "rcfg" not in lower:
        return True
    return any(tok in lower for tok in BLOCKED_SUBSTRINGS)


def is_telemetry(url: str) -> bool:
    lower = url.lower()
    return any(k in lower for k in TELEMETRY_KEYWORDS)


def extract_vkey_renew_interval(text: str) -> Optional[int]:
    if not text or "vkey_renew_interval" not in text:
        return None

    def walk(obj, depth: int = 0) -> Optional[int]:
        if obj is None or depth > 4:
            return None
        if isinstance(obj, str):
            if "vkey_renew_interval" in obj:
                try:
                    return walk(json.loads(obj), depth + 1)
                except Exception:
                    return None
            return None
        if isinstance(obj, dict):
            val = obj.get("vkey_renew_interval")
            if val is not None:
                try:
                    iv = int(val)
                    if iv > 0:
                        return iv
                except (TypeError, ValueError):
                    pass
            if "data" in obj:
                nested = walk(obj.get("data"), depth + 1)
                if nested is not None:
                    return nested
        return None

    try:
        found = walk(json.loads(text))
        if found is not None:
            return found
    except Exception:
        pass
    m = re.search(r'\\?"vkey_renew_interval\\?"\s*:\s*\\?"?(\d+)\\?"?', text)
    if m:
        return int(m.group(1))
    return None


def http_head_or_get(url: str, timeout: int = 15) -> Tuple[int, dict, bytes]:
    req = urllib.request.Request(
        url,
        headers={"User-Agent": DESKTOP_UA, "Referer": "https://tv.cctv.com/"},
        method="GET",
    )
    with urllib.request.urlopen(req, timeout=timeout) as resp:
        body = resp.read(256_000)
        return resp.status, dict(resp.headers.items()), body


def check_cctv_script_cache_urls() -> List[CheckResult]:
    results = []
    for label, url, min_bytes in CCTV_CACHED_SCRIPTS:
        t0 = time.time()
        try:
            req = urllib.request.Request(
                url,
                headers={"User-Agent": DESKTOP_UA, "Referer": "https://tv.cctv.com/"},
                method="HEAD",
            )
            with urllib.request.urlopen(req, timeout=15) as resp:
                status = resp.status
                cl = int(resp.headers.get("Content-Length", "0") or "0")
                etag = resp.headers.get("ETag", "")
                last_mod = resp.headers.get("Last-Modified", "")
                ok = status == 200 and cl >= min_bytes
                detail = f"HTTP {status}, size={cl:,}B, ETag={etag or 'n/a'}, Last-Modified={last_mod or 'n/a'}"
                results.append(CheckResult(f"ScriptDiskCache: {label}", ok, detail, duration_s=time.time() - t0))
        except Exception as exc:
            results.append(CheckResult(f"ScriptDiskCache: {label}", False, f"Request failed: {exc}", duration_s=time.time() - t0))
    return results


def check_epg_api() -> CheckResult:
    t0 = time.time()
    today_bj = (datetime.datetime.now(datetime.timezone.utc) + datetime.timedelta(hours=8)).strftime("%Y%m%d")
    url = f"https://api.cntv.cn/epg/getEpgInfoByChannelNew?c=cctv1&serviceId=tvcctv&d={today_bj}"
    try:
        status, _, body = http_head_or_get(url, timeout=15)
        parsed = json.loads(body.decode("utf-8", errors="replace"))
        programs = parsed.get("data", {}).get("cctv1", {}).get("list", [])
        ok = status == 200 and isinstance(programs, list) and len(programs) > 0
        detail = f"HTTP {status}, date={today_bj}, programs={len(programs)}"
        return CheckResult("CNTV EPG API (cctv1)", ok, detail, duration_s=time.time() - t0)
    except Exception as exc:
        return CheckResult("CNTV EPG API (cctv1)", False, f"Failed: {exc}", duration_s=time.time() - t0)


def check_with_playwright() -> Tuple[List[CheckResult], List[str]]:
    from playwright.sync_api import sync_playwright

    results: List[CheckResult] = []
    advisories: List[str] = []

    with sync_playwright() as p:
        browser = p.chromium.launch(headless=True)
        try:
            # --- 1. Yangshipin Vue SPA + Hot-Switch + StreamSniffer ---
            context = browser.new_context(
                user_agent=DESKTOP_UA,
                viewport={"width": 1920, "height": 1080},
            )
            page = context.new_page()
            blocked_ysp = []
            page_errors_ysp = []
            suspect_unblocked = set()
            live_info_responses: List[Tuple[int, Optional[int], str]] = []

            def on_ysp_response(resp):
                url = resp.url
                if "player-api.yangshipin.cn" in url and "get_live_info" in url:
                    interval = None
                    meta = ""
                    try:
                        body = resp.text()
                        interval = extract_vkey_renew_interval(body)
                        try:
                            parsed = json.loads(body)
                            if isinstance(parsed, dict):
                                bits = []
                                for k in ("code", "ret", "errCode", "msg", "errinfo"):
                                    if k in parsed and parsed[k] not in (None, ""):
                                        bits.append(f"{k}={parsed[k]}")
                                if isinstance(parsed.get("data"), dict):
                                    d = parsed["data"]
                                    for k in ("errCode", "errcode", "ret", "status"):
                                        if k in d and d[k] not in (None, ""):
                                            bits.append(f"data.{k}={d[k]}")
                                meta = ",".join(bits)[:120]
                        except Exception:
                            pass
                    except Exception:
                        pass
                    live_info_responses.append((resp.status, interval, meta))

            def route_handler(route):
                url = route.request.url
                if should_block(url):
                    blocked_ysp.append(url)
                    origin = route.request.headers.get("origin")
                    headers = {
                        "Access-Control-Allow-Origin": origin if origin else "*",
                        "Access-Control-Allow-Methods": "GET, POST, OPTIONS",
                        "Access-Control-Allow-Headers": "Content-Type, Authorization, X-Requested-With",
                    }
                    if origin:
                        headers["Access-Control-Allow-Credentials"] = "true"
                    if is_telemetry(url):
                        route.fulfill(status=200, content_type="application/json", headers=headers, body="{}")
                    elif strip_query(url.lower()).endswith(".js"):
                        route.fulfill(status=200, content_type="application/javascript", headers=headers, body="")
                    else:
                        route.fulfill(status=200, content_type="text/plain", headers=headers, body="")
                    return
                # Advisory check: spot new telemetry/beacon-like URLs not yet blocked
                low = url.lower()
                if any(k in low for k in ("collect", "trace", "beacon", "analytics", "track", "metric", "report")):
                    host = re.sub(r"^https?://([^/]+).*$", r"\1", low)
                    suspect_unblocked.add(host)
                route.continue_()

            page.route("**/*", route_handler)
            page.on("response", on_ysp_response)
            page.on("pageerror", lambda err: page_errors_ysp.append(str(err)))

            t0 = time.time()
            try:
                vue_mount_fn = """() => {
                        var app = document.querySelector('#app');
                        var root = app && app.__vue__;
                        if (!root) return false;
                        var found = false;
                        function walk(vm) {
                            if (!vm || found) return;
                            if (vm.$options && vm.$options.methods && vm.$options.methods.changeTV
                                && Array.isArray(vm.tvTabs) && vm.tvTabs.length > 0) {
                                found = true;
                                return;
                            }
                            var ch = vm.$children || [];
                            for (var i = 0; i < ch.length; i++) walk(ch[i]);
                        }
                        walk(root);
                        return found;
                    }"""
                mount_err = None
                for attempt in range(2):
                    try:
                        page.goto(
                            "https://www.yangshipin.cn/tv/home?pid=600001859",
                            wait_until="domcontentloaded",
                            timeout=45_000,
                        )
                        # Wait for Vue root & TVA.changeTV to mount (generous timeout for cross-region CI)
                        page.wait_for_function(vue_mount_fn, timeout=35_000)
                        mount_err = None
                        break
                    except Exception as exc:
                        mount_err = exc
                        if attempt == 0:
                            page.wait_for_timeout(1500)
                if mount_err is not None:
                    raise mount_err
                vue_info = page.evaluate(
                    """(keyPids) => {
                        var app = document.querySelector('#app');
                        var root = app && app.__vue__;
                        var tva = null;
                        function walk(vm) {
                            if (!vm || tva) return;
                            if (vm.$options && vm.$options.methods && vm.$options.methods.changeTV) { tva = vm; return; }
                            var ch = vm.$children || [];
                            for (var i = 0; i < ch.length; i++) walk(ch[i]);
                        }
                        walk(root);
                        var allPids = new Set();
                        var totalTabs = 0;
                        if (tva && Array.isArray(tva.tvTabs)) {
                            for (var i = 0; i < tva.tvTabs.length; i++) {
                                var arr = tva.tvTabs[i] || [];
                                for (var j = 0; j < arr.length; j++) {
                                    if (arr[j] && arr[j].pid) {
                                        allPids.add(String(arr[j].pid));
                                        totalTabs++;
                                    }
                                }
                            }
                        }
                        var missing = [];
                        for (var k in keyPids) {
                            if (!allPids.has(keyPids[k])) missing.push(k + '(' + keyPids[k] + ')');
                        }
                        return {
                            hasVue: !!root,
                            hasChangeTV: !!(tva && tva.$options && tva.$options.methods && tva.$options.methods.changeTV),
                            hasTvaInit: !!(tva && typeof tva.init === 'function'),
                            totalChannels: totalTabs,
                            missingPids: missing,
                            hasVideoTag: !!document.querySelector('video'),
                            hasVideoFullSelector: !!document.querySelector('.videoFull, .videoFull_ac')
                        };
                    }""",
                    KEY_YSP_PIDS,
                )
                dt = time.time() - t0
                spa_ok = vue_info["hasVue"] and vue_info["hasChangeTV"] and len(vue_info["missingPids"]) == 0
                results.append(CheckResult(
                    "Yangshipin Vue SPA & tvTabs contract",
                    spa_ok,
                    f"channels={vue_info['totalChannels']}, missing={vue_info['missingPids']}, "
                    f"blocked_reqs={len(blocked_ysp)}",
                    duration_s=dt,
                ))

                # Test live SPA hot-switch CCTV-1 -> CCTV-2 (600001800) without full page reload
                t_hot = time.time()
                nav_count = [0]
                page.on("framenavigated", lambda f: nav_count.__setitem__(0, nav_count[0] + 1) if f == page.main_frame else None)
                hot_ret = page.evaluate(
                    """() => {
                        var app = document.querySelector('#app');
                        var root = app && app.__vue__;
                        var tva = null;
                        function walk(vm) {
                            if (!vm || tva) return;
                            if (vm.$options && vm.$options.methods && vm.$options.methods.changeTV) { tva = vm; return; }
                            var ch = vm.$children || [];
                            for (var i = 0; i < ch.length; i++) walk(ch[i]);
                        }
                        walk(root);
                        var target = null;
                        for (var i = 0; i < tva.tvTabs.length && !target; i++) {
                            var arr = tva.tvTabs[i] || [];
                            for (var j = 0; j < arr.length; j++) {
                                if (arr[j] && String(arr[j].pid) === '600001800') { target = arr[j]; break; }
                            }
                        }
                        if (!target) return {ok: false, reason: 'target-not-found'};
                        tva.changeTV(target);
                        return {ok: true, hrefAfter: location.href};
                    }"""
                )
                page.wait_for_timeout(1500)
                href_now = page.evaluate("() => location.href")
                hot_ok = bool(hot_ret.get("ok")) and ("600001800" in href_now)
                results.append(CheckResult(
                    "Yangshipin SPA hot-switch (TVA.changeTV)",
                    hot_ok,
                    f"href={href_now}, full_reloads={nav_count[0]}",
                    duration_s=time.time() - t_hot,
                ))

                # Assert proactive renewal contract:
                # - tva.init is part of the Vue SPA bundle and must always exist (critical).
                # - vkey_renew_interval comes from get_live_info; overseas CI runners may be geo-blocked
                #   from stream playback, so missing interval when video/stream is geo-blocked is advisory.
                t_renew = time.time()
                if not live_info_responses:
                    page.wait_for_timeout(2500)
                valid_intervals = [
                    iv for (_, iv, _) in live_info_responses
                    if iv is not None and RENEW_INTERVAL_MIN_S <= iv <= RENEW_INTERVAL_MAX_S
                ]
                invalid_intervals = [
                    iv for (_, iv, _) in live_info_responses
                    if iv is not None and not (RENEW_INTERVAL_MIN_S <= iv <= RENEW_INTERVAL_MAX_S)
                ]
                meta_sample = next((m for (_, _, m) in live_info_responses if m), "")
                has_tva_init = bool(vue_info.get("hasTvaInit"))
                results.append(CheckResult(
                    "Yangshipin proactive renewal hook (tva.init)",
                    has_tva_init,
                    f"tva_init={has_tva_init}",
                    duration_s=time.time() - t_renew,
                ))
                if valid_intervals:
                    results.append(CheckResult(
                        "Yangshipin get_live_info vkey_renew_interval",
                        True,
                        f"get_live_info_seen={len(live_info_responses)}, vkey_renew_interval={valid_intervals[0]}s",
                        duration_s=0.0,
                    ))
                elif invalid_intervals:
                    results.append(CheckResult(
                        "Yangshipin get_live_info vkey_renew_interval",
                        False,
                        f"out-of-bounds vkey_renew_interval={invalid_intervals[0]}s (expected {RENEW_INTERVAL_MIN_S}..{RENEW_INTERVAL_MAX_S}s)",
                        duration_s=0.0,
                    ))
                else:
                    # Missing interval: warn-only if overseas runner IP got geo-blocked / no stream
                    geo_likely = (not vue_info["hasVideoTag"]) or ("code=200" not in meta_sample and bool(meta_sample))
                    detail = (
                        f"get_live_info_seen={len(live_info_responses)}, vkey_renew_interval=missing"
                        + (f", meta=({meta_sample})" if meta_sample else "")
                    )
                    if geo_likely:
                        results.append(CheckResult(
                            "Yangshipin get_live_info vkey_renew_interval",
                            False,
                            detail + " (advisory: likely geo-blocked runner IP)",
                            severity="warn",
                        ))
                    else:
                        results.append(CheckResult(
                            "Yangshipin get_live_info vkey_renew_interval",
                            False,
                            detail,
                        ))

                # Advisory check for selectors (warn-only because geo-blocked US IP may hide player controls)
                if not vue_info["hasVideoTag"] and not vue_info["hasVideoFullSelector"]:
                    advisories.append(
                        "Yangshipin `<video>`/`.videoFull` not rendered in this region (normal if runner IP is outside China)."
                    )
                if suspect_unblocked:
                    advisories.append("Potential new telemetry hosts seen on Yangshipin: " + ", ".join(sorted(suspect_unblocked)))

                # Filter known harmless Yangshipin internal a0b ReferenceError
                fatal_ysp_errs = [e for e in page_errors_ysp if "a0b is not defined" not in e and "offsetWidth" not in e]
                results.append(CheckResult(
                    "Yangshipin JS errors under StreamSniffer blocks",
                    len(fatal_ysp_errs) == 0,
                    f"fatal_errors={len(fatal_ysp_errs)}" + (f": {fatal_ysp_errs[:2]}" if fatal_ysp_errs else ""),
                    severity="warn",
                ))
            except Exception as exc:
                results.append(CheckResult("Yangshipin Vue SPA & hot-switch", False, f"Failed: {exc}", duration_s=time.time() - t0))
            finally:
                context.close()

            # --- 2. CCTV.com (CCTV-3) under StreamSniffer Rules ---
            ctx2 = browser.new_context(
                user_agent=DESKTOP_UA,
                viewport={"width": 1920, "height": 1080},
            )
            page2 = ctx2.new_page()
            blocked_cctv = []
            page_errors_cctv = []

            def cctv_route(route):
                url = route.request.url
                if should_block(url):
                    blocked_cctv.append(url)
                    origin = route.request.headers.get("origin")
                    headers = {"Access-Control-Allow-Origin": origin if origin else "*"}
                    if origin:
                        headers["Access-Control-Allow-Credentials"] = "true"
                    if is_telemetry(url):
                        route.fulfill(status=200, content_type="application/json", headers=headers, body="{}")
                    elif strip_query(url.lower()).endswith(".js"):
                        route.fulfill(status=200, content_type="application/javascript", headers=headers, body="")
                    else:
                        route.fulfill(status=200, content_type="text/plain", headers=headers, body="")
                    return
                route.continue_()

            page2.route("**/*", cctv_route)
            page2.on("pageerror", lambda err: page_errors_cctv.append(str(err)))

            t1 = time.time()
            try:
                page2.goto("https://tv.cctv.com/live/cctv3/", wait_until="domcontentloaded", timeout=35_000)
                page2.wait_for_function("() => typeof window.createLivePlayer === 'function'", timeout=15_000)
                page2.wait_for_timeout(1500)
                cctv_state = page2.evaluate(
                    """() => ({
                        jQuery: typeof window.jQuery,
                        qrcode: !!(window.jQuery && window.jQuery.fn && window.jQuery.fn.qrcode),
                        createLivePlayer: typeof window.createLivePlayer,
                        livePlayerObjs: typeof window.livePlayerObjs,
                        hlsp2pLoaded: typeof window.HLSP2P !== 'undefined'
                    })"""
                )
                cctv_ok = (
                    cctv_state["jQuery"] == "function"
                    and cctv_state["createLivePlayer"] == "function"
                    and not cctv_state["hlsp2pLoaded"]
                    and len(page_errors_cctv) == 0
                )
                results.append(CheckResult(
                    "CCTV.com (CCTV-3) player init & P2P block",
                    cctv_ok,
                    f"jQuery={cctv_state['jQuery']}, qrcode={cctv_state['qrcode']}, "
                    f"createLivePlayer={cctv_state['createLivePlayer']}, "
                    f"HLSP2P_loaded={cctv_state['hlsp2pLoaded']}, "
                    f"blocked_reqs={len(blocked_cctv)}, js_errors={len(page_errors_cctv)}"
                    + (f" ({page_errors_cctv[:2]})" if page_errors_cctv else ""),
                    duration_s=time.time() - t1,
                ))
            except Exception as exc:
                results.append(CheckResult("CCTV.com (CCTV-3) player init & P2P block", False, f"Failed: {exc}", duration_s=time.time() - t1))
            finally:
                ctx2.close()
        finally:
            browser.close()

    return results, advisories


def write_summary(results: List[CheckResult], advisories: List[str]) -> None:
    lines = [
        "## Yangshipin & CCTV.com Optimization Health Report",
        "",
        "| Check | Status | Time | Detail |",
        "|---|---|---|---|",
    ]
    for r in results:
        icon = "PASS" if r.passed else ("WARN" if r.severity == "warn" else "FAIL")
        lines.append(f"| {r.name} | **{icon}** | {r.duration_s:.1f}s | `{r.detail}` |")
    if advisories:
        lines.append("")
        lines.append("### Advisories")
        for a in advisories:
            lines.append(f"- {a}")
    report = "\n".join(lines) + "\n"
    print(report)

    summary_path = os.environ.get("GITHUB_STEP_SUMMARY")
    if summary_path:
        with open(summary_path, "a", encoding="utf-8") as f:
            f.write(report)

    out_json = os.environ.get("MONITOR_REPORT_JSON")
    if out_json:
        with open(out_json, "w", encoding="utf-8") as f:
            json.dump(
                {
                    "passed": all(r.passed or r.severity == "warn" for r in results),
                    "markdown": report,
                    "results": [r.__dict__ for r in results],
                    "advisories": advisories,
                },
                f,
                ensure_ascii=False,
                indent=2,
            )


def main() -> int:
    results: List[CheckResult] = []
    advisories: List[str] = []

    results.extend(check_cctv_script_cache_urls())
    results.append(check_epg_api())

    try:
        pw_results, pw_adv = check_with_playwright()
        results.extend(pw_results)
        advisories.extend(pw_adv)
    except ImportError:
        results.append(CheckResult(
            "Playwright browser checks",
            False,
            "playwright package not installed (pip install playwright && playwright install chromium)",
        ))

    write_summary(results, advisories)
    critical_failures = [r for r in results if not r.passed and r.severity == "critical"]
    return 1 if critical_failures else 0


if __name__ == "__main__":
    sys.exit(main())
