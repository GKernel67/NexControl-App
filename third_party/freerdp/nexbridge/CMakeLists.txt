# NexControl's native bridge to FreeRDP (libnexrdp.so); built by ../build-android.sh against the FreeRDP
# headers and libraries installed for the same ABI (NEX_DEPS).
cmake_minimum_required(VERSION 3.13)
project(nexrdp C)

set(CMAKE_C_STANDARD 11)
set(CMAKE_C_STANDARD_REQUIRED ON)

if(NOT NEX_DEPS)
  message(FATAL_ERROR "Set NEX_DEPS to the FreeRDP install prefix for this ABI")
endif()

add_library(nexrdp SHARED nex_bridge.c)
target_include_directories(nexrdp PRIVATE "${NEX_DEPS}/include/freerdp3" "${NEX_DEPS}/include/winpr3")
target_link_libraries(nexrdp PRIVATE "${NEX_DEPS}/lib/libfreerdp3.so" "${NEX_DEPS}/lib/libwinpr3.so" android log GLESv2)
target_compile_options(nexrdp PRIVATE -Wall -Wextra -O2)
# 16 KB pages (Android 15+ devices); NDK r28+ defaults to it, keep it explicit.
target_link_options(nexrdp PRIVATE "-Wl,-z,max-page-size=16384")
