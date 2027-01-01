# 0014: Publicação no CurseForge (P-22: modpack + mods próprios, automático no `Pack`)

**Data:** 2027-01-01. **Status:** aprovado pelo dono na Sessão 36 (escopo: modpack + mods
próprios; automação no `Pack`; "só o que existe no CurseForge"; seguir com zip gerado por
script e testar a moderação, com export manual pelo CurseForge App como plano B; mudança de CI
aprovada em `pack.yml`).

## Contexto

P-22 foi anotado pelo dono em 2026-12-31. Na Sessão 36 ele escolheu publicar o modpack **Vanilla
But Better** e os dois mods próprios (`checkpoint`, `simplebutbetter`) no CurseForge, com
publicação automática pelo workflow `Pack` como no Modrinth.

## Passo 0: o que existe e o que o CurseForge aceita (medido em 2027-01-01)

- **APIs/credenciais:** o CurseForge tem duas APIs. A **Upload API** de autor
  (`https://www.curseforge.com/api/projects/{projectId}/upload-file`, multipart `metadata` +
  `file`, header `X-Api-Token`, token em `curseforge.com/account/api-tokens`) faz upload e lê o
  catálogo (`/api/game/versions` e `/api/game/version-types`). A **Core API for Studios**
  (`https://api.curseforge.com`, header `x-api-key`, key grátis em `console.curseforge.com`) lê
  projetos e arquivos (`/v1/mods/{id}`, `/v1/mods/{id}/files/{fileId}`, `/v1/mods/{id}/files`).
  O token de upload não lista arquivos nem valida o projeto.
- **Upload não é idempotente:** cada POST cria arquivo novo; não existe operação de versão como
  no Modrinth. A checagem de duplicata só enxerga arquivo público (via Core API); arquivo
  pendente de moderação pode não aparecer, então um rerun após falha incerta pode duplicar.
  Ferramentas públicas (ex.: `curseforge-upload`, `curseforgectl`) documentam o mesmo limite e
  só repetem POST quando a requisição comprovadamente não chegou ao servidor.
- **Formato do pack:** `.zip` com `manifest.json` (`minecraft.version`, `minecraft.modLoaders`
  `[{"id":"fabric-0.20.1","primary":true}]`, `manifestType: "minecraftModpack"`,
  `manifestVersion: 1`, `name`, `version`, `author`, `files: [{projectID, fileID, required}]`,
  `overrides`) e pasta `overrides/`. Resource packs/shader packs referenciados no `files` vão
  para a pasta própria do launcher pelo projeto do CurseForge; jar de mod de terceiro em
  `overrides/mods` não é aceito fora da lista de aprovados.
- **Política:** o CurseForge pede que o modpack seja criado/exportado pelo CurseForge App e
  proíbe editar o manifest que o App gerou; mods fora do CurseForge só entram pela lista de
  aprovados. Nosso zip é gerado pelo script no mesmo formato (decisão do dono: seguir e testar
  a moderação; se recusarem por isso, exportar manualmente pelo App como plano B).
