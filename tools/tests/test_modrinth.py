from __future__ import annotations

import contextlib
import hashlib
import http.client
import io
import json
import os
import sys
import tempfile
import tomllib
import unittest
import urllib.error
import urllib.request
import zipfile
from datetime import datetime, timezone
from email.message import Message
from pathlib import Path
from unittest import mock

TOOLS_DIR = Path(__file__).resolve().parents[1]
if str(TOOLS_DIR) not in sys.path:
    sys.path.insert(0, str(TOOLS_DIR))

import modrinth_publish  # noqa: E402
import modrinth_url  # noqa: E402
import mrpack  # noqa: E402

MC = "26.4.1"
DIGEST = "b" * 128


def write(path: Path, text: str) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(text, encoding="utf-8")


def mod_toml(name: str, filename: str, mod_id: str, version_id: str, side: str, kind: str) -> str:
    return f"""name = "{name}"
filename = "{filename}"
side = "{side}"

[download]
hash-format = "sha512"
hash = "{DIGEST}"
url = "https://cdn.modrinth.com/data/{mod_id}/versions/{version_id}/{filename}"

[update]
[update.modrinth]
mod-id = "{mod_id}"
version = "{version_id}"
"""


class MrpackTest(unittest.TestCase):
    def setUp(self) -> None:
        self._tmp = tempfile.TemporaryDirectory()
        self.root = Path(self._tmp.name)
        self.site_root = self.root / "_site"
        profile = self.site_root / "v" / MC / "padrao"
        write(
            profile / "pack.toml",
            f"""name = "Vanilla But Better"
author = "masterlxz"
version = "1.0.0"
description = "Modpack modular."
pack-format = "packwiz:1.1.0"

[versions]
minecraft = "{MC}"
fabric = "0.20.1"
""",
        )
        write(profile / "index.toml", 'hash-format = "sha256"\n')
        write(profile / "mods" / "sodium.pw.toml", mod_toml("Sodium", "sodium.jar", "sodium", "v1", "client", "mods"))
        write(profile / "mods" / "fabric-api.pw.toml", mod_toml("Fabric API", "fabric-api.jar", "fabric-api", "v2", "both", "mods"))
        write(profile / "mods" / "checkpoint-0.1.0.jar", "jar-bytes")
        write(profile / "config" / "oficina.toml", "x = 1\n")
        self.files = {
            "v1": {
                "id": "v1",
                "files": [
                    {
                        "filename": "sodium.jar",
                        "url": "https://cdn.modrinth.com/data/sodium/versions/v1/sodium.jar",
                        "hashes": {"sha1": "a" * 40, "sha512": DIGEST},
                        "size": 111,
                    }
                ],
            },
            "v2": {
                "id": "v2",
                "files": [
                    {
                        "filename": "fabric-api.jar",
                        "url": "https://cdn.modrinth.com/data/fabric-api/versions/v2/fabric-api.jar",
                        "hashes": {"sha1": "c" * 40, "sha512": DIGEST},
                        "size": 222,
                    }
                ],
            },
        }

    def tearDown(self) -> None:
        self._tmp.cleanup()

    def fetch(self, version_id: str) -> dict:
        return self.files[version_id]

    def build(self, out_name: str = "out") -> Path:
        return mrpack.build_mrpack(self.site_root, self.root / out_name, self.fetch, MC, "padrao")

    def test_builds_manifest_and_overrides_deterministically(self) -> None:
        first_path = self.build("out1")
        first = first_path.read_bytes()
        second = self.build("out2").read_bytes()
        self.assertEqual(first, second)
        self.assertEqual("vanilla-but-better-1.0.0.mrpack", first_path.name)

        with zipfile.ZipFile(io.BytesIO(first)) as archive:
            names = archive.namelist()
            self.assertIn("modrinth.index.json", names)
            self.assertIn("overrides/mods/checkpoint-0.1.0.jar", names)
            self.assertIn("overrides/config/oficina.toml", names)
            self.assertFalse(any(name.endswith(".pw.toml") for name in names))
            self.assertNotIn("overrides/pack.toml", names)
            self.assertNotIn("overrides/index.toml", names)
            manifest = json.loads(archive.read("modrinth.index.json"))
            self.assertEqual(1, manifest["formatVersion"])
            self.assertEqual("minecraft", manifest["game"])
            self.assertEqual("1.0.0", manifest["versionId"])
            self.assertEqual("Vanilla But Better", manifest["name"])
            self.assertEqual({"minecraft": MC, "fabric-loader": "0.20.1"}, manifest["dependencies"])
            files = {entry["path"]: entry for entry in manifest["files"]}
            self.assertEqual(["mods/fabric-api.jar", "mods/sodium.jar"], sorted(files))
            sodium = files["mods/sodium.jar"]
            self.assertEqual(
                ["https://cdn.modrinth.com/data/sodium/versions/v1/sodium.jar"],
                sodium["downloads"],
            )
            self.assertEqual({"sha1": "a" * 40, "sha512": DIGEST}, sodium["hashes"])
            self.assertEqual(111, sodium["fileSize"])
            self.assertEqual({"client": "required", "server": "unsupported"}, sodium["env"])
            self.assertEqual({"client": "required", "server": "required"}, files["mods/fabric-api.jar"]["env"])
            self.assertEqual(b"jar-bytes", archive.read("overrides/mods/checkpoint-0.1.0.jar"))
            for info in archive.infolist():
                self.assertEqual((1980, 1, 1, 0, 0, 0), info.date_time)

    def test_pack_name_derives_lowercase_slug_for_filename(self) -> None:
        pack_path = self.site_root / "v" / MC / "padrao" / "pack.toml"
        pack_path.write_text(
            pack_path.read_text(encoding="utf-8").replace(
                'name = "Vanilla But Better"', 'name = " Vanilla.But  Better+ "'
            ),
            encoding="utf-8",
        )
        self.assertEqual("vanilla-but-better-1.0.0.mrpack", self.build().name)

    def test_rejects_pack_name_without_file_slug(self) -> None:
        pack_path = self.site_root / "v" / MC / "padrao" / "pack.toml"
        pack_path.write_text(
            pack_path.read_text(encoding="utf-8").replace('name = "Vanilla But Better"', 'name = "###"'),
            encoding="utf-8",
        )
        with self.assertRaises(mrpack.MrpackError) as ctx:
            self.build()
        self.assertIn("nome do pack impróprio", str(ctx.exception))

    def test_rejects_hash_mismatch_with_api(self) -> None:
        self.files["v1"]["files"][0]["hashes"]["sha512"] = "d" * 128
        with self.assertRaises(mrpack.MrpackError) as ctx:
            self.build()
        self.assertIn("sodium", str(ctx.exception))

    def test_rejects_version_without_matching_file(self) -> None:
        self.files["v1"]["files"] = []
        with self.assertRaises(mrpack.MrpackError) as ctx:
            self.build()
        self.assertIn("v1", str(ctx.exception))

    def test_rejects_unsafe_filename_in_pw_toml(self) -> None:
        toml = self.site_root / "v" / MC / "padrao" / "mods" / "sodium.pw.toml"
        toml.write_text(toml.read_text(encoding="utf-8").replace('filename = "sodium.jar"', 'filename = "../escape.jar"'), encoding="utf-8")
        with self.assertRaises(mrpack.MrpackError) as ctx:
            self.build()
        self.assertIn("filename", str(ctx.exception))

    def test_accepts_sha1_and_keeps_nested_pack_toml(self) -> None:
        toml = self.site_root / "v" / MC / "padrao" / "mods" / "sodium.pw.toml"
        toml.write_text(
            toml.read_text(encoding="utf-8")
            .replace('hash-format = "sha512"', 'hash-format = "sha1"')
            .replace(DIGEST, "a" * 40),
            encoding="utf-8",
        )
        write(self.site_root / "v" / MC / "padrao" / "config" / "pack.toml", "nested = true\n")
        out = self.build("sha1out")
        with zipfile.ZipFile(out) as archive:
            self.assertIn("overrides/config/pack.toml", archive.namelist())
            manifest = json.loads(archive.read("modrinth.index.json"))
        sodium = [f for f in manifest["files"] if f["path"] == "mods/sodium.jar"][0]
        self.assertEqual({"sha1": "a" * 40, "sha512": DIGEST}, sodium["hashes"])

    def test_sha256_downloads_candidates_until_hash_matches(self) -> None:
        content = b"sha-content"
        sha = hashlib.sha256(content).hexdigest()
        toml = self.site_root / "v" / MC / "padrao" / "mods" / "sodium.pw.toml"
        toml.write_text(
            toml.read_text(encoding="utf-8")
            .replace('hash-format = "sha512"', 'hash-format = "sha256"')
            .replace(DIGEST, sha),
            encoding="utf-8",
        )
        self.files["v1"]["files"] = [
            {
                "filename": "sodium-other.jar",
                "url": "https://cdn.modrinth.com/data/sodium/versions/v1/other.jar",
                "hashes": {"sha1": "a" * 40, "sha512": DIGEST},
                "size": 5,
            },
            {
                "filename": "sodium.jar",
                "url": "https://cdn.modrinth.com/data/sodium/versions/v1/sodium.jar",
                "hashes": {"sha1": "a" * 40, "sha512": DIGEST},
                "size": len(content),
            },
        ]
        downloaded = []

        def download(url: str) -> bytes:
            downloaded.append(url)
            return b"wrong" if url.endswith("other.jar") else content

        out = mrpack.build_mrpack(self.site_root, self.root / "shaout", self.fetch, MC, "padrao", download_bytes=download)
        with zipfile.ZipFile(out) as archive:
            sodium = [f for f in json.loads(archive.read("modrinth.index.json"))["files"] if f["path"] == "mods/sodium.jar"][0]
        self.assertEqual(["https://cdn.modrinth.com/data/sodium/versions/v1/sodium.jar"], sodium["downloads"])
        self.assertEqual(2, len(downloaded))

    def test_sha256_download_failure_reports_download_error(self) -> None:
        toml = self.site_root / "v" / MC / "padrao" / "mods" / "sodium.pw.toml"
        toml.write_text(
            toml.read_text(encoding="utf-8")
            .replace('hash-format = "sha512"', 'hash-format = "sha256"')
            .replace(DIGEST, hashlib.sha256(b"sha-content").hexdigest()),
            encoding="utf-8",
        )
        url = "https://cdn.modrinth.com/data/sodium/versions/v1/sodium.jar"
        self.files["v1"]["files"] = [
            {
                "filename": "sodium.jar",
                "url": url,
                "hashes": {"sha1": "a" * 40, "sha512": DIGEST},
                "size": 11,
            }
        ]
        opener = SequenceOpener(
            http_error(url, 503, "Service Unavailable"),
            http_error(url, 503, "Service Unavailable"),
            http_error(url, 503, "Service Unavailable"),
        )
        sleeps = []
        with mock.patch.object(mrpack, "_DOWNLOAD_OPENER", opener), mock.patch("time.sleep", sleeps.append):
            with self.assertRaises(mrpack.MrpackError) as ctx:
                self.build()
        self.assertEqual(
            "mods/sodium.pw.toml: não consegui conferir o sha256 da versão v1: "
            f"não consegui baixar {url}: HTTP Error 503: Service Unavailable",
            str(ctx.exception),
        )
        self.assertEqual(3, len(opener.calls))
        self.assertEqual([1.0, 2.0], sleeps)
        self.assertIsInstance(ctx.exception.__cause__, mrpack.MrpackError)
        self.assertEqual(
            f"não consegui baixar {url}: HTTP Error 503: Service Unavailable",
            str(ctx.exception.__cause__),
        )

    def test_sha256_first_candidate_download_failure_still_tries_next(self) -> None:
        content = b"sha-content"
        sha = hashlib.sha256(content).hexdigest()
        toml = self.site_root / "v" / MC / "padrao" / "mods" / "sodium.pw.toml"
        toml.write_text(
            toml.read_text(encoding="utf-8")
            .replace('hash-format = "sha512"', 'hash-format = "sha256"')
            .replace(DIGEST, sha),
            encoding="utf-8",
        )
        other_url = "https://cdn.modrinth.com/data/sodium/versions/v1/other.jar"
        sodium_url = "https://cdn.modrinth.com/data/sodium/versions/v1/sodium.jar"
        self.files["v1"]["files"] = [
            {
                "filename": "sodium-other.jar",
                "url": other_url,
                "hashes": {"sha1": "a" * 40, "sha512": DIGEST},
                "size": 5,
            },
            {
                "filename": "sodium.jar",
                "url": sodium_url,
                "hashes": {"sha1": "a" * 40, "sha512": DIGEST},
                "size": len(content),
            },
        ]
        opener = SequenceOpener(
            http_error(other_url, 404, "Not Found"),
            FakeResponse(content, sodium_url),
        )
        with mock.patch.object(mrpack, "_DOWNLOAD_OPENER", opener):
            out = mrpack.build_mrpack(self.site_root, self.root / "shaout", self.fetch, MC, "padrao")
        self.assertEqual([other_url, sodium_url], [request.full_url for request, _ in opener.calls])
        with zipfile.ZipFile(out) as archive:
            sodium = [
                f for f in json.loads(archive.read("modrinth.index.json"))["files"] if f["path"] == "mods/sodium.jar"
            ][0]
        self.assertEqual([sodium_url], sodium["downloads"])

    def test_sha256_hash_mismatch_without_download_error_keeps_message(self) -> None:
        toml = self.site_root / "v" / MC / "padrao" / "mods" / "sodium.pw.toml"
        toml.write_text(
            toml.read_text(encoding="utf-8")
            .replace('hash-format = "sha512"', 'hash-format = "sha256"')
            .replace(DIGEST, hashlib.sha256(b"sha-content").hexdigest()),
            encoding="utf-8",
        )
        self.files["v1"]["files"] = [
            {
                "filename": "sodium.jar",
                "url": "https://cdn.modrinth.com/data/sodium/versions/v1/sodium.jar",
                "hashes": {"sha1": "a" * 40, "sha512": DIGEST},
                "size": 5,
            }
        ]
        with self.assertRaises(mrpack.MrpackError) as ctx:
            mrpack.build_mrpack(
                self.site_root,
                self.root / "shaout2",
                self.fetch,
                MC,
                "padrao",
                download_bytes=lambda url: b"wrong",
            )
        self.assertEqual(
            "mods/sodium.pw.toml: nenhum arquivo da versão v1 bate com o hash do .pw.toml",
            str(ctx.exception),
        )

    def test_sha256_download_error_not_hidden_by_hash_mismatch_candidate(self) -> None:
        toml = self.site_root / "v" / MC / "padrao" / "mods" / "sodium.pw.toml"
        toml.write_text(
            toml.read_text(encoding="utf-8")
            .replace('hash-format = "sha512"', 'hash-format = "sha256"')
            .replace(DIGEST, hashlib.sha256(b"sha-content").hexdigest()),
            encoding="utf-8",
        )
        other_url = "https://cdn.modrinth.com/data/sodium/versions/v1/other.jar"
        sodium_url = "https://cdn.modrinth.com/data/sodium/versions/v1/sodium.jar"
        self.files["v1"]["files"] = [
            {
                "filename": "sodium-other.jar",
                "url": other_url,
                "hashes": {"sha1": "a" * 40, "sha512": DIGEST},
                "size": 5,
            },
            {
                "filename": "sodium.jar",
                "url": sodium_url,
                "hashes": {"sha1": "a" * 40, "sha512": DIGEST},
                "size": 5,
            },
        ]
        opener = SequenceOpener(
            http_error(other_url, 404, "Not Found"),
            FakeResponse(b"wrong", sodium_url),
        )
        with mock.patch.object(mrpack, "_DOWNLOAD_OPENER", opener):
            with self.assertRaises(mrpack.MrpackError) as ctx:
                mrpack.build_mrpack(self.site_root, self.root / "shaout3", self.fetch, MC, "padrao")
        self.assertEqual(
            "mods/sodium.pw.toml: não consegui conferir o sha256 da versão v1: "
            f"não consegui baixar {other_url}: HTTP Error 404: Not Found",
            str(ctx.exception),
        )
        self.assertIsInstance(ctx.exception.__cause__, mrpack.MrpackError)
        self.assertEqual(
            f"não consegui baixar {other_url}: HTTP Error 404: Not Found",
            str(ctx.exception.__cause__),
        )

    def test_sha256_keeps_first_of_two_download_failures(self) -> None:
        toml = self.site_root / "v" / MC / "padrao" / "mods" / "sodium.pw.toml"
        toml.write_text(
            toml.read_text(encoding="utf-8")
            .replace('hash-format = "sha512"', 'hash-format = "sha256"')
            .replace(DIGEST, hashlib.sha256(b"sha-content").hexdigest()),
            encoding="utf-8",
        )
        other_url = "https://cdn.modrinth.com/data/sodium/versions/v1/other.jar"
        sodium_url = "https://cdn.modrinth.com/data/sodium/versions/v1/sodium.jar"
        self.files["v1"]["files"] = [
            {
                "filename": "sodium-other.jar",
                "url": other_url,
                "hashes": {"sha1": "a" * 40, "sha512": DIGEST},
                "size": 5,
            },
            {
                "filename": "sodium.jar",
                "url": sodium_url,
                "hashes": {"sha1": "a" * 40, "sha512": DIGEST},
                "size": 5,
            },
        ]
        opener = SequenceOpener(
            http_error(other_url, 404, "Not Found"),
            http_error(sodium_url, 503, "Service Unavailable"),
            http_error(sodium_url, 503, "Service Unavailable"),
            http_error(sodium_url, 503, "Service Unavailable"),
        )
        sleeps = []
        with mock.patch.object(mrpack, "_DOWNLOAD_OPENER", opener), mock.patch("time.sleep", sleeps.append):
            with self.assertRaises(mrpack.MrpackError) as ctx:
                mrpack.build_mrpack(self.site_root, self.root / "shaout4", self.fetch, MC, "padrao")
        self.assertEqual(
            "mods/sodium.pw.toml: não consegui conferir o sha256 da versão v1: "
            f"não consegui baixar {other_url}: HTTP Error 404: Not Found",
            str(ctx.exception),
        )
        self.assertEqual(4, len(opener.calls))
        self.assertEqual([1.0, 2.0], sleeps)

    def test_rejects_non_cdn_url(self) -> None:
        self.files["v1"]["files"][0]["url"] = "https://example.test/sodium.jar"
        with self.assertRaises(mrpack.MrpackError) as ctx:
            self.build()
        self.assertIn("CDN", str(ctx.exception))

    def test_rejects_symlinked_local_file(self) -> None:
        target = self.root / "outside.txt"
        target.write_text("fora", encoding="utf-8")
        link = self.site_root / "v" / MC / "padrao" / "config" / "link.toml"
        link.symlink_to(target)
        with self.assertRaises(mrpack.MrpackError) as ctx:
            self.build()
        self.assertIn("symlink", str(ctx.exception))

    def test_rejects_duplicate_output_path(self) -> None:
        write(
            self.site_root / "v" / MC / "padrao" / "mods" / "sodium-copy.pw.toml",
            mod_toml("Sodium copy", "sodium.jar", "sodium", "v1", "client", "mods"),
        )
        with self.assertRaises(mrpack.MrpackError) as ctx:
            self.build()
        self.assertIn("repetido", str(ctx.exception))

    def test_rejects_reserved_windows_filename(self) -> None:
        toml = self.site_root / "v" / MC / "padrao" / "mods" / "sodium.pw.toml"
        toml.write_text(
            toml.read_text(encoding="utf-8").replace('filename = "sodium.jar"', 'filename = "CON.jar"'),
            encoding="utf-8",
        )
        with self.assertRaises(mrpack.MrpackError) as ctx:
            self.build()
        self.assertIn("filename", str(ctx.exception))

    def test_sha256_total_download_cap(self) -> None:
        content = b"sha-content"
        sha = hashlib.sha256(content).hexdigest()
        toml = self.site_root / "v" / MC / "padrao" / "mods" / "sodium.pw.toml"
        toml.write_text(
            toml.read_text(encoding="utf-8")
            .replace('hash-format = "sha512"', 'hash-format = "sha256"')
            .replace(DIGEST, sha),
            encoding="utf-8",
        )
        self.files["v1"]["files"] = [
            {
                "filename": "other.jar",
                "url": "https://cdn.modrinth.com/data/sodium/versions/v1/other.jar",
                "hashes": {"sha1": "a" * 40, "sha512": DIGEST},
                "size": 5,
            },
            {
                "filename": "sodium.jar",
                "url": "https://cdn.modrinth.com/data/sodium/versions/v1/sodium.jar",
                "hashes": {"sha1": "a" * 40, "sha512": DIGEST},
                "size": len(content),
            },
        ]
        downloaded = []

        def download(url: str) -> bytes:
            downloaded.append(url)
            return b"12345"

        with mock.patch.object(mrpack, "MAX_TOTAL_DOWNLOAD_BYTES", 8):
            with self.assertRaises(mrpack.MrpackError) as ctx:
                mrpack.build_mrpack(
                    self.site_root, self.root / "shaout", self.fetch, MC, "padrao", download_bytes=download
                )
        self.assertIn("teto total", str(ctx.exception))
        self.assertEqual(2, len(downloaded))

    def test_sha256_total_cap_rejects_extra_candidate(self) -> None:
        content = b"sha-content"
        sha = hashlib.sha256(content).hexdigest()
        toml = self.site_root / "v" / MC / "padrao" / "mods" / "sodium.pw.toml"
        toml.write_text(
            toml.read_text(encoding="utf-8")
            .replace('hash-format = "sha512"', 'hash-format = "sha256"')
            .replace(DIGEST, sha),
            encoding="utf-8",
        )
        self.files["v1"]["files"] = [
            {
                "filename": "other.jar",
                "url": "https://cdn.modrinth.com/data/sodium/versions/v1/other.jar",
                "hashes": {"sha1": "a" * 40, "sha512": DIGEST},
                "size": 5,
            },
            {
                "filename": "sodium.jar",
                "url": "https://cdn.modrinth.com/data/sodium/versions/v1/sodium.jar",
                "hashes": {"sha1": "a" * 40, "sha512": DIGEST},
                "size": len(content),
            },
        ]
        downloaded = []

        def download(url: str) -> bytes:
            downloaded.append(url)
            return b"1234"

        with mock.patch.object(mrpack, "MAX_TOTAL_DOWNLOAD_BYTES", 4):
            with self.assertRaises(mrpack.MrpackError) as ctx:
                mrpack.build_mrpack(
                    self.site_root, self.root / "shaout2", self.fetch, MC, "padrao", download_bytes=download
                )
        self.assertIn("teto total", str(ctx.exception))
        self.assertEqual(["https://cdn.modrinth.com/data/sodium/versions/v1/other.jar"], downloaded)

    def test_sha256_total_cap_sums_across_mods(self) -> None:
        first = b"1" * 6
        second = b"2" * 6
        for meta_name, filename, version_id, content in (
            ("fabric-api", "fabric-api.jar", "v2", first),
            ("sodium", "sodium.jar", "v1", second),
        ):
            toml = self.site_root / "v" / MC / "padrao" / "mods" / f"{meta_name}.pw.toml"
            toml.write_text(
                toml.read_text(encoding="utf-8")
                .replace('hash-format = "sha512"', 'hash-format = "sha256"')
                .replace(DIGEST, hashlib.sha256(content).hexdigest()),
                encoding="utf-8",
            )

        def download(url: str) -> bytes:
            return first if url.endswith("fabric-api.jar") else second

        with mock.patch.object(mrpack, "MAX_TOTAL_DOWNLOAD_BYTES", 10):
            with self.assertRaises(mrpack.MrpackError) as ctx:
                mrpack.build_mrpack(
                    self.site_root, self.root / "acrossmods", self.fetch, MC, "padrao", download_bytes=download
                )
        self.assertIn("teto total", str(ctx.exception))

    def test_sha256_exact_total_cap_is_accepted(self) -> None:
        content = b"sha-content"
        sha = hashlib.sha256(content).hexdigest()
        toml = self.site_root / "v" / MC / "padrao" / "mods" / "sodium.pw.toml"
        toml.write_text(
            toml.read_text(encoding="utf-8")
            .replace('hash-format = "sha512"', 'hash-format = "sha256"')
            .replace(DIGEST, sha),
            encoding="utf-8",
        )
        self.files["v1"]["files"] = [
            {
                "filename": "sodium.jar",
                "url": "https://cdn.modrinth.com/data/sodium/versions/v1/sodium.jar",
                "hashes": {"sha1": "a" * 40, "sha512": DIGEST},
                "size": len(content),
            }
        ]

        def download(url: str) -> bytes:
            return content

        with mock.patch.object(mrpack, "MAX_TOTAL_DOWNLOAD_BYTES", len(content)):
            out = mrpack.build_mrpack(
                self.site_root, self.root / "exactcap", self.fetch, MC, "padrao", download_bytes=download
            )
        self.assertTrue(out.is_file())
        with zipfile.ZipFile(out) as archive:
            manifest = json.loads(archive.read("modrinth.index.json"))
        self.assertEqual(["mods/fabric-api.jar", "mods/sodium.jar"], [entry["path"] for entry in manifest["files"]])

    def test_sha256_injected_download_over_per_file_cap_message(self) -> None:
        toml = self.site_root / "v" / MC / "padrao" / "mods" / "sodium.pw.toml"
        toml.write_text(
            toml.read_text(encoding="utf-8")
            .replace('hash-format = "sha512"', 'hash-format = "sha256"')
            .replace(DIGEST, hashlib.sha256(b"12345").hexdigest()),
            encoding="utf-8",
        )

        def download(url: str) -> bytes:
            return b"12345"

        with mock.patch.object(mrpack, "MAX_DOWNLOAD_BYTES", 4), mock.patch.object(
            mrpack, "MAX_TOTAL_DOWNLOAD_BYTES", 100
        ):
            with self.assertRaises(mrpack.MrpackError) as ctx:
                mrpack.build_mrpack(
                    self.site_root, self.root / "perfile", self.fetch, MC, "padrao", download_bytes=download
                )
        self.assertIn("excede o teto de 4 bytes", str(ctx.exception))
        self.assertNotIn("teto total", str(ctx.exception))

    def test_sha256_over_per_file_limit_aborts_build(self) -> None:
        toml = self.site_root / "v" / MC / "padrao" / "mods" / "sodium.pw.toml"
        toml.write_text(
            toml.read_text(encoding="utf-8")
            .replace('hash-format = "sha512"', 'hash-format = "sha256"')
            .replace(DIGEST, hashlib.sha256(b"12345").hexdigest()),
            encoding="utf-8",
        )
        self.files["v1"]["files"] = [
            {
                "filename": "sodium.jar",
                "url": "https://cdn.modrinth.com/data/sodium/versions/v1/sodium.jar",
                "hashes": {"sha1": "a" * 40, "sha512": DIGEST},
                "size": 5,
            }
        ]
        opener = FakeOpener(FakeResponse(b"12345", "https://cdn.modrinth.com/data/sodium/versions/v1/sodium.jar"))
        with mock.patch.object(mrpack, "MAX_DOWNLOAD_BYTES", 4), mock.patch.object(
            mrpack, "MAX_TOTAL_DOWNLOAD_BYTES", 100
        ), mock.patch.object(mrpack, "_DOWNLOAD_OPENER", opener):
            with self.assertRaises(mrpack.MrpackError) as ctx:
                self.build()
        self.assertIn("excede o teto de 4 bytes", str(ctx.exception))

    def test_sha256_redirect_outside_cdn_aborts_build(self) -> None:
        toml = self.site_root / "v" / MC / "padrao" / "mods" / "sodium.pw.toml"
        toml.write_text(
            toml.read_text(encoding="utf-8")
            .replace('hash-format = "sha512"', 'hash-format = "sha256"')
            .replace(DIGEST, hashlib.sha256(b"content").hexdigest()),
            encoding="utf-8",
        )
        self.files["v1"]["files"] = [
            {
                "filename": "sodium.jar",
                "url": "https://cdn.modrinth.com/data/sodium/versions/v1/sodium.jar",
                "hashes": {"sha1": "a" * 40, "sha512": DIGEST},
                "size": 7,
            }
        ]
        opener = FakeOpener(FakeResponse(b"content", "https://evil.test/sodium.jar"))
        with mock.patch.object(mrpack, "_DOWNLOAD_OPENER", opener):
            with self.assertRaises(mrpack.MrpackError) as ctx:
                self.build()
        self.assertIn("CDN", str(ctx.exception))

    def test_sha256_handler_redirect_outside_cdn_aborts_build(self) -> None:
        toml = self.site_root / "v" / MC / "padrao" / "mods" / "sodium.pw.toml"
        toml.write_text(
            toml.read_text(encoding="utf-8")
            .replace('hash-format = "sha512"', 'hash-format = "sha256"')
            .replace(DIGEST, hashlib.sha256(b"content").hexdigest()),
            encoding="utf-8",
        )
        self.files["v1"]["files"] = [
            {
                "filename": "sodium.jar",
                "url": "https://cdn.modrinth.com/data/sodium/versions/v1/sodium.jar",
                "hashes": {"sha1": "a" * 40, "sha512": DIGEST},
                "size": 7,
            }
        ]

        class RedirectingOpener:
            def open(self, request, timeout=None):
                mrpack._CdnRedirectHandler().redirect_request(
                    request, None, 302, "Found", {}, "https://evil.test/sodium.jar"
                )

        with mock.patch.object(mrpack, "_DOWNLOAD_OPENER", RedirectingOpener()):
            with self.assertRaises(mrpack.MrpackError) as ctx:
                self.build()
        self.assertIn("CDN", str(ctx.exception))

    def test_sha256_total_cap_with_real_downloader(self) -> None:
        content = b"sha-content"
        sha = hashlib.sha256(content).hexdigest()
        toml = self.site_root / "v" / MC / "padrao" / "mods" / "sodium.pw.toml"
        toml.write_text(
            toml.read_text(encoding="utf-8")
            .replace('hash-format = "sha512"', 'hash-format = "sha256"')
            .replace(DIGEST, sha),
            encoding="utf-8",
        )
        self.files["v1"]["files"] = [
            {
                "filename": "other.jar",
                "url": "https://cdn.modrinth.com/data/sodium/versions/v1/other.jar",
                "hashes": {"sha1": "a" * 40, "sha512": DIGEST},
                "size": 5,
            },
            {
                "filename": "sodium.jar",
                "url": "https://cdn.modrinth.com/data/sodium/versions/v1/sodium.jar",
                "hashes": {"sha1": "a" * 40, "sha512": DIGEST},
                "size": len(content),
            },
        ]
        opener = FakeOpener(
            FakeResponse(b"12345", "https://cdn.modrinth.com/data/sodium/versions/v1/other.jar")
        )
        with mock.patch.object(mrpack, "MAX_TOTAL_DOWNLOAD_BYTES", 8):
            with mock.patch.object(mrpack, "_DOWNLOAD_OPENER", opener):
                with self.assertRaises(mrpack.MrpackError) as ctx:
                    self.build()
        self.assertIn("teto total", str(ctx.exception))

    def test_main_writes_mrpack_and_reports_errors(self) -> None:
        repo = self.root / "repo"
        write(repo / "site" / "config.toml", f'default_version = "{MC}"\ndefault_profile = "padrao"\n')
        out_dir = self.root / "climain"
        out = io.StringIO()
        with mock.patch.object(mrpack, "_fetch_version", self.fetch):
            with contextlib.redirect_stdout(out):
                code = mrpack.main(["--repo", str(repo), "--site", str(self.site_root), "--out-dir", str(out_dir)])
        self.assertEqual(0, code)
        self.assertTrue((out_dir / "vanilla-but-better-1.0.0.mrpack").is_file())
        self.assertIn("vanilla-but-better-1.0.0.mrpack", out.getvalue())

        err = io.StringIO()
        with contextlib.redirect_stderr(err):
            code = mrpack.main(
                ["--repo", str(self.root / "missing"), "--site", str(self.site_root), "--out-dir", str(out_dir)]
            )
        self.assertEqual(1, code)
        self.assertIn("mrpack.py:", err.getvalue())


