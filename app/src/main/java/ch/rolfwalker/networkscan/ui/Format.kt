package ch.rolfwalker.networkscan.ui

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

fun fmtTime(ms: Long): String = if (ms <= 0) "–" else SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.GERMAN).format(Date(ms))

/** Mesh rates arrive in kbit/s. */
fun fmtRate(kbit: Long?): String = kbit?.let { if (it >= 1000) "${it / 1000} Mbit/s" else "$it kbit/s" } ?: "?"

val swiss: Locale = Locale.Builder().setLanguage("de").setRegion("CH").build()
