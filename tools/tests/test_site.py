from __future__ import annotations

import importlib.util
import json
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
            f'base_url = "{BASE_URL}"\nrepo_url = "https://github.com/masterlxz/oficina"\n',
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
            """name = "oficina"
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
            """name = "oficina"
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
            BASE_URL + "v/26.4.1/padrao/pack.toml",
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

    def test_cli_builds_site(self) -> None:
        code = site.main(["--repo", str(self.root), "--site", str(self.site_root)])

        self.assertEqual(0, code)
        self.assertTrue((self.site_root / "index.html").is_file())


if __name__ == "__main__":
    unittest.main()