class RepoNamingTest(unittest.TestCase):
    def test_real_pack_and_modrinth_slug_stay_in_sync(self) -> None:
        repo = TOOLS_DIR.parent
        pack = tomllib.loads((repo / "versions" / MC / "pack.toml").read_text(encoding="utf-8"))
        self.assertEqual("Vanilla But Better", pack["name"])
        slug = mrpack._pack_slug(pack["name"])
        self.assertEqual("vanilla-but-better", slug)
        config = tomllib.loads((repo / "site" / "config.toml").read_text(encoding="utf-8"))
        self.assertEqual(slug, config["modrinth_modpack"])
        modrinth = tomllib.loads((repo / "project" / "modrinth.toml").read_text(encoding="utf-8"))
        self.assertEqual(slug, modrinth["projects"]["modpack"])
        self.assertTrue((repo / "modrinth" / "descriptions" / f"{slug}.md").is_file())
        self.assertTrue((repo / "modrinth" / "icons" / f"{slug}.png").is_file())
        self.assertTrue((repo / "modrinth" / "icons" / f"{slug}.svg").is_file())
        workflow = (repo / ".github" / "workflows" / "pack.yml").read_text(encoding="utf-8")
        self.assertIn(f"mrpack/{slug}-*.mrpack", workflow)
        self.assertNotIn("mrpack/oficina-*.mrpack", workflow)


