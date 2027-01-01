"""Gera a página oficial da oficina no diretório já composto (ex.: _site).

A página é estática (HTML+CSS, sem JS e sem recurso externo), lê o pack já composto
em `_site/v/<mc>/<perfil>/` e usa o repositório só para agrupar módulos e ler as
descrições dos mods próprios. A saída é determinística: mesma entrada, mesmos bytes.
"""

from __future__ import annotations

import argparse
import html
import json
import re
import sys
import tomllib
from pathlib import Path

REQUIRED_ASSETS = ("style.css", "logo.svg")
MODRINTH_ID_RE = re.compile(r"^[A-Za-z0-9_-]+$")
MODULE_ID_RE = re.compile(r"^[a-z][a-z0-9-]*$")
KIND_INFO = {
    "mods": ("mod", "Mods"),
    "resourcepacks": ("resourcepack", "Resource packs"),
    "shaderpacks": ("shader", "Shader packs"),
}


class SiteError(Exception):
    pass


def _read_toml(path: Path) -> dict:
    if path.is_symlink():
        raise SiteError(f"arquivo não pode ser symlink: {path}")
    try:
        with path.open("rb") as handle:
            return tomllib.load(handle)
    except FileNotFoundError as exc:
        raise SiteError(f"arquivo não encontrado: {path}") from exc
    except tomllib.TOMLDecodeError as exc:
        raise SiteError(f"TOML inválido em {path}: {exc}") from exc
    except (OSError, UnicodeDecodeError) as exc:
        raise SiteError(f"não consegui ler {path}: {exc}") from exc


def _reject_symlink_components(path: Path, root: Path) -> None:
    """Recusa symlink em qualquer componente de `path` abaixo de `root` (não checa `root`)."""
    current = root
    for part in path.relative_to(root).parts:
        current = current / part
        if current.is_symlink():
            raise SiteError(f"symlink não permitido em {current}")


def _require_str(data: dict, key: str, where: str) -> str:
    value = data.get(key)
    if not isinstance(value, str) or not value.strip():
        raise SiteError(f"campo obrigatório ausente ou inválido em {where}: {key}")
    return value.strip()


def _load_config(assets_dir: Path) -> dict[str, str]:
    if assets_dir.is_symlink() or not assets_dir.is_dir():
        raise SiteError(f"pasta de assets do site inválida: {assets_dir}")
    config = _read_toml(assets_dir / "config.toml")
    base_url = _require_str(config, "base_url", "site/config.toml")
    repo_url = _require_str(config, "repo_url", "site/config.toml")
    default_version = _require_str(config, "default_version", "site/config.toml")
    default_profile = _require_str(config, "default_profile", "site/config.toml")
    if not base_url.startswith("https://") or not base_url.endswith("/"):
        raise SiteError("site/config.toml: base_url precisa ser https e terminar com /")
    if not repo_url.startswith("https://"):
        raise SiteError("site/config.toml: repo_url precisa ser https")
    for name in REQUIRED_ASSETS:
        path = assets_dir / name
        if path.is_symlink() or not path.is_file():
            raise SiteError(f"asset do site ausente ou symlink: {path}")
    result = {
        "base_url": base_url,
        "repo_url": repo_url,
        "default_version": default_version,
        "default_profile": default_profile,
    }
    for key in ("modrinth_modpack", "modrinth_checkpoint", "modrinth_simplebutbetter"):
        value = config.get(key)
        if value is None:
            continue
        if not isinstance(value, str) or not MODRINTH_ID_RE.fullmatch(value.strip()):
            raise SiteError(f"site/config.toml: {key} inválido")
        result[key] = value.strip()
    return result


