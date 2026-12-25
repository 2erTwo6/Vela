package com.vela.browser

import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.os.Build
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import com.vela.browser.data.Prefs

data class Palette(
    val dark: Boolean,
    val bg: Int,
    val surface: Int,
    val surface2: Int,
    val text: Int,
    val muted: Int,
    val icon: Int,
    val divider: Int,
    val accent: Int,
    val accentSoft: Int,
    val chip: Int,
    val bar: Int,
    val danger: Int,
    val star: Int,
     
    val sheet: Int = surface,
     
    val dialog: Int = surface,
     
    val onAccent: Int = 0xFFFFFFFF.toInt(),
     
    val dotInactive: Int = 0x40808080,
     
    val dotActive: Int = 0x61000000,
     
    val link: Int = accent,
     
    val linkPressed: Int = accent
)

fun Context.isDarkTheme(): Boolean {
    val mode = Prefs(this).theme
    return when (mode) {
        1 -> false
        2 -> true
        else -> (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    }
}

fun Context.palette(): Palette = if (isDarkTheme()) Palette(
    dark = true,
        
    bg = 0xFF121212.toInt(),                 
    surface = 0xFF1C1B1D.toInt(),            
    surface2 = 0xFF252528.toInt(),           // list/search field fill (derived neutral)
    text = 0xFFDEDEDE.toInt(),               
    muted = 0xFFAAAAAA.toInt(),              
    icon = 0xFFBCBCBC.toInt(),               
    divider = 0x30808080,                    
    accent = 0xFF617AC1.toInt(),             
    accentSoft = 0x29617AC1,
    chip = 0xFF252528.toInt(),
    bar = 0xFF121212.toInt(),
    danger = 0xFFCE696E.toInt(),             
    star = 0xFFFFB300.toInt(),
    sheet = 0xCC121212.toInt(),              
    dialog = 0xFF1C1B1D.toInt(),             
    onAccent = 0xDEFFFFFF.toInt(),           
    dotInactive = 0x40808080,                
    dotActive = 0xFF727272.toInt(),          
    link = 0xFF617AC1.toInt(),               
    linkPressed = 0xFF48598B.toInt()         
) else Palette(
    dark = false,
        
    bg = 0xFFFFFFFF.toInt(),                 
    surface = 0xFFFFFFFF.toInt(),            
    surface2 = 0xFFF2F2F2.toInt(),           // neutral field fill
    text = 0xDE000000.toInt(),               
    muted = 0x8A000000.toInt(),              
    icon = 0xFF232323.toInt(),               
    divider = 0x30808080,                    
    accent = 0xFF6F8DE1.toInt(),             
    accentSoft = 0x1F6F8DE1,
    chip = 0xFFF2F2F2.toInt(),
    bar = 0xFFFFFFFF.toInt(),
    danger = 0xFFB53038.toInt(),             
    star = 0xFFFFB300.toInt(),
    sheet = 0xEBFFFFFF.toInt(),              
    dialog = 0xFFFFFFFF.toInt(),             
    onAccent = 0xFFFFFFFF.toInt(),           
    dotInactive = 0x40808080,                
    dotActive = 0x61000000,                  
    link = 0xFF6F8DE1.toInt(),               
    linkPressed = 0xFF5B73B5.toInt()         
)

/** Configure edge-to-edge/system bar icons for the current palette. Call before setContentView. */
fun Activity.applySystemBars() {
    val pal = palette()
    val window = this.window
    if (Build.VERSION.SDK_INT >= 30) {
        window.setDecorFitsSystemWindows(false)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        val controller = window.decorView.windowInsetsController
        if (controller != null) {
            val light = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            controller.setSystemBarsAppearance(if (pal.dark) 0 else light, light)
            controller.systemBarsBehavior = WindowInsetsController.BEHAVIOR_DEFAULT
        }
    } else {
        window.statusBarColor = pal.bar
        window.navigationBarColor = pal.bar
        @Suppress("DEPRECATION")
        var flags = window.decorView.systemUiVisibility
        @Suppress("DEPRECATION")
        flags = if (pal.dark) {
            flags and View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR.inv() and View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR.inv()
        } else {
            flags or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        }
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = flags
    }
}

/** Pad a root view to stay clear of system bars (and IME when requested). */
fun View.applyInsets(includeIme: Boolean = false) {
    if (Build.VERSION.SDK_INT < 30) return
    setOnApplyWindowInsetsListener { v, insets ->
        var types = WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
        if (includeIme) types = types or WindowInsets.Type.ime()
        val i = insets.getInsets(types)
        v.setPadding(i.left, i.top, i.right, i.bottom)
        insets
    }
    requestApplyInsets()
}
