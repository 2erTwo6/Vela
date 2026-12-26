package com.vela.browser.navigation

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.vela.browser.*
import com.vela.browser.data.SearchEngine
import com.vela.browser.data.SearchEngines
import com.vela.browser.data.Suggestions
import com.vela.browser.data.UrlTools
import com.vela.browser.ui.AppInterpolators

enum class UrlSuggestionKind { SEARCH, HISTORY, BOOKMARK, FAVORITE }

data class UrlSuggestion(
    val title: String,
    val subtitle: String? = null,
    val submitValue: String = title,
    val fillValue: String = title,
    val kind: UrlSuggestionKind = UrlSuggestionKind.SEARCH
)

@SuppressLint("ViewConstructor")
class UrlInputOverlay(
    context: Context,
    private val listener: Listener
) : FrameLayout(context) {
    interface Listener {
        fun onUrlInputTextChanged(text: String)
        fun onUrlInputSubmit(text: String)
        fun onUrlInputDismiss()
        fun onUrlInputEngineRequested()
    }

    private val palette = context.palette()
    private val dark = palette.dark
    private val panelColor = if (dark) 0xFF121212.toInt() else Color.WHITE
    private val primaryColor = if (dark) 0xFFDEDEDE.toInt() else 0xDE000000.toInt()
    private val secondaryColor = if (dark) 0xFFAAAAAA.toInt() else 0x8A000000.toInt()
    private val iconColor = if (dark) 0xFFBCBCBC.toInt() else 0xFF232323.toInt()

    private lateinit var panel: PanelLayout
    private lateinit var input: EditText
    private lateinit var multiInput: EditText
    private lateinit var inputScroll: HorizontalScrollView
    private lateinit var clearButton: ImageView
    private lateinit var expandButton: ImageView
    private lateinit var engineLabel: TextView
    private lateinit var suggestionScroll: ScrollView
    private lateinit var suggestionList: LinearLayout

    private var suppressText = false
    private var expanded = false
    private var fadeGeneration = 0
    private var engineLabelGeneration = 0
    private var panelHeightAnimator: ValueAnimator? = null

    val isShowing: Boolean get() = visibility == View.VISIBLE

    init {
        visibility = View.GONE
        setBackgroundColor(0x40808080.toInt())
        isClickable = true
        setOnClickListener { listener.onUrlInputDismiss() }
        if (Build.VERSION.SDK_INT >= 30) {
            setOnApplyWindowInsetsListener { _, insets ->
                val i = insets.getInsets(
                    WindowInsets.Type.systemBars() or
                        WindowInsets.Type.displayCutout() or
                        WindowInsets.Type.ime()
                )
                setPadding(i.left, i.top, i.right, i.bottom)
                insets
            }
        }
        buildContent()
    }

    private fun buildContent() {
        panel = PanelLayout(context).apply {
            orientation = LinearLayout.VERTICAL
                        
            // from url-input-typed.png: top edge at y=45, left edge reaches x=0 at y≈64 (30px=16dp).
            background = AppPanelDrawable(panelColor, context.dp(16).toFloat())
            clipToOutline = true
            isClickable = true
        }

        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val engineButton = iconButton(R.drawable.ic_ui_site_info, "搜索引擎")
        engineButton.setOnClickListener { listener.onUrlInputEngineRequested() }
        header.addView(engineButton, LinearLayout.LayoutParams(context.dp(48), context.dp(48)))

        engineLabel = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setTextColor(primaryColor)
            gravity = Gravity.CENTER_VERTICAL
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
            setPadding(context.dp(4), 0, context.dp(4), 0)
            visibility = View.GONE
        }
        header.addView(engineLabel, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT))

        input = buildTextInput(multiLine = false)
        multiInput = buildTextInput(multiLine = true).apply {
            setPadding(context.dp(16), context.dp(6), context.dp(16), context.dp(16))
            gravity = Gravity.TOP or Gravity.START
            setLineSpacing(0f, 1.2f)
            visibility = View.GONE
        }

        inputScroll = HorizontalScrollView(context).apply {
            isFillViewport = true
            isHorizontalScrollBarEnabled = false
            isHorizontalFadingEdgeEnabled = true
            setFadingEdgeLength(context.dp(12))
            addView(input, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        header.addView(inputScroll, LinearLayout.LayoutParams(0, context.dp(48), 1f))

        clearButton = iconButton(R.drawable.ic_ui_close_x, "清空文本")
        clearButton.setOnClickListener { clearActiveInput() }
        header.addView(clearButton, LinearLayout.LayoutParams(context.dp(48), context.dp(48)))

        expandButton = iconButton(R.drawable.ic_ui_expand_text, "展开文本")
        expandButton.setOnClickListener { toggleExpanded() }
        header.addView(expandButton, LinearLayout.LayoutParams(context.dp(48), context.dp(48)))

        val goButton = iconButton(R.drawable.ic_ui_forward, "搜索")
        goButton.setOnClickListener { submit(activeInput().text.toString()) }
        header.addView(goButton, LinearLayout.LayoutParams(context.dp(48), context.dp(48)))

        suggestionList = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        suggestionScroll = ScrollView(context).apply {
            isFillViewport = false
            isVerticalScrollBarEnabled = true
            scrollBarSize = context.dp(3)
            isVerticalFadingEdgeEnabled = true
            setFadingEdgeLength(context.dp(32))
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            addView(suggestionList, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }

        panel.addView(header, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, context.dp(48)))
        panel.addView(suggestionScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        panel.addView(multiInput, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        addView(panel, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP))
    }

    private fun buildTextInput(multiLine: Boolean): EditText = EditText(context).apply {
        background = null
        setTextColor(primaryColor)
        setHintTextColor(primaryColor)
        hint = "搜索"
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
        if (multiLine) {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_ACTION_GO or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            isSingleLine = false
        } else {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_ACTION_GO or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            isSingleLine = true
            setSelectAllOnFocus(true)
            gravity = Gravity.CENTER_VERTICAL
            setPadding(context.dp(4), 0, context.dp(4), 0)
        }
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (suppressText) return
                updateClearVisibility()
                if (!multiLine) listener.onUrlInputTextChanged(s?.toString().orEmpty())
            }
        })
        setOnEditorActionListener { _, actionId, event -> handleEditorAction(this, actionId, event) }
    }

    private fun handleEditorAction(edit: EditText, actionId: Int, event: KeyEvent?): Boolean {
        if (event != null) {
                        
            if (event.action == KeyEvent.ACTION_UP) submit(edit.text.toString())
            return true
        }
        return when (actionId) {
            EditorInfo.IME_ACTION_GO, EditorInfo.IME_ACTION_SEARCH, EditorInfo.IME_ACTION_DONE,
            EditorInfo.IME_ACTION_SEND -> {
                submit(edit.text.toString())
                true
            }
            else -> false
        }
    }

    private fun iconButton(iconRes: Int, description: String): ImageView = ImageView(context).apply {
        setImageResource(iconRes)
        setColorFilter(iconColor)
        setPadding(context.dp(13), context.dp(13), context.dp(13), context.dp(13))
        scaleType = ImageView.ScaleType.FIT_CENTER
        isClickable = true
        isFocusable = true
        foreground = context.ripple(true)
        contentDescription = description
    }

    private fun activeInput(): EditText = if (expanded) multiInput else input

    private fun updateClearVisibility() {
        if (!::clearButton.isInitialized) return
        clearButton.visibility = if (activeInput().text.isNullOrEmpty()) View.GONE else View.VISIBLE
    }

    private fun clearActiveInput() {
        val target = activeInput()
        val wasExpanded = expanded
        target.setText("")
        updateClearVisibility()
        if (wasExpanded) {
                        
            // also drops the visible suggestion list immediately.
            suggestionList.removeAllViews()
        }
        target.requestFocus()
    }

    private fun submit(text: String) {
        val query = text.trim()
        if (query.isEmpty()) return
        listener.onUrlInputSubmit(query)
    }

    private fun fillSuggestion(item: UrlSuggestion) {
        val target = activeInput()
        val value = item.fillValue
        target.setText(value)
        target.setSelection(target.text.length)
        target.requestFocus()
        updateClearVisibility()
    }

    private fun toggleExpanded() {
        val enter = !expanded
        val source = activeInput()
        val text = source.text.toString()
        val start = source.selectionStart.coerceAtLeast(0).coerceAtMost(text.length)
        val end = source.selectionEnd.coerceAtLeast(0).coerceAtMost(text.length)
        val from = if (panel.height > 0) panel.height else panel.measuredHeight
        val available = availablePanelHeight()

        cancelPanelHeightAnimation()
        expanded = enter
        suppressText = true
        if (enter) {
                        
            // (it keeps the 48dp header slot), panel bounds expand to the full available height.
            multiInput.setText(text)
            multiInput.alpha = 0f
            inputScroll.visibility = View.INVISIBLE
            suggestionScroll.visibility = View.GONE
            multiInput.visibility = View.VISIBLE
            panel.fillHeight = false
            panel.explicitHeight = from
            panel.requestLayout()
            panel.post {
                if (!expanded || !isShowing) return@post
                animatePanelHeight(from, available, AppMotion.CHANGE_BOUNDS_EXPAND_MS) {
                    panel.fillHeight = true
                    panel.explicitHeight = -1
                    panel.requestLayout()
                }
            }
            multiInput.animate().alpha(1f).setDuration(150L).start()
            expandButton.setImageResource(R.drawable.ic_ui_collapse_text)
            expandButton.contentDescription = "收起文本"
            multiInput.requestFocus()
            multiInput.setSelection(start, end)
        } else {

            input.setText(text)
            inputScroll.visibility = View.VISIBLE
            suggestionScroll.visibility = View.VISIBLE
            multiInput.visibility = View.GONE
            panel.fillHeight = false
            expandButton.setImageResource(R.drawable.ic_ui_expand_text)
            expandButton.contentDescription = "展开文本"
            val target = measureNaturalPanelHeight()
            panel.explicitHeight = from
            panel.requestLayout()
            panel.post {
                if (expanded || !isShowing) return@post
                animatePanelHeight(from, target, AppMotion.CHANGE_BOUNDS_COLLAPSE_MS) {
                    panel.explicitHeight = -1
                    panel.requestLayout()
                }
            }
            input.alpha = 0f
            input.animate().alpha(1f).setDuration(150L).start()
            input.requestFocus()
            input.setSelection(start, end)
        }
        suppressText = false
        updateClearVisibility()
        activeInput().post {
            if (!isShowing) return@post
            val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.showSoftInput(activeInput(), InputMethodManager.SHOW_IMPLICIT)
        }
        if (!enter) listener.onUrlInputTextChanged(text)
    }

    /** Usable panel height inside this overlay's system-bar/IME padding. */
    private fun availablePanelHeight(): Int {
        val h = height - paddingTop - paddingBottom
        return if (h > 0) h else resources.displayMetrics.heightPixels - dp(144)
    }

    /**
     * Natural wrap-content height for the collapsed panel (header 48dp + suggestion list up to
     * the available height - 72dp, same cap as PanelLayout).  Called while the panel is still
     * attached, so a synchronous measure is safe and does not change the laid-out bounds.
     */
    private fun measureNaturalPanelHeight(): Int {
        val available = availablePanelHeight()
        val widthPx = if (panel.width > 0) panel.width else width - paddingLeft - paddingRight
        if (widthPx <= 0) return dp(48)
        val savedExplicit = panel.explicitHeight
        val savedFill = panel.fillHeight
        panel.explicitHeight = -1
        panel.fillHeight = false
        panel.measure(
            View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(available, View.MeasureSpec.AT_MOST)
        )
        val measured = panel.measuredHeight.coerceIn(dp(48), available)
        panel.explicitHeight = savedExplicit
        panel.fillHeight = savedFill
        return measured
    }

    private fun cancelPanelHeightAnimation() {
        panelHeightAnimator?.let {
            it.removeAllListeners()
            it.cancel()
        }
        panelHeightAnimator = null
    }

    private fun animatePanelHeight(from: Int, to: Int, duration: Long, releaseTo: () -> Unit) {
        if (from == to) {
            releaseTo()
            return
        }
        val animator = ValueAnimator.ofInt(from, to)
        animator.duration = duration
        animator.interpolator = AppInterpolators.Standard
        animator.addUpdateListener { a ->
            panel.explicitHeight = a.animatedValue as Int
            panel.requestLayout()
        }
        animator.addListener(object : AnimatorListenerAdapter() {
            private var canceled = false
            override fun onAnimationCancel(animation: Animator) { canceled = true }
            override fun onAnimationEnd(animation: Animator) {
                if (panelHeightAnimator === animation) panelHeightAnimator = null
                if (!canceled) releaseTo()
            }
        })
        panelHeightAnimator = animator
        animator.start()
    }

    private fun dp(v: Int): Int = context.dp(v)

    fun show(initialText: String, selectAll: Boolean) {
        cancelPanelHeightAnimation()
        expanded = false
        panel.fillHeight = false
        panel.explicitHeight = -1
        panel.requestLayout()
        input.alpha = 1f
        multiInput.alpha = 1f
        inputScroll.visibility = View.VISIBLE
        suggestionScroll.visibility = View.VISIBLE
        multiInput.visibility = View.GONE
        expandButton.setImageResource(R.drawable.ic_ui_expand_text)
        expandButton.contentDescription = "展开文本"
        suggestionList.removeAllViews()

        suppressText = true
        input.setText(initialText)
        multiInput.setText("")
        suppressText = false

        val generation = ++fadeGeneration
        animate().cancel()
        alpha = 0f
        visibility = View.VISIBLE
        bringToFront()
        requestApplyInsets()
        updateClearVisibility()
        input.requestFocus()
        animate().alpha(1f).setDuration(240L)
            .setInterpolator(AccelerateDecelerateInterpolator())
            .withEndAction { if (generation == fadeGeneration) alpha = 1f }
            .start()
        input.post {
            if (!isShowing) return@post
            if (selectAll) input.setSelection(0, input.text.length) else input.setSelection(input.text.length)
            val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT)
        }
        listener.onUrlInputTextChanged(initialText)
    }

    fun hideOverlay() {
        if (visibility != View.VISIBLE) return
        input.clearFocus()
        multiInput.clearFocus()
                
        val generation = ++fadeGeneration
        animate().cancel()
        animate().alpha(0f).setDuration(240L)
            .setInterpolator(AccelerateDecelerateInterpolator())
            .withEndAction {
                if (generation == fadeGeneration && alpha == 0f) {
                    visibility = View.GONE
                    alpha = 1f
                }
            }
            .start()
    }

    fun currentText(): String = activeInput().text.toString()

    fun setActiveEngine(name: String?) {
        if (name.isNullOrBlank()) {
            val generation = ++engineLabelGeneration
            engineLabel.animate().cancel()
            if (engineLabel.visibility == View.VISIBLE) {
                engineLabel.animate().alpha(0f).setDuration(100L)
                    .withEndAction {
                        if (generation == engineLabelGeneration) {
                            engineLabel.text = ""
                            engineLabel.visibility = View.GONE
                            engineLabel.alpha = 1f
                        }
                    }
                    .start()
            } else {
                engineLabel.text = ""
                engineLabel.visibility = View.GONE
            }
        } else {
            engineLabelGeneration++
            engineLabel.animate().cancel()
            engineLabel.text = name.take(16)
            if (engineLabel.visibility != View.VISIBLE) {
                engineLabel.alpha = 0f
                engineLabel.visibility = View.VISIBLE
                engineLabel.animate().alpha(1f).setDuration(100L).start()
            } else {
                engineLabel.alpha = 1f
            }
        }
    }

    fun setSuggestions(items: List<UrlSuggestion>) {
        if (!isShowing) return
        val wasEmpty = suggestionList.childCount == 0
        val nowEmpty = items.isEmpty()
        val oldHeight = if (panel.isLaidOut) panel.height else 0
        suggestionList.removeAllViews()
        for (item in items) {
            val row = buildSuggestionRow(item)
            row.alpha = 0f
            suggestionList.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            row.animate().alpha(1f).setDuration(100L).start()
        }
        suggestionScroll.scrollTo(0, 0)

        // state is a 48dp header and the typed state grows because the suggestion RecyclerView
        // gains items, which is what drives this bounds transition.  Only animate the
        // empty <-> non-empty boundary so ordinary per-keystroke list refreshes stay instant.
        if (!expanded && panel.isLaidOut && oldHeight > 0 && wasEmpty != nowEmpty) {
            val target = measureNaturalPanelHeight()
            if (target != oldHeight) {
                cancelPanelHeightAnimation()
                panel.explicitHeight = oldHeight
                panel.requestLayout()
                val grow = !nowEmpty
                animatePanelHeight(
                    from = oldHeight,
                    to = target,
                    duration = if (grow) AppMotion.CHANGE_BOUNDS_EXPAND_MS else AppMotion.CHANGE_BOUNDS_COLLAPSE_MS,
                    releaseTo = { panel.explicitHeight = -1; panel.requestLayout() }
                )
            }
        }
    }

    private fun suggestionIcon(kind: UrlSuggestionKind): Int = when (kind) {
        UrlSuggestionKind.SEARCH -> R.drawable.ic_ui_site_info       
        UrlSuggestionKind.HISTORY -> R.drawable.ic_ui_menu_history   
        UrlSuggestionKind.BOOKMARK -> R.drawable.ic_ui_menu_bookmark 
        UrlSuggestionKind.FAVORITE -> R.drawable.ic_ui_suggestion_favorite 
    }

    private fun buildSuggestionRow(item: UrlSuggestion): LinearLayout {
        // Layout y: horizontal, center_vertical, 4dp top/bottom padding, ripple background.
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, context.dp(4), 0, context.dp(4))
            isClickable = true
            isFocusable = true
            background = context.ripple(false)
            setOnClickListener { listener.onUrlInputSubmit(item.submitValue) }
        }

        val icon = ImageView(context).apply {
            setImageResource(suggestionIcon(item.kind))
            setColorFilter(iconColor)
            if (item.kind != UrlSuggestionKind.SEARCH) SiteIcons.bind(this, item.submitValue)
            setPadding(context.dp(13), context.dp(13), context.dp(13), context.dp(13))
            scaleType = ImageView.ScaleType.FIT_CENTER
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        row.addView(icon, LinearLayout.LayoutParams(context.dp(48), context.dp(48)))

        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val title = TextView(context).apply {
            text = item.title
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(primaryColor)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        column.addView(title, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        if (!item.subtitle.isNullOrEmpty()) {
            val subtitle = TextView(context).apply {
                text = item.subtitle
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                setTextColor(secondaryColor)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            column.addView(subtitle, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        row.addView(column, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        val fill = ImageView(context).apply {
            setImageResource(R.drawable.ic_ui_fill_url)
            setColorFilter(iconColor)
            setPadding(context.dp(13), context.dp(13), context.dp(13), context.dp(13))
            scaleType = ImageView.ScaleType.FIT_CENTER
            isClickable = true
            isFocusable = true
            foreground = context.ripple(true)
            contentDescription = "填入文本"
            setOnClickListener { fillSuggestion(item) }
        }
        row.addView(fill, LinearLayout.LayoutParams(context.dp(48), context.dp(48)))
        return row
    }

    private inner class PanelLayout(context: Context) : LinearLayout(context) {
        var fillHeight: Boolean = false
         
        var explicitHeight: Int = -1

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val size = MeasureSpec.getSize(heightMeasureSpec)
            if (fillHeight) {
                super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(size, MeasureSpec.EXACTLY))
            } else if (explicitHeight >= 0) {
                val h = explicitHeight.coerceIn(context.dp(48), size)
                super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY))
            } else {
                val cap = Math.min(size, Math.max(context.dp(48), size - context.dp(72)))
                super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(cap, MeasureSpec.AT_MOST))
            }
        }
    }
}

