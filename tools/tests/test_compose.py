from __future__ import annotations

import contextlib
import hashlib
import io
import json
import os
import sys
import tempfile
import tomllib
import unicodedata
import unittest
import zipfile
from pathlib import Path

TOOLS_DIR = Path(__file__).resolve().parents[1]
if str(TOOLS_DIR) not in sys.path:
    sys.path.insert(0, str(TOOLS_DIR))

import compose  # noqa: E402

VERSION = "26.4.1"

PACK_TOML = """name = "oficina"
author = "masterlxz"
version = "1.0.0"
pack-format = "packwiz:1.1.0"

[versions]
minecraft = "26.4.1"
fabric = "0.20.1"
"""


def mod_toml(
    *,
    name: str = "Mod",
    filename: str = "mod.jar",
    side: str = "client",
    url: str = "https://cdn.modrinth.com/data/abc/versions/xyz/mod.jar",
    hash_format: str = "sha512",
    digest: str | None = None,
    mod_id: str = "abc",
    version_id: str = "xyz",
    option_block: str = "",
) -> str:
    if digest is None:
        digest = "a" * compose.HASH_LENGTHS.get(hash_format, 128)
    return f"""name = "{name}"
filename = "{filename}"
side = "{side}"

[download]
hash-format = "{hash_format}"
hash = "{digest}"
url = "{url}"

[update]
[update.modrinth]
mod-id = "{mod_id}"
version = "{version_id}"
{option_block}
"""


class ComposeTestCase(unittest.TestCase):
    def setUp(self) -> None:
        self._tmp = tempfile.TemporaryDirectory()
        self.root = Path(self._tmp.name)
        self.version_dir = self.root / "versions" / VERSION
        self.write(self.version_dir / "pack.toml", PACK_TOML)
        self.write(self.version_dir / "profiles" / "padrao.toml", 'modules = []\n')
        self.write(
            self.version_dir / "core" / "mods" / "fabric-api.pw.toml",
            mod_toml(name="Fabric API", filename="fabric-api.jar"),
        )

    def tearDown(self) -> None:
        self._tmp.cleanup()

    @staticmethod
    def write(path: Path, text: str) -> None:
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(text, encoding="utf-8")

    def make_version(
        self,
        version: str,
        modules: list[str] | None = None,
        fabric: str = "0.20.1",
    ) -> Path:
        version_dir = self.root / "versions" / version
        self.write(
            version_dir / "pack.toml",
            f"""name = "oficina"
author = "masterlxz"
version = "1.0.0"
pack-format = "packwiz:1.1.0"

[versions]
minecraft = "{version}"
fabric = "{fabric}"
""",
        )
        items = ", ".join(f'"{m}"' for m in (modules or []))
        self.write(version_dir / "profiles" / "padrao.toml", f"modules = [{items}]\n")
        self.write(
            version_dir / "core" / "mods" / "fabric-api.pw.toml",
            mod_toml(name="Fabric API", filename="fabric-api.jar"),
        )
        return version_dir

    def make_module(self, module_id: str, files: dict[str, str] | None = None) -> Path:
        module_dir = self.version_dir / "modules" / module_id
        module_dir.mkdir(parents=True, exist_ok=True)
        for rel, text in (files or {}).items():
            self.write(module_dir / rel, text)
        return module_dir

    def write_profile(self, modules: list[str], name: str = "padrao") -> None:
        items = ", ".join(f'"{m}"' for m in modules)
        self.write(
            self.version_dir / "profiles" / f"{name}.toml",
            f"modules = [{items}]\n",
        )

    def assertComposeError(self, profile: str = "padrao") -> str:
        with self.assertRaises(compose.ComposeError) as ctx:
            compose.compose_files(self.version_dir, profile)
        return str(ctx.exception)


class CoreAndProfileTests(ComposeTestCase):
    def test_core_only_composes_without_modules(self) -> None:
        files = compose.compose_files(self.version_dir, "padrao")
        self.assertEqual(list(files), ["mods/fabric-api.pw.toml"])
        self.assertEqual(files["mods/fabric-api.pw.toml"], self.version_dir / "core" / "mods" / "fabric-api.pw.toml")

    def test_profile_selects_only_enabled_modules(self) -> None:
        self.make_module(
            "performance",
            {"mods/sodium.pw.toml": mod_toml(name="Sodium", filename="sodium.jar", mod_id="sodium")},
        )
        self.make_module(
            "qol",
            {"mods/jade.pw.toml": mod_toml(name="Jade", filename="jade.jar", mod_id="jade")},
        )
        self.write_profile(["performance"])
        files = compose.compose_files(self.version_dir, "padrao")
        self.assertEqual(list(files), ["mods/fabric-api.pw.toml", "mods/sodium.pw.toml"])
        self.assertNotIn("mods/jade.pw.toml", files)

    def test_config_and_resourcepack_files_are_copied(self) -> None:
        self.make_module(
            "visual",
            {
                "config/oficina.toml": "x = 1\n",
                "resourcepacks/oficina/pack.mcmeta": '{"pack": {"pack_format": 1}}\n',
            },
        )
        self.write_profile(["visual"])
        files = compose.compose_files(self.version_dir, "padrao")
        self.assertEqual(
            list(files),
            ["config/oficina.toml", "mods/fabric-api.pw.toml", "resourcepacks/oficina/pack.mcmeta"],
        )

    def test_unknown_module_in_profile_fails(self) -> None:
        self.write_profile(["nao-existe"])
        msg = self.assertComposeError()
        self.assertIn("nao-existe", msg)

    def test_duplicate_module_in_profile_fails(self) -> None:
        self.make_module("performance")
        self.write_profile(["performance", "performance"])
        msg = self.assertComposeError()
        self.assertIn("performance", msg)
        self.assertIn("duplic", msg.lower())

    def test_profile_without_modules_key_fails(self) -> None:
        self.write(self.version_dir / "profiles" / "padrao.toml", "outro = []\n")
        msg = self.assertComposeError()
        self.assertIn("modules", msg)

    def test_profile_with_unknown_key_fails(self) -> None:
        self.write(self.version_dir / "profiles" / "padrao.toml", 'modules = []\nextra = "x"\n')
        msg = self.assertComposeError()
        self.assertIn("extra", msg)

    def test_invalid_json_ish_toml_fails_with_path(self) -> None:
        self.write(self.version_dir / "profiles" / "padrao.toml", "modules = [\n")
        msg = self.assertComposeError()
        self.assertIn("padrao.toml", msg)


class PackSourceTests(ComposeTestCase):
    def test_minecraft_version_must_match_directory(self) -> None:
        wrong = self.root / "versions" / "26.5.0"
        wrong.mkdir(parents=True)
        self.write(wrong / "pack.toml", PACK_TOML)  # diz 26.4.1, pasta é 26.5.0
        self.write(wrong / "profiles" / "padrao.toml", "modules = []\n")
        self.write(
            wrong / "core" / "mods" / "fabric-api.pw.toml",
            mod_toml(name="Fabric API", filename="fabric-api.jar"),
        )
        with self.assertRaises(compose.ComposeError) as ctx:
            compose.compose_files(wrong, "padrao")
        self.assertIn("minecraft", str(ctx.exception).lower())

    def test_missing_fabric_version_fails(self) -> None:
        self.write(
            self.version_dir / "pack.toml",
            PACK_TOML.replace('fabric = "0.20.1"\n', ""),
        )
        msg = self.assertComposeError()
        self.assertIn("fabric", msg.lower())

    def test_missing_core_dir_fails(self) -> None:
        core_mod = self.version_dir / "core" / "mods" / "fabric-api.pw.toml"
        core_mod.unlink()
        core_mod.parent.rmdir()
        core_mod.parent.parent.rmdir()
        msg = self.assertComposeError()
        self.assertIn("core", msg)


class ModuleTreeTests(ComposeTestCase):
    def test_disallowed_top_level_entry_fails(self) -> None:
        self.make_module("performance", {"extras/coisa.txt": "oi\n"})
        self.write_profile(["performance"])
        msg = self.assertComposeError()
        self.assertIn("extras", msg)
        self.assertIn("performance", msg)

    def test_non_pw_toml_file_in_mods_fails(self) -> None:
        self.make_module("performance", {"mods/sodium.jar": "fake"})
        self.write_profile(["performance"])
        msg = self.assertComposeError()
        self.assertIn("sodium.jar", msg)
        self.assertIn(".pw.toml", msg)

    def test_symlink_in_module_fails(self) -> None:
        module_dir = self.make_module("performance")
        outside = self.root / "fora.txt"
        outside.write_text("segredo\n", encoding="utf-8")
        config = module_dir / "config"
        config.mkdir()
        link = config / "link.txt"
        os.symlink(outside, link)
        self.assertTrue(link.is_symlink())
        self.write_profile(["performance"])
        msg = self.assertComposeError()
        self.assertIn("link.txt", msg)
        self.assertIn("symlink", msg.lower())

    def test_symlink_as_module_dir_fails(self) -> None:
        target = self.root / "fora-modulo"
        target.mkdir()
        (target / "config").mkdir()
        (target / "config" / "x.toml").write_text("a = 1\n", encoding="utf-8")
        (self.version_dir / "modules").mkdir(exist_ok=True)
        os.symlink(target, self.version_dir / "modules" / "malicioso")
        self.write_profile(["malicioso"])
        msg = self.assertComposeError()
        self.assertIn("malicioso", msg)


