package de.autoknigge.kartenscanner

/**
 * Telefonnummer vereinheitlichen: Außer dem „+“ vor der Landesvorwahl werden alle Trennzeichen
 * (- / . ( ) usw.) zu Leerzeichen, „(0)“ entfällt, mehrfache Leerzeichen werden zu einem.
 */
fun cleanPhone(s: String): String {
    val t = s.trim().replace("(0)", " ")
    val plus = t.startsWith("+") || (t.startsWith("00") && !t.startsWith("000"))
    val body = t.filter { it.isDigit() || it == ' ' || it == '-' || it == '/' || it == '.' || it == '(' || it == ')' || it == '\u2013' || it == '\u2212' || it == '\u00A0' }
        .map { if (it.isDigit()) it else ' ' }.joinToString("")
    var out = body.trim().replace(Regex("""\s+"""), " ")
    if (!t.startsWith("+") && plus) out = out.removePrefix("00").trim() // 0049 … wird +49 …
    return if (plus) "+$out" else out
}

/** Kontaktdaten einer Visitenkarte. Alle Felder sind Text, leer = nicht vorhanden. */
data class Contact(
    val first: String = "",
    val last: String = "",
    val company: String = "",
    val title: String = "",
    val mobile: String = "",
    val phone: String = "",
    val email: String = "",
    val web: String = "",
    val street: String = "",
    val zip: String = "",
    val city: String = "",
    val country: String = "",
    val note: String = ""
) {
    val fullName: String get() = listOf(first, last).filter { it.isNotBlank() }.joinToString(" ")
    val isEmpty: Boolean get() = listOf(first, last, company, title, mobile, phone, email, web, street, zip, city, note).all { it.isBlank() }
}
