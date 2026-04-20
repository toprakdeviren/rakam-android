/*
 * rakam_jni.c — JNI bridge over rakam's public C API.
 *
 * Same shape as the WASM shim: JNI calls return JSON strings (the
 * parser_number_t layout never crosses the language boundary), and
 * AsYouTypeFormatter uses opaque handle (jlong pointer).
 *
 * All returned JSON strings live in a thread-local static buffer
 * copied into a freshly-allocated jstring via NewStringUTF, so JVM
 * side can rely on standard GC lifetimes.
 */
#include <jni.h>
#include "rakam.h"

#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <stdint.h>

/* JSON scratch — large enough for the biggest return (supportedRegions
 * list: 254 × ~5 chars = ~1.5 KB; find_numbers with 10 hits: ~3 KB). */
static __thread char g_buf[4096];

/* ── small helpers ──────────────────────────────────────────────────── */

static const char *cstr_or_null(JNIEnv *env, jstring js) {
    if (!js) return NULL;
    return (*env)->GetStringUTFChars(env, js, NULL);
}

static void release_cstr(JNIEnv *env, jstring js, const char *s) {
    if (s) (*env)->ReleaseStringUTFChars(env, js, s);
}

static jstring new_utf(JNIEnv *env, const char *s) {
    return (*env)->NewStringUTF(env, s ? s : "");
}

/* ── JSON emitter / reader, mirrors rakam_wasm.c ────────────────────── */

static void json_escape_into(char *dst, size_t cap, const char *src) {
    size_t o = 0;
    while (*src && o + 2 < cap) {
        char c = *src++;
        if (c == '\\' || c == '"') {
            if (o + 3 >= cap) break;
            dst[o++] = '\\';
            dst[o++] = c;
        } else {
            dst[o++] = c;
        }
    }
    dst[o] = '\0';
}

static int write_number_json(char *out, size_t cap, const rakam_number_t *n) {
    char national[32], extension[32], raw[96], region[8];
    json_escape_into(national,  sizeof(national),  n->national);
    json_escape_into(extension, sizeof(extension), n->extension);
    json_escape_into(raw,       sizeof(raw),       n->raw_input);
    json_escape_into(region,    sizeof(region),    n->region);

    return snprintf(out, cap,
        "\"countryCode\":%u,"
        "\"region\":\"%s\","
        "\"national\":\"%s\","
        "\"extension\":\"%s\","
        "\"type\":%d,"
        "\"isValid\":%s,"
        "\"isPossible\":%s,"
        "\"hasPlus\":%s,"
        "\"italianLeadingZero\":%s,"
        "\"leadingZeros\":%u,"
        "\"rawInput\":\"%s\"",
        (unsigned)n->country_code, region, national, extension,
        (int)n->type,
        n->is_valid             ? "true" : "false",
        n->is_possible          ? "true" : "false",
        n->has_plus             ? "true" : "false",
        n->italian_leading_zero ? "true" : "false",
        (unsigned)n->number_of_leading_zeros, raw);
}

static size_t read_json_string(const char *json, const char *key,
                                char *field, size_t cap) {
    char needle[32];
    int nkeys = snprintf(needle, sizeof(needle), "\"%s\":\"", key);
    if (nkeys < 0) return 0;
    const char *p = strstr(json, needle);
    if (!p) { field[0] = '\0'; return 0; }
    p += nkeys;
    size_t i = 0;
    while (p[i] && p[i] != '"' && i < cap - 1) { field[i] = p[i]; ++i; }
    field[i] = '\0';
    return i;
}

static void read_number_json(const char *json, rakam_number_t *n) {
    memset(n, 0, sizeof(*n));
    const char *p;
    if ((p = strstr(json, "\"countryCode\":")) != NULL) {
        unsigned u = 0; sscanf(p + 14, "%u", &u); n->country_code = (uint16_t)u;
    }
    if ((p = strstr(json, "\"type\":")) != NULL) {
        int t = 0; sscanf(p + 7, "%d", &t); n->type = (rakam_type_t)t;
    }
    if ((p = strstr(json, "\"leadingZeros\":")) != NULL) {
        unsigned u = 0; sscanf(p + 15, "%u", &u);
        n->number_of_leading_zeros = (uint8_t)u;
    }
    n->is_valid             = strstr(json, "\"isValid\":true")            != NULL;
    n->is_possible          = strstr(json, "\"isPossible\":true")         != NULL;
    n->has_plus             = strstr(json, "\"hasPlus\":true")            != NULL;
    n->italian_leading_zero = strstr(json, "\"italianLeadingZero\":true") != NULL;

    read_json_string(json, "region",    n->region,    sizeof(n->region));
    n->national_len  = (uint8_t)read_json_string(json, "national",  n->national,  sizeof(n->national));
    n->extension_len = (uint8_t)read_json_string(json, "extension", n->extension, sizeof(n->extension));
    n->raw_input_len = (uint8_t)read_json_string(json, "rawInput",  n->raw_input, sizeof(n->raw_input));
}

