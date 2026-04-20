package run.toprak.rakam

/**
 * JNI facade — the only class that declares `external` methods. All
 * Kotlin-facing types live in the sibling files and route through
 * this object. Kept package-private to prevent callers from touching
 * the raw JSON / handle API directly.
 */
internal object NativeBridge {
    init { System.loadLibrary("rakam_jni") }

    external fun parse(input: String, region: String?): String
    external fun parseKeepRaw(input: String, region: String?): String

    external fun format(numberJson: String, style: String): String
    external fun formatOutOfCountry(numberJson: String, callingFrom: String): String
    external fun formatCarrier(numberJson: String, carrierCode: String): String
    external fun formatOriginal(numberJson: String): String

    external fun exampleNumber(region: String, kind: Int): String

    external fun countryCodeForRegion(region: String): Int
    external fun mainRegionForCountryCode(cc: Int): String
    external fun supportedRegions(): String

    external fun isValidShort(digits: String, region: String): Boolean
    external fun isEmergency(digits: String, region: String): Boolean

    external fun findNumbers(text: String, region: String?): String

    external fun aytfNew(region: String): Long
    external fun aytfInput(handle: Long, ch: Int): String
    external fun aytfReset(handle: Long)
    external fun aytfFree(handle: Long)
}
