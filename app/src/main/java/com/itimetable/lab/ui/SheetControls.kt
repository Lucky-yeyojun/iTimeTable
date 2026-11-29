package com.itimetable.lab.ui

import android.content.Context
import android.content.res.ColorStateList
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import com.itimetable.lab.R

/** Vector geometry avoids font baselines shifting compact icon-only controls. */
internal fun Context.sheetCloseControl(description:String,surface:Boolean=true,action:()->Unit):FrameLayout = FrameLayout(this).apply {
    contentDescription=tr(description)
    isFocusable=true
    setOnClickListener {action()}
    addView(ImageView(context).apply {
        setImageResource(R.drawable.ic_close_24)
        scaleType=ImageView.ScaleType.FIT_CENTER
        setPadding(dp(6),dp(6),dp(6),dp(6))
        imageTintList=ColorStateList.valueOf(if(surface)ink(0xff77767f.toInt()) else ink(0xff202128.toInt()))
        if(surface)background=rounded(if(darkTheme())0xff3b3d47.toInt() else 0xffeeeef2.toInt(),dp(18).toFloat())
        importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
    },FrameLayout.LayoutParams(dp(36),dp(36),Gravity.CENTER))
}
