cmake_minimum_required(VERSION 3.22.1)
project(vscodemobile LANGUAGES C CXX)

set(CMAKE_C_STANDARD 11)
set(CMAKE_C_STANDARD_REQUIRED ON)
set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

set(THIRD_PARTY
        third_party/pocketpy/pocketpy.c
        third_party/quickjs/quickjs.c
        third_party/quickjs/dtoa.c
        third_party/quickjs/libregexp.c
        third_party/quickjs/libunicode.c)

add_library(vscmcore SHARED
        core.cpp
        jni.cpp
        runtime.cpp
        mini_c.cpp
        analyze.cpp
        ${THIRD_PARTY})

target_include_directories(vscmcore PRIVATE
        ${CMAKE_CURRENT_SOURCE_DIR}/third_party/pocketpy
        ${CMAKE_CURRENT_SOURCE_DIR}/third_party/quickjs)

target_compile_definitions(vscmcore PRIVATE
        _GNU_SOURCE
        CONFIG_VERSION="2025-12-22")

set_source_files_properties(${THIRD_PARTY} PROPERTIES COMPILE_OPTIONS "-w")

target_compile_options(vscmcore PRIVATE -O2 -fvisibility=hidden -ffunction-sections -fdata-sections -Wall -Wextra)
target_link_options(vscmcore PRIVATE -Wl,--gc-sections -Wl,--strip-all)
target_link_libraries(vscmcore PRIVATE log m)
