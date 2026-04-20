# rakam for Android

Android library wrapping [rakam](https://github.com/toprakdeviren/rakam) —
the regex-free, heap-free, SIMD phone-number parser — as an AAR with a
Kotlin-first public API.

Ships as native libraries for `arm64-v8a` and `x86_64` plus a thin
Kotlin wrapper over JNI. No runtime metadata download — every region,
format, validation rule, and short number lives inside the `.so`.

## Installation

(pending first release)

```kotlin
// settings.gradle.kts
dependencyResolutionManagement {
    repositories {
        maven("https://jitpack.io")
    }
}

// module build.gradle.kts
dependencies {
    implementation("com.github.toprakdeviren:rakam-android:0.1.0")
}
```

## Usage

```kotlin
import run.toprak.rakam.Rakam
import run.toprak.rakam.AsYouTypeFormatter

val n = Rakam.parse("+90 (532) 123-45.67")
// countryCode=90, region=TR, national=5321234567, isValid=true, ...

n.formatted(Rakam.FormatStyle.NATIONAL)            // "0532 123 45 67"
n.formatted(Rakam.FormatStyle.INTERNATIONAL)       // "+90 532 123 45 67"
n.formatted("US")                                  // out-of-country
n.formattedWithCarrierCode("15")                   // BR/AR style

// progressive input formatting
AsYouTypeFormatter("US").use { f ->
    f.input('4')   // "4"
    f.input('1')   // "41"
    f.input('5')   // "415"
    f.input('5')   // "(415) 5"
}

// free-text scanning
Rakam.findNumbers("Call +14155552671 or +442079460958").forEach {
    println("${it.start}..${it.start + it.length}: ${it.number.countryCode}")
}

// emergency / short numbers
Rakam.isEmergencyNumber("911", "US")               // true
Rakam.isEmergencyNumber("112", "TR")               // true
```

## Public API

```kotlin
object Rakam {
    fun parse(input: String, region: String? = null): Number
    fun parseAndKeepRaw(input: String, region: String? = null): Number

    fun countryCodeForRegion(region: String): Int?
    fun mainRegionForCountryCode(cc: Int): String?
    fun supportedRegions(): List<String>
    fun exampleNumber(region: String, kind: Kind = Kind.UNKNOWN): Number

    fun isValidShortNumber(digits: String, region: String): Boolean
    fun isEmergencyNumber(digits: String, region: String): Boolean

    fun findNumbers(text: String, region: String? = null): List<Match>

    enum class Kind         { UNKNOWN, FIXED_LINE, MOBILE, FIXED_OR_MOBILE,
                              TOLL_FREE, PREMIUM_RATE, SHARED_COST, VOIP,
                              PERSONAL, PAGER, UAN, VOICEMAIL }
    enum class FormatStyle  { E164, INTERNATIONAL, NATIONAL, RFC3966 }
    enum class MatchKind    { NOT_A_NUMBER, NONE, SHORT_NSN, NSN, EXACT }

    class RakamException(message: String) : RuntimeException(message)
    data class Match(val start: Int, val length: Int, val number: Number)
}

data class Number(
    val countryCode: Int, val region: String, val national: String,
    val extension: String?, val kind: Rakam.Kind,
    val isValid: Boolean, val isPossible: Boolean, val hasPlus: Boolean,
    val italianLeadingZero: Boolean, val leadingZeros: Int,
    val rawInput: String?,
) {
    fun formatted(style: Rakam.FormatStyle = Rakam.FormatStyle.E164): String
    fun formatted(callingFromRegion: String): String
    fun formattedWithCarrierCode(carrierCode: String): String
    val originalFormat: String
    fun isValid(forRegion: String): Boolean
    fun compareWith(other: Number): Rakam.MatchKind
}

class AsYouTypeFormatter(region: String) : AutoCloseable {
    fun input(ch: Char): String
    fun reset()
    override fun close()
}
```

## Platforms

- `minSdk 21` (Android 5.0+), `compileSdk 34`
- ABIs: `arm64-v8a`, `x86_64`
- Kotlin-first, Java-callable (all static methods use `@JvmStatic`)

`armeabi-v7a` is excluded on purpose — rakam's NEON path uses AArch64
intrinsics. Re-enable by gating them with `#if defined(__aarch64__)`
if 32-bit ARM support is required.

## Building locally

The CMake build expects sibling source trees at `../rakam/` and
`../decoder/`:

```
parse_phone_number/
  rakam/
  decoder/
  rakam-android/    ← this project
```

Then:

```sh
./gradlew assembleRelease        # produces rakam/build/outputs/aar/rakam-release.aar
./gradlew :rakam:connectedAndroidTest   # runs instrumented tests on device/emulator
```

Requires Android Studio Hedgehog+ (or Gradle 8.13 + NDK r26 + CMake 3.22.1).

## Size

| Artifact                     | Size   |
|------------------------------|--------|
| `rakam-release.aar`          | 646 KB |
| `librakam_jni.so` (arm64-v8a)| 891 KB |
| `librakam_jni.so` (x86_64)   | 892 KB |

## Tests

`RakamInstrumentedTest.kt` mirrors the Apple XCTest + Node test suites
one-for-one (parse, format, extension, letterphone, NANPA
disambiguation, AYT, finder, short numbers, error paths). Run on a
real device or emulator via `./gradlew :rakam:connectedAndroidTest`.

## License

MIT.