- **Mapping dos arquivos do pack** (conferido por hash; `project`/`file` do CurseForge):
  - 15 mods de terceiros têm projeto no CurseForge: Fabric API `306612`, Sodium `394468`,
    Lithium `360438`, ImmediatelyFast `686911`, BadOptimizations `949555`, FerriteCore Fabric
    `459857`, Mod Menu `308702`, Jade `324717`, AppleSkin `248787`, Mouse Tweaks `60089`, Text
    Placeholder API `1037459`, LambDynamicLights `393442`, Iris Shaders `455508`, ItemPhysic
    Lite `270441`, CreativeCore `257814`.
  - 14 mods têm no CurseForge o **mesmo conteúdo** do `.pw.toml` (mesmo sha512; em alguns o
    nome do arquivo troca `+` por `-`); **Jade** é a exceção: o CurseForge só tem 26.4.1
    (`Jade-mc26.4-Fabric-26.4.1.jar`, file `10139971`) e o `.pw.toml` usa 26.4.3 — o pack do
    CurseForge usa 26.4.1. **LambDynamicLights** (`10288463`) é o mesmo arquivo/hash do
    `.pw.toml`, mas no CurseForge ele só tem a tag `26.4` (não `26.4.1`); fica como limite
    aceito para o primeiro upload real (o lançamento do Modrinth atende 26.4/26.4.1; o
    `.pw.toml` não guarda game versions); se o processador/moderação do CF recusar, omitir do
    pack CF como os 4 recursos.
  - 4 dos 8 recursos visuais existem no CurseForge com o **mesmo hash** do Modrinth: Faithful
    64x (`419139`/`10144182`), Default Dark Mode (`349116`/`10255369`), Low Fire
    (`1406432`/`8263269`, autora Oculie) e Low Shield (`1052630`/`8251775`).
  - **Fora do CurseForge:** Fancy Items+, Fancy Glint+ e Isometric Cubic Sun & Moon (não achei
    projeto no CF; são `CC-BY-4.0`, mas o dono escolheu não embutir em `overrides` para não
    arriscar a moderação) e TrueLightFX Lite v5.7 (o CF tem `truelight-fx` `1259464`, mas é o
    TrueLight FX full v5.3, outro produto). Ficam de fora só do pack do CurseForge; o do
    Modrinth/Pages continua completo.
- **Projetos:** os slugs `vanilla-but-better`, `oficina-checkpoint`, `simplebutbetter` não
  apareceram no CFWidget em 2027-01-01 (não prova disponibilidade); os projetos são criados
  manualmente pelo dono e o script usa os IDs numéricos.

## Decisão

- **`project/curseforge.toml`:** `[projects]` com os IDs numéricos dos 3 projetos (0 =
  preencher após criar), `[project_slugs]` esperados (validados na Core API), `[upload]
  changelog` (CurseForge exige changelog não vazio), `[packages]` com `project`, `file`,
  `sha512` (hash do `.pw.toml`, detecta mapping defasado) e `cf_sha1` (hash do arquivo do
  CurseForge, conferido na Core API), `[omit]` com motivo.
- **`tools/curseforge.py` (stdlib):**
  - `build_pack` lê o perfil composto (`_site/v/<mc>/<perfil>`), gera `.zip` determinístico
    (`manifest.json` + `overrides/` com só os arquivos locais; sem `.pw.toml` e sem jars;
    próprio jar não entra em `overrides`). O `files` leva os 19 pacotes mapeados e os 2 mods
    próprios com os IDs de arquivo entregues pelo upload (ou pelo arquivo público existente).
  - `AuthorApi` fala só com `https://www.curseforge.com` (sem redirect), com teto de resposta,
    header `X-Api-Token` (nunca na URL), multipart `metadata`+`file`, sem retry de upload; erro
    de upload orienta conferir a página Files.
  - `CoreApi` fala só com `https://api.curseforge.com/v1/` (`x-api-key`), com teto/paginação;
    valida projeto (`id`, `slug`, `gameId=432`, `classId`: 4471 modpack, 6 mods), valida cada
    arquivo mapeado (`id`, `modId`, `isAvailable` não falso e `cf_sha1`), e lista arquivos para
    a checagem de duplicata (por `fileName`/`displayName` + SHA-1 com `algo=1`; igual pula,
    diferente ou `isAvailable=false` falha com "faça bump"/"não disponível").
  - `resolve_game_versions` resolve os nomes no catálogo autenticado por tipo (`minecraft`,
    `modloader`, `java`, `environment`): os mods usam Minecraft 26.4.1, Fabric, Java 25, Client
    e Server (o CurseForge exige environment em arquivo de Minecraft); **o modpack usa só
    Minecraft 26.4.1 + Fabric** (o CurseForge rejeita id de Java em modpack e modpacks reais
    só listam MC + loader; documentação de terceiros, não medida com token). Falha se faltar ou
    houver ambiguidade.
  - Ordem do `publish`: valida config/projetos/arquivos mapeados, valida o perfil (`sha512`,
    mapping, jars/symlinks) antes de qualquer POST, sobe `checkpoint` e `simplebutbetter`
    (metadata com `relations` Fabric API `requiredDependency`), monta e sobe o zip do pack por
    último (o erro de falha parcial lista o que já foi publicado); `--dry-run` valida
    catálogo/projetos/arquivos/perfil e não faz POST (não gera o zip nem a checagem final de
    colisão de projectID/fileID dos mods próprios com `[packages]`, que depende dos fileIDs
    reais). Na checagem de duplicata, arquivo pendente/rejeitado que apareça na listagem com
    `isAvailable=false` faz o script parar para conferir Files, em vez de pular.
