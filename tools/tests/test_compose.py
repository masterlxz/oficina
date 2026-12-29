from __future__ import annotations

import os
import sys
import tempfile
import unittest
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
        self.make_module("performance", {"mods/sodium.pw.toml": mod_toml(name="Sodium", filename="sodium.jar")})
        self.make_module("qol", {"mods/jade.pw.toml": mod_toml(name="Jade", filename="jade.jar")})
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
        self.write(wrong / "pack.toml", PACK_TOML.replace('minecraft = "26.4.1"', 'minecraft = "26.5.0"'))
        self.write(wrong / "profiles" / "padrao.toml", "modules = []\n")
        self.write(
            wrong / "core" / "mods" / "fabric-api.pw.toml",
            mod_toml(name="Fabric API", filename="fabric-api.jar"),
        )
        # pack.toml velho ainda diz 26.4.1: tem de recusar
        self.write(wrong / "pack.toml", PACK_TOML)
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
        os.symlink(outside, module_dir / "config" / "link.txt") if (module_dir / "config").exists() else None
        (module_dir / "config").mkdir(exist_ok=True)
        link = module_dir / "config" / "link.txt"
        if not link.is_symlink():
            os.symlink(outside, link)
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
            {"mods/a.pw.toml": mod_toml(name="A", filename="igual.jar")},
        )
        self.make_module(
            "qol",
            {"mods/b.pw.toml": mod_toml(name="B", filename="igual.jar")},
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


if __name__ == "__main__":
    unittest.main()
