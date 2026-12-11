"""Focused parser regressions for the Android CI grouped test runner."""

import unittest

from tools.android_ci_regression import (
    missing_ignored_tests,
    test_names_from_list,
    test_result_summaries,
)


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

    def test_ignored_test_filters_require_exact_discovery(self):
        discovered = ["app::render::gpu_case", "app::render::other_gpu_case"]

        self.assertEqual(
            missing_ignored_tests(["app::render::gpu_case"], discovered), []
        )
        self.assertEqual(
            missing_ignored_tests(["app::render::gpu"], discovered),
            ["app::render::gpu"],
        )

    def test_summary_parser_ignores_summary_embedded_in_result_marker(self):
        output = (
            "test result: ok. 1 passed; 0 failed; 0 ignored; finished in 1s\n"
            "IGNORED_FILTER_RESULT app::gpu | test result: ok. 1 passed; 0 failed; 0 ignored\n"
        )
        self.assertEqual(
            test_result_summaries(output),
            ["test result: ok. 1 passed; 0 failed; 0 ignored; finished in 1s"],
        )


if __name__ == "__main__":
    unittest.main()
