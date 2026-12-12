package me.weishu.kernelsu.ui.util

import android.icu.text.Transliterator

object PinyinUtil {

    private val transliterator: Transliterator by lazy {
        Transliterator.getInstance("Han-Latin; Latin-ASCII; Lower")
    }

    @Synchronized
    fun toPinyin(input: String): String {
        // Transliterator#getInstance is Android 10+; fall back to the raw text below it.
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.Q) return input
        return transliterator.transliterate(input).replace(" ", "")
    }
}