def _source_origins(repo_root: Path, mc_version: str, modules: list[str]) -> dict[str, str]:
    version_dir = repo_root / "versions" / mc_version
    origins: dict[str, tuple[str, str]] = {}
    roots: list[tuple[str, str, Path]] = [("core", "core", version_dir / "core")]
    modules_dir = version_dir / "modules"
    for module in modules:
        roots.append((f"module:{module}", module, modules_dir / module))
    for source_id, label, root in roots:
        _reject_symlink_components(root.parent, repo_root)
        if root.is_symlink():
            raise SiteError(f"diretório do pack não pode ser symlink: {root}")
        if source_id != "core" and not root.is_dir():
            raise SiteError(f"módulo listado no perfil não existe no repositório: {label}")
        if not root.is_dir():
            continue
        try:
            paths = sorted(root.rglob("*"))
        except OSError as exc:
            raise SiteError(f"não consegui listar {root}: {exc}") from exc
        for path in paths:
            if path.is_symlink():
                raise SiteError(f"arquivo do pack não pode ser symlink: {path}")
            if not path.is_file():
                continue
            rel = path.relative_to(root).as_posix()
            if rel in origins:
                other_id, other_label = origins[rel]
                if other_id != source_id:
                    raise SiteError(
                        f"arquivo {rel} aparece em mais de um módulo ({other_label} e {label}) no perfil"
                    )
                continue
            origins[rel] = (source_id, label)
    result = {}
    for rel, (source_id, label) in origins.items():
        if source_id != "core" and label == "core":
            result[rel] = "módulo core"
        else:
            result[rel] = label
    return result


def _profile_modules(repo_root: Path, mc_version: str, profile: str) -> list[str]:
    path = repo_root / "versions" / mc_version / "profiles" / f"{profile}.toml"
    _reject_symlink_components(path.parent, repo_root)
    data = _read_toml(path)
    modules = data.get("modules")
    if not isinstance(modules, list) or any(not isinstance(item, str) for item in modules):
        raise SiteError(f"modules inválido em {path}")
    seen: set[str] = set()
    for module in modules:
        if not MODULE_ID_RE.fullmatch(module) or module in seen:
            raise SiteError(f"módulo inválido ou repetido em {path}: {module!r}")
        seen.add(module)
    return list(modules)


def _own_mods(repo_root: Path) -> dict[str, dict[str, str]]:
    mods_dir = repo_root / "mods"
    _reject_symlink_components(mods_dir, repo_root)
    if not mods_dir.is_dir():
        raise SiteError(f"pasta de mods próprios ausente: {mods_dir}")
    result: dict[str, dict[str, str]] = {}
    try:
        mod_dirs = sorted(path for path in mods_dir.iterdir() if path.is_dir())
    except OSError as exc:
        raise SiteError(f"não consegui listar {mods_dir}: {exc}") from exc
    for mod_dir in mod_dirs:
        if mod_dir.is_symlink():
            raise SiteError(f"mod próprio não pode ser symlink: {mod_dir}")
        metadata_path = mod_dir / "src" / "main" / "resources" / "fabric.mod.json"
        _reject_symlink_components(metadata_path.parent, repo_root)
        if metadata_path.is_symlink():
            raise SiteError(f"fabric.mod.json não pode ser symlink: {metadata_path}")
        if not metadata_path.is_file():
            continue
        try:
            metadata = json.loads(metadata_path.read_text(encoding="utf-8"))
        except (OSError, UnicodeDecodeError, json.JSONDecodeError) as exc:
            raise SiteError(f"não consegui ler {metadata_path}: {exc}") from exc
        if not isinstance(metadata, dict):
            raise SiteError(f"fabric.mod.json não é um objeto JSON: {metadata_path}")
        name = metadata.get("name")
        description = metadata.get("description", "")
        if not isinstance(name, str) or not name.strip():
            raise SiteError(f"nome ausente em {metadata_path}")
        if not isinstance(description, str):
            description = ""
        result[mod_dir.name] = {"name": name, "description": description}
    if not result:
        raise SiteError("nenhum mod próprio encontrado em mods/")
    return result


