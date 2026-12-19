cmake_minimum_required(VERSION 3.10.2)

project("argon2" C)

include_directories(include/)
include_directories(src/)

add_library(
    argon2 SHARED
    src/argon2.c
    src/core.c
    src/encoding.c
    src/ref.c
    src/thread.c
    src/blake2/blake2b.c
    argon2_jni.c
)

target_compile_options(argon2 PRIVATE
    -std=c89
    -Os
    -flto
    -ffunction-sections
    -fdata-sections
    -fvisibility=hidden
    -pthread
    -DNDEBUG
)

target_link_options(argon2 PRIVATE
    -flto
    -Wl,--gc-sections
    -Wl,--strip-all
    -Wl,-z,max-page-size=16384
)
