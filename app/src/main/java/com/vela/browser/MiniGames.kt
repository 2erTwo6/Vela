package com.vela.browser

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.view.Gravity
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction
import android.view.MotionEvent
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.LinearLayout.LayoutParams
import android.widget.TextView
import kotlin.math.abs

internal enum class MiniGame(val title: String, val size: Int, val hint: String) {
    MINES("扫雷", MineBoard.SIZE, "点击翻格，长按插旗或取消标记"),
    MERGE("2048", MergeBoard.SIZE, "上下左右滑动，合并相同的数字")
}

internal fun Activity.showGame(game: MiniGame) {
    val (dialog, root, pal) = buildAppDialog()
    dialog.setCanceledOnTouchOutside(false)
    val width = minOf(dp(424), resources.displayMetrics.widthPixels - dp(24))
    dialog.window?.setLayout(width, WRAP_CONTENT)
    root.setPadding(dp(14), 0, dp(14), dp(10))
    val ink = if (pal.dark) 0xffa8cbff.toInt() else 0xff245aa5.toInt()
    fun label(value: String, size: Float, color: Int = pal.text) = TextView(this).apply {
        text = value
        textSize = size
        setTextColor(color)
        gravity = Gravity.CENTER
        typeface = Typeface.DEFAULT_BOLD
        includeFontPadding = false
    }
    val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
    root.addView(header, MATCH_PARENT, dp(42))
    header.addView(label(game.title, 21f).apply { gravity = Gravity.CENTER_VERTICAL }, LayoutParams(0, MATCH_PARENT, 1f))
    val status = label("", 15f, ink)
    header.addView(status)
    val hint = label(game.hint, 13f, pal.muted).apply {
        typeface = Typeface.DEFAULT
        setPadding(0, dp(4), 0, dp(14))
    }
    root.addView(hint)
    val size = game.size
    val gap = dp(if (size == MineBoard.SIZE) 2 else 3)
    val grid = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = roundBg(pal.surface2, dp(18))
        setPadding(gap * 2, gap * 2, gap * 2, gap * 2)
    }
    val cells = List(size * size) {
        label("", if (game == MiniGame.MINES) 16f else 28f).apply {
            maxLines = 1
            setAutoSizeTextTypeUniformWithConfiguration(9, if (game == MiniGame.MINES) 17 else 30, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
        }
    }
    cells.chunked(size).forEach { line ->
        val row = LinearLayout(this)
        grid.addView(row, LayoutParams(MATCH_PARENT, 0, 1f))
        line.forEach { cell ->
            row.addView(cell, LayoutParams(0, MATCH_PARENT, 1f).apply { setMargins(gap, gap, gap, gap) })
        }
    }
    val board = object : android.widget.FrameLayout(this) {
        var move: ((Boolean, Boolean) -> Unit)? = null
        private var x = 0f
        private var y = 0f

        override fun dispatchTouchEvent(event: MotionEvent): Boolean {
            val swipe = move ?: return super.dispatchTouchEvent(event)
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> { x = event.x; y = event.y }
                MotionEvent.ACTION_UP -> {
                    val dx = event.x - x
                    val dy = event.y - y
                    val vertical = abs(dy) > abs(dx)
                    val distance = if (vertical) dy else dx
                    if (abs(distance) >= dp(18)) swipe(vertical, distance > 0)
                }
            }
            return true
        }

        override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
            super.onInitializeAccessibilityNodeInfo(info)
            if (move == null) return
            info.addAction(AccessibilityAction.ACTION_SCROLL_LEFT)
            info.addAction(AccessibilityAction.ACTION_SCROLL_RIGHT)
            info.addAction(AccessibilityAction.ACTION_SCROLL_UP)
            info.addAction(AccessibilityAction.ACTION_SCROLL_DOWN)
        }

        override fun performAccessibilityAction(action: Int, arguments: android.os.Bundle?): Boolean {
            val swipe = move ?: return super.performAccessibilityAction(action, arguments)
            when (action) {
                AccessibilityAction.ACTION_SCROLL_LEFT.id -> swipe(false, false)
                AccessibilityAction.ACTION_SCROLL_RIGHT.id -> swipe(false, true)
                AccessibilityAction.ACTION_SCROLL_UP.id -> swipe(true, false)
                AccessibilityAction.ACTION_SCROLL_DOWN.id -> swipe(true, true)
                else -> return super.performAccessibilityAction(action, arguments)
            }
            return true
        }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val side = minOf(MeasureSpec.getSize(widthMeasureSpec), MeasureSpec.getSize(heightMeasureSpec))
            val exact = MeasureSpec.makeMeasureSpec(side, MeasureSpec.EXACTLY)
            super.onMeasure(exact, exact)
        }
    }
    board.addView(grid)
    root.addView(board, LayoutParams(MATCH_PARENT, WRAP_CONTENT, 1f).apply { gravity = Gravity.CENTER_HORIZONTAL })

    val restart: () -> Unit
    when (game) {
        MiniGame.MINES -> {
            var field = MineBoard()
            fun draw() {
                status.text = when {
                    field.won -> "全部排雷成功！"
                    field.hit != null -> "踩到雷了"
                    else -> "剩余雷数  ${MineBoard.MINES - field.flags.size}"
                }
                cells.forEachIndexed { i, cell ->
                    val mine = field.finished && i in field.mines
                    val open = i in field.opened
                    val flagged = i in field.flags
                    val count = if (open) field.count(i) else 0
                    cell.text = when {
                        mine -> "✹"
                        flagged -> "⚑"
                        count > 0 -> count.toString()
                        else -> ""
                    }
                    cell.contentDescription = when {
                        mine -> "地雷"
                        flagged -> "已插旗"
                        open -> "周围 ${count} 颗雷"
                        else -> "未翻开"
                    }
                    cell.setTextColor(when {
                        i == field.hit -> Color.WHITE
                        flagged || count >= 3 -> pal.danger
                        count == 2 -> if (pal.dark) 0xff69d9b3.toInt() else 0xff08785a.toInt()
                        else -> ink
                    })
                    cell.background = roundBg(when {
                        i == field.hit -> pal.danger
                        open -> pal.surface
                        else -> if (pal.dark) 0xff354564.toInt() else 0xffdae7fa.toInt()
                    }, dp(7))
                }
            }
            cells.forEachIndexed { i, cell ->
                cell.setOnClickListener { field.open(i); draw() }
                cell.setOnLongClickListener { field.flag(i); draw(); true }
            }
            restart = { field = MineBoard(); draw() }
        }
        MiniGame.MERGE -> {
            var field = MergeBoard()
            val colors = intArrayOf(0xd8edff, 0xaee6df, 0xffdb94, 0xf9ac85, 0xd95751,
                0x9f56ad, 0x6955bb, 0x4066bf, 0x147d94, 0x087961, 0xaf6100)
            fun draw() {
                status.text = getString(R.string.merge_score, field.score)
                board.contentDescription = field.tiles.toList().chunked(size).joinToString("。") { row ->
                    row.joinToString("，") { if (it == 0) "空" else it.toString() }
                }
                hint.text = when {
                    field.stuck -> "没有可移动的数字了，试试再来一局"
                    field.tiles.any { it >= 2048 } -> "已合成 2048！可以继续挑战"
                    else -> game.hint
                }
                cells.forEachIndexed { i, cell ->
                    val value = field.tiles[i]
                    cell.text = if (value == 0) "" else value.toString()
                    val level = Integer.numberOfTrailingZeros(value) - 1
                    val fill = if (value == 0) pal.divider else colors[level.coerceAtMost(colors.lastIndex)] or Color.BLACK
                    cell.background = roundBg(fill, dp(12))
                    cell.setTextColor(if (value <= 16) 0xff203350.toInt() else Color.WHITE)
                }
            }
            board.importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_YES
            board.move = { vertical, reverse ->
                if (field.move(vertical, reverse)) draw()
            }
            restart = { field = MergeBoard(); draw() }
        }
    }
    restart()
    val actions = LinearLayout(this)
    root.addView(actions, LayoutParams(MATCH_PARENT, dp(46)).apply { topMargin = dp(12) })
    fun action(name: String, primary: Boolean, click: () -> Unit) {
        actions.addView(label(name, 15f, if (primary) Color.WHITE else pal.text).apply {
            background = roundBg(if (primary) 0xff3265bc.toInt() else pal.surface2, dp(16))
            foreground = ripple()
            setOnClickListener { click() }
        }, LayoutParams(0, MATCH_PARENT, 1f).apply { setMargins(dp(4), 0, dp(4), 0) })
    }
    action("关闭", false) { dialog.dismiss() }
    action("再来一局", true, restart)
}
