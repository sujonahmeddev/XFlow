package com.fbflow.app.data

import java.util.Locale

data class ParsedPhoneNumber(
  val raw: String,
  val e164: String,
  val countryIso: String,
  val countryName: String,
  val callingCode: String,
  val nationalNumber: String,
  val flagEmoji: String,
  val isValid: Boolean,
) {
  val displayLabel: String
    get() =
      if (countryName.isNotBlank() && callingCode.isNotBlank()) {
        "$flagEmoji $countryName (+$callingCode)"
      } else {
        e164
      }
}

private data class CountryDialRule(
  val callingCode: String,
  val iso: String,
  val name: String,
  val minNationalLen: Int,
  val maxNationalLen: Int,
  val stripTrunkZero: Boolean = true,
)

private data class LocalPrefixRule(
  val iso: String,
  val regex: Regex,
  val stripLeadingZero: Boolean = true,
  val priority: Int = 10,
)

/**
 * Pure-Kotlin, offline-safe international phone detector and E.164 normalizer.
 * - Detects numbers that already carry a country code (with '+', '00', or bare digits like 8801881580327).
 * - Detects local numbers entered without a country code (e.g., 01881580327 -> +8801881580327)
 *   using national mobile prefix + length rules and device locale fallback for ambiguous lengths.
 * - Strips accidental trunk zeros after country codes (e.g., +88001881580327 -> +8801881580327).
 */
object InternationalPhoneNormalizer {

  private const val MIN_E164_DIGITS = 7
  private const val MAX_E164_DIGITS = 15

