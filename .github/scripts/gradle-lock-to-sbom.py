#!/usr/bin/env python3
"""Convert Freaklog's gradle.lock JSON into a CycloneDX 1.5 SBOM JSON document."""

from __future__ import annotations

import argparse
import base64
import binascii
import json
import sys
import tempfile
import unittest
from pathlib import Path
from typing import Any
from urllib.parse import quote


def _decode_sha256_hex(raw_hash: str) -> str | None:
    if not raw_hash.startswith("sha256-"):
        return None
    b64_value = raw_hash[len("sha256-") :].strip()
    try:
        digest = base64.b64decode(b64_value, validate=True)
    except (binascii.Error, ValueError):
        return None
    if len(digest) != 32:
        return None
    return digest.hex()


def _select_primary_hash(artifacts: dict[str, Any]) -> str | None:
    if not isinstance(artifacts, dict):
        return None
    ranked_names = sorted(
        artifacts.keys(),
        key=lambda name: (
            0
            if name.endswith((".jar", ".aar"))
            and not name.endswith(("-sources.jar", "-javadoc.jar"))
            else 1,
            name,
        ),
    )
    for name in ranked_names:
        meta = artifacts.get(name)
        if not isinstance(meta, dict):
            continue
        raw_hash = meta.get("hash")
        if isinstance(raw_hash, str):
            hex_digest = _decode_sha256_hex(raw_hash)
            if hex_digest is not None:
                return hex_digest
    return None


def lock_data_to_sbom(lock_data: dict[str, Any]) -> dict[str, Any]:
    if not isinstance(lock_data, dict):
        raise ValueError("Expected top-level JSON object in gradle.lock")

    components: list[dict[str, Any]] = []
    for coord in sorted(lock_data.keys()):
        parts = coord.rsplit(":", 2)
        if len(parts) != 3 or any(not part for part in parts):
            raise ValueError(f"Invalid Maven coordinate in gradle.lock: {coord!r}")
        group, name, version = parts
        purl = (
            "pkg:maven/"
            f"{quote(group, safe='.-_')}/"
            f"{quote(name, safe='.-_')}@"
            f"{quote(version, safe='.-_+~')}"
        )
        component: dict[str, Any] = {
            "type": "library",
            "group": group,
            "name": name,
            "version": version,
            "purl": purl,
            "bom-ref": purl,
        }
        sha256_hex = _select_primary_hash(lock_data.get(coord, {}))
        if sha256_hex is not None:
            component["hashes"] = [{"alg": "SHA-256", "content": sha256_hex}]
        components.append(component)

    return {
        "bomFormat": "CycloneDX",
        "specVersion": "1.5",
        "version": 1,
        "metadata": {
            "component": {
                "type": "application",
                "group": "foo.pilz.freaklog",
                "name": "freaklog-android",
            }
        },
        "components": components,
    }


def lockfile_to_sbom(lockfile_path: Path) -> dict[str, Any]:
    data = json.loads(lockfile_path.read_text(encoding="utf-8"))
    return lock_data_to_sbom(data)


class _SbomSelfTest(unittest.TestCase):
    def test_converts_sorted_components_and_sha256_hashes(self) -> None:
        digest = bytes(range(32))
        b64_hash = "sha256-" + base64.b64encode(digest).decode("ascii")
        sample = {
            "org.example:zeta:2.0.0": {
                "zeta-2.0.0.pom": {"hash": "sha256-" + base64.b64encode(b"\x01" * 32).decode("ascii")},
                "zeta-2.0.0.aar": {"hash": b64_hash},
            },
            "com.alpha:core:1.2.3": {
                "core-1.2.3.jar": {"hash": b64_hash},
            },
        }
        sbom = lock_data_to_sbom(sample)
        self.assertEqual(sbom["bomFormat"], "CycloneDX")
        self.assertEqual(sbom["specVersion"], "1.5")
        self.assertEqual(
            [c["purl"] for c in sbom["components"]],
            ["pkg:maven/com.alpha/core@1.2.3", "pkg:maven/org.example/zeta@2.0.0"],
        )
        self.assertEqual(
            sbom["components"][1]["hashes"],
            [{"alg": "SHA-256", "content": digest.hex()}],
        )

    def test_round_trip_from_temp_file_and_rejects_bad_coord(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "gradle.lock"
            path.write_text('{"foo.bar:baz:1.0": {}}', encoding="utf-8")
            sbom = lockfile_to_sbom(path)
            self.assertEqual(len(sbom["components"]), 1)
            self.assertEqual(sbom["components"][0]["purl"], "pkg:maven/foo.bar/baz@1.0")
        with self.assertRaises(ValueError):
            lock_data_to_sbom({"missing_version": {}})


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--lockfile",
        default="gradle.lock",
        help="Path to gradle.lock JSON file (default: gradle.lock)",
    )
    parser.add_argument(
        "-o",
        "--output",
        default="-",
        help="Output CycloneDX JSON path, or '-' for stdout (default: '-')",
    )
    parser.add_argument(
        "--self-test",
        action="store_true",
        help="Run built-in unit tests and exit",
    )
    args = parser.parse_args(argv)

    if args.self_test:
        suite = unittest.defaultTestLoader.loadTestsFromTestCase(_SbomSelfTest)
        result = unittest.TextTestRunner(verbosity=2).run(suite)
        return 0 if result.wasSuccessful() else 1

    sbom = lockfile_to_sbom(Path(args.lockfile))
    rendered = json.dumps(sbom, indent=2) + "\n"
    if args.output == "-":
        sys.stdout.write(rendered)
    else:
        Path(args.output).write_text(rendered, encoding="utf-8")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
