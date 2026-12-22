#!/usr/bin/env python3
# SPDX-FileCopyrightText: 2026 Aurelis
# SPDX-License-Identifier: LGPL-3.0-or-later
"""Validate Replay v2 string and plural resources across all Android locales."""
from collections import Counter
from pathlib import Path
import re
import sys
from xml.etree import ElementTree

RES = Path(__file__).resolve().parents[1] / "app/src/main/res"
REPLAY_PREFIX = "replay_v2_"
REPLAY_SECTION = "strings_replay_v2.xml"
STUDIO_SECTIONS = ("strings_intelligence_studio_v2.xml",)
STUDIO_PREFIXES = ("studio_", "strings_intelligence_studio_", "intelligence_studio_")
FORMAT_ARGUMENT = re.compile(r"(?<!%)%(?!%)(?:\d+\$)?(?:\.\d+)?[dDsSfF]")
FROM_COMMENT = re.compile(r"From:\s*(\S+\.xml)")
UNESCAPED_APOSTROPHE = re.compile(r"(?<!\\)'")


def is_studio_section(section_name: str) -> bool:
    return section_name in STUDIO_SECTIONS or section_name.startswith(STUDIO_PREFIXES)


def parse_locale(path: Path) -> tuple[
    dict[str, tuple[str, Counter[str] | None, str]],
    dict[str, tuple[dict[str, tuple[str, Counter[str]]], str]],
    list[str],
]:
    parser = ElementTree.XMLParser(target=ElementTree.TreeBuilder(insert_comments=True))
    root = ElementTree.parse(path, parser=parser).getroot()
    strings: dict[str, tuple[str, Counter[str] | None, str]] = {}
    plurals: dict[str, tuple[dict[str, tuple[str, Counter[str]]], str]] = {}
    errors: list[str] = []
    current_section = "strings.xml"

    for child in root:
        if callable(child.tag):
            match = FROM_COMMENT.search(child.text or "")
            if match:
                current_section = match.group(1)
            continue
        if child.tag == "string":
            name = child.attrib["name"]
            if name in strings:
                errors.append(f"{path}: duplicate string {name}")
                continue
            value = "".join(child.itertext()).strip()
            formatted = child.get("formatted") != "false"
            translatable = child.get("translatable") != "false"
            formats = Counter(arg.lower() for arg in FORMAT_ARGUMENT.findall(value)) if (formatted and translatable) else None
            strings[name] = (value, formats, current_section)
            if name.startswith(REPLAY_PREFIX) and UNESCAPED_APOSTROPHE.search(value):
                errors.append(f"{path}: unescaped apostrophe in {name}")
        elif child.tag == "plurals":
            name = child.attrib["name"]
            if name in plurals:
                errors.append(f"{path}: duplicate plurals {name}")
                continue
            items: dict[str, tuple[str, Counter[str]]] = {}
            for item in child.findall("item"):
                qty = item.attrib["quantity"]
                value = "".join(item.itertext()).strip()
                if qty in items:
                    errors.append(f"{path}: duplicate quantity '{qty}' in {name}")
                    continue
                formats = Counter(arg.lower() for arg in FORMAT_ARGUMENT.findall(value))
                items[qty] = (value, formats)
                if name.startswith(REPLAY_PREFIX) and UNESCAPED_APOSTROPHE.search(value):
                    errors.append(f"{path}: unescaped apostrophe in {name}[{qty}]")
            plurals[name] = (items, current_section)

    return strings, plurals, errors


def main() -> int:
    locales = sorted(
        path.parent
        for path in RES.glob("values-*/strings.xml")
        if path.parent.name not in ("values-night", "values-v31")
    )
    base_path = RES / "values/strings.xml"
    base_strings, base_plurals, errors = parse_locale(base_path)

    replay_strings = sorted(name for name in base_strings if name.startswith(REPLAY_PREFIX))
    replay_plurals = sorted(name for name in base_plurals if name.startswith(REPLAY_PREFIX))
    if not replay_strings or not replay_plurals:
        print("No replay_v2_* string or plural entries found in values/strings.xml", file=sys.stderr)
        return 1

    for name in replay_strings:
        value, _, section = base_strings[name]
        if is_studio_section(section) or section != REPLAY_SECTION:
            errors.append(f"{base_path}: {name} must be inside {REPLAY_SECTION} (found {section})")
        if not value:
            errors.append(f"{base_path}: empty string {name}")

    for name in replay_plurals:
        items, section = base_plurals[name]
        if is_studio_section(section) or section != REPLAY_SECTION:
            errors.append(f"{base_path}: {name} must be inside {REPLAY_SECTION} (found {section})")
        if not items or "other" not in items:
            errors.append(f"{base_path}: plurals {name} must include quantity='other'")
        for qty, (value, _) in items.items():
            if not value:
                errors.append(f"{base_path}: empty plurals {name}[{qty}]")

    for locale in locales:
        loc_path = locale / "strings.xml"
        loc_strings, loc_plurals, loc_errors = parse_locale(loc_path)
        errors.extend(loc_errors)

        for name in replay_strings:
            _, expected_formats, _ = base_strings[name]
            if name not in loc_strings:
                errors.append(f"{loc_path}: missing {name}")
                continue
            loc_val, loc_formats, loc_section = loc_strings[name]
            if is_studio_section(loc_section) or loc_section != REPLAY_SECTION:
                errors.append(f"{loc_path}: {name} must be inside {REPLAY_SECTION} (found {loc_section})")
            if not loc_val:
                errors.append(f"{loc_path}: empty string {name}")
            elif expected_formats is not None and loc_formats != expected_formats:
                errors.append(f"{loc_path}: format arguments differ for {name} (expected {dict(expected_formats)}, got {dict(loc_formats or {})})")

        for name in replay_plurals:
            base_items, _ = base_plurals[name]
            expected_formats = base_items["other"][1]
            if name not in loc_plurals:
                errors.append(f"{loc_path}: missing plurals {name}")
                continue
            loc_items, loc_section = loc_plurals[name]
            if is_studio_section(loc_section) or loc_section != REPLAY_SECTION:
                errors.append(f"{loc_path}: {name} must be inside {REPLAY_SECTION} (found {loc_section})")
            if not loc_items or "other" not in loc_items:
                errors.append(f"{loc_path}: plurals {name} must include quantity='other'")
            for qty, (loc_val, loc_formats) in loc_items.items():
                if not loc_val:
                    errors.append(f"{loc_path}: empty plurals {name}[{qty}]")
                elif loc_formats != expected_formats:
                    errors.append(
                        f"{loc_path}: format arguments differ for {name}[{qty}] "
                        f"(expected {dict(expected_formats)}, got {dict(loc_formats)})"
                    )

    if errors:
        print("\n".join(errors), file=sys.stderr)
        return 1

    print(
        f"Replay: {len(replay_strings)} strings and {len(replay_plurals)} plurals "
        f"validated in {len(locales) + 1} variants"
    )
    return 0


if __name__ == "__main__":
    sys.exit(main())
