#!/usr/bin/env python3
"""Check Studio resources in all Android locale variants."""
from collections import Counter
from pathlib import Path
import re
import sys
from xml.etree import ElementTree

RES = Path(__file__).resolve().parents[1] / "app/src/main/res"
STUDIO_SECTIONS = ("strings_intelligence_studio_v2.xml",)
STUDIO_PREFIXES = ("studio_", "strings_intelligence_studio_", "intelligence_studio_")
FORMAT_ARGUMENT = re.compile(r"(?<!%)%(?!%)(?:\d+\$)?(?:\.\d+)?[dDsSfF]")
FROM_COMMENT = re.compile(r"From:\s*(\S+\.xml)")


def is_studio_section(section_name: str) -> bool:
    return section_name in STUDIO_SECTIONS or section_name.startswith(STUDIO_PREFIXES)


def read_strings_with_sections(path: Path) -> tuple[dict[str, tuple[str, Counter[str] | None]], dict[str, list[str]]]:
    """Parse all <string> entries in strings.xml and group keys by <!-- From: ... --> section."""
    parser = ElementTree.XMLParser(target=ElementTree.TreeBuilder(insert_comments=True))
    root = ElementTree.parse(path, parser=parser).getroot()
    strings: dict[str, tuple[str, Counter[str] | None]] = {}
    sections: dict[str, list[str]] = {}
    current_section = "strings.xml"

    for child in root:
        if callable(child.tag):  # Comment node from TreeBuilder(insert_comments=True)
            match = FROM_COMMENT.search(child.text or "")
            if match:
                current_section = match.group(1)
            continue
        if child.tag != "string":
            continue
        name = child.attrib["name"]
        value = "".join(child.itertext()).strip()
        if name in strings:
            raise ValueError(f"{path}: duplicate string {name}")
        if child.get("translatable") == "false":
            strings[name] = (value, None)
            continue
        formats = Counter(argument.lower() for argument in FORMAT_ARGUMENT.findall(value))
        strings[name] = (value, formats)
        sections.setdefault(current_section, []).append(name)

    return strings, sections


def main() -> int:
    locales = sorted(
        path.parent
        for path in RES.glob("values-*/strings.xml")
        if path.parent.name not in ("values-night", "values-v31")
    )
    default_strings, default_sections = read_strings_with_sections(RES / "values/strings.xml")
    studio_sections = sorted(name for name in default_sections if is_studio_section(name))
    if not studio_sections:
        print("No Studio sections found in values/strings.xml", file=sys.stderr)
        return 1

    config = ElementTree.parse(RES / "xml/locales_config.xml")
    android_name = "{http://schemas.android.com/apk/res/android}name"
    expected_locales = {row.attrib[android_name] for row in config.getroot().findall("locale")}
    # Android uses the default Chinese resources for zh-CN, and the defaults for English.
    expected_locales -= {"en", "zh-CN"}
    available_locales = {path.name.removeprefix("values-").replace("-r", "-") for path in locales}

    errors = [f"{locale}: missing Studio locale resources" for locale in sorted(expected_locales - available_locales)]
    locale_data = {locale.name: read_strings_with_sections(locale / "strings.xml")[0] for locale in locales}

    for section in studio_sections:
        for name in default_sections[section]:
            base_value, expected_formats = default_strings[name]
            if not base_value:
                errors.append(f"values/strings.xml ({section}): empty string {name}")
                continue
            for locale in locales:
                translated = locale_data[locale.name]
                if name not in translated:
                    errors.append(f"{locale / 'strings.xml'} ({section}): missing {name}")
                    continue
                loc_value, loc_formats = translated[name]
                if not loc_value:
                    errors.append(f"{locale / 'strings.xml'} ({section}): empty string {name}")
                elif expected_formats is not None and loc_formats != expected_formats:
                    errors.append(f"{locale / 'strings.xml'} ({section}): format arguments differ for {name}")

    if errors:
        print("\n".join(errors), file=sys.stderr)
        return 1
    print(f"Studio: {len(studio_sections)} resource sections in {len(locales) + 1} variants")
    return 0


if __name__ == "__main__":
    sys.exit(main())
