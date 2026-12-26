package de.autoknigge.kartenscanner

/**
 * Sortiert den erkannten Text einer Visitenkarte in Kontaktfelder.
 * Rein auf Textbasis (keine Android-Klassen), damit es sich ohne Handy testen lässt.
 */
object CardParser {
    private val EMAIL = Regex("""[A-Za-z0-9._%+\-]+@[A-Za-z0-9.\-]+\.[A-Za-z]{2,}""")
    private val WEB = Regex("""(?i)\b(?:https?://)?(?:www\.)[^\s,;|]+|(?i)\b(?:https?://)[^\s,;|]+|\b[a-z0-9\-]+(?:\.[a-z0-9\-]+)*\.(?:de|com|net|org|eu|info|at|ch|shop|biz|online|berlin|hamburg|koeln|nrw)(?:/[^\s,;|]*)?\b""")
    private val PHONE = Regex("""(?:\+|00)?\d[\d\s/().\-]{5,}\d""")
    private val ZIPCITY = Regex("""(?:\b[A-Z]{1,2}[\-\s])?\b(\d{5})\s+([A-ZÄÖÜ][\p{L}\-.\s/]{1,40})""")
    private val STREET = Regex("""(?i)^[\p{L}.\- ]{2,40}?(stra(ß|ss)e|str\.|weg|platz|allee|gasse|ring|damm|ufer|chaussee|hof|markt|steig|pfad|park|garten)\s*\.?\s*\d+\s*[a-z]?(\s*[\-/]\s*\d+\s*[a-z]?)?$|^[\p{L}.\- ]{3,40}\s\d+\s*[a-z]?$""")
    private val LEGAL = Regex("""(?i)(\b(gmbh|ug|ag|kg|ohg|gbr|mbh|e\.?\s?k\.?|e\.?\s?v\.?|co\.?|inc|ltd|se)\b|&)""")
    private val COMPANYWORD = Regex("""(?i)\b(autohaus|werkstatt|service|handel|bau|technik|praxis|hotel|gasthof|büro|verein|firma|partner|gruppe|center|zentrum|studio|salon|apotheke|bank|versicherung|verwaltung|schule|stiftung|systeme|solutions|consulting|beratung|design|medien|agentur|institut|kanzlei|werke|vertrieb|logistik|transporte|elektro|sanitär|heizung|dach|garten|landschaftsbau)\b""")
    private val TITLEWORD = Regex("""(?i)(geschäftsführ|rechtsanw|inhaber|leiter|leitung|berater|beratung|meister|manager|direktor|vorstand|vertrieb|verkauf|außendienst|sachverständig|ingenieur|architekt|rechtsanwalt|steuerberater|mitarbeiter|assistent|sekretär|prokurist|disponent|techniker|monteur|referent|consultant|engineer|ceo|cto|head of|sales|projekt)""")
    private val SKIPLINE = Regex("""(?i)(ust|steuer|iban|bic|hrb|hra|amtsgericht|registergericht|bank|konto|ust-?id)""")
    private val NAMETOKEN = Regex("""^[A-ZÄÖÜ][\p{L}'\-]+\.?$""")
    private val NAMEPREFIX = Regex("""(?i)^(dr\.?|prof\.?|dipl\.?-?[a-z.]*|ing\.?|mag\.?|herr|frau|hr\.|fr\.|m\.\s?sc\.?|b\.\s?sc\.?)$""")

    fun digits(s: String) = s.count { it.isDigit() }

    private fun normPhone(s: String): String = cleanPhone(s)

    private fun isMobile(p: String): Boolean {
        val d = p.filter { it.isDigit() || it == '+' }
        val n = when {
            d.startsWith("+49") -> "0" + d.drop(3)
            d.startsWith("0049") -> "0" + d.drop(4)
            else -> d
        }
        return n.startsWith("015") || n.startsWith("016") || n.startsWith("017")
    }