class ValidFilenameTest(unittest.TestCase):
    def test_rejects_reserved_windows_names_and_characters(self) -> None:
        for name in (
            "CON",
            "con.jar",
            "PRN.txt",
            "AUX",
            "NUL.jar",
            "CONIN$.jar",
            "CONOUT$.jar",
            "COM1.jar",
            "LPT9.dat",
            "name ",
            "a|b.jar",
            "a<b.jar",
            "a>b.jar",
            'a"b.jar',
            "a?b.jar",
            "a*b.jar",
            "a:b.jar",
            "name.",
        ):
            with self.subTest(name=name):
                self.assertFalse(mrpack._valid_filename(name))
        for name in ("console.jar", "com10.jar", "sodium-0.9.4+mc26.4.jar", "config.toml"):
            with self.subTest(name=name):
                self.assertTrue(mrpack._valid_filename(name))


class FakeResponse:
    def __init__(self, data: bytes, url: str = "", status: int = 200, headers=None) -> None:
        self.data = data
        self.url = url
        self.status = status
        self.headers = headers if headers is not None else {}
        self.read_sizes: list[int] = []

    def read(self, size: int = -1) -> bytes:
        self.read_sizes.append(size)
        if size < 0:
            return self.data
        return self.data[:size]

    def geturl(self) -> str:
        return self.url

    def __enter__(self):
        return self

    def __exit__(self, *exc) -> bool:
        return False


class FakeOpener:
    def __init__(self, response=None, exc: Exception | None = None) -> None:
        self.response = response
        self.exc = exc
        self.calls: list[tuple[object, object]] = []

    def open(self, request, timeout=None):
        self.calls.append((request, timeout))
        if self.exc is not None:
            raise self.exc
        return self.response


class SequenceOpener:
    def __init__(self, *results) -> None:
        self.results = list(results)
        self.calls: list[tuple[object, object]] = []

    def open(self, request, timeout=None):
        self.calls.append((request, timeout))
        if not self.results:
            raise AssertionError("chamada inesperada ao opener")
        result = self.results.pop(0)
        if isinstance(result, BaseException):
            raise result
        return result


def http_error(
    url: str,
    code: int,
    reason: str = "erro",
    body: io.BytesIO | None = None,
    headers: dict | Message | None = None,
) -> urllib.error.HTTPError:
    return urllib.error.HTTPError(
        url,
        code,
        reason,
        headers if headers is not None else {},
        body if body is not None else io.BytesIO(b"erro"),
    )


class ModrinthUrlTest(unittest.TestCase):
    def test_is_retryable_status_boundaries(self) -> None:
        for status in (429, 500, 503, 599):
            with self.subTest(status=status):
                self.assertTrue(modrinth_url.is_retryable_status(status))
        for status in (400, 408, 428, 430, 499, 600):
            with self.subTest(status=status):
                self.assertFalse(modrinth_url.is_retryable_status(status))

    def test_retry_delay_honors_retry_after_header(self) -> None:
        for headers, attempt, expected in (
            ({"Retry-After": "5"}, 1, 5.0),
            ({"Retry-After": "0"}, 0, 0.0),
            ({"Retry-After": " 7 "}, 0, 7.0),
            ({"retry-after": "7"}, 0, 7.0),
            ({"RETRY-AFTER": "6"}, 0, 6.0),
        ):
            with self.subTest(headers=headers, attempt=attempt):
                self.assertEqual(expected, modrinth_url.retry_delay_seconds(attempt, headers))
        message = Message()
        message["retry-after"] = "8"
        self.assertEqual(8.0, modrinth_url.retry_delay_seconds(0, message))

    def test_retry_delay_accepts_retry_after_boundaries(self) -> None:
        for value, expected in (
            ("10", 10.0),
            ("11", 10.0),
            ("99999999999999999999", 10.0),
            ("9" * 5000, 10.0),
            ("0" * 5000, 0.0),
            ("0" * 5000 + "5", 5.0),
            ("0" * 5000 + "11", 10.0),
            ("0007", 7.0),
        ):
            with self.subTest(value=value):
                self.assertEqual(expected, modrinth_url.retry_delay_seconds(0, {"Retry-After": value}))

    def test_retry_delay_falls_back_on_invalid_retry_after(self) -> None:
        for headers in (
            None,
            {},
            {"Retry-After": ""},
            {"Retry-After": "  "},
            {"Retry-After": "-5"},
            {"Retry-After": "+5"},
            {"Retry-After": "1.5"},
            {"Retry-After": "5, 6"},
            {"Retry-After": "soon"},
            {"Retry-After": "٥"},
            {"Retry-After": 123},
        ):
            with self.subTest(headers=headers):
                self.assertEqual(1.0, modrinth_url.retry_delay_seconds(0, headers))
                self.assertEqual(2.0, modrinth_url.retry_delay_seconds(1, headers))

    def test_retry_delay_parses_http_date_retry_after(self) -> None:
        now = datetime(2027, 1, 1, 0, 0, 0, tzinfo=timezone.utc)
        for value, expected in (
            ("Fri, 01 Jan 2027 00:00:06 GMT", 6.0),
            ("Fri, 01 Jan 2027 00:00:06", 6.0),
            ("Fri, 01 Jan 2027 00:01:00 GMT", 10.0),
            ("Thu, 31 Dec 2026 23:59:55 GMT", 0.0),
        ):
            with self.subTest(value=value):
                self.assertEqual(expected, modrinth_url.retry_delay_seconds(0, {"Retry-After": value}, now=now))


