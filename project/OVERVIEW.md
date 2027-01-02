# Oficina — visão geral

> Última atualização: 2027-01-02 (Sessão 59: P-10/P-07 retentativa em `PendingRestore.ensureDirectory` (PR #714))

**Status: pack inicial (26.4.1 + Fabric, perfil `padrao`) publicado no GitHub Pages; governança
(ruleset `protect-main`, `guard`, `sha_pinning_required`) ativa; mod próprio `checkpoint`
(`mods/checkpoint/`, renomeado e traduzido para inglês na Sessão 3) tem linha do tempo vertical
nas telas (tela inicial e pausa), restore com o mundo fechado e, desde a Sessão 15, o núcleo
multiverso (ADR 0009): `Main` sempre atual, timelines laterais, excluir commits em cascata e
comandos `/checkpoint` removidos; compilando e testado no CI. O dono confirmou na Sessão 4 que
o `checkpoint-jar` da `main` funcionou no Prism 12.0.0 (sem detalhar cada passo da tela nova).
Falta o primeiro uso do pack no Prism (P-01), as medições do mod (P-06/P-07) e a conferência do
nome para publicação (P-09). O mesmo jar roda em servidor dedicado Fabric (`environment: "*"`):
desde a Sessão 19 (Fatia 4b-1) o menu de pausa em servidor dedicado com o mod abre a tela remota
de listagem/Save para op (payloads Fabric, sem comandos); na Sessão 20 (Fatia 4b-2) Go back e
Switch remotos agendam restore/switch no `pending-restore.txt` v2, aplicado no `SERVER_STOPPED`
com mundo fechado/lock liberado e Restart do Crafty (falta testar no Crafty real, P-10). Na
Sessão 21 (Fatia 4b-3) saíram **Delete commits** (Main) e **Rename** (laterais) remotos,
executados na hora no servidor (refs/metadado, sem pendente/restart; protocolo v1 ganhou
`RENAME`/`DELETE`). Na Sessão 22 (Fatia 4b-4a) o botão **Checkpoints** do menu de pausa só
aparece para op, depois do handshake `CAPABILITY` (servidor responde `allowed` + `features`;
timeout de 5 s vira modo legado). Na Sessão 22 (Fatia 4b-4b) o Save remoto ganhou screenshot
opcional (preview 320×180 ≤ 256 KiB, miniatura 32×18 na lista remota via `THUMBNAILS`; falha de
screenshot mantém o checkpoint e avisa). Na Sessão
7 o módulo
`performance` ganhou FerriteCore e BadOptimizations (licenças permissivas, sem dependências
extras); a medição em jogo e os candidatos adiados ficam no P-11. A Sessão 8 criou o mod próprio
`simplebutbetter` (`mods/simplebutbetter/`): botão-símbolo `⇄` na tela de troca para rerolar
ofertas vanilhas de villager e wandering trader enquanto não houve troca, some quando travado;
na Sessão 9 ganhou 39 testes unitários com Mockito cobrindo `RerollServer`, botão, payload e alvos
dos mixins (46 testes no total; 39 mutações derrubadas); falta testar no Prism (P-12). Na Sessão
10 a fase futura foi implementada (ADR 0006): auto-reroll com alvo na oferta selecionada, três
modos (`=`/`≤`/`*`), loop no cliente a cada 4 ticks, servidor/payload intactos; falta testar no
Prism (P-13). Na Sessão 11 a estrutura foi preparada para receber outras versões do Minecraft sem
redesenho: coexistência de `versions/<mc>/` coberta por testes do compositor, receita de versão
nova no README e alvo dos mods próprios (Minecraft/loader/Loom/Fabric API/Java) centralizado em
`mods/<id>/gradle.properties` (expandido em `fabric.mod.json` e no mixin); a migração real segue
em P-05. Na Sessão 12 entrou o módulo `visual` no perfil `padrao`: resource packs e shader
pack referenciados por `.pw.toml` no Modrinth (resourcepacks/shaderpacks aceitos pelo
compositor, ADR 0007), Faithful 64x, Isometric Cubic Sun & Moon, Low Fire, Low Shield, Fancy
Items+/Fancy Glint+, Iris, LambDynamicLights e TrueLightFX Lite; Sodium subiu para o `core/`
porque o Iris exige; ativação/ordem manual e FPS no Prism ficam em P-14. Na Sessão 13 os mods
próprios `checkpoint` e `simplebutbetter` passaram a ser compilados pelo workflow `Pack` e
entregues como arquivos soltos do próprio pack no Pages (ADR 0008); o `mod.yml` foi absorvido
pelo `Pack` e o primeiro sync no Prism ficou em P-15. Na Sessão 14 o módulo `visual` ganhou o
resource pack Default Dark Mode (interface/inventário escura, Modrinth `6SLU7tS5`, versão
`26.4+ (2026.12.0)` id `ukB3pohL`, CC-BY-NC-SA-4.0, client-side; referenciado por `.pw.toml`,
sem cópia no repo), a ativar/ordenar no Prism junto de P-14. Na Sessão 15 o `checkpoint` ganhou
a Fatia 1 do multiverso (ADR 0009): `Main` é sempre a timeline atual, voltar a checkpoint antigo
preserva o futuro antigo em timeline lateral sem commits automáticos, trocar timeline, renomear
lateral, excluir commits em cascata e remover os comandos `/checkpoint`. Na Sessão 16 saiu a
Fatia 2: a tela do `checkpoint` foi repaginada (abas para Main/laterais, `Current` com borda
verde, commits da lateral em leitura, Rename, Switch com o mundo fechado, Delete commits com
confirmação, 3 checkpoints por página). Na Sessão 17 saiu a Fatia 3: o Save ganhou a caixa
"Take screenshot" (marcada por padrão com o mundo aberto), que captura o mundo sem a UI no
frame seguinte, guarda o PNG em `.git/checkpoint-meta/screenshots/<hash>.png` (fora do commit)
e mostra uma miniatura 32×18 no cartão da timeline. Na Sessão 18 saiu a Fatia 4a: com o mundo
aberto no singleplayer, **Go back to this checkpoint** e **Switch to this timeline** saem para o
título (salvando o mundo), aplicam com o mundo fechado, reabrem o mundo e mostram o resultado no
chat; falha na aplicação deixa uma tela de erro com **Open world**/**Back to title**. Na Sessão
19 saiu a Fatia 4b-1: no servidor dedicado com o mod, o menu de pausa ganha **Checkpoints** para
op listar timelines/checkpoints remotamente (payloads Fabric em chunks) e **Save checkpoint**
(sem screenshot), sem comandos. Na Sessão 20 saiu a Fatia 4b-2: **Go back to this checkpoint**
na Main e **Switch to this timeline** nas laterais só agendam restore/switch no
`pending-restore.txt` v2, aplicado no `SERVER_STOPPED` (preserva/consome laterais como no
singleplayer) e o jogador reinicia o servidor. Na Sessão 21 saiu a Fatia 4b-3: **Delete
commits** na Main e **Rename** nas laterais remotas executam na hora no servidor (refs/
metadado, sem pendente/restart; protocolo v1 ganhou RENAME/DELETE). Na Sessão 22 saiu a Fatia
4b-4a: o botão **Checkpoints** do menu de pausa só aparece para op, depois do handshake
`CAPABILITY` (servidor responde `allowed` + `features`; timeout de 5 s vira modo legado). Na
Sessão 22 (Fatia 4b-4b) o Save remoto ganhou screenshot opcional (preview 320×180 ≤ 256 KiB) e a
lista remota ganhou miniaturas 32×18 (`THUMBNAILS`). Na Sessão 23 (P-18) os nomes de timeline
passaram a usar uma chave única `toLowerCase(Locale.ROOT)` em busca, duplicidade, `Main` de
consulta, auto-nome e Rename remoto, com a reserva de `Main` mais estrita (ADR 0009). Na
Sessão 24 (P-07, fatia de limpeza) excluir commits passou a apagar os PNGs de screenshots de
hashes que não sobraram em nenhuma timeline (`rev-list --all`); na Sessão 25 (PR #359) excluir
commits também apaga os temporários `.png.tmp` deixados por crash, mesmo com hash vivo. Na
Sessão 26 saiu o site oficial no Pages (`tools/site.py` + `site/`, gerado no CI a partir do
`_site` composto, determinístico; ADR 0010). Na Sessão 27 saíram o `.mrpack` determinístico
(`tools/mrpack.py`), a publicação idempotente no Modrinth (`tools/modrinth_publish.py`; job
`publish` no `Pack` atrás de `MODRINTH_ENABLED=true` + environment `modrinth` com
`MODRINTH_TOKEN`) e os links do Modrinth no site; os projetos ainda precisam ser criados
manualmente (P-20). Na Sessão 28 (PR #382) as telas do `checkpoint` e os controles do
`simplebutbetter` ganharam a paleta “oficina à noite” de `site/style.css` (validada por teste
contra o CSS) e painéis/moldura sobre os widgets atuais, sem mudar layout, textos, fluxo nem
hit-test; a conferência visual no Prism fica em P-21. Na Sessão 29 (PR #391) o gerador e o
publicador do Modrinth foram endurecidos: host/redirect do CDN e da API pinados
(`cdn.modrinth.com`/`api.modrinth.com`), teto de download por arquivo (64 MiB) e total por build
(64 MiB, somado entre `.pw.toml`), respostas JSON da API limitadas a 4 MiB, nomes reservados/ilegais
de Windows recusados em `.pw.toml`, erros de HTTP/JSON/rede classificados em `MrpackError`/
`PublishError` (404 separado de auth/rede), e todos os artefatos/nomes de upload validados antes de
qualquer publicação; o setup real do Modrinth (projetos/environment/secret) segue em P-20. Na
Sessão 31 (PR #425) `tools/mrpack.py` e `tools/modrinth_publish.py` passaram a usar a validação
compartilhada `tools/modrinth_url.py` (HTTPS em `api.modrinth.com/v2`, sem query/fragment,
`.`/`..`, `%` no path, `\` ou não-ASCII/controle); `_fetch_version` valida a URL inicial antes do
`Request` e `ModrinthApi` valida a `base_url` pela mesma regra; o setup real e o job `publish`
continuam em P-20. Na Sessão 32 (PR #443) o `simplebutbetter` ganhou o ordenador de contêineres
(P-16, ADR 0012): payload booleano `simplebutbetter:sort`, `SortRules`/`SortServer` autoritativos
(merge por item+componentes, ordem por id, linhas/colunas, grade 9×N/9×3/5×1/3×3), dois botões
20×20 (`⇄`/`⇅`) acima da moldura com fallback à direita/topo, testes JUnit e `MinecraftTestSupport`
ligando componentes de item no bootstrap; conferência visual e limites (sem cooldown, subclasse
modada, fiação `register`/`onInitialize`/outros viewers) em P-16/P-12/P-13. Na Sessão 33 (PR #466) entraram os dois testes de lacuna de P-06 do `checkpoint` (restore em repo legado `versoes` criando lateral e reuso de id/nome `Timeline N` após consumir lateral), provados por 3 mutações; o resto de P-06 continua manual. Na Sessão 34 (PR #470) `PendingRestore.moveIntoPlace` ganhou costura `MoveOperation` e testes para o fallback `AtomicMoveNotSupportedException`; `PendingRestoreApplier.apply` teve o ramo `RuntimeException` do delete do pending coberto por git falso em JVM filha (limite: a fiação `write`→`Files::move` não é provada e fiação Fabric/`CheckpointServer` segue sem asserção). Na Sessão 35 (PR #474) o módulo `visual` ganhou **ItemPhysic Lite** 1.6.13 e **CreativeCore** 2.14.28 (instalados só no cliente pelo `side = "client"`) para P-17 (ADR 0013): item 2D dropado no chão fica deitado e parado, só efeito visual; no ar/água o mod tomba/usa viscosidade do fluido; a conferência visual no Prism fica em P-17.** Na Sessão 36 (P-22, ADR 0014) entrou a publicação no **CurseForge**: `tools/curseforge.py` + `project/curseforge.toml` + job `publish_curseforge` no `Pack` (modpack parcial com o que existe no CF + `checkpoint`/`simplebutbetter`; upload não idempotente, checagem de duplicata via Core API; setup dos 3 projetos/segredos e primeiro upload real ainda com o dono; P-22 aberta). Na Sessão 37 (PR #501) as consultas GET à API do Modrinth no `.mrpack` (`tools/mrpack.py`) e na publicação (`tools/modrinth_publish.py`) passaram a repetir até 3 tentativas com backoff 1s/2s em erro transitório (429/5xx, `URLError`/`TimeoutError`/`OSError`/`HTTPException`), sem repetir POST nem erros não transitórios e sem `Retry-After` na Sessão 37 (lido desde a Sessão 40, PR #532); `tools/modrinth_url.py` concentra `is_retryable_status`/constantes de retry. Na Sessão 38 (P-07, PR #515) o `checkpoint` passou a rodar `git gc --auto --quiet` best-effort depois de Save com mudanças (após `rev-parse HEAD`) e de Delete commits (após `update-ref` e limpeza de screenshots), com `[maintenance] auto = false` e `[gc] autoDetach = false` no config canônico (o `git commit` não dispara mais `maintenance run --auto --detach`); usa os limiares padrão do git e falha só loga aviso (`CheckpointStore.maybeRunAutoGc`); P-07 continua aberta para medição em mundo real, limiar/`--prune=now` e `.git/index.lock`. Na Sessão 39 (PR #524) `PendingRestore` ganhou a costura package-private `writeMove` e o teste `writeFallsBackToNonAtomicReplaceWhenAtomicMoveIsUnsupported` cobre `write` → fallback `REPLACE_EXISTING` (2 mutações mortas); `CheckpointChrome.footerPanel` extraiu a geometria do rodapé e `CheckpointChromeTest` cobre seus limites (5 mutações mortas; a linha de desenho de `footer` segue sem teste unitário); o P-21 perdeu a afirmação defasada de `listTop`/`listHeight`. Na Sessão 40 (P-20, PR #532) os GET transitórios de `mrpack.py` e `modrinth_publish.py` passaram a ler `Retry-After` (delay-seconds ou data HTTP, teto 10 s, fallback no backoff 1s/2s; inválido/ausente sem exceção, `int` só sobre dígitos já sem zeros à esquerda; header só em 429/5xx de GET; POST e status não retryável sem retry; transporte injetado da publicação agora `(status, headers, payload)`), com 12 testes novos (258 no total) e 16 mutações mortas. Na Sessão 41 (P-20, PR #549) `mrpack._download_bytes` passou a repetir GET transitório do CDN (3 tentativas, backoff 1s/2s, `Retry-After` só em 429/5xx de `HTTPError` com teto 10s; sem retry de 4xx≠429/`ValueError`/`_CdnUrlError`/`_DownloadLimitError`; `HTTPError` fechado best-effort; `Request` novo por tentativa), com 10 testes novos (269 no total; 259 antes) e 10 mutações mortas. Na Sessão 42 (P-19, PR #560) `tools/site.py` passou a recusar symlink em componentes intermediários de `mods/<id>/src/...` e `versions/<mc>/...` (`_reject_symlink_components` em `_own_mods`, `_profile_modules` e `_source_origins`), com 5 testes novos (274 no total) e 6 mutações mortas; P-19 fica só com a conferência manual (navegador/Pages). Na Sessão 43 (P-20, PR #567) o caminho `sha256` de `tools/mrpack.py` passou a guardar o primeiro erro de download e mostrar `não consegui conferir o sha256 da versão ...` (com `from download_error`) em vez de "nenhum arquivo ... bate com o hash", com 5 testes novos (279 no total) e 4 mutações mortas; o setup real do Modrinth segue em P-20. Na Sessão 44 (P-12/P-16, PR #572) o `simplebutbetter` ganhou 5 testes de caracterização (anotações `@Accessor`/`@Invoker` das 4 interfaces mixin, `SortClient.updatePositions` em 3 cenários e `SimpleButBetterMod.onInitialize`/handlers de reroll e sort via `server.execute`), sem mudar produção, com 10 mutações mortas (129 testes no módulo); `onInitializeClient`/`ScreenEvents` e a conferência no Prism seguem em P-12/P-16. Na Sessão 45 (P-21, PR #583) `CheckpointChromeTest` cobriu o desenho de `CheckpointChrome.footer` com `GuiGraphicsExtractor` mockado (`mockito-core:5.18.0` só em `testImplementation` no `checkpoint`), com 4 testes novos (273 no `checkpoint`) e 3 mutações mortas; na Sessão 46 (P-21, PR #587) cobriu também `panel`, `header`, `note` e `dashedLine` com 9 testes novos (282 no `checkpoint`) e 6 mutações mortas; na Sessão 47 (P-21, PR #594) o `simplebutbetter` ganhou 3 testes de caracterização do desenho de `SimpleButBetterClient.drawControlsChrome` (agora package-private) com `GuiGraphicsExtractor` mockado (132 testes no módulo; 10 mutações mortas), sem mudar comportamento, e a fiação `onInitializeClient`/`ScreenEvents` segue sem teste; a conferência visual no Prism segue em P-21. Na Sessão 48 (2027-01-01) o dono reportou o primeiro uso real do `checkpoint` em servidor dedicado **Crafty** (sem detalhar passos; Go back não testado) e pediu para editar commits — texto e foto — em P-23. Na Sessão 49 (P-23, PR #606) o singleplayer ganhou edição de checkpoint: rótulo em `.git/checkpoint-meta/names` sem reescrever o commit (`listCheckpoints`/`checkpointAt`/`resolveCheckpoint`), troca da foto por nova captura, `EditCheckpointFlow`/`EditCheckpointScreen`, botão `Edit` na linha secundária (3 botões com paginação, só local) e limpeza de rótulos órfãos no Delete; 310 testes no `checkpoint` e 14 mutações mortas. Na Sessão 50 (P-23, PR #621) saiu a edição remota/Crafty: protocolo `EDIT` (kind 10) com `FEATURE_EDIT=4`/`FEATURES=7`, `handleEdit` (Main/laterais, nome/preview 320×180 ≤256 KiB, regras de resultado parcial do local), `RemoteCheckpointClient.edit` (chunks no upload), `EditCheckpointScreen` remoto com `EditCheckpointFlow.remoteResult/remoteEditVisible/photoCaptureAllowed`, botão Edit remoto no layout de 3 botões e timeout de 30 s documentado no ADR 0004; 323 testes no `checkpoint` e 17 mutações mortas; P-23 fica aberta só pela conferência manual no Prism/Crafty. Na Sessão 51 (PR #639) a fiação client do `simplebutbetter` ganhou `ClientWiringTest` (11 testes de fiação; 143 no módulo) cobrindo `onInitializeClient`, eventos por tela, clique manual e resize do reroll/sort; no mesmo PR o `SortClient` passou a registrar `beforeExtract`/`remove` em todo `AFTER_INIT` (antes o `if (first)` perdia os handlers no resize); 16 mutações mortas; os limites (despacho direto sem `ScreenMixin`, `ScreenExtensions` impl do Fabric, registro global sem unregister) e a conferência no Prism/Crafty ficam em P-12/P-13/P-16/P-21. Na Sessão 52 (PR #656, P-07) o timeout do git do `checkpoint` passou a matar a árvore de processos conhecida (descendentes e netos) e a remover o `.git/index.lock` criado pelo próprio comando (`add`/`commit`/`read-tree`) só quando não existia antes, é arquivo regular sem symlink (`NOFOLLOW_LINKS`) e todos os descendentes conhecidos morreram; `GIT_OPTIONAL_LOCKS=0` no ambiente do git; 5 testes novos (328 no `checkpoint`; rodada vermelha só com os 3 primeiros: 1 falhou e 2 passaram de primeira) e 9 mutações mortas; ficam fora `gc.auto`/`--prune=now`, gc assíncrono, lock antigo de crash, corrida com git externo na janela, ramo `allDead=false`, re-snapshot de neto tardio e Windows. Na Sessão 53 (PR #666, P-07) o `checkpoint` passou a usar índice Git privado em `.git/checkpoint-meta/index` (`GIT_INDEX_FILE`; `.git/index` legado fica intocado e ferramentas Git externas no mundo precisam de `GIT_INDEX_FILE=.git/checkpoint-meta/index` para ver o estado do mod); o lock do timeout passou a `.git/checkpoint-meta/index.lock` (mensagem nesse caminho) e a corrida com `.git/index.lock` externo fica fechada; mundo legado sem índice privado coberto por testes (restore no mesmo HEAD, restore antigo e save direto); 6 testes novos (334 no `checkpoint`) e 9 mutações mortas; TOCTOU validação→uso de `checkpoint-meta` e Windows seguem como limites. Na Sessão 56 (PR #690, P-07) os `createDirectory` restantes de `checkpoint-meta` (`screenshotsDir` meta/screenshots, `writeTimelineMetadata`, `writeNameMetadata`) e `ensureCheckpointMetaDirectory` passaram a usar `ensureNormalDirectory` com costura `DirectoryCreator`: em `FileAlreadyExistsException` revalidam `NOFOLLOW_LINKS` e só aceitam diretório normal, mantendo as mensagens de `IllegalArgumentException` e os `GitException` de envelope; 6 testes novos (355 no `checkpoint`) e 10 mutações mortas; ficam fora `.git/checkpoint-hooks` (`ensureHelperFiles`), o caso de pasta criada e removida antes da revalidação (fecha em `IllegalArgumentException` com mensagem imprecisa), TOCTOU posterior e os demais limites da P-07. Na Sessão 57 (PR #703, P-07) `ensureHelperFiles` passou a usar `ensureNormalDirectory` + `directoryIsEmpty` para `.git/checkpoint-hooks`: corrida com diretório normal vazio é aceita e symlink/arquivo/não vazio seguem `IllegalArgumentException` com a mensagem atual; 3 testes novos (358 no `checkpoint`) e 3 mutações mortas; `directoryIsEmpty` segue symlink após a revalidação (limite TOCTOU posterior) e o caso de pasta removida entre `EEXIST` e revalidação ~~segue limite~~ foi corrigido na Sessão 58 (PR #707). Na Sessão 58 (PR #707, P-07) `ensureNormalDirectory` faz até 3 tentativas de criação (total, incluindo a inicial) quando o `FileAlreadyExistsException` chega com o caminho ausente na rechecagem, valida na hora se existe e, após o limite, mantém a recusa fechada com a mensagem atual; 2 testes novos (360 no `checkpoint`) e 6 mutações mortas; ficam o churn persistente (3 tentativas seguidas sumindo, ainda com a mensagem imprecisa) e os demais limites de P-07. Na Sessão 59 (PR #714, P-10/P-07) o mesmo retry limitado (3 tentativas totais, costura `DirectoryCreator`) chegou ao `PendingRestore.ensureDirectory` (`config/` e `checkpoint/`): 5 testes novos em `PendingRestoreTest` (365 no `checkpoint`), incluindo 3 do ramo pós-limite (diretório normal vence na 3ª tentativa; symlink e arquivo na 3ª recusados), e 7 mutações válidas mortas (a m04 original não compilou por chave a mais no patch e foi refeita como m04b); ficam churn persistente de 3+ tentativas, `Files.createDirectories(serverDir)`, TOCTOU posterior e os demais limites de P-10/P-07.

## O que é

Repositório/projeto `oficina`, guarda-chuva das ideias de Minecraft do dono. O modpack publicado
é o **Vanilla But Better** (slug/arquivo `vanilla-but-better`; ADR 0011), um modpack modular
pessoal para Minecraft Java 26.4.1 com Fabric, publicado pelo GitHub Pages e sincronizado
automaticamente no Prism Launcher. Um mesmo repositório guarda o núcleo e vários módulos
(mods/configs/resource packs); um perfil escolhe quais módulos entram no pack publicado.

## Decisões vigentes

- **Nome/repo/licença:** repositório/projeto `masterlxz/oficina` (guarda-chuva), público, MIT
  só para nosso conteúdo; mods de terceiros referenciados no Modrinth (ADR 0001). O modpack
  exibido é **Vanilla But Better** (slug/arquivo `vanilla-but-better`; ADR 0011); repo, Pages,
  site e mods próprios continuam `oficina`.
- **Loader/versão:** Minecraft 26.4.1 + Fabric 0.20.1 (Fabric estável na versão; NeoForge em
  beta e Forge sem versão recomendada em 2026-12-29).
- **Layout:** `versions/26.4.1/` com `pack.toml` fonte, `core/`, `modules/<id>/`,
  `profiles/<perfil>.toml`; `tools/compose.py` compõe e roda `packwiz refresh` (ADR 0001).
- **Sem `[option]`:** ligar/desligar módulo é via perfil; o modo opcional do packwiz é por
  arquivo e interfere no pré-lançamento (medido na v0.5.14 do instalador).
- **Distribuição:** `packwiz-installer-bootstrap` v0.0.3 no pré-lançamento do Prism apontando
  para o Pages; Actions/Pages autorizados pelo dono (2026-12-29).
- **Conteúdo atual do pack:** `core` = Fabric API + Sodium (Sodium subiu para `core/` na
  Sessão 12 porque o Iris, do `visual`, exige); módulos `performance` (Lithium,
  ImmediatelyFast, FerriteCore, BadOptimizations), `qol` (ModMenu, Placeholder API, Mouse
  Tweaks, Jade, AppleSkin) e `visual` (Iris, LambDynamicLights, ItemPhysic Lite + CreativeCore,
  Faithful 64x, Isometric Cubic
  Sun & Moon, Low Fire, Low Shield, Fancy Items+/Fancy Glint+, Default Dark Mode, TrueLightFX
  Lite — ADR 0007, ADR 0013);
  perfil `padrao` = os três. Instalador fixado: bootstrap v0.0.3 + `packwiz-installer.jar`
  v0.5.14 com `--bootstrap-no-update --bootstrap-main-jar` e hashes no README.
- **Mod próprio `checkpoint` (ADR 0002, ADR 0003, ADR 0004, ADR 0009):** código em
  `mods/checkpoint/` (Gradle/Fabric Loom, Java 25); `git` do sistema dentro de
  `saves/<mundo>/.git`; `Main` é sempre a timeline atual e futuros antigos viram timelines
  laterais (`refs/checkpoint/timelines/tN`, nomes em `.git/checkpoint-meta/timelines`); voltar
  para checkpoint antigo move `Main` e preserva o topo antigo como lateral `Timeline N`, sem
  commits automáticos; trocar timeline consome a lateral escolhida; renomear só laterais;
  excluir um checkpoint trunca ele e os mais novos (primeiro commit esvazia a timeline);
  comandos `/checkpoint` removidos; tela repaginada (abas Main/laterais, `Current` com borda
  verde, 3 checkpoints por página, commits da lateral em leitura, Rename de lateral, Switch,
  Delete commits com confirmação, screenshot opcional no Save com miniatura
  no cartão via `.git/checkpoint-meta/screenshots/<hash>.png` fora do commit; no singleplayer
  com o mundo aberto, voltar/trocar sai para o título, aplica com o mundo fechado, reabre o
  mundo e mostra o resultado no chat, com tela de erro **Open world**/**Back to title** em
  falha) na tela inicial e no menu de pausa; interface e código em inglês; o jar é compilado
  pelo workflow `Pack`, baixado pelo pack no Pages e também sai como artefato `checkpoint-jar`
  para o servidor dedicado/Crafty. Mundos com `.git` da versão anterior (`versoes`) continuam
  abrindo. No servidor dedicado (Fatia 4b-1), a tela remota no menu de pausa lista
  timelines/checkpoints e oferece Save para op via payloads Fabric (sem comandos; permissão
  `COMMANDS_GAMEMASTER` em cada pedido; lista em chunks com teto; singleplayer/LAN local
  intactos). Na Sessão 20 (Fatia 4b-2) Go back/Switch remotos agendam restore/switch no
  `pending-restore.txt` v2 aplicado no `SERVER_STOPPED`; na Sessão 21 (Fatia 4b-3) Rename e
  Delete remotos executam na hora no servidor (metadado/refs, sem pendente/restart; protocolo
  v1 com kinds RENAME/DELETE); na Sessão 22 (Fatia 4b-4a) o botão **Checkpoints** só aparece
  para op depois do handshake `CAPABILITY` (não-op não vê o botão; timeout de 5 s vira modo
  legado); na Sessão 22 (Fatia 4b-4b) o Save remoto ganhou screenshot opcional (preview
  320×180 ≤ 256 KiB) e a lista remota ganhou miniaturas 32×18 (`THUMBNAILS`). Falta exercitar
  no Prism/Crafty (P-06/P-10).
- **Mod próprio `simplebutbetter` (ADR 0005, ADR 0006, ADR 0012):** `mods/simplebutbetter/`, Fabric
  26.4.1/Java 25; nas telas de `ChestMenu`/`ShulkerBoxMenu`/`HopperMenu`/`DispenserMenu`, dois
  botões 20×20 (`⇄` linhas, `⇅` colunas) ordenam o conteúdo do contêiner no servidor (merge por
  item+componentes, id crescente estável, grade 9×N/9×3/5×1/3×3; inventário do jogador e menus
  modados fora; conferência visual no Prism em P-16). Na tela de troca, três botões 20x20 na coluna direita (`⇄` manual, modo
  `=`/`≤`/`*`, auto `▶`/`■`, tooltips literais em inglês, sem keybind/config/mensagens). Rerola
  ofertas vanilhas de villager (profissão válida, nível 1, XP 0, nenhuma oferta usada) e
  wandering trader (nenhuma oferta usada) antes da primeira troca, devolve itens das slots,
  esconde os controles quando travado e valida tudo no servidor. O auto-reroll usa como alvo o
  snapshot da oferta selecionada (3 modos, custos base), repete o payload vazio a cada 4 ticks
  do cliente e para ao casar/travar/fechar; sem teto e sem campo livre de item/preço (alvo
  possível por construção). O jar é compilado pelo workflow `Pack`, vai pelo pack no Pages e
  também sai como artefato `simplebutbetter-jar`.
- **Servidor dedicado (ADR 0004, ADR 0009):** `environment: "*"` no mesmo jar; os comandos
  `/checkpoint` foram removidos na Fatia 1 do multiverso. No dedicado, a tela remota no menu de
  pausa (4b-1) lista timelines/checkpoints e faz Save para op; Go back/Switch remotos (4b-2)
  agendam restore/switch em `config/checkpoint/pending-restore.txt` (v2; v1 ainda lido),
  aplicados no `SERVER_STOPPED` com mundo fechado/`session.lock` liberado como no singleplayer
  (restore preserva o topo da Main como lateral; switch consome a lateral e preserva o topo
  atual como lateral nova); o restart é do Crafty (pendente aplicado só em parada graciosa;
  crash/kill deixa o pendente armado para a próxima parada graciosa; pedido novo sobrescreve o
  anterior). Na Sessão 21 (Fatia 4b-3) Delete commits e Rename remotos executam na hora no
  servidor (sem pendente/restart; alvo/hash/nome revalidados no servidor). Na Sessão 22 (Fatia
  4b-4a) o botão **Checkpoints** só aparece para op via handshake `CAPABILITY` (não-op não vê
  o botão; timeout de 5 s vira modo legado); na Sessão 22 (Fatia 4b-4b) o Save remoto ganhou
  screenshot opcional (preview 320×180 ≤ 256 KiB) e a lista remota ganhou miniaturas 32×18. O
  teste no Crafty real fica em aberto (P-10).

## Stack

- Python 3.11+ stdlib (`tomllib`, `unittest`) para `tools/compose.py`.
- packwiz (Go, MIT) construído no CI a partir do commit fixado
  `170b22d785959dda5876b54b7f16e1b807a57fb6`; `packwiz-installer-bootstrap` v0.0.3 no Prism.
- GitHub Actions + GitHub Pages.
- Minecraft 26.4.1, Fabric 0.20.1, Java 25; mods próprios em Java/Gradle com Fabric Loom 1.20.2
  e o `git` do sistema no `PATH`.

## Fora de escopo agora

zip pronto de instância Prism, texturas próprias (resource pack nosso como pasta), outras versões do
Minecraft; publicar recursos de terceiros no Modrinth (o `.mrpack` e os mods próprios saem pelo job
`publish` do `Pack`; ver ADR 0010, README e P-20); restaurar direto pelo menu de
pausa sem sair do mundo; hospedagem gerenciada/outro loader.
