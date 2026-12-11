"""Focused parser regressions for the Android CI grouped test runner."""

import unittest

from tools.android_ci_regression import test_names_from_list


class LibtestListParsingTests(unittest.TestCase):
    def test_preserves_rust_module_path_separators(self):
        discovered = "app::diagnostics::perf_recorder::tests::writes_csv: test\n"

        self.assertEqual(
            test_names_from_list(discovered),
            ["app::diagnostics::perf_recorder::tests::writes_csv"],
        )

    def test_ignores_benchmark_and_summary_rows(self):
        discovered = "crate::test_case: test\ncrate::bench_case: benchmark\n2 tests, 1 benchmark\n"

        self.assertEqual(test_names_from_list(discovered), ["crate::test_case"])


if __name__ == "__main__":
    unittest.main()