def _load_pw_item(path: Path, profile_dir: Path, origins: dict[str, str]) -> dict[str, str]:
    rel = path.relative_to(profile_dir).as_posix()
    if path.is_symlink():
        raise SiteError(f"{rel}: metadado não pode ser symlink")
    data = _read_toml(path)
    name = _require_str(data, "name", rel)
    filename = _require_str(data, "filename", rel)
    side = data.get("side", "both")
    if not isinstance(side, str) or not side.strip():
        side = "both"
    update = data.get("update")
    modrinth = update.get("modrinth") if isinstance(update, dict) else None
    if not isinstance(modrinth, dict):
        raise SiteError(f"{rel}: falta update.modrinth")
    mod_id = _require_str(modrinth, "mod-id", f"{rel} [update.modrinth]")
    version_id = _require_str(modrinth, "version", f"{rel} [update.modrinth]")
    if not MODRINTH_ID_RE.fullmatch(mod_id):
        raise SiteError(f"{rel}: mod-id do Modrinth inválido: {mod_id!r}")
    kind = path.parent.name
    if kind not in KIND_INFO:
        raise SiteError(f"{rel}: pasta de metadado desconhecida")
    module = origins.get(rel)
    if module is None:
        raise SiteError(f"{rel}: metadado não pertence a core nem a módulo selecionado do perfil")
    return {
        "name": name,
        "filename": filename,
        "side": side.strip(),
        "mod_id": mod_id,
        "version_id": version_id,
        "kind": kind,
        "module": module,
        "rel": rel,
    }


def _format_size(size: int) -> str:
    if size < 1024:
        return f"{size} B"
    if size < 1024 * 1024:
        return f"{size / 1024:.1f} KiB"
    return f"{size / (1024 * 1024):.1f} MiB"


def _esc(value: object) -> str:
    return html.escape(str(value), quote=True)


