package com.vela.browser

object HomeStyleCss {

    fun backgroundIsLight(color: Int): Boolean {
        if (color == -1) return true
        val r = (color ushr 16) and 0xFF
        val g = (color ushr 8) and 0xFF
        val b = color and 0xFF
        return r * 0.299 + g * 0.587 + b * 0.114 >= 192.0
    }

    fun logoExtensionCss(style: HomeStyleSnapshot): String? {
        if (style.logoCssWidth <= 0) return null
        val sb = StringBuilder("img.smaller {")
        sb.append("width: ").append(style.logoCssWidth).append("px; ")
        if (style.logoCssHeight > 0) sb.append("height: ").append(style.logoCssHeight).append("px;")
        sb.append(" border-radius: ").append(style.logoCssRadius)
            .append("px; object-fit: cover; }")
        return sb.toString()
    }

    fun build(
        style: HomeStyleSnapshot,
        dark: Boolean,
        backgroundLight: Boolean = true,
        rtl: Boolean = false
    ): String {
        val favW = style.favWidth
        val favH = style.favHeight
        val favR = style.favRadius
        val usingLine = style.searchUsingLine
        val usingBlur = style.usingBlur
        val sAlpha = style.searchBarAlpha
        val sStrokeAlpha = style.searchStrokeAlpha
        val sStrokeW = style.searchStrokeWidth
        val sRadius = style.searchBarRadius
        val searchEnabled = !style.searchHidden
        val searchOnHomepage = style.searchOnHomepage

        val text = if (dark) "#dedede" else if (backgroundLight) "#1b1b1b" else "#fafafa"
        val tap = if (!dark && backgroundLight) "rgba(0,0,0,0.1)" else "rgba(255,255,255,0.1)"
        val borderRgb = if (dark) "233, 233, 233" else if (backgroundLight) "0, 0, 0" else "255, 255, 255"
        val fillRgb = if (dark && backgroundLight) "0, 0, 0" else "255, 255, 255"
        val fill = "rgba($fillRgb, ${fmt(sAlpha)})"
        val border = "rgba($borderRgb, ${fmt(sStrokeAlpha)})"
        val blur = if (usingBlur) "backdrop-filter: blur(10px);" else ""
        val sbColor = if (backgroundLight) {
            if (dark) "#dedede" else "#1b1b1b"
        } else {
            if (sAlpha >= 0.5f) "#1b1b1b" else text
        }
        val tdColor = if (usingBlur) sbColor else if (dark) "#dedede" else "#1b1b1b"
        val iconColor = if (dark && !(!backgroundLight && sAlpha >= 0.5f)) "#bcbcbc" else "inherit"
        val sug = if (usingBlur) {
            fill
        } else {
            val rgb = if (dark) "0, 0, 0" else "255, 255, 255"
            "rgba($rgb, ${fmt(maxOf(sAlpha, 0.85f))})"
        }
        val titleColor = if (style.favColorDisabled) text else "#ffffff"
        val side = if (usingLine) "border-bottom" else "border"

        val sb = StringBuilder(8192)
        fun a(v: String) { sb.append(v) }

        a("")
        a("* { padding:0; margin:0; box-sizing:border-box; user-drag:none; -webkit-user-drag:none; }")
        a("html { height:100%; overscroll-behavior-y:none; -webkit-focus-ring-color: transparent; -webkit-tap-highlight-color: $tap; -webkit-user-select: none; user-select: none; font-family: -apple-system,system-ui,sans-serif; }")
        a("body { min-height:100%; max-width:100%; width:600px; margin: auto; text-align: center; }")
        a("#gesture-indicator { height:100%; width:100%; max-width:600px; position:absolute; top:0; bottom:0; z-index:0; overflow:hidden; word-break:break-all; }")
        a("#content { position: absolute; max-width: 600px; width: 100%; }")
        a(".logo { position: relative; display: inline-block; max-width: 100%; vertical-align: middle; -webkit-tap-highlight-color: transparent; color: $text; font-size: ${style.logoFontSize}px; ${if (style.logoBold) "font-weight: bold;" else ""} ${if (style.logoItalic) "font-style: italic;" else ""} white-space: normal; word-wrap: break-word; text-decoration: none; }")
        a(".logo:active::after { content: ''; position: absolute; top: 0; right: 0; bottom: 0; left: 0; border-radius: 12px; background: currentColor; opacity: 0.12; pointer-events: none; }")
        if (dark) {
            a("img.smaller, .overlay, .title { -webkit-filter: brightness(75%); filter: brightness(75%); }")
        }
        a("span { display:block; overflow:hidden; padding-left:5px; vertical-align:middle; }")
        a(".search_part { display:table; vertical-align:middle; width:90%; max-width:600px; margin:0 auto 20px; padding:0; }")
        a(".search.icon { width: 12px; height: 12px; border: solid 2px currentColor; border-radius: 100%; -webkit-transform: rotate(-45deg); transform: rotate(-45deg); text-align: center; margin: auto; }")
        a(".search.icon:before { content: ''; position: absolute; top: 10px; left: 3px; height: 5px; width: 2px; background-color: currentColor; }")
        a(".search_bar_wrapper { position: relative; display: table; width: 100%; margin: 15px auto 0; }")
        a(".search_bar { position: relative; display: table; width: 100%; margin: 0; }")
        a("input, button { font-family: inherit; }")
        a("#search_input { -webkit-user-select: text; user-select: text; height: 46px; padding: 0 12px; width: 100%; outline: none; border: none; font-size: 15px; background-color: transparent; }")
        a("#search_submit { display: none; outline: none; height: 46px; width: 56px; float: right; font-size: 15px; font-weight: bold; border: none; background-color: transparent; padding: 0 10px; }")
        a("#search_bar_trigger { position: absolute; inset: 0; z-index: 1; width: 100%; height: 46px; padding: 0; border: 0; border-radius: ${sRadius}px; background: transparent; color: inherit; }")
        a("#search_bar_trigger:focus-visible { outline: 2px solid currentColor; outline-offset: 2px; }")
        a(".search_bar {$side: ${sStrokeW}px solid $border; border-radius: ${sRadius}px; background: $fill; $blur }")
        a(".search_bar { color: $sbColor; }")
        a("#search_input, #search_submit, .search_bar_active .search.icon { color: inherit; }")
        a(".search.icon { color: $iconColor; }")
        a(".opSug_wpr { background: $sug; $blur border: ${sStrokeW}px solid $border; border-radius: 0 0 ${sRadius}px ${sRadius}px; overflow-y: scroll; line-height: normal; position: absolute; width: 100%; max-width: 600px; margin: -${sStrokeW}px 0 0; z-index: 9999; }")
        a(".opSug_wpr::-webkit-scrollbar {width: 0;}")
        a(".opSug_wpr table {background: none; padding: 0px; width: 100%; border-spacing: 0;}")
        a(".opSug_wpr tr {padding: 0px; margin: 0px; display: table-row; vertical-align: inherit; border-color: inherit;}")
        a(".opSug_wpr tr:hover {color: #FFF; background: #7B90E3;}")
        a(".opSug_wpr td { color: $tdColor; font-size: 14px; padding: 10px 17px; background: none; text-align: left; vertical-align: middle; text-decoration: none; text-indent: 0px;}")
        a(".search_bar_active {border-radius: ${sRadius}px ${sRadius}px 0 0; }")
        a(".search_bar_active { color: $tdColor; background: $sug; }")
        a("#bookmark_part { text-align: center; max-width:600px; background-color: transparent; margin: 0 auto; padding: 0; border-radius: 0px; }")
        a("#box_container { text-align: left; margin: 0 auto; font-size: 0; }")
        a(".box { vertical-align: top; margin: 4px 9px 4px; width: ${favW}px; border: 0; position: relative; display: inline-block; text-align: center; }")
        a(".box a { width: 100%; height: 100%; position: absolute; left: 0; top: 0; }")
        a(".overlay { position: absolute; left: 0; top: 0; border-radius: ${favR}px; width: ${favW}px; height: ${favH}px; }")
        a(".title { border-radius: ${favR}px; color: $titleColor; width: ${favW}px; line-height: ${favH}px; height: ${favH}px; font-size: 15px; }")
        a(".box img.title { display:block; object-fit:contain; }")
        a(".url { color: $text; margin: 2px 0 0; width: ${favW}px; height: 20px; line-height: 20px; white-space: normal; word-wrap: break-word; overflow: hidden; text-overflow: clip; ms-text-overflow: clip; font-size: 10px; }")

        // Grid breakpoints: floor(540 / (favWidth + 18)) buckets.  The extra column offset is
                
        val step = favW + 18
        val cols = 540 / step
        if (cols >= 1) {
            for (i in 1..cols) {
                val minWidth = (i + if (searchEnabled) 1 else 0) * step
                val width = i * step
                a("@media only screen and (min-width: ${minWidth}px) { #box_container { width: ${width}px } }")
            }
        }
        a("@supports (display: grid) {")
        a("#bookmark_part { width:90%; padding: 0 12px; }")
        a("#box_container { display:grid; grid-template-columns:repeat(auto-fill, ${favW}px); justify-content:space-between; column-gap:18px; width:auto; }")
        a(".box { margin:4px 0; }")
        a("}")
        if (searchEnabled) {
            a("#content { top: calc(25% - 48px); transition: 0.14s; }")
            a("@media only screen and (min-height:250px) { #content { top: 14px } }")
            a("@media only screen and (min-height:350px) { #content { top: 39px } }")
            a("@media only screen and (min-height:450px) { #content { top: 87px } }")
            a("@media only screen and (min-height:650px) { #content { top: 147px } }")
            a("@media only screen and (min-height:850px) { #content { top: 207px } }")
        } else {
            a("#content { top: 18px; transition: opacity .14s; } .search_part { display: none; }")
        }
        if (rtl) {
            a("html { direction: rtl; } #box_container { text-align: right; } #search_submit { float: left; }")
        }
        a(".sort-ghost { opacity: 0.3; }")
        if (searchOnHomepage) a("#search_bar_trigger { display: none; }")
        return sb.toString()
    }

    private fun fmt(value: Float): String = java.lang.Float.toString(value)
}
