# SPDX-License-Identifier: GPL-3.0-or-later
# Builds libtipvoice_asr.so: the JNI bridge (tipvoice_asr.c) linked against tinyasr, which cargo builds from the
# vendored source in native/tinyasr for the ABI Gradle asks for. Needs Rust with the Android targets
# (rustup target add aarch64-linux-android armv7-linux-androideabi x86_64-linux-android).
cmake_minimum_required(VERSION 3.22.1)
project(tipvoice_asr C)

set(TINYASR_DIR ${CMAKE_CURRENT_SOURCE_DIR}/../tinyasr)
if(ANDROID_ABI STREQUAL "arm64-v8a")
    set(RUST_TARGET aarch64-linux-android)
elseif(ANDROID_ABI STREQUAL "armeabi-v7a")
    set(RUST_TARGET armv7-linux-androideabi)
    # tinyasr's 32-bit ARM kernels use NEON, which the NDK assumes for armeabi-v7a but Rust's target leaves off.
    set(RUST_FLAGS "-Ctarget-feature=+neon")
elseif(ANDROID_ABI STREQUAL "x86_64")
    set(RUST_TARGET x86_64-linux-android)
elseif(ANDROID_ABI STREQUAL "x86")
    set(RUST_TARGET i686-linux-android)
else()
    message(FATAL_ERROR "Unsupported ABI ${ANDROID_ABI}")
endif()

find_program(CARGO cargo HINTS $ENV{HOME}/.cargo/bin $ENV{CARGO_HOME}/bin REQUIRED)
set(RUST_TARGET_DIR ${CMAKE_CURRENT_BINARY_DIR}/cargo)
set(TINYASR_LIB ${RUST_TARGET_DIR}/${RUST_TARGET}/release/libtinyasr.a)
file(GLOB_RECURSE TINYASR_SOURCES ${TINYASR_DIR}/src/*.rs)

add_custom_command(
    OUTPUT ${TINYASR_LIB}
    COMMAND ${CMAKE_COMMAND} -E env CARGO_TARGET_DIR=${RUST_TARGET_DIR} "CARGO_ENCODED_RUSTFLAGS=${RUST_FLAGS}"
            ${CARGO} build --release --locked --offline --features c-api --target ${RUST_TARGET}
            --manifest-path ${TINYASR_DIR}/Cargo.toml
    DEPENDS ${TINYASR_SOURCES} ${TINYASR_DIR}/Cargo.toml ${TINYASR_DIR}/Cargo.lock
    COMMENT "cargo build tinyasr for ${RUST_TARGET}"
    VERBATIM)
add_custom_target(tinyasr_rust DEPENDS ${TINYASR_LIB})

add_library(tinyasr STATIC IMPORTED)
set_target_properties(tinyasr PROPERTIES IMPORTED_LOCATION ${TINYASR_LIB})
add_dependencies(tinyasr tinyasr_rust)

add_library(tipvoice_asr SHARED tipvoice_asr.c)
target_include_directories(tipvoice_asr PRIVATE ${TINYASR_DIR}/include)
target_link_libraries(tipvoice_asr tinyasr log m dl)
# 16 KB pages (Android 15+) and only the JNI symbols exported.
target_link_options(tipvoice_asr PRIVATE "-Wl,-z,max-page-size=16384" "-Wl,--gc-sections" "-Wl,--exclude-libs,ALL")
