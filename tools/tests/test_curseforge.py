from __future__ import annotations

import hashlib
import json
import os
import sys
import tempfile
import tomllib
import unittest
import zipfile
from pathlib import Path

TOOLS_DIR = Path(__file__).resolve().parents[1]
if str(TOOLS_DIR) not in sys.path:
    sys.path.insert(0, str(TOOLS_DIR))

import curseforge  # noqa: E402

REPO = Path(__file__).resolve().parents[2]
SITE_CONFIG = tomllib.loads((REPO / "site" / "config.toml").read_text(encoding="utf-8"))
MC = SITE_CONFIG["default_version"]
PROFILE = SITE_CONFIG["default_profile"]
DIGEST = "b" * 128
CF_SHA1 = "a" * 40


def write_text(path: Path, text: str) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(text, encoding="utf-8")


def write_pw(path: Path, filename: str, digest: str = DIGEST) -> None:
    write_text(
        path,
        f'name = "{path.stem}"\n'
        f'filename = "{filename}"\n'
        'side = "client"\n\n'
        "[download]\n"
        'hash-format = "sha512"\n'
        f'hash = "{digest}"\n'
        f'url = "https://cdn.modrinth.com/data/x/versions/y/{filename}"\n\n'
        "[update]\n[update.modrinth]\n"
        'mod-id = "x"\nversion = "y"\n',
    )


def make_config() -> dict:
    return {
        "projects": {"modpack": 900, "checkpoint": 901, "simplebutbetter": 902},
        "project_slugs": {
            "modpack": "vanilla-but-better",
            "checkpoint": "oficina-checkpoint",
            "simplebutbetter": "simplebutbetter",
        },
        "upload": {"changelog": "Atualização de teste."},
        "packages": {
            "mods/fabric-api": {
                "project": 306612,
                "file": 10526160,
                "sha512": DIGEST,
                "cf_sha1": CF_SHA1,
            },
            "resourcepacks/faithful-64x": {
                "project": 419139,
                "file": 10144182,
                "sha512": DIGEST,
                "cf_sha1": CF_SHA1,
            },
        },
        "omit": {"resourcepacks/fancy-glint-plus": "não existe no CurseForge"},
    }


def make_site(root: Path) -> Path:
    site = root / "site"
    profile = site / "v" / MC / PROFILE
    write_text(profile / "index.toml", 'hash-format = "sha256"\n')
    write_text(
        profile / "pack.toml",
        'name = "Vanilla But Better"\n'
        'version = "1.0.0"\n'
        'author = "Autora de Teste"\n'
        'description = "Modpack de teste."\n'
        "[versions]\n"
        f'minecraft = "{MC}"\n'
        'fabric = "0.20.1"\n',
    )
    write_pw(profile / "mods" / "fabric-api.pw.toml", "fabric-api.jar")
    write_pw(profile / "resourcepacks" / "faithful-64x.pw.toml", "faithful.zip")
    write_pw(profile / "resourcepacks" / "fancy-glint-plus.pw.toml", "fancy.zip")
    write_text(profile / "config" / "test.toml", "valor = 1\n")
    (profile / "mods" / "checkpoint-0.1.0.jar").write_bytes(b"jar-checkpoint")
    (profile / "mods" / "simplebutbetter-0.1.0.jar").write_bytes(b"jar-simplebutbetter")
    return site


def make_repo(root: Path) -> tuple[Path, dict]:
    repo = root / "repo"
    jars = {}
    for mod_id, display in (
        ("checkpoint", "Oficina — Checkpoint"),
        ("simplebutbetter", "Oficina — SimpleButBetter"),
    ):
        write_text(
            repo / "mods" / mod_id / "gradle.properties",
            f"mod_version=0.1.0\nminecraft_version={MC}\njava_version=25\n",
        )
        write_text(
            repo / "mods" / mod_id / "src" / "main" / "resources" / "fabric.mod.json",
            json.dumps({"id": mod_id, "version": "0.1.0", "name": display}),
        )
        jar = repo / "build" / f"{mod_id}-0.1.0.jar"
        jar.parent.mkdir(parents=True, exist_ok=True)
        jar.write_bytes(f"bytes-{mod_id}".encode())
        jars[mod_id] = jar
    return repo, jars


