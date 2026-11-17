// The effects' biquad (feature 013, T014; contracts/effect-dsp.md "Parametric EQ"): the cookbook coefficients of the six band
// types against the oracle's fixtures, the magnitude at 31 third-octave frequencies, stability along a linear path
// between two stable filters, and interpolateTo landing on its target.
#include <catch2/catch_test_macros.hpp>
