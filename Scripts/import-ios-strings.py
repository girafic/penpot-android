#!/usr/bin/env python3
"""Turn the iOS app's string catalog into Android string resources.

The iOS app (penpot-ios/Sources/Localizable.xcstrings) holds every text in Penpot's 34
languages, with Penpot's own terminology from its .po files. This writes them as
app/src/main/res/values[-<lang>]/strings.xml (plural keys as <plurals>), the language list
for Android 13's per-app language setting (res/xml/locales_config.xml), and
Scripts/strings-index.tsv: resource name → English text, for finding a string's name.

A string's resource name is its English text in snake case (`Make Available Offline` →
`make_available_offline`), cut at 60 characters, with a number added on a clash; the order
is the catalog's sorted order, so names stay stable as long as the catalog doesn't lose keys.
Strings the Android app adds itself go in res/values/strings_android.xml, never here.

Usage: ./Scripts/import-ios-strings.py [path/to/Localizable.xcstrings]
"""
import json
import os
import re
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
DEFAULT_CATALOG = os.path.join(HERE, "..", "..", "..", "iOS", "penpot-ios", "Sources", "Localizable.xcstrings")
RES = os.path.join(HERE, "..", "app", "src", "main", "res")
INDEX = os.path.join(HERE, "strings-index.tsv")

# Catalog language → Android resource qualifier. Hebrew and Indonesian keep their old codes,
# which every Android version resolves.
QUALIFIERS = {
    "zh-Hans": "b+zh+Hans", "zh-Hant": "b+zh+Hant", "pt-BR": "pt-rBR", "pt-PT": "pt-rPT",
    "fr-CA": "fr-rCA", "he": "iw", "id": "in",
}
# The BCP 47 tags for locales_config.xml.
LOCALE_TAGS = {"he": "he", "id": "id"}

# Java and Kotlin keywords can't be field names in R.
KEYWORDS = {"abstract", "assert", "boolean", "break", "byte", "case", "catch", "char", "class",
            "const", "continue", "default", "do", "double", "else", "enum", "extends", "final",
            "finally", "float", "for", "goto", "if", "implements", "import", "instanceof", "int",
            "interface", "long", "native", "new", "package", "private", "protected", "public",
            "return", "short", "static", "super", "switch", "synchronized", "this", "throw",
            "throws", "transient", "try", "void", "volatile", "while", "true", "false", "null",
            "fun", "val", "var", "object", "typealias", "when", "is", "in", "as"}

# Strings of features only the iOS app has: Shortcuts' App Intents (titles, parameter
# summaries, errors). Left out, so they take no resource names: "Export Board" would sort
# before "Export board" and shift the names of the strings Android uses.
IOS_ONLY = {
    "Export Board", "Exports a board as an image or PDF. Penpot's exporter draws it on the server.",
    "File", "From ${file}, export ${board} as ${format}", "Open ${file}", "Open File",
    "Opens a Penpot file in the app.", "Sign in to this account in the app first.",
    "The board is not in this file.", "This account is no longer in the app.",
}

FORMAT = re.compile(r"%(?:(\d+)\$)?(@|lld|ld|d|f|\.\d+f|%)")


def resource_name(key, taken):
    text = FORMAT.sub(" x ", key).lower()
    text = re.sub(r"[^a-z0-9]+", "_", text).strip("_") or "text"
    if len(text) > 60:
        text = text[:60].rsplit("_", 1)[0]
    if text[0].isdigit():
        text = "n_" + text
    if text in KEYWORDS:
        text += "_text"
    name, n = text, 2
    while name in taken:
        name, n = f"{text}_{n}", n + 1
    taken.add(name)
    return name


def android_format(value):
    """`%@` → `%1$s`, `%lld` → `%1$d`: positional, as aapt requires for several arguments."""
    position = 0

    def replace(match):
        nonlocal position
        index, kind = match.group(1), match.group(2)
        if kind == "%":
            return "%%"
        position += 1
        number = index or str(position)
        letter = "s" if kind == "@" else ("f" if kind.endswith("f") else "d")
        precision = kind[:-1] if kind.startswith(".") else ""
        return f"%{number}${precision}{letter}"

    converted = FORMAT.sub(replace, value)
    return converted, position > 0


