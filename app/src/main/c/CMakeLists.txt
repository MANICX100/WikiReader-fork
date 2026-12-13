cmake_minimum_required(VERSION 3.22.1)
project(notes C)
add_library(notes SHARED notes.c)
target_link_options(notes PRIVATE "-Wl,-z,max-page-size=16384")