  private val countryRules: List<CountryDialRule> =
    listOf(
      // 3-digit calling codes
      CountryDialRule("880", "BD", "Bangladesh", 10, 10),
      CountryDialRule("977", "NP", "Nepal", 10, 10),
      CountryDialRule("966", "SA", "Saudi Arabia", 9, 9),
      CountryDialRule("971", "AE", "UAE", 9, 9),
      CountryDialRule("974", "QA", "Qatar", 8, 8),
      CountryDialRule("965", "KW", "Kuwait", 8, 8),
      CountryDialRule("968", "OM", "Oman", 8, 8),
      CountryDialRule("973", "BH", "Bahrain", 8, 8),
      CountryDialRule("962", "JO", "Jordan", 9, 9),
      CountryDialRule("961", "LB", "Lebanon", 7, 8),
      CountryDialRule("964", "IQ", "Iraq", 10, 10),
      CountryDialRule("963", "SY", "Syria", 9, 9),
      CountryDialRule("967", "YE", "Yemen", 9, 9),
      CountryDialRule("970", "PS", "Palestine", 9, 9),
      CountryDialRule("972", "IL", "Israel", 9, 9),
      CountryDialRule("976", "MN", "Mongolia", 8, 8),
      CountryDialRule("975", "BT", "Bhutan", 8, 8),
      CountryDialRule("960", "MV", "Maldives", 7, 7),
      CountryDialRule("852", "HK", "Hong Kong", 8, 8),
      CountryDialRule("853", "MO", "Macau", 8, 8),
      CountryDialRule("855", "KH", "Cambodia", 8, 9),
      CountryDialRule("856", "LA", "Laos", 8, 10),
      CountryDialRule("886", "TW", "Taiwan", 9, 9),
      CountryDialRule("992", "TJ", "Tajikistan", 9, 9),
      CountryDialRule("993", "TM", "Turkmenistan", 8, 8),
      CountryDialRule("994", "AZ", "Azerbaijan", 9, 9),
      CountryDialRule("995", "GE", "Georgia", 9, 9),
      CountryDialRule("996", "KG", "Kyrgyzstan", 9, 9),
      CountryDialRule("998", "UZ", "Uzbekistan", 9, 9),
      CountryDialRule("374", "AM", "Armenia", 8, 8),
      CountryDialRule("375", "BY", "Belarus", 9, 9),
      CountryDialRule("380", "UA", "Ukraine", 9, 9),
      CountryDialRule("373", "MD", "Moldova", 8, 8),
      CountryDialRule("370", "LT", "Lithuania", 8, 8),
      CountryDialRule("371", "LV", "Latvia", 8, 8),
      CountryDialRule("372", "EE", "Estonia", 7, 8),
      CountryDialRule("358", "FI", "Finland", 6, 10),
      CountryDialRule("353", "IE", "Ireland", 9, 9),
      CountryDialRule("351", "PT", "Portugal", 9, 9),
      CountryDialRule("352", "LU", "Luxembourg", 8, 9),
      CountryDialRule("354", "IS", "Iceland", 7, 7),
      CountryDialRule("355", "AL", "Albania", 9, 9),
      CountryDialRule("356", "MT", "Malta", 8, 8),
      CountryDialRule("357", "CY", "Cyprus", 8, 8),
      CountryDialRule("359", "BG", "Bulgaria", 8, 9),
      CountryDialRule("381", "RS", "Serbia", 8, 9),
      CountryDialRule("385", "HR", "Croatia", 8, 9),
      CountryDialRule("386", "SI", "Slovenia", 8, 8),
      CountryDialRule("387", "BA", "Bosnia", 8, 9),
      CountryDialRule("389", "MK", "North Macedonia", 8, 8),
      CountryDialRule("420", "CZ", "Czechia", 9, 9),
      CountryDialRule("421", "SK", "Slovakia", 9, 9),
      CountryDialRule("234", "NG", "Nigeria", 10, 10),
      CountryDialRule("233", "GH", "Ghana", 9, 9),
      CountryDialRule("254", "KE", "Kenya", 9, 9),
      CountryDialRule("255", "TZ", "Tanzania", 9, 9),
      CountryDialRule("256", "UG", "Uganda", 9, 9),
      CountryDialRule("251", "ET", "Ethiopia", 9, 9),
      CountryDialRule("252", "SO", "Somalia", 8, 9),
      CountryDialRule("249", "SD", "Sudan", 9, 9),
      CountryDialRule("212", "MA", "Morocco", 9, 9),
      CountryDialRule("213", "DZ", "Algeria", 9, 9),
      CountryDialRule("216", "TN", "Tunisia", 8, 8),
      CountryDialRule("218", "LY", "Libya", 9, 10),
      CountryDialRule("220", "GM", "Gambia", 7, 7),
      CountryDialRule("221", "SN", "Senegal", 9, 9),
      CountryDialRule("223", "ML", "Mali", 8, 8),
      CountryDialRule("224", "GN", "Guinea", 9, 9),
      CountryDialRule("225", "CI", "Côte d'Ivoire", 10, 10),
      CountryDialRule("226", "BF", "Burkina Faso", 8, 8),
      CountryDialRule("227", "NE", "Niger", 8, 8),
      CountryDialRule("228", "TG", "Togo", 8, 8),
      CountryDialRule("229", "BJ", "Benin", 8, 10),
      CountryDialRule("231", "LR", "Liberia", 7, 9),
      CountryDialRule("232", "SL", "Sierra Leone", 8, 8),
      CountryDialRule("235", "TD", "Chad", 8, 8),
      CountryDialRule("236", "CF", "Central African Republic", 8, 8),
      CountryDialRule("237", "CM", "Cameroon", 9, 9),
      CountryDialRule("240", "GQ", "Equatorial Guinea", 9, 9),
      CountryDialRule("241", "GA", "Gabon", 7, 8),
      CountryDialRule("242", "CG", "Congo", 9, 9),
      CountryDialRule("243", "CD", "DR Congo", 9, 9),
      CountryDialRule("244", "AO", "Angola", 9, 9),
      CountryDialRule("250", "RW", "Rwanda", 9, 9),
      CountryDialRule("257", "BI", "Burundi", 8, 8),
      CountryDialRule("258", "MZ", "Mozambique", 9, 9),
      CountryDialRule("260", "ZM", "Zambia", 9, 9),
      CountryDialRule("261", "MG", "Madagascar", 9, 9),
      CountryDialRule("263", "ZW", "Zimbabwe", 9, 9),
      CountryDialRule("264", "NA", "Namibia", 8, 9),
      CountryDialRule("265", "MW", "Malawi", 9, 9),
      CountryDialRule("267", "BW", "Botswana", 8, 8),
      CountryDialRule("501", "BZ", "Belize", 7, 7),
      CountryDialRule("502", "GT", "Guatemala", 8, 8),
      CountryDialRule("503", "SV", "El Salvador", 8, 8),
      CountryDialRule("504", "HN", "Honduras", 8, 8),
      CountryDialRule("505", "NI", "Nicaragua", 8, 8),
      CountryDialRule("506", "CR", "Costa Rica", 8, 8),
      CountryDialRule("507", "PA", "Panama", 8, 8),
      CountryDialRule("509", "HT", "Haiti", 8, 8),
      CountryDialRule("591", "BO", "Bolivia", 8, 8),
      CountryDialRule("592", "GY", "Guyana", 7, 7),
      CountryDialRule("593", "EC", "Ecuador", 9, 9),
      CountryDialRule("595", "PY", "Paraguay", 9, 9),
      CountryDialRule("597", "SR", "Suriname", 7, 7),
      CountryDialRule("598", "UY", "Uruguay", 8, 9),
      CountryDialRule("673", "BN", "Brunei", 7, 7),
      CountryDialRule("675", "PG", "Papua New Guinea", 8, 8),
      CountryDialRule("679", "FJ", "Fiji", 7, 7),
      // 2-digit calling codes
      CountryDialRule("91", "IN", "India", 10, 10),
      CountryDialRule("92", "PK", "Pakistan", 10, 10),
      CountryDialRule("93", "AF", "Afghanistan", 9, 9),
      CountryDialRule("94", "LK", "Sri Lanka", 9, 9),
      CountryDialRule("95", "MM", "Myanmar", 8, 10),
      CountryDialRule("98", "IR", "Iran", 10, 10),
      CountryDialRule("90", "TR", "Turkey", 10, 10),
      CountryDialRule("86", "CN", "China", 11, 11),
      CountryDialRule("84", "VN", "Vietnam", 9, 10),
      CountryDialRule("82", "KR", "South Korea", 9, 10),
      CountryDialRule("81", "JP", "Japan", 10, 10),
      CountryDialRule("66", "TH", "Thailand", 9, 9),
      CountryDialRule("65", "SG", "Singapore", 8, 8),
      CountryDialRule("64", "NZ", "New Zealand", 8, 10),
      CountryDialRule("63", "PH", "Philippines", 10, 10),
      CountryDialRule("62", "ID", "Indonesia", 9, 12),
      CountryDialRule("61", "AU", "Australia", 9, 9),
      CountryDialRule("60", "MY", "Malaysia", 9, 10),
      CountryDialRule("58", "VE", "Venezuela", 10, 10),
      CountryDialRule("57", "CO", "Colombia", 10, 10),
      CountryDialRule("56", "CL", "Chile", 9, 9),
      CountryDialRule("55", "BR", "Brazil", 10, 11),
      CountryDialRule("54", "AR", "Argentina", 10, 11),
      CountryDialRule("53", "CU", "Cuba", 8, 8),
      CountryDialRule("52", "MX", "Mexico", 10, 10),
      CountryDialRule("51", "PE", "Peru", 9, 9),
      CountryDialRule("49", "DE", "Germany", 10, 11),
      CountryDialRule("48", "PL", "Poland", 9, 9),
      CountryDialRule("47", "NO", "Norway", 8, 8),
      CountryDialRule("46", "SE", "Sweden", 9, 9),
      CountryDialRule("45", "DK", "Denmark", 8, 8),
      CountryDialRule("44", "GB", "United Kingdom", 10, 10),
      CountryDialRule("43", "AT", "Austria", 10, 11),
      CountryDialRule("41", "CH", "Switzerland", 9, 9),
      CountryDialRule("40", "RO", "Romania", 9, 9),
      CountryDialRule("39", "IT", "Italy", 9, 10, stripTrunkZero = false),
      CountryDialRule("36", "HU", "Hungary", 9, 9),
      CountryDialRule("34", "ES", "Spain", 9, 9),
      CountryDialRule("33", "FR", "France", 9, 9),
      CountryDialRule("32", "BE", "Belgium", 9, 9),
      CountryDialRule("31", "NL", "Netherlands", 9, 9),
      CountryDialRule("30", "GR", "Greece", 10, 10),
      CountryDialRule("27", "ZA", "South Africa", 9, 9),
      CountryDialRule("20", "EG", "Egypt", 10, 10),
      // 1-digit calling codes
      CountryDialRule("1", "US", "US / Canada", 10, 10),
      CountryDialRule("7", "RU", "Russia / Kazakhstan", 10, 10),
    )

