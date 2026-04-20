package run.toprak.rakam

import org.json.JSONObject

/**
 * Value-typed parsed phone number. Returned by [Rakam.parse] and
 * friends; consumers read fields, then call one of the formatters to
 * render the number in whatever style they need.
 */
data class Number(
    val countryCode:        Int,
    val region:             String,
    val national:           String,
    val extension:          String?,
    val kind:               Rakam.Kind,
    val isValid:            Boolean,
    val isPossible:         Boolean,
    val hasPlus:            Boolean,
    val italianLeadingZero: Boolean,
    val leadingZeros:       Int,
    val rawInput:           String?,
) {

    // ── Formatters ───────────────────────────────────────────────────

    /** Render in the chosen style. */
    @JvmOverloads
    fun formatted(style: Rakam.FormatStyle = Rakam.FormatStyle.E164): String =
        unwrapOutput(NativeBridge.format(Rakam.numberToJson(this), style.wire))

    /** Dial-out format as someone in [callingFromRegion] would write it. */
    fun formatted(callingFromRegion: String): String =
        unwrapOutput(NativeBridge.formatOutOfCountry(
            Rakam.numberToJson(this), callingFromRegion))

    /** Carrier-select dialing (BR/AR style): `<np> <carrier> <grouping>`. */
    fun formattedWithCarrierCode(carrierCode: String): String =
        unwrapOutput(NativeBridge.formatCarrier(
            Rakam.numberToJson(this), carrierCode))

    /**
     * Echoes the retained raw input if this number was produced via
     * [Rakam.parseAndKeepRaw]; otherwise falls back to NATIONAL (or
     * INTERNATIONAL if the original had a `+`).
     */
    val originalFormat: String
        get() = try {
            unwrapOutput(NativeBridge.formatOriginal(Rakam.numberToJson(this)))
        } catch (_: Rakam.RakamException) { "" }

    // ── Queries ──────────────────────────────────────────────────────

    /** `isValid` gated by the exact region match. */
    fun isValid(forRegion: String): Boolean =
        region == forRegion && isValid

    /** Compare against another parsed number. */
    fun compareWith(other: Number): Rakam.MatchKind {
        val thisNsn = this.national
        val otherNsn = other.national
        val thisExt  = this.extension.orEmpty()
        val otherExt = other.extension.orEmpty()

        if (this.countryCode == 0 || other.countryCode == 0
            || thisNsn.isEmpty() || otherNsn.isEmpty())
            return Rakam.MatchKind.NOT_A_NUMBER

        val ccSame  = this.countryCode == other.countryCode
        val nsnSame = thisNsn == otherNsn

        if (ccSame && nsnSame) {
            return if (thisExt == otherExt)
                Rakam.MatchKind.EXACT else Rakam.MatchKind.NSN
        }
        if (nsnSame) return Rakam.MatchKind.NSN

        val longer  = if (thisNsn.length >= otherNsn.length) thisNsn else otherNsn
        val shorter = if (longer === thisNsn) otherNsn else thisNsn
        if (shorter.length >= 7 && longer.length > shorter.length
            && longer.endsWith(shorter))
            return Rakam.MatchKind.SHORT_NSN
        return Rakam.MatchKind.NONE
    }

    private fun unwrapOutput(json: String): String {
        val o = JSONObject(json)
        if (!o.optBoolean("ok", false)) {
            throw Rakam.RakamException(o.optString("error", "format failed"))
        }
        return o.getString("output")
    }
}
