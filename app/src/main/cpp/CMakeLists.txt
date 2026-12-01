cmake_minimum_required(VERSION 3.22.1)
project(gba_studio_native C)

set(LIBMGBA_ONLY ON CACHE BOOL "" FORCE)
set(DISABLE_DEPS ON CACHE BOOL "" FORCE)
set(M_CORE_GBA ON CACHE BOOL "" FORCE)
set(M_CORE_GB OFF CACHE BOOL "" FORCE)
set(BUILD_STATIC ON CACHE BOOL "" FORCE)
set(BUILD_SHARED OFF CACHE BOOL "" FORCE)
set(MINIMAL_CORE OFF CACHE BOOL "" FORCE)
set(ENABLE_EXTRA ON CACHE BOOL "" FORCE)
set(BINARY_NAME mgba_core CACHE STRING "" FORCE)

add_subdirectory(mgba)

add_library(gbaemulator SHARED gba_emulator.c)
target_include_directories(gbaemulator PRIVATE mgba/include "${CMAKE_CURRENT_BINARY_DIR}/include")
target_compile_definitions(gbaemulator PRIVATE MGBA_STANDALONE)
target_link_libraries(gbaemulator PRIVATE mgba_core log android)