TYPES = [
    {"id": 1, "name": "Minecraft", "slug": "minecraft"},
    {"id": 2, "name": "Modloader", "slug": "modloader"},
    {"id": 3, "name": "Java", "slug": "java"},
    {"id": 4, "name": "Environment", "slug": "environment"},
]
VERSIONS = [
    {"id": 10, "gameVersionTypeID": 1, "name": "26.4.1", "slug": "26-4-1"},
    {"id": 20, "gameVersionTypeID": 2, "name": "Fabric", "slug": "fabric"},
    {"id": 30, "gameVersionTypeID": 3, "name": "Java 25", "slug": "java-25"},
    {"id": 40, "gameVersionTypeID": 4, "name": "Client", "slug": "client"},
    {"id": 41, "gameVersionTypeID": 4, "name": "Server", "slug": "server"},
]


class FakeAuthor:
    def __init__(self, versions=None, types=None) -> None:
        self.versions = VERSIONS if versions is None else versions
        self.types = TYPES if types is None else types
        self.uploads: list[dict] = []
        self._next_id = 7001
        self.upload_error: Exception | None = None

    def get_game_versions(self):
        return self.versions

    def get_game_version_types(self):
        return self.types

    def upload_file(self, project_id, metadata, filename, content):
        if self.upload_error is not None:
            raise self.upload_error
        self.uploads.append(
            {
                "project": project_id,
                "metadata": metadata,
                "filename": filename,
                "content": bytes(content),
            }
        )
        file_id = self._next_id
        self._next_id += 1
        return file_id


class FakeCore:
    def __init__(self, config) -> None:
        self.projects = {
            900: {"id": 900, "slug": "vanilla-but-better", "gameId": 432, "classId": 4471},
            901: {"id": 901, "slug": "oficina-checkpoint", "gameId": 432, "classId": 6},
            902: {"id": 902, "slug": "simplebutbetter", "gameId": 432, "classId": 6},
        }
        self.files: dict[int, list[dict]] = {900: [], 901: [], 902: []}
        self.file_details: dict[tuple[int, int], dict] = {}
        for entry in config["packages"].values():
            self.file_details[(entry["project"], entry["file"])] = {
                "id": entry["file"],
                "modId": entry["project"],
                "hashes": [{"algo": 1, "value": entry["cf_sha1"]}],
            }

    def get_project(self, project_id):
        return self.projects[project_id]

    def get_file(self, project_id, file_id):
        return self.file_details[(project_id, file_id)]

    def list_files(self, project_id):
        return list(self.files.get(project_id, []))