- **Workflow (`pack.yml`):** o job `test` sobe `_site/v` como artefato `pack-site` na `main`;
  novo job `publish_curseforge` (needs `[mods, test]`, só push `main` e
  `vars.CURSEFORGE_ENABLED == 'true'`, `environment: curseforge`, `contents: read`) baixa os
  jars e `_site/v` e roda `tools/curseforge.py`. Segredos: `CURSEFORGE_TOKEN` (upload) e
  `CURSEFORGE_API_KEY` (Core) no environment `curseforge`; `CURSEFORGE_ENABLED=true` é
  **variable de repositório** (fora do environment: o `if` do job avalia `vars` antes de o
  environment existir; variable só no environment deixaria o job sempre pulado).
- **Setup manual do dono:** criar conta e os 3 projetos no CurseForge (avatar/descrição/ícones
  dos existentes em `modrinth/`), preencher `[projects]`/slugs se mudarem, gerar o token de
  upload e a Core API key, cadastrar environment `curseforge` com os dois segredos e, **fora
  dele**, a variable de repositório `CURSEFORGE_ENABLED=true`.

## Alternativas descartadas

- **Embutir os 4 recursos sem CF em `overrides`:** exige redistribuição e pode ser barrado pela
  moderação de conteúdo de terceiro; o dono escolheu omitir.
- **Trocar o shader pelo TrueLight FX full v5.3 do CF:** é outro produto/versão; o pack do CF
  fica sem shader.
- **Usar o CurseForge App como gerador:** não roda no CI; fica só como plano B manual se a
  moderação recusar o manifest gerado.
- **Só gerar zip e não ativar upload:** o dono escolheu seguir com o job automático.
- **Mod novo/modrinth?** nada muda no Modrinth.

## Consequências e limites

- O pack do CurseForge é **parcial**: sem Fancy Items+, Fancy Glint+, Isometric Cubic Sun &
  Moon e TrueLightFX Lite; Jade 26.4.1 (em vez de 26.4.3); os demais mods/recursos têm o mesmo
  conteúdo do Modrinth.
- **Não verificado em upload real:** nenhum token/projeto do CurseForge existe ainda; o
  `classId` do modpack (4471), os nomes de tipo/versão do catálogo e o host
  (`https://www.curseforge.com`: ferramentas públicas usam como universal; o suporte oficial
  cita `minecraft.curseforge.com`; sonda sem token deu o mesmo JSON nos dois) foram lidos de
  documentação/ferramentas/sondas, não do catálogo autenticado; o primeiro `publish` real
  valida isso e pode exigir ajuste (ex.: `gameVersions` do modpack). A tag `26.4` do
  LambDynamicLights e a moderação do manifest gerado também só se confirmam no primeiro envio
  (plano B: exportar pelo App manualmente / omitir o mod se o CF recusar).
- **Idempotência parcial:** duplicata publicável só é pulada se o arquivo anterior estiver
  público; arquivo pendente/rejeitado que apareça na listagem com `isAvailable=false` faz o
  script parar para conferir Files, e pendente que não apareça não é visto; upload não é
  repetido automaticamente (um erro 5xx/timeout deixa a dúvida; conferir Files).
  `sha512`/`cf_sha1` pinados dão integridade do arquivo de referência, não comportamento.
- Reverter: remover os arquivos novos/job/variável; nada muda no pack do Modrinth.
- Testes unitários cobrem manifest/zip determinístico, mapping real do repo, resolução de
  catálogo, multipart/headers/host, paginação da Core API, duplicata/bump, validações antes do
  upload e dry-run; a rede real e o upload/moderação ficam para o primeiro uso com segredos.
