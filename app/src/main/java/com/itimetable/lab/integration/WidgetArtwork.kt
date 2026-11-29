package com.itimetable.lab.integration

import android.graphics.*
import java.time.LocalDate
import com.itimetable.lab.domain.WidgetRules

/** Small assets complement native, scrollable and independently clickable rows. */
object WidgetArtwork {
    fun calendar(today:LocalDate,dark:Boolean):Bitmap {
        val result=Bitmap.createBitmap(336,180,Bitmap.Config.ARGB_8888)
        val canvas=Canvas(result)
        val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply {textAlign=Paint.Align.CENTER;textSize=21f;color=if(dark)Color.WHITE else 0xff22252a.toInt()}
        listOf("一","二","三","四","五","六","日").forEachIndexed {i,s->canvas.drawText(s,24f+i*48,21f,paint)}
        val first=today.withDayOfMonth(1)
        for(day in 1..today.lengthOfMonth()){
            val cell=WidgetRules.dayCell(first,day);val x=24f+(cell%7)*48;val y=48f+(cell/7)*25
            if(day==today.dayOfMonth){paint.color=0xffff375f.toInt();canvas.drawCircle(x,y-7,13f,paint);paint.color=Color.WHITE}
            else paint.color=if(dark)Color.WHITE else 0xff22252a.toInt()
            canvas.drawText(day.toString(),x,y,paint)
        }
        return result
    }
}