class ConfigTest(unittest.TestCase):
    def test_real_pack_mapping_covers_profile_and_hashes_match(self):
        config_path = REPO / "project" / "curseforge.toml"
        self.assertTrue(config_path.is_file(), "project/curseforge.toml ausente")
        config = curseforge.load_config(config_path)
        profile = REPO / "versions" / MC / "profiles" / f"{PROFILE}.toml"
        modules = tomllib.loads(profile.read_text(encoding="utf-8"))["modules"]
        found = {}
        for folder, pattern in (("mods", "*.pw.toml"), ("resourcepacks", "*.pw.toml"), ("shaderpacks", "*.pw.toml")):
            for path in sorted((REPO / "versions" / MC / "core" / folder).glob(pattern)):
                found[f"{folder}/{path.name.removesuffix('.pw.toml')}"] = path
            for module in modules:
                for path in sorted((REPO / "versions" / MC / "modules" / module / folder).glob(pattern)):
                    found[f"{folder}/{path.name.removesuffix('.pw.toml')}"] = path
        packages = set(config["packages"])
        omit = set(config["omit"])
        self.assertEqual(packages & omit, set())
        self.assertEqual(packages | omit, set(found))
        for key, path in found.items():
            if key in omit:
                self.assertTrue(config["omit"][key].strip())
                continue
            data = tomllib.loads(path.read_text(encoding="utf-8"))
            entry = config["packages"][key]
            self.assertEqual(entry["sha512"], data["download"]["hash"], key)
        self.assertEqual(
            sorted(omit),
            [
                "resourcepacks/fancy-glint-plus",
                "resourcepacks/fancy-items-plus",
                "resourcepacks/isometric-cubic-sun-moon",
                "shaderpacks/truelight-fx-lite",
            ],
        )

    def test_load_config_rejects_unknown_key_and_invalid_hash(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "curseforge.toml"
            write_text(
                path,
                "[projects]\nmodpack = 1\ncheckpoint = 2\nsimplebutbetter = 3\n"
                "[project_slugs]\nmodpack = 'a'\ncheckpoint = 'b'\nsimplebutbetter = 'c'\n"
                "[upload]\nchangelog = 'x'\n"
                "[packages.'mods/x']\nproject = 1\nfile = 2\n"
                "sha512 = 'abc'\ncf_sha1 = 'def'\n",
            )
            with self.assertRaises(curseforge.CurseforgeError) as ctx:
                curseforge.load_config(path)
            self.assertIn("sha512", str(ctx.exception))
            write_text(
                path,
                'extra = "x"\n'
                "[projects]\nmodpack = 1\ncheckpoint = 2\nsimplebutbetter = 3\n"
                "[project_slugs]\nmodpack = 'a'\ncheckpoint = 'b'\nsimplebutbetter = 'c'\n"
                "[upload]\nchangelog = 'x'\n"
                "[packages.'mods/x']\nproject = 1\nfile = 2\n"
                f"sha512 = '{'b' * 128}'\ncf_sha1 = '{'a' * 40}'\n",
            )
            with self.assertRaises(curseforge.CurseforgeError):
                curseforge.load_config(path)

    def test_load_config_rejects_duplicate_projects_slugs_and_upload_extra(self):
        base = (
            "[projects]\nmodpack = 1\ncheckpoint = 2\nsimplebutbetter = 3\n"
            "[project_slugs]\nmodpack = 'a'\ncheckpoint = 'b'\nsimplebutbetter = 'c'\n"
            "[upload]\nchangelog = 'x'\n[packages]\n[omit]\n"
        )
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "curseforge.toml"
            write_text(path, base)
            self.assertEqual(curseforge.load_config(path)["projects"]["modpack"], 1)
            cases = [
                (base.replace("checkpoint = 2", "checkpoint = 1"), "repetidos"),
                (base.replace("checkpoint = 'b'", "checkpoint = 'a'"), "repetidos"),
                (base.replace("changelog = 'x'", "changelog = 'x'\nextra = 'y'"), "desconhecida"),
            ]
            for text, expected in cases:
                write_text(path, text)
                with self.assertRaises(curseforge.CurseforgeError) as ctx:
                    curseforge.load_config(path)
                self.assertIn(expected, str(ctx.exception))


class BuildPackTest(unittest.TestCase):
    def setUp(self):
        self._tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self._tmp.cleanup)
        self.root = Path(self._tmp.name)
        self.site = make_site(self.root)
        self.config = make_config()

    def test_build_is_deterministic_and_creates_manifest_and_overrides(self):
        own = {"checkpoint": 51, "simplebutbetter": 52}
        out1 = curseforge.build_pack(self.site, self.config, own, MC, PROFILE, self.root / "out1")
        out2 = curseforge.build_pack(self.site, self.config, own, MC, PROFILE, self.root / "out2")
        self.assertEqual(out1.name, "vanilla-but-better-1.0.0.zip")
        self.assertEqual(out1.read_bytes(), out2.read_bytes())
        with zipfile.ZipFile(out1) as archive:
            names = archive.namelist()
            self.assertIn("manifest.json", names)
            self.assertIn("overrides/config/test.toml", names)
            self.assertNotIn("overrides/pack.toml", names)
            self.assertNotIn("overrides/index.toml", names)
            self.assertFalse(any(name.endswith(".pw.toml") for name in names))
            self.assertFalse(any(name.endswith(".jar") for name in names))
            directory = archive.getinfo("overrides/")
            self.assertTrue(directory.is_dir())
            self.assertEqual((directory.external_attr >> 16) & 0o170000, 0o040000)
            self.assertTrue((directory.external_attr >> 16) & 0o111)
            manifest = json.loads(archive.read("manifest.json").decode("utf-8"))
        self.assertEqual(manifest["manifestType"], "minecraftModpack")
        self.assertEqual(manifest["manifestVersion"], 1)
        self.assertEqual(manifest["minecraft"]["version"], MC)
        self.assertEqual(manifest["minecraft"]["modLoaders"], [{"id": "fabric-0.20.1", "primary": True}])
        self.assertEqual(manifest["name"], "Vanilla But Better")
        self.assertEqual(manifest["version"], "1.0.0")
        self.assertEqual(manifest["author"], "Autora de Teste")
        self.assertEqual(manifest["overrides"], "overrides")
        self.assertEqual(
            manifest["files"],
            [
                {"projectID": 306612, "fileID": 10526160, "required": True},
                {"projectID": 419139, "fileID": 10144182, "required": True},
                {"projectID": 901, "fileID": 51, "required": True},
                {"projectID": 902, "fileID": 52, "required": True},
            ],
        )

    def test_build_rejects_unmapped_package_and_stray_jar(self):
        profile = self.site / "v" / MC / PROFILE
        write_pw(profile / "mods" / "desconhecido.pw.toml", "desconhecido.jar")
        with self.assertRaises(curseforge.CurseforgeError) as ctx:
            curseforge.build_pack(self.site, self.config, {"checkpoint": 1, "simplebutbetter": 2}, MC, PROFILE, self.root / "out")
        self.assertIn("mods/desconhecido", str(ctx.exception))
        (profile / "mods" / "desconhecido.pw.toml").unlink()
        (profile / "mods" / "estranho.jar").write_bytes(b"x")
        with self.assertRaises(curseforge.CurseforgeError) as ctx:
            curseforge.build_pack(self.site, self.config, {"checkpoint": 1, "simplebutbetter": 2}, MC, PROFILE, self.root / "out")
        self.assertIn("estranho.jar", str(ctx.exception))

    def test_build_rejects_broken_and_directory_symlinks(self):
        profile = self.site / "v" / MC / PROFILE
        target = profile / "config" / "real.toml"
        write_text(target, "x = 1\n")
        links = [
            profile / "config" / "quebrado.toml",
            profile / "config" / "pasta-link",
        ]
        os.symlink(profile / "config" / "nao-existe", links[0])
        os.symlink(profile / "config", links[1])
        for link in links:
            with self.assertRaises(curseforge.CurseforgeError) as ctx:
                curseforge.build_pack(
                    self.site, self.config, {"checkpoint": 1, "simplebutbetter": 2}, MC, PROFILE, self.root / "out"
                )
            self.assertIn("symlink", str(ctx.exception))
            link.unlink()

    def test_build_rejects_duplicate_project_and_stale_mapping_and_missing_project_id(self):
        config = make_config()
        config["packages"]["resourcepacks/faithful-64x"]["project"] = 306612
        with self.assertRaises(curseforge.CurseforgeError) as ctx:
            curseforge.build_pack(self.site, config, {"checkpoint": 1, "simplebutbetter": 2}, MC, PROFILE, self.root / "out")
        self.assertIn("repetido", str(ctx.exception))
        config = make_config()
        config["packages"]["mods/fabric-api"]["sha512"] = "c" * 128
        with self.assertRaises(curseforge.CurseforgeError) as ctx:
            curseforge.build_pack(self.site, config, {"checkpoint": 1, "simplebutbetter": 2}, MC, PROFILE, self.root / "out")
        self.assertIn("defasado", str(ctx.exception))
        config = make_config()
        config["projects"]["checkpoint"] = 0
        with self.assertRaises(curseforge.CurseforgeError) as ctx:
            curseforge.build_pack(self.site, config, {"checkpoint": 1, "simplebutbetter": 2}, MC, PROFILE, self.root / "out")
        self.assertIn("projects", str(ctx.exception))
        config = make_config()
        with self.assertRaises(curseforge.CurseforgeError):
            curseforge.build_pack(self.site, config, {"checkpoint": 0, "simplebutbetter": 2}, MC, PROFILE, self.root / "out")


