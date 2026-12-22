// Feature 015 (automation; contracts/engine-c-abi-v13.md "Catch2 tests"): revision 13 of the C ABI: sizes, offsets, states and argument errors.
// The file joined the test list with T005 so that the list builds; its cases arrive with T017. Until then it holds
// one hidden case, which no run counts as a passed test.
#include <catch2/catch_test_macros.hpp>

TEST_CASE("automation abi: pending until T017", "[.][automation][pending]") {
    SUCCEED("the cases of this file arrive with T017");
}
