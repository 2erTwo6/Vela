package com.vela.browser

import android.content.Context
import android.graphics.Color
import android.util.Base64
import com.vela.browser.data.Bookmark
import com.vela.browser.data.Library
import com.vela.browser.data.Prefs
import com.vela.browser.data.UrlTools
import java.security.MessageDigest

object VelaHomePage {
    private val cssCache = HashMap<String, String>()
    @Volatile private var logoBase64: String? = null

    private fun asset(context: Context, name: String): String {
        synchronized(cssCache) {
            cssCache[name]?.let { return it }
        }
        val text = context.assets.open(name).use { it.readBytes().toString(Charsets.UTF_8) }
        synchronized(cssCache) { cssCache[name] = text }
        return text
    }

    private fun logo(context: Context): String {
        logoBase64?.let { return it }
        val b = context.assets.open("logo.svg").use { it.readBytes() }
        val s = Base64.encodeToString(b, Base64.NO_WRAP)
        logoBase64 = s
        return s
    }

    fun css(context: Context, dark: Boolean): String {
        val style = HomeStyleStore(context).snapshot()
        if (style.isDefault()) {
            return asset(context, if (dark) "homepage_night.css" else "homepage_light.css")
        }
        val rtl = context.resources.configuration.layoutDirection == android.view.View.LAYOUT_DIRECTION_RTL
        val bgLight = HomeStyleCss.backgroundIsLight(style.bgColor)
        val sb = StringBuilder(HomeStyleCss.build(style, dark, bgLight, rtl))
        HomeStyleCss.logoExtensionCss(style)?.let { sb.append(it) }
        backgroundCss(context, style)?.let { sb.append(it) }
        style.customCss?.takeIf { it.isNotEmpty() }?.let { sb.append(it) }
        return sb.toString()
    }

    private fun backgroundCss(context: Context, style: HomeStyleSnapshot): String? {
        if (!style.hasBackground) return null
        val sb = StringBuilder("html {")
        if (style.bgColor != HomeStyleSnapshot.NO_COLOR) {
            sb.append(" background-color: #").append(String.format("%06x", style.bgColor and 0xFFFFFF)).append(";")
        }
        val path = style.bgImage
        if (!path.isNullOrEmpty()) {
            val data = dataUrl(path)
            if (data != null) {
                sb.append(" background-image: url('").append(data).append("');")
                sb.append(" background-position: center center; background-size: cover; background-repeat: no-repeat;")
            }
        }
        sb.append(" }")
        return sb.toString()
    }

    private val imageCache = HashMap<String, String?>()

    private fun dataUrl(path: String): String? {
        val f = java.io.File(path)
        if (!f.isFile) return null
        val key = path + ":" + f.lastModified() + ":" + f.length()
        synchronized(imageCache) { if (imageCache.containsKey(key)) return imageCache[key] }
        val value = try {
            "data:image/png;base64," + Base64.encodeToString(f.readBytes(), Base64.NO_WRAP)
        } catch (_: Exception) { null }
        synchronized(imageCache) { imageCache[key] = value }
        return value
    }

    fun iconColor(url: String): String {
        return try {
            val md = MessageDigest.getInstance("MD5").digest(url.toByteArray(Charsets.UTF_8))
            val hex = buildString { for (b in md) { val h = Integer.toHexString(b.toInt() and 255); if (h.length == 1) append('0'); append(h) } }
            val r = Integer.parseInt(hex.substring(0, 3), 16) % 128 + 90
            val g = Integer.parseInt(hex.substring(hex.length / 2 - 3, hex.length / 2), 16) % 128 + 90
            val b = Integer.parseInt(hex.substring(hex.length - 3), 16) % 128 + 90
            String.format("#%02x%02x%02x", r, g, b)
        } catch (_: Exception) {
            "#808080"
        }
    }

    private fun esc(s: String): String = s.replace("&", "&amp;").replace("\"", "&quot;").replace("<", "&lt;").replace(">", "&gt;")

    private fun favoriteHtml(context: Context, bm: Bookmark, style: HomeStyleSnapshot): String {
        val title = bm.title.ifBlank { UrlTools.displayName("", bm.url) }.ifBlank { bm.url }
        val url = bm.url
        val codePoint = title.codePointAt(0)
        val first = esc(String(Character.toChars(codePoint)))
        val image = if (style.favIconDisabled) null else SiteIcons.homeImage(context, url)
        val color = iconColor(url)
        val label = esc(title)
                
        val background = if (style.favColorDisabled) "" else " style=\"background:$color;\""
        val tile = if (image == null) {
            """<p class="title" aria-hidden="true"$background>$first</p>"""
        } else {
            """<img class="title" alt="$first" src="${esc(image)}">"""
        }
        return """<div class="box">$tile""" +
            "<div class=\"overlay\"></div><p class=\"url\" aria-hidden=\"true\">$label</p>" +
            "<a href=\"${esc(url)}\" title=\"$label\"></a></div>"
    }

