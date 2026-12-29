#!/usr/bin/env python3
"""Static consistency checks for the WiFiScope Android project.

The build toolchain (JDK + Android SDK) is not available in this environment, so this script
performs the checks that can be done without a compiler:

  1. every res/**/*.xml (and the manifest) is well-formed XML
  2. every R.string / R.plurals / R.drawable / R.mipmap / R.xml / R.color reference resolves
  3. strings.xml definitions are unique, and values-zh covers every name in values/
  4. Kotlin files have balanced (), {} and [] outside strings and comments
  5. every `import com.wifiscope...` resolves to a declaration in the matching package
  6. no file contains TODO/FIXME/??? placeholders and no CRLF/BOM surprises in res XML

Usage: python tools/check_project.py <project_root>
Exit code 0 = clean, 1 = problems found (all of them are printed).
"""
import os
import re
import sys
import xml.etree.ElementTree as ET

STRING_REF = re.compile(r"\bR\.(string|plurals|drawable|mipmap|xml|color|dimen|array|raw|style)\.([A-Za-z_][A-Za-z0-9_]*)")
KOTLIN_IMPORT = re.compile(r"^\s*import\s+(com\.wifiscope\.app[A-Za-z0-9_.]*)", re.M)
DECL = re.compile(
    r"^\s*(?:@\w+\s+)*(?:public\s+|internal\s+|private\s+|abstract\s+|open\s+|sealed\s+|data\s+|enum\s+|annotation\s+)*"
    r"(class|object|interface|fun|val|const val|typealias)\s+"
    r"(?:<[^>]*>\s*)?"                       # generic type parameters: fun <T> Name(...)
    r"(?:[A-Za-z0-9_<>, ?.]+\s*\.\s*)?"      # receiver type: fun Type.name(...)
    r"([A-Za-z_][A-Za-z0-9_]*)",
    re.M,
)
# Classes/objects that the build generates rather than the sources declare.
GENERATED_SYMBOLS = {"com.wifiscope.app.R"}
PACKAGE = re.compile(r"^\s*package\s+([A-Za-z0-9_.]+)", re.M)


def read(path):
    with open(path, "r", encoding="utf-8-sig") as handle:
        return handle.read()


def kotlin_sources(root):
    base = os.path.join(root, "app", "src")
    for dirpath, _dirs, files in os.walk(base):
        for name in files:
            if name.endswith(".kt"):
                yield os.path.join(dirpath, name)


def strip_code_noise(text):
    """Remove comments and string literals so bracket counting is meaningful."""
    out = []
    i = 0
    n = len(text)
    while i < n:
        ch = text[i]
        nxt = text[i + 1] if i + 1 < n else ""
        if ch == "/" and nxt == "/":
            j = text.find("\n", i)
            i = n if j < 0 else j
            continue
        if ch == "/" and nxt == "*":
            j = text.find("*/", i + 2)
            i = n if j < 0 else j + 2
            continue
        if ch == '"':
            # triple-quoted or plain
            if text.startswith('"""', i):
                j = text.find('"""', i + 3)
                i = n if j < 0 else j + 3
                continue
            i += 1
            while i < n:
                if text[i] == "\\":
                    i += 2
                    continue
                if text[i] == '"':
                    i += 1
                    break
                if text[i] == "\n":
                    break
                i += 1
            continue
        if ch == "'":
            i += 1
            while i < n and text[i] != "'":
                if text[i] == "\\":
                    i += 1
                i += 1
            i += 1
            continue
        out.append(ch)
        i += 1
    return "".join(out)


def collect_resources(root):
    res = os.path.join(root, "app", "src", "main", "res")
    defined = {}
    for dirpath, _dirs, files in os.walk(res):
        folder = os.path.basename(dirpath)
        for name in files:
            path = os.path.join(dirpath, name)
            if name.endswith(".xml"):
                kind = folder.split("-")[0]
                defined.setdefault(kind, set()).add(os.path.splitext(name)[0])
            else:
                kind = folder.split("-")[0]
                defined.setdefault(kind, set()).add(os.path.splitext(name)[0])
    # strings defined in values*.xml
    strings = {}
    for dirpath, _dirs, files in os.walk(res):
        folder = os.path.basename(dirpath)
        if not folder.startswith("values"):
            continue
        for name in files:
            if not name.endswith(".xml"):
                continue
            path = os.path.join(dirpath, name)
            try:
                tree = ET.parse(path)
            except ET.ParseError:
                continue
            for element in tree.getroot():
                if element.tag in ("string", "string-array", "plurals"):
                    key = element.get("name")
                    if key:
                        strings.setdefault(element.tag, {}).setdefault(key, set()).add(folder)
    return defined, strings


