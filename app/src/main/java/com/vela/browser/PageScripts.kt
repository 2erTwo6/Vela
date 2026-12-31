package com.vela.browser

import org.json.JSONObject

/** JavaScript snippets injected into pages for reader mode, night mode, page info, TTS and blob saving. */
object PageScripts {
    // Supplement request hints with loaded media, including cached and extensionless URLs.
    const val MEDIA_JS = """
        (function(){
          const rows = [], seen = new Set();
          let remaining = 240000;
          const sizes = new Map();
          for (const r of performance.getEntriesByType('resource')) {
            if (r.encodedBodySize && r.initiatorType === 'img') sizes.set(r.name, r.encodedBodySize);
          }
          function add(video, url, el, index) {
            if (rows.length >= 400 || !url || !/^https?:\/\//i.test(url) || url.length > 8192 ||
                url.length > remaining || seen.has(url)) return;
            remaining -= url.length;
            seen.add(url);
            rows.push([video, url, el && (el.videoWidth || el.naturalWidth),
              el && (el.videoHeight || el.naturalHeight), video && el && isFinite(el.duration) ? el.duration : 0,
              !!(video && el && !el.paused && !el.ended), sizes.get(url), index]);
          }
          const videos = Array.from(document.querySelectorAll('video')).sort((a,b) => a.paused - b.paused);
          for (const v of videos) {
            if (!v.error) add(true, v.currentSrc || v.src, v);
          }
          for (const v of videos) {
            if (rows.length >= 200) break;
            if (!v.error) {
              for (const source of v.querySelectorAll('source[src]')) {
                if (rows.length >= 200) break;
                add(true, source.src);
              }
            }

          }
          for (let i = 0; i < document.images.length; i++) {
            const img = document.images[i];
            if (rows.length >= 400) break;
            if (img.naturalWidth) add(false, img.currentSrc || img.src, img, i);
          }
          for (const v of videos) {
            if (rows.length >= 400) break;
            add(false, v.poster);
          }
          return rows;
        })()
    """

    const val NIGHT_CSS = "html{filter:invert(1) hue-rotate(180deg) brightness(.95) !important}img,video,canvas,iframe,picture,[style*=\"background-image\"]{filter:invert(1) hue-rotate(180deg) brightness(1.05) !important}"

    fun nightOnJs(): String = "(function(){try{var id='vela-night';var e=document.getElementById(id);if(!e){e=document.createElement('style');e.id=id;e.textContent=" +
        JSONObject.quote(NIGHT_CSS) + ";(document.head||document.documentElement).appendChild(e);}}catch(e){}})()"

    fun nightOffJs(): String = "(function(){try{var e=document.getElementById('vela-night');if(e)e.remove();}catch(e){}})()"

    fun cosmeticCssJs(css: String): String = "(function(){try{var id='vela-adblock';var e=document.getElementById(id);if(!e){e=document.createElement('style');e.id=id;(document.head||document.documentElement).appendChild(e);}e.textContent=" +
        JSONObject.quote(css) + ";}catch(e){}})()"

    fun customCssJs(css: String): String = "(function(){try{var id='vela-usercss';var e=document.getElementById(id);if(!e){e=document.createElement('style');e.id=id;(document.head||document.documentElement).appendChild(e);}e.textContent=" +
        JSONObject.quote(css) + ";}catch(e){}})()"

    const val WEBRTC_DISABLE_JS = "(function(){var e=[\"RTCPeerConnection\",\"webkitRTCPeerConnection\",\"mozRTCPeerConnection\",\"msRTCPeerConnection\",\"RTCSessionDescription\",\"webkitRTCSessionDescription\",\"mozRTCSessionDescription\",\"RTCIceCandidate\",\"webkitRTCIceCandidate\",\"mozRTCIceCandidate\"];(function t(n){var i;try{i=n.HTMLIFrameElement.prototype}catch(e){return}var o=Object.getOwnPropertyDescriptor(i,\"contentWindow\");if(!(o&&o.get&&o.get.appWebRtcDisabled)){e.forEach(function(e){if(e in n)try{Object.defineProperty(n,e,{value:void 0,configurable:!1,writable:!1})}catch(t){try{n[e]=void 0}catch(e){}}});if(o&&o.configurable&&o.get){var r=o.get;o.get=function(){var e=r.call(this);e&&t(e);return e};o.get.appWebRtcDisabled=!0;Object.defineProperty(i,\"contentWindow\",o)}}})(window)})();"