def _collect(repo_root: Path, site_root: Path) -> tuple[dict[str, str], list[dict]]:
    versions_root = site_root / "v"
    if versions_root.is_symlink():
        raise SiteError(f"diretório composto não pode ser symlink: {versions_root}")
    if not versions_root.is_dir():
        raise SiteError(f"diretório composto ausente: {versions_root}")
    own_mods = _own_mods(repo_root)
    profiles: list[dict] = []
    jars_seen: set[str] = set()
    for version_dir in sorted(path for path in versions_root.iterdir() if path.is_dir()):
        if version_dir.is_symlink():
            raise SiteError(f"versão do site não pode ser symlink: {version_dir}")
        mc_version = version_dir.name
        for profile_dir in sorted(path for path in version_dir.iterdir() if path.is_dir()):
            if profile_dir.is_symlink():
                raise SiteError(f"perfil do site não pode ser symlink: {profile_dir}")
            profile = profile_dir.name
            pack_path = profile_dir / "pack.toml"
            if not pack_path.is_file():
                continue
            pack = _read_toml(pack_path)
            pack_name = _require_str(pack, "name", pack_path.as_posix())
            pack_version = _require_str(pack, "version", pack_path.as_posix())
            pack_description = pack.get("description", "")
            if not isinstance(pack_description, str):
                pack_description = ""
            versions = pack.get("versions")
            if not isinstance(versions, dict):
                raise SiteError(f"{pack_path}: falta [versions]")
            minecraft = _require_str(versions, "minecraft", pack_path.as_posix())
            fabric = _require_str(versions, "fabric", pack_path.as_posix())
            if minecraft != mc_version:
                raise SiteError(
                    f"{pack_path}: minecraft {minecraft!r} não confere com a pasta {mc_version!r}"
                )
            modules = _profile_modules(repo_root, mc_version, profile)
            origins = _source_origins(repo_root, mc_version, modules)
            items = {kind: [] for kind in KIND_INFO}
            for kind in KIND_INFO:
                kind_dir = profile_dir / kind
                if kind_dir.is_symlink():
                    raise SiteError(f"pasta de metadados não pode ser symlink: {kind_dir}")
                if not kind_dir.is_dir():
                    continue
                for meta_path in sorted(kind_dir.glob("*.pw.toml")):
                    if not meta_path.is_file():
                        continue
                    item = _load_pw_item(meta_path, profile_dir, origins)
                    items[kind].append(item)
            own_jars: list[dict[str, str]] = []
            mods_dir = profile_dir / "mods"
            if mods_dir.is_symlink():
                raise SiteError(f"pasta de mods do site não pode ser symlink: {mods_dir}")
            if mods_dir.is_dir():
                for jar_path in sorted(mods_dir.glob("*.jar")):
                    if jar_path.is_symlink():
                        raise SiteError(f"jar não pode ser symlink: {jar_path}")
                    if not jar_path.is_file():
                        continue
                    filename = jar_path.name
                    owner = None
                    version = None
                    for mod_id in sorted(own_mods, key=lambda value: (-len(value), value)):
                        prefix = mod_id + "-"
                        if filename.startswith(prefix) and filename.endswith(".jar"):
                            candidate = filename[len(prefix) : -len(".jar")]
                            if candidate:
                                owner = mod_id
                                version = candidate
                                break
                    if owner is None:
                        raise SiteError(
                            f"jar {filename} em {profile_dir.as_posix()} não corresponde a nenhum mod próprio"
                        )
                    jars_seen.add(owner)
                    own_jars.append(
                        {
                            "id": owner,
                            "name": own_mods[owner]["name"],
                            "description": own_mods[owner]["description"],
                            "version": version or "",
                            "filename": filename,
                            "mc": mc_version,
                            "profile": profile,
                            "href": f"v/{mc_version}/{profile}/mods/{filename}",
                            "size": _format_size(jar_path.stat().st_size),
                        }
                    )
            profiles.append(
                {
                    "mc": mc_version,
                    "profile": profile,
                    "pack_name": pack_name,
                    "pack_version": pack_version,
                    "pack_description": pack_description,
                    "fabric": fabric,
                    "modules": modules,
                    "items": items,
                    "own_jars": own_jars,
                    "pack_href": f"v/{mc_version}/{profile}/pack.toml",
                }
            )
    if not profiles:
        raise SiteError(f"nenhum perfil composto encontrado em {versions_root}")
    missing = sorted(mod_id for mod_id in own_mods if mod_id not in jars_seen)
    if missing:
        raise SiteError(
            "jar ausente para o mod próprio no site: " + ", ".join(missing)
        )
    profiles.sort(key=lambda entry: (entry["mc"], entry["profile"]))
    return own_mods, profiles


def _render_item_list(items: list[dict[str, str]]) -> str:
    rows = []
    for item in items:
        kind_url = KIND_INFO[item["kind"]][0]
        link = f"https://modrinth.com/{kind_url}/{item['mod_id']}"
        rows.append(
            '<li class="item">'
            f'<span class="item-name" title="{_esc(item["filename"])}">{_esc(item["name"])}</span>'
            f'<span class="item-meta">{_esc(item["side"])}</span>'
            f'<a class="item-link" href="{_esc(link)}" title="versão {_esc(item["version_id"])}">'
            "Ver no Modrinth</a>"
            "</li>"
        )
    return '<ul class="item-list">' + "".join(rows) + "</ul>"


def _render_profiles(profiles: list[dict]) -> str:
    parts: list[str] = []
    for entry in profiles:
        mc = _esc(entry["mc"])
        profile = _esc(entry["profile"])
        caption = f"{mc} · {profile}"
        modules = ", ".join(entry["modules"]) or "nenhum"
        parts.append(
            f'<div class="profile" data-version="{mc}" data-profile="{profile}">'
            '<div class="profile-head">'
            f'<h3>{caption}</h3>'
            f'<span class="stamp">versão {_esc(entry["pack_version"])}</span>'
            "</div>"
            f'<p class="profile-desc">{_esc(entry["pack_description"])}</p>'
            '<dl class="facts">'
            f'<div><dt>Minecraft</dt><dd>{mc}</dd></div>'
            f'<div><dt>Fabric</dt><dd>{_esc(entry["fabric"])}</dd></div>'
            f'<div><dt>Módulos</dt><dd>{_esc(modules)}</dd></div>'
            f'<div><dt>pack.toml</dt><dd><a href="{_esc(entry["pack_href"])}">baixar / copiar URL</a></dd></div>'
            "</dl>"
            "</div>"
        )
    return "".join(parts)