    fun parse(text: String): Contact {
        val lines = text.lines().map { it.trim().trim('|', '•', '·').trim() }.filter { it.isNotBlank() }
        val used = BooleanArray(lines.size)
        var email = ""; var web = ""; var mobile = ""; var phone = ""
        var street = ""; var zip = ""; var city = ""

        // E-Mail
        for ((i, l) in lines.withIndex()) {
            val m = EMAIL.find(l) ?: continue
            if (email.isEmpty()) email = m.value.trimEnd('.')
            if (l.replace(m.value, "").replace(Regex("""[:\s.]"""), "").length <= 6) used[i] = true
        }
        // Webseite (E-Mail-Adressen vorher ausblenden)
        for ((i, l) in lines.withIndex()) {
            val clean = EMAIL.replace(l, " ")
            val m = WEB.find(clean) ?: continue
            if (web.isEmpty()) web = m.value.trimEnd('.', ',')
            if (clean.replace(m.value, "").replace(Regex("""[:\s.]"""), "").length <= 8) used[i] = true
        }
        // Adresse: Zeile mit PLZ und Ort, davor oft die Straße
        for ((i, l) in lines.withIndex()) {
            if (SKIPLINE.containsMatchIn(l) && digits(l) > 8) continue
            val m = ZIPCITY.find(l) ?: continue
            if (zip.isNotEmpty()) continue
            zip = m.groupValues[1]; city = m.groupValues[2].trim().trimEnd('.', ',')
            val before = l.substring(0, m.range.first).trim().trimEnd(',', '-', '|').trim()
            if (before.isNotEmpty() && STREET.containsMatchIn(before)) street = before
            else if (before.isEmpty() && i > 0 && !used[i - 1] && STREET.containsMatchIn(lines[i - 1])) { street = lines[i - 1]; used[i - 1] = true }
            used[i] = true
        }
        if (street.isEmpty()) for ((i, l) in lines.withIndex()) {
            if (!used[i] && STREET.containsMatchIn(l) && !PHONE.containsMatchIn(l)) { street = l; used[i] = true; break }
        }
        // Telefonnummern
        for ((i, l) in lines.withIndex()) {
            if (used[i] || SKIPLINE.containsMatchIn(l)) continue
            val low = l.lowercase()
            if (Regex("""(^|\s)(fax|telefax|f\s?[:.])""").containsMatchIn(low)) continue
            val found = PHONE.findAll(EMAIL.replace(l, " ")).map { it.value }.filter { digits(it) in 7..15 }.toList()
            if (found.isEmpty()) continue
            val labelMobile = Regex("""(mobil|mobile|handy|cell|\bmob\b|(^|\s)m\s?[:.])""").containsMatchIn(low)
            val labelPhone = Regex("""(tel|phone|fon\b|(^|\s)t\s?[:.])""").containsMatchIn(low)
            for (p in found) {
                val n = normPhone(p)
                val mob = if (labelMobile && !labelPhone) true else if (labelPhone && !labelMobile) false else isMobile(n)
                if (mob && mobile.isEmpty()) mobile = n else if (!mob && phone.isEmpty()) phone = n
                else if (mobile.isEmpty() && phone.isNotEmpty()) mobile = n else if (phone.isEmpty()) phone = n
            }
            used[i] = true
        }

        // Rest: Firma, Name, Position
        var company = ""; var title = ""; var first = ""; var last = ""
        fun nameOf(l: String): Pair<String, String>? {
            if (digits(l) > 0 || l.length > 40) return null
            if (LEGAL.containsMatchIn(l) || COMPANYWORD.containsMatchIn(l) || TITLEWORD.containsMatchIn(l)) return null
            val toks = l.split(Regex("""\s+""")).filter { it.isNotBlank() }
            val core = toks.filterNot { NAMEPREFIX.matches(it) }
            if (core.size !in 2..3 || toks.size > 5) return null
            if (!core.all { NAMETOKEN.matches(it) }) return null
            return toks.dropLast(1).joinToString(" ") to toks.last()
        }
        val rest = lines.indices.filter { !used[it] }
        for (i in rest) if (company.isEmpty() && (LEGAL.containsMatchIn(lines[i]) || COMPANYWORD.containsMatchIn(lines[i])) && nameOf(lines[i]) == null && digits(lines[i]) == 0) { company = lines[i]; used[i] = true }
        for (i in rest) if (!used[i] && first.isEmpty() && last.isEmpty()) nameOf(lines[i])?.let { (f, l) -> first = f; last = l; used[i] = true }
        for (i in rest) if (!used[i] && title.isEmpty() && TITLEWORD.containsMatchIn(lines[i]) && lines[i].length < 60) { title = lines[i]; used[i] = true }
        if (company.isEmpty()) for (i in rest) if (!used[i] && digits(lines[i]) == 0 && lines[i].length in 3..50) { company = lines[i]; used[i] = true; break }
        val note = rest.filter { !used[it] }.joinToString("\n") { lines[it] }.take(300)
        return Contact(first = niceCase(first), last = niceCase(last), company = niceCase(company), title = niceCase(title), mobile = mobile, phone = phone, email = email, web = web,
            street = niceCase(street), zip = zip, city = niceCase(city), country = "", note = note)
    }
}
