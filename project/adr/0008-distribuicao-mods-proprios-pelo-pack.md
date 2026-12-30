# 0008: Mods próprios entregues pelo pack/Pages

**Data:** 2026-12-29. **Status:** aprovado pelo dono: escolheu publicar os jars próprios pelo
pack/Pages (opção 1) e, depois de a sessão registrar que "manda bala" não valia como escolha
explícita pela regra do `AGENTS.md` §3 A, confirmou explicitamente a opção (a) — retirar o
workflow `Mod` e deixar o build dos mods no `Pack` ("manda bala, a", 2026-12-30). O merge é do
dono (o PR mexe em CI).

## Contexto

Até a Sessão 12 os mods próprios `checkpoint` e `simplebutbetter` saíam só como artefatos do
workflow `Mod` e o dono copiava os jars à mão para `minecraft/mods/` no Prism ou no Crafty
(ADR 0002/0005; `SPEC.md`). Os mods de terceiros já são baixados e atualizados pelo
`packwiz-installer` no pré-lançamento do Prism; o dono pediu para acabar com o download e a
cópia manual dos nossos jars.

O packwiz no commit fixado (`170b22d785959dda5876b54b7f16e1b807a57fb6`) indexa qualquer arquivo
do diretório do pack em `core/index.go:167-239` (`Refresh`/`updateFile`), marcando `metafile` só
para `.pw.toml`. O instalador v0.5.14 lê o índice relativo ao diretório do `pack.toml`
(`metadata/PackFile.kt`, `Main.kt:80`) e, para arquivo sem `metafile`, baixa o próprio arquivo
relativo ao `index.toml` (`metadata/IndexFile.kt:35-60`, `target/path/HttpUrlPath.kt:10-35`,
`UpdateManager.kt:236`). Isso foi lido na fonte, não executado no Prism.

## Decisão

- `tools/compose.py` aceita `--mod-jar <id>=<caminho>` (repetível). Cada pasta `mods/<id>/` do
  repositório exige seu jar em `build-all` (id desconhecido, repetido ou jar faltando falha).
- O jar é validado: arquivo regular (não symlink), no máximo 4 MiB e 4096 entradas (jars
  medidos no CI: `checkpoint-0.1.0.jar` 63.816 bytes/31 entradas e `simplebutbetter-0.1.0.jar`
  22.738 bytes/24 entradas), lido com `zipfile` só para `fabric.mod.json` (exatamente uma
  entrada, teto de 1 MiB), `id` igual à pasta, `version` sem espaço/controle/separador e igual
  a `mod_version` de `mods/<id>/gradle.properties`, nome exatamente `<id>-<version>.jar`;
  nenhuma entrada do zip vira caminho de destino. `gradle.properties` também precisa ser
  arquivo regular (não symlink). O alvo é o `minecraft_version` de
  `mods/<id>/gradle.properties`; o jar só entra em `versions/<mc>` que casa, e alvo sem
  `versions/<mc>` falha (outra versão publicada fica sem o jar; portar o mod para outra versão
  continua exigindo projeto/pasta por versão).
- O jar entra no pack gerado como arquivo solto `mods/<id>-<versão>.jar`, sem `.pw.toml`;
  `packwiz refresh` o indexa com sha256 sem `metafile` e o Pages o serve junto do `pack.toml`.
  Colisões de destino entram na mesma checagem normalizada (NFC/casefold) contra metadados,
  arquivos e pastas.
- O workflow `Pack` ganha o job `mods` (matriz `checkpoint`/`simplebutbetter`, JDK 25, Gradle
  9.9.4), cujos artefatos são baixados pelo job `test` e passados ao compositor via
  `--mod-jar`; o `mod.yml` foi retirado (o ruleset só exigia `guard`, medido em
  `rules/branches/main`/`protection` 404). Os artefatos `checkpoint-jar` e
  `simplebutbetter-jar` continuam publicados pelo `Pack` para o servidor/instalação manual.
  Permissões por job continuam só leitura no build/teste; `pages: write`/`id-token: write`
  ficam só no job `deploy`, que só roda na `main` fora de PR. O cache do Gradle fica
  `cache-read-only` em PR (defesa em profundidade para build não confiável) e os passos de
  montagem exigem exatamente um jar por mod em `_jars/`.
- `_verify_built_pack` também confere o hash sha256 de cada arquivo do `index.toml` contra o
  arquivo gerado (em blocos), rejeita entrada duplicada e `hash-format` diferente de sha256;
  nenhum `.jar` é rastreado no repositório (o check do `Pack` permanece).

## Alternativas descartadas

- **`.pw.toml` próprio com URL do Pages:** amplia o contrato de `.pw.toml` (hoje só
  `cdn.modrinth.com` + `update.modrinth`) e exige a URL publicada antes do índice; arquivo solto
  usa o mesmo caminho já usado por configs.
- **Manter `mod.yml` e duplicar o build no `Pack`:** dois lugares para JDK/Gradle divergirem e
  build duplo em todo PR; um workflow só é mais simples.
- **Publicar no Modrinth:** conta/página externa e versionamento lá; fica para depois se houver
  distribuição para fora.
- **Módulo `proprio` opcional por perfil:** não foi pedido; os dois mods sempre foram usados
  juntos.
- **GitHub Releases/outro host:** mais uma URL e upload para manter; o Pages já é o host do pack.

## Consequências

- O primeiro sync no Prism passa a baixar os dois jars próprios; o dono não copia mais nada.
- O jar próprio fica público no Pages (código MIT); o artefato do Actions continua disponível.
- Jars copiados à mão em `minecraft/mods/` com nome/versão antiga não são removidos pelo
  instalador se não estiverem no índice/manifest; o README instrui apagar antes do primeiro
  sync e o caso fica em P-15 (não verificado no Prism).
- `mod.yml` deixa de existir; `README`, `SPEC`, `OVERVIEW` e `INDEX` citam o `Pack`. ADRs e
  sessões antigas continuam citando o `Mod` da época.
- Builds de PR agora rodam Gradle no `Pack` (sem escrita/segredo); o deploy continua só na
  `main` e após o merge é preciso conferir o jar no Pages.

## Não verificado

- Primeiro sync real no Prism 26.4.1 dos jars próprios via Pages (P-15) e convivência com jar
  manual antigo na pasta.
- `packwiz-installer` v0.5.14 baixando arquivo sem `metafile`: confirmado por leitura da fonte,
  não executado no Prism.
- Multi-versão com mod próprio portado: só teste sintético do compositor; portar mod real
  continua em P-05.