  private val ruleByIso: Map<String, CountryDialRule> =
    countryRules.associateBy { it.iso }

  private val rulesByCodeDesc: List<CountryDialRule> =
    countryRules.sortedByDescending { it.callingCode.length }

  /**
   * Local (country-code-less) mobile number patterns ordered by specificity.
   * When a pattern overlaps (e.g., 050xxxxxxx in SA vs AE vs IL), [defaultRegionIso] breaks the tie.
   */
  private val localPrefixRules: List<LocalPrefixRule> =
    listOf(
      // Bangladesh: 013-019 + 8 digits (11 digits with leading 0, or 10 digits without 0)
      LocalPrefixRule("BD", Regex("^01[3-9][0-9]{8}$"), stripLeadingZero = true, priority = 100),
      LocalPrefixRule("BD", Regex("^1[3-9][0-9]{8}$"), stripLeadingZero = false, priority = 90),
      // Pakistan: 03xx + 7 digits (11 digits with 0, or 10 digits starting with 3)
      LocalPrefixRule("PK", Regex("^03[0-9]{9}$"), stripLeadingZero = true, priority = 98),
      LocalPrefixRule("PK", Regex("^3[0-9]{9}$"), stripLeadingZero = false, priority = 82),
      // Egypt: 010/011/012/015 + 8 digits (11 digits)
      LocalPrefixRule("EG", Regex("^01[0125][0-9]{8}$"), stripLeadingZero = true, priority = 97),
      // United Kingdom: 07xxx + 6 digits (11 digits)
      LocalPrefixRule("GB", Regex("^07[0-9]{9}$"), stripLeadingZero = true, priority = 96),
      // Philippines: 09xx + 7 digits (11 digits)
      LocalPrefixRule("PH", Regex("^09[0-9]{9}$"), stripLeadingZero = true, priority = 95),
      LocalPrefixRule("PH", Regex("^9[0-9]{9}$"), stripLeadingZero = false, priority = 40),
      // Indonesia: 08xx + 7-10 digits (10-13 digits)
      LocalPrefixRule("ID", Regex("^08[1-9][0-9]{7,10}$"), stripLeadingZero = true, priority = 94),
      // Nigeria: 070/080/081/090/091 + 8 digits (11 digits)
      LocalPrefixRule("NG", Regex("^0[7-9][01][0-9]{8}$"), stripLeadingZero = true, priority = 93),
      // Japan: 070/080/090 + 8 digits (11 digits)
      LocalPrefixRule("JP", Regex("^0[789]0[0-9]{8}$"), stripLeadingZero = true, priority = 92),
      // South Korea: 010 + 8 digits (11 digits)
      LocalPrefixRule("KR", Regex("^010[0-9]{8}$"), stripLeadingZero = true, priority = 91),
      // China: 1[3-9] + 9 digits (11 digits)
      LocalPrefixRule("CN", Regex("^1[3-9][0-9]{9}$"), stripLeadingZero = false, priority = 88),
      // Malaysia: 01[0-9] + 7-8 digits (10-11 digits)
      LocalPrefixRule("MY", Regex("^01[0-9]{8,9}$"), stripLeadingZero = true, priority = 85),
      // Turkey: 05xx + 7 digits (11 digits)
      LocalPrefixRule("TR", Regex("^05[0-9]{9}$"), stripLeadingZero = true, priority = 84),
      // Iran: 09xx + 7 digits (11 digits)
      LocalPrefixRule("IR", Regex("^09[0-9]{9}$"), stripLeadingZero = true, priority = 80),
      // Russia/Kazakhstan: 89xx + 7 digits (11 digits)
      LocalPrefixRule("RU", Regex("^89[0-9]{9}$"), stripLeadingZero = false, priority = 79),
      // Vietnam: 0[35789] + 8 digits (10 digits)
      LocalPrefixRule("VN", Regex("^0[35789][0-9]{8}$"), stripLeadingZero = true, priority = 76),
      // Thailand: 0[689] + 8 digits (10 digits)
      LocalPrefixRule("TH", Regex("^0[689][0-9]{8}$"), stripLeadingZero = true, priority = 75),
      // Sri Lanka: 07[0-8] + 7 digits (10 digits)
      LocalPrefixRule("LK", Regex("^07[0-8][0-9]{7}$"), stripLeadingZero = true, priority = 74),
      // Australia: 04xx + 6 digits (10 digits)
      LocalPrefixRule("AU", Regex("^04[0-9]{8}$"), stripLeadingZero = true, priority = 73),
      // France: 0[67] + 8 digits (10 digits)
      LocalPrefixRule("FR", Regex("^0[67][0-9]{8}$"), stripLeadingZero = true, priority = 72),
      // Germany: 01[5-7] + 8-9 digits (11-12 digits)
      LocalPrefixRule("DE", Regex("^01[5-7][0-9]{8,9}$"), stripLeadingZero = true, priority = 71),
      // South Africa: 0[6-8] + 8 digits (10 digits)
      LocalPrefixRule("ZA", Regex("^0[6-8][0-9]{8}$"), stripLeadingZero = true, priority = 70),
      // Kenya: 0[17] + 8 digits (10 digits)
      LocalPrefixRule("KE", Regex("^0[17][0-9]{8}$"), stripLeadingZero = true, priority = 69),
      // Ghana: 0[25] + 8 digits (10 digits)
      LocalPrefixRule("GH", Regex("^0[25][0-9]{8}$"), stripLeadingZero = true, priority = 68),
      // Morocco: 0[67] + 8 digits (10 digits)
      LocalPrefixRule("MA", Regex("^0[67][0-9]{8}$"), stripLeadingZero = true, priority = 67),
      // Saudi Arabia / UAE / Israel: 05x + 7 digits (10 digits)
      LocalPrefixRule("SA", Regex("^05[013-9][0-9]{7}$"), stripLeadingZero = true, priority = 66),
      LocalPrefixRule("AE", Regex("^05[024568][0-9]{7}$"), stripLeadingZero = true, priority = 65),
      LocalPrefixRule("IL", Regex("^05[0-9]{8}$"), stripLeadingZero = true, priority = 64),
      // Nepal: NTC/Ncell/Smart exact prefixes (961-963, 972, 974-976, 980-982, 984-986)
      LocalPrefixRule("NP", Regex("^9(6[123]|7[2456]|8[012456])[0-9]{7}$"), stripLeadingZero = false, priority = 63),
      // India: [6-9] + 9 digits (10 digits) — or 0 + [6-9] + 9 digits
      LocalPrefixRule("IN", Regex("^0[6-9][0-9]{9}$"), stripLeadingZero = true, priority = 62),
      LocalPrefixRule("IN", Regex("^[6-9][0-9]{9}$"), stripLeadingZero = false, priority = 60),
      // Singapore: [89] + 7 digits (8 digits)
      LocalPrefixRule("SG", Regex("^[89][0-9]{7}$"), stripLeadingZero = false, priority = 55),
      // Hong Kong: [4-9] + 7 digits (8 digits)
      LocalPrefixRule("HK", Regex("^[4-9][0-9]{7}$"), stripLeadingZero = false, priority = 50),
      // US/Canada: NXX-NXX-XXXX (10 digits)
      LocalPrefixRule("US", Regex("^[2-9][0-9]{2}[2-9][0-9]{6}$"), stripLeadingZero = false, priority = 45),
      // Italy: 3xxxxxxxxx (10 digits, keep leading 3)
      LocalPrefixRule("IT", Regex("^3[0-9]{8,9}$"), stripLeadingZero = false, priority = 44),
      // Spain: [67]xxxxxxxx (9 digits)
      LocalPrefixRule("ES", Regex("^[67][0-9]{8}$"), stripLeadingZero = false, priority = 43),
      // Brazil: DD + 9 + 8 digits (11 digits)
      LocalPrefixRule("BR", Regex("^[1-9]{2}9[0-9]{8}$"), stripLeadingZero = false, priority = 42),
    )