class MrpackDownloadTest(unittest.TestCase):
    CDN_URL = "https://cdn.modrinth.com/data/sodium/versions/v1/sodium.jar"

    def test_is_cdn_url_accepts_only_modrinth_cdn_https(self) -> None:
        self.assertTrue(mrpack._is_cdn_url(self.CDN_URL))
        self.assertTrue(mrpack._is_cdn_url("https://cdn.modrinth.com/"))
        for url in (
            "http://cdn.modrinth.com/x",
            "https://cdn.modrinth.com.evil.test/x",
            "https://cdn.modrinth.com@evil.test/x",
            "https://user:pass@cdn.modrinth.com/x",
            "https://cdn.modrinth.com",
            "https://evil.test/https://cdn.modrinth.com/x",
            "https://cdn.modrinth.com:8443/x",
            "https://cdn.modrinth.com./x",
            "not-a-url",
            "",
        ):
            with self.subTest(url=url):
                self.assertFalse(mrpack._is_cdn_url(url))

    def test_download_opener_uses_cdn_redirect_handler(self) -> None:
        handlers = mrpack._DOWNLOAD_OPENER.handlers
        self.assertTrue(any(isinstance(handler, mrpack._CdnRedirectHandler) for handler in handlers))

    def test_redirect_handler_rejects_targets_outside_cdn(self) -> None:
        handler = mrpack._CdnRedirectHandler()
        request = urllib.request.Request(self.CDN_URL)
        with self.assertRaises(mrpack._CdnUrlError) as ctx:
            handler.redirect_request(request, None, 302, "Found", {}, "https://evil.test/sodium.jar")
        self.assertIn("CDN", str(ctx.exception))
        allowed = handler.redirect_request(
            request, None, 302, "Found", {}, "https://cdn.modrinth.com/data/sodium/versions/v1/other.jar"
        )
        self.assertEqual("https://cdn.modrinth.com/data/sodium/versions/v1/other.jar", allowed.full_url)
        relative = handler.redirect_request(
            request, None, 302, "Found", {}, "/data/sodium/versions/v1/relative.jar"
        )
        self.assertEqual("https://cdn.modrinth.com/data/sodium/versions/v1/relative.jar", relative.full_url)

    def test_download_bytes_returns_bytes_within_limit(self) -> None:
        opener = FakeOpener(FakeResponse(b"1234", self.CDN_URL))
        with mock.patch.object(mrpack, "_DOWNLOAD_OPENER", opener):
            self.assertEqual(b"1234", mrpack._download_bytes(self.CDN_URL, max_bytes=4))

    def test_download_bytes_default_limit_reads_current_constant(self) -> None:
        opener = FakeOpener(FakeResponse(b"12345", self.CDN_URL))
        with mock.patch.object(mrpack, "MAX_DOWNLOAD_BYTES", 4), mock.patch.object(mrpack, "_DOWNLOAD_OPENER", opener):
            with self.assertRaises(mrpack.MrpackError) as ctx:
                mrpack._download_bytes(self.CDN_URL)
        self.assertIn("excede o teto de 4 bytes", str(ctx.exception))

    def test_download_bytes_caps_size_and_checks_final_url(self) -> None:
        response = FakeResponse(b"12345", self.CDN_URL)
        opener = FakeOpener(response)
        with mock.patch.object(mrpack, "_DOWNLOAD_OPENER", opener):
            with self.assertRaises(mrpack.MrpackError) as ctx:
                mrpack._download_bytes(self.CDN_URL, max_bytes=4)
        self.assertIn("excede o teto", str(ctx.exception))
        self.assertEqual([5], response.read_sizes)
        self.assertEqual(self.CDN_URL, opener.calls[0][0].full_url)
        self.assertEqual(60, opener.calls[0][1])

    def test_download_bytes_rejects_final_url_outside_cdn(self) -> None:
        opener = FakeOpener(FakeResponse(b"ok", "https://evil.test/sodium.jar"))
        with mock.patch.object(mrpack, "_DOWNLOAD_OPENER", opener):
            with self.assertRaises(mrpack.MrpackError) as ctx:
                mrpack._download_bytes(self.CDN_URL)
        self.assertIn("CDN", str(ctx.exception))

    def test_download_bytes_rejects_other_host_before_opening(self) -> None:
        opener = FakeOpener(FakeResponse(b"ok", "https://evil.test/x"))
        with mock.patch.object(mrpack, "_DOWNLOAD_OPENER", opener):
            with self.assertRaises(mrpack.MrpackError) as ctx:
                mrpack._download_bytes("https://evil.test/sodium.jar")
        self.assertIn("CDN", str(ctx.exception))
        self.assertEqual([], opener.calls)

    def test_download_bytes_wraps_low_level_exceptions(self) -> None:
        value_opener = FakeOpener(exc=ValueError("url inválida"))
        sleeps = []
        with mock.patch.object(mrpack, "_DOWNLOAD_OPENER", value_opener), mock.patch("time.sleep", sleeps.append):
            with self.assertRaises(mrpack.MrpackError) as ctx:
                mrpack._download_bytes(self.CDN_URL)
        self.assertEqual(f"não consegui baixar {self.CDN_URL}: url inválida", str(ctx.exception))
        self.assertEqual(1, len(value_opener.calls))
        self.assertEqual([], sleeps)
        http_opener = FakeOpener(exc=http.client.HTTPException("resposta quebrada"))
        sleeps = []
        with mock.patch.object(mrpack, "_DOWNLOAD_OPENER", http_opener), mock.patch("time.sleep", sleeps.append):
            with self.assertRaises(mrpack.MrpackError) as ctx:
                mrpack._download_bytes(self.CDN_URL)
        self.assertEqual(f"não consegui baixar {self.CDN_URL}: resposta quebrada", str(ctx.exception))
        self.assertEqual(3, len(http_opener.calls))
        self.assertEqual([1.0, 2.0], sleeps)

    def test_download_bytes_retries_transient_status_with_backoff(self) -> None:
        opener = SequenceOpener(http_error(self.CDN_URL, 503), FakeResponse(b"ok", self.CDN_URL))
        sleeps = []
        with mock.patch.object(mrpack, "_DOWNLOAD_OPENER", opener), mock.patch("time.sleep", sleeps.append):
            try:
                data = mrpack._download_bytes(self.CDN_URL)
            except mrpack.MrpackError as exc:
                self.fail(f"download transitório falhou sem retry: {exc}")
        self.assertEqual(b"ok", data)
        self.assertEqual(2, len(opener.calls))
        self.assertEqual([1.0], sleeps)
        self.assertIsNot(opener.calls[0][0], opener.calls[1][0])
        for request, timeout in opener.calls:
            self.assertEqual(self.CDN_URL, request.full_url)
            self.assertEqual(mrpack.USER_AGENT, request.get_header("User-agent"))
            self.assertEqual(60, timeout)

    def test_download_bytes_honors_retry_after_seconds(self) -> None:
        opener = SequenceOpener(
            http_error(self.CDN_URL, 429, "Too Many Requests", headers={"Retry-After": "4"}),
            FakeResponse(b"ok", self.CDN_URL),
        )
        sleeps = []
        with mock.patch.object(mrpack, "_DOWNLOAD_OPENER", opener), mock.patch("time.sleep", sleeps.append):
            try:
                data = mrpack._download_bytes(self.CDN_URL)
            except mrpack.MrpackError as exc:
                self.fail(f"download transitório falhou sem retry: {exc}")
        self.assertEqual(b"ok", data)
        self.assertEqual(2, len(opener.calls))
        self.assertEqual([4.0], sleeps)

    def test_download_bytes_clamps_retry_after_header(self) -> None:
        opener = SequenceOpener(
            http_error(self.CDN_URL, 503, "Service Unavailable", headers={"Retry-After": "999"}),
            FakeResponse(b"ok", self.CDN_URL),
        )
        sleeps = []
        with mock.patch.object(mrpack, "_DOWNLOAD_OPENER", opener), mock.patch("time.sleep", sleeps.append):
            try:
                data = mrpack._download_bytes(self.CDN_URL)
            except mrpack.MrpackError as exc:
                self.fail(f"download transitório falhou sem retry: {exc}")
        self.assertEqual(b"ok", data)
        self.assertEqual([10.0], sleeps)

    def test_download_bytes_invalid_retry_after_falls_back_to_backoff(self) -> None:
        opener = SequenceOpener(
            http_error(self.CDN_URL, 503, "Service Unavailable", headers={"Retry-After": "soon"}),
            FakeResponse(b"ok", self.CDN_URL),
        )
        sleeps = []
        with mock.patch.object(mrpack, "_DOWNLOAD_OPENER", opener), mock.patch("time.sleep", sleeps.append):
            try:
                data = mrpack._download_bytes(self.CDN_URL)
            except mrpack.MrpackError as exc:
                self.fail(f"download transitório falhou sem retry: {exc}")
        self.assertEqual(b"ok", data)
        self.assertEqual([1.0], sleeps)

    def test_download_bytes_retry_after_applies_only_to_status_attempt(self) -> None:
        opener = SequenceOpener(
            http_error(self.CDN_URL, 429, "Too Many Requests", headers={"Retry-After": "4"}),
            urllib.error.URLError("offline"),
            FakeResponse(b"ok", self.CDN_URL),
        )
        sleeps = []
        with mock.patch.object(mrpack, "_DOWNLOAD_OPENER", opener), mock.patch("time.sleep", sleeps.append):
            try:
                data = mrpack._download_bytes(self.CDN_URL)
            except mrpack.MrpackError as exc:
                self.fail(f"download transitório falhou sem retry: {exc}")
        self.assertEqual(b"ok", data)
        self.assertEqual(3, len(opener.calls))
        self.assertEqual([4.0, 2.0], sleeps)

    def test_download_bytes_retries_network_errors(self) -> None:
        for exc in (
            urllib.error.URLError("offline"),
            TimeoutError("timed out"),
            OSError("connection reset"),
            http.client.HTTPException("quebrado"),
        ):
            with self.subTest(exc=type(exc).__name__):
                opener = SequenceOpener(exc, FakeResponse(b"ok", self.CDN_URL))
                sleeps = []
                with mock.patch.object(mrpack, "_DOWNLOAD_OPENER", opener), mock.patch("time.sleep", sleeps.append):
                    try:
                        data = mrpack._download_bytes(self.CDN_URL)
                    except mrpack.MrpackError as error:
                        self.fail(f"download falhou sem retry para {type(exc).__name__}: {error}")
                self.assertEqual(b"ok", data)
                self.assertEqual(2, len(opener.calls))
                self.assertEqual([1.0], sleeps)

    def test_download_bytes_gives_up_after_three_transient_failures(self) -> None:
        bodies = [io.BytesIO(b"erro"), io.BytesIO(b"erro"), io.BytesIO(b"erro")]
        opener = SequenceOpener(
            http_error(self.CDN_URL, 503, body=bodies[0]),
            http_error(self.CDN_URL, 503, body=bodies[1]),
            http_error(self.CDN_URL, 503, body=bodies[2]),
        )
        sleeps = []
        with mock.patch.object(mrpack, "_DOWNLOAD_OPENER", opener), mock.patch("time.sleep", sleeps.append):
            with self.assertRaises(mrpack.MrpackError) as ctx:
                mrpack._download_bytes(self.CDN_URL)
        self.assertEqual(f"não consegui baixar {self.CDN_URL}: HTTP Error 503: erro", str(ctx.exception))
        self.assertEqual(3, len(opener.calls))
        self.assertEqual([1.0, 2.0], sleeps)
        self.assertEqual([], opener.results)
        self.assertTrue(all(body.closed for body in bodies))

    def test_download_bytes_does_not_retry_non_transient_failures(self) -> None:
        for name, opener, expected in (
            ("404", SequenceOpener(http_error(self.CDN_URL, 404, "Not Found")), "HTTP Error 404: Not Found"),
            (
                "404-retry-after",
                SequenceOpener(http_error(self.CDN_URL, 404, "Not Found", headers={"Retry-After": "5"})),
                "HTTP Error 404: Not Found",
            ),
            ("value", SequenceOpener(ValueError("url inválida")), "url inválida"),
        ):
            with self.subTest(case=name):
                sleeps = []
                with mock.patch.object(mrpack, "_DOWNLOAD_OPENER", opener), mock.patch("time.sleep", sleeps.append):
                    with self.assertRaises(mrpack.MrpackError) as ctx:
                        mrpack._download_bytes(self.CDN_URL)
                self.assertEqual(f"não consegui baixar {self.CDN_URL}: {expected}", str(ctx.exception))
                self.assertEqual(1, len(opener.calls))
                self.assertEqual([], sleeps)

    def test_download_bytes_does_not_retry_cdn_url_error_or_download_limit(self) -> None:
        outside = FakeOpener(FakeResponse(b"ok", "https://evil.test/sodium.jar"))
        sleeps = []
        with mock.patch.object(mrpack, "_DOWNLOAD_OPENER", outside), mock.patch("time.sleep", sleeps.append):
            with self.assertRaises(mrpack._CdnUrlError) as ctx:
                mrpack._download_bytes(self.CDN_URL)
        self.assertIn("CDN", str(ctx.exception))
        self.assertEqual(1, len(outside.calls))
        self.assertEqual([], sleeps)
        handler_reject = FakeOpener(exc=mrpack._CdnUrlError("redirect para fora do CDN do Modrinth"))
        sleeps = []
        with mock.patch.object(mrpack, "_DOWNLOAD_OPENER", handler_reject), mock.patch(
            "time.sleep", sleeps.append
        ):
            with self.assertRaises(mrpack._CdnUrlError) as ctx:
                mrpack._download_bytes(self.CDN_URL)
        self.assertIn("CDN", str(ctx.exception))
        self.assertEqual(1, len(handler_reject.calls))
        self.assertEqual([], sleeps)
        too_big = FakeOpener(FakeResponse(b"12345", self.CDN_URL))
        sleeps = []
        with mock.patch.object(mrpack, "_DOWNLOAD_OPENER", too_big), mock.patch("time.sleep", sleeps.append):
            with self.assertRaises(mrpack._DownloadLimitError) as ctx:
                mrpack._download_bytes(self.CDN_URL, max_bytes=4)
        self.assertIn("excede o teto de 4 bytes", str(ctx.exception))
        self.assertEqual(1, len(too_big.calls))
        self.assertEqual([], sleeps)

    def test_download_bytes_closes_http_error_body(self) -> None:
        retry_body = io.BytesIO(b"erro")
        opener = SequenceOpener(
            http_error(self.CDN_URL, 503, "Service Unavailable", retry_body),
            FakeResponse(b"ok", self.CDN_URL),
        )
        sleeps = []
        with mock.patch.object(mrpack, "_DOWNLOAD_OPENER", opener), mock.patch("time.sleep", sleeps.append):
            try:
                data = mrpack._download_bytes(self.CDN_URL)
            except mrpack.MrpackError as exc:
                self.fail(f"download transitório falhou sem retry: {exc}")
        self.assertEqual(b"ok", data)
        self.assertTrue(retry_body.closed)
        not_found_body = io.BytesIO(b"erro")
        opener = SequenceOpener(http_error(self.CDN_URL, 404, "Not Found", not_found_body))
        with mock.patch.object(mrpack, "_DOWNLOAD_OPENER", opener):
            with self.assertRaises(mrpack.MrpackError):
                mrpack._download_bytes(self.CDN_URL)
        self.assertTrue(not_found_body.closed)

    def test_fetch_version_wraps_decode_and_http_exceptions(self) -> None:
        url = "https://api.modrinth.com/v2/version/v1"
        decode_opener = FakeOpener(FakeResponse(b"\xff\xfe", url))
        sleeps = []
        with mock.patch.object(mrpack, "_API_OPENER", decode_opener), mock.patch("time.sleep", sleeps.append):
            with self.assertRaises(mrpack.MrpackError) as ctx:
                mrpack._fetch_version("v1")
        self.assertIn("v1", str(ctx.exception))
        self.assertIn("codec", str(ctx.exception))
        self.assertEqual(1, len(decode_opener.calls))
        self.assertEqual([], sleeps)
        http_opener = FakeOpener(exc=http.client.HTTPException("quebrado"))
        with mock.patch.object(mrpack, "_API_OPENER", http_opener), mock.patch("time.sleep", sleeps.append):
            with self.assertRaises(mrpack.MrpackError) as ctx:
                mrpack._fetch_version("v1")
        self.assertIn("v1", str(ctx.exception))
        self.assertEqual(3, len(http_opener.calls))
        self.assertEqual([1.0, 2.0], sleeps)

    def test_fetch_version_retries_transient_status_with_backoff(self) -> None:
        url = "https://api.modrinth.com/v2/version/v1"
        opener = SequenceOpener(http_error(url, 503, "Service Unavailable"), FakeResponse(b'{"id": "v1"}', url))
        sleeps = []
        with mock.patch.object(mrpack, "_API_OPENER", opener), mock.patch("time.sleep", sleeps.append):
            self.assertEqual({"id": "v1"}, mrpack._fetch_version("v1"))
        self.assertEqual(2, len(opener.calls))
        self.assertEqual([1.0], sleeps)

    def test_fetch_version_honors_retry_after_seconds(self) -> None:
        url = "https://api.modrinth.com/v2/version/v1"
        opener = SequenceOpener(
            http_error(url, 429, "Too Many Requests", headers={"Retry-After": "4"}),
            FakeResponse(b'{"id": "v1"}', url),
        )
        sleeps = []
        with mock.patch.object(mrpack, "_API_OPENER", opener), mock.patch("time.sleep", sleeps.append):
            self.assertEqual({"id": "v1"}, mrpack._fetch_version("v1"))
        self.assertEqual(2, len(opener.calls))
        self.assertEqual([4.0], sleeps)

    def test_fetch_version_clamps_retry_after_header(self) -> None:
        url = "https://api.modrinth.com/v2/version/v1"
        opener = SequenceOpener(
            http_error(url, 503, "Service Unavailable", headers={"Retry-After": "999"}),
            FakeResponse(b'{"id": "v1"}', url),
        )
        sleeps = []
        with mock.patch.object(mrpack, "_API_OPENER", opener), mock.patch("time.sleep", sleeps.append):
            self.assertEqual({"id": "v1"}, mrpack._fetch_version("v1"))
        self.assertEqual([10.0], sleeps)

    def test_fetch_version_invalid_retry_after_falls_back_to_backoff(self) -> None:
        url = "https://api.modrinth.com/v2/version/v1"
        opener = SequenceOpener(
            http_error(url, 503, "Service Unavailable", headers={"Retry-After": "soon"}),
            FakeResponse(b'{"id": "v1"}', url),
        )
        sleeps = []
        with mock.patch.object(mrpack, "_API_OPENER", opener), mock.patch("time.sleep", sleeps.append):
            self.assertEqual({"id": "v1"}, mrpack._fetch_version("v1"))
        self.assertEqual([1.0], sleeps)

    def test_fetch_version_retry_after_applies_only_to_status_attempt(self) -> None:
        url = "https://api.modrinth.com/v2/version/v1"
        opener = SequenceOpener(
            http_error(url, 429, "Too Many Requests", headers={"Retry-After": "4"}),
            urllib.error.URLError("offline"),
            FakeResponse(b'{"id": "v1"}', url),
        )
        sleeps = []
        with mock.patch.object(mrpack, "_API_OPENER", opener), mock.patch("time.sleep", sleeps.append):
            self.assertEqual({"id": "v1"}, mrpack._fetch_version("v1"))
        self.assertEqual(3, len(opener.calls))
        self.assertEqual([4.0, 2.0], sleeps)

    def test_fetch_version_retries_network_errors_up_to_three_attempts(self) -> None:
        url = "https://api.modrinth.com/v2/version/v1"
        opener = SequenceOpener(
            http_error(url, 429, "Too Many Requests"),
            urllib.error.URLError("offline"),
            FakeResponse(b'{"id": "v1"}', url),
        )
        sleeps = []
        with mock.patch.object(mrpack, "_API_OPENER", opener), mock.patch("time.sleep", sleeps.append):
            self.assertEqual({"id": "v1"}, mrpack._fetch_version("v1"))
        self.assertEqual(3, len(opener.calls))
        self.assertEqual([1.0, 2.0], sleeps)

    def test_fetch_version_retries_timeout_and_oserror(self) -> None:
        url = "https://api.modrinth.com/v2/version/v1"
        for exc in (TimeoutError("timed out"), OSError("connection reset")):
            with self.subTest(exc=type(exc).__name__):
                opener = SequenceOpener(exc, FakeResponse(b'{"id": "v1"}', url))
                sleeps = []
                with mock.patch.object(mrpack, "_API_OPENER", opener), mock.patch("time.sleep", sleeps.append):
                    self.assertEqual({"id": "v1"}, mrpack._fetch_version("v1"))
                self.assertEqual(2, len(opener.calls))
                self.assertEqual([1.0], sleeps)

    def test_fetch_version_gives_up_after_three_transient_failures(self) -> None:
        url = "https://api.modrinth.com/v2/version/v1"
        opener = SequenceOpener(http_error(url, 503), http_error(url, 503), http_error(url, 503))
        sleeps = []
        with mock.patch.object(mrpack, "_API_OPENER", opener), mock.patch("time.sleep", sleeps.append):
            with self.assertRaises(mrpack.MrpackError) as ctx:
                mrpack._fetch_version("v1")
        self.assertIn("não consegui consultar a versão v1 no Modrinth", str(ctx.exception))
        self.assertIn("HTTP Error 503: erro", str(ctx.exception))
        self.assertEqual(3, len(opener.calls))
        self.assertEqual([1.0, 2.0], sleeps)
        self.assertEqual([], opener.results)

    def test_fetch_version_closes_http_error_body(self) -> None:
        url = "https://api.modrinth.com/v2/version/v1"
        not_found_body = io.BytesIO(b"erro")
        opener = SequenceOpener(http_error(url, 404, "Not Found", not_found_body))
        with mock.patch.object(mrpack, "_API_OPENER", opener):
            with self.assertRaises(mrpack.MrpackError):
                mrpack._fetch_version("v1")
        self.assertTrue(not_found_body.closed)
        retry_body = io.BytesIO(b"erro")
        opener = SequenceOpener(
            http_error(url, 503, "Service Unavailable", retry_body), FakeResponse(b'{"id": "v1"}', url)
        )
        sleeps = []
        with mock.patch.object(mrpack, "_API_OPENER", opener), mock.patch("time.sleep", sleeps.append):
            self.assertEqual({"id": "v1"}, mrpack._fetch_version("v1"))
        self.assertTrue(retry_body.closed)

    def test_fetch_version_does_not_retry_non_transient_failures(self) -> None:
        url = "https://api.modrinth.com/v2/version/v1"
        for name, opener in (
            ("404", SequenceOpener(http_error(url, 404, "Not Found"))),
            ("404-retry-after", SequenceOpener(http_error(url, 404, "Not Found", headers={"Retry-After": "5"}))),
            ("json", SequenceOpener(FakeResponse(b"not json", url))),
        ):
            with self.subTest(case=name):
                sleeps = []
                with mock.patch.object(mrpack, "_API_OPENER", opener), mock.patch("time.sleep", sleeps.append):
                    with self.assertRaises(mrpack.MrpackError):
                        mrpack._fetch_version("v1")
                self.assertEqual(1, len(opener.calls))
                self.assertEqual([], sleeps)

    def test_fetch_version_rejects_oversized_response_and_reads_capped(self) -> None:
        url = "https://api.modrinth.com/v2/version/v1"
        response = FakeResponse(b"x" * 11, url)
        opener = FakeOpener(response)
        with mock.patch.object(mrpack, "MAX_API_BYTES", 10), mock.patch.object(
            mrpack, "_API_OPENER", opener
        ):
            with self.assertRaises(mrpack.MrpackError) as ctx:
                mrpack._fetch_version("v1")
        self.assertIn("excede o teto", str(ctx.exception))
        self.assertEqual([11], response.read_sizes)
        self.assertEqual(1, len(opener.calls))

    def test_fetch_version_accepts_exact_api_limit(self) -> None:
        url = "https://api.modrinth.com/v2/version/v1"
        response = FakeResponse(b'{"a": "b"}', url)
        with mock.patch.object(mrpack, "MAX_API_BYTES", 10), mock.patch.object(
            mrpack, "_API_OPENER", FakeOpener(response)
        ):
            self.assertEqual({"a": "b"}, mrpack._fetch_version("v1"))
        self.assertEqual([11], response.read_sizes)

    def test_fetch_version_rejects_final_url_outside_api(self) -> None:
        opener = FakeOpener(FakeResponse(b"{}", "https://evil.test/v2/version/v1"))
        with mock.patch.object(mrpack, "_API_OPENER", opener):
            with self.assertRaises(mrpack.MrpackError) as ctx:
                mrpack._fetch_version("v1")
        self.assertIn("API", str(ctx.exception))
        self.assertEqual(1, len(opener.calls))

    def test_fetch_version_rejects_initial_url_outside_api_before_opening(self) -> None:
        for base in (
            "https://evil.test/v2",
            "https://api.modrinth.com/v1",
            "https://api.modrinth.com/v2?x=1",
        ):
            with self.subTest(base=base):
                opener = FakeOpener(FakeResponse(b"{}", "https://api.modrinth.com/v2/version/v1"))
                with mock.patch.object(mrpack, "API_BASE", base), mock.patch.object(mrpack, "_API_OPENER", opener):
                    with self.assertRaises(mrpack.MrpackError) as ctx:
                        mrpack._fetch_version("v1")
                self.assertIn("API", str(ctx.exception))
                self.assertEqual([], opener.calls)

    def test_fetch_api_opener_uses_redirect_handler_and_is_api_url(self) -> None:
        handlers = mrpack._API_OPENER.handlers
        handler = next(h for h in handlers if isinstance(h, modrinth_url.ApiRedirectHandler))
        self.assertTrue(modrinth_url.is_api_url("https://api.modrinth.com/v2/version/v1"))
        for url in (
            "http://api.modrinth.com/v2/version/v1",
            "https://api.modrinth.com.evil.test/v2/x",
            "https://api.modrinth.com@evil.test/v2/x",
            "https://user:pass@api.modrinth.com/v2/x",
            "https://api.modrinth.com:8443/v2/x",
            "https://api.modrinth.com",
            "https://api.modrinth.com/",
            "https://api.modrinth.com/v1/version/v1",
            "https://api.modrinth.com/v2evil/version/v1",
            "https://api.modrinth.com/v2/../v1/version/v1",
            "https://api.modrinth.com/v2/%2e%2e/v1/version/v1",
            "https://api.modrinth.com/v2/%252e%252e/v1/version/v1",
            "https://api.modrinth.com/v2/..%5c/v1/version/v1",
            "https://api.modrinth.com/v2/..\\v1/version/v1",
            "https://api.modrinth.com/v2/version/v1?x=1",
            "https://api.modrinth.com/v2/version/v1?",
            "https://api.modrinth.com/v2/version/v1#x",
            "https://api.modrinth.com/v2/version/v1#",
            "https://api.modrinth.com/v2/version/v1 ",
            "https://api.modrinth.com/v2/version/v1\x00",
            "not-a-url",
        ):
            with self.subTest(url=url):
                self.assertFalse(modrinth_url.is_api_url(url))
        request = urllib.request.Request("https://api.modrinth.com/v2/version/v1")
        with self.assertRaises(mrpack.MrpackError) as ctx:
            handler.redirect_request(request, None, 302, "Found", {}, "https://evil.test/v2/version/v1")
        self.assertIn("API", str(ctx.exception))
        allowed = handler.redirect_request(
            request, None, 302, "Found", {}, "https://api.modrinth.com/v2/version/v2"
        )
        self.assertEqual("https://api.modrinth.com/v2/version/v2", allowed.full_url)


