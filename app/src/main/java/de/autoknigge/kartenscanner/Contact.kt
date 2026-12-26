package de.autoknigge.kartenscanner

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
