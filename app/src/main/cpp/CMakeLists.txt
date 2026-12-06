cmake_minimum_required(VERSION 3.22.1)
project(gba_studio_native C)

set(LIBMGBA_ONLY ON CACHE BOOL "" FORCE)
set(DISABLE_DEPS ON CACHE BOOL "" FORCE)
set(M_CORE_GBA ON CACHE BOOL "" FORCE)
set(M_CORE_GB OFF CACHE BOOL "" FORCE)
set(BUILD_STATIC ON CACHE BOOL "" FORCE)
set(BUILD_SHARED OFF CACHE BOOL "" FORCE)
set(MINIMAL_CORE OFF CACHE BOOL "" FORCE)
set(USE_DEBUGGERS ON CACHE BOOL "Enable mGBA ARM disassembly for the in-app debugger" FORCE)
set(ENABLE_EXTRA ON CACHE BOOL "" FORCE)
set(BINARY_NAME mgba_core CACHE STRING "" FORCE)

add_subdirectory(mgba)

add_library(gba_c_compiler STATIC tcc/libtcc.c)
target_include_directories(gba_c_compiler PUBLIC tcc)
target_compile_definitions(gba_c_compiler PRIVATE
    ONE_SOURCE=1 TCC_TARGET_ARM TCC_ARM_EABI TCC_ARM_VFP
    CONFIG_TCC_STATIC CONFIG_TCCBOOT)
target_compile_options(gba_c_compiler PRIVATE -fno-strict-aliasing -Wno-pointer-sign
    -Wno-sign-compare -Wno-unused-result -Wno-format-truncation)
target_link_libraries(gba_c_compiler PRIVATE m)

add_library(gbaemulator SHARED gba_emulator.c gba_c_rom.c)
target_include_directories(gbaemulator PRIVATE mgba/include "${CMAKE_CURRENT_BINARY_DIR}/include")
target_compile_definitions(gbaemulator PRIVATE MGBA_STANDALONE)
target_link_libraries(gbaemulator PRIVATE mgba_core gba_c_compiler log android m)
