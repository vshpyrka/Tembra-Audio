// Feature 015 (automation; contracts/engine-c-abi-v13.md "Catch2 tests"): an effect's settings fed from curves at its control ticks.
// The file joined the test list with T005 so that the list builds; its cases arrive with T020. Until then it holds
// one hidden case, which no run counts as a passed test.
#include <catch2/catch_test_macros.hpp>

TEST_CASE("automation effect: pending until T020", "[.][automation][pending]") {
    SUCCEED("the cases of this file arrive with T020");
}
