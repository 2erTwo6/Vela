package com.vela.browser.data

import android.content.Context
import android.content.SharedPreferences
import com.vela.browser.tabs.UaPresets
import org.json.JSONObject

data class SiteConfig(
    var uaChoice: Int = DEFAULT_UA,
    var customUa: String? = null,
    var enabledFlags: Int = 0,
    var flags: Int = 0,
    var textSize: Int = 0,
    var night: Int? = null,
    var readerConfirm: Boolean? = null,
    var layoutZoom: Int = 100
) {
    companion object {
        val LAYOUT_ZOOM_RANGE = 50..200 step 5
        const val DEFAULT_UA = -1000
        const val CUSTOM_UA = -999

        const val ENABLED = 1
        const val JAVASCRIPT = 2
        const val IMAGES = 4
        const val DESKTOP = 8
        const val ADBLOCK = 16
        const val CLIPBOARD = 64
        const val CLIPBOARD_ASK = 128
        const val OPEN_APP = 256
        const val OPEN_APP_ASK = 512
        const val PAGE_REDIRECT = 1024
        const val MICROPHONE = 2048
        const val MICROPHONE_ASK = 4096
        const val CAMERA = 8192
        const val CAMERA_ASK = 16384
        const val LOCATION = 32768
        const val LOCATION_ASK = 65536
        const val SMART_BACK = 131072

        /** Normalise any user supplied host/URL the same way the browser keys site configs. */
        fun normalizeHost(raw: String?): String {
            var t = raw?.trim().orEmpty()
            if (t.isEmpty()) return ""
            if (!t.contains("://")) t = "https://$t"
            return UrlTools.host(t)
        }
        private fun hasConfigMasks(o: JSONObject): Boolean =
            o.has("enabled") || o.has("flags") || o.has("uaChoice") || o.has("uaString") || o.has("textSize")

        fun parse(o: JSONObject?): SiteConfig? {
            if (o == null || o.length() == 0) return null
            if (!hasConfigMasks(o)) return SiteConfig().fromLegacyJson(o)
            val c = SiteConfig()
            c.uaChoice = o.optInt("uaChoice", DEFAULT_UA)
            c.customUa = if (o.has("uaString") && !o.isNull("uaString")) o.optString("uaString").ifEmpty { null } else null
            c.enabledFlags = o.optInt("enabled", 0)
            c.flags = o.optInt("flags", 0)
            c.textSize = o.optInt("textSize", 0).let { if (it <= 0) 0 else it }
            c.layoutZoom = o.optInt("layoutZoom", 100).takeIf { it in LAYOUT_ZOOM_RANGE } ?: 100
            c.night = if (o.has("night") && !o.isNull("night")) o.optInt("night") else null
            c.readerConfirm = if (o.has("readerConfirm") && !o.isNull("readerConfirm")) o.optBoolean("readerConfirm") else null
            return c
        }

        fun encode(c: SiteConfig): JSONObject {
            val o = JSONObject()
            c.customUa?.takeIf { it.isNotEmpty() }?.let { o.put("uaString", it) }
            if (c.uaChoice != DEFAULT_UA) o.put("uaChoice", c.uaChoice)
            if (c.enabledFlags != 0) o.put("enabled", c.enabledFlags)
            if (c.textSize != 0) o.put("textSize", c.textSize)
            if (c.layoutZoom != 100) o.put("layoutZoom", c.layoutZoom)
            o.put("flags", c.flags)
            c.night?.let { o.put("night", it) }
            c.readerConfirm?.let { o.put("readerConfirm", it) }
            return o
        }

    }

    fun isEnabled(): Boolean = enabledFlags and ENABLED != 0

    fun override(bit: Int): Boolean = enabledFlags and bit != 0

    fun boolValue(bit: Int, default: Boolean): Boolean = if (override(bit)) flags and bit != 0 else default

    /** Does an override value bit test true? (only meaningful when [override] is true) */
    fun flagValue(bit: Int): Boolean = flags and bit != 0

    // ------------------------------------------------------------------ raw mask setters
     
    fun clearOverride(bit: Int) {
        enabledFlags = enabledFlags and bit.inv()
        flags = flags and bit.inv()
    }

    fun setBoth(bit: Int, value: Boolean) {
        if (value) {
            enabledFlags = enabledFlags or bit
            flags = flags or bit
        } else {
            enabledFlags = enabledFlags or bit
            flags = flags and bit.inv()
        }
    }

    fun setEnabled(on: Boolean) {
        if (on) {
            enabledFlags = enabledFlags or ENABLED
            flags = flags or ENABLED
        } else {
            enabledFlags = enabledFlags and ENABLED.inv()
            flags = flags and ENABLED.inv()
        }
    }

    fun setDesktop(on: Boolean) = setBoth(DESKTOP, on)
    fun setJs(on: Boolean) = setBoth(JAVASCRIPT, on)
    fun setImages(on: Boolean) = setBoth(IMAGES, on)
    fun setAdblock(on: Boolean) = setBoth(ADBLOCK, on)
    fun setSmartBack(on: Boolean) = setBoth(SMART_BACK, on)

    fun setRedirectAllowed(allowed: Boolean) {
        enabledFlags = enabledFlags or PAGE_REDIRECT
        flags = if (allowed) flags and PAGE_REDIRECT.inv() else flags or PAGE_REDIRECT
    }

    fun redirectAllowed(globalDefault: Boolean): Boolean =
        !boolValue(PAGE_REDIRECT, !globalDefault)

    // ------------------------------------------------------------------ 4-state permissions
    /**
     * Mirrors the getters g() (microphone), a() (camera), b() (clipboard), h() (open app) and
     * f() (location): 0 = inherit, 1 = allow, 2 = block, 3 = ask first.
     */
    fun permissionState(enableBit: Int, askBit: Int): Int {
        if (boolValue(askBit, false)) return 3
        if (boolValue(enableBit, false)) return 2
        return if (boolValue(enableBit, true)) 0 else 1
    }

    fun setPermission(enableBit: Int, askBit: Int, state: Int) {
        when (state) {
            0 -> {
                clearOverride(enableBit)
                clearOverride(askBit)
            }
            1, 2 -> {
                // R(ask,false,false); R(enable,true,state==2)
                clearOverride(askBit)
                setBoth(enableBit, state == 2)
            }
            3 -> {
                // R(ask,true,true); R(enable,false,false)
                setBoth(askBit, true)
                clearOverride(enableBit)
            }
        }
    }

    fun microphone(): Int = permissionState(MICROPHONE, MICROPHONE_ASK)
    fun setMicrophone(state: Int) = setPermission(MICROPHONE, MICROPHONE_ASK, state)

    fun camera(): Int = permissionState(CAMERA, CAMERA_ASK)
    fun setCamera(state: Int) = setPermission(CAMERA, CAMERA_ASK, state)

    fun clipboard(): Int = permissionState(CLIPBOARD, CLIPBOARD_ASK)
    fun setClipboard(state: Int) = setPermission(CLIPBOARD, CLIPBOARD_ASK, state)

    fun openApp(): Int = permissionState(OPEN_APP, OPEN_APP_ASK)
    fun setOpenApp(state: Int) = setPermission(OPEN_APP, OPEN_APP_ASK, state)

    fun location(): Int = permissionState(LOCATION, LOCATION_ASK)
    fun setLocation(state: Int) = setPermission(LOCATION, LOCATION_ASK, state)

    // ------------------------------------------------------------------ text size
     
    fun textZoom(globalDefault: Int): Int = if (textSize > 0) textSize else globalDefault

    fun appEmpty(): Boolean =
        customUa.isNullOrEmpty() && uaChoice == DEFAULT_UA &&
            (enabledFlags ushr 1) == 0 && (flags ushr 1) == 0 && textSize == 0 && layoutZoom == 100

    fun isEmpty(): Boolean = appEmpty() && night == null && readerConfirm == null

    fun fromLegacyJson(o: JSONObject): SiteConfig {
        val c = SiteConfig()
        var anyApp = false
        fun has(k: String): Boolean = o.has(k) && !o.isNull(k)
        if (has("desktop")) { c.setBoth(DESKTOP, o.optBoolean("desktop")); anyApp = true }
        if (has("js")) { c.setBoth(JAVASCRIPT, o.optBoolean("js")); anyApp = true }
        if (has("images")) { c.setBoth(IMAGES, o.optBoolean("images")); anyApp = true }
        if (has("adblock")) { c.setBoth(ADBLOCK, o.optBoolean("adblock")); anyApp = true }
        if (has("uaPreset")) {
            val id = o.optInt("uaPreset")
            c.uaChoice = if (id <= 0) DEFAULT_UA else -id   
            anyApp = true
        }
        if (has("ua")) {
            val ua = o.optString("ua")
            if (ua.isNotBlank()) { c.uaChoice = CUSTOM_UA; c.customUa = ua; anyApp = true }
        }
        if (has("textZoom")) {
            c.textSize = o.optInt("textZoom").coerceIn(0, 200)
            if (c.textSize > 0) anyApp = true
        }
        if (has("night")) c.night = o.optInt("night")
        if (has("readerConfirm")) c.readerConfirm = o.optBoolean("readerConfirm")
        if (anyApp) c.setEnabled(true)
        return c
    }

    fun summary(prefs: Prefs): String {
        val parts = mutableListOf<String>()
        parts.add(if (isEnabled()) "已启用" else "已停用")
        if (override(DESKTOP)) parts.add(if (flagValue(DESKTOP)) "电脑模式" else "手机模式")
        if (override(JAVASCRIPT)) parts.add(if (flagValue(JAVASCRIPT)) "JavaScript 开" else "JavaScript 关")
        if (override(IMAGES)) parts.add(if (flagValue(IMAGES)) "图片开" else "图片关")
        if (override(ADBLOCK)) parts.add(if (flagValue(ADBLOCK)) "广告拦截开" else "广告拦截关")
        if (layoutZoom != 100) parts.add("布局缩放 $layoutZoom%")
        if (textSize > 0) parts.add("字号 $textSize%")
        if (uaChoice == CUSTOM_UA) parts.add("自定义 UA")
        else if (uaChoice != DEFAULT_UA) parts.add("UA " + uaLabel(uaChoice))
        if (override(MICROPHONE) || override(MICROPHONE_ASK)) parts.add("麦克风 " + permLabel(microphone()))
        if (override(CAMERA) || override(CAMERA_ASK)) parts.add("摄像头 " + permLabel(camera()))
        if (override(CLIPBOARD) || override(CLIPBOARD_ASK)) parts.add("剪贴板 " + permLabel(clipboard()))
        if (override(OPEN_APP) || override(OPEN_APP_ASK)) parts.add("打开应用 " + permLabel(openApp()))
        if (override(LOCATION) || override(LOCATION_ASK)) parts.add("位置 " + permLabel(location()))
        if (override(PAGE_REDIRECT)) parts.add(if (flagValue(PAGE_REDIRECT)) "跨站跳转前询问" else "允许跨站跳转")
        if (override(SMART_BACK)) parts.add(if (flagValue(SMART_BACK)) "返回不重载" else "返回重载")
        if (night != null) parts.add(if (night == 1) "夜间模式" else "日间模式")
        return parts.joinToString(" · ")
    }
}

