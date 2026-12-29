#!/usr/bin/env python3
"""Print call-site context for R.string references that pass format arguments."""
import json
import os
import sys

root = sys.argv[1] if len(sys.argv) > 1 else "."
report = json.load(open(os.path.join(root, "tools", "string_report.json"), encoding="utf-8"))

cache = {}
def lines_of(rel):
    if rel not in cache:
        with open(os.path.join(root, rel), encoding="utf-8-sig") as fh:
            cache[rel] = fh.readlines()
    return cache[rel]

for key, info in sorted(report.items()):
    if not info["arg_samples"]:
        continue
    name = key.split("/", 1)[1]
    print("=" * 100)
    print("### %s" % key)
    seen = set()
    for user in info["users"]:
        for i, line in enumerate(lines_of(user)):
            if ("R.string.%s" % name) in line or ("R.plurals.%s" % name) in line:
                start = max(0, i - 1)
                end = min(len(lines_of(user)), i + 3)
                for j in range(start, end):
                    tag = ">>" if j == i else "  "
                    print("%s %s:%d %s" % (tag, os.path.basename(user), j + 1, lines_of(user)[j].rstrip()))
                print("   ---")
                seen.add(user)
                break
