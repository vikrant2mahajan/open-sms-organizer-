package dev.opensms.core.parser

import dev.opensms.core.model.SenderInfo

object SenderNormalizer {
    // India TRAI DLT header: 2-char operator/circle prefix + '-' + 3-9 char entity + optional '-' + T/S/P/G
    private val dltPattern = Regex("""^([A-Z]{2})-([A-Z0-9]{3,12})(?:-([TSPG]))?$""", RegexOption.IGNORE_CASE)
    private val phonePattern = Regex("""^\+?[0-9\s\-()]{7,18}$""")

    private val knownAliases = mapOf(
        "HDFCBK" to "HDFC Bank",
        "ICICIB" to "ICICI Bank",
        "SBIINB" to "SBI",
        "SBICRD" to "SBI Card",
        "SBIMFD" to "SBI Mutual Fund",
        "AXISBK" to "Axis Bank",
        "KOTAKB" to "Kotak Bank",
        "AMEXIN" to "American Express",
        "EQUITAS" to "Equitas Bank",
        "EPFOHO" to "EPFO",
        "LICIND" to "LIC",
        "SWIGGY" to "Swiggy",
        "ZOMATO" to "Zomato",
        "AMAZON" to "Amazon",
        "FLPKRT" to "Flipkart",
        "AIRTEL" to "Airtel",
        "JIOINF" to "Jio",
        "IRCTCi" to "IRCTC",
        "IRCTC" to "IRCTC",
        "INDIGO" to "IndiGo",
        "NIYOGB" to "Niyo",
        "IPRUMF" to "ICICI Prudential MF",
        "CDSLEV" to "CDSL",
    )

    fun normalize(rawAddress: String): SenderInfo {
        val trimmed = rawAddress.trim()
        if (phonePattern.matches(trimmed)) {
            return SenderInfo(
                rawAddress = trimmed,
                normalizedEntity = trimmed.replace(Regex("""[\s\-()]"""), ""),
                dltSuffix = null,
                isAlphanumeric = false,
            )
        }

        val dltMatch = dltPattern.matchEntire(trimmed)
        if (dltMatch != null) {
            val entityCode = dltMatch.groupValues[2].uppercase()
            val suffix = dltMatch.groupValues[3].uppercase().firstOrNull()
            val friendly = knownAliases[entityCode] ?: entityCode
            return SenderInfo(
                rawAddress = trimmed,
                normalizedEntity = friendly,
                dltSuffix = suffix,
                isAlphanumeric = true,
            )
        }

        val upper = trimmed.uppercase()
        return SenderInfo(
            rawAddress = trimmed,
            normalizedEntity = knownAliases[upper] ?: trimmed,
            dltSuffix = null,
            isAlphanumeric = trimmed.any { it.isLetter() },
        )
    }
}