fun uaLabel(uaChoice: Int): String = when (uaChoice) {
    0 -> "默认"
    -1 -> "Android (手机)"
    -2 -> "Android (平板)"
    -3 -> "Windows (Chrome)"
    -4 -> "Windows (IE 11)"
    -5 -> "macOS"
    -6 -> "iPhone"
    -7 -> "iPad"
    -8 -> "塞班 (Symbian)"
    -999 -> "自定义"
    else -> "默认"
}

fun permLabel(state: Int): String = when (state) {
    1 -> "允许"
    2 -> "已禁止"
    3 -> "优先询问"
    else -> "默认"
}

class SiteConfigStore(private val context: Context, val prefs: Prefs) {
    private val sp: SharedPreferences =
        context.applicationContext.getSharedPreferences("vela_sites", Context.MODE_PRIVATE)

    private fun read(): JSONObject = try {
        JSONObject(sp.getString("sites", "{}") ?: "{}")
    } catch (_: Exception) {
        JSONObject()
    }

    private fun write(all: JSONObject, bump: Boolean = true) {
        val e = sp.edit().putString("sites", all.toString())
        if (bump) e.putInt("revision", sp.getInt("revision", 0) + 1)
        e.apply()
    }

    /** Monotonic counter used by the browser shell to notice edits made in another Activity. */
    fun revision(): Int = sp.getInt("revision", 0)

