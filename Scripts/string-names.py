#!/usr/bin/env python3
"""Look up the resource names of English texts in Scripts/strings-index.tsv.

Usage: ./Scripts/string-names.py "Log In" "Saved %@ · %@" …  (or the texts on stdin, one per line)
Prints each text with its name, or `MISSING` when the iOS catalog doesn't have it.
"""
import os
import sys

INDEX = os.path.join(os.path.dirname(os.path.abspath(__file__)), "strings-index.tsv")

names = {}
with open(INDEX, encoding="utf-8") as f:
    for line in f:
        name, kind, text = line.rstrip("\n").split("\t", 2)
        names.setdefault(text, []).append(f"{name} ({kind})" if kind != "string" else name)

texts = sys.argv[1:] or [line.rstrip("\n") for line in sys.stdin if line.strip()]
for text in texts:
    print(f"{text!r:60} {' '.join(names.get(text, ['MISSING']))}")
