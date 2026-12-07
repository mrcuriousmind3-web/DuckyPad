cmake_minimum_required(VERSION 3.22.1)
project("duckypad_tv" C)

add_library(
    duckypad_tv
    SHARED
    duckypad_tv_native.c
)

find_library(log-lib log)

target_link_libraries(
    duckypad_tv
    ${log-lib}
)