class FakeTransport:
    def __init__(self, routes: dict[tuple[str, str], tuple[int, bytes]]) -> None:
        self.routes = routes
        self.calls: list[tuple[str, str, dict, bytes | None]] = []

    def __call__(self, method: str, url: str, headers: dict, body: bytes | None):
        self.calls.append((method, url, headers, body))
        status, payload = self.routes.get((method, url), (404, b"not found"))
        return status, {}, payload


class SequenceTransport:
    def __init__(self, *results) -> None:
        self.results = list(results)
        self.calls: list[tuple[str, str, dict, bytes | None]] = []

    def __call__(self, method: str, url: str, headers: dict, body: bytes | None):
        self.calls.append((method, url, headers, body))
        if not self.results:
            raise AssertionError("chamada inesperada ao transporte")
        result = self.results.pop(0)
        if isinstance(result, BaseException):
            raise result
        return result


class PublishTest(unittest.TestCase):
    def make_api(self, routes):
        transport = FakeTransport(routes)
        api = modrinth_publish.ModrinthApi("token-123", request=transport)
        return api, transport

    def test_publish_creates_version_when_absent(self) -> None:
        routes = {
            ("GET", "https://api.modrinth.com/v2/project/oficina-checkpoint"): (200, json.dumps({"id": "P1"}).encode()),
            ("GET", "https://api.modrinth.com/v2/project/oficina-checkpoint/version"): (200, b"[]"),
            ("POST", "https://api.modrinth.com/v2/version"): (200, b"{}"),
        }
        api, transport = self.make_api(routes)
        content = b"jar-content"

        result = modrinth_publish.publish_artifact(
            api, "oficina-checkpoint", "0.1.0", "Oficina — Checkpoints 0.1.0", MC, ["fabric"], "checkpoint-0.1.0.jar", content
        )

        self.assertEqual("publicado", result)
        post = [call for call in transport.calls if call[0] == "POST"]
        self.assertEqual(1, len(post))
        method, url, headers, body = post[0]
        self.assertEqual("https://api.modrinth.com/v2/version", url)
        self.assertEqual("token-123", headers["Authorization"])
        text = body.decode("utf-8", errors="replace")
        self.assertIn('"project_id": "P1"', text)
        self.assertIn('"version_number": "0.1.0"', text)
        self.assertIn('"game_versions": ["26.4.1"]', text)
        self.assertIn('"loaders": ["fabric"]', text)
        self.assertIn("jar-content", text)

    def test_publish_skips_identical_version(self) -> None:
        content = b"same-bytes"
        sha = hashlib.sha512(content).hexdigest()
        routes = {
            ("GET", "https://api.modrinth.com/v2/project/oficina"): (200, json.dumps({"id": "P2"}).encode()),
            ("GET", "https://api.modrinth.com/v2/project/oficina/version"): (
                200,
                json.dumps([{"version_number": "1.0.0", "files": [{"hashes": {"sha512": sha}}]}]).encode(),
            ),
        }
        api, transport = self.make_api(routes)

        result = modrinth_publish.publish_artifact(api, "oficina", "1.0.0", "Oficina 1.0.0", MC, ["fabric"], "oficina.mrpack", content)

        self.assertEqual("skip", result)
        self.assertFalse(any(call[0] == "POST" for call in transport.calls))

    def test_publish_rejects_same_version_with_different_hash(self) -> None:
        routes = {
            ("GET", "https://api.modrinth.com/v2/project/oficina"): (200, json.dumps({"id": "P2"}).encode()),
            ("GET", "https://api.modrinth.com/v2/project/oficina/version"): (
                200,
                json.dumps([{"version_number": "1.0.0", "files": [{"hashes": {"sha512": "f" * 128}}]}]).encode(),
            ),
        }
        api, _transport = self.make_api(routes)

        with self.assertRaises(modrinth_publish.PublishError) as ctx:
            modrinth_publish.publish_artifact(api, "oficina", "1.0.0", "Oficina 1.0.0", MC, ["fabric"], "oficina.mrpack", b"x")
        self.assertIn("bump", str(ctx.exception))

    def test_publish_rejects_empty_token(self) -> None:
        with self.assertRaises(modrinth_publish.PublishError) as ctx:
            modrinth_publish.ModrinthApi("")
        self.assertIn("MODRINTH_TOKEN", str(ctx.exception))

    def test_publish_reports_missing_project(self) -> None:
        api, _transport = self.make_api({})

        with self.assertRaises(modrinth_publish.PublishError) as ctx:
            modrinth_publish.publish_artifact(api, "nao-existe", "0.1.0", "X", MC, ["fabric"], "x.jar", b"x")
        self.assertIn("nao-existe", str(ctx.exception))

    def test_gradle_property_accepts_spaces_around_equals(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "gradle.properties"
            path.write_text(
                "# comentário\n# mod_version = 9.9.9\noutra_mod_version = 9\n"
                "mod_version = 0.1.0\nminecraft_version   =   26.4.1\n",
                encoding="utf-8",
            )
            self.assertEqual("0.1.0", modrinth_publish._gradle_property(path, "mod_version"))
            self.assertEqual("26.4.1", modrinth_publish._gradle_property(path, "minecraft_version"))

    def test_gradle_property_rejects_invalid_utf8(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "gradle.properties"
            path.write_bytes(b"\xff\xfe")
            with self.assertRaises(modrinth_publish.PublishError) as ctx:
                modrinth_publish._gradle_property(path, "mod_version")
            self.assertIn("não consegui ler", str(ctx.exception))

    def test_get_project_distinguishes_not_found_from_auth_and_network(self) -> None:
        api, _transport = self.make_api({})
        with self.assertRaises(modrinth_publish.PublishError) as ctx:
            api.get_project("nao-existe")
        self.assertIn("projeto não encontrado", str(ctx.exception))
        self.assertIn("nao-existe", str(ctx.exception))

        routes = {("GET", "https://api.modrinth.com/v2/project/oficina"): (401, b'{"error":"unauthorized"}')}
        api, _transport = self.make_api(routes)
        with self.assertRaises(modrinth_publish.PublishError) as ctx:
            api.get_project("oficina")
        message = str(ctx.exception)
        self.assertIn("401", message)
        self.assertNotIn("não encontrado", message)

        api = modrinth_publish.ModrinthApi("token-123")
        opener = FakeOpener(exc=urllib.error.URLError("offline"))
        sleeps = []
        with mock.patch.object(modrinth_publish, "_API_OPENER", opener), mock.patch("time.sleep", sleeps.append):
            with self.assertRaises(modrinth_publish.PublishError) as ctx:
                api.get_project("oficina")
        self.assertIn("falha de rede", str(ctx.exception))
        self.assertNotIn("não encontrado", str(ctx.exception))
        self.assertEqual(3, len(opener.calls))
        self.assertEqual([1.0, 2.0], sleeps)

    def test_get_project_retries_transient_status_with_backoff(self) -> None:
        transport = SequenceTransport((503, {}, b"busy"), (200, {}, b'{"id": "P1"}'))
        api = modrinth_publish.ModrinthApi("token-123", request=transport)
        sleeps = []
        with mock.patch("time.sleep", sleeps.append):
            self.assertEqual({"id": "P1"}, api.get_project("oficina"))
        self.assertEqual(2, len(transport.calls))
        self.assertEqual([1.0], sleeps)

    def test_get_project_honors_retry_after_header(self) -> None:
        transport = SequenceTransport(
            (429, {"Retry-After": "3"}, b"slow down"), (200, {}, b'{"id": "P1"}')
        )
        api = modrinth_publish.ModrinthApi("token-123", request=transport)
        sleeps = []
        with mock.patch("time.sleep", sleeps.append):
            self.assertEqual({"id": "P1"}, api.get_project("oficina"))
        self.assertEqual(2, len(transport.calls))
        self.assertEqual([3.0], sleeps)

    def test_request_clamps_and_falls_back_retry_after_header(self) -> None:
        for value, expected in (("999", 10.0), ("invalid", 1.0)):
            with self.subTest(value=value):
                transport = SequenceTransport(
                    (503, {"Retry-After": value}, b"busy"), (200, {}, b'{"id": "P1"}')
                )
                api = modrinth_publish.ModrinthApi("token-123", request=transport)
                sleeps = []
                with mock.patch("time.sleep", sleeps.append):
                    self.assertEqual({"id": "P1"}, api.get_project("oficina"))
                self.assertEqual([expected], sleeps)

    def test_list_versions_retries_429_and_5xx_up_to_three_attempts(self) -> None:
        transport = SequenceTransport((429, {}, b"slow down"), (502, {}, b"bad gateway"), (200, {}, b"[]"))
        api = modrinth_publish.ModrinthApi("token-123", request=transport)
        sleeps = []
        with mock.patch("time.sleep", sleeps.append):
            self.assertEqual([], api.list_versions("oficina"))
        self.assertEqual(3, len(transport.calls))
        self.assertEqual([1.0, 2.0], sleeps)
        self.assertEqual([], transport.results)

    def test_request_gives_up_after_three_transient_get_failures(self) -> None:
        transport = SequenceTransport(
            (503, {}, b"busy"), (503, {}, b"busy"), (503, {}, b"busy")
        )
        api = modrinth_publish.ModrinthApi("token-123", request=transport)
        sleeps = []
        with mock.patch("time.sleep", sleeps.append):
            with self.assertRaises(modrinth_publish.PublishError) as ctx:
                api.get_project("oficina")
        self.assertIn("503", str(ctx.exception))
        self.assertEqual(3, len(transport.calls))
        self.assertEqual([1.0, 2.0], sleeps)
        self.assertEqual([], transport.results)

    def test_get_project_retries_transient_network_errors(self) -> None:
        url = "https://api.modrinth.com/v2/project/oficina"
        opener = SequenceOpener(urllib.error.URLError("offline"), FakeResponse(b'{"id": "P1"}', url))
        api = modrinth_publish.ModrinthApi("token-123")
        sleeps = []
        with mock.patch.object(modrinth_publish, "_API_OPENER", opener), mock.patch("time.sleep", sleeps.append):
            self.assertEqual({"id": "P1"}, api.get_project("oficina"))
        self.assertEqual(2, len(opener.calls))
        self.assertEqual([1.0], sleeps)

    def test_get_project_honors_retry_after_from_urllib_http_error(self) -> None:
        url = "https://api.modrinth.com/v2/project/oficina"
        body = io.BytesIO(b"slow down")
        headers = Message()
        headers["Retry-After"] = "6"
        error = http_error(url, 429, "Too Many Requests", body=body, headers=headers)
        opener = SequenceOpener(error, FakeResponse(b'{"id": "P1"}', url))
        api = modrinth_publish.ModrinthApi("token-123")
        sleeps = []
        with mock.patch.object(modrinth_publish, "_API_OPENER", opener), mock.patch("time.sleep", sleeps.append):
            self.assertEqual({"id": "P1"}, api.get_project("oficina"))
        self.assertEqual(2, len(opener.calls))
        self.assertEqual([6.0], sleeps)
        self.assertTrue(body.closed)

    def test_request_get_retry_after_applies_only_to_status_attempt(self) -> None:
        transport = SequenceTransport(
            (429, {"Retry-After": "4"}, b"slow down"),
            modrinth_publish._TransientNetworkError("offline"),
            (200, {}, b'{"id": "P1"}'),
        )
        api = modrinth_publish.ModrinthApi("token-123", request=transport)
        sleeps = []
        with mock.patch("time.sleep", sleeps.append):
            self.assertEqual({"id": "P1"}, api.get_project("oficina"))
        self.assertEqual(3, len(transport.calls))
        self.assertEqual([4.0, 2.0], sleeps)

    def test_get_project_retries_timeout_and_oserror(self) -> None:
        url = "https://api.modrinth.com/v2/project/oficina"
        for exc in (TimeoutError("timed out"), OSError("connection reset")):
            with self.subTest(exc=type(exc).__name__):
                opener = SequenceOpener(exc, FakeResponse(b'{"id": "P1"}', url))
                api = modrinth_publish.ModrinthApi("token-123")
                sleeps = []
                with mock.patch.object(modrinth_publish, "_API_OPENER", opener), mock.patch(
                    "time.sleep", sleeps.append
                ):
                    self.assertEqual({"id": "P1"}, api.get_project("oficina"))
                self.assertEqual(2, len(opener.calls))
                self.assertEqual([1.0], sleeps)

    def test_request_get_does_not_retry_redirect_error(self) -> None:
        error = modrinth_publish.PublishError("redirect para fora da API do Modrinth: 'https://evil.test'")
        opener = FakeOpener(exc=error)
        api = modrinth_publish.ModrinthApi("token-123")
        sleeps = []
        with mock.patch.object(modrinth_publish, "_API_OPENER", opener), mock.patch("time.sleep", sleeps.append):
            with self.assertRaises(modrinth_publish.PublishError) as ctx:
                api.get_project("oficina")
        self.assertIn("redirect", str(ctx.exception))
        self.assertEqual(1, len(opener.calls))
        self.assertEqual([], sleeps)

    def test_request_get_does_not_retry_non_transient_status(self) -> None:
        for status in (400, 401, 404, 408, 422):
            for headers in ({}, {"Retry-After": "5"}):
                with self.subTest(status=status, headers=headers):
                    transport = SequenceTransport((status, headers, b"erro"))
                    api = modrinth_publish.ModrinthApi("token-123", request=transport)
                    sleeps = []
                    with mock.patch("time.sleep", sleeps.append):
                        with self.assertRaises(modrinth_publish.PublishError) as ctx:
                            api.get_project("oficina")
                    self.assertIn(str(status), str(ctx.exception))
                    self.assertEqual(1, len(transport.calls))
                    self.assertEqual([], sleeps)

    def test_request_post_is_never_retried_on_transient_failure(self) -> None:
        transport = SequenceTransport((503, {}, b"busy"))
        api = modrinth_publish.ModrinthApi("token-123", request=transport)
        sleeps = []
        with mock.patch("time.sleep", sleeps.append):
            with self.assertRaises(modrinth_publish.PublishError) as ctx:
                api.create_version({}, "x.jar", b"content")
        self.assertIn("503", str(ctx.exception))
        self.assertEqual(1, len(transport.calls))
        self.assertEqual([], sleeps)

    def test_request_post_ignores_retry_after_header(self) -> None:
        transport = SequenceTransport((429, {"Retry-After": "5"}, b"slow down"))
        api = modrinth_publish.ModrinthApi("token-123", request=transport)
        sleeps = []
        with mock.patch("time.sleep", sleeps.append):
            with self.assertRaises(modrinth_publish.PublishError) as ctx:
                api._request("POST", "/version", b"data")
        self.assertIn("429", str(ctx.exception))
        self.assertEqual(1, len(transport.calls))
        self.assertEqual([], sleeps)

    def test_request_post_network_error_is_not_retried(self) -> None:
        for exc in (urllib.error.URLError("offline"), TimeoutError("timed out")):
            with self.subTest(exc=type(exc).__name__):
                api = modrinth_publish.ModrinthApi("token-123")
                opener = FakeOpener(exc=exc)
                sleeps = []
                with mock.patch.object(modrinth_publish, "_API_OPENER", opener), mock.patch(
                    "time.sleep", sleeps.append
                ):
                    with self.assertRaises(modrinth_publish.PublishError) as ctx:
                        api._request("POST", "/version", b"data")
                self.assertIn("falha de rede", str(ctx.exception))
                self.assertEqual(1, len(opener.calls))
                self.assertEqual([], sleeps)

    def test_request_get_does_not_retry_non_transient_network_error(self) -> None:
        api = modrinth_publish.ModrinthApi("token-123")
        opener = FakeOpener(exc=ValueError("url inválida"))
        sleeps = []
        with mock.patch.object(modrinth_publish, "_API_OPENER", opener), mock.patch("time.sleep", sleeps.append):
            with self.assertRaises(modrinth_publish.PublishError) as ctx:
                api.get_project("oficina")
        self.assertIn("falha de rede", str(ctx.exception))
        self.assertEqual(1, len(opener.calls))
        self.assertEqual([], sleeps)

    def test_responses_with_invalid_json_raise_publish_error(self) -> None:
        routes = {
            ("GET", "https://api.modrinth.com/v2/project/oficina"): (200, b"not json"),
            ("GET", "https://api.modrinth.com/v2/project/oficina/version"): (200, b"\xff\xfe"),
            ("POST", "https://api.modrinth.com/v2/version"): (200, b"{"),
        }
        api, _transport = self.make_api(routes)
        with self.assertRaises(modrinth_publish.PublishError):
            api.get_project("oficina")
        with self.assertRaises(modrinth_publish.PublishError):
            api.list_versions("oficina")
        with self.assertRaises(modrinth_publish.PublishError):
            api.create_version({}, "x.jar", b"content")

    def test_urllib_transport_wraps_value_error_and_http_exception(self) -> None:
        api = modrinth_publish.ModrinthApi("token-123")
        for exc, attempts in (
            (ValueError("url inválida"), 1),
            (http.client.HTTPException("resposta quebrada"), 3),
        ):
            with self.subTest(exc=type(exc).__name__):
                opener = FakeOpener(exc=exc)
                sleeps = []
                with mock.patch.object(modrinth_publish, "_API_OPENER", opener), mock.patch(
                    "time.sleep", sleeps.append
                ):
                    with self.assertRaises(modrinth_publish.PublishError) as ctx:
                        api._request("GET", "/project/oficina")
                self.assertIn("falha de rede", str(ctx.exception))
                self.assertEqual(attempts, len(opener.calls))
                self.assertEqual([1.0, 2.0][: attempts - 1], sleeps)

    def test_api_opener_uses_redirect_handler_and_rejects_other_hosts(self) -> None:
        handlers = modrinth_publish._API_OPENER.handlers
        handler = next(h for h in handlers if isinstance(h, modrinth_url.ApiRedirectHandler))
        request = urllib.request.Request("https://api.modrinth.com/v2/project/oficina")
        for target in (
            "https://evil.test/steal",
            "http://api.modrinth.com/v2/project/outra",
            "//evil.test/v2/project/outra",
            "https://api.modrinth.com/v1/project/outra",
            "https://api.modrinth.com/v2/../v1/project/outra",
            "https://api.modrinth.com/v2/project/outra?x=1",
            "https://api.modrinth.com/v2/project/outra#x",
        ):
            with self.subTest(target=target):
                with self.assertRaises(modrinth_publish.PublishError) as ctx:
                    handler.redirect_request(request, None, 302, "Found", {}, target)
                self.assertIn("API", str(ctx.exception))
        allowed = handler.redirect_request(
            request, None, 302, "Found", {}, "https://api.modrinth.com/v2/project/outra"
        )
        self.assertEqual("https://api.modrinth.com/v2/project/outra", allowed.full_url)
        relative = handler.redirect_request(request, None, 302, "Found", {}, "/v2/project/relativa")
        self.assertEqual("https://api.modrinth.com/v2/project/relativa", relative.full_url)

    def test_api_rejects_base_url_outside_modrinth(self) -> None:
        for base_url in (
            "https://evil.test",
            "http://api.modrinth.com/v2",
            "https://api.modrinth.com@evil.test/v2",
            "https://api.modrinth.com",
            "https://api.modrinth.com/v1",
            "https://api.modrinth.com/v2extra",
            "https://api.modrinth.com/v2/..",
            "https://api.modrinth.com/v2/../v2",
            "https://api.modrinth.com/v2/%2e%2e",
            "https://api.modrinth.com/v2?x=1",
            "https://api.modrinth.com/v2?",
            "https://api.modrinth.com/v2#frag",
            "https://api.modrinth.com/v2#",
        ):
            with self.subTest(base_url=base_url):
                with self.assertRaises(modrinth_publish.PublishError) as ctx:
                    modrinth_publish.ModrinthApi("token-123", base_url=base_url)
                self.assertIn("base_url", str(ctx.exception))

    def test_api_accepts_base_url_with_trailing_slash(self) -> None:
        routes = {
            ("GET", "https://api.modrinth.com/v2/project/oficina"): (200, json.dumps({"id": "P1"}).encode()),
        }
        transport = FakeTransport(routes)
        api = modrinth_publish.ModrinthApi(
            "token-123", base_url="https://api.modrinth.com/v2/", request=transport
        )
        self.assertEqual("https://api.modrinth.com/v2", api.base_url)
        self.assertEqual({"id": "P1"}, api.get_project("oficina"))
        self.assertEqual("https://api.modrinth.com/v2/project/oficina", transport.calls[0][1])

    def test_urllib_request_rejects_initial_url_outside_api_before_opening(self) -> None:
        api = modrinth_publish.ModrinthApi("token-123")
        api.base_url = "https://evil.test"
        opener = FakeOpener(FakeResponse(b"{}", "https://api.modrinth.com/v2/project/oficina"))
        with mock.patch.object(modrinth_publish, "_API_OPENER", opener):
            with self.assertRaises(modrinth_publish.PublishError) as ctx:
                api._request("GET", "/project/oficina")
        self.assertIn("API", str(ctx.exception))
        self.assertEqual([], opener.calls)

    def test_is_api_url_rejects_other_hosts_and_userinfo(self) -> None:
        self.assertTrue(modrinth_url.is_api_url("https://api.modrinth.com/v2/project/oficina"))
        self.assertTrue(modrinth_url.is_api_url("https://api.modrinth.com/v2"))
        for url in (
            "http://api.modrinth.com/v2/x",
            "https://api.modrinth.com.evil.test/v2/x",
            "https://api.modrinth.com@evil.test/v2/x",
            "https://user:pass@api.modrinth.com/v2/x",
            "https://api.modrinth.com:8443/v2/x",
            "https://api.modrinth.com",
            "https://api.modrinth.com/",
            "https://api.modrinth.com/v1/x",
            "https://api.modrinth.com/v2evil/x",
            "https://api.modrinth.com/v2/../x",
            "https://api.modrinth.com/v2/project/./oficina",
            "https://api.modrinth.com/v2/project/%252e%252e/oficina",
            "https://api.modrinth.com/v2/project/..%5c/oficina",
            "https://api.modrinth.com/v2/project/..\\oficina",
            "https://api.modrinth.com/v2/project/oficina?x=1",
            "https://api.modrinth.com/v2/project/oficina?",
            "https://api.modrinth.com/v2/project/oficina#x",
            "https://api.modrinth.com/v2/project/oficina#",
            "https://api.modrinth.com/v2/project/ofi cina",
            "https://api.modrinth.com/v2/project/ofi\u00a0cina",
            "https://api.modrinth.com/v2/project/oficina\x7f",
            "not-a-url",
        ):
            with self.subTest(url=url):
                self.assertFalse(modrinth_url.is_api_url(url))

    def test_urllib_request_rejects_final_url_outside_api(self) -> None:
        api = modrinth_publish.ModrinthApi("token-123")
        opener = FakeOpener(FakeResponse(b"{}", "https://evil.test/v2/project/oficina"))
        sleeps = []
        with mock.patch.object(modrinth_publish, "_API_OPENER", opener), mock.patch("time.sleep", sleeps.append):
            with self.assertRaises(modrinth_publish.PublishError) as ctx:
                api._request("GET", "/project/oficina")
        self.assertIn("API", str(ctx.exception))
        self.assertEqual(1, len(opener.calls))
        self.assertEqual([], sleeps)

    def test_urllib_request_rejects_oversized_response_and_reads_capped(self) -> None:
        api = modrinth_publish.ModrinthApi("token-123")
        response = FakeResponse(b"x" * 11, "https://api.modrinth.com/v2/project/oficina")
        with mock.patch.object(modrinth_publish, "MAX_API_BYTES", 10), mock.patch.object(
            modrinth_publish, "_API_OPENER", FakeOpener(response)
        ):
            with self.assertRaises(modrinth_publish.PublishError) as ctx:
                api._request("GET", "/project/oficina")
        self.assertIn("excede o teto", str(ctx.exception))
        self.assertEqual([11], response.read_sizes)

    def test_urllib_request_accepts_exact_api_limit(self) -> None:
        api = modrinth_publish.ModrinthApi("token-123")
        response = FakeResponse(b"0123456789", "https://api.modrinth.com/v2/project/oficina")
        with mock.patch.object(modrinth_publish, "MAX_API_BYTES", 10), mock.patch.object(
            modrinth_publish, "_API_OPENER", FakeOpener(response)
        ):
            self.assertEqual(b"0123456789", api._request("GET", "/project/oficina"))
        self.assertEqual([11], response.read_sizes)

    def test_http_error_body_read_failure_becomes_publish_error(self) -> None:
        class BrokenBody:
            def __init__(self) -> None:
                self.read_sizes: list[int] = []
                self.closed = False

            def read(self, size: int = -1) -> bytes:
                self.read_sizes.append(size)
                raise http.client.IncompleteRead(b"")

            def close(self) -> None:
                self.closed = True

        body = BrokenBody()
        error = urllib.error.HTTPError(
            "https://api.modrinth.com/v2/project/oficina", 502, "Bad Gateway", {}, body
        )
        api = modrinth_publish.ModrinthApi("token-123")
        sleeps = []
        with mock.patch.object(modrinth_publish, "MAX_API_BYTES", 10), mock.patch.object(
            modrinth_publish, "_API_OPENER", FakeOpener(exc=error)
        ), mock.patch("time.sleep", sleeps.append):
            with self.assertRaises(modrinth_publish.PublishError) as ctx:
                api._request("GET", "/project/oficina")
        self.assertIn("502", str(ctx.exception))
        self.assertEqual([10, 10, 10], body.read_sizes)
        self.assertEqual([1.0, 2.0], sleeps)
        self.assertTrue(body.closed)

    def test_http_error_body_detail_is_preserved(self) -> None:
        body = io.BytesIO(b'{"error":"bad version"}')
        error = urllib.error.HTTPError(
            "https://api.modrinth.com/v2/project/oficina",
            422,
            "Unprocessable",
            {},
            body,
        )
        api = modrinth_publish.ModrinthApi("token-123")
        with mock.patch.object(modrinth_publish, "_API_OPENER", FakeOpener(exc=error)):
            with self.assertRaises(modrinth_publish.PublishError) as ctx:
                api._request("GET", "/project/oficina")
        message = str(ctx.exception)
        self.assertIn("422", message)
        self.assertIn("bad version", message)
        self.assertTrue(body.closed)

    def test_multipart_boundary_and_parts(self) -> None:
        content = b"jar-content"
        data = {"project_id": "P1", "version_number": "0.1.0"}
        content_type, body = modrinth_publish._multipart(data, "x.jar", content)
        prefix = "multipart/form-data; boundary="
        self.assertTrue(content_type.startswith(prefix))
        boundary = content_type[len(prefix) :]
        self.assertTrue(boundary)
        self.assertNotIn(boundary.encode(), content)
        self.assertIn(("--" + boundary + "\r\n").encode(), body)
        self.assertIn(b'Content-Disposition: form-data; name="data"', body)
        self.assertIn(json.dumps(data, ensure_ascii=False).encode(), body)
        self.assertIn(b'Content-Disposition: form-data; name="file"; filename="x.jar"', body)
        self.assertIn(content, body)
        self.assertTrue(body.endswith(("--" + boundary + "--\r\n").encode()))

    def test_multipart_retries_boundary_when_content_collides(self) -> None:
        content = b"contains ----oficina-aaaa marker"
        with mock.patch.object(modrinth_publish.secrets, "token_hex", side_effect=["aaaa", "bbbb"]) as token_hex:
            content_type, body = modrinth_publish._multipart({"a": 1}, "x.jar", content)
        self.assertEqual(2, token_hex.call_count)
        self.assertTrue(content_type.endswith("----oficina-bbbb"))
        boundary = content_type.split("boundary=", 1)[1]
        self.assertTrue(body.endswith(("--" + boundary + "--\r\n").encode()))

    def test_multipart_rejects_invalid_filename(self) -> None:
        for filename in ("../x.jar", "x y.jar", "", "a/b.jar"):
            with self.subTest(filename=filename):
                with self.assertRaises(modrinth_publish.PublishError) as ctx:
                    modrinth_publish._multipart({"a": 1}, filename, b"content")
                self.assertIn("arquivo", str(ctx.exception))


class RecordingApi:
    def __init__(self, token: str) -> None:
        self.token = token
        self.created: list[tuple[str, str]] = []

    def get_project(self, slug: str) -> dict:
        return {"id": f"id-{slug}"}

    def list_versions(self, slug: str) -> list[dict]:
        return []

    def create_version(self, data: dict, filename: str, content: bytes) -> dict:
        self.created.append((data["project_id"], filename))
        return {}


class PublishMainTest(unittest.TestCase):
    def setUp(self) -> None:
        self._tmp = tempfile.TemporaryDirectory()
        self.root = Path(self._tmp.name)
        self.repo = self.root / "repo"
        write(
            self.repo / "project" / "modrinth.toml",
            '[projects]\nmodpack = "vanilla-but-better"\ncheckpoint = "oficina-checkpoint"\nsimplebutbetter = "simplebutbetter"\n',
        )
        for mod_id, name in (("checkpoint", "Checkpoint"), ("simplebutbetter", "Simple But Better")):
            write(
                self.repo / "mods" / mod_id / "gradle.properties",
                "mod_version=0.1.0\nminecraft_version=26.4.1\n",
            )
            write(
                self.repo / "mods" / mod_id / "src" / "main" / "resources" / "fabric.mod.json",
                json.dumps({"name": name}),
            )
            (self.root / f"{mod_id}-0.1.0.jar").write_bytes(f"jar-{mod_id}".encode())
        self.mrpack = self.root / "vanilla-but-better-1.0.0.mrpack"
        manifest = {"name": "Vanilla But Better", "versionId": "1.0.0", "dependencies": {"minecraft": "26.4.1"}}
        with zipfile.ZipFile(self.mrpack, "w") as archive:
            archive.writestr("modrinth.index.json", json.dumps(manifest))

    def tearDown(self) -> None:
        self._tmp.cleanup()

    def argv(self, mrpack: Path | None = None) -> list[str]:
        return [
            "--repo",
            str(self.repo),
            "--checkpoint-jar",
            str(self.root / "checkpoint-0.1.0.jar"),
            "--simplebutbetter-jar",
            str(self.root / "simplebutbetter-0.1.0.jar"),
            "--mrpack",
            str(mrpack or self.mrpack),
        ]

    def test_main_publishes_three_artifacts(self) -> None:
        created = []

        class FakeApi:
            def __init__(self, token: str) -> None:
                self.token = token

            def get_project(self, slug: str) -> dict:
                return {"id": f"id-{slug}"}

            def list_versions(self, slug: str) -> list[dict]:
                return []

            def create_version(self, data: dict, filename: str, content: bytes) -> dict:
                created.append((data["project_id"], filename))
                return {}

        out = io.StringIO()
        with mock.patch.dict(os.environ, {"MODRINTH_TOKEN": "token-123"}):
            with mock.patch.object(modrinth_publish, "ModrinthApi", FakeApi):
                with contextlib.redirect_stdout(out):
                    code = modrinth_publish.main(self.argv())
        self.assertEqual(0, code)
        self.assertEqual(
            [
                ("id-oficina-checkpoint", "checkpoint-0.1.0.jar"),
                ("id-simplebutbetter", "simplebutbetter-0.1.0.jar"),
                ("id-vanilla-but-better", "vanilla-but-better-1.0.0.mrpack"),
            ],
            created,
        )
        self.assertIn("checkpoint 0.1.0: publicado", out.getvalue())
        self.assertIn("simplebutbetter 0.1.0: publicado", out.getvalue())
        self.assertIn("modpack 1.0.0: publicado", out.getvalue())

    def test_main_requires_token(self) -> None:
        err = io.StringIO()
        with mock.patch.dict(os.environ, {}, clear=True):
            with contextlib.redirect_stderr(err):
                code = modrinth_publish.main(self.argv())
        self.assertEqual(1, code)
        self.assertIn("MODRINTH_TOKEN", err.getvalue())

    def test_main_rejects_mrpack_without_manifest_fields(self) -> None:
        bad = self.root / "bad.mrpack"
        with zipfile.ZipFile(bad, "w") as archive:
            archive.writestr("modrinth.index.json", json.dumps({"name": "oficina"}))
        api = RecordingApi("token")
        err = io.StringIO()
        with mock.patch.dict(os.environ, {"MODRINTH_TOKEN": "token-123"}):
            with mock.patch.object(modrinth_publish, "ModrinthApi", lambda token: api):
                with contextlib.redirect_stderr(err):
                    code = modrinth_publish.main(self.argv(bad))
        self.assertEqual(1, code)
        self.assertIn(".mrpack sem name/versionId/dependencies.minecraft", err.getvalue())
        self.assertEqual([], api.created)

    def test_main_rejects_invalid_mrpack_manifests(self) -> None:
        for label, payload in (("invalid_utf8", b"\xff\xfe"), ("not_object", b"[]")):
            with self.subTest(case=label):
                bad = self.root / f"{label}.mrpack"
                with zipfile.ZipFile(bad, "w") as archive:
                    archive.writestr("modrinth.index.json", payload)
                api = RecordingApi("token")
                err = io.StringIO()
                with mock.patch.dict(os.environ, {"MODRINTH_TOKEN": "token-123"}):
                    with mock.patch.object(modrinth_publish, "ModrinthApi", lambda token: api):
                        with contextlib.redirect_stderr(err):
                            code = modrinth_publish.main(self.argv(bad))
                self.assertEqual(1, code)
                self.assertIn(".mrpack inválido", err.getvalue())
                self.assertEqual([], api.created)

    def test_main_rejects_invalid_fabric_metadata_without_publishing(self) -> None:
        metadata = self.repo / "mods" / "simplebutbetter" / "src" / "main" / "resources" / "fabric.mod.json"
        metadata.write_text("not json", encoding="utf-8")
        api = RecordingApi("token")
        err = io.StringIO()
        with mock.patch.dict(os.environ, {"MODRINTH_TOKEN": "token-123"}):
            with mock.patch.object(modrinth_publish, "ModrinthApi", lambda token: api):
                with contextlib.redirect_stderr(err):
                    code = modrinth_publish.main(self.argv())
        self.assertEqual(1, code)
        self.assertIn("não consegui ler", err.getvalue())
        self.assertIn("fabric.mod.json", err.getvalue())
        self.assertEqual([], api.created)

    def test_main_rejects_missing_fabric_metadata_without_publishing(self) -> None:
        metadata = self.repo / "mods" / "checkpoint" / "src" / "main" / "resources" / "fabric.mod.json"
        metadata.unlink()
        api = RecordingApi("token")
        err = io.StringIO()
        with mock.patch.dict(os.environ, {"MODRINTH_TOKEN": "token-123"}):
            with mock.patch.object(modrinth_publish, "ModrinthApi", lambda token: api):
                with contextlib.redirect_stderr(err):
                    code = modrinth_publish.main(self.argv())
        self.assertEqual(1, code)
        self.assertIn("não consegui ler", err.getvalue())
        self.assertEqual([], api.created)

    def test_main_rejects_invalid_upload_filename_without_publishing(self) -> None:
        spaced = self.root / "oficina 1.0.mrpack"
        spaced.write_bytes(self.mrpack.read_bytes())
        api = RecordingApi("token")
        err = io.StringIO()
        with mock.patch.dict(os.environ, {"MODRINTH_TOKEN": "token-123"}):
            with mock.patch.object(modrinth_publish, "ModrinthApi", lambda token: api):
                with contextlib.redirect_stderr(err):
                    code = modrinth_publish.main(self.argv(spaced))
        self.assertEqual(1, code)
        self.assertIn("nome de arquivo inválido", err.getvalue())
        self.assertEqual([], api.created)

    def test_main_rejects_invalid_mod_version_filename_without_publishing(self) -> None:
        gradle = self.repo / "mods" / "simplebutbetter" / "gradle.properties"
        gradle.write_text("mod_version=0.1 beta\nminecraft_version=26.4.1\n", encoding="utf-8")
        new_jar = self.root / "simplebutbetter-0.1 beta.jar"
        (self.root / "simplebutbetter-0.1.0.jar").rename(new_jar)
        args = self.argv()
        args[args.index("--simplebutbetter-jar") + 1] = str(new_jar)
        api = RecordingApi("token")
        err = io.StringIO()
        with mock.patch.dict(os.environ, {"MODRINTH_TOKEN": "token-123"}):
            with mock.patch.object(modrinth_publish, "ModrinthApi", lambda token: api):
                with contextlib.redirect_stderr(err):
                    code = modrinth_publish.main(args)
        self.assertEqual(1, code)
        self.assertIn("nome de arquivo inválido", err.getvalue())
        self.assertEqual([], api.created)

    def test_main_rejects_corrupted_mrpack_member_without_publishing(self) -> None:
        bad = self.root / "corrupt.mrpack"
        manifest = {"name": "oficina", "versionId": "1.0.0", "dependencies": {"minecraft": "26.4.1"}}
        with zipfile.ZipFile(bad, "w", compression=zipfile.ZIP_DEFLATED) as archive:
            archive.writestr("modrinth.index.json", json.dumps(manifest) + "\n" * 40)
        data = bytearray(bad.read_bytes())
        name_len = int.from_bytes(data[26:28], "little")
        extra_len = int.from_bytes(data[28:30], "little")
        payload = 30 + name_len + extra_len
        for offset in range(payload, min(payload + 8, len(data))):
            data[offset] ^= 0xFF
        bad.write_bytes(bytes(data))
        api = RecordingApi("token")
        err = io.StringIO()
        with mock.patch.dict(os.environ, {"MODRINTH_TOKEN": "token-123"}):
            with mock.patch.object(modrinth_publish, "ModrinthApi", lambda token: api):
                with contextlib.redirect_stderr(err):
                    code = modrinth_publish.main(self.argv(bad))
        self.assertEqual(1, code)
        self.assertIn(".mrpack inválido", err.getvalue())
        self.assertEqual([], api.created)

    def test_main_rejects_runtime_error_from_mrpack_read(self) -> None:
        api = RecordingApi("token")
        err = io.StringIO()
        with mock.patch.dict(os.environ, {"MODRINTH_TOKEN": "token-123"}):
            with mock.patch.object(modrinth_publish, "ModrinthApi", lambda token: api):
                with mock.patch.object(
                    modrinth_publish.zipfile.ZipFile, "read", side_effect=RuntimeError("File is encrypted")
                ):
                    with contextlib.redirect_stderr(err):
                        code = modrinth_publish.main(self.argv())
        self.assertEqual(1, code)
        self.assertIn(".mrpack inválido", err.getvalue())
        self.assertEqual([], api.created)


if __name__ == "__main__":
    unittest.main()