    const val FORCE_ZOOM_JS = "void function t(){var e=document.querySelector(\"meta[name=viewport]\");if(e){for(var i=e.content.split(\",\"),n=[],a=0;a<i.length;a++){var r=i[a].trim();(r.startsWith(\"width\")||r.startsWith(\"initial-scale\")||r.startsWith(\"minimum-scale\"))&&n.push(r)}e.setAttribute(\"content\",n.join(\",\").trim())}else\"loading\"===document.readyState&&document.addEventListener(\"DOMContentLoaded\",t)}();"

    /**
     * Resizes the CSS viewport so the page reflows at the requested layout zoom. Chromium's
     * selection-handle popup windows use untransformed view coordinates, so scaling the WebView
     * itself would leave the handles detached from the selected text.
     */
    fun layoutZoomJs(zoom: Int, viewWidthCss: Int): String = """
        (function(z, v) {
          function parse(meta) {
            var original = meta ? meta.getAttribute('content') : null;
            var kind = 'auto';
            var base = 0;
            if (original) {
              original.split(',').forEach(function(part) {
                part = part.trim();
                var eq = part.indexOf('=');
                if (eq < 0) return;
                if (part.slice(0, eq).trim().toLowerCase() !== 'width') return;
                var width = part.slice(eq + 1).trim().toLowerCase();
                if (width === 'device-width') kind = 'device';
                else if (/^[0-9.]+$/.test(width)) { kind = 'fixed'; base = parseFloat(width) || 0; }
              });
            }
            return { original: original, kind: kind, base: base };
          }

          function pageMeta(state) {
            var metas = document.querySelectorAll('meta[name="viewport"]');
            for (var i = 0; i < metas.length; i++) {
              if (!state || metas[i] !== state.meta) return metas[i];
            }
            return null;
          }

          function adopt(state, meta) {
            var info = parse(meta);
            state.original = info.original;
            state.kind = info.kind;
            state.base = info.base;
            state.meta = meta;
            state.created = false;
            state.listening = false;
          }

          function apply(zz, vv) {
            z = zz;
            v = vv;
            try {
              var state = window.__velaLayoutZoomState;
              var own = pageMeta(state);
              if (state && state.created && own) {
                // The page's head was still being parsed when we had to create a meta.
                // Its viewport meta arrived later; manage that one instead.
                var synthetic = state.meta;
                adopt(state, own);
                if (synthetic && synthetic !== own && synthetic.isConnected) synthetic.remove();
              }
              if (!state) {
                if (z === 100) return null;
                var info = parse(own);
                if (info.kind === 'auto' && !info.base) info.base = window.innerWidth || 0;
                state = window.__velaLayoutZoomState = {
                  original: info.original, created: !own, kind: info.kind, base: info.base,
                  meta: own, listening: false
                };
              } else if (!state.created && (!state.meta || !state.meta.isConnected)) {
                // The page replaced or removed its own meta.
                var replacement = pageMeta(state);
                if (replacement) {
                  adopt(state, replacement);
                } else {
                  state.original = null;
                  state.kind = 'auto';
                  state.base = window.innerWidth || 0;
                  state.meta = null;
                  state.created = true;
                  state.listening = false;
                }
              }
              var node = state.meta;
              if (!node || !node.isConnected) {
                node = document.createElement('meta');
                node.setAttribute('name', 'viewport');
                (document.head || document.documentElement).appendChild(node);
                state.meta = node;
                state.created = true;
              }
              state.z = z;
              state.v = v;
              if (z === 100) {
                if (state.created) {
                  var restore = state.kind === 'device' ? v :
                    (state.kind === 'fixed' ? state.base : (state.base || window.innerWidth));
                  node.setAttribute('content', 'width=' + Math.round(restore));
                  node.remove();
                } else if (state.original !== null) {
                  node.setAttribute('content', state.original);
                }
                delete window.__velaLayoutZoomState;
                return null;
              }
              if (state.kind === 'auto' && !state.base) state.base = window.innerWidth || 0;
              var width = state.kind === 'device' ? v :
                (state.kind === 'fixed' ? state.base : (state.base || window.innerWidth));
              if (!width || width < 1) return state;
              var target = Math.max(1, Math.round(width * 100 / z));
              var parts = [];
              if (state.original !== null) {
                state.original.split(',').forEach(function(part) {
                  part = part.trim();
                  if (!part) return;
                  var key = part.split('=')[0].trim().toLowerCase();
                  if (key === 'width' || key === 'initial-scale' || key === 'minimum-scale' ||
                      key === 'maximum-scale' || key === 'shrink-to-fit') return;
                  parts.push(part);
                });
              }
              parts.unshift('width=' + target);
              // Wide fixed-width pages can need a scale below Chromium's default 0.25 floor.
              var fit = v / target;
              if (fit < 0.25) parts.push('minimum-scale=' + fit.toFixed(3));
              node.setAttribute('content', parts.join(','));
              return state;
            } catch (e) { return null; }
          }

          var state = apply(z, v);
          // If the page's own meta may still be parsed, re-check once parsing finishes.
          if (state && state.created && !state.listening && document.readyState !== 'complete') {
            state.listening = true;
            var reapply = function() {
              if (window.__velaLayoutZoomState === state) apply(state.z, state.v);
            };
            document.addEventListener('DOMContentLoaded', reapply, { once: true });
            window.addEventListener('load', reapply, { once: true });
          }
        })($zoom, $viewWidthCss)
    """.trimIndent()