class CollisionTests(ComposeTestCase):
    def test_collision_between_modules_names_both_origins(self) -> None:
        self.make_module(
            "perf",
            {"mods/x.pw.toml": mod_toml(name="X", filename="x-perf.jar")},
        )
        self.make_module(
            "qol",
            {"mods/x.pw.toml": mod_toml(name="X", filename="x-qol.jar")},
        )
        self.write_profile(["perf", "qol"])
        msg = self.assertComposeError()
        self.assertIn("perf", msg)
        self.assertIn("qol", msg)
        self.assertIn("mods/x.pw.toml", msg)

    def test_collision_with_core_names_both_origins(self) -> None:
        self.make_module(
            "shrunk",
            {"mods/fabric-api.pw.toml": mod_toml(name="Fabric API", filename="fabric-api.jar")},
        )
        self.write_profile(["shrunk"])
        msg = self.assertComposeError()
        self.assertIn("core", msg)
        self.assertIn("shrunk", msg)
        self.assertIn("mods/fabric-api.pw.toml", msg)

    def test_same_jar_filename_in_two_modules_fails(self) -> None:
        self.make_module(
            "perf",
            {"mods/a.pw.toml": mod_toml(name="A", filename="igual.jar", mod_id="mod-a")},
        )
        self.make_module(
            "qol",
            {"mods/b.pw.toml": mod_toml(name="B", filename="igual.jar", mod_id="mod-b")},
        )
        self.write_profile(["perf", "qol"])
        msg = self.assertComposeError()
        self.assertIn("igual.jar", msg)
        self.assertIn("perf", msg)
        self.assertIn("qol", msg)


class ModMetadataTests(ComposeTestCase):
    def assertBadMod(self, text: str, expected: str) -> None:
        self.make_module("performance", {"mods/sodium.pw.toml": text})
        self.write_profile(["performance"])
        msg = self.assertComposeError()
        self.assertIn(expected.lower(), msg.lower())

    def test_option_block_is_forbidden(self) -> None:
        self.assertBadMod(
            mod_toml(option_block="\n[option]\noptional = true\ndefault = true\n"),
            "option",
        )

    def test_http_url_is_rejected(self) -> None:
        self.assertBadMod(
            mod_toml(url="http://cdn.modrinth.com/data/abc/versions/xyz/mod.jar"),
            "https",
        )

    def test_unknown_host_is_rejected(self) -> None:
        self.assertBadMod(
            mod_toml(url="https://evil.example/mod.jar"),
            "cdn.modrinth.com",
        )

    def test_url_with_userinfo_is_rejected(self) -> None:
        self.assertBadMod(
            mod_toml(url="https://user:pass@cdn.modrinth.com/data/abc/versions/xyz/mod.jar"),
            "cdn.modrinth.com",
        )

    def test_invalid_hash_length_is_rejected(self) -> None:
        self.assertBadMod(mod_toml(hash_format="sha512", digest="abc"), "hash")

    def test_invalid_hash_chars_are_rejected(self) -> None:
        self.assertBadMod(mod_toml(hash_format="sha256", digest="g" * 64), "hash")

    def test_unsupported_hash_format_is_rejected(self) -> None:
        self.assertBadMod(mod_toml(hash_format="md5", digest="a" * 32), "hash-format")

    def test_filename_with_path_is_rejected(self) -> None:
        self.assertBadMod(mod_toml(filename="../evil.jar"), "filename")

    def test_filename_without_jar_is_rejected(self) -> None:
        self.assertBadMod(mod_toml(filename="mod.txt"), ".jar")

    def test_missing_update_modrinth_is_rejected(self) -> None:
        text = """name = "Sem update"
filename = "sem.jar"
side = "client"

[download]
hash-format = "sha512"
hash = "%s"
url = "https://cdn.modrinth.com/data/abc/versions/xyz/sem.jar"
""" % ("a" * 128)
        self.assertBadMod(text, "update")

    def test_unknown_side_is_rejected(self) -> None:
        self.assertBadMod(mod_toml(side="universal"), "side")

    def test_only_option_key_inside_nested_table_is_not_silent(self) -> None:
        # Um bloco [option] em qualquer lugar do .pw.toml tem de ser recusado.
        text = mod_toml() + '\n[update.option]\noptional = true\n'
        self.assertBadMod(text, "option")

    def test_download_mode_curseforge_is_rejected(self) -> None:
        text = mod_toml().replace("[download]\n", '[download]\nmode = "metadata:curseforge"\n')
        self.assertBadMod(text, "mode")

    def test_update_curseforge_is_rejected(self) -> None:
        text = mod_toml() + "\n[update.curseforge]\nfile-id = 1\nproject-id = 2\n"
        self.assertBadMod(text, "curseforge")

    def test_unknown_top_level_key_is_rejected(self) -> None:
        self.assertBadMod('extra = "x"\n' + mod_toml(), "extra")

    def test_unknown_download_key_is_rejected(self) -> None:
        text = mod_toml().replace("[download]\n", '[download]\nfoo = "bar"\n')
        self.assertBadMod(text, "foo")

    def test_unknown_modrinth_key_is_rejected(self) -> None:
        text = mod_toml().replace("[update.modrinth]\n", '[update.modrinth]\nextra = "x"\n')
        self.assertBadMod(text, "extra")

    def test_filename_with_space_or_control_is_rejected(self) -> None:
        for bad in ["a b.jar", "a\\nb.jar", "a\\tb.jar"]:
            with self.subTest(filename=bad):
                self.assertBadMod(mod_toml(filename=bad), "filename")

    def test_url_with_space_control_query_or_fragment_is_rejected(self) -> None:
        base = "https://cdn.modrinth.com/data/abc/versions/xyz/mod.jar"
        for bad in [base + "?x=1", base + "#frag", " " + base, base + "\\n", base[:-1] + " a.jar"]:
            with self.subTest(url=bad):
                self.assertBadMod(mod_toml(url=bad), "url")

    def test_malformed_url_and_port_raise_compose_error(self) -> None:
        for bad in [
            "https://[::1/x.jar",
            "https://cdn.modrinth.com:abc/x.jar",
            "https://cdn.modrinth.com:99999/x.jar",
        ]:
            with self.subTest(url=bad):
                self.assertBadMod(mod_toml(url=bad), "url")

    def test_sha1_sha256_and_port_443_are_accepted(self) -> None:
        for fmt, length in [("sha1", 40), ("sha256", 64), ("sha512", 128)]:
            with self.subTest(fmt=fmt):
                meta = self.root / f"{fmt}.pw.toml"
                meta.write_text(
                    mod_toml(
                        hash_format=fmt,
                        digest="A" * length,
                        url="https://cdn.modrinth.com:443/data/abc/versions/xyz/mod.jar",
                        mod_id="proj-1",
                    ),
                    encoding="utf-8",
                )
                self.assertEqual(compose.validate_mod_toml(meta), ("mod.jar", "proj-1"))

    def test_validate_mod_toml_accepts_resourcepack_folder(self) -> None:
        meta = self.root / "pack.pw.toml"
        meta.write_text(
            mod_toml(
                filename="pack.zip",
                mod_id="pack",
                url="https://cdn.modrinth.com/data/abc/versions/xyz/pack.zip",
            ),
            encoding="utf-8",
        )
        self.assertEqual(
            compose.validate_mod_toml(meta, "resourcepacks"), ("pack.zip", "pack")
        )
        self.assertEqual(
            compose.validate_mod_toml(meta, "shaderpacks"), ("pack.zip", "pack")
        )


