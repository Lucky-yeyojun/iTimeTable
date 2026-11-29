package com.itimetable.lab.domain

object BrowserMode {
    const val KEY = "import.desktopMode"

    fun desktopAgent(mobile: String): String {
        val chrome = Regex("Chrome/[0-9.]+").find(mobile)?.value
        return "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) " +
            (chrome?.let { "$it " } ?: "") +
            "Safari/537.36"
    }
}