  /**
   * Parses and normalizes any phone string into E.164 format (`+<callingCode><nationalNumber>`).
   */
  fun parse(
    raw: String,
    defaultRegionIso: String = defaultLocaleRegion(),
  ): ParsedPhoneNumber {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) {
      return emptyResult(trimmed)
    }

    val hadPlus = trimmed.startsWith("+")
    val digitsOnly = trimmed.filter { it.isDigit() }
    if (digitsOnly.isEmpty()) {
      return emptyResult(trimmed)
    }

    val hadDoubleZero = !hadPlus && digitsOnly.startsWith("00") && digitsOnly.length > 9
    val internationalDigits =
      when {
        hadPlus -> digitsOnly
        hadDoubleZero -> digitsOnly.removePrefix("00")
        else -> null
      }

    // 1. Explicit international format (+... or 00...)
    if (internationalDigits != null) {
      val matched = matchByCallingCode(internationalDigits)
      if (matched != null) return matched.copy(raw = trimmed)
      val validFallback = internationalDigits.length in MIN_E164_DIGITS..MAX_E164_DIGITS
      return ParsedPhoneNumber(
        raw = trimmed,
        e164 = if (validFallback) "+$internationalDigits" else internationalDigits,
        countryIso = "",
        countryName = "",
        callingCode = "",
        nationalNumber = internationalDigits,
        flagEmoji = "🌐",
        isValid = validFallback,
      )
    }

