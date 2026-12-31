from __future__ import annotations

import hashlib
import io
import json
import sys
import tempfile
import unittest
import zipfile
from pathlib import Path

TOOLS_DIR = Path(__file__).resolve().parents[1]
if str(TOOLS_DIR) not in sys.path:
    sys.path.insert(0, str(TOOLS_DIR))

import modrinth_publish  # noqa: E402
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
            f"""name = "oficina"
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
        self.assertEqual("oficina-1.0.0.mrpack", first_path.name)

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
            self.assertEqual("oficina", manifest["name"])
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

    def test_rejects_non_cdn_url(self) -> None:
        self.files["v1"]["files"][0]["url"] = "https://example.test/sodium.jar"
        with self.assertRaises(mrpack.MrpackError) as ctx:
            self.build()
        self.assertIn("CDN", str(ctx.exception))


class FakeTransport:
    def __init__(self, routes: dict[tuple[str, str], tuple[int, bytes]]) -> None:
        self.routes = routes
        self.calls: list[tuple[str, str, dict, bytes | None]] = []

    def __call__(self, method: str, url: str, headers: dict, body: bytes | None):
        self.calls.append((method, url, headers, body))
        return self.routes.get((method, url), (404, b"not found"))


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


if __name__ == "__main__":
    unittest.main()
