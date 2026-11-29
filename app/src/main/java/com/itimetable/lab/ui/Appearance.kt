package com.itimetable.lab.ui

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import com.google.gson.JsonParser

fun Context.darkTheme() =
    resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
        Configuration.UI_MODE_NIGHT_YES

fun Context.pageColor() = if (darkTheme()) 0xff13151d.toInt() else 0xfff2f3f7.toInt()

fun Context.ink(color: Int): Int {
    if (!darkTheme()) return color
    return when (color) {
        Color.BLACK,
        0xff202128.toInt(),
        0xff24232b.toInt() -> 0xffe5e2ed.toInt()
        0xff61636e.toInt(),
        0xff646778.toInt(),
        0xff77767f.toInt(),
        0xff66616d.toInt() -> 0xffc6c4d0.toInt()
        0xff4c609b.toInt() -> 0xffb7c4ff.toInt()
        else -> color
    }
}

private object Translations {
    val values = mutableMapOf<String, Map<String, String>>()
}

fun Context.tr(value: String): String {
    val locale =
        androidx.core.os.ConfigurationCompat.getLocales(resources.configuration)[0]
            ?: java.util.Locale.getDefault()
    val code =
        if (locale.language == "zh") {
            if (locale.country in listOf("TW", "HK", "MO") || locale.script == "Hant") "zh-TW"
            else return value
        } else "en"
    if (Translations.values[code] == null)
        Translations.values[code] =
            runCatching {
                    JsonParser.parseString(
                            assets.open("labels-$code.json").bufferedReader().use { it.readText() }
                        )
                        .asJsonObject
                        .entrySet()
                        .associate { it.key to it.value.asString }
                }
                .getOrDefault(emptyMap())
    return Translations.values[code]?.get(value) ?: value
}

internal fun Context.localizeTree(view: View) {
    if (view is TextView && view !is EditText) {
        val current = view.text.toString()
        val translated = tr(current)
        if (current != translated) view.text = translated
    }
    if (view is ViewGroup) for (i in 0 until view.childCount) localizeTree(view.getChildAt(i))
}

class LabDialogBuilder(private val owner: Context) :
    com.google.android.material.dialog.MaterialAlertDialogBuilder(owner) {
    override fun create(): androidx.appcompat.app.AlertDialog {
        val dialog = super.create()
        dialog.setOnShowListener { dialog.window?.decorView?.let { owner.localizeTree(it) } }
        return dialog
    }
}
