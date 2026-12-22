cmake_minimum_required(VERSION 3.22)
project(demo LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

add_executable(demo hello.cpp)
target_compile_options(demo PRIVATE -O2 -Wall -Wextra)