def escape(value):
    value = value.replace("\\", "\\\\").replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
    value = value.replace("'", "\\'").replace('"', '\\"').replace("\n", "\\n")
    if value.startswith(("@", "?")):
        value = "\\" + value
    return value


def unit_value(localization):
    unit = (localization or {}).get("stringUnit")
    return unit.get("value") if unit else None


def main():
    catalog_path = sys.argv[1] if len(sys.argv) > 1 else DEFAULT_CATALOG
    with open(catalog_path, encoding="utf-8") as f:
        catalog = json.load(f)
    strings = catalog["strings"]

    languages = sorted({lang for entry in strings.values() for lang in entry.get("localizations", {})} | {"en"})
    plural_keys = {k for k, v in strings.items()
                   if any("variations" in loc for loc in v.get("localizations", {}).values())}
    # Extraction writes `%@` twins of the plural keys that the runtime never looks up.
    dead_twins = {k.replace("%lld", "%@") for k in plural_keys}

    taken, names = set(), {}
    for key in sorted(strings):
        if key in dead_twins or key in IOS_ONLY or not key.strip():
            continue
        names[key] = resource_name(key, taken)

    for lang in languages:
        qualifier = "" if lang == "en" else "-" + QUALIFIERS.get(lang, lang)
        lines = ['<?xml version="1.0" encoding="utf-8"?>',
                 "<!-- Generated by Scripts/import-ios-strings.py from the iOS string catalog. Do not edit. -->",
                 "<resources>"]
        for key, name in names.items():
            localization = strings[key].get("localizations", {}).get(lang)
            plural = (localization or {}).get("variations", {}).get("plural")
            if plural:
                lines.append(f'    <plurals name="{name}">')
                for quantity in ("zero", "one", "two", "few", "many", "other"):
                    value = unit_value(plural.get(quantity))
                    if value is not None:
                        text, _ = android_format(value)
                        lines.append(f'        <item quantity="{quantity}">{escape(text)}</item>')
                lines.append("    </plurals>")
                continue
            if key in plural_keys:
                continue  # a plural without this language: Android falls back to English
            value = unit_value(localization)
            if value is None:
                if lang != "en":
                    continue
                value = key
            text, formatted = android_format(value)
            attrs = "" if formatted or "%" not in text else ' formatted="false"'
            lines.append(f'    <string name="{name}"{attrs}>{escape(text)}</string>')
        lines.append("</resources>")
        directory = os.path.join(RES, f"values{qualifier}")
        os.makedirs(directory, exist_ok=True)
        with open(os.path.join(directory, "strings.xml"), "w", encoding="utf-8") as f:
            f.write("\n".join(lines) + "\n")

    os.makedirs(os.path.join(RES, "xml"), exist_ok=True)
    with open(os.path.join(RES, "xml", "locales_config.xml"), "w", encoding="utf-8") as f:
        f.write('<?xml version="1.0" encoding="utf-8"?>\n'
                "<!-- Generated by Scripts/import-ios-strings.py. Do not edit. -->\n"
                '<locale-config xmlns:android="http://schemas.android.com/apk/res/android">\n')
        for lang in languages:
            f.write(f'    <locale android:name="{LOCALE_TAGS.get(lang, lang)}" />\n')
        f.write("</locale-config>\n")

    # The languages the app's picker offers (BCP 47), in the catalog's order.
    with open(os.path.join(RES, "values", "languages.xml"), "w", encoding="utf-8") as f:
        f.write('<?xml version="1.0" encoding="utf-8"?>\n'
                "<!-- Generated by Scripts/import-ios-strings.py. Do not edit. -->\n"
                "<resources>\n"
                '    <string-array name="app_languages" translatable="false">\n')
        for lang in languages:
            f.write(f"        <item>{LOCALE_TAGS.get(lang, lang)}</item>\n")
        f.write("    </string-array>\n</resources>\n")

    with open(INDEX, "w", encoding="utf-8") as f:
        for key, name in sorted(names.items(), key=lambda item: item[1]):
            kind = "plurals" if key in plural_keys else "string"
            f.write(f"{name}\t{kind}\t{key.replace(chr(10), ' ')}\n")
    print(f"{len(names)} strings in {len(languages)} languages → {os.path.normpath(RES)}")


if __name__ == "__main__":
    main()