    /** Returns a JSON string with title/url/content/text of the main article. */
    const val READER_EXTRACT_JS = """
(function(){
  try {
    function txt(el){ return (el && (el.innerText || el.textContent) || '').trim(); }
    function score(el){
      var t = txt(el); if (t.length < 180) return 0;
      var links = el.querySelectorAll('a'); var linkLen = 0;
      for (var i=0;i<links.length;i++) linkLen += (links[i].innerText||'').length;
      var p = el.querySelectorAll('p').length;
      var neg = (el.querySelectorAll('nav,header,footer,aside,form').length);
      var s = t.length + p * 60 - linkLen * 1.5 - neg * 80;
      var tag = el.tagName ? el.tagName.toLowerCase() : '';
      if (tag === 'article' || tag === 'main') s *= 1.25;
      var role = el.getAttribute && el.getAttribute('role');
      if (role === 'main' || role === 'article') s *= 1.2;
      var cls = (el.className && typeof el.className === 'string' ? el.className : '') + ' ' + (el.id || '');
      if (/article|content|post|entry|markdown|rich_media|正文|article-content/i.test(cls)) s *= 1.15;
      if (/comment|sidebar|footer|header|nav|advert|recommend|related|share|toolbar|banner/i.test(cls)) s *= 0.4;
      return s;
    }
    var best = null, bestScore = 0;
    var all = document.querySelectorAll('article, main, [role=main], [role=article], .article, .post, .content, .entry-content, .markdown-body, #content, #article, #main, div, section');
    for (var i=0;i<all.length && i<4000;i++) {
      var s = score(all[i]);
      if (s > bestScore) { bestScore = s; best = all[i]; }
    }
    if (!best) best = document.querySelector('article') || document.body || document.documentElement;
    var clone = best.cloneNode(true);
    var junk = clone.querySelectorAll('script,style,noscript,iframe,form,nav,header,footer,aside,button,svg,canvas,ins,.ad,.ads,.advert,.advertisement,.share,.social,.comment,.comments,[class*=share],[id*=comment],[class*=recommend],[class*=related],[class*=toolbar],[class*=advert]');
    for (var j=0;j<junk.length;j++) junk[j].remove();
    var title = (document.querySelector('meta[property="og:title"]')||{}).content || (document.querySelector('h1')||{}).innerText || document.title || '';
    var byline = (document.querySelector('meta[name="author"]')||{}).content || (document.querySelector('meta[property="article:author"]')||{}).content || '';
    var content = clone.innerHTML || '';
    var text = txt(clone);
    return JSON.stringify({title: title, byline: byline, url: location.href, content: content, text: text, length: text.length});
  } catch(e) { return JSON.stringify({error: String(e)}); }
})()
"""