class CatalogTest(unittest.TestCase):
    def test_resolve_game_versions_selects_by_type_and_reports_missing_or_ambiguous(self):
        ids = curseforge.resolve_game_versions(
            VERSIONS,
            TYPES,
            [
                ("minecraft", MC),
                ("modloader", "Fabric"),
                ("java", "Java 25"),
                ("environment", "Client"),
                ("environment", "Server"),
            ],
        )
        self.assertEqual(ids, [10, 20, 30, 40, 41])
        with self.assertRaises(curseforge.CurseforgeError) as ctx:
            curseforge.resolve_game_versions(VERSIONS, TYPES, [("java", "Java 21")])
        self.assertIn("Java 21", str(ctx.exception))
        versions = VERSIONS + [{"id": 12, "gameVersionTypeID": 1, "name": MC, "slug": "dup"}]
        with self.assertRaises(curseforge.CurseforgeError) as ctx:
            curseforge.resolve_game_versions(versions, TYPES, [("minecraft", MC)])
        self.assertIn("ambígu", str(ctx.exception).lower())
        other = VERSIONS + [{"id": 13, "gameVersionTypeID": 99, "name": MC, "slug": "dup"}]
        self.assertEqual(curseforge.resolve_game_versions(other, TYPES, [("minecraft", MC)]), [10])


