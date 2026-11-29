package com.itimetable.lab.ui

internal val languages =
    listOf(
        "" to "跟随系统",
        "zh-CN" to "简体中文",
        "zh-TW" to "繁體中文",
        "ar" to "العربية",
        "de" to "Deutsch",
        "en" to "English",
        "es" to "Español",
        "fr" to "Français",
        "id" to "Bahasa Indonesia",
        "it" to "Italiano",
        "ja" to "日本語",
        "ko" to "한국어",
        "pt" to "Português",
        "ru" to "Русский",
        "th" to "ไทย",
        "tr" to "Türkçe",
        "vi" to "Tiếng Việt",
    )

internal fun languageCode(settings: Map<String, String>) =
    settings["languageCode"]
        ?: when (settings["language"]) {
            "简体中文" -> "zh-CN"
            "English" -> "en"
            else -> ""
        }