def _render_own_mods(own_mods: dict[str, dict[str, str]], profiles: list[dict], config: dict[str, str]) -> str:
    jars_by_mod: dict[str, list[dict[str, str]]] = {mod_id: [] for mod_id in own_mods}
    for entry in profiles:
        for jar in entry["own_jars"]:
            jars_by_mod[jar["id"]].append(jar)
    cards = []
    for mod_id in sorted(own_mods):
        info = own_mods[mod_id]
        downloads = []
        for jar in jars_by_mod[mod_id]:
            downloads.append(
                '<li>'
                f'<a class="download" href="{_esc(jar["href"])}">Baixar jar {_esc(jar["version"])}</a>'
                f'<span class="download-meta">{_esc(jar["size"])} · '
                f'{_esc(jar["mc"])}/{_esc(jar["profile"])} · {_esc(jar["filename"])}</span>'
                "</li>"
            )
        modrinth_slug = config.get(f"modrinth_{mod_id}")
        modrinth_link = ""
        if modrinth_slug:
            modrinth_link = (
                f'<p class="mod-links"><a class="item-link" href="'
                f'https://modrinth.com/mod/{_esc(modrinth_slug)}">Ver no Modrinth</a></p>'
            )
        cards.append(
            f'<article class="card" id="mod-{_esc(mod_id)}">'
            f'<h3>{_esc(info["name"])}</h3>'
            f'<p>{_esc(info["description"])}</p>'
            f'{modrinth_link}'
            '<ul class="download-list">'
            + "".join(downloads)
            + "</ul></article>"
        )
    return "".join(cards)


def _render_third_party(profiles: list[dict]) -> str:
    blocks = []
    for entry in profiles:
        by_module: dict[str, list[dict[str, str]]] = {}
        for item in entry["items"]["mods"]:
            by_module.setdefault(item["module"], []).append(item)
        order: list[str] = []
        if "core" in by_module:
            order.append("core")
        for module in entry["modules"]:
            if module in by_module and module not in order:
                order.append(module)
        for module in sorted(by_module):
            if module not in order:
                order.append(module)
        group_html = []
        for module in order:
            label = "Base (core)" if module == "core" else module
            group_html.append(
                '<div class="module">'
                f'<h3>{_esc(label)}</h3>'
                f'{_render_item_list(by_module[module])}'
                "</div>"
            )
        caption = f'{_esc(entry["mc"])} · {_esc(entry["profile"])}'
        blocks.append(
            '<div class="profile-group">'
            f'<p class="profile-caption">{caption}</p>'
            + "".join(group_html)
            + "</div>"
        )
    return "".join(blocks)


def _render_packs(profiles: list[dict]) -> str:
    blocks = []
    for entry in profiles:
        for kind_id, (_, title) in KIND_INFO.items():
            if kind_id == "mods":
                continue
            items = entry["items"][kind_id]
            if not items:
                continue
            blocks.append(
                '<div class="profile-group">'
                f'<h3>{_esc(title)} <span class="profile-caption">'
                f'{_esc(entry["mc"])} · {_esc(entry["profile"])}</span></h3>'
                f'{_render_item_list(items)}'
                "</div>"
            )
    if not blocks:
        return '<p class="muted">Nenhum resource pack ou shader pack neste pack.</p>'
    return "".join(blocks)