#define RETURN_JSON_ERR(msg) do {                                        \
    snprintf(g_buf, sizeof(g_buf), "{\"ok\":false,\"error\":\"%s\"}", msg); \
    return new_utf(env, g_buf);                                          \
} while (0)

/* ── JNI exports ────────────────────────────────────────────────────── */

#define JNI_EXPORT(ret, name) \
    JNIEXPORT ret JNICALL Java_run_toprak_rakam_NativeBridge_ ## name

JNI_EXPORT(jstring, parse)(JNIEnv *env, jobject self,
                            jstring jInput, jstring jRegion) {
    (void)self;
    const char *input  = cstr_or_null(env, jInput);
    const char *region = cstr_or_null(env, jRegion);
    const char *r = (region && *region) ? region : NULL;

    rakam_number_t n;
    rakam_status_t s = rakam_parse(input, strlen(input), r, &n);

    release_cstr(env, jInput,  input);
    release_cstr(env, jRegion, region);

    if (s != RAKAM_OK) RETURN_JSON_ERR(rakam_status_string(s));
    int o = snprintf(g_buf, sizeof(g_buf), "{\"ok\":true,");
    o += write_number_json(g_buf + o, sizeof(g_buf) - o, &n);
    snprintf(g_buf + o, sizeof(g_buf) - o, "}");
    return new_utf(env, g_buf);
}

JNI_EXPORT(jstring, parseKeepRaw)(JNIEnv *env, jobject self,
                                   jstring jInput, jstring jRegion) {
    (void)self;
    const char *input  = cstr_or_null(env, jInput);
    const char *region = cstr_or_null(env, jRegion);
    const char *r = (region && *region) ? region : NULL;

    rakam_number_t n;
    rakam_status_t s = rakam_parse_and_keep_raw(input, strlen(input), r, &n);

    release_cstr(env, jInput,  input);
    release_cstr(env, jRegion, region);

    if (s != RAKAM_OK) RETURN_JSON_ERR(rakam_status_string(s));
    int o = snprintf(g_buf, sizeof(g_buf), "{\"ok\":true,");
    o += write_number_json(g_buf + o, sizeof(g_buf) - o, &n);
    snprintf(g_buf + o, sizeof(g_buf) - o, "}");
    return new_utf(env, g_buf);
}

static rakam_format_t style_from_string(const char *s) {
    if (!s) return RAKAM_FMT_E164;
    if (strcmp(s, "e164") == 0)          return RAKAM_FMT_E164;
    if (strcmp(s, "international") == 0) return RAKAM_FMT_INTERNATIONAL;
    if (strcmp(s, "national") == 0)      return RAKAM_FMT_NATIONAL;
    if (strcmp(s, "rfc3966") == 0)       return RAKAM_FMT_RFC3966;
    return RAKAM_FMT_E164;
}

JNI_EXPORT(jstring, format)(JNIEnv *env, jobject self,
                             jstring jNumber, jstring jStyle) {
    (void)self;
    const char *num   = cstr_or_null(env, jNumber);
    const char *style = cstr_or_null(env, jStyle);

    rakam_number_t n;
    read_number_json(num, &n);
    char out[RAKAM_MAX_FORMATTED];
    size_t out_len = 0;
    rakam_status_t s = rakam_format(&n, style_from_string(style),
                                     out, sizeof(out), &out_len);

    release_cstr(env, jNumber, num);
    release_cstr(env, jStyle,  style);

    if (s != RAKAM_OK) RETURN_JSON_ERR(rakam_status_string(s));
    snprintf(g_buf, sizeof(g_buf), "{\"ok\":true,\"output\":\"%s\"}", out);
    return new_utf(env, g_buf);
}

