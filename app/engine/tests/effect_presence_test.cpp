// The presence ramp (feature 013, T020; contracts/effect-dsp.md "Presence", "Rack switch"): off, on and the 10 ms ramp of
// each of the five effects add no step, an effect at presence 0 is not processed, and one switched on again starts
// from reset().
#include <catch2/catch_test_macros.hpp>
