cmake_minimum_required(VERSION 3.22.1)
project(emre_rclone LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_C_STANDARD 11)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)

# Bundled Rclone (Go c-shared librclone.so + JNI bridge libemre_rclone.so)
get_filename_component(_RCLONE_ANDROID_DIR "${CMAKE_CURRENT_LIST_DIR}/../../../../third_party/rclone-android/${ANDROID_ABI}" ABSOLUTE)
if (EXISTS "${_RCLONE_ANDROID_DIR}/lib/librclone.so" AND EXISTS "${_RCLONE_ANDROID_DIR}/include/librclone.h")
    message(STATUS "Building libemre_rclone.so linked against librclone.so at ${_RCLONE_ANDROID_DIR}")
    add_library(rclone_go SHARED IMPORTED)
    set_target_properties(rclone_go PROPERTIES
        IMPORTED_LOCATION "${_RCLONE_ANDROID_DIR}/lib/librclone.so"
    )
    add_library(emre_rclone SHARED
        rclone_jni.cpp
    )
    target_include_directories(emre_rclone PRIVATE
        "${_RCLONE_ANDROID_DIR}/include"
    )
    target_compile_options(emre_rclone PRIVATE
        -O2
        -fvisibility=hidden
    )
    target_link_options(emre_rclone PRIVATE
        -Wl,--strip-debug
        -Wl,-z,max-page-size=16384
        -Wl,-z,common-page-size=16384
    )
    target_link_libraries(emre_rclone PRIVATE
        rclone_go
        m
        dl
        log
    )
else()
    message(STATUS "third_party/rclone-android/${ANDROID_ABI} not found; skipping libemre_rclone.so (graceful fallback active)")
endif()
