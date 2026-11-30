package com.itimetable.lab.ui

import android.graphics.Rect
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.*
import androidx.core.widget.doAfterTextChanged
import com.itimetable.lab.R
import com.itimetable.lab.domain.SettingsDestination
import com.itimetable.lab.domain.SettingsSearch

/** The search field stays above the existing dock, or directly above the keyboard. */
internal fun MainActivity.addSettingsSearch(restoreFocus: Boolean = false) {
    if (screen != "settings") return
    val panel = surfacePanel(glassScene, 27).apply { tag = "settings_search_surface" }
    val controls = row().apply { setPadding(dp(14), 0, dp(4), 0) }
    controls.addView(
        ImageView(this).apply {
            setImageResource(R.drawable.ic_search_24)
            imageTintList = android.content.res.ColorStateList.valueOf(ink(0xff61636e.toInt()))
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        },
        LinearLayout.LayoutParams(dp(22), dp(22)).apply { marginEnd = dp(9) },
    )
    val query =
        EditText(this).apply {
            tag = "settings_search"
            contentDescription = tr("搜索设置")
            hint = tr("搜索设置")
            textSize = 16f
            setTextColor(ink(0xff202128.toInt()))
            setHintTextColor(ink(0xff77767f.toInt()))
            background = null
            setPadding(0, 0, 0, 0)
            setSingleLine(true)
            inputType = android.text.InputType.TYPE_CLASS_TEXT
            filters = arrayOf(android.text.InputFilter.LengthFilter(200))
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
            setText(settingsQuery)
            setSelection(text.length)
            setOnFocusChangeListener { _, _ -> updateSettingsSearchInsets() }
            setOnEditorActionListener { _, _, _ ->
                clearFocus()
                hideSettingsKeyboard()
                true
            }
        }
    controls.addView(query, LinearLayout.LayoutParams(0, -1, 1f))
    val clear =
        icon(R.drawable.ic_close_24, "清除搜索") {
                query.setText("")
                query.requestFocus()
            }
            .apply {
                imageTintList = android.content.res.ColorStateList.valueOf(ink(0xff77767f.toInt()))
                setPadding(dp(12), dp(12), dp(12), dp(12))
                visibility = if (settingsQuery.isBlank()) View.INVISIBLE else View.VISIBLE
            }
    controls.addView(clear, LinearLayout.LayoutParams(dp(44), dp(44)))
    panel.addView(controls, FrameLayout.LayoutParams(-1, -1))
    glassScene.chrome.addView(
        panel,
        FrameLayout.LayoutParams(-1, dp(54), Gravity.BOTTOM).apply {
            setMargins(dp(20), 0, dp(20), dp(86))
        },
    )
    query.doAfterTextChanged {
        settingsQuery = it.toString().take(200)
        clear.visibility = if (settingsQuery.isBlank()) View.INVISIBLE else View.VISIBLE
        updateSettingsSearchResults()
    }
    root.isFocusableInTouchMode = true
    if (restoreFocus) query.requestFocus() else root.requestFocus()
    updateSettingsSearchInsets()
}

internal fun MainActivity.updateSettingsSearchInsets() {
    val panel = glassScene.chrome.findViewWithTag<View>("settings_search_surface") ?: return
    val editing = screen == "settings" && keyboardBottomInset > systemBarInsets.bottom
    (panel.layoutParams as FrameLayout.LayoutParams).let {
        val margin = if (editing) keyboardBottomInset - systemBarInsets.bottom + dp(10) else dp(86)
        if (it.bottomMargin != margin) {
            it.bottomMargin = margin
            panel.layoutParams = it
        }
    }
    glassScene.dock.visibility = if (editing || !glassEnabled()) View.GONE else View.VISIBLE
}

internal fun MainActivity.hideSettingsKeyboard() {
    getSystemService(InputMethodManager::class.java)
        .hideSoftInputFromWindow(window.decorView.windowToken, 0)
}

internal fun MainActivity.closeSettingsSearch(): Boolean {
    if (screen != "settings") return false
    val field = glassScene.chrome.findViewWithTag<EditText>("settings_search") ?: return false
    if (field.hasFocus() || keyboardBottomInset > systemBarInsets.bottom) {
        field.clearFocus()
        hideSettingsKeyboard()
        return true
    }
    if (settingsQuery.isNotBlank()) {
        field.setText("")
        return true
    }
    return false
}

internal fun MainActivity.updateSettingsSearchResults() {
    val results = root.findViewWithTag<LinearLayout>("settings_content") ?: return
    results.removeAllViews()
    if (settingsQuery.isBlank()) {
        populateSettings(results)
    } else {
        val matches = SettingsSearch.find(settingsQuery, ::tr)
        results.section(if (matches.isEmpty()) "没有匹配的设置" else "搜索结果")
        if (matches.isEmpty()) {
            results.addView(
                text("试试“主题”“午休”或“小组件”", 14f, 0xff61636e.toInt()).apply {
                    setPadding(dp(16), dp(16), dp(16), dp(20))
                }
            )
        }
        matches.forEach { item ->
            results
                .setting(tr(item.title), tr(item.path)) { openSettingsDestination(item) }
                .apply {
                    tag = "settings_result_${item.id}"
                    minimumHeight = dp(64)
                }
        }
    }
    root.findViewWithTag<ScrollView>("page_scroll")?.scrollTo(0, 0)
    localizeTree(results)
}

private fun MainActivity.openSettingsDestination(item: SettingsDestination) {
    glassScene.chrome.findViewWithTag<EditText>("settings_search")?.clearFocus()
    hideSettingsKeyboard()
    navigate(item.route)
    if (item.anchor.isBlank()) return
    val scroll = root.findViewWithTag<ScrollView>("page_scroll") ?: return
    scroll.post {
        fun find(view: View): TextView? {
            if (view is TextView && view.text.toString() in setOf(tr(item.anchor), tr(item.title)))
                return view
            if (view is ViewGroup)
                for (i in 0 until view.childCount) find(view.getChildAt(i))?.let {
                    return it
                }
            return null
        }
        find(scroll)?.let { target ->
            val area = Rect(0, 0, target.width, target.height)
            scroll.offsetDescendantRectToMyCoords(target, area)
            scroll.scrollTo(0, maxOf(0, area.top - dp(100)))
        }
    }
}
