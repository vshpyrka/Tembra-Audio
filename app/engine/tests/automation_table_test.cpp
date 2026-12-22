// Feature 015 (automation; contracts/engine-c-abi-v13.md "Catch2 tests"): the host's table: publishing, the arrangement's serial and the retiring of curves.
// The file joined the test list with T005 so that the list builds; its cases arrive with T018. Until then it holds
// one hidden case, which no run counts as a passed test.
#include <catch2/catch_test_macros.hpp>

TEST_CASE("automation table: pending until T018", "[.][automation][pending]") {
    SUCCEED("the cases of this file arrive with T018");
}