def _render_html(
    config: dict[str, str],
    own_mods: dict[str, dict[str, str]],
    profiles: list[dict],
) -> str:
    default_version = config["default_version"]
    default_profile = config["default_profile"]
    matches = [
        entry
        for entry in profiles
        if entry["mc"] == default_version and entry["profile"] == default_profile
    ]
    if not matches:
        raise SiteError(
            f"perfil padrão não encontrado no site: {default_version}/{default_profile}"
        )
    latest = matches[0]
    base_url_raw = config["base_url"]
    repo_url_esc = _esc(config["repo_url"])
    latest_mc = _esc(latest["mc"])
    latest_profile = _esc(latest["profile"])
    latest_mc_raw = latest["mc"]
    latest_profile_raw = latest["profile"]
    pack_url_raw = f"{base_url_raw}v/{latest_mc_raw}/{latest_profile_raw}/pack.toml"
    command_raw = (
        '"$INST_JAVA" -jar packwiz-installer-bootstrap.jar --bootstrap-no-update '
        '--bootstrap-main-jar packwiz-installer.jar ' + pack_url_raw
    )
    pack_name = latest["pack_name"]
    modrinth_hero = ""
    if config.get("modrinth_modpack"):
        modrinth_hero = (
            f'<a class="button button-ghost" href="https://modrinth.com/modpack/'
            f'{_esc(config["modrinth_modpack"])}">Modrinth</a>'
        )
    return f"""<!doctype html>
<html lang="pt-BR">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>{_esc(pack_name)} — modpack modular para Minecraft</title>
<meta name="description" content="{_esc(pack_name)}: modpack modular para Minecraft Java {latest_mc} com Fabric {_esc(latest["fabric"])}, mods próprios e packs de terceiros.">
<link rel="icon" href="assets/logo.svg" type="image/svg+xml">
<link rel="stylesheet" href="assets/style.css">
</head>
<body>
<a class="skip" href="#conteudo">Ir para o conteúdo</a>
<header class="site-header">
  <a class="brand" href="#topo"><img src="assets/logo.svg" alt="" width="36" height="36"><span>oficina</span></a>
  <nav aria-label="Seções">
    <a href="#modpack">Modpack</a>
    <a href="#mods">Mods</a>
    <a href="#terceiros">Terceiros</a>
    <a href="#packs">Packs</a>
    <a href="#instalar">Instalar</a>
  </nav>
</header>
<main id="conteudo" tabindex="-1">
  <section class="hero" id="topo">
    <div class="hero-copy">
      <h1>{_esc(pack_name)}</h1>
      <p class="lede">Um modpack modular para Minecraft Java com Fabric: um núcleo enxuto, módulos que você liga no perfil e dois mods próprios feitos para a oficina.</p>
      <p class="hero-links"><a class="button" href="#modpack">Ver o modpack</a>{modrinth_hero}<a class="button button-ghost" href="{repo_url_esc}">Código no GitHub</a></p>
    </div>
    <aside class="ticket" aria-label="Estado atual">
      <p class="ticket-title">ordem de serviço</p>
      <dl class="facts">
        <div><dt>Minecraft</dt><dd>{latest_mc}</dd></div>
        <div><dt>Fabric</dt><dd>{_esc(latest["fabric"])}</dd></div>
        <div><dt>Pack</dt><dd>{_esc(latest["pack_version"])}</dd></div>
        <div><dt>Perfil</dt><dd>{latest_profile}</dd></div>
      </dl>
    </aside>
  </section>

  <div class="timeline">
    <section class="checkpoint" id="modpack">
      <h2>Modpack</h2>
      <p>O pack é publicado no GitHub Pages e sincronizado pelo Prism Launcher antes de cada abertura. Cada perfil lista os módulos ligados; os arquivos de terceiros vêm do Modrinth com hash conferido.</p>
      {_render_profiles(profiles)}
    </section>

    <section class="checkpoint" id="mods">
      <h2>Mods da oficina</h2>
      <p>Os mods próprios são compilados no CI e saem no próprio pack. Dá para baixar o jar de cada um direto daqui.</p>
      <div class="card-grid">
      {_render_own_mods(own_mods, profiles, config)}
      </div>
    </section>

    <section class="checkpoint" id="terceiros">
      <h2>Mods de terceiros</h2>
      <p>Mods de terceiros não são copiados para o repositório: cada um é referenciado no Modrinth, com versão e hash fixados no pack.</p>
      {_render_third_party(profiles)}
    </section>

    <section class="checkpoint" id="packs">
      <h2>Resource packs e shader packs</h2>
      <p>Também vêm do Modrinth. No jogo, ative os resource packs em <em>Options → Resource Packs</em> e escolha o shader em <em>Shader Packs</em>; a ordem recomendada está no README.</p>
      {_render_packs(profiles)}
    </section>

    <section class="checkpoint" id="instalar">
      <h2>Como instalar no Prism</h2>
      <ol class="steps">
        <li>Instale o Java 25 e o Prism Launcher 12 ou mais novo.</li>
        <li>Crie uma instância de Minecraft {latest_mc} com Fabric {_esc(latest["fabric"])}.</li>
        <li>No pré-lançamento da instância, use o comando abaixo. Os instaladores, hashes e o passo a passo completo estão no <a href="{repo_url_esc}#jogar-no-prism-launcher">README</a>.</li>
      </ol>
      <pre class="command"><code>{_esc(command_raw)}</code></pre>
      <p class="muted">URL do pack deste perfil: <code>{_esc(pack_url_raw)}</code></p>
    </section>
  </div>
</main>
<footer class="site-footer">
  <p>oficina é um projeto pessoal de <a href="{repo_url_esc}">masterlxz</a>; nosso conteúdo é MIT. Mods, resource packs e shaders de terceiros pertencem aos seus autores e mantêm as próprias licenças.</p>
  <p class="muted">Página gerada automaticamente a partir do repositório a cada publicação.</p>
</footer>
</body>
</html>
"""


