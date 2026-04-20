package run.toprak.rakam

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Runs on-device / on-emulator — the JNI .so only loads on an Android
 * runtime, so these aren't pure JVM unit tests. Mirrors the Swift
 * smoke-test suite one-to-one.
 *
 * Run via:
 *     ./gradlew :rakam:connectedAndroidTest
 */
@RunWith(AndroidJUnit4::class)
class RakamInstrumentedTest {

    // ── parse + format ──────────────────────────────────────────────

    @Test fun parseInternational() {
        val n = Rakam.parse("+90 (532) 123-45.67")
        assertEquals(90, n.countryCode)
        assertEquals("TR", n.region)
        assertEquals("5321234567", n.national)
        assertTrue(n.isValid)
        assertTrue(n.hasPlus)
        assertEquals(Rakam.Kind.MOBILE, n.kind)
    }

    @Test fun parseNational() {
        val n = Rakam.parse("0532 123 45 67", "TR")
        assertEquals(90, n.countryCode)
        assertEquals("5321234567", n.national)
    }

    @Test fun formatAllStyles() {
        val n = Rakam.parse("+14155552671")
        assertEquals("+14155552671",          n.formatted(Rakam.FormatStyle.E164))
        assertEquals("(415) 555-2671",        n.formatted(Rakam.FormatStyle.NATIONAL))
        assertEquals("+1 415-555-2671",       n.formatted(Rakam.FormatStyle.INTERNATIONAL))
        assertEquals("tel:+1-415-555-2671",   n.formatted(Rakam.FormatStyle.RFC3966))
    }

    @Test fun outOfCountryAndCarrier() {
        val tr = Rakam.parse("+905321234567")
        assertEquals("011 90 532 123 45 67", tr.formatted("US"))
        val br = Rakam.parse("+5511961234567")
        assertTrue(br.formattedWithCarrierCode("15").contains("15"))
    }

    @Test fun extension() {
        val n = Rakam.parse("+1 415 555 1234 ext 567")
        assertEquals("567", n.extension)
        assertEquals("tel:+1-415-555-1234;ext=567",
                     n.formatted(Rakam.FormatStyle.RFC3966))
    }

    @Test fun letterphone() {
        val n = Rakam.parse("1-800-FLOWERS", "US")
        assertEquals("8003569377", n.national)
    }

    @Test fun rawInputRoundTrip() {
        val raw = "+90 (532) 123-45.67"
        val n = Rakam.parseAndKeepRaw(raw)
        assertEquals(raw, n.rawInput)
        assertEquals(raw, n.originalFormat)
    }

    // ── registry ────────────────────────────────────────────────────

    @Test fun countryCodeLookups() {
        assertEquals(90, Rakam.countryCodeForRegion("TR"))
        assertEquals(1,  Rakam.countryCodeForRegion("US"))
        assertNull      (Rakam.countryCodeForRegion("ZZ"))

        assertEquals("TR", Rakam.mainRegionForCountryCode(90))
        assertEquals("US", Rakam.mainRegionForCountryCode(1))
        assertNull        (Rakam.mainRegionForCountryCode(999))
    }

    @Test fun supportedRegions() {
        val regions = Rakam.supportedRegions()
        assertTrue(regions.size > 200)
        assertTrue("TR" in regions)
        assertTrue("US" in regions)
    }

    @Test fun exampleNumber() {
        val ex = Rakam.exampleNumber("TR", Rakam.Kind.MOBILE)
        assertEquals(90, ex.countryCode)
        assertEquals("TR", ex.region)
        assertTrue(ex.national.isNotEmpty())
    }

    // ── compare ─────────────────────────────────────────────────────

    @Test fun compare() {
        val a = Rakam.parse("+905321234567")
        val b = Rakam.parse("+905321234567")
        assertEquals(Rakam.MatchKind.EXACT, a.compareWith(b))

        val c = Rakam.parse("+442079460958")
        assertEquals(Rakam.MatchKind.NONE, a.compareWith(c))
    }

    // ── short numbers ───────────────────────────────────────────────

    @Test fun shortNumbers() {
        assertTrue (Rakam.isEmergencyNumber("911", "US"))
        assertTrue (Rakam.isEmergencyNumber("112", "TR"))
        assertTrue (Rakam.isValidShortNumber("411", "US"))
        assertFalse(Rakam.isEmergencyNumber("411", "US"))
    }

    // ── AsYouType ───────────────────────────────────────────────────

    @Test fun asYouType_US() = AsYouTypeFormatter("US").use { f ->
        assertEquals("4",        f.input('4'))
        assertEquals("41",       f.input('1'))
        assertEquals("415",      f.input('5'))
        assertEquals("(415) 5",  f.input('5'))
        f.input('5'); f.input('5'); f.input('2'); f.input('6'); f.input('7')
        assertEquals("(415) 555-2671", f.input('1'))
    }

    @Test fun asYouType_TR_stripsNationalPrefix() =
        AsYouTypeFormatter("TR").use { f ->
            assertEquals("", f.input('0'))
            assertEquals("5", f.input('5'))
        }

    // ── findNumbers ─────────────────────────────────────────────────

    @Test fun findNumbers() {
        val text = "Either +1 415 555 2671 or +44 20 7946 0958 works."
        val hits = Rakam.findNumbers(text)
        assertEquals(2, hits.size)
        assertEquals(1,  hits[0].number.countryCode)
        assertEquals(44, hits[1].number.countryCode)
    }

    // ── error paths ─────────────────────────────────────────────────

    @Test(expected = Rakam.RakamException::class)
    fun throwsOnEmptyInput() { Rakam.parse("") }

    @Test(expected = Rakam.RakamException::class)
    fun throwsOnUnknownCountry() { Rakam.parse("1") }
}
