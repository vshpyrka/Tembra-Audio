// The cost of a rack (feature 013, T022; contracts/perf-instrumentation.md "Engine timing"): one 256-frame block through the
// five effects at their defaults inside the engine.rackProcess trace scope, and each effect alone.
#include <catch2/catch_test_macros.hpp>
