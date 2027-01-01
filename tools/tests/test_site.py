from __future__ import annotations

import importlib.util
import json
import os
import re
import shutil
import subprocess
import sys
import tempfile
import unittest
from html.parser import HTMLParser
from pathlib import Path

TOOLS_DIR = Path(__file__).resolve().parents[1]
_SITE_SPEC = importlib.util.spec_from_file_location("oficina_site", TOOLS_DIR / "site.py")
site = importlib.util.module_from_spec(_SITE_SPEC)
sys.modules["oficina_site"] = site
_SITE_SPEC.loader.exec_module(site)

VERSION = "26.4.1"
BASE_URL = "https://masterlxz.github.io/oficina/"
DIGEST = "a" * 128


def mod_toml(
    *,
    name: str,
    filename: str,
    mod_id: str,
    version_id: str,
    side: str = "client",
    url: str | None = None,
) -> str:
    if url is None:
        url = f"https://cdn.modrinth.com/data/{mod_id}/versions/{version_id}/{filename}"
    return f"""name = "{name}"
filename = "{filename}"
side = "{side}"

[download]
hash-format = "sha512"
hash = "{DIGEST}"
url = "{url}"

[update]
[update.modrinth]
mod-id = "{mod_id}"
version = "{version_id}"
"""


class LinkCollector(HTMLParser):
    def __init__(self) -> None:
        super().__init__()
        self.links: list[str] = []

    def handle_starttag(self, tag: str, attrs: list[tuple[str, str | None]]) -> None:
        for key, value in attrs:
            if key in {"href", "src"} and value:
                self.links.append(value)