class TransportTest(unittest.TestCase):
    def test_author_api_multipart_headers_and_no_token_in_url(self):
        calls = []

        def transport(method, url, headers, body):
            calls.append((method, url, headers, body))
            if url.endswith("/api/game/versions"):
                return 200, json.dumps(VERSIONS).encode()
            if url.endswith("/api/game/version-types"):
                return 200, json.dumps(TYPES).encode()
            return 200, b'{"id": 4242}'

        api = curseforge.AuthorApi("segredo", transport=transport)
        self.assertEqual(api.get_game_versions(), VERSIONS)
        self.assertEqual(api.get_game_version_types(), TYPES)
        fid = api.upload_file(306612, {"changelog": "oi", "changelogType": "markdown"}, "mod-0.1.0.jar", b"conteudo")
        self.assertEqual(fid, 4242)
        method, url, headers, body = calls[-1]
        self.assertEqual(method, "POST")
        self.assertEqual(url, "https://www.curseforge.com/api/projects/306612/upload-file")
        self.assertEqual(headers["X-Api-Token"], "segredo")
        self.assertNotIn("segredo", url)
        self.assertTrue(headers["Content-Type"].startswith("multipart/form-data; boundary="))
        self.assertIn(b'name="metadata"', body)
        self.assertIn(b'name="file"; filename="mod-0.1.0.jar"', body)
        self.assertIn(b"conteudo", body)
        with self.assertRaises(curseforge.CurseforgeError):
            api.upload_file(306612, {}, "../fora.jar", b"x")
        self.assertEqual(len(calls), 3)

    def test_author_and_core_reject_invalid_base_url_and_oversized_response(self):
        for base in ("http://www.curseforge.com", "https://evil.example", "https://api.curseforge.com"):
            with self.assertRaises(curseforge.CurseforgeError):
                curseforge.AuthorApi("tok", base_url=base, transport=lambda *a: (200, b"{}"))
        for base in ("http://api.curseforge.com", "https://evil.example", "https://www.curseforge.com"):
            with self.assertRaises(curseforge.CurseforgeError):
                curseforge.CoreApi("key", base_url=base, transport=lambda *a: (200, b"{}"))
        api = curseforge.AuthorApi(
            "tok",
            transport=lambda *a: (200, b"x" * (curseforge.MAX_API_BYTES + 1)),
        )
        with self.assertRaises(curseforge.CurseforgeError) as ctx:
            api.get_game_versions()
        self.assertIn("excede o teto", str(ctx.exception))
        core = curseforge.CoreApi(
            "key",
            transport=lambda *a: (200, b"x" * (curseforge.MAX_API_BYTES + 1)),
        )
        with self.assertRaises(curseforge.CurseforgeError) as ctx:
            core.get_project(1)
        self.assertIn("excede o teto", str(ctx.exception))

    def test_upload_500_fails_once_with_files_hint_and_redirects_are_refused(self):
        calls = []

        def transport(method, url, headers, body):
            calls.append((method, url))
            return 500, b'{"errorCode":500,"errorMessage":"erro interno"}'

        api = curseforge.AuthorApi("tok", transport=transport)
        with self.assertRaises(curseforge.CurseforgeError) as ctx:
            api.upload_file(306612, {"changelog": "x"}, "a.jar", b"x")
        self.assertEqual(len(calls), 1)
        message = str(ctx.exception)
        self.assertIn("500", message)
        self.assertIn("Files", message)
        with self.assertRaises(curseforge.CurseforgeError):
            curseforge._RejectRedirects().redirect_request(None, None, 302, "Found", {}, "https://evil.example/")

    def test_error_detail_redacts_token_and_api_key(self):
        secret = "segredo-upload"
        bodies = [
            f'{{"errorMessage":"Token provided: {secret}"}}'.encode(),
            ("x" * 274 + f"Token provided: {secret}").encode(),
        ]
        for body in bodies:
            def author_transport(method, url, headers, request_body, payload_body=body):
                return 400, payload_body

            author = curseforge.AuthorApi(secret, transport=author_transport)
            with self.assertRaises(curseforge.CurseforgeError) as ctx:
                author.get_game_versions()
            self.assertNotIn(secret, str(ctx.exception))
            self.assertIn("***", str(ctx.exception))

        def core_transport(method, url, headers, body):
            return 403, ("x" * 290 + "key segredo-core recusada").encode()

        core = curseforge.CoreApi("segredo-core", transport=core_transport)
        with self.assertRaises(curseforge.CurseforgeError) as ctx:
            core.get_project(1)
        self.assertNotIn("segredo-core", str(ctx.exception))
        self.assertIn("***", str(ctx.exception))

        def boom(method, url, headers, body):
            raise ValueError("Invalid header value b'segredo-rede\\nINJECAO'")

        author = curseforge.AuthorApi("segredo-rede", transport=boom)
        with self.assertRaises(curseforge.CurseforgeError) as ctx:
            author.get_game_versions()
        self.assertNotIn("segredo-rede", str(ctx.exception))
        self.assertIn("***", str(ctx.exception))

    def test_secret_validation_rejects_control_and_non_ascii_without_echoing(self):
        for bad in ("", "   ", "tok\nINJECAO", "tok\rx", "tok ç", "tok com espaco"):
            for cls in (curseforge.AuthorApi, curseforge.CoreApi):
                with self.assertRaises(curseforge.CurseforgeError) as ctx:
                    cls(bad)
                message = str(ctx.exception)
                self.assertNotIn("INJECAO", message)
                self.assertNotIn("tok", message)

    def test_upload_invalid_json_or_missing_id_still_has_files_hint(self):
        for payload in (b"nao-e-json", b'{"sem_id": 1}', b"[]"):
            api = curseforge.AuthorApi("tok", transport=lambda m, u, h, b, payload=payload: (200, payload))
            with self.assertRaises(curseforge.CurseforgeError) as ctx:
                api.upload_file(306612, {"changelog": "x"}, "a.jar", b"x")
            self.assertIn("Files", str(ctx.exception))

    def test_api_url_rejects_dot_segments_percent_and_control(self):
        for bad in (
            "https://www.curseforge.com/api/../evil",
            "https://www.curseforge.com/api/%2e%2e/evil",
            "https://www.curseforge.com/api/x\\y",
            "https://www.curseforge.com/api/x\x01y",
        ):
            self.assertFalse(curseforge._is_api_url(bad, "www.curseforge.com", "/api/"), bad)
        self.assertTrue(curseforge._is_api_url("https://www.curseforge.com/api/game/versions", "www.curseforge.com", "/api/"))

    def test_core_list_files_paginates_and_checks_headers(self):
        calls = []

        def transport(method, url, headers, body):
            calls.append((method, url, headers))
            if "index=0" in url:
                return 200, json.dumps(
                    {"data": [{"id": 1}, {"id": 2}], "pagination": {"index": 0, "pageSize": 50, "resultCount": 2, "totalCount": 3}}
                ).encode()
            if "index=2" in url:
                return 200, json.dumps(
                    {"data": [{"id": 3}], "pagination": {"index": 2, "pageSize": 50, "resultCount": 1, "totalCount": 3}}
                ).encode()
            return 200, b'{"data": [], "pagination": {"totalCount": 3}}'

        core = curseforge.CoreApi("chave", transport=transport)
        files = core.list_files(306612)
        self.assertEqual([item["id"] for item in files], [1, 2, 3])
        self.assertEqual(len(calls), 2)
        self.assertEqual(calls[0][0], "GET")
        self.assertEqual(calls[0][2]["x-api-key"], "chave")
        self.assertEqual(calls[0][2]["Accept"], "application/json")
        self.assertIn("https://api.curseforge.com/v1/mods/306612/files?", calls[0][1])
        self.assertIn("pageSize=50", calls[0][1])
        self.assertIn("index=0", calls[0][1])


