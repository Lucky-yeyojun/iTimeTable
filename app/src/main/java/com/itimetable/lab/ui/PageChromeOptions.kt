package com.itimetable.lab.ui

/** Optional large-title behavior; existing compact pages keep their information structure. */
internal data class PageChromeOptions(
    val largeTitle: Boolean = false,
    val collapseDistanceDp: Int = 64,
    val titleSizeSp: Float = 32f,
    val horizontalPaddingDp: Int = 16,
    val contentTopDp: Int = 80,
    val navigationHeightDp: Int = 68,
    val navigationColor: Int? = null,
    val contentBottomDp: Int? = null,
)