def build_site(repo_root: Path, site_root: Path, assets_dir: Path | None = None) -> None:
    repo_root = Path(repo_root)
    site_root = Path(site_root)
    if assets_dir is None:
        assets_dir = repo_root / "site"
    else:
        assets_dir = Path(assets_dir)
    if site_root.is_symlink() or not site_root.is_dir():
        raise SiteError(f"diretório do site ausente ou symlink: {site_root}")
    config = _load_config(assets_dir)
    try:
        own_mods, profiles = _collect(repo_root, site_root)
    except OSError as exc:
        raise SiteError(f"não consegui ler o site/repositório: {exc}") from exc
    output = _render_html(config, own_mods, profiles)
    assets_out = site_root / "assets"
    index_path = site_root / "index.html"
    if assets_out.is_symlink() or index_path.is_symlink():
        raise SiteError("destino do site não pode ser symlink")
    try:
        assets_out.mkdir(exist_ok=True)
        for name in REQUIRED_ASSETS:
            target = assets_out / name
            if target.is_symlink():
                raise SiteError(f"destino de asset não pode ser symlink: {target}")
            target.write_bytes((assets_dir / name).read_bytes())
        index_path.write_text(output, encoding="utf-8", newline="\n")
    except OSError as exc:
        raise SiteError(f"não consegui escrever o site em {site_root}: {exc}") from exc


def main(argv: list[str] | None = None, repo_root: Path | None = None) -> int:
    parser = argparse.ArgumentParser(prog="site.py")
    parser.add_argument("--repo", default=".", help="raiz do repositório")
    parser.add_argument("--site", required=True, help="diretório _site já composto")
    args = parser.parse_args(argv)
    root = Path(args.repo) if repo_root is None else Path(repo_root)
    try:
        build_site(root, Path(args.site))
    except SiteError as exc:
        print(f"site.py: {exc}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
