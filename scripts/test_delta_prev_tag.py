#!/usr/bin/env python3
"""Regression tests for delta-prev-tag.py (Konan 2368).

Run: python3 scripts/test_delta_prev_tag.py
Also run by delta-release.yml before generating a delta.
"""
import importlib.util
import pathlib
import unittest

_spec = importlib.util.spec_from_file_location(
    "delta_prev_tag",
    pathlib.Path(__file__).with_name("delta-prev-tag.py"),
)
_mod = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(_mod)
select_prev_tag = _mod.select_prev_tag


def rel(tag, draft=False, prerelease=False):
    return {"tag_name": tag, "draft": draft,
            "prerelease": prerelease}


class SelectPrevTagTest(unittest.TestCase):
    def test_highest_stable_older_than_target(self):
        releases = [
            rel("v1.0.82"), rel("v1.0.81"), rel("v1.0.80"),
        ]
        self.assertEqual(
            "v1.0.81", select_prev_tag(releases, "v1.0.82"))

    def test_manual_run_for_old_tag_never_picks_newer(self):
        # API order is newest first; the old code took the
        # first different tag and generated a backwards delta.
        releases = [
            rel("v1.0.82"), rel("v1.0.81"), rel("v1.0.74"),
            rel("v1.0.73"),
        ]
        self.assertEqual(
            "v1.0.73", select_prev_tag(releases, "v1.0.74"))

    def test_draft_and_prerelease_excluded(self):
        releases = [
            rel("v1.0.82"),
            rel("v1.0.81", prerelease=True),
            rel("v1.0.80", draft=True),
            rel("v1.0.79"),
        ]
        self.assertEqual(
            "v1.0.79", select_prev_tag(releases, "v1.0.82"))

    def test_numeric_not_lexicographic_order(self):
        releases = [rel("v1.0.9"), rel("v1.0.10")]
        self.assertEqual(
            "v1.0.10", select_prev_tag(releases, "v1.0.11"))

    def test_no_older_stable_returns_none(self):
        self.assertIsNone(
            select_prev_tag([rel("v1.0.82")], "v1.0.82"))
        self.assertIsNone(select_prev_tag([], "v1.0.82"))
        self.assertIsNone(
            select_prev_tag([rel("nightly")], "v1.0.82"))


if __name__ == "__main__":
    unittest.main()
