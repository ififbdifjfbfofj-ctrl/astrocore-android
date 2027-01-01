cmake_minimum_required(VERSION 3.22.1)
project(astrocore-native LANGUAGES CXX)

# Produces libastrocore-native.so, loaded by com.astrocore.processing.NativeBridge.
add_library(astrocore-native SHARED native-lib.cpp)

target_compile_features(astrocore-native PRIVATE cxx_std_17)
