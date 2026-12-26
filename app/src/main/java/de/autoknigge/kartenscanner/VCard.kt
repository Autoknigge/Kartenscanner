package de.autoknigge.kartenscanner

/** vCard 3.0 erzeugen und vCard / MeCard lesen (für den QR-Code und die Kontaktdatei). */
object VCard {
    private fun esc(s: String) = s.replace("\\", "\\\\").replace("\n", "\\n").replace(",", "\\,").replace(";", "\\;")

    fun build(c: Contact): String {
        val sb = StringBuilder("BEGIN:VCARD\nVERSION:3.0\n")
        sb.append("N:${esc(c.last)};${esc(c.first)};;;\n")
        sb.append("FN:${esc(c.fullName.ifBlank { c.company })}\n")
        if (c.company.isNotBlank()) sb.append("ORG:${esc(c.company)}\n")
        if (c.title.isNotBlank()) sb.append("TITLE:${esc(c.title)}\n")
        if (c.mobile.isNotBlank()) sb.append("TEL;TYPE=CELL:${c.mobile.trim()}\n")
        if (c.phone.isNotBlank()) sb.append("TEL;TYPE=WORK,VOICE:${c.phone.trim()}\n")
        if (c.email.isNotBlank()) sb.append("EMAIL;TYPE=INTERNET:${c.email.trim()}\n")
        if (c.web.isNotBlank()) sb.append("URL:${c.web.trim()}\n")
        if (c.street.isNotBlank() || c.zip.isNotBlank() || c.city.isNotBlank())
            sb.append("ADR;TYPE=WORK:;;${esc(c.street)};${esc(c.city)};;${esc(c.zip)};${esc(c.country)}\n")
        if (c.note.isNotBlank()) sb.append("NOTE:${esc(c.note)}\n")
        sb.append("END:VCARD\n")
        return sb.toString()
    }

    private fun unesc(s: String): String {
        val sb = StringBuilder(); var i = 0
        while (i < s.length) {
            val ch = s[i]
            if (ch == '\\' && i + 1 < s.length) { val n = s[i + 1]; sb.append(if (n == 'n' || n == 'N') '\n' else n); i += 2 } else { sb.append(ch); i++ }
        }
        return sb.toString()
    }

    /** Teilt an Trennzeichen, die nicht mit einem Rückstrich entwertet sind. */
    private fun split(s: String, sep: Char): List<String> {
        val out = mutableListOf<String>(); val cur = StringBuilder(); var i = 0
        while (i < s.length) {
            val ch = s[i]
            if (ch == '\\' && i + 1 < s.length) { cur.append(ch).append(s[i + 1]); i += 2; continue }
            if (ch == sep) { out += cur.toString(); cur.clear() } else cur.append(ch)
            i++
        }
        out += cur.toString(); return out
    }

    /** Liest vCard oder MeCard; null, wenn der Text keine Kontaktkarte ist. */
    fun parse(text: String): Contact? {
        val t = text.trim()
        if (t.startsWith("MECARD:", ignoreCase = true)) return parseMeCard(t.substring(7))
        if (!t.startsWith("BEGIN:VCARD", ignoreCase = true)) return null
        val lines = mutableListOf<String>()
        for (raw in t.lines()) { // gefaltete Zeilen wieder zusammensetzen
            if ((raw.startsWith(" ") || raw.startsWith("\t")) && lines.isNotEmpty()) lines[lines.size - 1] = lines.last() + raw.substring(1)
            else lines += raw.trimEnd('\r')
        }
        var c = Contact(); var fn = ""
        for (l in lines) {
            val idx = l.indexOf(':'); if (idx < 0) continue
            val head = l.substring(0, idx).uppercase(); val value = l.substring(idx + 1)
            val name = head.substringBefore(';').substringAfterLast('.')
            val cell = head.contains("CELL") || head.contains("MOBILE")
            when (name) {
                "N" -> { val p = split(value, ';'); c = c.copy(last = unesc(p.getOrElse(0) { "" }), first = listOf(p.getOrElse(3) { "" }, p.getOrElse(1) { "" }).filter { it.isNotBlank() }.joinToString(" ") { unesc(it) }) }
                "FN" -> fn = unesc(value)
                "ORG" -> c = c.copy(company = split(value, ';').joinToString(", ") { unesc(it) }.trim(',', ' '))
                "TITLE" -> c = c.copy(title = unesc(value))
                "TEL" -> c = if (cell) { if (c.mobile.isEmpty()) c.copy(mobile = cleanPhone(value)) else c } else if (c.phone.isEmpty()) c.copy(phone = cleanPhone(value)) else if (c.mobile.isEmpty()) c.copy(mobile = cleanPhone(value)) else c
                "EMAIL" -> if (c.email.isEmpty()) c = c.copy(email = value.trim())
                "URL" -> if (c.web.isEmpty()) c = c.copy(web = value.trim())
                "ADR" -> { val p = split(value, ';'); c = c.copy(street = unesc(p.getOrElse(2) { "" }), city = unesc(p.getOrElse(3) { "" }), zip = unesc(p.getOrElse(5) { "" }), country = unesc(p.getOrElse(6) { "" })) }
                "NOTE" -> c = c.copy(note = unesc(value))
            }
        }
        if (c.first.isBlank() && c.last.isBlank() && fn.isNotBlank()) {
            val parts = fn.trim().split(Regex("""\s+""")); c = if (parts.size >= 2) c.copy(first = parts.dropLast(1).joinToString(" "), last = parts.last()) else c.copy(last = fn)
        }
        return if (c.isEmpty) null else c
    }

    private fun parseMeCard(body: String): Contact? {
        var c = Contact()
        for (f in split(body, ';')) {
            val k = f.substringBefore(':').uppercase(); val v = f.substringAfter(':', "")
            when (k) {
                "N" -> { val p = split(v, ','); c = c.copy(last = unesc(p.getOrElse(0) { "" }), first = unesc(p.getOrElse(1) { "" })) }
                "ORG" -> c = c.copy(company = unesc(v))
                "TEL" -> c = if (c.mobile.isEmpty() && (v.filter { it.isDigit() || it == '+' }.let { it.startsWith("+491") || it.startsWith("01") })) c.copy(mobile = v) else if (c.phone.isEmpty()) c.copy(phone = v) else c.copy(mobile = c.mobile.ifEmpty { v })
                "EMAIL" -> if (c.email.isEmpty()) c = c.copy(email = unesc(v))
                "URL" -> if (c.web.isEmpty()) c = c.copy(web = unesc(v))
                "NOTE" -> c = c.copy(note = unesc(v))
                "ADR" -> { val p = split(v, ','); c = c.copy(street = unesc(p.getOrElse(2) { "" }), city = unesc(p.getOrElse(3) { "" }), zip = unesc(p.getOrElse(5) { "" }), country = unesc(p.getOrElse(6) { "" })) }
            }
        }
        return if (c.isEmpty) null else c.copy(mobile = cleanPhone(c.mobile), phone = cleanPhone(c.phone))
    }
}
