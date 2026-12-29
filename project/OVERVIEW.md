# Oficina — visão geral

> Última atualização: 2026-12-29 (Sessão 1)

**Status: pack inicial (26.4.1 + Fabric, perfil `padrao`) publicado no GitHub Pages; governança
(ruleset `protect-main`, `guard`, `sha_pinning_required`) ativa; falta o primeiro uso no Prism
(P-01) e as demais pendências.**

## O que é

Modpack modular pessoal para Minecraft Java 26.4.1 com Fabric, publicado pelo GitHub Pages e
sincronizado automaticamente no Prism Launcher. Um mesmo repositório guarda o núcleo e vários
módulos (mods/configs/resource packs); um perfil escolhe quais módulos entram no pack publicado.

## Decisões vigentes

- **Nome/repo/licença:** `masterlxz/oficina`, público, MIT só para nosso conteúdo; mods de
  terceiros referenciados no Modrinth (ADR 0001).
- **Loader/versão:** Minecraft 26.4.1 + Fabric 0.20.1 (Fabric estável na versão; NeoForge em
  beta e Forge sem versão recomendada em 2026-12-29).
- **Layout:** `versions/26.4.1/` com `pack.toml` fonte, `core/`, `modules/<id>/`,
  `profiles/<perfil>.toml`; `tools/compose.py` compõe e roda `packwiz refresh` (ADR 0001).
- **Sem `[option]`:** ligar/desligar módulo é via perfil; o modo opcional do packwiz é por
  arquivo e interfere no pré-lançamento (medido na v0.5.14 do instalador).
- **Distribuição:** `packwiz-installer-bootstrap` v0.0.3 no pré-lançamento do Prism apontando
  para o Pages; Actions/Pages autorizados pelo dono (2026-12-29).
- **Primeira leva de conteúdo:** core = Fabric API; módulos `performance` (Sodium, Lithium,
  ImmediatelyFast) e `qol` (ModMenu, Placeholder API, Mouse Tweaks, Jade, AppleSkin); perfil
  `padrao` = os dois. Instalador fixado: bootstrap v0.0.3 + `packwiz-installer.jar` v0.5.14
  com `--bootstrap-no-update --bootstrap-main-jar` e hashes no README.

## Stack

- Python 3.11+ stdlib (`tomllib`, `unittest`) para `tools/compose.py`.
- packwiz (Go, MIT) construído no CI a partir do commit fixado
  `170b22d785959dda5876b54b7f16e1b807a57fb6`; `packwiz-installer-bootstrap` v0.0.3 no Prism.
- GitHub Actions + GitHub Pages.
- Minecraft 26.4.1, Fabric 0.20.1, Java 25.

## Fora de escopo agora

Mods próprios em Java/Gradle, `.mrpack`, zip pronto de instância Prism, texturas nossas
(módulo `visual`), outras versões do Minecraft, servidor.