class PublishTest(unittest.TestCase):
    def setUp(self):
        self._tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self._tmp.cleanup)
        self.root = Path(self._tmp.name)
        self.site = make_site(self.root)
        self.repo, self.jars = make_repo(self.root)
        self.config = make_config()
        self.author = FakeAuthor()
        self.core = FakeCore(self.config)

    def _publish(self, dry_run=False):
        return curseforge.publish(
            self.repo,
            self.site,
            self.config,
            self.jars,
            self.author,
            self.core,
            MC,
            PROFILE,
            self.root / "cfpack",
            dry_run=dry_run,
        )

    def test_publish_uploads_mods_then_pack_with_metadata_and_manifest(self):
        results = self._publish()
        self.assertEqual(
            results,
            [
                "checkpoint 0.1.0: publicado (arquivo 7001)",
                "simplebutbetter 0.1.0: publicado (arquivo 7002)",
                "modpack 1.0.0: publicado (arquivo 7003)",
            ],
        )
        self.assertEqual([u["project"] for u in self.author.uploads], [901, 902, 900])
        mod_meta = self.author.uploads[0]["metadata"]
        self.assertEqual(mod_meta["displayName"], "Oficina — Checkpoint 0.1.0")
        self.assertEqual(mod_meta["changelog"], "Atualização de teste.")
        self.assertEqual(mod_meta["changelogType"], "markdown")
        self.assertEqual(mod_meta["releaseType"], "release")
        self.assertEqual(mod_meta["gameVersions"], [10, 20, 30, 40, 41])
        self.assertIn({"slug": "fabric-api", "type": "requiredDependency"}, mod_meta["relations"]["projects"])
        pack_meta = self.author.uploads[2]["metadata"]
        self.assertEqual(pack_meta["displayName"], "Vanilla But Better 1.0.0")
        self.assertEqual(pack_meta["gameVersions"], [10, 20])
        self.assertEqual(self.author.uploads[2]["filename"], "vanilla-but-better-1.0.0.zip")
        with zipfile.ZipFile(self.root / "cfpack" / "vanilla-but-better-1.0.0.zip") as archive:
            manifest = json.loads(archive.read("manifest.json").decode("utf-8"))
        self.assertIn({"projectID": 901, "fileID": 7001, "required": True}, manifest["files"])
        self.assertIn({"projectID": 902, "fileID": 7002, "required": True}, manifest["files"])

    def test_publish_skips_public_duplicate_and_fails_on_same_name_different_hash(self):
        content = self.jars["checkpoint"].read_bytes()
        digest = hashlib.sha1(content).hexdigest()
        self.core.files[901].append(
            {
                "id": 8888,
                "fileName": "checkpoint-0.1.0.jar",
                "displayName": "Oficina — Checkpoint 0.1.0",
                "hashes": [{"algo": 1, "value": digest}],
            }
        )
        results = self._publish()
        self.assertEqual(results[0], "checkpoint 0.1.0: pulado (arquivo 8888)")
        self.assertEqual([u["project"] for u in self.author.uploads], [902, 900])
        with zipfile.ZipFile(self.root / "cfpack" / "vanilla-but-better-1.0.0.zip") as archive:
            manifest = json.loads(archive.read("manifest.json").decode("utf-8"))
        self.assertIn({"projectID": 901, "fileID": 8888, "required": True}, manifest["files"])
        self.core.files[901][0]["hashes"] = [{"algo": 1, "value": "0" * 40}]
        self.author.uploads.clear()
        with self.assertRaises(curseforge.CurseforgeError) as ctx:
            self._publish()
        self.assertIn("bump", str(ctx.exception))
        self.assertEqual(self.author.uploads, [])

    def test_publish_validates_projects_and_mapped_file_hashes_before_upload(self):
        self.core.projects[901]["slug"] = "outro"
        with self.assertRaises(curseforge.CurseforgeError) as ctx:
            self._publish()
        self.assertIn("slug", str(ctx.exception))
        self.assertEqual(self.author.uploads, [])
        self.core.projects[901]["slug"] = "oficina-checkpoint"
        self.core.projects[900]["classId"] = 6
        with self.assertRaises(curseforge.CurseforgeError) as ctx:
            self._publish()
        self.assertIn("classId", str(ctx.exception))
        self.assertEqual(self.author.uploads, [])
        self.core.projects[900]["classId"] = 4471
        self.core.projects[901]["gameId"] = 433
        with self.assertRaises(curseforge.CurseforgeError) as ctx:
            self._publish()
        self.assertIn("gameId", str(ctx.exception))
        self.assertEqual(self.author.uploads, [])
        self.core.projects[901]["gameId"] = 432
        self.core.projects[901]["id"] = 999
        with self.assertRaises(curseforge.CurseforgeError) as ctx:
            self._publish()
        self.assertIn("id devolvido", str(ctx.exception))
        self.assertEqual(self.author.uploads, [])
        self.core.projects[901]["id"] = 901
        self.core.file_details[(306612, 10526160)]["hashes"] = [{"algo": 1, "value": "f" * 40}]
        with self.assertRaises(curseforge.CurseforgeError) as ctx:
            self._publish()
        self.assertIn("306612", str(ctx.exception))
        self.assertEqual(self.author.uploads, [])

    def test_publish_validates_profile_before_upload_and_md5_does_not_count(self):
        config = make_config()
        config["packages"]["mods/fabric-api"]["sha512"] = "c" * 128
        for dry_run in (False, True):
            author = FakeAuthor()
            with self.assertRaises(curseforge.CurseforgeError) as ctx:
                curseforge.publish(
                    self.repo,
                    self.site,
                    config,
                    self.jars,
                    author,
                    self.core,
                    MC,
                    PROFILE,
                    self.root / "cfpack",
                    dry_run=dry_run,
                )
            self.assertIn("defasado", str(ctx.exception))
            self.assertEqual(author.uploads, [])
        content = self.jars["checkpoint"].read_bytes()
        self.core.files[901].append(
            {
                "id": 8888,
                "fileName": "checkpoint-0.1.0.jar",
                "displayName": "Oficina — Checkpoint 0.1.0",
                "hashes": [{"algo": 2, "value": hashlib.md5(content).hexdigest()}],
            }
        )
        with self.assertRaises(curseforge.CurseforgeError) as ctx:
            self._publish()
        self.assertIn("bump", str(ctx.exception))
        self.assertEqual(self.author.uploads, [])

    def test_publish_requires_ready_projects_and_stops_on_upload_error(self):
        config = make_config()
        config["projects"]["modpack"] = 0
        with self.assertRaises(curseforge.CurseforgeError) as ctx:
            curseforge.publish(
                self.repo, self.site, config, self.jars, self.author, self.core, MC, PROFILE, self.root / "cfpack"
            )
        self.assertIn("projects", str(ctx.exception))
        self.author.upload_error = curseforge.CurseforgeError("falha 500; confira a página Files")
        with self.assertRaises(curseforge.CurseforgeError):
            self._publish()
        self.assertEqual(self.author.uploads, [])

    def test_publish_stops_on_unavailable_mapped_or_existing_file(self):
        self.core.file_details[(306612, 10526160)]["isAvailable"] = False
        with self.assertRaises(curseforge.CurseforgeError) as ctx:
            self._publish()
        self.assertIn("não está disponível", str(ctx.exception))
        self.assertEqual(self.author.uploads, [])
        self.core.file_details[(306612, 10526160)].pop("isAvailable")
        self.core.files[901].append(
            {
                "id": 8888,
                "fileName": "checkpoint-0.1.0.jar",
                "displayName": "Oficina — Checkpoint 0.1.0",
                "isAvailable": False,
                "hashes": [],
            }
        )
        with self.assertRaises(curseforge.CurseforgeError) as ctx:
            self._publish()
        self.assertIn("não disponível", str(ctx.exception))
        self.assertIn("Files", str(ctx.exception))
        self.assertEqual(self.author.uploads, [])

    def test_publish_rejects_pack_minecraft_mismatch_before_upload(self):
        pack = self.site / "v" / MC / PROFILE / "pack.toml"
        text = pack.read_text(encoding="utf-8").replace(f'minecraft = "{MC}"', 'minecraft = "0.0.0"')
        pack.write_text(text, encoding="utf-8")
        with self.assertRaises(curseforge.CurseforgeError) as ctx:
            self._publish()
        self.assertIn("minecraft", str(ctx.exception))
        self.assertEqual(self.author.uploads, [])

    def test_publish_partial_failure_reports_done_uploads(self):
        class FailingPackAuthor(FakeAuthor):
            def upload_file(self, project_id, metadata, filename, content):
                if project_id == 900:
                    raise curseforge.CurseforgeError("falha no pack; confira a página Files")
                return super().upload_file(project_id, metadata, filename, content)

        author = FailingPackAuthor()
        with self.assertRaises(curseforge.CurseforgeError) as ctx:
            curseforge.publish(
                self.repo, self.site, self.config, self.jars, author, self.core, MC, PROFILE, self.root / "cfpack"
            )
        self.assertIn("já concluído", str(ctx.exception))
        self.assertIn("checkpoint 0.1.0: publicado", str(ctx.exception))
        self.assertIn("simplebutbetter 0.1.0: publicado", str(ctx.exception))

    def test_publish_dry_run_does_not_upload_anything(self):
        results = self._publish(dry_run=True)
        self.assertEqual(self.author.uploads, [])
        self.assertEqual(len(results), 3)
        self.assertTrue(all("dry-run" in line for line in results))


if __name__ == "__main__":
    unittest.main()