/**
 * Owns the address-bar overlay, its editing state and local/remote suggestion pipeline.
 */
class SuggestionController(private val activity: MainActivity) {

    private lateinit var urlOverlay: UrlInputOverlay
    var editing: Boolean = false
        private set
    private var inputEngine: SearchEngine? = null

    private val ui = Handler(Looper.getMainLooper())
    private var suggestSeq = 0
    private var lastSuggestText = ""
    private var suggestRunnable: Runnable? = null

    fun buildOverlay(contentParent: ViewGroup) {
        urlOverlay = UrlInputOverlay(activity, object : UrlInputOverlay.Listener {
            override fun onUrlInputTextChanged(text: String) {
                if (editing) scheduleAddressSuggestions(text)
            }

            override fun onUrlInputSubmit(text: String) {
                onOverlaySubmit(text)
            }

            override fun onUrlInputDismiss() {
                endEditing()
            }

            override fun onUrlInputEngineRequested() {
                chooseInputEngine()
            }
        })
        contentParent.addView(urlOverlay, android.widget.FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ))
        urlOverlay.requestApplyInsets()
    }

    fun startEditing() {
        val tab = activity.current ?: return
        if (tab.isHome) openUrlInput("", selectAll = false)
        else openUrlInput(tab.url, selectAll = true)
    }

    fun openUrlInput(initialText: String, selectAll: Boolean) {
        if (!::urlOverlay.isInitialized) return
        if (editing) return
        activity.privacyPolicy.dismissSiteInfo()
        editing = true
        inputEngine = null
        urlOverlay.setActiveEngine(null)
        urlOverlay.show(initialText, selectAll)
    }

    private fun onOverlaySubmit(text: String) {
        val query = text.trim()
        if (query.isEmpty()) return
        val engine = inputEngine
        endEditing()
        activity.navigation.openInput(query, engine)
    }

    private fun chooseInputEngine() {
        val currentEngine = inputEngine ?: activity.navigation.currentSearchEngine()
        val engines = SearchEngines.ALL
        val checked = engines.indexOfFirst { it.id == currentEngine.id }.coerceAtLeast(0)
        activity.pickSheet("搜索引擎", engines.map { it.name to null }, current = checked) { which ->
            val picked = engines.getOrNull(which) ?: return@pickSheet
            inputEngine = picked
            urlOverlay.setActiveEngine(picked.name)
            scheduleAddressSuggestions(urlOverlay.currentText())
        }
    }

    fun cancelEditingState() {
        editing = false
        inputEngine = null
        suggestRunnable?.let { ui.removeCallbacks(it) }
        suggestRunnable = null
        suggestSeq++
        if (::urlOverlay.isInitialized) urlOverlay.hideOverlay()
        activity.hideKeyboard()
    }

    fun endEditing() {
        cancelEditingState()
        activity.updateChrome()
    }

    private fun scheduleAddressSuggestions(text: String) {
        suggestRunnable?.let { ui.removeCallbacks(it) }
        val st = text.trim()
        suggestSeq++
        val local = initialAddressSuggestions(st)
        urlOverlay.setSuggestions(local)
        if (!activity.prefs.searchSuggestions || st.isEmpty() || st.contains(' ') || UrlTools.looksLikeUrl(st)) return
        val engine = inputEngine ?: activity.navigation.currentSearchEngine()
        if (engine.suggestUrl.isBlank()) return
        val mySeq = suggestSeq
        lastSuggestText = st
        val run = Runnable {
            Suggestions.fetch(engine, st, mySeq) { seq, list ->
                if (!editing || seq != suggestSeq || lastSuggestText != st) return@fetch
                if (list.isEmpty()) return@fetch
                val items = local + list.map {
                    UrlSuggestion(title = it, subtitle = null, submitValue = it, fillValue = it, kind = UrlSuggestionKind.SEARCH)
                }
                urlOverlay.setSuggestions(items.distinctBy { it.title + "|" + it.submitValue + "|" + it.kind })
            }
        }
        suggestRunnable = run
        ui.postDelayed(run, 200)
    }

    private fun initialAddressSuggestions(text: String): List<UrlSuggestion> {
        val out = mutableListOf<UrlSuggestion>()
        val q = text.trim().lowercase()
        if (q.isEmpty()) {
            // The empty-address-bar panel has no recent-search/favorite rows pre-populated.
            return out
        } else {
            if (!activity.prefs.incognito && activity.current?.incognito != true) {
                for (h in activity.prefs.searchHistory) {
                    if (h.lowercase().contains(q)) {
                        out.add(UrlSuggestion(title = h, subtitle = null, submitValue = h, fillValue = h, kind = UrlSuggestionKind.HISTORY))
                    }
                }
            }
            for (b in activity.library.bookmarks) {
                if (b.title.lowercase().contains(q) || b.url.lowercase().contains(q)) {
                    val title = b.title.ifBlank { UrlTools.displayName("", b.url) }.ifBlank { b.url }
                    out.add(UrlSuggestion(title = title, subtitle = b.url, submitValue = b.url, fillValue = title, kind = UrlSuggestionKind.BOOKMARK))
                }
                if (out.size >= 8) break
            }
            if (out.size < 8) {
                for (f in activity.library.favorites()) {
                    if (f.title.lowercase().contains(q) || f.url.lowercase().contains(q)) {
                        val title = f.title.ifBlank { UrlTools.displayName("", f.url) }.ifBlank { f.url }
                        if (out.none { it.kind == UrlSuggestionKind.BOOKMARK && it.submitValue == f.url }) {
                            out.add(UrlSuggestion(title = title, subtitle = f.url, submitValue = f.url, fillValue = title, kind = UrlSuggestionKind.FAVORITE))
                        }
                    }
                    if (out.size >= 8) break
                }
            }
        }
        return out.take(8)
    }

    fun cancelPending() {
        suggestRunnable?.let { ui.removeCallbacks(it) }
        suggestRunnable = null
    }
}
