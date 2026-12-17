cmake_minimum_required(VERSION 3.22.1)
project(lumina_native)

add_library(lumina_native SHARED native_bridge.cpp lumina_game.cpp csharp_bridge.cpp)

find_library(log-lib log)
find_library(android-lib android)
find_library(dl-lib dl)

target_compile_features(lumina_native PRIVATE cxx_std_17)
target_compile_options(lumina_native PRIVATE -Wall -Wextra -Werror=return-type)
target_compile_definitions(lumina_native PRIVATE
        LUMINA_ANDROID_ABI="${CMAKE_ANDROID_ARCH_ABI}")
target_link_libraries(lumina_native ${log-lib} ${android-lib} ${dl-lib})

# ---------------------------------------------------------------------------
# Model import (FBX, OBJ, BLEND, DAE, 3DS, STL, PLY, X, LWO, ... converted to
# GLB for the runtime's gdx-gltf loader)
#
# All importers and the glTF2 exporter are built. Draco is enabled so a GLB
# compressed with KHR_draco_mesh_compression can be decoded by the Assimp
# fallback when gdx-gltf rejects it. The sources are fetched at configure time
# (CI has network); the generated GLB keeps bones, skins and animation clips.
# ---------------------------------------------------------------------------
include(FetchContent)

# Draco generates draco/draco_features.h in the top-level CMake binary dir,
# while Assimp only adds contrib/draco/src to its include path.
include_directories("${CMAKE_BINARY_DIR}")

set(ASSIMP_BUILD_TESTS            OFF CACHE BOOL "" FORCE)
set(ASSIMP_BUILD_SAMPLES          OFF CACHE BOOL "" FORCE)
set(ASSIMP_BUILD_ASSIMP_TOOLS     OFF CACHE BOOL "" FORCE)
set(ASSIMP_BUILD_DOCS             OFF CACHE BOOL "" FORCE)
set(ASSIMP_INSTALL                OFF CACHE BOOL "" FORCE)
set(ASSIMP_WARNINGS_AS_ERRORS     OFF CACHE BOOL "" FORCE)
set(ASSIMP_BUILD_ZLIB             ON  CACHE BOOL "" FORCE)
set(ASSIMP_BUILD_DRACO            ON  CACHE BOOL "" FORCE)
# Keep Draco shared: Assimp's static-Draco path applies BUILD_SHARED_LIBS after
# add_subdirectory, so Draco stays shared but without exported symbols and its
# command-line tools fail to link on Android. Shared Draco gets -fvisibility=default.
set(ASSIMP_BUILD_DRACO_STATIC     OFF CACHE BOOL "" FORCE)
set(ASSIMP_IGNORE_GIT_HASH         ON  CACHE BOOL "" FORCE)

set(ASSIMP_BUILD_ALL_IMPORTERS_BY_DEFAULT ON CACHE BOOL "" FORCE)

set(ASSIMP_BUILD_ALL_EXPORTERS_BY_DEFAULT OFF CACHE BOOL "" FORCE)
set(ASSIMP_BUILD_GLTF_EXPORTER            ON  CACHE BOOL "" FORCE)

FetchContent_Declare(
        assimp
        URL https://github.com/assimp/assimp/archive/refs/tags/v6.0.6.tar.gz
)
FetchContent_MakeAvailable(assimp)

add_library(lumina_assimp SHARED
        assimp_bridge.cpp
        model_optimizer.cpp
        third_party/meshoptimizer/simplifier.cpp)
# Assimp sets CMAKE_DEBUG_POSTFIX=d, but ModelImporter loads "lumina_assimp" in every build type.
set_target_properties(lumina_assimp PROPERTIES DEBUG_POSTFIX "")
target_compile_features(lumina_assimp PRIVATE cxx_std_17)
target_compile_options(lumina_assimp PRIVATE -Wall -Wextra)
target_include_directories(lumina_assimp PRIVATE
        "${CMAKE_CURRENT_SOURCE_DIR}/third_party/meshoptimizer"
        "${CMAKE_CURRENT_SOURCE_DIR}/third_party/stb"
        "${assimp_SOURCE_DIR}/contrib/stb")
target_link_libraries(lumina_assimp assimp::assimp ${log-lib} ${dl-lib})
