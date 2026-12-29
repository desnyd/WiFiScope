#!/usr/bin/env python3
"""Validate every `Icons.*` reference against the icons actually present in the
material-icons artifacts on the compile classpath.

Usage: python tools/check_icons.py <project_root> <extracted-classes-dir> [<core-classes-dir>]

The extracted directory is the unpacked classes.jar of material-icons-extended (and,
optionally, material-icons-core), i.e. it contains androidx/compose/material/icons/<group>/*Kt.class.
"""
import os
import re
import sys

REF = re.compile(r"\bIcons\.(?:Filled|Outlined|Rounded|Sharp|AutoMirrored\.(?:Filled|Outlined|Rounded|Sharp))\.([A-Za-z0-9_]+)")


def available(root):
    names = set()
    for dirpath, _dirs, files in os.walk(root):
        rel = os.path.relpath(dirpath, root).replace(os.sep, "/")
        if not rel.startswith("androidx/compose/material/icons/"):
            continue
        group = rel.split("/")[-1]
        for name in files:
            if name.endswith("Kt.class"):
                names.add("%s.%s" % (group, name[:-len("Kt.class")]))
    return names


def main():
    if len(sys.argv) < 3:
        print(__doc__)
        return 2
    project = sys.argv[1]
    avail = set()
    for root in sys.argv[2:]:
        avail |= available(root)
    print("icons available: %d" % len(avail))

    problems = []
    src = os.path.join(project, "app", "src")
    for dirpath, _dirs, files in os.walk(src):
        for fname in files:
            if not fname.endswith(".kt"):
                continue
            path = os.path.join(dirpath, fname)
            with open(path, encoding="utf-8-sig") as handle:
                text = handle.read()
            for line_no, line in enumerate(text.splitlines(), 1):
                for icon in REF.findall(line):
                    # every icon is declared in the `filled`/`outlined`/... package
                    hits = [a for a in avail if a.endswith("." + icon)]
                    if not hits:
                        problems.append("%s:%d Icons.*.%s" % (os.path.relpath(path, project), line_no, icon))

    for problem in problems:
        print("ERROR " + problem)
    if problems:
        print("\n%d unknown icon reference(s)" % len(problems))
        return 1
    print("OK: all icon references resolve")
    return 0


if __name__ == "__main__":
    sys.exit(main())
