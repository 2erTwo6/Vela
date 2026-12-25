package com.vela.browser

import android.view.KeyEvent

object AppKeyboardShortcuts {
    const val NEW_TAB = 1
    const val NEXT_TAB = 2
    const val PREV_TAB = 3
    const val GO_BACK = 4
    const val GO_FORWARD = 5
    const val CLOSE_TAB = 6
    const val MENU = 7
    const val BOOKMARKS = 8
    const val HISTORY = 9
    const val FIND_IN_PAGE = 10
    const val INPUT_URL = 11
    const val RELOAD = 12
    const val VIEW_SOURCE = 13
    const val ADD_BOOKMARK = 14

    data class Entry(val keys: String, val label: String, val action: Int)

    val ENTRIES: List<Entry> = listOf(
        Entry("Ctrl + t", "新建标签", NEW_TAB),              
        Entry("Ctrl + Tab", "下一个标签", NEXT_TAB),          
        Entry("Ctrl + Shift + Tab", "上一个标签", PREV_TAB),  
        Entry("Alt + ←", "网页后退", GO_BACK),               
        Entry("Alt + →", "网页前进", GO_FORWARD),            
        Entry("Ctrl + w", "关闭标签", CLOSE_TAB),             
        Entry("Alt + f", "菜单", MENU),                      
        Entry("Ctrl + Shift + b", "书签", BOOKMARKS),        
        Entry("Ctrl + h", "历史", HISTORY),                  
        Entry("Ctrl + f", "页内查找", FIND_IN_PAGE),          
        Entry("Ctrl + l", "输入网址", INPUT_URL),             
        Entry("F5 / Ctrl + r", "刷新网页", RELOAD),           
        Entry("Ctrl + u", "源码", VIEW_SOURCE),              
        Entry("Ctrl + d", "添加书签", ADD_BOOKMARK)           
    )

    fun actionFor(event: KeyEvent): Int? {
        val code = event.keyCode
        val ctrl = event.isCtrlPressed
        val alt = event.isAltPressed
        if (alt) {
            when (code) {
                KeyEvent.KEYCODE_DPAD_LEFT -> return GO_BACK
                KeyEvent.KEYCODE_DPAD_RIGHT -> return GO_FORWARD
                KeyEvent.KEYCODE_F -> return MENU
            }
        }
        if (code == KeyEvent.KEYCODE_F5) return RELOAD
        if (code == KeyEvent.KEYCODE_MENU) return MENU
        if (!ctrl) return null
        when (code) {
            KeyEvent.KEYCODE_T -> return NEW_TAB
            KeyEvent.KEYCODE_TAB -> return if (event.isShiftPressed) PREV_TAB else NEXT_TAB
            KeyEvent.KEYCODE_W -> return CLOSE_TAB
            KeyEvent.KEYCODE_B -> if (event.isShiftPressed) return BOOKMARKS
            KeyEvent.KEYCODE_H -> return HISTORY
            KeyEvent.KEYCODE_F -> return FIND_IN_PAGE
            KeyEvent.KEYCODE_L -> return INPUT_URL
            KeyEvent.KEYCODE_R -> return RELOAD
            KeyEvent.KEYCODE_U -> return VIEW_SOURCE
            KeyEvent.KEYCODE_D -> return ADD_BOOKMARK
        }
        return null
    }

    fun isEditingConflict(action: Int): Boolean = when (action) {
        ADD_BOOKMARK, HISTORY, FIND_IN_PAGE, VIEW_SOURCE, CLOSE_TAB -> true
        else -> false
    }
}