class SiteTestCase(unittest.TestCase):
    def setUp(self) -> None:
        self._tmp = tempfile.TemporaryDirectory()
        self.root = Path(self._tmp.name)
        self.site_root = self.root / "_site"
        self.assets = self.root / "site"
        self.write(
            self.assets / "config.toml",
            f'base_url = "{BASE_URL}"\n'
            'repo_url = "https://github.com/masterlxz/oficina"\n'
            f'default_version = "{VERSION}"\n'
            'default_profile = "padrao"\n'
            'modrinth_modpack = "vanilla-but-better"\n'
            'modrinth_checkpoint = "oficina-checkpoint"\n'
            'modrinth_simplebutbetter = "simplebutbetter"\n',
        )
        self.write(self.assets / "style.css", "body { color: #e9e5da; }\n")
        self.write(self.assets / "logo.svg", "<svg xmlns='http://www.w3.org/2000/svg'></svg>\n")
        self.make_repo()
        self.make_site()

    def tearDown(self) -> None:
        self._tmp.cleanup()

    @staticmethod
    def write(path: Path, text: str) -> None:
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(text, encoding="utf-8")

    def make_repo(self) -> None:
        version_dir = self.root / "versions" / VERSION
        self.write(
            version_dir / "pack.toml",
            """name = "Vanilla But Better"
author = "masterlxz"
version = "1.0.0"
description = "Modpack modular pessoal."
pack-format = "packwiz:1.1.0"

[versions]
minecraft = "26.4.1"
fabric = "0.20.1"
""",
        )
        self.write(version_dir / "profiles" / "padrao.toml", 'modules = ["performance", "visual"]\n')
        self.write(
            version_dir / "core" / "mods" / "fabric-api.pw.toml",
            mod_toml(
                name="Fabric API",
                filename="fabric-api.jar",
                mod_id="fabric-api",
                version_id="v1",
                side="both",
            ),
        )
        self.write(
            version_dir / "modules" / "performance" / "mods" / "lithium.pw.toml",
            mod_toml(
                name="Lithium",
                filename="lithium.jar",
                mod_id="lithium",
                version_id="v2",
            ),
        )
        self.write(
            version_dir / "modules" / "visual" / "mods" / "iris.pw.toml",
            mod_toml(name="Iris", filename="iris.jar", mod_id="iris", version_id="v3"),
        )
        self.write(
            version_dir / "modules" / "visual" / "resourcepacks" / "faithful.pw.toml",
            mod_toml(
                name="Faithful 64x",
                filename="faithful.zip",
                mod_id="faithful",
                version_id="v4",
            ),
        )
        self.write(
            version_dir / "modules" / "visual" / "shaderpacks" / "truelight.pw.toml",
            mod_toml(
                name="TrueLightFX Lite",
                filename="truelight.zip",
                mod_id="truelight",
                version_id="v5",
            ),
        )
        for mod_id, name, description in [
            ("checkpoint", "Oficina — Checkpoints", "Saves named checkpoints with Git."),
            ("simplebutbetter", "Oficina — SimpleButBetter", "Reroll trades before the first trade."),
        ]:
            self.write(
                self.root / "mods" / mod_id / "src" / "main" / "resources" / "fabric.mod.json",
                json.dumps({"name": name, "description": description}),
            )

    def make_site(self) -> None:
        profile = self.site_root / "v" / VERSION / "padrao"
        self.write(
            profile / "pack.toml",
            """name = "Vanilla But Better"
author = "masterlxz"
version = "1.0.0"
description = "Modpack modular pessoal."
pack-format = "packwiz:1.1.0"

[versions]
minecraft = "26.4.1"
fabric = "0.20.1"
""",
        )
        sources = self.root / "versions" / VERSION
        for rel, dest in [
            ("core/mods/fabric-api.pw.toml", "mods/fabric-api.pw.toml"),
            ("modules/performance/mods/lithium.pw.toml", "mods/lithium.pw.toml"),
            ("modules/visual/mods/iris.pw.toml", "mods/iris.pw.toml"),
            ("modules/visual/resourcepacks/faithful.pw.toml", "resourcepacks/faithful.pw.toml"),
            ("modules/visual/shaderpacks/truelight.pw.toml", "shaderpacks/truelight.pw.toml"),
        ]:
            dst = profile / dest
            if not dst.exists():
                dst.parent.mkdir(parents=True, exist_ok=True)
                dst.write_text((sources / rel).read_text(encoding="utf-8"), encoding="utf-8")
        (profile / "mods" / "checkpoint-0.1.0.jar").write_bytes(b"jar-checkpoint")
        (profile / "mods" / "simplebutbetter-0.1.0.jar").write_bytes(b"jar-sbb")

    def build(self) -> str:
        site.build_site(self.root, self.site_root)
        index = self.site_root / "index.html"
        self.assertTrue(index.is_file(), "index.html não foi gerado")
        return index.read_text(encoding="utf-8")

    def test_site_renders_all_sections_with_relative_links(self) -> None:
        html = self.build()

        for needle in [
            'id="modpack"',
            'id="mods"',
            'id="terceiros"',
            'id="packs"',
            'id="instalar"',
            "Oficina — Checkpoints",
            "Oficina — SimpleButBetter",
            "Saves named checkpoints with Git.",
            "Fabric API",
            "Lithium",
            "Iris",
            "Faithful 64x",
            "TrueLightFX Lite",
            "performance",
            "visual",
            "26.4.1",
            "0.20.1",
            "1.0.0",
            "v/26.4.1/padrao/mods/checkpoint-0.1.0.jar",
            "v/26.4.1/padrao/mods/simplebutbetter-0.1.0.jar",
            "https://modrinth.com/mod/lithium",
            "https://modrinth.com/mod/iris",
            "https://modrinth.com/resourcepack/faithful",
            "https://modrinth.com/shader/truelight",
            "https://modrinth.com/modpack/vanilla-but-better",
            "https://modrinth.com/mod/oficina-checkpoint",
            "https://modrinth.com/mod/simplebutbetter",
            BASE_URL + "v/26.4.1/padrao/pack.toml",
            "<title>Vanilla But Better — modpack modular para Minecraft</title>",
            "<h1>Vanilla But Better</h1>",
            '<meta name="description" content="Vanilla But Better: modpack modular',
            "<span>oficina</span>",
            "oficina é um projeto pessoal de",
        ]:
            self.assertIn(needle, html)
        self.assertTrue((self.site_root / "assets" / "style.css").is_file())
        self.assertTrue((self.site_root / "assets" / "logo.svg").is_file())

        collector = LinkCollector()
        collector.feed(html)
        local = []
        for link in collector.links:
            if link.startswith(("http://", "https://", "mailto:", "#")):
                continue
            self.assertFalse(link.startswith("/"), f"link absoluto quebra no Pages: {link}")
            target = link.split("#", 1)[0].split("?", 1)[0]
            if target:
                local.append(target)
                self.assertTrue((self.site_root / target).exists(), f"link local quebrado: {link}")
        self.assertIn("v/26.4.1/padrao/mods/checkpoint-0.1.0.jar", local)
        self.assertIn("assets/style.css", local)

    def test_site_is_deterministic(self) -> None:
        self.build()
        first = {
            path.relative_to(self.site_root).as_posix(): path.read_bytes()
            for path in sorted(self.site_root.rglob("*"))
            if path.is_file()
        }
        self.build()
        second = {
            path.relative_to(self.site_root).as_posix(): path.read_bytes()
            for path in sorted(self.site_root.rglob("*"))
            if path.is_file()
        }
        self.assertEqual(first, second)

    def test_site_escapes_names_and_descriptions(self) -> None:
        self.write(
            self.root / "mods" / "checkpoint" / "src" / "main" / "resources" / "fabric.mod.json",
            json.dumps({"name": "Oficina <b>Check</b>", "description": 'A <script>bad()</script> & "x"'}),
        )
        self.write(
            self.root / "versions" / VERSION / "modules" / "performance" / "mods" / "lithium.pw.toml",
            mod_toml(
                name="<i>Lithium</i>",
                filename="lithium.jar",
                mod_id="lithium",
                version_id="v2",
            ),
        )
        self.write(
            self.site_root / "v" / VERSION / "padrao" / "mods" / "lithium.pw.toml",
            (self.root / "versions" / VERSION / "modules" / "performance" / "mods" / "lithium.pw.toml")
            .read_text(encoding="utf-8"),
        )

        html = self.build()

        self.assertNotIn("<script>bad()</script>", html)
        self.assertNotIn("<i>Lithium</i>", html)
        self.assertIn("Oficina &lt;b&gt;Check&lt;/b&gt;", html)
        self.assertIn("&lt;i&gt;Lithium&lt;/i&gt;", html)

    def test_site_escapes_pack_name(self) -> None:
        pack_path = self.site_root / "v" / VERSION / "padrao" / "pack.toml"
        pack_path.write_text(
            pack_path.read_text(encoding="utf-8").replace(
                'name = "Vanilla But Better"', 'name = "Vanilla <b>But Better</b>"'
            ),
            encoding="utf-8",
        )

        html = self.build()

        self.assertNotIn("<b>But Better</b>", html)
        self.assertIn("<h1>Vanilla &lt;b&gt;But Better&lt;/b&gt;</h1>", html)
        self.assertIn('content="Vanilla &lt;b&gt;But Better&lt;/b&gt;: modpack modular', html)

    def test_site_fails_clear_when_own_mod_jar_is_missing(self) -> None:
        (self.site_root / "v" / VERSION / "padrao" / "mods" / "checkpoint-0.1.0.jar").unlink()

        with self.assertRaises(site.SiteError) as ctx:
            site.build_site(self.root, self.site_root)
        self.assertIn("checkpoint", str(ctx.exception))
        self.assertIn("jar", str(ctx.exception).lower())

    def test_site_fails_clear_when_modrinth_metadata_is_missing(self) -> None:
        bad = self.site_root / "v" / VERSION / "padrao" / "mods" / "lithium.pw.toml"
        bad.write_text(
            bad.read_text(encoding="utf-8").split("[update]", 1)[0],
            encoding="utf-8",
        )

        with self.assertRaises(site.SiteError) as ctx:
            site.build_site(self.root, self.site_root)
        self.assertIn("lithium.pw.toml", str(ctx.exception))

    def test_site_uses_configured_default_profile_and_version(self) -> None:
        other_version = "26.10.1"
        shutil.copytree(self.root / "versions" / VERSION, self.root / "versions" / other_version)
        self.write(self.root / "versions" / VERSION / "profiles" / "sem-shader.toml", 'modules = ["performance"]\n')
        self.write(self.root / "versions" / other_version / "profiles" / "sem-shader.toml", 'modules = ["performance"]\n')
        pack = """name = "oficina"
author = "masterlxz"
version = "1.0.0"
description = "Modpack modular pessoal."
pack-format = "packwiz:1.1.0"

[versions]
minecraft = "%s"
fabric = "0.20.1"
"""
        self.write(self.site_root / "v" / VERSION / "sem-shader" / "pack.toml", pack % VERSION)
        self.write(self.site_root / "v" / other_version / "padrao" / "pack.toml", pack % other_version)
        self.write(self.site_root / "v" / other_version / "sem-shader" / "pack.toml", pack % other_version)
        self.write(
            self.assets / "config.toml",
            f'base_url = "{BASE_URL}"\n'
            'repo_url = "https://github.com/masterlxz/oficina"\n'
            f'default_version = "{VERSION}"\n'
            'default_profile = "padrao"\n',
        )

        html = self.build()

        command = re.search(r'<pre class="command"><code>(.*?)</code></pre>', html)
        self.assertIsNotNone(command)
        self.assertIn("v/26.4.1/padrao/pack.toml", command.group(1))
        self.assertNotIn("26.10.1", command.group(1))
        self.assertNotIn("sem-shader", command.group(1))

    def test_site_rejects_missing_default_profile(self) -> None:
        for version, profile in [(VERSION, "nope"), ("9.9.9", "padrao")]:
            self.write(
                self.assets / "config.toml",
                f'base_url = "{BASE_URL}"\n'
                'repo_url = "https://github.com/masterlxz/oficina"\n'
                f'default_version = "{version}"\n'
                f'default_profile = "{profile}"\n',
            )
            with self.subTest(version=version, profile=profile):
                with self.assertRaises(site.SiteError) as ctx:
                    site.build_site(self.root, self.site_root)
                self.assertIn("perfil padrão", str(ctx.exception))

    def test_site_matches_own_jars_by_longest_mod_id(self) -> None:
        for mod_id, name in [("foo", "Foo"), ("foo-bar", "Foo Bar")]:
            self.write(
                self.root / "mods" / mod_id / "src" / "main" / "resources" / "fabric.mod.json",
                json.dumps({"name": name, "description": f"{name} description"}),
            )
        profile = self.site_root / "v" / VERSION / "padrao"
        (profile / "mods" / "foo-1.0.jar").write_bytes(b"foo")
        (profile / "mods" / "foo-bar-2.0.jar").write_bytes(b"foobar")

        html = self.build()

        self.assertIn('href="v/26.4.1/padrao/mods/foo-1.0.jar"', html)
        self.assertIn('href="v/26.4.1/padrao/mods/foo-bar-2.0.jar"', html)
        self.assertIn("Foo Bar", html)

    def test_site_origins_are_per_profile(self) -> None:
        version_dir = self.root / "versions" / VERSION
        for module in ("x", "y"):
            self.write(version_dir / "modules" / module / "config" / "shared.cfg", "a = 1\n")
            self.write(version_dir / "profiles" / f"{module}only.toml", f'modules = ["{module}"]\n')
            self.write(
                self.site_root / "v" / VERSION / f"{module}only" / "pack.toml",
                f"""name = "oficina"
author = "masterlxz"
version = "1.0.0"
description = "p"
pack-format = "packwiz:1.1.0"

[versions]
minecraft = "{VERSION}"
fabric = "0.20.1"
""",
            )

        html = self.build()

        self.assertIn("xonly", html)
        self.assertIn("yonly", html)

        self.write(version_dir / "profiles" / "both.toml", 'modules = ["x", "y"]\n')
        self.write(
            self.site_root / "v" / VERSION / "both" / "pack.toml",
            f"""name = "oficina"
author = "masterlxz"
version = "1.0.0"
description = "p"
pack-format = "packwiz:1.1.0"

[versions]
minecraft = "{VERSION}"
fabric = "0.20.1"
""",
        )
        with self.assertRaises(site.SiteError) as ctx:
            site.build_site(self.root, self.site_root)
        self.assertIn("shared.cfg", str(ctx.exception))

    def test_site_rejects_invalid_inputs_with_clear_errors(self) -> None:
        profile = self.site_root / "v" / VERSION / "padrao"
        ghost = profile / "mods" / "ghost.pw.toml"
        self.write(ghost, mod_toml(name="Ghost", filename="ghost.jar", mod_id="ghost", version_id="v1"))
        with self.assertRaises(site.SiteError) as ctx:
            site.build_site(self.root, self.site_root)
        self.assertIn("ghost.pw.toml", str(ctx.exception))
        ghost.unlink()

        unknown = profile / "mods" / "unknown-1.0.jar"
        unknown.write_bytes(b"x")
        with self.assertRaises(site.SiteError) as ctx:
            site.build_site(self.root, self.site_root)
        self.assertIn("unknown-1.0.jar", str(ctx.exception))
        unknown.unlink()

        pack = profile / "pack.toml"
        original_pack = pack.read_text(encoding="utf-8")
        pack.write_text(original_pack.replace('minecraft = "26.4.1"', 'minecraft = "9.9.9"'), encoding="utf-8")
        with self.assertRaises(site.SiteError) as ctx:
            site.build_site(self.root, self.site_root)
        self.assertIn("minecraft", str(ctx.exception))
        pack.write_text(original_pack, encoding="utf-8")

        lithium = profile / "mods" / "lithium.pw.toml"
        original_lithium = lithium.read_text(encoding="utf-8")
        lithium.write_text(original_lithium.replace('mod-id = "lithium"', 'mod-id = "bad id"'), encoding="utf-8")
        with self.assertRaises(site.SiteError) as ctx:
            site.build_site(self.root, self.site_root)
        self.assertIn("mod-id", str(ctx.exception))
        lithium.write_text(original_lithium, encoding="utf-8")

        profile_source = self.root / "versions" / VERSION / "profiles" / "padrao.toml"
        original_profile = profile_source.read_text(encoding="utf-8")
        profile_source.write_text('modules = ["../escape"]\n', encoding="utf-8")
        with self.assertRaises(site.SiteError) as ctx:
            site.build_site(self.root, self.site_root)
        self.assertIn("módulo inválido", str(ctx.exception))
        profile_source.write_text(original_profile, encoding="utf-8")

        metadata = self.root / "mods" / "checkpoint" / "src" / "main" / "resources" / "fabric.mod.json"
        original_metadata = metadata.read_text(encoding="utf-8")
        metadata.write_text("[]", encoding="utf-8")
        with self.assertRaises(site.SiteError) as ctx:
            site.build_site(self.root, self.site_root)
        self.assertIn("objeto", str(ctx.exception))
        metadata.write_text(original_metadata, encoding="utf-8")

    def test_site_escapes_attributes_and_does_not_double_escape_command(self) -> None:
        self.write(
            self.assets / "config.toml",
            'base_url = "https://example.test/o?a=1&b=2/"\n'
            'repo_url = "https://github.com/masterlxz/oficina?x=1&y=2"\n'
            f'default_version = "{VERSION}"\n'
            'default_profile = "padrao"\n',
        )
        self.write(
            self.root / "mods" / "checkpoint" / "src" / "main" / "resources" / "fabric.mod.json",
            json.dumps({"name": 'Oficina "Check" & <b>', "description": "ok"}),
        )

        html = self.build()

        self.assertNotIn("&amp;amp;", html)
        self.assertIn("https://example.test/o?a=1&amp;b=2/v/26.4.1/padrao/pack.toml", html)
        self.assertIn('href="https://github.com/masterlxz/oficina?x=1&amp;y=2"', html)
        self.assertIn("Oficina &quot;Check&quot; &amp; &lt;b&gt;", html)
        command = re.search(r'<pre class="command"><code>(.*?)</code></pre>', html)
        self.assertIsNotNone(command)
        block = command.group(1)
        self.assertIn("https://example.test/o?a=1&amp;b=2/v/26.4.1/padrao/pack.toml", block)
        self.assertNotIn("?a=1&b=2", block)

    def test_site_has_no_scripts_or_external_resources(self) -> None:
        html = self.build()
        for forbidden in ("<script", "<iframe", "<object", "<embed", "<form"):
            self.assertNotIn(forbidden, html.lower())
        for match in re.finditer(r'<(?:script|link|img)\b[^>]*>', html, re.IGNORECASE):
            tag = match.group(0)
            self.assertNotRegex(tag, r'(?:src|href)="(?:https?:)?//')

        real_root = TOOLS_DIR.parent
        for css_path in (self.assets / "style.css", real_root / "site" / "style.css"):
            css = css_path.read_text(encoding="utf-8").lower()
            self.assertNotIn("@import", css)
            self.assertNotIn("url(", css)
            self.assertNotIn("http://", css)
            self.assertNotIn("https://", css)
        logo = (real_root / "site" / "logo.svg").read_text(encoding="utf-8").lower()
        self.assertNotIn("<script", logo)
        self.assertNotIn("<image", logo)
        self.assertNotIn("href=\"http", logo)

    def test_site_is_deterministic_across_hash_seeds(self) -> None:
        def run(seed: str) -> dict[str, bytes]:
            env = os.environ.copy()
            env["PYTHONHASHSEED"] = seed
            subprocess.run(
                [sys.executable, str(TOOLS_DIR / "site.py"), "--repo", str(self.root), "--site", str(self.site_root)],
                check=True,
                capture_output=True,
                text=True,
                env=env,
            )
            return {
                path.relative_to(self.site_root).as_posix(): path.read_bytes()
                for path in sorted(self.site_root.rglob("*"))
                if path.is_file()
            }

        self.assertEqual(run("1"), run("2"))

    def test_site_rejects_symlinked_assets(self) -> None:
        outside = self.root / "outside.css"
        self.write(outside, "body {}\n")
        style = self.assets / "style.css"
        style.unlink()
        style.symlink_to(outside)

        with self.assertRaises(site.SiteError) as ctx:
            site.build_site(self.root, self.site_root)
        self.assertIn("symlink", str(ctx.exception).lower())

        style.unlink()
        self.write(style, "body {}\n")
        metadata = self.root / "mods" / "checkpoint" / "src" / "main" / "resources" / "fabric.mod.json"
        real = self.root / "real-fabric.json"
        real.write_bytes(metadata.read_bytes())
        metadata.unlink()
        metadata.symlink_to(real)
        with self.assertRaises(site.SiteError) as ctx:
            site.build_site(self.root, self.site_root)
        self.assertIn("symlink", str(ctx.exception).lower())

    def test_site_rejects_symlinked_own_mod_intermediate_src(self) -> None:
        src = self.root / "mods" / "checkpoint" / "src"
        outside = self.root / "outside-src"
        shutil.move(str(src), str(outside))
        src.symlink_to(outside)

        with self.assertRaises(site.SiteError) as ctx:
            site.build_site(self.root, self.site_root)

        self.assertIn("symlink", str(ctx.exception).lower())
        self.assertIn(str(src), str(ctx.exception))
        self.assertFalse((self.site_root / "index.html").exists())

    def test_site_rejects_symlinked_mods_dir(self) -> None:
        mods = self.root / "mods"
        outside = self.root / "outside-mods"
        shutil.move(str(mods), str(outside))
        with tempfile.TemporaryDirectory() as empty_dir:
            mods.symlink_to(Path(empty_dir))
            with self.assertRaises(site.SiteError) as ctx:
                site.build_site(self.root, self.site_root)

        self.assertIn("symlink", str(ctx.exception).lower())
        self.assertIn(str(mods), str(ctx.exception))
        self.assertFalse((self.site_root / "index.html").exists())

    def test_site_rejects_symlinked_profile_path(self) -> None:
        profiles = self.root / "versions" / VERSION / "profiles"
        outside = self.root / "outside-profiles"
        shutil.move(str(profiles), str(outside))
        profiles.symlink_to(outside)

        with self.assertRaises(site.SiteError) as ctx:
            site.build_site(self.root, self.site_root)

        self.assertIn("symlink", str(ctx.exception).lower())
        self.assertIn(str(profiles), str(ctx.exception))
        self.assertFalse((self.site_root / "index.html").exists())

    def test_site_rejects_symlinked_version_dir(self) -> None:
        version_dir = self.root / "versions" / VERSION
        outside = self.root / "outside-version"
        shutil.move(str(version_dir), str(outside))
        version_dir.symlink_to(outside)

        with self.assertRaises(site.SiteError) as ctx:
            site.build_site(self.root, self.site_root)

        self.assertIn("symlink", str(ctx.exception).lower())
        self.assertIn(str(version_dir), str(ctx.exception))
        self.assertFalse((self.site_root / "index.html").exists())

    def test_site_rejects_symlinked_modules_tree(self) -> None:
        modules_dir = self.root / "versions" / VERSION / "modules"
        outside = self.root / "outside-modules"
        shutil.move(str(modules_dir), str(outside))
        modules_dir.symlink_to(outside)

        with self.assertRaises(site.SiteError) as ctx:
            site.build_site(self.root, self.site_root)

        self.assertIn("symlink", str(ctx.exception).lower())
        self.assertIn(str(modules_dir), str(ctx.exception))
        self.assertFalse((self.site_root / "index.html").exists())

    def test_cli_builds_site(self) -> None:
        code = site.main(["--repo", str(self.root), "--site", str(self.site_root)])

        self.assertEqual(0, code)
        self.assertTrue((self.site_root / "index.html").is_file())


if __name__ == "__main__":
    unittest.main()
