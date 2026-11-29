#!/usr/bin/env python3
"""Check maven.mozilla.org for the latest Firefox Stable Android Components release.

Usage:
  ./scripts/check-latest-firefox.py              # prints current vs latest
  ./scripts/check-latest-firefox.py --update     # updates version.properties if newer
  ./scripts/check-latest-firefox.py --github-out # writes GitHub Actions outputs
"""

from __future__ import annotations

import argparse
import os
import re
import sys
import urllib.request
import xml.etree.ElementTree as ET
from pathlib import Path

AC_METADATA_URL = (
    "https://maven.mozilla.org/maven2/org/mozilla/components/"
    "browser-engine-gecko/maven-metadata.xml"
)
STABLE_RE = re.compile(r"^(\d+)\.(\d+)(?:\.(\d+))?$")


def parse_version(v: str) -> tuple[int, int, int]:
    m = STABLE_RE.match(v)
    if not m:
        raise ValueError(f"Not a stable version: {v}")
    return (int(m.group(1)), int(m.group(2)), int(m.group(3) or 0))


def version_to_code(v: str) -> int:
    major, minor, patch = parse_version(v)
    return major * 10000 + minor * 100 + patch


def fetch_latest_stable() -> str:
    req = urllib.request.Request(AC_METADATA_URL, headers={"User-Agent": "Firefox-AndroidTV-CI"})
    with urllib.request.urlopen(req, timeout=30) as resp:
        xml_data = resp.read().decode("utf-8")
    root = ET.fromstring(xml_data)
    stables = [
        el.text.strip()
        for el in root.findall(".//version")
        if el.text and STABLE_RE.match(el.text.strip())
    ]
    if not stables:
        raise RuntimeError("No stable Firefox Android Components versions found")
    stables.sort(key=parse_version)
    return stables[-1]


def read_current(props_path: Path) -> str:
    for line in props_path.read_text(encoding="utf-8").splitlines():
        if line.startswith("mozillaComponentsVersion="):
            return line.split("=", 1)[1].strip()
    raise RuntimeError(f"mozillaComponentsVersion not found in {props_path}")


def write_version_props(props_path: Path, version: str) -> None:
    code = version_to_code(version)
    props_path.write_text(
        "# Updated automatically by GitHub Actions on new Firefox Stable releases\n"
        f"mozillaComponentsVersion={version}\n"
        f"appVersionCode={code}\n",
        encoding="utf-8",
    )


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--update", action="store_true", help="Update version.properties if newer")
    parser.add_argument("--github-out", action="store_true", help="Emit GITHUB_OUTPUT values")
    args = parser.parse_args()

    repo_root = Path(__file__).resolve().parent.parent
    props_path = repo_root / "version.properties"

    current = read_current(props_path)
    latest = fetch_latest_stable()
    is_newer = parse_version(latest) > parse_version(current)

    print(f"current={current}")
    print(f"latest={latest}")
    print(f"update_available={str(is_newer).lower()}")

    if args.update and is_newer:
        write_version_props(props_path, latest)
        print(f"Updated {props_path} to {latest} (code {version_to_code(latest)})")

    if args.github_out and os.environ.get("GITHUB_OUTPUT"):
        with open(os.environ["GITHUB_OUTPUT"], "a", encoding="utf-8") as fh:
            fh.write(f"current={current}\n")
            fh.write(f"latest={latest}\n")
            fh.write(f"update_available={str(is_newer).lower()}\n")

    return 0


if __name__ == "__main__":
    sys.exit(main())