class ModuleTreeExtraTests(ComposeTestCase):
    def test_pw_toml_outside_mods_fails(self) -> None:
        self.make_module("qol", {"config/evil.pw.toml": mod_toml()})
        self.write_profile(["qol"])
        msg = self.assertComposeError()
        self.assertIn("mods", msg)
        self.assertIn("evil.pw.toml", msg)

    def test_resourcepack_and_shaderpack_metadata_compose(self) -> None:
        self.make_module(
            "visual",
            {
                "mods/iris.pw.toml": mod_toml(name="Iris", filename="iris.jar", mod_id="iris"),
                "resourcepacks/pack.pw.toml": mod_toml(
                    name="Pack",
                    filename="pack.zip",
                    mod_id="pack",
                    url="https://cdn.modrinth.com/data/abc/versions/xyz/pack.zip",
                ),
                "shaderpacks/shader.pw.toml": mod_toml(
                    name="Shader",
                    filename="shader.zip",
                    mod_id="shader",
                    url="https://cdn.modrinth.com/data/abc/versions/xyz/shader.zip",
                ),
            },
        )
        self.write_profile(["visual"])
        files = compose.compose_files(self.version_dir, "padrao")
        self.assertEqual(
            list(files),
            [
                "mods/fabric-api.pw.toml",
                "mods/iris.pw.toml",
                "resourcepacks/pack.pw.toml",
                "shaderpacks/shader.pw.toml",
            ],
        )

    def test_resourcepack_metadata_requires_zip(self) -> None:
        self.make_module(
            "visual",
            {"resourcepacks/pack.pw.toml": mod_toml(name="Pack", filename="pack.jar")},
        )
        self.write_profile(["visual"])
        msg = self.assertComposeError()
        self.assertIn(".zip", msg)
        self.assertIn("pack.pw.toml", msg)

    def test_shaderpack_metadata_requires_zip(self) -> None:
        self.make_module(
            "visual",
            {"shaderpacks/shader.pw.toml": mod_toml(name="Shader", filename="shader.jar")},
        )
        self.write_profile(["visual"])
        msg = self.assertComposeError()
        self.assertIn(".zip", msg)
        self.assertIn("shader.pw.toml", msg)

    def test_shaderpacks_rejects_non_metadata_file(self) -> None:
        self.make_module("visual", {"shaderpacks/raw.zip": "fake"})
        self.write_profile(["visual"])
        msg = self.assertComposeError()
        self.assertIn("shaderpacks/", msg)
        self.assertIn(".pw.toml", msg)

    def test_pw_toml_in_resourcepacks_subfolder_fails(self) -> None:
        self.make_module(
            "visual",
            {"resourcepacks/sub/pack.pw.toml": mod_toml(filename="pack.zip")},
        )
        self.write_profile(["visual"])
        msg = self.assertComposeError()
        self.assertIn("resourcepacks/", msg)
        self.assertIn("sub", msg)

    def test_loose_paths_differing_only_by_case_collide(self) -> None:
        self.make_module("a", {"config/Foo.toml": "1"})
        self.make_module("b", {"config/foo.toml": "2"})
        self.write_profile(["a", "b"])
        msg = self.assertComposeError()
        self.assertIn("colisão de caminho", msg)
        self.assertIn("config/", msg)

    def test_loose_paths_nfc_and_nfd_collide(self) -> None:
        nfc = unicodedata.normalize("NFC", "café.toml")
        nfd = unicodedata.normalize("NFD", "café.toml")
        self.assertNotEqual(nfc, nfd)
        self.make_module("a", {f"config/{nfc}": "1"})
        self.make_module("b", {f"config/{nfd}": "2"})
        self.write_profile(["a", "b"])
        msg = self.assertComposeError()
        self.assertIn("colisão de caminho", msg)
        self.assertIn("config/", msg)

    def test_loose_file_and_loose_dir_same_prefix_collide(self) -> None:
        self.make_module("a", {"resourcepacks/pack.zip": "file"})
        self.make_module("b", {"resourcepacks/pack.zip/asset.txt": "file"})
        self.write_profile(["a", "b"])
        msg = self.assertComposeError()
        self.assertIn("colisão de caminho", msg)
        self.assertIn("resourcepacks/pack.zip", msg)

    def test_loose_file_and_loose_dir_same_prefix_different_case_collide(self) -> None:
        self.make_module("a", {"resourcepacks/Pack.zip": "file"})
        self.make_module("b", {"resourcepacks/pack.zip/asset.txt": "file"})
        self.write_profile(["a", "b"])
        msg = self.assertComposeError()
        self.assertIn("colisão de caminho", msg)
        self.assertIn("resourcepacks/pack.zip", msg.lower())

    def test_loose_file_dir_collision_with_sibling_between_fails(self) -> None:
        self.make_module("a", {"config/foo": "file"})
        self.make_module("b", {"config/foo.baz": "file"})
        self.make_module("c", {"config/foo/bar.txt": "file"})
        self.write_profile(["a", "b", "c"])
        msg = self.assertComposeError()
        self.assertIn("colisão de caminho", msg)
        self.assertIn("config/foo/bar.txt", msg)
        self.assertIn("modules/a/config/foo", msg)

    def test_loose_file_dir_collision_mixed_case_reports_original_paths(self) -> None:
        self.make_module("a", {"resourcepacks/Pack.zip": "file"})
        self.make_module("b", {"resourcepacks/pack.zip/Asset.txt": "file"})
        self.write_profile(["a", "b"])
        msg = self.assertComposeError()
        self.assertIn("colisão de caminho", msg)
        self.assertIn("resourcepacks/pack.zip/Asset.txt", msg)
        self.assertIn("modules/a/resourcepacks/Pack.zip", msg)

    def test_sibling_name_is_not_collision_with_dir_prefix(self) -> None:
        self.make_module("a", {"config/foo-bar": "file"})
        self.make_module("b", {"config/foo/bar.txt": "file"})
        self.write_profile(["a", "b"])
        files = compose.compose_files(self.version_dir, "padrao")
        self.assertIn("config/foo-bar", files)
        self.assertIn("config/foo/bar.txt", files)

    def test_same_mod_id_between_mod_and_resourcepack_fails(self) -> None:
        self.make_module(
            "visual",
            {
                "mods/a.pw.toml": mod_toml(name="A", filename="a.jar", mod_id="dup"),
                "resourcepacks/b.pw.toml": mod_toml(
                    name="B",
                    filename="b.zip",
                    mod_id="dup",
                    url="https://cdn.modrinth.com/data/abc/versions/xyz/b.zip",
                ),
            },
        )
        self.write_profile(["visual"])
        msg = self.assertComposeError()
        self.assertIn("dup", msg)

    def test_url_extension_must_match_folder(self) -> None:
        self.make_module(
            "visual",
            {
                "resourcepacks/pack.pw.toml": mod_toml(
                    filename="pack.zip",
                    url="https://cdn.modrinth.com/data/abc/versions/xyz/mod.jar",
                )
            },
        )
        self.write_profile(["visual"])
        msg = self.assertComposeError()
        self.assertIn(".zip", msg)
        self.assertIn("download.url", msg)

    def test_mod_url_must_end_in_jar(self) -> None:
        self.make_module(
            "visual",
            {
                "mods/pack.pw.toml": mod_toml(
                    filename="pack.jar",
                    url="https://cdn.modrinth.com/data/abc/versions/xyz/pack.zip",
                )
            },
        )
        self.write_profile(["visual"])
        msg = self.assertComposeError()
        self.assertIn(".jar", msg)
        self.assertIn("download.url", msg)

    def test_shaderpacks_metadata_in_subfolder_fails(self) -> None:
        self.make_module(
            "visual",
            {
                "shaderpacks/sub/shader.pw.toml": mod_toml(
                    filename="shader.zip",
                    url="https://cdn.modrinth.com/data/abc/versions/xyz/shader.zip",
                )
            },
        )
        self.write_profile(["visual"])
        msg = self.assertComposeError()
        self.assertIn("shaderpacks/", msg)
        self.assertIn("sub", msg)

    def test_same_filename_in_resourcepacks_and_shaderpacks_is_allowed(self) -> None:
        self.make_module(
            "visual",
            {
                "resourcepacks/a.pw.toml": mod_toml(
                    name="A",
                    filename="same.zip",
                    mod_id="a",
                    url="https://cdn.modrinth.com/data/abc/versions/xyz/a.zip",
                ),
                "shaderpacks/b.pw.toml": mod_toml(
                    name="B",
                    filename="same.zip",
                    mod_id="b",
                    url="https://cdn.modrinth.com/data/abc/versions/xyz/b.zip",
                ),
            },
        )
        self.write_profile(["visual"])
        files = compose.compose_files(self.version_dir, "padrao")
        self.assertIn("resourcepacks/a.pw.toml", files)
        self.assertIn("shaderpacks/b.pw.toml", files)

    def test_same_filename_in_same_folder_fails(self) -> None:
        self.make_module(
            "visual",
            {
                "resourcepacks/a.pw.toml": mod_toml(
                    name="A",
                    filename="same.zip",
                    mod_id="a",
                    url="https://cdn.modrinth.com/data/abc/versions/xyz/a.zip",
                ),
                "resourcepacks/b.pw.toml": mod_toml(
                    name="B",
                    filename="same.zip",
                    mod_id="b",
                    url="https://cdn.modrinth.com/data/abc/versions/xyz/b.zip",
                ),
            },
        )
        self.write_profile(["visual"])
        msg = self.assertComposeError()
        self.assertIn("resourcepacks/same.zip", msg)

    def test_resourcepack_metadata_cannot_shadow_loose_file(self) -> None:
        self.make_module(
            "visual",
            {
                "resourcepacks/pack.zip": "local",
                "resourcepacks/pack.pw.toml": mod_toml(
                    name="Pack",
                    filename="pack.zip",
                    mod_id="pack",
                    url="https://cdn.modrinth.com/data/abc/versions/xyz/pack.zip",
                ),
            },
        )
        self.write_profile(["visual"])
        msg = self.assertComposeError()
        self.assertIn("resourcepacks/pack.zip", msg)

    def test_resourcepack_metadata_cannot_shadow_loose_dir(self) -> None:
        self.make_module(
            "visual",
            {
                "resourcepacks/pack.zip/asset.txt": "local",
                "resourcepacks/pack.pw.toml": mod_toml(
                    name="Pack",
                    filename="pack.zip",
                    mod_id="pack",
                    url="https://cdn.modrinth.com/data/abc/versions/xyz/pack.zip",
                ),
            },
        )
        self.write_profile(["visual"])
        msg = self.assertComposeError()
        self.assertIn("resourcepacks/pack.zip", msg)

    def test_validate_mod_toml_rejects_unknown_folder(self) -> None:
        meta = self.root / "pack.pw.toml"
        meta.write_text(mod_toml(filename="pack.zip"), encoding="utf-8")
        with self.assertRaises(compose.ComposeError) as ctx:
            compose.validate_mod_toml(meta, "config")
        self.assertIn("config", str(ctx.exception))

    def test_resourcepack_url_extension_is_case_insensitive(self) -> None:
        self.make_module(
            "visual",
            {
                "resourcepacks/pack.pw.toml": mod_toml(
                    filename="pack.zip",
                    mod_id="pack",
                    url="https://cdn.modrinth.com/data/abc/versions/xyz/Pack.ZIP",
                )
            },
        )
        self.write_profile(["visual"])
        files = compose.compose_files(self.version_dir, "padrao")
        self.assertIn("resourcepacks/pack.pw.toml", files)

    def test_shaderpack_url_extension_must_match_folder(self) -> None:
        self.make_module(
            "visual",
            {
                "shaderpacks/shader.pw.toml": mod_toml(
                    filename="shader.zip",
                    url="https://cdn.modrinth.com/data/abc/versions/xyz/mod.jar",
                )
            },
        )
        self.write_profile(["visual"])
        msg = self.assertComposeError()
        self.assertIn(".zip", msg)
        self.assertIn("download.url", msg)

    def test_resourcepack_metadata_cannot_shadow_loose_file_other_module(self) -> None:
        self.write(self.version_dir / "core" / "resourcepacks" / "pack.zip", "local")
        self.make_module(
            "visual",
            {
                "resourcepacks/pack.pw.toml": mod_toml(
                    name="Pack",
                    filename="pack.zip",
                    mod_id="pack",
                    url="https://cdn.modrinth.com/data/abc/versions/xyz/pack.zip",
                )
            },
        )
        self.write_profile(["visual"])
        msg = self.assertComposeError()
        self.assertIn("resourcepacks/pack.zip", msg)

    def test_resourcepack_metadata_cannot_shadow_loose_file_different_case(self) -> None:
        self.make_module(
            "visual",
            {
                "resourcepacks/Pack.zip": "local",
                "resourcepacks/pack.pw.toml": mod_toml(
                    name="Pack",
                    filename="pack.zip",
                    mod_id="pack",
                    url="https://cdn.modrinth.com/data/abc/versions/xyz/pack.zip",
                ),
            },
        )
        self.write_profile(["visual"])
        msg = self.assertComposeError()
        self.assertIn("pack.zip", msg)

    def test_same_filename_different_case_in_same_folder_fails(self) -> None:
        self.make_module(
            "visual",
            {
                "resourcepacks/a.pw.toml": mod_toml(
                    name="A",
                    filename="Pack.zip",
                    mod_id="a",
                    url="https://cdn.modrinth.com/data/abc/versions/xyz/a.zip",
                ),
                "resourcepacks/b.pw.toml": mod_toml(
                    name="B",
                    filename="pack.zip",
                    mod_id="b",
                    url="https://cdn.modrinth.com/data/abc/versions/xyz/b.zip",
                ),
            },
        )
        self.write_profile(["visual"])
        msg = self.assertComposeError()
        self.assertIn("pack.zip", msg.lower())

    def test_jar_in_config_fails(self) -> None:
        self.make_module("performance", {"config/foo.jar": "fake"})
        self.write_profile(["performance"])
        msg = self.assertComposeError()
        self.assertIn(".jar", msg)
        self.assertIn("config/foo.jar", msg)

    def test_jar_in_resourcepacks_fails(self) -> None:
        self.make_module("performance", {"resourcepacks/foo.jar": "fake"})
        self.write_profile(["performance"])
        msg = self.assertComposeError()
        self.assertIn(".jar", msg)
        self.assertIn("resourcepacks/foo.jar", msg)

    def test_pw_toml_in_mods_subfolder_fails(self) -> None:
        self.make_module("performance", {"mods/sub/nested.pw.toml": mod_toml(mod_id="nested")})
        self.write_profile(["performance"])
        msg = self.assertComposeError()
        self.assertIn("mods", msg)
        self.assertIn("sub", msg)

    def test_same_mod_id_with_different_filenames_fails(self) -> None:
        self.make_module(
            "performance",
            {"mods/a.pw.toml": mod_toml(name="Sodium", filename="sodium-a.jar", mod_id="dup-mod")},
        )
        self.make_module(
            "qol",
            {"mods/b.pw.toml": mod_toml(name="Sodium", filename="sodium-b.jar", mod_id="dup-mod")},
        )
        self.write_profile(["performance", "qol"])
        msg = self.assertComposeError()
        self.assertIn("dup-mod", msg)
        self.assertIn("performance", msg)
        self.assertIn("qol", msg)

    def test_malformed_mod_toml_fails_with_path(self) -> None:
        self.make_module("performance", {"mods/sodium.pw.toml": "name = [\n"})
        self.write_profile(["performance"])
        msg = self.assertComposeError()
        self.assertIn("sodium.pw.toml", msg)
        self.assertIn("inválido", msg.lower())