JNI_EXPORT(jstring, formatOutOfCountry)(JNIEnv *env, jobject self,
                                         jstring jNumber, jstring jFrom) {
    (void)self;
    const char *num  = cstr_or_null(env, jNumber);
    const char *from = cstr_or_null(env, jFrom);

    rakam_number_t n;
    read_number_json(num, &n);
    char out[RAKAM_MAX_FORMATTED];
    size_t out_len = 0;
    rakam_status_t s = rakam_format_out_of_country(&n, from,
                                                    out, sizeof(out), &out_len);

    release_cstr(env, jNumber, num);
    release_cstr(env, jFrom,   from);

    if (s != RAKAM_OK) RETURN_JSON_ERR(rakam_status_string(s));
    snprintf(g_buf, sizeof(g_buf), "{\"ok\":true,\"output\":\"%s\"}", out);
    return new_utf(env, g_buf);
}

JNI_EXPORT(jstring, formatCarrier)(JNIEnv *env, jobject self,
                                    jstring jNumber, jstring jCarrier) {
    (void)self;
    const char *num     = cstr_or_null(env, jNumber);
    const char *carrier = cstr_or_null(env, jCarrier);

    rakam_number_t n;
    read_number_json(num, &n);
    char out[RAKAM_MAX_FORMATTED];
    size_t out_len = 0;
    rakam_status_t s = rakam_format_with_carrier_code(&n, carrier,
                                                       out, sizeof(out), &out_len);

    release_cstr(env, jNumber,  num);
    release_cstr(env, jCarrier, carrier);

    if (s != RAKAM_OK) RETURN_JSON_ERR(rakam_status_string(s));
    snprintf(g_buf, sizeof(g_buf), "{\"ok\":true,\"output\":\"%s\"}", out);
    return new_utf(env, g_buf);
}

JNI_EXPORT(jstring, formatOriginal)(JNIEnv *env, jobject self,
                                     jstring jNumber) {
    (void)self;
    const char *num = cstr_or_null(env, jNumber);
    rakam_number_t n;
    read_number_json(num, &n);
    char out[RAKAM_MAX_FORMATTED];
    size_t out_len = 0;
    rakam_status_t s = rakam_format_in_original(&n, out, sizeof(out), &out_len);

    release_cstr(env, jNumber, num);

    if (s != RAKAM_OK) RETURN_JSON_ERR(rakam_status_string(s));
    snprintf(g_buf, sizeof(g_buf), "{\"ok\":true,\"output\":\"%s\"}", out);
    return new_utf(env, g_buf);
}

JNI_EXPORT(jstring, exampleNumber)(JNIEnv *env, jobject self,
                                    jstring jRegion, jint kind) {
    (void)self;
    const char *region = cstr_or_null(env, jRegion);
    rakam_number_t n;
    rakam_status_t s = rakam_get_example_number(region, (rakam_type_t)kind, &n);
    release_cstr(env, jRegion, region);

    if (s != RAKAM_OK) RETURN_JSON_ERR(rakam_status_string(s));
    int o = snprintf(g_buf, sizeof(g_buf), "{\"ok\":true,");
    o += write_number_json(g_buf + o, sizeof(g_buf) - o, &n);
    snprintf(g_buf + o, sizeof(g_buf) - o, "}");
    return new_utf(env, g_buf);
}

JNI_EXPORT(jint, countryCodeForRegion)(JNIEnv *env, jobject self,
                                         jstring jRegion) {
    (void)self;
    const char *region = cstr_or_null(env, jRegion);
    int cc = (int)rakam_country_code_for_region(region);
    release_cstr(env, jRegion, region);
    return cc;
}

JNI_EXPORT(jstring, mainRegionForCountryCode)(JNIEnv *env, jobject self,
                                                jint cc) {
    (void)self;
    const char *r = rakam_main_region_for_country_code((uint16_t)cc);
    return new_utf(env, r ? r : "");
}

static void append_region_cb(const char *region, uint16_t cc, void *ctx) {
    (void)cc;
    size_t *off = (size_t *)ctx;
    int w = snprintf(g_buf + *off, sizeof(g_buf) - *off,
                     "%s\"%s\"", *off > 1 ? "," : "", region);
    if (w > 0) *off += (size_t)w;
}

