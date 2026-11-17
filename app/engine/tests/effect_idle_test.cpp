// The idle gate (feature 013, T021; contracts/effect-dsp.md "Idle gate"; FR-055, SC-008): exact zeros after the ring time
// plus half a second and the 20 ms fade, and no process() call until sound returns.
#include <catch2/catch_test_macros.hpp>
