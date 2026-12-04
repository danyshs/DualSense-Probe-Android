# The one native piece of the app: usbfs isochronous audio (iso.c). The bounds
# it runs with match :pad Limits by name; see iso.c's enum comments.
cmake_minimum_required(VERSION 3.22.1) # the SDK's own CMake (P93)
project(dsprobe_iso LANGUAGES C)

add_library(dsprobe_iso SHARED iso.c)

# warnings are errors from day one, and asserts stay on in every build: the
# release build keeps its invariants (no NDEBUG anywhere)
target_compile_options(
    dsprobe_iso PRIVATE
    -Wall -Wextra -Werror -Wconversion -Wcast-qual -Wvla -Wswitch-enum -Wbad-function-cast
    -UNDEBUG
)

# 16 KB pages: keep the segments 16 KB-aligned even if a future NDK's default
# regresses; the gradle file also pins NDK r28 for the same reason
target_link_options(dsprobe_iso PRIVATE "-Wl,-z,max-page-size=16384")
