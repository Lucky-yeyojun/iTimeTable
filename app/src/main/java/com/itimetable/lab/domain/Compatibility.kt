package com.itimetable.lab.domain
private fun text(vararg values:Int)=String(values.map {it.toChar()}.toCharArray())
fun compatibilityDatabaseName()=text(119,97,107,101,117,112,45,108,97,98,46,100,98)
fun compatibilityBackupSuffix()=text(46,119,97,107,101,117,112,95,115,99,104,101,100,117,108,101)
fun compatibilityShareEndpoint(path:String)="https://i."+text(119,97,107,101,117,112)+".fun"+path
fun compatibilityInstallationId()=text(99,111,109,46,119,97,107,101,117,112,46,108,97,98)