JNI_EXPORT(jstring, supportedRegions)(JNIEnv *env, jobject self) {
    (void)self;
    size_t off = 1;
    g_buf[0] = '[';
    rakam_iterate_regions(append_region_cb, &off);
    if (off + 2 < sizeof(g_buf)) {
        g_buf[off++] = ']';
        g_buf[off] = '\0';
    }
    return new_utf(env, g_buf);
}

JNI_EXPORT(jboolean, isValidShort)(JNIEnv *env, jobject self,
                                    jstring jDigits, jstring jRegion) {
    (void)self;
    const char *d = cstr_or_null(env, jDigits);
    const char *r = cstr_or_null(env, jRegion);
    jboolean result = rakam_is_valid_short_number(d, strlen(d), r) ? JNI_TRUE : JNI_FALSE;
    release_cstr(env, jDigits, d);
    release_cstr(env, jRegion, r);
    return result;
}

JNI_EXPORT(jboolean, isEmergency)(JNIEnv *env, jobject self,
                                   jstring jDigits, jstring jRegion) {
    (void)self;
    const char *d = cstr_or_null(env, jDigits);
    const char *r = cstr_or_null(env, jRegion);
    jboolean result = rakam_is_emergency_number(d, strlen(d), r) ? JNI_TRUE : JNI_FALSE;
    release_cstr(env, jDigits, d);
    release_cstr(env, jRegion, r);
    return result;
}

typedef struct {
    size_t off;
    int    count;
} find_ctx_t;

static void find_append(const rakam_match_result_t *m, void *ctx) {
    find_ctx_t *fc = (find_ctx_t *)ctx;
    size_t cap = sizeof(g_buf) - fc->off;
    int w = snprintf(g_buf + fc->off, cap,
                     "%s{\"start\":%zu,\"length\":%zu,",
                     fc->count ? "," : "", m->start, m->length);
    if (w < 0 || (size_t)w >= cap) return;
    fc->off += (size_t)w;
    int more = write_number_json(g_buf + fc->off, sizeof(g_buf) - fc->off,
                                  &m->number);
    if (more < 0) return;
    fc->off += (size_t)more;
    if (fc->off + 1 < sizeof(g_buf)) g_buf[fc->off++] = '}';
    fc->count++;
}

JNI_EXPORT(jstring, findNumbers)(JNIEnv *env, jobject self,
                                   jstring jText, jstring jRegion) {
    (void)self;
    const char *text   = cstr_or_null(env, jText);
    const char *region = cstr_or_null(env, jRegion);
    const char *r = (region && *region) ? region : NULL;

    find_ctx_t fc = { .off = 1, .count = 0 };
    g_buf[0] = '[';
    rakam_find_numbers(text, strlen(text), r, find_append, &fc);
    if (fc.off + 2 < sizeof(g_buf)) {
        g_buf[fc.off++] = ']';
        g_buf[fc.off] = '\0';
    }

    release_cstr(env, jText,   text);
    release_cstr(env, jRegion, region);

    return new_utf(env, g_buf);
}

/* ── AsYouTypeFormatter (handle-based) ──────────────────────────────── */

JNI_EXPORT(jlong, aytfNew)(JNIEnv *env, jobject self, jstring jRegion) {
    (void)self;
    const char *region = cstr_or_null(env, jRegion);
    rakam_aytf_t *f = malloc(sizeof(*f));
    if (f) rakam_aytf_init(f, region);
    release_cstr(env, jRegion, region);
    return (jlong)(uintptr_t)f;
}

JNI_EXPORT(jstring, aytfInput)(JNIEnv *env, jobject self,
                                jlong handle, jint ch) {
    (void)self;
    if (!handle) return new_utf(env, "");
    const char *out = rakam_aytf_input((rakam_aytf_t *)(uintptr_t)handle, (char)ch);
    return new_utf(env, out ? out : "");
}

JNI_EXPORT(void, aytfReset)(JNIEnv *env, jobject self, jlong handle) {
    (void)env; (void)self;
    if (handle) rakam_aytf_clear((rakam_aytf_t *)(uintptr_t)handle);
}

JNI_EXPORT(void, aytfFree)(JNIEnv *env, jobject self, jlong handle) {
    (void)env; (void)self;
    if (handle) free((rakam_aytf_t *)(uintptr_t)handle);
}