    // 2. If user passed a preferred/device region and the local number starts with '0', check it first
    //    when its national rule matches (e.g. 0501234567 in AE vs SA, 07700900123 in GB, 01881580327 in BD).
    val normalizedRegion = defaultRegionIso.trim().uppercase(Locale.US)

    // 3. Bare international digits missing '+' (e.g., 8801881580327, 919876543210, 447700900123, 14155550199)
    //    Must NOT start with '0' (leading 0 without 00 is almost always a local trunk prefix).
    if (!digitsOnly.startsWith("0")) {
      // Check exact match against multi-digit calling codes (3-digit and 2-digit first so 880/91/92/44/62 win over 1/7)
      val bareIntl = matchByCallingCode(digitsOnly, requireExactLength = true)
      if (bareIntl != null) {
        // Guard against 10-digit local numbers accidentally colliding with 2-digit country codes (e.g. 9801234567 Nepal vs Iran)
        val isLikelyTenDigitLocal = digitsOnly.length == 10 && bareIntl.callingCode.length <= 2
        // Guard against 11-digit China mobile numbers (1[3-9]xxxxxxxxx) colliding with US/CA calling code 1
        val isInvalidNanp = bareIntl.callingCode == "1" && !isValidNanp(bareIntl.nationalNumber)
        if (!isLikelyTenDigitLocal && !isInvalidNanp) {
          return bareIntl.copy(raw = trimmed)
        }
      }
      // Special guard for 11-digit Russian local format starting with 89...
      if (digitsOnly.length == 11 && digitsOnly.startsWith("89")) {
        val ru = ruleByIso["RU"]!!
        return buildParsed(trimmed, ru, digitsOnly.substring(1))
      }
    }

