# 0011: Nome do modpack Vanilla But Better

**Data:** 2026-12-31. **Status:** aprovado pelo dono (decisão no chat da Sessão 30; plano aprovado com a mudança do glob em `pack.yml`).

## Contexto
O repositório `oficina` é o guarda-chuva das ideias de Minecraft do dono (modpack, mods próprios e futuros projetos), e o modpack dentro dele também se chamava `oficina`. O dono decidiu que o modpack se chama **Vanilla But Better** e que o repositório `oficina` continua como projeto/repositório/Pages.

## Decisão
- Nome de exibição do modpack: **Vanilla But Better** (`versions/26.4.1/pack.toml` `name`, manifest do `.mrpack`, `<title>`, `<h1>` e `<meta name="description">` do site, descrição do Modrinth).
- Slug/arquivo: `vanilla-but-better` (`vanilla-but-better-<versão>.mrpack`). `tools/mrpack.py` deriva o slug do nome de exibição (minúsculas, qualquer trecho fora de `[a-z0-9_-]` vira `-`, tira `-` das pontas, slug vazio vira `MrpackError`) e mantém o nome de exibição no manifest; o alfabeto do slug (`[a-z0-9_-]`) é subconjunto de `NAME_RE`/`FILE_RE`/`MODRINTH_ID_RE`.
- Repositório, GitHub Pages/URL do instalador, marca do topo/rodapé do site e os mods próprios (`checkpoint`, `simplebutbetter`) continuam com o nome `oficina`. O link do modpack no Modrinth passa a `https://modrinth.com/modpack/vanilla-but-better` (`site/config.toml`, `project/modrinth.toml`, `modrinth/descriptions/vanilla-but-better.md`, `modrinth/icons/vanilla-but-better.{png,svg}`); o slug foi verificado livre no Modrinth (404 em 2026-12-31) e os projetos ainda não existem (P-20).
- `pack.yml` casa `mrpack/vanilla-but-better-*.mrpack` no job `publish`.
- CurseForge fica anotado como ideia futura em P-22, sem código.

## Alternativas descartadas
- **Renomear repositório/Pages/URL do instalador para `vanilla-but-better`:** quebraria a URL do Prism de quem já usa, e o dono quer `oficina` como guarda-chuva dos projetos de Minecraft.
- **Usar o nome com espaço no arquivo `.mrpack`:** `NAME_RE`/`FILE_RE` de upload não aceitam espaços.

## Consequências
- O arquivo do `.mrpack` e o link do Modrinth do modpack mudam de nome; a URL do pack no Pages e o comando do Prism não mudam.
- O glob do job `publish` e o nome do arquivo gerado precisam andar juntos; um teste de `mrpack.py` cobre o slug e o `Pack` gera o `.mrpack` real no CI.
- `oficina` continua como nome do projeto/repo/site e dos mods próprios; só o modpack exibe Vanilla But Better.
