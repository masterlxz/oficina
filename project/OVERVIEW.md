# Oficina — visão geral

> Última atualização: 2026-12-29 (Sessão 2)

**Status: pack inicial (26.4.1 + Fabric, perfil `padrao`) publicado no GitHub Pages; governança
(ruleset `protect-main`, `guard`, `sha_pinning_required`) ativa; mod próprio `versoes`
(`mods/versoes/`) tem comando `/versoes salvar`/`lista`, telas (tela inicial e pausa) e restore
com o mundo fechado, compilando e testado no CI (31 testes) e o fluxo básico testado pelo dono
no Prism 12.0.0. Falta o primeiro uso do pack no Prism (P-01), as medições do mod (P-06/P-07) e
a passagem do mod/interface para inglês (P-08).**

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
- **Mod próprio `versoes` (ADR 0002):** código em `mods/versoes/` (Gradle/Fabric Loom, Java 25);
  versionamento linear com `git` do sistema dentro de `saves/<mundo>/.git`, sem branches;
  comandos `/versoes salvar <nome>`/`lista`, telas em tela inicial e menu de pausa e restore
  com o mundo fechado (salva a versão atual antes e registra a volta como versão nova); o jar
  sai como artefato do workflow `Mod` e é copiado à mão para a instância no Prism. Falta
  exercitar no jogo real (P-06).

## Stack

- Python 3.11+ stdlib (`tomllib`, `unittest`) para `tools/compose.py`.
- packwiz (Go, MIT) construído no CI a partir do commit fixado
  `170b22d785959dda5876b54b7f16e1b807a57fb6`; `packwiz-installer-bootstrap` v0.0.3 no Prism.
- GitHub Actions + GitHub Pages.
- Minecraft 26.4.1, Fabric 0.20.1, Java 25; mods próprios em Java/Gradle com Fabric Loom 1.20.2
  e o `git` do sistema no `PATH`.

## Fora de escopo agora

`.mrpack`, zip pronto de instância Prism, texturas nossas (módulo `visual`), outras versões do
Minecraft, servidor; entregar o jar do `versoes` pelo pack ou Modrinth; restaurar direto pelo
menu de pausa sem sair do mundo.