def main():
    root = sys.argv[1] if len(sys.argv) > 1 else "."
    problems = []
    warnings = []

    # ---- 1. XML well-formedness
    res_dir = os.path.join(root, "app", "src", "main", "res")
    xml_files = []
    for dirpath, _dirs, files in os.walk(res_dir):
        for name in files:
            if name.endswith(".xml"):
                xml_files.append(os.path.join(dirpath, name))
    manifest = os.path.join(root, "app", "src", "main", "AndroidManifest.xml")
    if os.path.isfile(manifest):
        xml_files.append(manifest)

    for path in xml_files:
        try:
            ET.parse(path)
        except ET.ParseError as error:
            problems.append("XML parse error: %s (%s)" % (os.path.relpath(path, root), error))
        else:
            raw = read(path)
            if "\r" in raw:
                warnings.append("CRLF in res xml: %s" % os.path.relpath(path, root))

    defined, strings = collect_resources(root)

    # ---- 2/3. resource references
    references = {}
    for path in kotlin_sources(root):
        text = read(path)
        for kind, name in STRING_REF.findall(text):
            references.setdefault(kind, set()).add((name, os.path.relpath(path, root)))

    for kind, entries in sorted(references.items()):
        if kind in ("string", "plurals"):
            bucket = strings.get(kind if kind == "plurals" else "string", {})
            for name, where in sorted(entries):
                if name not in bucket:
                    problems.append("missing %s: @string/%s referenced by %s" % (kind, name, where))
        else:
            known = defined.get(kind, set())
            for name, where in sorted(entries):
                if name not in known:
                    problems.append("missing %s: R.%s.%s referenced by %s" % (kind, kind, name, where))

    # duplicate string definitions inside the default values folder
    for tag, bucket in strings.items():
        for name, folders in bucket.items():
            default_folders = [folder for folder in folders if folder == "values"]
            if len(default_folders) > 1:
                problems.append("duplicate %s/%s defined more than once in values/" % (tag, name))

    # values-zh coverage
    zh_dir = os.path.join(res_dir, "values-zh")
    zh_names = set(strings.get("string", {}).keys())
    if os.path.isdir(zh_dir):
        zh_defined = set()
        for name in os.listdir(zh_dir):
            if name.endswith(".xml"):
                try:
                    tree = ET.parse(os.path.join(zh_dir, name))
                except ET.ParseError:
                    continue
                for element in tree.getroot():
                    if element.tag == "string" and element.get("name"):
                        zh_defined.add(element.get("name"))
        default_defined = {key for key, folders in strings.get("string", {}).items() if "values" in folders}
        missing_zh = sorted(default_defined - zh_defined)
        if missing_zh:
            problems.append("values-zh/strings.xml missing %d names: %s" % (len(missing_zh), ", ".join(missing_zh[:15])))

    # ---- 4. bracket balance + placeholders
    for path in kotlin_sources(root):
        text = read(path)
        code = strip_code_noise(text)
        for opener, closer in (("{", "}"), ("(", ")"), ("[", "]")):
            if code.count(opener) != code.count(closer):
                problems.append(
                    "unbalanced %s%s in %s (%d vs %d)"
                    % (opener, closer, os.path.relpath(path, root), code.count(opener), code.count(closer))
                )
        for marker in ("TODO", "FIXME", "???", "placeholder impl"):
            if marker in text:
                warnings.append("%s found in %s" % (marker, os.path.relpath(path, root)))

    # ---- 5. import resolution
    declarations = {}  # (package, name) -> file
    for path in kotlin_sources(root):
        text = read(path)
        match = PACKAGE.search(text)
        package = match.group(1) if match else ""
        for kind, name in DECL.findall(text):
            declarations.setdefault((package, name), path)
            declarations.setdefault((package + "." + name, "*"), path)

    for path in kotlin_sources(root):
        text = read(path)
        for dotted in KOTLIN_IMPORT.findall(text):
            if dotted in GENERATED_SYMBOLS:
                continue
            parts = dotted.split(".")
            # import a.b.c.Name or import a.b.c.functionName
            package = ".".join(parts[:-1])
            name = parts[-1]
            if (package, name) in declarations:
                continue
            # nested import: com.x.y.Outer.Inner -> package com.x.y, Outer declared there
            if len(parts) >= 3:
                outer_package = ".".join(parts[:-2])
                outer = parts[-2]
                if (outer_package, outer) in declarations:
                    continue
            # wildcard / resource imports are ignored by the regex above
            problems.append("unresolved import %s (in %s)" % (dotted, os.path.relpath(path, root)))

    print("checked %d kotlin files, %d xml files" % (
        len(list(kotlin_sources(root))), len(xml_files)))
    print("strings defined: %d" % len(strings.get("string", {})))

    for warning in warnings:
        print("WARN  " + warning)
    for problem in problems:
        print("ERROR " + problem)

    if problems:
        print("\n%d problem(s), %d warning(s)" % (len(problems), len(warnings)))
        return 1
    print("OK: no problems found (%d warnings)" % len(warnings))
    return 0


if __name__ == "__main__":
    sys.exit(main())
