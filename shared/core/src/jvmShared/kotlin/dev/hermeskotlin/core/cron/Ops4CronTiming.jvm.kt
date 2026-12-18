package dev.hermeskotlin.core.cron

actual fun ops4DeviceTimeZone(): String = java.util.TimeZone.getDefault().id
