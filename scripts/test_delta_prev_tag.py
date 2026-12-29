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
select_prev_tags = _mod.select_prev_tags


def rel(tag, draft=False, prerelease=False, assets=None):
    release = {"tag_name": tag, "draft": draft,
               "prerelease": prerelease}
    if assets is not None:
        release["assets"] = [{"name": name} for name in assets]
    return release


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


class SelectPrevTagsTest(unittest.TestCase):
    def test_up_to_ten_older_stable_with_apk(self):
        releases = [rel("v1.0.83")] + [
            rel(f"v1.0.{n}", assets=["app-release.apk"])
            for n in range(82, 70, -1)
        ]
        self.assertEqual(
            [f"v1.0.{n}" for n in range(82, 72, -1)],
            select_prev_tags(releases, "v1.0.83", 10))

    def test_skips_without_apk_draft_prerelease_and_newer(self):
        releases = [
            rel("v1.0.84", assets=["app-release.apk"]),
            rel("v1.0.82", assets=["notes.txt"]),
            rel("v1.0.81", draft=True, assets=["app-release.apk"]),
            rel("v1.0.80", prerelease=True, assets=["app-release.apk"]),
            rel("v1.0.79", assets=["app-release.apk"]),
        ]
        self.assertEqual(
            ["v1.0.79"], select_prev_tags(releases, "v1.0.83", 10))


if __name__ == "__main__":
    unittest.main()