class PackSourceExtraTests(ComposeTestCase):
    def test_symlinked_pack_toml_fails(self) -> None:
        real = self.root / "pack-real.toml"
        self.version_dir.joinpath("pack.toml").rename(real)
        os.symlink(real, self.version_dir / "pack.toml")
        msg = self.assertComposeError()
        self.assertIn("symlink", msg.lower())
        self.assertIn("pack.toml", msg)

    def test_symlinked_profiles_dir_fails(self) -> None:
        real = self.root / "profiles-real"
        (self.version_dir / "profiles").rename(real)
        os.symlink(real, self.version_dir / "profiles")
        msg = self.assertComposeError()
        self.assertIn("symlink", msg.lower())
        self.assertIn("profiles", msg)

    def test_symlinked_profile_file_fails(self) -> None:
        profile = self.version_dir / "profiles" / "padrao.toml"
        real = self.root / "profiles-real.toml"
        profile.rename(real)
        os.symlink(real, profile)
        msg = self.assertComposeError()
        self.assertIn("symlink", msg.lower())
        self.assertIn("padrao.toml", msg)

    def test_malformed_pack_toml_fails_with_path(self) -> None:
        self.write(self.version_dir / "pack.toml", "name = [\n")
        msg = self.assertComposeError()
        self.assertIn("pack.toml", msg)
        self.assertIn("inválido", msg.lower())


class ValidateAllTests(ComposeTestCase):
    def test_core_alone_and_single_module_compose(self) -> None:
        self.make_module(
            "performance",
            {"mods/sodium.pw.toml": mod_toml(name="Sodium", filename="sodium.jar", mod_id="sodium")},
        )
        core = compose.compose_modules(self.version_dir, [])
        self.assertEqual(list(core), ["mods/fabric-api.pw.toml"])
        only = compose.compose_modules(self.version_dir, ["performance"])
        self.assertEqual(list(only), ["mods/fabric-api.pw.toml", "mods/sodium.pw.toml"])

    def test_validate_all_checks_core_modules_and_profiles(self) -> None:
        self.make_module(
            "performance",
            {"mods/sodium.pw.toml": mod_toml(name="Sodium", filename="sodium.jar", mod_id="sodium")},
        )
        checks = compose.validate_all(self.root)
        self.assertIn("26.4.1/core", checks)
        self.assertIn("26.4.1/core+performance", checks)
        self.assertIn("26.4.1/profile:padrao", checks)

    def test_validate_all_covers_every_version(self) -> None:
        other = self.make_version("1.21.11", modules=["performance"], fabric="0.16.10")
        self.write(
            other / "modules" / "performance" / "mods" / "sodium.pw.toml",
            mod_toml(name="Sodium", filename="sodium-1.21.jar", mod_id="sodium"),
        )
        checks = compose.validate_all(self.root)
        self.assertIn("26.4.1/core", checks)
        self.assertIn("26.4.1/profile:padrao", checks)
        self.assertIn("1.21.11/core", checks)
        self.assertIn("1.21.11/core+performance", checks)
        self.assertIn("1.21.11/profile:padrao", checks)

    def test_validate_all_catches_broken_module_in_later_version(self) -> None:
        other = self.make_version("26.5.0", fabric="0.16.10")
        self.write(
            other / "modules" / "qol" / "mods" / "bad.pw.toml",
            mod_toml(url="http://cdn.modrinth.com/data/abc/x.jar"),
        )
        with self.assertRaises(compose.ComposeError) as ctx:
            compose.validate_all(self.root)
        self.assertIn("26.5.0", str(ctx.exception))
        self.assertIn("https", str(ctx.exception).lower())

    def test_validate_all_catches_broken_module_outside_profile(self) -> None:
        self.make_module(
            "broken",
            {"mods/bad.pw.toml": mod_toml(url="http://cdn.modrinth.com/data/abc/x.jar")},
        )
        self.write_profile([])  # módulo fora do perfil também tem de ser validado
        with self.assertRaises(compose.ComposeError) as ctx:
            compose.validate_all(self.root)
        self.assertIn("broken", str(ctx.exception))
        self.assertIn("https", str(ctx.exception).lower())


