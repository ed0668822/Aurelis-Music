#!/usr/bin/env python3
"""Check Studio resources in all Android locale variants."""
from collections import Counter
from pathlib import Path
import re
import sys
from xml.etree import ElementTree

RES = Path(__file__).resolve().parents[1] / "app/src/main/res"
STUDIO_BASE = "strings_intelligence_studio_v2.xml"
FORMAT_ARGUMENT = re.compile(r"(?<!%)%(?!%)(?:\d+\$)?(?:\.\d+)?[dDsSfF]")


def read_strings(path):
    strings = {}
    for element in ElementTree.parse(path).getroot().findall("string"):
        name = element.attrib["name"]
        value = "".join(element.itertext()).strip()
        if name in strings or not value:
            raise ValueError(f"{path}: duplicate or empty string {name}")
        if element.get("translatable") != "false":
            strings[name] = Counter(argument.lower() for argument in FORMAT_ARGUMENT.findall(value))
    return strings


def main():
    locales = sorted(path.parent for path in RES.glob(f"values-*/{STUDIO_BASE}"))
    default = RES / "values"
    files = sorted(
        path for path in default.glob("*.xml")
        if path.name == STUDIO_BASE
        or path.name.startswith(("studio_", "strings_intelligence_studio_", "intelligence_studio_"))
    )
    errors = []
    for source in files:
        expected = read_strings(source)
        for locale in locales:
            target = locale / source.name
            if not target.exists():
                errors.append(f"{locale.name}: missing {source.name}")
                continue
            translated = read_strings(target)
            for name, arguments in expected.items():
                if name not in translated:
                    errors.append(f"{target}: missing {name}")
                elif translated[name] != arguments:
                    errors.append(f"{target}: format arguments differ for {name}")
    if errors:
        print("\n".join(errors), file=sys.stderr)
        return 1
    print(f"Studio: {len(files)} resource files in {len(locales) + 1} variants")
    return 0


if __name__ == "__main__":
    sys.exit(main())
