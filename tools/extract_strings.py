#!/usr/bin/env python3
"""Extract every R.string / R.plurals reference together with its call-site context.

Produces a report used to author strings.xml: for each name we need to know
  - which files use it
  - whether format arguments are passed (and their Kotlin shape, so we pick %1$d / %1$s ...)
Usage: python tools/extract_strings.py <project_root>
"""
import os
import re
import sys
import json
from collections import defaultdict

REF = re.compile(r"R\.(string|plurals)\.([A-Za-z_][A-Za-z0-9_]*)")


def kotlin_sources(root):
    base = os.path.join(root, "app", "src")
    for dirpath, _d, files in os.walk(base):
        for name in files:
            if name.endswith(".kt"):
                yield os.path.join(dirpath, name)


def main():
    root = sys.argv[1] if len(sys.argv) > 1 else "."
    users = defaultdict(set)
    ctx = defaultdict(list)

    for path in kotlin_sources(root):
        rel = os.path.relpath(path, root)
        with open(path, encoding="utf-8-sig") as fh:
            lines = fh.readlines()
        for idx, line in enumerate(lines):
            for kind, name in REF.findall(line):
                key = "%s/%s" % (kind, name)
                users[key].add(rel)
                # capture the argument list following the reference on this line
                tail = line.split("R.%s.%s" % (kind, name), 1)[1]
                args = ""
                if tail.lstrip().startswith(","):
                    args = tail.strip()
                ctx[key].append("%s:%d: %s" % (rel, idx + 1, line.strip()))
                ctx[key + "|args"].append(args)

    report = {}
    for key in sorted(users):
        arglines = [a for a in ctx.get(key + "|args", []) if a]
        report[key] = {
            "users": sorted(users[key]),
            "arg_samples": arglines[:6],
        }

    out = os.path.join(root, "tools", "string_report.json")
    with open(out, "w", encoding="utf-8") as fh:
        json.dump(report, fh, indent=1, ensure_ascii=False)

    print("names: %d  -> %s" % (len(report), out))
    with_args = {k: v for k, v in report.items() if v["arg_samples"]}
    print("with format args: %d" % len(with_args))
    for k, v in sorted(with_args.items()):
        print("  %-40s %s" % (k, v["arg_samples"][0][:110]))


if __name__ == "__main__":
    main()
