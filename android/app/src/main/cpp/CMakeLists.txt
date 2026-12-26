cmake_minimum_required(VERSION 3.22.1)
project("folia-node-bridge" CXX)

add_library("folia-node-bridge" SHARED node_bridge.cpp)

include_directories(${CMAKE_CURRENT_SOURCE_DIR}/include ${CMAKE_CURRENT_SOURCE_DIR}/include/node)

add_library(libnode SHARED IMPORTED)
set_target_properties(libnode PROPERTIES
        IMPORTED_LOCATION ${CMAKE_CURRENT_SOURCE_DIR}/../jniLibs/${ANDROID_ABI}/libnode.so)

find_library(log-lib log)

target_link_libraries("folia-node-bridge" libnode ${log-lib})
