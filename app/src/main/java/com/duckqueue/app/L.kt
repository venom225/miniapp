package com.duckqueue.app

import java.util.Locale

/** Tiny translation helper: Arabic when the phone is in Arabic, English otherwise. */
object L {
    fun t(ar: String, en: String): String = if (Locale.getDefault().language == "ar") ar else en
}
