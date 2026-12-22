// Feature 015 (automation; contracts/engine-c-abi-v13.md "Catch2 tests"): no allocation on the render path with a full table.
// The file joined the test list with T005 so that the list builds; its cases arrive with T021. Until then it holds
// one hidden case, which no run counts as a passed test.
#include <catch2/catch_test_macros.hpp>

TEST_CASE("automation realtime: pending until T021", "[.][automation][pending]") {
    SUCCEED("the cases of this file arrive with T021");
}
