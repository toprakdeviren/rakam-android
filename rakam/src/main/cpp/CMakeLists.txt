# CMakeLists.txt — builds librakam_jni.so for each Android ABI.
#
# Sources come from sibling rakam/ and decoder/ source trees. The
# jni shim (rakam_jni.c) lives next to this file. Everything gets
# linked into a single .so dropped into the AAR under jni/<abi>/.

cmake_minimum_required(VERSION 3.22)
project(rakam_jni C)

set(CMAKE_C_STANDARD 11)
set(CMAKE_C_STANDARD_REQUIRED ON)

add_compile_options(
    -O3
    -fPIC
    -ffunction-sections
    -fdata-sections
    -Wno-missing-field-initializers
    -Wno-unused-parameter
    -Wno-unused-function
)
add_compile_definitions(_GNU_SOURCE)

# Locate sibling source trees. The directory layout is:
#   parse_phone_number/
#     rakam/                  ← C library
#     decoder/                ← Unicode helpers
#     rakam-android/          ← this repo
set(PROJECT_GROUP_ROOT ${CMAKE_CURRENT_SOURCE_DIR}/../../../../..)
set(RAKAM_ROOT   ${PROJECT_GROUP_ROOT}/rakam)
set(DECODER_ROOT ${PROJECT_GROUP_ROOT}/decoder)

if(NOT EXISTS ${RAKAM_ROOT}/include/rakam.h)
    message(FATAL_ERROR
        "Cannot locate rakam source at ${RAKAM_ROOT}. "
        "Set RAKAM_ROOT, or clone rakam as a sibling of rakam-android.")
endif()
if(NOT EXISTS ${DECODER_ROOT}/include/decoder.h)
    message(FATAL_ERROR
        "Cannot locate decoder source at ${DECODER_ROOT}.")
endif()

# Source globs — mirror the emcc build script set.
file(GLOB RAKAM_SRC   CONFIGURE_DEPENDS ${RAKAM_ROOT}/src/*.c)
file(GLOB RAKAM_GEN   CONFIGURE_DEPENDS ${RAKAM_ROOT}/generated/*.c)
file(GLOB_RECURSE DECODER_SRC CONFIGURE_DEPENDS ${DECODER_ROOT}/src/*.c)
list(FILTER DECODER_SRC EXCLUDE REGEX ".*async_streaming.*")
list(FILTER DECODER_SRC EXCLUDE REGEX ".*_demo\\.c$")
list(FILTER DECODER_SRC EXCLUDE REGEX ".*_example\\.c$")
# Android NDK hides aligned_alloc until API 28; memory_pool.c isn't on
# the UTF-8 validation / digit-lookup path we actually consume, so drop it.
list(FILTER DECODER_SRC EXCLUDE REGEX ".*memory_pool\\.c$")
file(GLOB DECODER_GEN CONFIGURE_DEPENDS ${DECODER_ROOT}/generated/lut/*.c)

add_library(rakam_jni SHARED
    rakam_jni.c
    ${RAKAM_SRC}
    ${RAKAM_GEN}
    ${DECODER_SRC}
    ${DECODER_GEN}
)

target_include_directories(rakam_jni PRIVATE
    ${RAKAM_ROOT}/include
    ${RAKAM_ROOT}/generated
    ${RAKAM_ROOT}/src
    ${DECODER_ROOT}/include
    ${DECODER_ROOT}/include/decoder
    ${DECODER_ROOT}/src
    ${DECODER_ROOT}/src/api
    ${DECODER_ROOT}/src/core
    ${DECODER_ROOT}/src/platform
    ${DECODER_ROOT}/src/internal
    ${DECODER_ROOT}/src/algorithms
    ${DECODER_ROOT}/src/utils
    ${DECODER_ROOT}/generated/lut
    ${DECODER_ROOT}/generated/enums
)

# Android linker flags: strip unused sections to shrink the .so.
target_link_options(rakam_jni PRIVATE
    -Wl,--gc-sections
    -Wl,--strip-all
)

# Android NDK: -llog for android_log_write hooks if we ever add them.
target_link_libraries(rakam_jni PRIVATE log)