    fun build(context: Context, library: Library, prefs: Prefs, dark: Boolean): String {
        val style = HomeStyleStore(context).snapshot()
        val inlineSearch = style.searchOnHomepage
        val title = "主页"
        val logoTitle = "书签"
        val searchTitle = "搜索"
        val sb = StringBuilder()
        sb.append("<!DOCTYPE html><html><head><meta content=\"text/html; charset=utf-8\" http-equiv=\"Content-Type\"/>")
        sb.append("<meta name=\"color-scheme\" content=\"").append(if (dark) "dark" else "light").append("\">")
        sb.append("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1, user-scalable=no, minimal-ui\">")
        sb.append("<title>").append(title).append("</title><style>").append(css(context, dark)).append("</style></head>")
        sb.append("<body><div class=\"frosted-glass\" id=\"gesture-indicator\"></div><div id=\"content\">")
        sb.append("<div class=\"search_part\">")
        sb.append("<a class=\"logo\" href=\"vela://bookmarks\" title=\"").append(logoTitle).append("\">")
                
        val customLogo = style.logoHtml
        if (!customLogo.isNullOrEmpty()) {
            sb.append(customLogo)
        } else {
            sb.append("<img class=\"smaller\" src=\"data:image/svg+xml;base64,").append(logo(context)).append("\">")
        }
        sb.append("</a>")
        sb.append("<div class=\"search_bar_wrapper\"><form onsubmit=\"return ").append(if (inlineSearch) "search()" else "false").append("\" class=\"search_bar\" title=\"").append(searchTitle).append("\">")
        sb.append("<button onclick=\"").append(if (inlineSearch) "return search()" else "return false").append("\" id=\"search_submit\" value=\"\" aria-label=\"").append(searchTitle).append("\">")
        sb.append("<div class=\"search icon\"></div></button><span>")
        sb.append("<input class=\"search\" type=\"text\" value=\"\" autocomplete=\"off\"").append(if (inlineSearch) "" else " readonly").append(" id=\"search_input\" title=\"").append(searchTitle).append("\" enterkeyhint=\"search\">")
        sb.append("</span></form><button type=\"button\" id=\"search_bar_trigger\" aria-label=\"").append(searchTitle).append("\"></button></div></div>")
        val favorites = library.favorites()
        if (favorites.isNotEmpty()) {
            sb.append("<div id=\"bookmark_part\"><div id=\"box_container\">")
            for (b in favorites) sb.append(favoriteHtml(context, b, style))
            sb.append("</div></div>")
        }
        sb.append("<script type=\"text/javascript\">")
        if (inlineSearch) {

            sb.append("""
(function(){
  window.search=function(){
    var a=document.getElementById('search_input');
    if(a && a.value){
      try{ location.href='vela://search?q='+encodeURIComponent(a.value); }catch(e){}
      a.value='';
    }
    return false;
  };
  var pressTimer=null;
  document.querySelectorAll('#box_container .box a').forEach(function(a){
    a.addEventListener('touchstart',function(){ pressTimer=setTimeout(function(){ try{ VelaHome.onLongPress(a.getAttribute('href')); }catch(e){} },500); },{passive:true});
    a.addEventListener('touchend',function(){ clearTimeout(pressTimer); });
    a.addEventListener('touchmove',function(){ clearTimeout(pressTimer); });
    a.addEventListener('contextmenu',function(e){ e.preventDefault(); try{ VelaHome.onLongPress(a.getAttribute('href')); }catch(err){} });
  });
})();
""".trimIndent())
        } else {
            sb.append("""
(function(){
  var input=document.getElementById('search_input');
  var trigger=document.getElementById('search_bar_trigger');
  // Opening search hands off to the native URL bar overlay above this page.
  function openSearch(){ location.href='vela://search'; }
  trigger.addEventListener('click',function(e){ e.preventDefault(); openSearch(); });
  input.addEventListener('click',function(e){ e.preventDefault(); e.stopPropagation(); openSearch(); });
  input.addEventListener('focus',function(){ input.blur(); openSearch(); });
  var pressTimer=null;
  document.querySelectorAll('#box_container .box a').forEach(function(a){
    a.addEventListener('touchstart',function(){ pressTimer=setTimeout(function(){ try{ VelaHome.onLongPress(a.getAttribute('href')); }catch(e){} },500); },{passive:true});
    a.addEventListener('touchend',function(){ clearTimeout(pressTimer); });
    a.addEventListener('touchmove',function(){ clearTimeout(pressTimer); });
    a.addEventListener('contextmenu',function(e){ e.preventDefault(); try{ VelaHome.onLongPress(a.getAttribute('href')); }catch(err){} });
  });
})();
""".trimIndent())
        }
        sb.append("</script>")
        sb.append("</div></body></html>")
        return sb.toString()
    }
}
