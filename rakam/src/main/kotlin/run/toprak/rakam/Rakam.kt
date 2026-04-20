package run.toprak.rakam

import org.json.JSONArray
import org.json.JSONObject

/**
 * Rakam — regex-free, heap-free phone-number parser backed by the
 * sibling C library. Entry points live on this object; data flows
 * through the `Number` data class.
 *
 *     val n = Rakam.parse("+90 (532) 123-45.67")
 *     n.formatted(Rakam.FormatStyle.NATIONAL)      // "0532 123 45 67"
 *
 * Every static method is thread-safe because the underlying C core
 * is read-only after `rakam_init`, which runs once on first JNI
 * call via pthread_once.
 */
object Rakam {

    // ── Enums ────────────────────────────────────────────────────────

    /** Phone-number classification produced by strict validation. */
    enum class Kind(internal val rawValue: Int) {
        UNKNOWN        (0),
        FIXED_LINE     (1),
        MOBILE         (2),
        FIXED_OR_MOBILE(3),
        TOLL_FREE      (4),
        PREMIUM_RATE   (5),
        SHARED_COST    (6),
        VOIP           (7),
        PERSONAL       (8),
        PAGER          (9),
        UAN            (10),
        VOICEMAIL      (11);

        companion object {
            fun fromRaw(raw: Int): Kind =
                entries.firstOrNull { it.rawValue == raw } ?: UNKNOWN
        }
    }

    enum class FormatStyle(internal val wire: String) {
        E164         ("e164"),
        INTERNATIONAL("international"),
        NATIONAL     ("national"),
        RFC3966      ("rfc3966"),
    }

    /** Strength of a comparison between two numbers. */
    enum class MatchKind { NOT_A_NUMBER, NONE, SHORT_NSN, NSN, EXACT }

    /** Thrown on parse / format failures. */
    class RakamException(message: String) : RuntimeException(message)

    // ── Parsing ──────────────────────────────────────────────────────

    /**
     * Parse a phone number. Pass [region] to parse national-form input
     * (without a leading `+`).
     *
     * @throws RakamException when parsing fails.
     */
    @JvmStatic @JvmOverloads
    fun parse(input: String, region: String? = null): Number {
        val json = NativeBridge.parse(input, region)
        return numberFromJson(json)
    }

    /** Like [parse] but retains the raw input on the returned [Number]. */
    @JvmStatic @JvmOverloads
    fun parseAndKeepRaw(input: String, region: String? = null): Number {
        val json = NativeBridge.parseKeepRaw(input, region)
        return numberFromJson(json)
    }

    // ── Metadata queries ─────────────────────────────────────────────

    /** ITU calling code for an ISO region (e.g. "TR" → 90). */
    @JvmStatic
    fun countryCodeForRegion(region: String): Int? =
        NativeBridge.countryCodeForRegion(region).takeIf { it != 0 }

    /** Main-for-code ISO region id of a calling code (e.g. 1 → "US"). */
    @JvmStatic
    fun mainRegionForCountryCode(cc: Int): String? =
        NativeBridge.mainRegionForCountryCode(cc).takeIf { it.isNotEmpty() }

    @JvmStatic
    fun supportedRegions(): List<String> {
        val arr = JSONArray(NativeBridge.supportedRegions())
        return List(arr.length()) { arr.getString(it) }
    }

    /** Look up an example number for a region (and optional [kind]). */
    @JvmStatic @JvmOverloads
    fun exampleNumber(region: String, kind: Kind = Kind.UNKNOWN): Number {
        val json = NativeBridge.exampleNumber(region, kind.rawValue)
        return numberFromJson(json)
    }

    // ── Short numbers ────────────────────────────────────────────────

    /**
     * `true` when [digits] is a valid short code in [region].
     * Expects ASCII digits — no `+` or separators.
     */
    @JvmStatic
    fun isValidShortNumber(digits: String, region: String): Boolean =
        NativeBridge.isValidShort(digits, region)

    @JvmStatic
    fun isEmergencyNumber(digits: String, region: String): Boolean =
        NativeBridge.isEmergency(digits, region)

    // ── Free-text finder ─────────────────────────────────────────────

    data class Match(
        val start:  Int,
        val length: Int,
        val number: Number,
    )

    @JvmStatic @JvmOverloads
    fun findNumbers(text: String, region: String? = null): List<Match> {
        val arr = JSONArray(NativeBridge.findNumbers(text, region))
        return List(arr.length()) { i ->
            val o = arr.getJSONObject(i)
            Match(
                start  = o.getInt("start"),
                length = o.getInt("length"),
                number = numberFromJsonObject(o),
            )
        }
    }

    // ── Internals ────────────────────────────────────────────────────

    internal fun numberFromJson(json: String): Number {
        val o = JSONObject(json)
        if (!o.optBoolean("ok", false)) {
            throw RakamException(o.optString("error", "unknown error"))
        }
        return numberFromJsonObject(o)
    }

    private fun numberFromJsonObject(o: JSONObject): Number = Number(
        countryCode        = o.getInt("countryCode"),
        region             = o.getString("region"),
        national           = o.getString("national"),
        extension          = o.getString("extension").takeIf { it.isNotEmpty() },
        kind               = Kind.fromRaw(o.getInt("type")),
        isValid            = o.getBoolean("isValid"),
        isPossible         = o.getBoolean("isPossible"),
        hasPlus            = o.getBoolean("hasPlus"),
        italianLeadingZero = o.getBoolean("italianLeadingZero"),
        leadingZeros       = o.getInt("leadingZeros"),
        rawInput           = o.getString("rawInput").takeIf { it.isNotEmpty() },
    )

    internal fun numberToJson(n: Number): String = JSONObject().apply {
        put("countryCode",        n.countryCode)
        put("region",              n.region)
        put("national",            n.national)
        put("extension",           n.extension ?: "")
        put("type",                n.kind.rawValue)
        put("isValid",             n.isValid)
        put("isPossible",          n.isPossible)
        put("hasPlus",             n.hasPlus)
        put("italianLeadingZero",  n.italianLeadingZero)
        put("leadingZeros",        n.leadingZeros)
        put("rawInput",            n.rawInput ?: "")
    }.toString()
}
