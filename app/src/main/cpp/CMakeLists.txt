cmake_minimum_required(VERSION 3.22.1)
project(astrocore-native LANGUAGES CXX)

# Produces libastrocore-native.so, loaded by com.astrocore.processing.NativeBridge.
add_library(astrocore-native SHARED
    native-lib.cpp
    processing.cpp
    processing/analysis.cpp
    processing/preprocessing.cpp
    processing/rendering.cpp
    processing/resampling.cpp
    processing/stacking.cpp
)

target_include_directories(astrocore-native PRIVATE ${CMAKE_CURRENT_SOURCE_DIR})
target_compile_features(astrocore-native PRIVATE cxx_std_17)
