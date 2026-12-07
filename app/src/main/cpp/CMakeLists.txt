cmake_minimum_required(VERSION 3.22.1)

project(touchrs_uinput C)

add_library(touchrs_uinput SHARED
    uinput_gamepad.c
)

target_link_libraries(touchrs_uinput PRIVATE
    android
    log
)
