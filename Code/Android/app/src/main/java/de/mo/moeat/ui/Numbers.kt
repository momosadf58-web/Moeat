package de.mo.moeat.ui

/** Turns Arabic-Indic (٠–٩) and Persian (۰–۹) digits into 0–9, the decimal separators ٫ , into a dot and drops the thousands separator ٬. */
internal fun latinDigits(text: String): String = buildString(text.length) {
    for (char in text) when (char) {
        in '٠'..'٩' -> append('0' + (char - '٠'))
        in '۰'..'۹' -> append('0' + (char - '۰'))
        '٫', ',' -> append('.')
        '٬' -> Unit
        else -> append(char)
    }
}

/** A finite decimal from user input in any of the app's languages, or null. */
internal fun decimal(text: String): Double? = latinDigits(text).trim().toDoubleOrNull()?.takeIf { it.isFinite() }

/** A whole number from user input in any of the app's languages, or null. */
internal fun whole(text: String): Int? = latinDigits(text).trim().toIntOrNull()