    const val PAGE_TEXT_JS = "(function(){try{return JSON.stringify((document.body?document.body.innerText:document.documentElement.innerText)||'');}catch(e){return JSON.stringify('');}})()"

    const val SOURCE_JS = "(function(){try{return '<!DOCTYPE html>\\n' + document.documentElement.outerHTML;}catch(e){return '';}})()"

    const val PAGE_INFO_JS = """
(function(){
  try {
    var m = {};
    m.title = document.title || '';
    m.url = location.href;
    m.charset = document.characterSet || '';
    m.width = window.innerWidth + ' × ' + window.innerHeight;
    var d = document.querySelector('meta[name=description]') || document.querySelector('meta[property="og:description"]');
    m.description = d ? (d.content || '') : '';
    var c = document.querySelector('meta[http-equiv=content-type]');
    m.contentType = c ? (c.content || '') : '';
    m.cookies = (typeof document.cookie === 'string' ? document.cookie : '').substring(0, 500);
    m.referrer = document.referrer || '';
    return JSON.stringify(m);
  } catch(e) { return JSON.stringify({error: String(e)}); }
})()
"""

    fun blobFetchJs(blobUrl: String, suggestedName: String): String = """
(function(){
  try {
    fetch(${JSONObject.quote(blobUrl)}).then(function(r){ return r.blob(); }).then(function(b){
      var fr = new FileReader();
      fr.onload = function(){
        var s = String(fr.result || ''); var i = s.indexOf(',');
        VelaBlob.onBlob(b.type || '', i >= 0 ? s.substring(i + 1) : s, ${JSONObject.quote(suggestedName)});
      };
      fr.onerror = function(){ VelaBlob.onBlob('', '', 'ERROR'); };
      fr.readAsDataURL(b);
    }).catch(function(e){ VelaBlob.onBlob('', '', 'ERROR'); });
  } catch(e) { VelaBlob.onBlob('', '', 'ERROR'); }
})()
"""

    /**
     * Tracks whether an editable element owns focus so hardware shortcuts that are also text
     * editing keys (Ctrl+D/H/U/W/F) can be left to the WebView.  Reports to Vela bridge.
     * Only the main frame is observable with WebView.evaluateJavascript; cross-origin frames
     * are not tracked (documented limitation).
     */
    const val EDITABLE_FOCUS_JS = """(function(){try{
if(window.__velaFocusHook) return;
window.__velaFocusHook=true;
var nonText=/^(button|submit|reset|checkbox|radio|file|image|range|color|hidden)$/;
function isEditable(el){
  if(!el) return false;
  var tag=String(el.tagName||'').toLowerCase();
  if(tag==='textarea') return true;
  if(tag==='input') return !nonText.test(String(el.getAttribute('type')||'text').toLowerCase());
  return el.isContentEditable===true;
}
function report(){ try{ window.Vela.setEditableFocused(isEditable(document.activeElement)); }catch(e){} }
document.addEventListener('focusin', report, true);
document.addEventListener('focusout', function(){ setTimeout(report, 0); }, true);
window.addEventListener('blur', function(){ try{ window.Vela.setEditableFocused(false); }catch(e){} });
report();
}catch(e){}})()"""

    const val LOCAL_NETWORK_ERROR = "ERR_LOCAL_NETWORK_PERMISSION_MISSING"

