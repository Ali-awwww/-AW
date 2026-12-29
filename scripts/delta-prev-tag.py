#!/usr/bin/env python3
"""Select the previous stable release tag for a delta update.

Reads the GitHub releases JSON array on stdin (as returned by
``gh api repos/<owner>/<repo>/releases?per_page=100``) and the
target tag as argv[1]. Prints the highest stable (non-draft,
non-prerelease) ``vX.Y.Z`` tag strictly older than the target,
or nothing when there is none.

Konan 2368: the workflow used to take the first non-draft
release different from the target in API order, so a manual
run for an old tag picked a NEWER release and generated a
backwards delta named ``update-from-<newer>``.
"""
import json
import re
import sys

TAG_RE = re.compile(r"^v(\d+)\.(\d+)\.(\d+)$")


def version_of(tag):
    match = TAG_RE.match(tag or "")
    if not match:
        return None
    return tuple(int(part) for part in match.groups())


def select_prev_tag(releases, target_tag):
    target = version_of(target_tag)
    if target is None:
        return None
    best = None
    best_version = None
    for release in releases or []:
        if release.get("draft") or release.get("prerelease"):
            continue
        tag = release.get("tag_name") or ""
        version = version_of(tag)
        if version is None or version >= target:
            continue
        if best_version is None or version > best_version:
            best = tag
            best_version = version
    return best


def main():
    if len(sys.argv) != 2:
        sys.exit("usage: delta-prev-tag.py <target-tag>")
    releases = json.load(sys.stdin)
    prev = select_prev_tag(releases, sys.argv[1])
    if prev:
        print(prev)


if __name__ == "__main__":
    main()