class OutDirTests(ComposeTestCase):
    def test_accepts_site_dir_absent_empty_or_marked(self) -> None:
        site = self.root / "_site"
        self.assertEqual(compose.check_out_dir(self.root, site), site.resolve())
        site.mkdir()
        self.assertEqual(compose.check_out_dir(self.root, site), site.resolve())
        (site / compose.OUT_MARKER).write_text("gerado\n", encoding="utf-8")
        (site / "v").mkdir()
        self.assertEqual(compose.check_out_dir(self.root, site), site.resolve())

    def test_rejects_other_paths(self) -> None:
        (self.root / "project").mkdir()
        (self.root / "README.md").write_text("x\n", encoding="utf-8")
        (self.root / "_site").mkdir()
        bads = [
            self.root / "versions",
            self.root / "project",
            self.root / ".git",
            self.root / "README.md",
            self.root / "_site" / "v",
            self.root.parent / "_site",
        ]
        for bad in bads:
            with self.subTest(path=bad):
                with self.assertRaises(compose.ComposeError):
                    compose.check_out_dir(self.root, bad)

    def test_rejects_existing_site_without_marker(self) -> None:
        site = self.root / "_site"
        site.mkdir()
        (site / "x.txt").write_text("x\n", encoding="utf-8")
        with self.assertRaises(compose.ComposeError) as ctx:
            compose.check_out_dir(self.root, site)
        self.assertIn(compose.OUT_MARKER, str(ctx.exception))

    def test_rejects_symlink_site(self) -> None:
        target = self.root / "real"
        target.mkdir()
        os.symlink(target, self.root / "_site")
        with self.assertRaises(compose.ComposeError):
            compose.check_out_dir(self.root, self.root / "_site")


FAKE_PACKWIZ = """#!/usr/bin/env python3
import hashlib
import pathlib
import sys

MODE = "ok"
root = pathlib.Path.cwd()
if sys.argv[1:] != ["refresh"]:
    print("argumentos inesperados", file=sys.stderr)
    sys.exit(64)
entries = []
for p in sorted(root.rglob("*")):
    if not p.is_file():
        continue
    rel = p.relative_to(root).as_posix()
    if rel in {"pack.toml", "index.toml"}:
        continue
    entries.append((rel, hashlib.sha256(p.read_bytes()).hexdigest()))
lines = ['hash-format = "sha256"', ""]
for rel, digest in entries:
    if MODE == "missing_file" and rel.endswith(".pw.toml"):
        continue
    if MODE == "wrong_file_hash" and rel.endswith(".jar"):
        digest = "0" * 64
    if MODE == "missing_file_hash" and rel.endswith(".jar"):
        lines += ["[[files]]", f'file = "{rel}"', ""]
        continue
    lines += ["[[files]]", f'file = "{rel}"', f'hash = "{digest}"']
    if MODE == "bad_file_format" and rel.endswith(".jar"):
        lines.append('hash-format = "sha1"')
    if rel.endswith(".pw.toml") and MODE != "no_metafile":
        lines.append("metafile = true")
    if MODE == "duplicate_file" and rel.endswith(".jar"):
        lines += ["[[files]]", f'file = "{rel}"', f'hash = "{digest}"']
    lines.append("")
if MODE == "extra_file":
    lines += ["[[files]]", 'file = "mods/extra.pw.toml"', 'hash = "' + "0" * 64 + '"', "metafile = true", ""]
index_path = root / "index.toml"
index_path.write_text("\\n".join(lines), encoding="utf-8")
if MODE == "no_index_section":
    sys.exit(0)
pack_path = root / "pack.toml"
text = pack_path.read_text(encoding="utf-8")
index_hash = hashlib.sha256(index_path.read_bytes()).hexdigest()
if MODE == "wrong_hash":
    index_hash = "0" * 64
pack_path.write_text(
    text + '\\n[index]\\nfile = "index.toml"\\nhash-format = "sha256"\\nhash = "' + index_hash + '"\\n',
    encoding="utf-8",
)
"""


class BuildTestBase(ComposeTestCase):
    def setUp(self) -> None:
        super().setUp()
        self.write(self.version_dir / "core" / "config" / "base.toml", "x = 1\n")
        self.make_module(
            "performance",
            {"mods/sodium.pw.toml": mod_toml(name="Sodium", filename="sodium.jar", mod_id="sodium")},
        )
        self.write_profile(["performance"])

    def make_fake_packwiz(
        self,
        body: str = FAKE_PACKWIZ,
        name: str = "fake-packwiz",
        mode: str = "ok",
        log: Path | None = None,
    ) -> Path:
        script = body.replace('MODE = "ok"', f"MODE = {mode!r}")
        if log is not None:
            log_line = (
                f"with open({str(log)!r}, 'a', encoding='utf-8') as log_fh:\n"
                "    files = ','.join(sorted(p.relative_to(root).as_posix() for p in root.rglob('*') if p.is_file()))\n"
                "    log_fh.write(str(root) + '\\t' + files + '\\n')"
            )
            script = script.replace(
                "root = pathlib.Path.cwd()",
                "root = pathlib.Path.cwd()\n" + log_line,
                1,
            )
        path = self.root / "bin" / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(script, encoding="utf-8")
        path.chmod(0o755)
        return path

    def run_in_root(self, func):
        old = os.getcwd()
        os.chdir(self.root)
        try:
            return func()
        finally:
            os.chdir(old)

