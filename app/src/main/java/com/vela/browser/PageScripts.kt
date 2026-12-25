package com.vela.browser

import org.json.JSONObject

/** JavaScript snippets injected into pages for reader mode, night mode, page info, TTS and blob saving. */
object PageScripts {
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

    fun errorPageHtml(url: String, code: String, description: String, dark: Boolean): String {
        val bg = if (dark) "#121212" else "#ffffff"
        val fg = if (dark) "#ececec" else "#1a1a1a"
        val mute = if (dark) "#9a9aa0" else "#7c7c82"
        val u = url.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        val d = description.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        return """<!DOCTYPE html><html><head><meta name="viewport" content="width=device-width,initial-scale=1">
<style>
body{margin:0;padding:48px 28px;background:$bg;color:$fg;font-family:system-ui,-apple-system,sans-serif;line-height:1.55}
.badge{display:inline-block;font-size:13px;color:$mute;border:1px solid $mute;border-radius:20px;padding:3px 12px;margin-bottom:18px}
h1{font-size:22px;margin:0 0 10px;font-weight:600}
p{color:$mute;font-size:14px;word-break:break-all;margin:6px 0}
button{margin-top:26px;background:#00A5F6;color:#fff;border:0;border-radius:22px;padding:11px 28px;font-size:15px}
a{color:#00A5F6;display:inline-block;margin-left:18px;text-decoration:none;font-size:15px}
</style></head><body>
<div class="badge">$code</div>
<h1>网页加载失败</h1>
<p>$d</p>
<p>$u</p>
<button onclick="Vela.retry()">重新加载</button><a href="vela://home">返回主页</a>
</body></html>"""
    }
}
