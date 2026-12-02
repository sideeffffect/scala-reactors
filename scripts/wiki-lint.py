#!/usr/bin/env python3
"""Deterministic lint for the LLM wiki (raw/ + wiki/).

Checks:
  - every wiki article has a row in wiki/index.md, and every index row points to a file;
  - every relative markdown link in wiki/ resolves to an existing file;
  - wiki/ has only one level of topic directories.
Exit code 1 if any error is found.
"""

import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
WIKI = ROOT / "wiki"
SPECIAL = {"index.md", "log.md"}
LINK = re.compile(r"\[[^\]]*\]\(([^)\s]+)(?:\s+\"[^\"]*\")?\)")


def links(path: Path):
    text = path.read_text(encoding="utf-8")
    # Ignore links inside fenced code blocks and inline code.
    text = re.sub(r"```.*?```", "", text, flags=re.S)
    text = re.sub(r"`[^`]*`", "", text)
    for m in LINK.finditer(text):
        target = m.group(1)
        if re.match(r"^[a-z][a-z0-9+.-]*:", target) or target.startswith("#"):
            continue
        yield target.split("#", 1)[0]


def main() -> int:
    errors = []
    if not WIKI.is_dir():
        print("wiki/ not found")
        return 1

    articles = set()
    for p in WIKI.rglob("*.md"):
        rel = p.relative_to(WIKI)
        if len(rel.parts) == 1:
            if rel.name not in SPECIAL:
                errors.append(f"{rel}: article must be in a topic directory")
            continue
        if len(rel.parts) > 2:
            errors.append(f"{rel}: nested topic directories are not allowed")
        articles.add(rel.as_posix())

    index = WIKI / "index.md"
    indexed = set()
    for target in links(index):
        resolved = (WIKI / target).resolve()
        if not resolved.exists():
            errors.append(f"index.md: entry points to missing file {target}")
        elif resolved.is_relative_to(WIKI):
            indexed.add(resolved.relative_to(WIKI).as_posix())
    for a in sorted(articles - indexed):
        errors.append(f"index.md: missing entry for {a}")

    for p in sorted(WIKI.rglob("*.md")):
        if p.name == "index.md" and p.parent == WIKI:
            continue
        for target in links(p):
            if target and not (p.parent / target).resolve().exists():
                errors.append(f"{p.relative_to(ROOT)}: broken link {target}")

    for e in errors:
        print(f"ERROR {e}")
    print(f"wiki-lint: {len(articles)} articles, {len(errors)} errors")
    return 1 if errors else 0


if __name__ == "__main__":
    sys.exit(main())
