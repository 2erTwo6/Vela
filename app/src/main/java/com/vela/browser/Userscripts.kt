package com.vela.browser

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.vela.browser.data.Net
import com.vela.browser.data.Prefs
import com.vela.browser.data.ScriptEntry
import com.vela.browser.data.ScriptStore
import com.vela.browser.data.UserscriptParser
import com.vela.browser.tabs.BrowserTab
import java.util.concurrent.ConcurrentHashMap

/** Injects matching userscripts into tabs, including a GM_* API shim. */
class UserscriptEngine(private val context: Context, private val prefs: Prefs, val store: ScriptStore) {
    private val cache = ConcurrentHashMap<String, String>()
    private val main = Handler(Looper.getMainLooper())

    private fun normalizedRunAt(runAt: String): String = when (runAt.trim().lowercase()) {
        "document-start", "start" -> "start"
        "document-idle", "idle" -> "idle"
        else -> "end"
    }

    fun inject(tab: BrowserTab, url: String, phase: String) {
        if (!prefs.scriptsEnabled || !url.startsWith("http")) return
        val scripts = store.scripts.toList()
        for (s in scripts) {
            if (!s.enabled) continue
            val runAt = normalizedRunAt(s.runAt)
            val phaseMatch = when (phase) {
                "start" -> runAt == "start"
                "idle" -> runAt == "end" || runAt == "idle"
                else -> runAt == "end"
            }
            if (!phaseMatch) continue
            if (!UserscriptParser.matches(s, url)) continue
            if (phase == "start" && tab.injectedStart.contains(s.id)) continue
            if (phase != "start" && tab.injectedEnd.contains(s.id)) continue
            if (phase == "start") tab.injectedStart.add(s.id) else tab.injectedEnd.add(s.id)
            val missing = s.requires.filter { !cache.containsKey(it) }
            if (missing.isEmpty()) {
                evaluate(tab, s)
            } else {
                Thread {
                    for (u in missing) {
                        cache[u] = Net.fetchText(u, 12000) ?: ""
                    }
                    main.post { if (!tab.destroyed) evaluate(tab, s) }
                }.start()
            }
        }
    }

    private fun evaluate(tab: BrowserTab, s: ScriptEntry) {
        if (tab.destroyed) return
        try {
            tab.webView.evaluateJavascript(buildScript(s), null)
        } catch (_: Exception) { }
    }

    fun buildScript(s: ScriptEntry): String {
        val req = s.requires.mapNotNull { cache[it] }.filter { it.isNotEmpty() }.joinToString("\n")
        val id = s.id
        return """
(function(){
try{
  var __scriptId = "$id";
  var GM_getValue = function(k, d){ try{ var r = VelaGM.getValue(__scriptId, String(k)); return (r === null || r === undefined) ? d : JSON.parse(r); }catch(e){ return d; } };
  var GM_setValue = function(k, v){ try{ VelaGM.setValue(__scriptId, String(k), JSON.stringify(v === undefined ? null : v)); }catch(e){} };
  var GM_deleteValue = function(k){ try{ VelaGM.deleteValue(__scriptId, String(k)); }catch(e){} };
  var GM_listValues = function(){ try{ var r = VelaGM.listValues(__scriptId); return JSON.parse(r || '[]'); }catch(e){ return []; } };
  var GM_addStyle = function(css){ var el = document.createElement('style'); el.textContent = css; (document.head || document.documentElement).appendChild(el); return el; };
  var GM_addElement = function(parent, tag, attrs){ if(typeof parent === 'string' && tag === undefined){ tag = parent; parent = null; } var el = document.createElement(tag); if(attrs){ for(var k in attrs){ if(k === 'textContent'){ el.textContent = attrs[k]; } else if(k === 'innerHTML'){ el.innerHTML = attrs[k]; } else { el.setAttribute(k, attrs[k]); } } } var p = (parent && parent.appendChild) ? parent : (document.head || document.documentElement); p.appendChild(el); return el; };
  var GM_log = function(){ try{ console.log.apply(console, arguments); }catch(e){} };
  var GM_setClipboard = function(t){ try{ VelaGM.setClipboard(String(t)); }catch(e){} };
  var GM_notification = function(o){ try{ VelaGM.notify(typeof o === 'string' ? o : ((o && (o.text || o.title)) || '')); }catch(e){} };
  var GM_openInTab = function(u){ try{ VelaGM.openUrl(String(u)); }catch(e){} };
  var GM_getResourceText = function(){ return ''; };
  var GM_getResourceURL = function(){ return ''; };
  var __gmXhrSeq = 0; var __gmXhr = window.__velaGmXhrCallbacks || (window.__velaGmXhrCallbacks = {});
  window.__velaGmXhrDone = function(id, status, statusText, responseText, responseHeaders){ var c = __gmXhr[id]; if(!c) return; delete __gmXhr[id]; try{ if(status >= 200 && status < 300){ if(c.onload) c.onload({status:status, statusText:statusText, responseText:responseText, responseHeaders:responseHeaders}); } else { if(c.onerror) c.onerror({status:status, statusText:statusText, responseText:responseText}); } }catch(e){} };
  var GM_xmlhttpRequest = function(d){ var id = ++__gmXhrSeq; __gmXhr[id] = d; try{ VelaGM.xhr(id, __scriptId, String(d.method || 'GET'), String(d.url), JSON.stringify(d.headers || {}), d.data === undefined || d.data === null ? '' : String(d.data)); }catch(e){ delete __gmXhr[id]; if(d.onerror) d.onerror({status:0, statusText:String(e)}); } };
  var unsafeWindow = window;
  try {
$req
  } catch(e){ console.error('Vela @require error', e); }
$s.code
}catch(e){ try{ console.error('Vela userscript error:', e); }catch(_){} }
})();
""".trimIndent()
    }
}