class BuildTests(BuildTestBase):
    def test_build_profile_accepts_relative_packwiz_path(self) -> None:
        self.make_fake_packwiz()

        def go() -> Path:
            return compose.build_profile(
                self.version_dir, "padrao", self.root / "_site" / "out", "./bin/fake-packwiz"
            )

        out = self.run_in_root(go)
        self.assertTrue((out / "index.toml").is_file())
        self.assertTrue((out / "mods" / "sodium.pw.toml").is_file())

    def test_build_profile_requires_empty_output(self) -> None:
        fake = self.make_fake_packwiz()
        out = self.root / "out"
        out.mkdir()
        (out / "x").write_text("x", encoding="utf-8")
        with self.assertRaises(compose.ComposeError) as ctx:
            compose.build_profile(self.version_dir, "padrao", out, str(fake))
        self.assertIn("não está vazio", str(ctx.exception))

    def test_build_profile_gets_clear_error_when_packwiz_missing(self) -> None:
        with self.assertRaises(compose.ComposeError) as ctx:
            compose.build_profile(self.version_dir, "padrao", self.root / "out", "/nao/existe/packwiz")
        self.assertIn("packwiz", str(ctx.exception))

    def test_build_profile_gets_clear_error_when_packwiz_fails(self) -> None:
        fake = self.make_fake_packwiz('#!/bin/sh\necho "boom" >&2\nexit 3\n', "packwiz-fail")
        with self.assertRaises(compose.ComposeError) as ctx:
            compose.build_profile(self.version_dir, "padrao", self.root / "out", str(fake))
        self.assertIn("falhou", str(ctx.exception))
        self.assertIn("código 3", str(ctx.exception))
        self.assertIn("boom", str(ctx.exception))

    def test_build_profile_rejects_fake_packwiz_that_does_not_write_index(self) -> None:
        fake = self.make_fake_packwiz("#!/bin/sh\nexit 0\n", "packwiz-noop")
        with self.assertRaises(compose.ComposeError) as ctx:
            compose.build_profile(self.version_dir, "padrao", self.root / "out", str(fake))
        self.assertIn("index.toml", str(ctx.exception))

    def test_build_profile_rejects_bad_generated_pack(self) -> None:
        cases = [
            ("missing_file", "faltam"),
            ("extra_file", "sobram"),
            ("no_metafile", "metafile"),
            ("no_index_section", "pack.toml"),
            ("wrong_hash", "hash"),
        ]
        for mode, expected in cases:
            with self.subTest(mode=mode):
                fake = self.make_fake_packwiz(mode=mode, name=f"packwiz-{mode}")
                out = self.root / f"out-{mode}"
                with self.assertRaises(compose.ComposeError) as ctx:
                    compose.build_profile(self.version_dir, "padrao", out, str(fake))
                self.assertIn(expected.lower(), str(ctx.exception).lower())

    def test_build_all_builds_matrix_and_profiles_and_replaces_old_site(self) -> None:
        log = self.root / "calls.log"
        fake = self.make_fake_packwiz(log=log)
        self.write_profile([])  # core sozinho também precisa montar
        first = compose.build_all(self.root, str(fake), self.root / "_site")
        self.assertEqual(list(first), [self.root.resolve() / "_site" / "v" / "26.4.1" / "padrao"])
        self.assertTrue((self.root / "_site" / "v" / "26.4.1" / "padrao" / "index.toml").is_file())
        self.assertTrue((self.root / "_site" / compose.OUT_MARKER).is_file())
        by_name: dict[str, list[set[str]]] = {}
        for line in log.read_text(encoding="utf-8").splitlines():
            root_text, files_text = line.split("\t", 1)
            files = set(files_text.split(",")) if files_text else set()
            by_name.setdefault(Path(root_text).name, []).append(files)
        self.assertTrue(by_name["core"])
        self.assertTrue(all("mods/sodium.pw.toml" not in files for files in by_name["core"]))
        self.assertTrue(by_name["core-performance"])
        self.assertTrue(
            all("mods/sodium.pw.toml" in files for files in by_name["core-performance"])
        )
        self.assertTrue(by_name["padrao"])
        self.assertTrue(all("mods/sodium.pw.toml" not in files for files in by_name["padrao"]))
        second = compose.build_all(self.root, str(fake), self.root / "_site")
        self.assertEqual(first, second)

    def test_build_all_publishes_each_version_separately(self) -> None:
        fake = self.make_fake_packwiz()
        other = self.make_version("1.21.11", modules=["performance", "qol"], fabric="0.16.10")
        self.write(
            other / "modules" / "performance" / "mods" / "sodium.pw.toml",
            mod_toml(name="Sodium", filename="sodium-1.21.jar", mod_id="sodium"),
        )
        self.write(
            other / "modules" / "qol" / "mods" / "jade.pw.toml",
            mod_toml(name="Jade", filename="jade-1.21.jar", mod_id="jade"),
        )
        self.write(other / "core" / "config" / "base.toml", "y = 2\n")
        built = compose.build_all(self.root, str(fake), self.root / "_site")
        base = self.root.resolve() / "_site" / "v"
        self.assertEqual(
            list(built),
            [base / "1.21.11" / "padrao", base / "26.4.1" / "padrao"],
        )
        v1 = base / "26.4.1" / "padrao"
        v2 = base / "1.21.11" / "padrao"
        self.assertIn('minecraft = "26.4.1"', (v1 / "pack.toml").read_text(encoding="utf-8"))
        self.assertIn('minecraft = "1.21.11"', (v2 / "pack.toml").read_text(encoding="utf-8"))
        v1_mod = (v1 / "mods" / "sodium.pw.toml").read_text(encoding="utf-8")
        v2_mod = (v2 / "mods" / "sodium.pw.toml").read_text(encoding="utf-8")
        self.assertIn('filename = "sodium.jar"', v1_mod)
        self.assertNotIn("sodium-1.21.jar", v1_mod)
        self.assertIn('filename = "sodium-1.21.jar"', v2_mod)
        self.assertFalse((v1 / "mods" / "jade.pw.toml").exists())
        self.assertTrue((v2 / "mods" / "jade.pw.toml").is_file())
        self.assertEqual((v1 / "config" / "base.toml").read_text(encoding="utf-8"), "x = 1\n")
        self.assertEqual((v2 / "config" / "base.toml").read_text(encoding="utf-8"), "y = 2\n")

    def test_build_all_cleans_staging_and_keeps_old_site_when_profile_fails(self) -> None:
        good = self.make_fake_packwiz(name="packwiz-good")
        compose.build_all(self.root, str(good), self.root / "_site")
        old_index = (
            self.root / "_site" / "v" / "26.4.1" / "padrao" / "index.toml"
        ).read_text(encoding="utf-8")
        fail_script = FAKE_PACKWIZ.replace(
            "root = pathlib.Path.cwd()",
            'root = pathlib.Path.cwd()\nif root.name == "padrao":\n    sys.exit(5)',
            1,
        )
        bad = self.make_fake_packwiz(body=fail_script, name="packwiz-fails-profile")
        with self.assertRaises(compose.ComposeError) as ctx:
            compose.build_all(self.root, str(bad), self.root / "_site")
        self.assertIn("código 5", str(ctx.exception))
        now_index = (
            self.root / "_site" / "v" / "26.4.1" / "padrao" / "index.toml"
        ).read_text(encoding="utf-8")
        self.assertEqual(now_index, old_index)
        self.assertEqual(list(self.root.glob(".oficina-site-*")), [])

    def test_build_all_keeps_old_site_when_validation_fails(self) -> None:
        fake = self.make_fake_packwiz()
        compose.build_all(self.root, str(fake), self.root / "_site")
        old_index = (self.root / "_site" / "v" / "26.4.1" / "padrao" / "index.toml").read_text(encoding="utf-8")
        self.make_module(
            "broken",
            {"mods/bad.pw.toml": mod_toml(url="http://cdn.modrinth.com/data/abc/x.jar")},
        )
        with self.assertRaises(compose.ComposeError):
            compose.build_all(self.root, str(fake), self.root / "_site")
        now = (self.root / "_site" / "v" / "26.4.1" / "padrao" / "index.toml").read_text(encoding="utf-8")
        self.assertEqual(now, old_index)

    def test_main_returns_2_on_error_with_stderr_message(self) -> None:
        fake = self.make_fake_packwiz()
        stderr = io.StringIO()
        with contextlib.redirect_stderr(stderr):
            code = compose.main(
                ["build-all", "--packwiz", str(fake), "--out", str(self.root / "project")],
                repo_root=self.root,
            )
        self.assertEqual(code, 2)
        self.assertIn("erro:", stderr.getvalue())
        self.assertIn("_site", stderr.getvalue())

    def test_main_returns_0_on_success(self) -> None:
        fake = self.make_fake_packwiz()
        stdout = io.StringIO()
        with contextlib.redirect_stdout(stdout):
            code = compose.main(
                ["build-all", "--packwiz", str(fake), "--out", str(self.root / "_site")],
                repo_root=self.root,
            )
        self.assertEqual(code, 0)
        self.assertIn("_site", stdout.getvalue())