    // 4. Match local number pattern (preferring device/default region if multiple rules match cleanly)
    val localMatch = matchLocalPattern(digitsOnly, normalizedRegion)
    if (localMatch != null) {
      return localMatch.copy(raw = trimmed)
    }

    // 5. Try device/default region fallback for valid national lengths if no specific prefix rule matched
    val regionRule = ruleByIso[normalizedRegion]
    if (regionRule != null) {
      val stripped =
        if (regionRule.stripTrunkZero && digitsOnly.startsWith("0")) {
          digitsOnly.dropWhile { it == '0' }
        } else {
          digitsOnly
        }
      if (stripped.length in regionRule.minNationalLen..regionRule.maxNationalLen) {
        return buildParsed(trimmed, regionRule, stripped)
      }
    }

    // 6. Retry bare calling code match leniently (including 1-digit codes like 1/7)
    if (!digitsOnly.startsWith("0")) {
      val lenient = matchByCallingCode(digitsOnly, requireExactLength = false)
      if (lenient != null && lenient.isValid) {
        return lenient.copy(raw = trimmed)
      }
    }

    // 7. Generic fallback for valid E.164 digit length without known country match
    val isFallbackValid = digitsOnly.length in MIN_E164_DIGITS..MAX_E164_DIGITS
    return ParsedPhoneNumber(
      raw = trimmed,
      e164 = if (isFallbackValid && !digitsOnly.startsWith("0")) "+$digitsOnly" else digitsOnly,
      countryIso = "",
      countryName = "",
      callingCode = "",
      nationalNumber = digitsOnly,
      flagEmoji = "🌐",
      isValid = isFallbackValid,
    )
  }

  fun toE164(
    raw: String,
    defaultRegionIso: String = defaultLocaleRegion(),
  ): String = parse(raw, defaultRegionIso).e164

  fun isValid(
    raw: String,
    defaultRegionIso: String = defaultLocaleRegion(),
  ): Boolean = parse(raw, defaultRegionIso).isValid

  private fun isValidNanp(national: String): Boolean =
    national.length == 10 && national[0] in '2'..'9' && national[3] in '2'..'9'

  private fun matchByCallingCode(
    digits: String,
    requireExactLength: Boolean = false,
  ): ParsedPhoneNumber? {
    for (rule in rulesByCodeDesc) {
      if (!digits.startsWith(rule.callingCode)) continue
      var national = digits.removePrefix(rule.callingCode)
      if (rule.stripTrunkZero && national.startsWith("0") && national.length > rule.maxNationalLen) {
        national = national.dropWhile { it == '0' }
      }
      val lenOk =
        if (requireExactLength) {
          national.length in rule.minNationalLen..rule.maxNationalLen
        } else {
          national.length in (rule.minNationalLen - 1).coerceAtLeast(5)..(rule.maxNationalLen + 1)
        }
      if (lenOk) {
        val totalLen = rule.callingCode.length + national.length
        if (totalLen in MIN_E164_DIGITS..MAX_E164_DIGITS) {
          return buildParsed(digits, rule, national)
        }
      }
    }
    return null
  }

  private fun matchLocalPattern(
    digits: String,
    preferredIso: String,
  ): ParsedPhoneNumber? {
    val matching = localPrefixRules.filter { it.regex.matches(digits) }
    if (matching.isEmpty()) return null
    val chosen =
      matching.firstOrNull { it.iso == preferredIso && it.priority >= 60 }
        ?: matching.maxByOrNull { it.priority }
        ?: return null
    val rule = ruleByIso[chosen.iso] ?: return null
    val national =
      if (chosen.stripLeadingZero && digits.startsWith("0")) {
        digits.substring(1)
      } else {
        digits
      }
    return buildParsed(digits, rule, national)
  }

  private fun buildParsed(
    raw: String,
    rule: CountryDialRule,
    national: String,
  ): ParsedPhoneNumber {
    val e164 = "+${rule.callingCode}$national"
    val totalDigits = rule.callingCode.length + national.length
    return ParsedPhoneNumber(
      raw = raw,
      e164 = e164,
      countryIso = rule.iso,
      countryName = rule.name,
      callingCode = rule.callingCode,
      nationalNumber = national,
      flagEmoji = isoToFlagEmoji(rule.iso),
      isValid = totalDigits in MIN_E164_DIGITS..MAX_E164_DIGITS,
    )
  }

  private fun emptyResult(raw: String): ParsedPhoneNumber =
    ParsedPhoneNumber(
      raw = raw,
      e164 = "",
      countryIso = "",
      countryName = "",
      callingCode = "",
      nationalNumber = "",
      flagEmoji = "",
      isValid = false,
    )

  private fun isoToFlagEmoji(iso: String): String {
    if (iso.length != 2) return "🌐"
    val upper = iso.uppercase(Locale.US)
    val first = Character.codePointAt(upper, 0) - 0x41 + 0x1F1E6
    val second = Character.codePointAt(upper, 1) - 0x41 + 0x1F1E6
    return String(Character.toChars(first)) + String(Character.toChars(second))
  }

  fun defaultLocaleRegion(): String =
    Locale.getDefault().country?.uppercase(Locale.US).orEmpty()
}
