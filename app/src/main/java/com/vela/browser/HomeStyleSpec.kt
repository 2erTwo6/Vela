package com.vela.browser

data class HomeStyleSnapshot(
    val logoInfo: Int = LOGO_DEFAULT,
    val searchInfo: Int = SEARCH_DEFAULT,
    val favInfo: Int = FAV_DEFAULT,
    val customInfo: Int = CUSTOM_DEFAULT,
    val bgInfo: Int = BACKGROUND_DEFAULT,
    val logoChoice: Int = LOGO_CHOICE_DEFAULT,
     
    val logoHtml: String? = null,
    /** Custom CSS appended after the generated stylesheet. */
    val customCss: String? = null,
    /** Local homepage background image path stored in app filesDir. */
    val bgImage: String? = null,
    /** Homepage background colour, -1 = theme default. */
    val bgColor: Int = NO_COLOR
) {
    companion object {
        const val LOGO_DEFAULT = 193766400
        const val SEARCH_DEFAULT = 2490468
        const val FAV_DEFAULT = 1638448
        const val CUSTOM_DEFAULT = 0
        const val BACKGROUND_DEFAULT = 0
        const val LOGO_CHOICE_DEFAULT = 0
        const val NO_COLOR = -1

        const val LOGO_DEFAULT_KIND = 0
        const val LOGO_PICTURE = 1
        const val LOGO_TEXT = 2
        const val LOGO_HTML = 3
        const val LOGO_NONE = 4

        fun bits(raw: Int, shift: Int, width: Int): Int =
            (raw ushr shift) and ((1 shl width) - 1)

        fun withBits(raw: Int, shift: Int, width: Int, value: Int): Int {
            val mask = ((1 shl width) - 1) shl shift
            return (raw and mask.inv()) or ((value shl shift) and mask)
        }
    }

    val logoWidth: Int get() = bits(logoInfo, 0, 7)
    val logoHeight: Int get() = bits(logoInfo, 7, 7)
    val logoRadiusPercent: Int get() = bits(logoInfo, 14, 7)
    val logoFontSize: Int get() = bits(logoInfo, 21, 6)
    val logoBold: Boolean get() = bits(logoInfo, 27, 1) == 1
    val logoItalic: Boolean get() = bits(logoInfo, 28, 1) == 1

    val logoCssWidth: Int get() = logoWidth
    val logoCssHeight: Int get() = if (logoWidth == 0 && logoHeight == 0) 72 else logoHeight
    val logoCssRadius: Int get() = (maxOf(logoCssWidth, logoCssHeight) * logoRadiusPercent) / 200

    val searchRadiusPercent: Int get() = bits(searchInfo, 0, 7)
    val searchOpacityPercent: Int get() = bits(searchInfo, 7, 7)
    val searchStrokeOpacityPercent: Int get() = bits(searchInfo, 14, 7)
    val searchStrokeWidth: Int get() = bits(searchInfo, 21, 3)
    val searchUsingLine: Boolean get() = bits(searchInfo, 24, 1) == 1

    val searchBarAlpha: Float get() = if (searchUsingLine) 0f else searchOpacityPercent / 100f
    val searchBarRadius: Int
        get() = if (searchUsingLine) 0 else ((searchStrokeWidth + 23) * searchRadiusPercent) / 100
    val searchStrokeAlpha: Float get() = searchStrokeOpacityPercent / 100f

    val favRawWidth: Int get() = bits(favInfo, 0, 7)
    val favRawHeight: Int get() = bits(favInfo, 7, 7)
    val favRadiusPercent: Int get() = bits(favInfo, 14, 7)
    val favIconDisabled: Boolean get() = bits(favInfo, 21, 1) == 1
    val favColorDisabled: Boolean get() = bits(favInfo, 22, 1) == 1

    val favWidth: Int
        get() {
            var w = favRawWidth
            var h = favRawHeight
            if (h == 0) h = if (w != 0) w else 48
            if (w == 0) w = h
            return w
        }
    val favHeight: Int
        get() {
            var w = favRawWidth
            var h = favRawHeight
            if (h == 0) h = if (w != 0) w else 48
            if (w == 0) w = h
            return h
        }
    val favRadius: Int get() = (minOf(favWidth, favHeight) * favRadiusPercent) / 200

    val usingBlur: Boolean get() = bits(customInfo, 0, 1) == 1
    val searchHidden: Boolean get() = bits(customInfo, 1, 1) == 1
    val backgroundOpacity: Int get() = bits(customInfo, 2, 7)
    val searchOnHomepage: Boolean get() = bits(customInfo, 9, 1) == 1

    val hasBackground: Boolean get() = !bgImage.isNullOrEmpty() || bgColor != NO_COLOR

    fun isDefault(): Boolean =
        logoInfo == LOGO_DEFAULT && searchInfo == SEARCH_DEFAULT && favInfo == FAV_DEFAULT &&
            customInfo == CUSTOM_DEFAULT && bgInfo == BACKGROUND_DEFAULT &&
            logoChoice == LOGO_CHOICE_DEFAULT && logoHtml.isNullOrEmpty() &&
            customCss.isNullOrEmpty() && bgImage.isNullOrEmpty() && bgColor == NO_COLOR
}