    fun bumpRevision() {
        sp.edit().putInt("revision", sp.getInt("revision", 0) + 1).apply()
    }

    @Synchronized
    fun get(host: String): SiteConfig? {
        val h = SiteConfig.normalizeHost(host)
        if (h.isEmpty()) return null
        val o = read().optJSONObject(h) ?: return null
        return SiteConfig.parse(o)
    }

    @Synchronized
    fun all(): Map<String, SiteConfig> {
        val out = LinkedHashMap<String, SiteConfig>()
        val o = read()
        val keys = o.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            SiteConfig.parse(o.optJSONObject(k))?.let { out[k] = it }
        }
        return out
    }

    @Synchronized
    fun hosts(): List<String> = all().keys.sorted()

    @Synchronized
    fun put(host: String, config: SiteConfig?, bump: Boolean = true) {
        val h = SiteConfig.normalizeHost(host)
        if (h.isEmpty()) return
        val all = read()
        if (config == null || config.isEmpty()) all.remove(h) else all.put(h, SiteConfig.encode(config))
        write(all, bump)
    }

    @Synchronized
    fun update(host: String, block: (SiteConfig) -> Unit): SiteConfig? {
        val h = SiteConfig.normalizeHost(host)
        if (h.isEmpty()) return null
        val c = get(h) ?: SiteConfig()
        block(c)
        put(h, c)
        return c
    }

    @Synchronized
    fun remove(host: String) {
        val h = SiteConfig.normalizeHost(host)
        if (h.isEmpty()) return
        val all = read()
        if (all.remove(h) != null) write(all)
    }

    @Synchronized
    fun clearAll() {
        val all = read()
        if (all.length() == 0) return
        all.keys().asSequence().toList().forEach { all.remove(it) }
        write(all)
    }

    @Synchronized
    fun rename(oldHost: String, newHost: String): Boolean {
        val old = SiteConfig.normalizeHost(oldHost)
        val new = SiteConfig.normalizeHost(newHost)
        if (old.isEmpty() || new.isEmpty() || old == new) return false
        val all = read()
        if (all.has(new)) return false
        val value = all.optJSONObject(old) ?: return false
        all.remove(old)
        all.put(new, value)
        write(all)
        return true
    }

    // ------------------------------------------------------------------ effective values
        
    // AdBlocker and the permission/time-shift helpers.  Only an *enabled* site config takes

    private fun active(host: String): SiteConfig? = get(host)?.takeIf { it.isEnabled() }

    fun effectiveDesktop(host: String): Boolean =
        active(host)?.takeIf { it.override(SiteConfig.DESKTOP) }?.flagValue(SiteConfig.DESKTOP) ?: prefs.desktopDefault

    fun effectiveJs(host: String): Boolean =
        active(host)?.takeIf { it.override(SiteConfig.JAVASCRIPT) }?.flagValue(SiteConfig.JAVASCRIPT) ?: prefs.jsEnabled

    fun effectiveAdblock(host: String): Boolean =
        active(host)?.takeIf { it.override(SiteConfig.ADBLOCK) }?.flagValue(SiteConfig.ADBLOCK) ?: prefs.adblockEnabled

    fun effectiveImages(host: String, onWifi: Boolean = true): Boolean {
        val c = active(host)
        if (c != null && c.override(SiteConfig.IMAGES)) return c.flagValue(SiteConfig.IMAGES)
        val globalAllowed = prefs.imagesEnabled
        val wifiOnly = prefs.hideImagesOnlyWifi
        return globalAllowed && (!wifiOnly || onWifi)
    }

    fun effectiveLayoutZoom(host: String): Int = active(host)?.layoutZoom ?: 100

    fun effectiveTextZoom(host: String): Int =
        (active(host)?.textZoom(prefs.textZoom) ?: prefs.textZoom).coerceIn(50, 200)

    fun effectiveNight(host: String): Boolean? = get(host)?.night?.let { it == 1 }

    private fun globalUa(systemUa: String): String {
        if (prefs.desktopDefault) return UaPresets.byId(UaPresets.WINDOWS_CHROME_ID).ua
        val preset = prefs.uaPreset
        if (preset < 0) return prefs.customUa.trim().takeIf { it.isNotEmpty() } ?: systemUa
        if (preset > 0) {
            val p = UaPresets.byId(preset)
            if (p.ua.isNotEmpty()) return p.ua
        }
        return systemUa
    }

    fun effectiveUa(host: String, systemUa: String): String {
        val c = active(host)
        if (c == null) return globalUa(systemUa)
        val desktop = if (c.override(SiteConfig.DESKTOP)) c.flagValue(SiteConfig.DESKTOP) else prefs.desktopDefault
        return when (c.uaChoice) {
            SiteConfig.DEFAULT_UA ->
                if (desktop) UaPresets.byId(UaPresets.WINDOWS_CHROME_ID).ua else globalUa(systemUa)
            SiteConfig.CUSTOM_UA -> c.customUa?.trim()?.takeIf { it.isNotEmpty() } ?: systemUa
            0 -> systemUa
            else -> {
                val preset = UaPresets.LIST.firstOrNull { it.id == -c.uaChoice && it.id > 0 }
                preset?.ua ?: systemUa
            }
        }
    }

    private fun tri(host: String, enableBit: Int, askBit: Int, globalAsk: Boolean): Int {
        val c = active(host)
        if (c != null) {
            val state = c.permissionState(enableBit, askBit)
            if (state != 0) return state
        }
        return if (globalAsk) 3 else 2
    }

    private fun triPolicy(host: String, enableBit: Int, askBit: Int, globalState: Int): Int {
        val c = active(host)
        if (c != null) {
            val state = c.permissionState(enableBit, askBit)
            if (state != 0) return state
        }
        return globalState
    }

    /** 1 allow, 2 block, 3 ask first. Global default: On = ask first, Off = disabled. */
    fun effectiveMicrophone(host: String): Int =
        tri(host, SiteConfig.MICROPHONE, SiteConfig.MICROPHONE_ASK, prefs.microphoneAskFirst)

    fun effectiveCamera(host: String): Int =
        tri(host, SiteConfig.CAMERA, SiteConfig.CAMERA_ASK, prefs.cameraAskFirst)

    fun effectiveLocation(host: String): Int =
        tri(host, SiteConfig.LOCATION, SiteConfig.LOCATION_ASK, prefs.locationAskFirst)

    fun effectiveClipboard(host: String): Int =
        triPolicy(host, SiteConfig.CLIPBOARD, SiteConfig.CLIPBOARD_ASK, prefs.clipboardPolicy)

    fun effectiveOpenApp(host: String): Int =
        triPolicy(host, SiteConfig.OPEN_APP, SiteConfig.OPEN_APP_ASK, prefs.openAppPolicy)

    fun effectiveRedirectAsk(host: String): Boolean {
        val c = active(host)
        if (c != null && c.override(SiteConfig.PAGE_REDIRECT)) return c.flagValue(SiteConfig.PAGE_REDIRECT)
        return prefs.redirectAskFirst
    }

    fun effectiveSmartBack(host: String): Boolean {
        val c = active(host)
        if (c != null && c.override(SiteConfig.SMART_BACK)) return c.flagValue(SiteConfig.SMART_BACK)
        return prefs.smartBack
    }
}