class OwnModJarTests(BuildTestBase):
    def make_own_mod(
        self, mod_id: str, mc_version: str = "26.4.1", version: str = "0.1.0"
    ) -> Path:
        mod_dir = self.root / "mods" / mod_id
        self.write(
            mod_dir / "gradle.properties",
            f"minecraft_version={mc_version}\nmod_version={version}\n",
        )
        return mod_dir

    def make_jar(
        self,
        path: Path,
        mod_id: str = "checkpoint",
        version: str = "0.1.0",
        metadata: dict | None = None,
        raw_metadata: str | None = None,
    ) -> Path:
        path.parent.mkdir(parents=True, exist_ok=True)
        with zipfile.ZipFile(path, "w") as zf:
            if raw_metadata is not None:
                zf.writestr("fabric.mod.json", raw_metadata)
            else:
                meta = metadata if metadata is not None else {"id": mod_id, "version": version}
                zf.writestr("fabric.mod.json", json.dumps(meta))
        return path

    def test_build_all_injects_own_mod_jar_with_index_hash(self) -> None:
        self.make_own_mod("checkpoint")
        jar = self.make_jar(self.root / "build-jars" / "checkpoint-0.1.0.jar")
        log = self.root / "packwiz.log"
        fake = self.make_fake_packwiz(log=log)
        compose.build_all(self.root, str(fake), self.root / "_site", {"checkpoint": jar})
        dest = (
            self.root / "_site" / "v" / "26.4.1" / "padrao" / "mods" / "checkpoint-0.1.0.jar"
        )
        self.assertTrue(dest.is_file())
        self.assertEqual(dest.read_bytes(), jar.read_bytes())
        index = tomllib.loads(
            (self.root / "_site" / "v" / "26.4.1" / "padrao" / "index.toml").read_text(
                encoding="utf-8"
            )
        )
        entries = {entry["file"]: entry for entry in index["files"]}
        entry = entries["mods/checkpoint-0.1.0.jar"]
        self.assertFalse(entry.get("metafile", False))
        self.assertEqual(entry["hash"], hashlib.sha256(jar.read_bytes()).hexdigest())
        lines = [line for line in log.read_text(encoding="utf-8").splitlines() if line.strip()]
        self.assertEqual(len(lines), 3)
        for line in lines:
            files = line.split("\t", 1)[1].split(",")
            self.assertIn("mods/checkpoint-0.1.0.jar", files)

    def test_build_all_requires_jar_for_each_own_mod(self) -> None:
        self.make_own_mod("checkpoint")
        fake = self.make_fake_packwiz()
        with self.assertRaises(compose.ComposeError) as ctx:
            compose.build_all(self.root, str(fake), self.root / "_site", {})
        self.assertIn("checkpoint", str(ctx.exception))
        self.make_own_mod("simplebutbetter")
        jar = self.make_jar(self.root / "build-jars" / "checkpoint-0.1.0.jar")
        with self.assertRaises(compose.ComposeError) as ctx:
            compose.build_all(self.root, str(fake), self.root / "_site", {"checkpoint": jar})
        self.assertIn("simplebutbetter", str(ctx.exception))
        self.assertFalse((self.root / "_site").exists())

    def test_build_all_rejects_unknown_or_duplicate_jar_id(self) -> None:
        self.make_own_mod("checkpoint")
        jar = self.make_jar(self.root / "build-jars" / "checkpoint-0.1.0.jar")
        fake = self.make_fake_packwiz()
        with self.assertRaises(compose.ComposeError) as ctx:
            compose.build_all(
                self.root, str(fake), self.root / "_site", {"checkpoint": jar, "externo": jar}
            )
        self.assertIn("externo", str(ctx.exception))
        self.assertFalse((self.root / "_site").exists())
        stderr = io.StringIO()
        with contextlib.redirect_stderr(stderr):
            code = compose.main(
                [
                    "build-all",
                    "--packwiz",
                    str(fake),
                    "--out",
                    str(self.root / "_site_dup"),
                    "--mod-jar",
                    f"checkpoint={jar}",
                    "--mod-jar",
                    f"checkpoint={jar}",
                ],
                repo_root=self.root,
            )
        self.assertEqual(code, 2)
        self.assertIn("repetido", stderr.getvalue())

    def test_build_all_rejects_invalid_own_mod_jar(self) -> None:
        jars_dir = self.root / "jars"
        good = self.make_jar(jars_dir / "good" / "checkpoint-0.1.0.jar")
        self.assertEqual(
            compose.validate_own_mod_jar("checkpoint", good), "checkpoint-0.1.0.jar"
        )
        cases: list[tuple[str, Path, str]] = []

        cases.append(
            ("ausente", jars_dir / "ausente" / "checkpoint-0.1.0.jar", "não encontrado")
        )

        symlink = jars_dir / "symlink" / "checkpoint-0.1.0.jar"
        symlink.parent.mkdir(parents=True, exist_ok=True)
        os.symlink(good, symlink)
        cases.append(("symlink", symlink, "symlink"))

        directory = jars_dir / "pasta" / "checkpoint-0.1.0.jar"
        directory.mkdir(parents=True)
        cases.append(("pasta", directory, "regular"))

        text = jars_dir / "texto" / "checkpoint-0.1.0.jar"
        text.parent.mkdir(parents=True, exist_ok=True)
        text.write_text("não é zip", encoding="utf-8")
        cases.append(("texto", text, "zip"))

        no_meta = jars_dir / "sem-meta" / "checkpoint-0.1.0.jar"
        no_meta.parent.mkdir(parents=True, exist_ok=True)
        with zipfile.ZipFile(no_meta, "w") as zf:
            zf.writestr("outro.txt", "x")
        cases.append(("sem-fabric-mod", no_meta, "fabric.mod.json"))

        bad_json = jars_dir / "json" / "checkpoint-0.1.0.jar"
        self.make_jar(bad_json, raw_metadata="{")
        cases.append(("json-quebrado", bad_json, "fabric.mod.json"))

        wrong_id = jars_dir / "id" / "checkpoint-0.1.0.jar"
        self.make_jar(wrong_id, metadata={"id": "outro", "version": "0.1.0"})
        cases.append(("id-errado", wrong_id, "id"))

        wrong_name = jars_dir / "nome" / "checkpoint-9.9.9.jar"
        self.make_jar(wrong_name)
        cases.append(("nome-errado", wrong_name, "nome"))

        char_version = jars_dir / "barra" / "checkpoint-x.jar"
        self.make_jar(char_version, metadata={"id": "checkpoint", "version": "0.1/0"})
        cases.append(("versao-barra", char_version, "versão"))

        space_version = jars_dir / "espaco" / "checkpoint-x.jar"
        self.make_jar(space_version, metadata={"id": "checkpoint", "version": "0.1 0"})
        cases.append(("versao-espaco", space_version, "versão"))

        huge_meta = '{"id":"checkpoint","version":"0.1.0","x":"' + "a" * (
            compose.MAX_MOD_METADATA_BYTES + 10
        ) + '"}'
        huge = jars_dir / "grande" / "checkpoint-0.1.0.jar"
        self.make_jar(huge, raw_metadata=huge_meta)
        cases.append(("metadata-grande", huge, "grande demais"))

        errors: list[str] = []
        for label, path, expected in cases:
            with self.subTest(caso=label):
                try:
                    compose.validate_own_mod_jar("checkpoint", path)
                except compose.ComposeError as exc:
                    if expected.lower() not in str(exc).lower():
                        errors.append(f"{label}: mensagem sem {expected!r}: {exc}")
                else:
                    errors.append(f"{label}: aceitou {path}")
        self.assertEqual(errors, [])

    def test_own_mod_jar_collides_with_module_metadata_destination(self) -> None:
        self.make_own_mod("checkpoint")
        jar = self.make_jar(self.root / "build-jars" / "checkpoint-0.1.0.jar")
        self.make_module(
            "performance",
            {
                "mods/colide.pw.toml": mod_toml(
                    name="Colide", filename="CheckPoint-0.1.0.jar", mod_id="colide"
                )
            },
        )
        fake = self.make_fake_packwiz()
        with self.assertRaises(compose.ComposeError) as ctx:
            compose.build_all(self.root, str(fake), self.root / "_site", {"checkpoint": jar})
        msg = str(ctx.exception)
        self.assertIn("colis", msg.lower())
        self.assertIn("checkpoint-0.1.0.jar", msg.lower())

    def test_own_mod_jar_only_in_matching_minecraft_version(self) -> None:
        self.make_own_mod("checkpoint", mc_version="26.4.1")
        jar = self.make_jar(self.root / "build-jars" / "checkpoint-0.1.0.jar")
        self.make_version("26.5.0")
        fake = self.make_fake_packwiz()
        compose.build_all(self.root, str(fake), self.root / "_site", {"checkpoint": jar})
        self.assertTrue(
            (
                self.root
                / "_site"
                / "v"
                / "26.4.1"
                / "padrao"
                / "mods"
                / "checkpoint-0.1.0.jar"
            ).is_file()
        )
        self.assertFalse(
            (
                self.root
                / "_site"
                / "v"
                / "26.5.0"
                / "padrao"
                / "mods"
                / "checkpoint-0.1.0.jar"
            ).exists()
        )
        index = tomllib.loads(
            (self.root / "_site" / "v" / "26.5.0" / "padrao" / "index.toml").read_text(
                encoding="utf-8"
            )
        )
        self.assertNotIn(
            "mods/checkpoint-0.1.0.jar", {entry["file"] for entry in index["files"]}
        )

    def test_own_mod_jar_target_without_version_fails(self) -> None:
        self.make_own_mod("checkpoint", mc_version="26.3.0")
        jar = self.make_jar(self.root / "build-jars" / "checkpoint-0.1.0.jar")
        fake = self.make_fake_packwiz()
        with self.assertRaises(compose.ComposeError) as ctx:
            compose.build_all(self.root, str(fake), self.root / "_site", {"checkpoint": jar})
        msg = str(ctx.exception)
        self.assertIn("checkpoint", msg)
        self.assertIn("26.3.0", msg)

    def test_main_accepts_mod_jar_and_rejects_bad_syntax(self) -> None:
        self.make_own_mod("checkpoint")
        jar = self.make_jar(self.root / "build-jars" / "checkpoint-0.1.0.jar")
        fake = self.make_fake_packwiz()
        stdout = io.StringIO()
        with contextlib.redirect_stdout(stdout):
            code = compose.main(
                [
                    "build-all",
                    "--packwiz",
                    str(fake),
                    "--out",
                    str(self.root / "_site"),
                    "--mod-jar",
                    f"checkpoint={jar}",
                ],
                repo_root=self.root,
            )
        self.assertEqual(code, 0)
        self.assertTrue(
            (
                self.root
                / "_site"
                / "v"
                / "26.4.1"
                / "padrao"
                / "mods"
                / "checkpoint-0.1.0.jar"
            ).is_file()
        )
        bads = [
            ("sem-igual", ["--mod-jar", "checkpoint"]),
            ("id-vazio", ["--mod-jar", f"={jar}"]),
            ("caminho-vazio", ["--mod-jar", "checkpoint="]),
            (
                "id-repetido",
                ["--mod-jar", f"checkpoint={jar}", "--mod-jar", f"checkpoint={jar}"],
            ),
        ]
        for index, (label, extra) in enumerate(bads):
            with self.subTest(caso=label):
                out = self.root / f"_site_bad_{index}"
                stderr = io.StringIO()
                with contextlib.redirect_stderr(stderr):
                    code = compose.main(
                        [
                            "build-all",
                            "--packwiz",
                            str(fake),
                            "--out",
                            str(out),
                            *extra,
                        ],
                        repo_root=self.root,
                    )
                self.assertEqual(code, 2)
                self.assertIn("erro:", stderr.getvalue())
                self.assertFalse(out.exists())

    def test_verify_built_pack_rejects_wrong_file_hash(self) -> None:
        self.make_own_mod("checkpoint")
        jar = self.make_jar(self.root / "build-jars" / "checkpoint-0.1.0.jar")
        fake = self.make_fake_packwiz(mode="wrong_file_hash")
        with self.assertRaises(compose.ComposeError) as ctx:
            compose.build_all(self.root, str(fake), self.root / "_site", {"checkpoint": jar})
        msg = str(ctx.exception)
        self.assertIn("checkpoint-0.1.0.jar", msg)
        self.assertIn("hash", msg.lower())

    def assertBuildFailsMode(self, mode: str, expected: list[str]) -> None:
        self.make_own_mod("checkpoint")
        jar = self.make_jar(self.root / "build-jars" / "checkpoint-0.1.0.jar")
        fake = self.make_fake_packwiz(mode=mode)
        with self.assertRaises(compose.ComposeError) as ctx:
            compose.build_all(self.root, str(fake), self.root / "_site", {"checkpoint": jar})
        msg = str(ctx.exception).lower()
        for item in expected:
            self.assertIn(item.lower(), msg)

    def test_verify_built_pack_rejects_duplicate_file(self) -> None:
        self.assertBuildFailsMode("duplicate_file", ["duplicada", "checkpoint-0.1.0.jar"])

    def test_verify_built_pack_rejects_bad_file_format(self) -> None:
        self.assertBuildFailsMode("bad_file_format", ["hash-format", "checkpoint-0.1.0.jar"])

    def test_verify_built_pack_rejects_missing_file_hash(self) -> None:
        self.assertBuildFailsMode("missing_file_hash", ["hash", "checkpoint-0.1.0.jar"])

    def test_own_mod_jar_rejects_unsupported_compression(self) -> None:
        path = self.root / "jars" / "checkpoint-0.1.0.jar"
        path.parent.mkdir(parents=True)
        with zipfile.ZipFile(path, "w", compression=zipfile.ZIP_STORED) as zf:
            zf.writestr(
                "fabric.mod.json",
                json.dumps({"id": "checkpoint", "version": "0.1.0"}),
            )
        raw = bytearray(path.read_bytes())
        local = raw.find(b"PK\x03\x04")
        central = raw.find(b"PK\x01\x02")
        self.assertNotEqual(local, -1)
        self.assertNotEqual(central, -1)
        raw[local + 8 : local + 10] = (99).to_bytes(2, "little")
        raw[central + 10 : central + 12] = (99).to_bytes(2, "little")
        path.write_bytes(bytes(raw))
        with self.assertRaises(compose.ComposeError) as ctx:
            compose.validate_own_mod_jar("checkpoint", path)
        self.assertIn("zip", str(ctx.exception).lower())

    def test_own_mod_mods_dir_symlink_broken_fails(self) -> None:
        os.symlink(self.root / "alvo-inexistente", self.root / "mods")
        fake = self.make_fake_packwiz()
        with self.assertRaises(compose.ComposeError) as ctx:
            compose.build_all(self.root, str(fake), self.root / "_site")
        self.assertIn("symlink", str(ctx.exception).lower())
        self.assertFalse((self.root / "_site").exists())

    def test_own_mod_gradle_properties_invalid_fails(self) -> None:
        mod_dir = self.root / "mods" / "checkpoint"
        mod_dir.mkdir(parents=True)
        target = self.root / "fora.properties"
        self.write(target, "minecraft_version=26.4.1\nmod_version=0.1.0\n")
        os.symlink(target, mod_dir / "gradle.properties")
        jar = self.make_jar(self.root / "build-jars" / "checkpoint-0.1.0.jar")
        fake = self.make_fake_packwiz()
        with self.assertRaises(compose.ComposeError) as ctx:
            compose.build_all(
                self.root, str(fake), self.root / "_site", {"checkpoint": jar}
            )
        msg = str(ctx.exception)
        self.assertIn("symlink", msg.lower())
        self.assertIn("gradle.properties", msg)
        (mod_dir / "gradle.properties").unlink()
        (mod_dir / "gradle.properties").mkdir()
        with self.assertRaises(compose.ComposeError) as ctx:
            compose.build_all(
                self.root, str(fake), self.root / "_site", {"checkpoint": jar}
            )
        self.assertIn("regular", str(ctx.exception).lower())
        (mod_dir / "gradle.properties").rmdir()
        cases = [
            ("ausente", "minecraft_version=26.4.1\n", "mod_version"),
            ("duplicado", "minecraft_version=26.4.1\nmod_version=0.1.0\nmod_version=0.2.0\n", "duplicado"),
            ("vazio", "minecraft_version=26.4.1\nmod_version=\n", "mod_version"),
            ("alvo-ausente", "mod_version=0.1.0\n", "minecraft_version"),
        ]
        errors: list[str] = []
        for label, text, expected in cases:
            with self.subTest(caso=label):
                (mod_dir / "gradle.properties").write_text(text, encoding="utf-8")
                try:
                    compose.build_all(
                        self.root, str(fake), self.root / "_site", {"checkpoint": jar}
                    )
                except compose.ComposeError as exc:
                    if expected not in str(exc):
                        errors.append(f"{label}: mensagem sem {expected!r}: {exc}")
                else:
                    errors.append(f"{label}: aceitou")
        self.assertEqual(errors, [])

    def test_own_mod_jar_version_must_match_gradle_properties(self) -> None:
        self.make_own_mod("checkpoint", version="0.2.0")
        jar = self.make_jar(self.root / "build-jars" / "checkpoint-0.1.0.jar")
        fake = self.make_fake_packwiz()
        with self.assertRaises(compose.ComposeError) as ctx:
            compose.build_all(
                self.root, str(fake), self.root / "_site", {"checkpoint": jar}
            )
        msg = str(ctx.exception)
        self.assertIn("versão", msg)
        self.assertIn("mod_version", msg)
        self.assertFalse((self.root / "_site").exists())

    def test_own_mod_jars_colliding_destination_fails(self) -> None:
        self.make_own_mod("a", version="b-1.0.0")
        self.make_own_mod("a-b", version="1.0.0")
        jar_a = self.make_jar(
            self.root / "build-jars" / "a" / "a-b-1.0.0.jar",
            mod_id="a",
            version="b-1.0.0",
        )
        jar_ab = self.make_jar(
            self.root / "build-jars" / "a-b" / "a-b-1.0.0.jar",
            mod_id="a-b",
            version="1.0.0",
        )
        fake = self.make_fake_packwiz()
        with self.assertRaises(compose.ComposeError) as ctx:
            compose.build_all(
                self.root,
                str(fake),
                self.root / "_site",
                {"a": jar_a, "a-b": jar_ab},
            )
        msg = str(ctx.exception)
        self.assertIn("colis", msg.lower())
        self.assertIn("a-b-1.0.0.jar", msg)

    def test_own_mod_jar_rejects_duplicate_metadata_and_limits(self) -> None:
        jars = self.root / "jars"
        payload = json.dumps({"id": "checkpoint", "version": "0.1.0"})
        errors: list[str] = []
        duplicate = jars / "dup" / "checkpoint-0.1.0.jar"
        duplicate.parent.mkdir(parents=True)
        with zipfile.ZipFile(duplicate, "w") as zf:
            zf.writestr("fabric.mod.json", payload)
            zf.writestr("fabric.mod.json", payload)
        try:
            compose.validate_own_mod_jar("checkpoint", duplicate)
        except compose.ComposeError as exc:
            if "exatamente um" not in str(exc):
                errors.append(f"duplicado: mensagem: {exc}")
        else:
            errors.append("duplicado: aceitou")
        big = jars / "grande" / "checkpoint-0.1.0.jar"
        big.parent.mkdir(parents=True)
        with big.open("wb") as fh:
            fh.truncate(compose.MAX_MOD_JAR_BYTES + 1)
        try:
            compose.validate_own_mod_jar("checkpoint", big)
        except compose.ComposeError as exc:
            if "grande demais" not in str(exc):
                errors.append(f"grande: mensagem: {exc}")
        else:
            errors.append("grande: aceitou")
        many = jars / "muitas" / "checkpoint-0.1.0.jar"
        many.parent.mkdir(parents=True)
        with zipfile.ZipFile(many, "w") as zf:
            zf.writestr("fabric.mod.json", payload)
            for index in range(compose.MAX_MOD_JAR_ENTRIES):
                zf.writestr(f"f{index}.txt", b"")
        try:
            compose.validate_own_mod_jar("checkpoint", many)
        except compose.ComposeError as exc:
            if "entradas demais" not in str(exc):
                errors.append(f"muitas: mensagem: {exc}")
        else:
            errors.append("muitas: aceitou")
        self.assertEqual(errors, [])

    def test_validate_all_with_mod_jars_checks_and_requires(self) -> None:
        self.make_own_mod("checkpoint")
        jar = self.make_jar(self.root / "build-jars" / "checkpoint-0.1.0.jar")
        checks = compose.validate_all(self.root, {"checkpoint": jar})
        self.assertIn("26.4.1/profile:padrao", checks)
        with self.assertRaises(compose.ComposeError) as ctx:
            compose.validate_all(self.root)
        self.assertIn("checkpoint", str(ctx.exception))


if __name__ == "__main__":
    unittest.main()