    fun errorPageHtml(url: String, code: String, description: String, dark: Boolean): String {
        fun escape(value: String) = android.text.TextUtils.htmlEncode(value)
        val site = escape(android.net.Uri.parse(url).host.orEmpty().take(80))
        val advice = when {
            code == "HTTP 404" -> "请检查网址，页面可能已被移动或删除。"
            code == "HTTP 403" -> "网站拒绝了访问，请确认你有权限查看此页面。"
            code.startsWith("HTTP 5") -> "服务器暂时无法处理请求，请稍后重试。"
            code.startsWith("HTTP") -> "请检查网址，或稍后再试。"
            LOCAL_NETWORK_ERROR in description -> "访问局域网需要「附近的设备」权限。请在系统设置中为 Vela 允许此权限，然后重新加载。"
            "ERR_CONNECTION_CLOSED" in description -> "连接已断开，请检查网络后重试。"
            "ERR_TIMED_OUT" in description -> "连接超时，请检查网络或稍后再试。"
            else -> "请检查网络连接和网址，然后重试。"
        }
        return """<!DOCTYPE html><html lang="zh-CN" class="${if (dark) "dark" else ""}"><head>
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>网页加载失败</title>
<style>
:root{--bg:#fff;--ink:#172943;--muted:#5a6b80;--soft:#f2f6fc;--blue:#275eb4;--sky:#dfedff;--mint:#d4f4e9;--green:#127359}
.dark{color-scheme:dark;--bg:#121212;--ink:#eef3fd;--muted:#adb9cd;--soft:#202631;--blue:#a2c8ff;--sky:#263c5b;--mint:#153f39;--green:#82e3c4}
body{background:var(--bg);color:var(--ink);font:14px/1.55 system-ui,sans-serif;margin:0;text-align:center}
main{max-width:420px;padding:7vh 6vw 32px;margin:auto}
.art{display:block;width:190px;height:16vh;max-height:132px;margin:auto;color:var(--sky)}
h1{margin:18px 0 6px;font-size:23px}
p,details{color:var(--muted);margin:0;overflow-wrap:anywhere}
summary{padding:10px 0;cursor:pointer;font-size:13px}
details div{background:var(--soft);padding:12px;border-radius:14px;text-align:left;font-size:12px;word-break:break-all}
nav{display:flex;margin:14px -5px 0}
a{flex:1;display:flex;align-items:center;justify-content:center;background:var(--soft);border-radius:16px;text-decoration:none;
color:var(--blue);min-height:48px;font-weight:600;margin:0 5px;font-size:15px}
a:active{opacity:.7}
.primary{background:#3265bc;color:white}
h2{margin:38px 0 0;font-size:14px;text-align:left;color:var(--muted);font-weight:500}
.games a{min-height:74px;color:var(--ink)}
.games svg{width:40px;height:40px;margin-right:9px;border-radius:13px;color:var(--green);background:var(--mint)}
.games a+a svg{background:var(--sky);color:var(--blue)}
@media(max-height:500px){main{padding-top:12px}.art{display:none}h2{margin-top:18px}}
</style></head><body><main>
<svg class="art" viewBox="0 0 190 132" aria-hidden="true">
<circle cx="94" cy="67" r="59" fill="currentColor"/>
<circle cx="132" cy="36" r="13" fill="#ffbd5a"/>
<path d="M34 57h22m-12-8h20m71 15h21" stroke="#93b8e9" stroke-width="4" stroke-linecap="round"/>
<path d="M91 23L52 84h39Z" fill="#4986e3"/><path d="M97 38v46h32Z" fill="#78bdf7"/>
<path d="M47 90h94l-16 17H63Z" fill="#254e96"/>
<path d="M21 105q12-7 24 0t24 0 24 0 24 0 24 0 24 0M62 117q10-5 20 0t20 0 20 0" stroke="#56b5de" stroke-width="5" fill="none" stroke-linecap="round"/>
</svg>
<h1>无法打开网页</h1><p>$advice</p>
<details><summary>$site · 错误详情</summary><div>${escape(code)} · ${escape(description)}<br>${escape(url)}</div></details>
<nav><a class="primary" href="vela://error/retry">重新加载</a><a href="vela://home">返回主页</a></nav>
<h2>离线小游戏</h2>
<nav class="games">
<a href="vela://error/mines"><svg viewBox="0 0 40 40" aria-hidden="true">
<path d="M14 30V10l14 6-14 6m-5 8h12" stroke="currentColor" stroke-width="2.6" stroke-linejoin="round" stroke-linecap="round" fill="currentColor"/></svg>扫雷</a>
<a href="vela://error/merge"><svg viewBox="0 0 40 40" fill="currentColor" aria-hidden="true">
<rect x="9" y="9" width="10" height="10" rx="3"/><rect x="21" y="9" width="10" height="10" rx="3" opacity=".4"/>
<rect x="9" y="21" width="10" height="10" rx="3" opacity=".6"/><rect x="21" y="21" width="10" height="10" rx="3"/></svg>2048</a>
</nav></main></body></html>"""
    }
}
