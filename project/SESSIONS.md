# Log de sessões

> Mais recente no topo.

### 2027-01-02 — Sessão 59 (P-10/P-07: retentativa em `PendingRestore.ensureDirectory`)

- **Pedido/decisão**: o dono aprovou a recomendação ("segue a recomendação", sessão individual e curta): aplicar em `PendingRestore.ensureDirectory` (`PendingRestore.java:164-192`) o mesmo retry limitado da Sessão 58 quando `FileAlreadyExistsException` chega e o diretório some antes de `isUnsafeDirectory` (antes falhava com `IllegalArgumentException("The pending action folder is not a normal directory.")`); total de 3 tentativas, preservando a mensagem existente (sem texto novo de UI). Fora de escopo: `Files.createDirectories(serverDir)` (linha 158, ancestral permite symlink por design), TOCTOU posterior/replacing between check and I/O, vão de `ensureParentDirectory`, gc/lock/timeout/Windows, Prism/Crafty.
- **Feito (PR #714, commits `57a659c`→`b0d7c92` + registro)**: `PendingRestore` ganhou a costura package-private `DirectoryCreator` (`static createDirectory = Files::createDirectory`, como `writeMove`) e `MAX_DIRECTORY_CREATE_ATTEMPTS = 3` (total, incluindo a inicial); `ensureDirectory` passou a: se existe (`NOFOLLOW_LINKS`) valida (`isUnsafeDirectory`) e retorna/recusa; senão cria pela costura; em `FileAlreadyExistsException` segue para a próxima volta (se o vencedor existe, o topo valida; se sumiu, retenta); esgotadas as 3, `isUnsafeDirectory` lança a mensagem existente se ausente/symlink/arquivo, ou retorna se diretório normal. Testes em `PendingRestoreTest` (5 novos; 365 no `checkpoint`): `writeRetriesWhenConcurrentlyCreatedConfigDirectoryDisappearsBeforeRevalidation`, `writeStopsRetryingWhenConcurrentlyCreatedConfigDirectoryKeepsDisappearing`, e pós-revisão `writeReusesDirectoryThatWinsOnLastAttempt`, `writeRejectsSymlinkWinnerThatAppearsOnLastAttempt`, `writeRejectsFileWinnerThatAppearsOnLastAttempt`; import simples de `FileAlreadyExistsException` corrigido. PENDING (P-07/P-10, cabeçalho atualizado de Sessão 57 para 59), OVERVIEW.
- **Testes/CI**: rodada vermelha `57a659c` (testes + costura sem uso na produção): `Pack` 53343053051 falhou / `CI Private Files` 53343052927 verde; os 2 testes novos falharam por `AssertionFailedError` (`PendingRestoreTest.java:278` e `:301`). Verde `7428ff3`: `Pack` 53343391660 / `CI Private Files` 53343391672 (`362 PASSED`). Delta só de teste pós-review `b0d7c92` (3 testes novos + import): `Pack` 53344135590 / `CI Private Files` 53344135607 (**365 PASSED**). Os 3 testes adicionados depois não tiveram rodada vermelha própria (versão final sem vermelha medida; prova nas mutações).
- **Revisões**: `security-auditor` (`/tmp/opencode/oficina-p59-pending-dir-race/relatorio-security.md`): sem achados; só sugestão de estilo do import qualificado em `PendingRestoreTest.java:298` (aplicada em `b0d7c92`). `adversarial-reviewer` (`/tmp/opencode/oficina-p59-pending-dir-race/relatorio-adversarial.md`): sem crítico; importante 1 era lacuna de teste no ramo pós-limite (ausente/symlink/arquivo/diretório normal) — fechada em `b0d7c92` com 3 testes (delta só de teste, dispensa releitura pelo AGENTS §8); sugestão 2 (remover o bloco `Files.exists` do topo do laço) não aplicada e classificada como equivalente por leitura, não provada por mutação (só faria syscalls extras; symlink/arquivo continuam recusados no topo ou na checagem final); sugestão 3 aplicada (import).
- **Mutações**: PRs rascunho `mut/p59-m01-validate-on-eexist`..`m08-post-loop-symlink-only` (#715–#722) e refeita `mut/p59-m04b-remove-post-loop-check` (#723), base `fix/p10-pending-dir-disappeared` em `b0d7c92` (patches/previsão em `/tmp/opencode/oficina-p59-pending-dir-race/`), fechados por `fechar-mutacoes.sh`; **7 mutações válidas mortas** (lidas por `ci-falhas-lote.sh ... 715 722 Pack` e `723 723 Pack`): m01 #715 `6cb5661` run 53344589572 validação incondicional no catch → 5 previstos/caíram 5 (`writeRetries...`, `writeStops...`, `writeReusesDirectoryThatWinsOnLastAttempt`, `writeRejectsSymlink...`, `writeRejectsFile...`); m02 #716 `8d24643` run 53344601614 constante 2 → 4 previstos/caíram 4 (`writeStops...`, 3 pós-limite); m03 #717 `24a1f26` run 53344612204 laço `<=` → previsão dizia 4, caiu só `writeStopsRetrying...` (nos outros 3 a 4ª volta revalida no topo do laço sem chamar o seam, então `attempts` continua 3; mutação morta); m04 #718 `188e8af` run 53344625539 **não conta** (erro de compilação `class, interface, enum, or record expected` em `PendingRestore.java:274`, chave a mais no patch; nenhum teste rodou), refeita como m04b #723 `12a7ec3` run 53345162513 remove checagem final → 3 previstos/caíram 3 (`writeStops...`, symlink, arquivo); m05 #719 `6bb6faf` run 53344636388 costura trocada por `Files.createDirectory` → 5 previstos/caíram 5; m06 #720 `1ab6459` run 53344647202 pós-laço sempre lança → 1 previsto/caiu 1 (`writeReusesDirectoryThatWinsOnLastAttempt`); m07 #721 `313765b` run 53344657214 pós-laço só checa ausência (`!exists`) → 2 previstos/caíram 2 (symlink, arquivo); m08 #722 `8169341` run 53344667392 pós-laço só checa symlink → 2 previstos/caíram 2 (`writeStops...`, arquivo). Nenhum sobrevivente; sem necessidade de `workflow_dispatch`.
- **Não verificado**: Windows/git fora do CI; corrida real entre processos (testes usam a costura `DirectoryCreator`); churn persistente de 3+ tentativas ainda cai em `IllegalArgumentException` com a mensagem imprecisa de "not a normal directory"; `Files.createDirectories(serverDir)`, TOCTOU posterior/replacing between check and I/O e o vão de `ensureParentDirectory` (config some depois da checagem inicial → `NoSuchFileException`) seguem sem teste/decisão; equivalência da remoção do bloco de existência no topo do laço é por leitura, não provada; os 3 testes pós-review não tiveram rodada vermelha própria; Java/Gradle só no CI (ADR 0020).
- **Fica**: P-07 e P-10 abertas pelos limites residuais (churn persistente/mensagem, TOCTOU posterior/`directoryIsEmpty`, `Files.createDirectories(serverDir)`, vão de `ensureParentDirectory`, gc/limiar/`--prune=now`/gc assíncrono, timeout 30 s do DELETE, lock antigo de crash, Windows/git antigo, medição em mundo real, Prism/Crafty); P-01/P-06/P-12–P-17/P-19/P-21/P-23 manuais/setup; P-20/P-22 setup; P-02/P-09. Produto da vez (anchor): nada.

### 2027-01-02 — Sessão 58 (P-07: retentativa quando a pasta some entre `EEXIST` e revalidação)

- **Pedido/decisão**: na abertura o dono seguiu a recomendação (individual, curta): fechar o resíduo de P-07 em `CheckpointStore.ensureNormalDirectory` (`CheckpointStore.java:455`), onde pasta criada e removida entre `FileAlreadyExistsException` e a revalidação caía em `IllegalArgumentException` com mensagem imprecisa; escolhido retry limitado a 3 tentativas (total, incluindo a inicial), preservando a mensagem existente (sem texto novo de UI). Fora de escopo: TOCTOU posterior, `directoryIsEmpty` seguindo symlink após revalidação, `PendingRestore`, gc/lock/timeout/Windows, Prism/Crafty.
- **Feito (PR #707, commits `a967015`→`99a831e` + registro)**: `ensureNormalDirectory` ganhou `MAX_DIRECTORY_CREATE_ATTEMPTS = 3` (total de tentativas) e laço: se o caminho existe (`NOFOLLOW_LINKS`), valida com `requireNormalDirectory`; senão cria; em `FileAlreadyExistsException`, se o caminho existe valida na hora, senão retenta; esgotadas as 3 tentativas chama `requireNormalDirectory` (recusa fechada com a mensagem existente). 2 testes novos (360 no `checkpoint`): `saveCheckpointRetriesWhenConcurrentlyCreatedMetaDirectoryDisappearsBeforeRevalidation` (pasta criada/removida na 1ª tentativa, 2ª cria e Save conclui) e `saveCheckpointStopsRetryingWhenConcurrentlyCreatedMetaDirectoryKeepsDisappearing` (3 tentativas, `IllegalArgumentException` com `META_NOT_NORMAL_MESSAGE`, pasta ausente); PENDING (P-07), OVERVIEW.
- **Testes/CI**: rodada vermelha `a967015`: `Pack` 53331972686 falhou / `CI Private Files` 53331972799 verde; os 2 testes novos falharam, 1 por `IllegalArgumentException` (`CheckpointStoreTest.java:2904`, pasta ausente na revalidação antiga) e 1 por `AssertionFailedError` (`:2940`, `attempts` 1 em vez de 3). Verde `3b87d65`: `Pack` 53332286854 / `CI Private Files` 53332286783 (`360 PASSED` no `checkpoint`). Delta só de comentários `99a831e`: `Pack` 53332920911 / `CI Private Files` 53332920914 verdes.
- **Revisões**: `security-auditor` (`/tmp/opencode/oficina-p58-dir-race/relatorio-security.md`): sem crítico/alto/médio/importante; sugestão baixa opcional da mensagem imprecisa após 3 tentativas (limite residual registrado na P-07). `adversarial-reviewer` (`/tmp/opencode/oficina-p58-dir-race/relatorio-adversarial.md`): sem crítico; importante 1 era o registro PENDING/OVERVIEW/SESSIONS defasado (atualizado neste commit de registro); sugestões 1 e 2 aplicadas em `99a831e` (comentários no `catch` e na constante; sem mudança de lógica, delta de comentário dispensa releitura pelo AGENTS §8); sugestão 3 (teste de 2 desaparecidas + 3ª cria) não aplicada (laço uniforme; contagem exata presa no teste 2).
- **Mutações**: 6 PRs rascunho `mut/m01-validate-on-eexist`..`m06-direct-create` (#708–#713, base `fix/p07-directory-disappeared-race` em `99a831e`; patches/previsão em `/tmp/opencode/oficina-p58-dir-race/`), fechados por `fechar-mutacoes.sh`; **6 mortas**, todas com os nomes previstos (lidas por `ci-falhas-lote.sh ... 708 713 Pack`): m01 #708 `2a7a235` run 53333240041 validação incondicional no catch → 2 novos (`saveCheckpointRetries...`, `saveCheckpointStops...`); m02 #709 `8de922a` run 53333250511 constante 2 → `saveCheckpointStops...`; m03 #710 `f403dbf` run 53333260779 laço `<=` (4 tentativas) → `saveCheckpointStops...`; m04 #711 `391e593` run 53333271549 guarda de existência invertida → 2 novos; m05 #712 `9a511fe` run 53333281199 fallback `return` → `saveCheckpointStops...`; m06 #713 `b05adc2` run 53333292194 costura trocada por `Files.createDirectory` → 11 previstos (5 reuse antigos de hooks/meta/screenshot/restore/edit, `concurrentSymlinkHooks...`/`concurrentNonEmptyHooks...`, `concurrentSymlinkCreation...`/`concurrentFileCreation...` e os 2 novos). Nenhum sobrevivente; sem necessidade de `workflow_dispatch`.
- **Não verificado**: Windows/git fora do CI; corrida real entre processos (testes usam a costura `DirectoryCreator`); churn persistente de 3 criações/remoções seguidas ainda cai em `IllegalArgumentException` com mensagem imprecisa de "not a normal directory" (limite residual em P-07); TOCTOU posterior, `directoryIsEmpty` seguindo symlink, `PendingRestore` e demais limites de P-07; Java/Gradle só no CI (ADR 0020).
- **Fica**: P-07 aberta pelos limites residuais (churn persistente + mensagem imprecisa, TOCTOU posterior/`directoryIsEmpty`, gc/limiar/`--prune=now`/gc assíncrono, timeout 30 s do DELETE, lock antigo de crash, Windows/git antigo, medição em mundo real); P-01/P-06/P-10/P-12–P-17/P-19/P-21/P-23 manuais/setup; P-20/P-22 setup; P-02/P-09. Produto da vez (anchor): nada.

### 2027-01-02 — Sessão 57 (P-07: corrida na criação de `.git/checkpoint-hooks`)

- **Pedido/decisão**: na abertura o dono disse "bora continuar"; recomendei (individual, curta) fechar o último `Files.createDirectory` direto do `checkpoint` (`.git/checkpoint-hooks`, `ensureHelperFiles`, P-07) e o dono aprovou o plano ("sim"). Fora de escopo: pasta criada e removida entre `EEXIST` e revalidação, TOCTOU posterior, demais limites de P-07, Prism/Crafty.
- **Feito (PR #703, commits `7c76a8d`→`739fff7` + registro)**: `CheckpointStore.ensureHelperFiles` passou a chamar `ensureNormalDirectory(hooks, message)` (helper/costura `DirectoryCreator` da Sessão 56) e depois `if (!directoryIsEmpty(hooks)) throw IllegalArgumentException(message)`, preservando `IllegalArgumentException` (symlink/arquivo/não vazio) e `GitException("Could not prepare the world repository's internal files: ...")`; 3 testes novos (358 no `checkpoint`): `saveCheckpointReusesConcurrentlyCreatedHooksDirectory`, `concurrentSymlinkHooksDirectoryIsRejected` (alvo externo vazio), `concurrentNonEmptyHooksDirectoryIsRejected`; o teste pré-existente `doesNotRunHooksOrUseNonEmptyInternalHooksDir` passou a comparar a mensagem exata; PENDING (P-07), OVERVIEW.
- **Testes/CI**: rodada vermelha `7c76a8d`: `Pack` 53326096269, 3/3 testes novos falhando por `AssertionFailedError` (`saveCheckpoint...`, `concurrentSymlink...`, `concurrentNonEmpty...`). Verde `1139397`: `Pack` 53326405386 / `CI Private Files` 53326405387. Delta pós-review `739fff7` (só teste: comentário no `outside` e `assertEquals` da mensagem no teste pré-existente): `Pack` 53327085670 / `CI Private Files` 53327085653 (`success`).
- **Revisões**: `security-auditor` (`/tmp/opencode/oficina-p57-hooks-race/relatorio-security.md`): sem crítico/alto/médio; sugestão baixa de teste de arquivo comum em hooks (não aplicada; ramo compartilhado já coberto por `checkpoint-meta` e symlink em hooks) e limite `directoryIsEmpty` segue symlink após a revalidação (TOCTOU posterior). `adversarial-reviewer` (`/tmp/opencode/oficina-p57-hooks-race/relatorio-adversarial.md`): sem crítico/importante; sugestões 2 e 3 aplicadas em `739fff7` — **mudança minha, fora do plano, reversível** (comentário no `outside`, `assertEquals` da mensagem exata no pré-existente; custo de um commit de teste e rodada de CI); sugestão 1 (arquivo comum em hooks) não aplicada; delta só de teste dispensou releitura pelo AGENTS §8. Observação: troca de exceção na corrida symlink/arquivo/não vazio de `GitException` para `IllegalArgumentException` é coerente com o caminho pré-existente.
- **Mutações**: 3 PRs rascunho `mut/m01-hooks-direct`..`m03-wrong-message` (#704–#706, base `fix/p07-hooks-race` em `739fff7`; patches/previsão em `/tmp/opencode/oficina-p57-hooks-race/`), fechados por `fechar-mutacoes.sh`; **3 mortas** (lidas por `ci-falhas-lote.sh ... 704 706 Pack`): m01 #704 `6b3e6db` run 53327500061 caminho direto antigo → 3 novos; m02 #705 `3938e45` run 53327512988 sem `directoryIsEmpty` → `concurrentNonEmptyHooksDirectoryIsRejected` (o pré-existente `doesNotRunHooksOrUseNonEmptyInternalHooksDir` não caiu: `validateEmptyOptionalDir` o pega antes por defesa em profundidade — previsão dizia 2, caiu 1); m03 #706 `1a445eb` run 53327523973 mensagem trocada → `concurrentNonEmpty...`, `concurrentSymlink...` (o pré-existente também não caiu, mesma defesa em profundidade — previsão dizia 3, caíram 2). Nenhum sobrevivente; sem necessidade de `workflow_dispatch`.
- **Não verificado**: Windows/git fora do 2.56.1 do CI; concorrência real entre dois processos (testes usam a costura); TOCTOU posterior à revalidação e pasta removida entre `EEXIST` e a revalidação; cobertura direta do envelope `GitException` em `ensureHelperFiles` (catch inalterado, coberto por leitura); Java/Gradle só no CI (ADR 0020).
- **Fica**: P-07 continua aberta (pasta removida entre `EEXIST` e revalidação, TOCTOU posterior/validação→uso, gc/limiar/`--prune=now`/gc assíncrono, timeout 30 s do DELETE remoto, lock antigo de crash, Windows/git antigo, medição em mundo real); P-01/P-06/P-10/P-12–P-17/P-19/P-21/P-23 manuais/setup; P-20/P-22 setup; P-02/P-09. Produto da vez (anchor): nada.

### 2027-01-02 — Sessão 56 (P-07: corrida na criação de `checkpoint-meta`/`screenshots`)

- **Pedido/decisão**: na abertura o dono seguiu a recomendação (individual): fechar o resíduo de P-07 dos `createDirectory` de `checkpoint-meta` com `FileAlreadyExistsException` sem tratamento (`screenshotsDir` meta/screenshots, `writeTimelineMetadata`, `writeNameMetadata`; `ensureCheckpointMetaDirectory` já tratava). Plano aprovado ("sim") com costura `DirectoryCreator` + helper `ensureNormalDirectory`; fora de escopo `.git/checkpoint-hooks` (`ensureHelperFiles`), TOCTOU posterior, demais limites de P-07, Prism/Crafty.
- **Feito (PR #690, commits `66f21cf`→`d25dc99` + registro)**: `CheckpointStore` ganhou a costura package-private `static DirectoryCreator createDirectory = Files::createDirectory` (como `PendingRestore.writeMove`) e `ensureNormalDirectory` (`requireNormalDirectory` com `NOFOLLOW_LINKS`): se a pasta existe valida; se não, cria pela costura e, em `FileAlreadyExistsException`, revalida e aceita só diretório normal; `screenshotsDir` (meta e screenshots), `writeTimelineMetadata`, `writeNameMetadata` e `ensureCheckpointMetaDirectory` passaram a usar o helper, preservando as mensagens de `IllegalArgumentException` e os envelopes `GitException` (`Could not prepare...`, `Could not write...`). Testes novos (6; 355 no `checkpoint`): `saveCheckpointReusesConcurrentlyCreatedMetaDirectory`, `saveScreenshotReusesConcurrentlyCreatedMetaAndScreenshotsDirectories`, `restoreReusesConcurrentlyCreatedMetaDirectoryForTimelineMetadata`, `editCheckpointNameReusesConcurrentlyCreatedMetaDirectoryForNameMetadata`, `concurrentSymlinkCreationIsRejectedAtEveryCheckpointMetaDirectory` (4 cenários; alvo externo permanece vazio) e `concurrentFileCreationIsRejectedForCheckpointMetaDirectory`; PENDING (P-07), OVERVIEW.
- **Testes/CI**: rodada vermelha `66f21cf`: `Pack` 53316584728, 6 testes novos falhando por `AssertionFailedError` (nomes previstos; a costura ainda não era usada pela produção). `eec043e` falhou em 1 teste novo por defeito do teste (costura ficava ativa entre cenários do teste de symlink; `Pack` 53316917564), corrigido em `c458352` (`Pack` 53317251335 / `CI Private Files` 53317251435 verdes). Reforço de teste pós-review em `d25dc99`: `Pack` 53318058404 / `CI Private Files` 53318058507 (**355 PASSED no checkpoint**, 498 PASSED nos dois mods). Medição descartável da versão final dos testes sobre o esqueleto antigo: #702 (`fcb546f`, base `main`, `Pack` 53318526677) com os 6 nomes previstos; a #691 anterior usou base na branch da correção e testou o merge com o fix (verde inválido, `Pack` 53318085845), foi fechada.
- **Revisões**: `security-auditor` (relatório literal `/tmp/opencode/oficina-p56-concurrent-meta/relatorio-security.md`): sem crítico/alto/médio; 2 sugestões baixas (pasta criada e removida antes da revalidação cai em `IllegalArgumentException` fechado com mensagem imprecisa; costura estática é padrão do repo). `adversarial-reviewer` (`/tmp/opencode/oficina-p56-concurrent-meta/relatorio-adversarial.md`): sem crítico; importante I1 (vermelha não cobria a versão final do teste de symlink — medido em #702); sugestões de teste aplicadas em `d25dc99` — **mudança minha, fora do plano, reversível** (alvo externo vazio após cada recusa, `pngBytes` antes de mutar a costura, afirmação de arquivo regular no fim; custo: um commit de teste e uma rodada de CI a mais) —, delta só de teste dispensou releitura pelo AGENTS §8; S4 (constantes de mensagem duplicadas na produção) não aplicado (fora do escopo mínimo).
- **Mutações**: 10 PRs rascunho `mut/m01-catch-rethrow`..`m10-screenshots-direct` (#692–#701, base `fix/p07-concurrent-meta-dirs` em `d25dc99`; patches/previsão em `/tmp/opencode/oficina-p56-concurrent-meta/`), fechados por `fechar-mutacoes.sh`; **10 mortas**, todas com os nomes previstos (lidas por `ci-falhas-lote.sh ... 692 701 Pack`): m01 #692 `f74ad9a` run 53318348087 catch relança EEXIST → 6 novos; m02 #693 `250f64b` run 53318359889 catch vazio → `concurrentSymlink...`, `concurrentFile...`; m03 #694 `7ba0bb9` run 53318370478 costura trocada por `Files.createDirectory` → 6 novos; m04 #695 `9306e0d` run 53318381640 segue symlink (`!Files.isDirectory(path)`) → `concurrentSymlink...`; m05 #696 `d44b419` run 53318397162 só `isSymbolicLink` → `concurrentFile...`; m06 #697 `d01ff90` run 53318409880 `writeNameMetadata` direto → `concurrentSymlink...`, `editCheckpointNameReuses...`; m07 #698 `6952634` run 53318422219 `writeTimelineMetadata` direto → `concurrentSymlink...`, `restoreReuses...`; m08 #699 `a4e3aab` run 53318434118 `ensureCheckpointMetaDirectory` direto → `concurrentSymlink...`, `saveCheckpointReuses...`; m09 #700 `10439e9` run 53318446880 mensagem de name trocada pela de timeline → `concurrentSymlink...`; m10 #701 `c03cf65` run 53318457035 `screenshotsDir` direto → 3 (`concurrentSymlink...`, `saveScreenshotReuses...` e, além da previsão, `concurrentFile...`). Nenhum sobrevivente; sem necessidade de `workflow_dispatch`.
- **Não verificado**: Windows/git fora do 2.56.1 do CI; cenário de pasta criada e removida entre `EEXIST` e a revalidação (não tratado, fecha em `IllegalArgumentException` com mensagem de "not normal directory"; sugestão do security); concorrência real com dois processos (testes usam a costura); TOCTOU posterior à aceitação da pasta; Java/Gradle só no CI (ADR 0020).
- **Fica**: P-07 continua aberta pelos demais limites (`ensureHelperFiles`/`.git/checkpoint-hooks`, gc/limiar/`--prune=now`/gc assíncrono, timeout 30 s do DELETE remoto, lock antigo de crash, TOCTOU posterior/validação→uso, Windows/git antigo, medição em mundo real); P-01/P-06/P-10/P-12–P-17/P-19/P-21/P-23 manuais/setup; P-20/P-22 setup; P-02/P-09. Produto da vez (anchor): nada.

### 2027-01-02 — Sessão 55 (P-10/P-23: suporte real a repo Git SHA-256 e `PendingRestore` 40/64)

- **Pedido/decisão**: na abertura o dono seguiu a recomendação (individual): fechar a lacuna de repo SHA-256 (`PendingRestore` só aceitava 40 hex). Antes do plano, medi que `CANONICAL_CONFIG` reescrevia para `repositoryformatversion = 0` sem `[extensions]`, quebrando repo SHA-256 real (probe git 2.56.1); o dono escolheu a opção **A (suporte real)** e aprovou o plano ("sim"). Fora de escopo: mudar o default de novos mundos (continua SHA-1 salvo `GIT_DEFAULT_HASH=sha256`), limpar `GIT_DEFAULT_HASH`, UI, Prism/Crafty manual, outros itens de P-07/P-10/P-23.
- **Feito (PR #683, commits `7e57f83`→`0b50a05` + registro)**: `CheckpointStore` ganhou `canonicalConfig(boolean)` com dois configs canônicos fixos (SHA-1 idêntico byte a byte; SHA-256 com `[extensions] objectformat = sha256` e `repositoryformatversion = 1`) e `objectFormatFromRepository` (evidência em `refs/heads/main`, `packed-refs`, `refs/checkpoint/timelines/tN`, `pack-<40|64>.{pack,idx,rev}` e objetos soltos `xx/<38|62>`; prioridade fixa main→packed→timeline→pack→loose, menor nome por fonte, orçamentos 512 na raiz de `objects` e 4096 por fonte; estouro descarta a fonte; leituras com `readBoundedString`: config 64 KiB, ref/HEAD 256 B, packed-refs 64 KiB; `info/exclude` grande reescrito como `session.lock\n`, pequeno preservado). Em repo vazio sem refs/objetos o formato vem de `declaredObjectFormat` (parser de subconjunto da gramática do git: BOM único, aspas, comentários até `\n`, continuação `\`+LF/CRLF, escapes `\n \t \b \" \\`, CR final trimado, CR interior preservado, seção/key/subsection validadas, chave começa com letra; duplo BOM/sintaxe inválida → null). `PendingRestore.HASH_PATTERN` passou a aceitar 40 ou 64 hex (v1/v2). Testes: `defaultHashEnvCreatesAndUsesSha256Repo` (JVM filha com `GIT_DEFAULT_HASH=sha256`), `sha256WorldSupportsSaveListRestoreEditAndDelete`, `tamperedSha256ConfigKeepsSha256ObjectFormatAndSanitizes`, `sha256WorldWithMissingExtensionsConfigKeepsSha256FromRepository`, `sha256WorldWithPackedRefsKeepsFormatWhenConfigMissingExtensions`, `sha256WorldWithMainRefRemovedKeepsFormatFromObjects`, `sha1WorldWithConfigClaimingSha256KeepsSha1FromRepository`, `sha1RepoKeepsSha1CanonicalConfigWithoutExtensions`, `configObjectFormatParserFollowsGitSyntax` (tabela), `repositoryObjectFormatEvidenceUsesEachSourceDeterministically`, `oversizedConfigAndExcludeAreRewrittenCanonical`, `oversizedConfigInEmptySha256RepoFallsBackToSha1`, `sha256HashRoundTripsVersionTwoAndLegacyVersionOne` e `opGoBackSchedulesAndAppliesPendingRestoreInSha256World` (Go back + applier em mundo sha256); `PendingRestore` inválidos ampliados (41/42/48/62/63/65 e maiúsculo; read 41/42/63); helpers `gitAt`/`git` remoto limpam `GIT_*`. 349 testes no `checkpoint` (335 antes). ADR 0003/0004, PENDING (P-23), OVERVIEW.
- **Testes/CI**: rodada vermelha `7e57f83`: `Pack` 53262306789, 5 falhas (4 `AssertionFailedError` + 1 `IllegalArgumentException` de `PendingRestore.write` em `PendingRestoreTest`), `sha1Repo...` nasceu verde (caracterização). Verde `bcc73a5`: `Pack` 53262587777 / `CI Private Files` 53262587781 (341 PASSED). Rodada vermelha do delta `80f629c`: `Pack` 53263782449, 3 falhas por asserção (`configObjectFormatParserFollowsGitSyntax`, `sha1WorldWithConfigClaimingSha256KeepsSha1FromRepository`, `sha256WorldWithMissingExtensionsConfigKeepsSha256FromRepository`). `7e8fdff` **não compilou** (`Files.list` com for-each, 4 erros; `Pack` 53264100970 failure; os revisores do delta pegaram); corrigido em `34e8489` com `DirectoryStream` (`Pack` 53264307989 verde, 344 PASSED). `9f20c73`: `Pack` 53265401917 / `CI Private Files` 53265401911 (348 PASSED). `393077b`: `Pack` 53266260208 / 53266260191 (348). `ae8a395`: `Pack` 53267158556 / 53267158519 (349). `a83c0fd`: `Pack` 53267781909 / 53267781817 (349). `fe2eb9c` falhou em 1 teste (`evidence-loose-cap` sem `createDirectories`; `Pack` 53268493829); corrigido em `0b50a05` (só teste): `Pack` 53268770859 / `CI Private Files` 53268770813 (**349 PASSED**, com os testes novos de evidência/bounds passando). Commit de registro só docs.
- **Revisões**: `security-auditor` e `adversarial-reviewer` leram o diff inicial e cinco deltas (relatórios literais em `/tmp/opencode/oficina-p55-sha256/relatorio-{security,adversarial}{,-delta,-delta2,-delta3,-delta4,-delta5,-delta6}.md`). Aplicados: médio/I1 (formato saído só do config → evidência do repositório primeiro), I2 (parser fiel ao git, depois refinado em vários deltas), I3 (testes por fonte/40→FALSE/conflito/prioridade), I4 (testes de bounds com hash válido+padding; HEAD/exclude limitados; exclude grande reescrito), teto de scan (primeiro 4096 compartilhado, depois separado por fonte com 512 na raiz), `canonicalConfig` literal nos testes, BOM único/duplo, `Files.list`→`DirectoryStream`, CR/escapes/keys no parser, testes exatos 4096/4097 e fome timelines→objetos. Delta6: security sem achado de produção; adversarial só o CI vermelho de `fe2eb9c` (teste), corrigido em `0b50a05` (delta só de teste, dispensada releitura pelo AGENTS §8).
- **Mutações**: 6 PRs rascunho `mut/p55-m01`..`m06` (#684–#689, base `feat/checkpoint-sha256-repo` em `0b50a05`; patches/previsão em `/tmp/opencode/oficina-p55-sha256/`), fechados por `fechar-mutacoes.sh`; **6 mortas**, todas exatamente com os nomes previstos (lidas por `ci-falhas-lote.sh ... 684 689 Pack`): m01 #684 `d54224e` run 53269068162 sanitizador sempre sha1 → 7 testes (`defaultHashEnvCreatesAndUsesSha256Repo`, `sha256WorldSupportsSaveListRestoreEditAndDelete`, `tamperedSha256ConfigKeepsSha256ObjectFormatAndSanitizes`, `sha256WorldWithMissingExtensionsConfigKeepsSha256FromRepository`, `sha256WorldWithPackedRefsKeepsFormatWhenConfigMissingExtensions`, `sha256WorldWithMainRefRemovedKeepsFormatFromObjects`, `opGoBackSchedulesAndAppliesPendingRestoreInSha256World`); m02 #685 `44ab413` run 53269075866 canônico sha256 com objectformat sha1 → os mesmos 7; m03 #686 `f31e017` run 53269085220 parser sempre null → os mesmos 7 + `configObjectFormatParserFollowsGitSyntax`; m04 #687 `10b5eb6` run 53269096548 evidência do repo ignorada (só config) → 4 (`sha1WorldWithConfigClaimingSha256KeepsSha1FromRepository`, `sha256WorldWithMissingExtensionsConfigKeepsSha256FromRepository`, `sha256WorldWithPackedRefsKeepsFormatWhenConfigMissingExtensions`, `sha256WorldWithMainRefRemovedKeepsFormatFromObjects`); m05 #688 `bbbb45b` run 53269104088 `PendingRestore` só 40 → `sha256HashRoundTripsVersionTwoAndLegacyVersionOne`, `opGoBackSchedulesAndAppliesPendingRestoreInSha256World`; m06 #689 `0851d4c` run 53269113115 `PendingRestore` 40..64 → `readRejectsCorruptOrInvalidContent`, `writeRejectsInvalidHashes`. Nenhum sobrevivente; sem necessidade de `workflow_dispatch`.
- **Não verificado**: Windows; git anterior ao 2.29 (sem SHA-256) e versão exata do runner do CI (só o 2.56.1 da VM nas sondas de config); Crafty/Prism/servidor real (Go back/edit/THUMBNAILS/DELETE remotos em mundo sha256 além do Go back JUnit); `git gc` real em mundo SHA-256 grande; `rejectSymlinksUnder` em `.git/objects` grande (pré-existente); cenário de estouro simultâneo de pack e loose em repo hostil.
- **Limites documentados**: config >64 KiB em repo vazio SHA-256 cai para SHA-1 canônico (fixado em teste); repo com refs faltando + config sem extensões + mais entradas que o orçamento (512 raiz de `objects`/4096 por fonte) também cai para SHA-1 (sem perda de dado; repo já adulterado); evidência mista resolve determinísticamente pela prioridade/menor nome (não falha fechado); o parser de config é subconjunto do git e config inválido vira `null`; `GIT_DEFAULT_HASH` herdado é a entrada para criar mundo SHA-256 novo; EDIT/DELETE/THUMBNAILS remotos com 64 hex seguem sem teste direto.
- **Fica**: P-10/P-23 continuam abertas pela conferência manual no Prism/Crafty; P-07 (outros limites: `FileAlreadyExistsException` nos outros `createDirectory`, TOCTOU, Windows/git antigo, gc/`--prune=now`/timeout DELETE), P-01/P-06/P-12–P-17/P-19/P-21 manuais/setup, P-20/P-22 setup, P-02/P-09. Produto da vez (anchor): nada.

### 2027-01-02 — Sessão 54 (P-07: teste de caracterização da sanitização de `GIT_*` herdado)

- **Pedido/decisão**: na abertura, o dono seguiu a recomendação (sessão individual, curta): fechar a lacuna de teste residual da P-07 sobre `GIT_*` herdado (`CheckpointStore.java:104-112`, `:1686-1700`), sem mudar produção. Plano aprovado ("sim"). Nenhuma decisão nova; fora de escopo: os demais resíduos da P-07 (`FileAlreadyExistsException` nos outros `createDirectory` de `checkpoint-meta`, TOCTOU, Windows/git antigo, gc/medição em mundo real), outras conferências manuais.
- **Feito (PR #676, commits `6201cc0`→`ad2de0c` + registro)**: `CheckpointStoreTest` ganhou `inheritedGitEnvironmentIsSanitizedBeforeRunningGit` e `InheritedEnvRunner` (JVM filha): o filho herda todos os 19 nomes de `GIT_ENV_TO_CLEAR` e `GIT_CONFIG_KEY_0`/`VALUE_0`/`KEY_1`/`VALUE_1` com valores-isca `decoy-inherited-*`, mais `FAKE_GIT_SENTINEL=keep-me` e `GIT_SSH_COMMAND=keep-outside-list` (fora da lista fechada, deve sobreviver); fake git POSIX grava `CMD`+`env` por invocação e faz `exec` do git real; `saveCheckpoint` no mundo novo tem de dar hash de 40 hex, `COUNT=1` e `MESSAGE=Base` (saída lida por linha exata). Asserções acumuladas em `failures` por invocação: sentinela presente, `GIT_SSH_COMMAND` preservado, nenhuma linha com isca, todo `GIT_*` na allowlist (6 do store + `GIT_SSH_COMMAND`), `GIT_CONFIG_NOSYSTEM=1`, `GIT_ATTR_NOSYSTEM=1`, `GIT_TERMINAL_PROMPT=0`, `GIT_OPTIONAL_LOCKS=0`, `GIT_CONFIG_GLOBAL` com nome `checkpoint-empty-*.cfg`, `init` sem `GIT_INDEX_FILE` e demais comandos com `<mundo>/.git/checkpoint-meta/index`; a lista do fixture é conferida contra `GIT_ENV_TO_CLEAR` de produção por reflexão (`setAccessible`); 335 testes no `checkpoint` (334 antes). PENDING P-07/OVERVIEW atualizados.
- **Testes/CI**: teste de caracterização (nasce verde; sem rodada vermelha por asserção; prova nas mutações). `6201cc0`: `Pack` 53258284081 / `CI Private Files` 53258284097 (`mods (checkpoint)` 335 PASSED, 0 SKIPPED, novo teste PASSED). Delta pós-revisão `ad2de0c`: `Pack` 53259019798 / `CI Private Files` 53259019770 (também verde).
- **Revisões**: só `adversarial-reviewer` (não é §4; relatório literal `/tmp/opencode/oficina-p54-git-env/relatorio-adversarial.md`): sem crítico; Importante I1 (corpo do PR prometia registro/mutações ainda ausentes; resolvido no commit de registro e no corpo final); sugestões aplicadas em `ad2de0c`: S1 (`GIT_CONFIG_GLOBAL` fixado como `checkpoint-empty-*.cfg`), S2 (isca também em `_1`), S3 (sincronia por reflexão com `GIT_ENV_TO_CLEAR`), S4 (`GIT_SSH_COMMAND` fora da lista deve sobreviver), S5 (`COUNT`/`MESSAGE` exatos e log do fake existe). Delta só de teste, sem releitura.
- **Mutações**: 6 PRs rascunho `mut/p54-m01`..`m06` (#677–#682, base `test/p07-inherited-git-env` em `ad2de0c`; patches/previsão em `/tmp/opencode/oficina-p54-git-env/`), fechados por `fechar-mutacoes.sh`; **6 mortas**, todas com o nome previsto (lidas por `ci-falhas-lote.sh ... 677 682 Pack`): m01 #677 `210bae3` run 53259267097 laço de limpeza desligado → `inheritedGitEnvironmentIsSanitizedBeforeRunningGit`; m02 #678 `05ed391` run 53259276238 sem `GIT_DIR` na lista → o mesmo; m03 #679 `456c508` run 53259285429 sem prefixos `GIT_CONFIG_KEY_/VALUE_` → o mesmo; m04 #680 `dde1fa1` run 53259294913 sem `GIT_CONFIG_NOSYSTEM=1` → o mesmo; m05 #681 `5bf2b33` run 53259303941 `GIT_INDEX_FILE` sem a guarda de `.git` existir → o mesmo; m06 #682 `1016dae` run 53259312646 sem `GIT_CONFIG_GLOBAL` → o mesmo. Nenhum sobrevivente; sem necessidade de `workflow_dispatch`.
- **Não verificado**: Windows (teste pulado por `assumeFalse`) e git fora do 2.56.1 do runner Linux; o fake git não tem modo de falha (sempre faz `exec` do git real; o objetivo é só espionar o ambiente, então o caminho de erro do fake não existe); Java/Gradle não rodam na VM (só CI); o contrato testado é a lista fechada (um `GIT_*` fora dela deve sobreviver, provado com `GIT_SSH_COMMAND`).
- **Fica**: P-07 continua aberta pelos demais limites (`FileAlreadyExistsException` nos outros `createDirectory` de `checkpoint-meta`, TOCTOU, Windows/git antigo, gc/`--prune=now`/gc assíncrono/timeout de 30 s do DELETE); P-01/P-06/P-10/P-12–P-17/P-19/P-21/P-23 manuais/setup; P-20/P-22 setup; P-02/P-09. Produto da vez (anchor): nada.

### 2027-01-02 — Sessão 53 (P-07 A2: índice Git privado em `checkpoint-meta/index` e lock próprio)

- **Pedido/decisão**: na sessão anterior, o dono escolheu a opção A2 da P-07 (`GIT_INDEX_FILE` privado do mod) e "segue a recomendação" para o plano (com a versão sem apagar/migrar `.git/index` legado e a redação 1 da mensagem de timeout `Close the game; if a .git/checkpoint-meta/index.lock file is left in the world folder, delete it and try again.`); na rodada de revisão escolheu a redação 1 da mensagem de validação do índice privado (`The file checkpoint-meta/index in the world's .git is not a normal file; the checkpoint mod does not touch it.`, idem `index.lock`). Fora de escopo: apagar/migrar `.git/index`, suporte a `git` manual externo no mundo (vira limite documentado), `gc.auto`/`--prune=now`/gc assíncrono/timeout DELETE remoto, lock antigo de crash, Windows.
- **Feito (PR #666, commits `aeabd56`→`4e6b81a` + registro)**: `CheckpointStore`: `runAllowFailure` seta `GIT_INDEX_FILE=<mundo>/.git/checkpoint-meta/index` quando `.git` é diretório normal (inclui `add`/`commit`/`read-tree`/`diff`/`clean` e comandos só-leitura; `git init` inicial fica sem), cria `checkpoint-meta` para comandos de índice (`commandUsesIndexFile`: `add`/`commit`/`read-tree`/`diff`/`clean`, package-private com teste de tabela) e trata `FileAlreadyExistsException` reconferindo diretório normal; `checkpointIndexFile`/`ensureCheckpointMetaDirectory`; `validateAndSanitizeOwnRepo` valida `checkpoint-meta/index` e `checkpoint-meta/index.lock` como arquivos normais sem symlink (`requireCheckpointMetaFile`, mensagem nova nomeando `checkpoint-meta/index`/`index.lock`); `.git/index` legado continua aceito/intocado; lock do timeout passou a `.git/checkpoint-meta/index.lock` e a mensagem ao usuário e o texto do `LOGGER.warn` foram atualizados para esse caminho; `killProcessTree` javadoc atualizado. Testes: fake git dos timeouts passou a usar `"${GIT_INDEX_FILE:-.git/index}.lock"`; 5 testes de timeout no caminho privado; novos `timeoutLeavesExternalGitIndexLockUntouched`, `saveAndRestoreUsePrivateIndexAndLeaveExternalGitFilesUntouched`, `privateIndexMetadataRejectsNonNormalFiles` (mensagens exatas), `legacyWorldWithoutPrivateIndexRestoresAndSaves`, `indexFilePreparationOnlyCoversIndexCommands`, `legacyWorldWithoutPrivateIndexSavesDirectly` (6 novos; 334 no `checkpoint`); `ls-files`→`ls-tree -r --name-only HEAD`; fixtures de `CheckpointTimelineTest` (`deleteIfExists` do `meta/index`) e `RemoteCheckpointServiceTest` (copia índice privado para `.git/index` do `git commit --amend` cru); README/SPEC/OVERVIEW/PENDING atualizados.
- **Testes/CI**: rodada vermelha `aeabd56` (3 testes novos + 4 timeout adaptados): `Pack` 53247307153 falhou com **7 falhas por asserção** (os outros testes, incluindo `CheckpointTimelineTest`, passaram); `CI Private Files` 53247307178 verde. `e6466b3` (implementação) `Pack` 53247663830 falhou em 3 (`saveAndRestore...` restaurava lateral por `restoreCheckpoint`, e dois fixtures `CheckpointTimelineTest`/`RemoteCheckpointServiceTest` assumiam `checkpoint-meta` sem índice/índice externo); corrigido em `3dbaa16`: `Pack` 53247991163 / `CI Private Files` 53247991186 (**331 PASSED**). Delta pós-revisão `5a423d4` (mundo legado/`clean`/validação): `Pack` 53249097547 / `CI Private Files` 53249097603 (**333 PASSED**). Mensagem: teste `2c9cec4` `Pack` 53249691031 falhou em **1 asserção** (`privateIndexMetadataRejectsNonNormalFiles`); implementação `2b0a64a`: `Pack` 53249930947 / `CI Private Files` 53249930951 (**333 PASSED**). Teste de save direto em mundo legado + comentários `4e6b81a`: `Pack` 53250644076 / `CI Private Files` 53250644067 (**334 PASSED**). `legacyWorldWithoutPrivateIndexRestoresAndSaves`, `indexFilePreparationOnlyCoversIndexCommands` e `legacyWorldWithoutPrivateIndexSavesDirectly` eram caracterização na adição (não tiveram rodada vermelha própria; a última passou de primeira); versão final dos testes provada nas mutações.
- **Revisões**: `security-auditor` e `adversarial-reviewer` leram `origin/main..3dbaa16` e o delta `3dbaa16..2b0a64a` (relatórios literais em `/tmp/opencode/oficina-p07-private-index/relatorio-{security,adversarial}{,-delta}.md`). Primeira rodada: security sem crítico/alto/médio (baixos: TOCTOU validação→uso de `checkpoint-meta`, janela do delete do lock, falta de teste de `GIT_INDEX_FILE` herdado e índice legado válido; `requireCommonDir` redundante); adversarial importantes I1 (mundo legado sem índice privado — também sem save direto, aplicado depois como `legacyWorldWithoutPrivateIndexSavesDirectly`), I2 (mensagem de validação apontava `.git/index`; redação 1 escolhida pelo dono + `requireCheckpointMetaFile` + teste de igualdade exata), I3 (registro/PR/javadoc pendentes), sugestões S1 (`clean` no predicado + teste de tabela), S2 (remover validação redundante), S3 (`deleteIfExists`/comentário), S4 (documentar ferramentas externas), S5 (`FileAlreadyExistsException`). Aplicados no delta `5a423d4`/`2b0a64a`; delta relido pelos dois sem crítico/importante novo; resíduos registrados no PENDING: TOCTOU validação→uso, `FileAlreadyExistsException` só em `ensureCheckpointMetaDirectory` (demais `createDirectory` de `checkpoint-meta` sem reconferir corrida), teste de `GIT_*` herdado ausente, Windows/versões antigas do git, ferramentas externas precisam de `GIT_INDEX_FILE=.git/checkpoint-meta/index`. Após o delta2, novo teste de save direto em mundo legado (`4e6b81a`) foi pedido pelo adversarial e aplicado (delta só de teste/comentário).
- **Mutações**: 9 PRs rascunho `mut/p07b-m01`..`m09` (#667–#675, base `fix/p07-private-index` em `05bcb11`; patches/previsão em `/tmp/opencode/oficina-p07-private-index/mut/`), fechados por `fechar-mutacoes.sh`; **9 mortas**, todas previstas (lidas por `ci-falhas-lote.sh ... 667 675 Pack`): m01 #667 `76502a0` run 53251012584 `commandUsesIndexFile` sem `clean` → `indexFilePreparationOnlyCoversIndexCommands`; m02 #668 `d8f234a` run 53251021095 sem `diff` → o mesmo; m03 #669 `5053aa7` run 53251030265 sem `read-tree` → o mesmo + `legacyWorldWithoutPrivateIndexRestoresAndSaves` (além da previsão); m04 #670 `83dd162` run 53251039623 `GIT_INDEX_FILE`→`.git/index` → 7 testes (`legacyWorldWithoutPrivateIndexRestoresAndSaves`, `legacyWorldWithoutPrivateIndexSavesDirectly`, `saveAndRestoreUsePrivateIndexAndLeaveExternalGitFilesUntouched`, `timeoutDoesNotDeleteSymlinkIndexLock`, `timeoutLeavesExternalGitIndexLockUntouched`, `timeoutOnReadOnlyCommandKeepsIndexLock`, `RemoteCheckpointServiceTest.opEditPhotoOnlyKeepsDisplayedTruncatedNameWithoutCreatingNamesMetadata`); m05 #671 `0acf0fd` run 53251046740 mensagem de timeout antiga → os 5 timeout tests; m06 #672 `065bfaa` run 53251055851 `indexLock` em `.git/index.lock` → `timeoutKillsGitTreeAndRemovesIndexLockCreatedByTheTimedOutCommand`, `timeoutLeavesExternalGitIndexLockUntouched`; m07 #673 `e991d3f` run 53251064339 sem validação de `index`/`index.lock` privados → `privateIndexMetadataRejectsNonNormalFiles`; m08 #674 `8a60578` run 53251074668 sem validação de `index.lock` → o mesmo; m09 #675 `796342e` run 53251082628 `commandUsesIndexFile` aceita tudo → `indexFilePreparationOnlyCoversIndexCommands`. Nenhum sobrevivente; sem `workflow_dispatch`; `FileAlreadyExistsException` e remoção de `GIT_OPTIONAL_LOCKS`/outros pontos de `createDirectory` não mutados (sem teste próprio).
- **Não verificado**: TOCTOU entre validação/preparo e `ProcessBuilder.start()` para `checkpoint-meta`/`index`/`index.lock` (exige processo local concorrente); `FileAlreadyExistsException` de `ensureCheckpointMetaDirectory` não reproduzida por teste; outros `createDirectory` de `checkpoint-meta` (`screenshotsDir`, `writeTimelineMetadata`, `writeNameMetadata`) ainda convertem corrida em `GitException`; nenhum teste injeta `GIT_INDEX_FILE`/`GIT_DIR`/`GIT_WORK_TREE` herdados no processo do store; Windows (`GIT_INDEX_FILE` com caminho nativo, `NOFOLLOW_LINKS`) e versões antigas do git não medidos; comportamento real de `git status`/`git diff` externos no mundo com índice privado não rodado (lê `.git/index` legado/ausente; precisa de `GIT_INDEX_FILE=.git/checkpoint-meta/index`); tempo real de gc/índice em mundo grande não medido.
- **Fica**: P-07 continua aberta (medição em mundo real, `gc.auto`/limiar/`--prune=now`/gc assíncrono/timeout de 30 s do DELETE remoto, lock antigo de crash manual, TOCTOU dos caminhos de `checkpoint-meta`, `FileAlreadyExistsException` dos demais `createDirectory`, teste de `GIT_*` herdado, Windows); P-01/P-06/P-10/P-12/P-13/P-14/P-15/P-16/P-17/P-19/P-21/P-23 manuais/setup; P-20/P-22 setup; P-02/P-09. Produto da vez (anchor): nada.

### 2027-01-02 — Sessão 52 (P-07: timeout do git mata a árvore de processos e limpa o lock próprio)

- **Pedido/decisão**: na abertura, o dono escolheu a P-07 e a opção A (recomendada): no timeout do git, matar a árvore de processos e remover o `.git/index.lock` criado pelo próprio comando que estourou o timeout; a versão segura foi assumida (só lock do próprio timeout; lock antigo de crash continua manual; se quisesse recuperar lock antigo em mundo fechado, corrigiria no plano — não corrigiu) e o plano foi aprovado ("sim"). Fora de escopo: `gc.auto`/`--prune=now`/limiar, gc assíncrono, timeout de 30 s do DELETE remoto, lock antigo de crash, Windows.
- **Feito (PR #656, commits `303d716`→`08caa04` + comentários/registro)**: `CheckpointStore` ganhou construtor package-private `(Path, long gitTimeoutSeconds)` (default 600 s) e, no timeout de `runAllowFailure`, `killProcessTree` mata o processo e os descendentes conhecidos (re-snapshot de `descendant.descendants()` para pegar netos até um `killDeadline` de 5 s; espera com um `deadline` único de 5 s entre `process.waitFor` e `onExit`; devolve `allDead`); `removeIndexLockLeftByTimeout` só apaga `.git/index.lock` arquivo regular sem symlink (`NOFOLLOW_LINKS`, `deleteIfExists` best-effort com warn) quando `allDead && commandUsesIndexLock(args) && !hadIndexLock`; `commandUsesIndexLock` (package-private) cobre só `add`/`commit`/`read-tree`; `GIT_OPTIONAL_LOCKS=0` no ambiente do git. Testes: `TimeoutRunner` em JVM filha e fake git POSIX com neto (`sleep`) e lock novo/pré-existente/symlink; 5 testes novos (`timeoutKillsGitTreeAndRemovesIndexLockCreatedByTheTimedOutCommand`, `timeoutKeepsPreexistingIndexLock`, `timeoutDoesNotDeleteSymlinkIndexLock`, `timeoutOnReadOnlyCommandKeepsIndexLock`, `indexLockOwnershipOnlyCoversIndexCommands`), 328 no `checkpoint`.
- **Testes/CI**: rodada vermelha `303d716` (esqueleto só com o construtor/timeout configurável): `Pack` 53237656269 falhou no job `mods (checkpoint)` com **1 falha por asserção** (`timeoutKillsGitTreeAndRemovesIndexLockCreatedByTheTimedOutCommand`); os outros 2 testes iniciais passaram de primeira (recusas: lock pré-existente e symlink); `CI Private Files` 53237656354 verde. Implementação `a42493c`: `Pack` 53237927288 / `CI Private Files` 53237927385 (326 PASSED). Delta pós-revisão `3ebc8ee`: `Pack` 53238642022 / `CI Private Files` 53238641912 (327 PASSED). Delta2 `08caa04`: `Pack` 53239341248 / `CI Private Files` 53239341263 (328 PASSED). Os 2 testes dos deltas (`timeoutOnReadOnlyCommandKeepsIndexLock`, `indexLockOwnershipOnlyCoversIndexCommands`) e o neto acrescentado a `timeoutKillsGitTree...` não tiveram rodada vermelha própria; prova nas mutações.
- **Revisões**: `security-auditor` e `adversarial-reviewer` leram `origin/main..a42493c`, o delta `a42493c..3ebc8ee` e o delta2 `3ebc8ee..08caa04` (relatórios literais em `/tmp/opencode/oficina-p07-timeout/relatorio-{security,adversarial}{,-delta,-delta2}.md`). Primeira rodada: security médio (corrida com git externo criando `.git/index.lock` na janela; restringi a remoção a comandos de índice e registrei o limite residual) e baixos (descendente vivo, snapshot, espera 5 s×N; aplicados `allDead`, re-snapshot e deadline); adversarial importantes (I1 `allDead`/descendentes, I2 comando só-leitura, I3 neto no teste, I4 registro — aplicados; `commit`/`read-tree` provados pela tabela do predicado; registro atualizado). Delta/delta2: sem crítico/importante novo; aplicados deadline único para `waitFor`+descendentes (`Math.max(0, deadline-now)`), `GIT_OPTIONAL_LOCKS=0`, `hadIndexLock` simplificado e teste de tabela; `allDead=false`, re-snapshot de neto tardio, corrida com git externo e efeito de `GIT_OPTIONAL_LOCKS=0` ficam como limites/não verificados no PENDING. `security-auditor` confirmou que o baixo #4 foi fechado; `adversarial-reviewer` confirmou CI verde e nenhum achado crítico/importante no delta2; sugestões de comentários aplicadas no commit de registro (sem lógica).
- **Mutações**: 9 PRs rascunho `mut/p07-m01`..`m09` (#657–#665, base `fix/p07-timeout-lock` em `08caa04`; patches/previsão em `/tmp/opencode/oficina-p07-timeout/mut/`), fechados por `fechar-mutacoes.sh`; **9 mortas**, todas com os nomes previstos (lidas por `ci-falhas-lote.sh ... 657 665 Pack`): m01 #657 `7278c4e` run 53239992705 `commandUsesIndexLock` sem `add` → `indexLockOwnershipOnlyCoversIndexCommands`, `timeoutKillsGitTreeAndRemovesIndexLockCreatedByTheTimedOutCommand`; m02 #658 `18b3a59` run 53240002701 sem `commit` → `indexLockOwnershipOnlyCoversIndexCommands`; m03 #659 `deb4198` run 53240012129 sem `read-tree` → o mesmo; m04 #660 `6f91e54` run 53240023232 default `true` → `indexLockOwnershipOnlyCoversIndexCommands`, `timeoutOnReadOnlyCommandKeepsIndexLock`; m05 #661 `9b52d31` run 53240032267 sem `mayOwnIndexLock` → `timeoutOnReadOnlyCommandKeepsIndexLock`; m06 #662 `5c07fb5` run 53240042251 sem `!hadIndexLock` → `timeoutKeepsPreexistingIndexLock`; m07 #663 `082617d` run 53240051733 sem guarda de arquivo regular → `timeoutDoesNotDeleteSymlinkIndexLock`; m08 #664 `3af11ea` run 53240062077 `isRegularFile` sem `NOFOLLOW_LINKS` → `timeoutDoesNotDeleteSymlinkIndexLock`; m09 #665 `98172b7` run 53240072234 `killProcessTree` só filhos diretos (sem `descendants`/re-snapshot) → `timeoutKillsGitTreeAndRemovesIndexLockCreatedByTheTimedOutCommand`. Nenhum sobrevivente; `allDead=false` e remoção do re-snapshot/`GIT_OPTIONAL_LOCKS=0` não foram mutados (sem teste próprio; registrados como limite).
- **Não verificado**: timeout no Windows (testes `assumeFalse(win)`; `killProcessTree` usa `ProcessHandle`/`destroyForcibly`/`onExit` e `deleteIfExists` sem cobertura); ramo `allDead=false` (descendente sobrevive além dos 5 s) sem teste determinístico; processo criado entre snapshot e kill ou neto tardio após `killDeadline` pode escapar de `seen`; corrida com git externo criando `.git/index.lock` na janela do comando (só comandos `add`/`commit`/`read-tree`); efeito de `GIT_OPTIONAL_LOCKS=0` em git real não medido; `commit`/`read-tree` só cobertos pela tabela do predicado, não por timeout ponta a ponta; tempo real de git/gc/`killProcessTree` em mundo grande não medido; lock antigo de crash continua manual.
- **Fica**: P-07 continua aberta (medição em mundo real de tamanho do `.git`/screenshots e tempo de Save/Delete; decisão de limiar/`--prune=now` no Delete; gc assíncrono/timeout de 30 s do DELETE remoto; lock antigo de crash; mitigação futura via `GIT_INDEX_FILE` privado ou identidade do lock); P-01/P-06/P-10/P-12/P-13/P-14/P-15/P-16/P-17/P-19/P-21/P-23 manuais/setup; P-20/P-22 setup; P-02/P-09. Produto da vez (anchor): nada.

### 2027-01-01 — Sessão 51 (P-12/P-13/P-16/P-21: fiação client do `simplebutbetter` testada e resize do sort corrigido)

- **Pedido/decisão**: na abertura, o dono seguiu a recomendação (modo individual): cobrir com testes JUnit a fiação client do `simplebutbetter` (`SimpleButBetterClient.onInitializeClient`, `SortClient.register`/eventos por tela). Na leitura apareceu que o `SortClient` registrava `beforeExtract`/`remove` só quando `state == null` (`SortClient.java:49-65`) e perdia os handlers no `resize` (o Fabric recria os eventos por tela em `init`/`resize`; ADR 0005:63); o dono escolheu **Corrigir junto** (opção recomendada). Fora de escopo: conferência no Prism/Crafty, regras/UI/payloads/mixins, dependência nova.
- **Feito (PR #639, commits `2aca2d5`→`2093d3a` + registro)**: novo `ClientWiringTest` (11 testes de fiação; 143 no `simplebutbetter`): `@BeforeAll` chama `new SimpleButBetterClient().onInitializeClient()` uma vez e dirige `ScreenEvents.AFTER_INIT` real; eventos por tela via `RecordedEvent` (mock de `Event`, captura `register`) e telas mock com `MerchantScreenAccessor`/`ContainerScreenAccessor`+`ScreenExtensions`; cobre 3 botões/posições/eventos do reroll, filtro de `MerchantScreen`, resize do reroll (mesma lista de widgets, eventos novos, re-registro, handlers novos chamados), `beforeExtract` ao vivo, `afterForeground` só quando elegível, clique manual `⇄` e `afterTick` só com auto ativo, `remove` (para o auto e esquece o estado; reabertura com `widgets.clear()`), botões do sort só para contêiner suportado, `beforeExtract`/`remove` do sort e resize (dois testes: `beforeExtract` e `remove` re-registrados). `SortClient.java`: `beforeExtract`/`remove` registrados em todo `AFTER_INIT` (estado por tela continua reaproveitado; comentário sobre eventos recriados em init/resize).
- **Testes/CI**: `2aca2d5` falhou na compilação (`Event` do `fabric-api-base` é classe abstrata, não interface; nenhuma asserção rodou) — corrigido em `c4029ff` com mock de `Event`. Rodada vermelha real `c4029ff`: `Pack` run 53212674187 / `CI Private Files` 53212674104, 142 testes, 1 falhou (`ClientWiringTest.resizeKeepsSortStateAndReRegistersEventsOnTheNewScreenEvents` `expected: <1> but was: <0>`); os outros 9 novos passaram de primeira. Verde `e288743`: `Pack` 53212831881 (142) / `CI Private Files` 53212831875. Delta pós-revisão `c5e9e3a` falhou em `Pack` 53213917741 (`removeHandlerStopsMerchantAutoAndForgetsScreenState` `expected: <3> but was: <6>`, fixture da reabertura com lista preservada) — corrigido em `c49aa70`; `c49aa70`: `Pack` 53214097409 / `CI Private Files` 53214097446 (143 verdes); head final medido `2093d3a`: `Pack` 53214552335 / `CI Private Files` 53214552232 (143 verdes; `ClientWiringTest` 11).
- **Revisões**: `adversarial-reviewer` leu `origin/main..e288743` (relatório literal `/tmp/opencode/oficina-client-wiring/relatorio-adversarial.md`): sem crítico; importantes: a rodada vermelha só provou `beforeExtract` (não `remove`), o fixture de resize esvaziava `widgets`/não exercia os handlers novos e o registro global não tem isolamento; sugestões: clique manual, `null` do client, asserções de eventos antigos, duplicação de helpers e acoplamento ao `ScreenExtensions` impl. Aplicados: split do resize do sort (dois testes, `remove` primeiro), `reinitialize` mantém `widgets` e os handlers novos são invocados, Javadoc do registro global, clique manual testado, campo `offers` removido, comentário no `SortClient` e `assertEquals` de `beforeExtract` no teste de `remove`; duplicação de helpers/`ScreenExtensions` impl/`null` client ficam como limites registrados. Delta `e288743..c49aa70` relido (`/tmp/opencode/oficina-client-wiring/relatorio-adversarial-delta.md`): sem crítico/importante novo; sugestão de `assertEquals` do `beforeExtract` aplicada em `2093d3a`.
- **Mutações**: 16 PRs rascunho `mut/p51-m01`..`m16` (#640–#655, base `test/simplebutbetter-client-wiring` em `2093d3a`; patches `/tmp/opencode/oficina-client-wiring/mut/`, previsão `/tmp/opencode/oficina-client-wiring/previsao.txt`), fechados por `fechar-mutacoes.sh`; **16 mortas**, todas com exatamente os nomes previstos (lidas por `ci-falhas-lote.sh ... 640 655 Pack`): m01 #640 `ee7e110` run 53214809555 sem `SortClient.register()` → os 4 testes de sort; m02 #641 `e42eef9` run 53214831244 filtro `MerchantScreen` lança no lugar de retorno → os 5 de tela não-Merchant; m03 #642 `7f4b257` run 53214844360 sem `addWidget(modeButton)` → 5 de reroll; m04 #643 `545b2e5` run 53214855852 sem `update.run()` → 3 previstos; m05 #644 `7b89cb9` run 53214866535 sem registro de `beforeExtract` do reroll → 3; m06 #645 `6343f3e` run 53214878769 `controlsVisible` invertido → `afterForegroundHandlerDrawsControlsChromeOnlyWhenEligible`; m07 #646 `5f4512c` run 53214891137 `afterTick` com `() -> { }` → `afterTickHandlerSendsRerollOnlyWhileAutoIsActive`; m08 #647 `55731a0` run 53214899383 sem `auto.stop()` no `remove` → 2; m09 #648 `fdd4b5d` run 53214910629 sem `STATES.remove(s)` → `removeHandlerStopsMerchantAutoAndForgetsScreenState`; m10 #649 `549585c` run 53214921925 sem registro de `beforeExtract` do sort → 4 de sort; m11 #650 `592fd13` run 53214932615 `remove` do sort só quando `state == null` (bug do resize) → `resizeReRegistersSortRemoveOnNewScreenEvents` (prova vermelha do `remove` que faltava); m12 #651 `a411f14` run 53214945654 `addWidget` sem `contains` → `resizeKeepsSortStateAndReRegistersBeforeExtractOnNewScreenEvents`; m13 #652 `313eb0a` run 53214956500 filtro `containerScope` rejeita `ChestMenu` → 4 de sort; m14 #653 `c7f1d1b` run 53214968551 sem `updatePositions` no `AFTER_INIT` → 3 de sort; m15 #654 `d16c6a3` run 53214979428 sem guarda `current != null` → 2 de resize/remove; m16 #655 `0735528` run 53214989209 sem registro de `remove` do sort → 3 de sort. Nenhum sobrevivente; sem `workflow_dispatch`.
- **Não verificado**: nada no Prism/Minecraft 26.4.1/Crafty (mixins, `ScreenMixin` real disparando os eventos, `ButtonList` real, resize em jogo, ordem de renderização, clique real); os testes despacham os listeners diretamente e mockam `ScreenExtensions` (pacote impl do Fabric 6.0.9; uma refatoração interna quebra a compilação); `ScreenEvents.AFTER_INIT` não tem unregister e os handlers ficam registrados no JVM de teste (só `ClientWiringTest` os registra/invoca); `SortClient.register()` não é idempotente (chamada dupla fora do fluxo normal duplicaria handlers; caminho teórico); Windows; fiação `ScreenMixin`/eventos reais continua só por leitura.
- **Fica**: P-12/P-13/P-16/P-21 mantidas abertas pela conferência no Prism/Crafty e pelos limites acima; P-23 manual; P-01/P-06/P-10/P-14/P-15/P-17/P-19/P-22 (manual/setup), P-20 (setup Modrinth/limites), P-07, P-02/P-09. Produto da vez (anchor): nada.

### 2027-01-01 — Sessão 50 (P-23: edição remota de nome/foto de checkpoint)

- **Pedido/decisão**: PR 2 do plano aprovado da P-23 (opção A, 2 PRs): editar checkpoint (rótulo e foto) no servidor dedicado/Crafty. Nenhuma decisão nova do dono nesta sessão; o timeout de 30 s do `EDIT` (padrão RENAME/DELETE, sem Back na tela ocupada) foi decisão de implementação do coordenador registrada como limite (ver P-23/ADR 0004). Fora de escopo: conferência real no Prism/Crafty, remover foto/PNG do disco, escolher PNG do disco, reescrever commit, mudar timeout/Back.
- **Feito (PR #621, commits `02556a8`→`7c439d4` + registro)**: `RemoteProtocol` ganhou `Kind.EDIT=10`, `FEATURE_EDIT=4` e `Response.edited(screenshotError)`: request `[hash][nome][flag 0/1][PNG opcional]` (1..256 KiB; kinds 1–9 byte a byte iguais; screenshot vazio `Missing request argument.`), limits/guardas de decode; `RemoteRequestRegistry` com `EDIT` no timeout de 30 s; `RemoteCheckpointService.FEATURES=7` e `handleEdit` (hash 40/64 em Main/laterais sem prefixo, `validateName`, `RemoteScreenshot.validate` antes de gravar, mesmas regras de resultado parcial do local, comparação com o nome exibido sanitizado/truncado, erro de store `unknown error` sem caminho, corrida `Could not find that checkpoint.` → `CHECKPOINT_NOT_FOUND`, sem `saveWorld`, portão op); `RemoteCheckpointClient.edit`/`sendUpload`; `EditCheckpointFlow.remoteEditVisible`/`photoCaptureAllowed`/`remoteResult` (matriz pura) usados em `EditCheckpointScreen` remoto (captura+preview, timeout de 100 ticks pelo mesmo caminho, cancela pedido no `removed()`, checkbox só com `FEATURE_SCREENSHOT`) e `CheckpointTimelineScreen` (`editVisible`/`openEdit`, Edit remoto no layout de 3 botões `Previous`/`Edit`/`Next`, helper `secondaryRowButtonCount(paginated, editVisible)`); testes; `README.md`, ADR 0004/0009, P-23/OVERVIEW.
- **Testes/CI**: rodada vermelha `02556a8`: `Pack` 53200387452 falhou / `CI Private Files` 53200387478 verde; job `mods (checkpoint)` com 317 testes e 5 falhas, todas `AssertionFailedError`: `RemoteCheckpointServiceTest.opEditChangesNameAndPhotoOnMainWithoutRewritingHistory`, `opEditWorksForSideOnlyCheckpoint`, `opEditRejectsInvalidNameUnknownHashAndNonOpWithoutChanges`, `opEditInvalidScreenshotReportsPartialFailureLikeLocalFlow`, `opEditScreenshotStoreFailureReportsFixedErrorWithoutPath` (stub `handleEditStub`). **Passaram de primeira (caracterização):** `opEditWithNoChangeDoesNothingAndCreatesNoMetadata`; `RemoteProtocolTest.editRequestsAndResponsesRoundTripWithOptionalScreenshot`, `RemoteCapabilityTest.featuresAreReportedOnlyWhenAllowedAndMaskedTogether` e `capabilityReportsAllowedAndFeaturesWithoutSideEffects` (protocolo/feature já implementados em `02556a8`); `TimelineLayoutTest.secondaryRowButtonCountIncludesEditOnlyWhenVisible` (só verde, contrato do helper). Verde `d1a6934`: `Pack` 53200801257 / `CI Private Files` 53200801278 (317 `PASSED`). Deltas pós-revisão: `c4ec713` `Pack` 53202139313 / `CI Private Files` 53202139304 (322 `PASSED`); head final `7c439d4` `Pack` 53203042502 / `CI Private Files` 53203042505 (323 `PASSED`). Os 6 testes adicionados depois (`c4ec713` 5 + `7c439d4`/`0558a03` legacy/guardas) não tiveram rodada vermelha própria; prova nas mutações.
- **Revisões**: `security-auditor` e `adversarial-reviewer` leram `origin/main..d1a6934` e delta `d1a6934..c4ec713` (relatórios literais `/tmp/opencode/oficina-p23-remote/relatorio-{security,adversarial}{,-delta}.md`). Security sem crítico/alto/médio (baixos: comparação de nome legado, timeout 30 s, custo do loop; sugestão mensagem vazia — corrigidos/registrados); adversarial sem crítico/importante aberto (I1 matriz remota/portões → helpers+testes; I2 timeout testado/documentado; I3 ADR 0004/README; I4 guardas de decode com bytes crus; S2 corrida → `CHECKPOINT_NOT_FOUND`; S3 teste foto-só sem `names`; S4 comparação sanitizada/teste legado; S5–S7/equivalências registrados nos limites da P-23). Delta `c4ec713` sem achado novo/regressão; sugestão S4 (mensagens de encode vazio/Unexpected) aplicada em `0558a03`.
- **Mutações**: 17 PRs rascunho `mut/p23r-m01`..`m17` (#622–#638, base `feat/p23-edit-checkpoint-remote` em `7c439d4`; patches/previsão em `/tmp/opencode/oficina-p23-remote/{mut,previsao.txt}`), fechados por `fechar-mutacoes.sh`; **17 mortas**, todas com os nomes previstos (lidas por `ci-falhas-lote.sh ... 622 638 Pack`): m01 #622 `619f8ec` run 53203327294 FEATURES sem `FEATURE_EDIT` → `capabilityReportsAllowedAndFeaturesWithoutSideEffects`; m02 #623 `84dfe23` run 53203335349 busca só na Main → `opEditWorksForSideOnlyCheckpoint`; m03 #624 `c542957` run 53203346349 `editCheckpointName` desligado → os 3 previstos (`opEditChangesNameAndPhotoOnMainWithoutRewritingHistory`, `opEditInvalidScreenshotReportsPartialFailureLikeLocalFlow`, `opEditWorksForSideOnlyCheckpoint`) + `opEditScreenshotStoreFailureReportsFixedErrorWithoutPath` além da previsão; m04 #625 `39499f0` run 53203356350 `editCheckpointScreenshot` desligado → os 4 previstos + `opEditPhotoOnlyKeepsDisplayedTruncatedNameWithoutCreatingNamesMetadata` além; m05 #626 `a44ed36` run 53203367819 falha de foto com nome mudado vira erro → `opEditInvalidScreenshotReportsPartialFailureLikeLocalFlow`; m06 #627 `352b916` run 53203379625 falha de foto só-vira ok → o mesmo; m07 #628 `6c2c8b9` run 53203391593 `screenshotErrorMessage` devolve mensagem crua → `opEditScreenshotStoreFailureReportsFixedErrorWithoutPath`, `screenshotErrorMessageKeepsValidationTextAndHidesPaths`; m08 #629 `e694689` run 53203403542 decode EDIT sem ramo de screenshot → os 2 previstos (`editRequestsAndResponsesRoundTripWithOptionalScreenshot`, `editDecodeRejectsCraftedScreenshotAndSizeGuards`) + 8 testes de serviço além da previsão (10 no total); m09 #630 `893055b` run 53203415123 limite de request fixo em 1024 → os 2 previstos (inclui `saveScreenshotAndThumbnailsRequestsRoundTrip` além); m10 #631 `1c6bb4b` run 53203424933 guarda de length do EDIT sem `<1` → `editDecodeRejectsCraftedScreenshotAndSizeGuards`; m11 #632 `2855003` run 53203434572 guarda pós-parse de EDIT só-nome >1024 desligada → o mesmo; m12 #633 `a2f9641` run 53203446599 `EDIT` no timeout de save → `editRequestsExpireLikeListRequestsWhileSaveScreenshotDoesNot`; m13 #634 `f132de0` run 53203459454 `remoteEditVisible` ignora feature remota → `remoteEditVisibilityAndPhotoCaptureRespectLocalAndFeatureGates`; m14 #635 `f733ef7` run 53203472388 `photoCaptureAllowed` troca os ramos → o mesmo; m15 #636 `8aabd03` run 53203482159 `remoteResult` inverte o ramo de erro local → `remoteResultMatrixFollowsLocalSemantics`; m16 #637 `b80713f` run 53203493544 `secondaryRowButtonCount` ignora `paginated` → `secondaryRowButtonCountIncludesEditOnlyWhenVisible`; m17 #638 `45c5b24` run 53203504796 compara com nome cru em vez do exibido → `opEditPhotoOnlyKeepsDisplayedTruncatedNameWithoutCreatingNamesMetadata`. Nenhum sobrevivente; sem `workflow_dispatch`.
- **Não verificado**: nada da UI remota no Prism/Crafty real (Edit do op, ausente em não-op/servidor antigo/sem `FEATURE_EDIT`, checkbox oculto sem `FEATURE_SCREENSHOT`, captura/recorte/upload real, aviso parcial, retorno à mesma lateral, rótulo/miniatura atualizados, cliente/servidor em versões mistas); fiação `editVisible`/`openEdit`/`canTakePhoto` só por compilação/CI/leitura (matriz pura em `EditCheckpointFlowTest`); upload de `EDIT` via `remote_upload` não exercitado de ponta a ponta; ramos de corrida do store sem teste direto; hash de 64 hex no serviço sem teste; `EDIT` com 30 s pode expirar no cliente e ser aplicado depois (sem Back na tela ocupada); custo de `handleEdit` (listas por lateral + `rev-list`) na thread do servidor não medido; Windows; conferência manual do PR 1 pendente.
- **Fica**: P-23 aberta só pela conferência manual no Prism/Crafty (PR 1 e PR 2); P-01/P-06/P-10/P-14/P-15/P-17/P-19/P-22 (manual/setup), P-20 (setup Modrinth/limites residuais), P-07, P-02/P-09, P-12/P-13/P-16/P-21 nos limites já registrados. Produto da vez (anchor): nada.

### 2027-01-01 — Sessão 49 (P-23: edição de nome/rótulo e foto de checkpoint no singleplayer)

- **Pedido/decisão**: o dono aprovou a recomendação para P-23 (opção A): texto = rótulo por hash em `.git/checkpoint-meta/names` sem reescrever o commit; foto = nova screenshot na hora; vale singleplayer + servidor Crafty, em 2 PRs sequenciais; redação A aprovada. Este PR (#606) é o **PR 1 (singleplayer)**; o remoto (Crafty) fica para o PR 2. Fora de escopo: reescrever commit/histórico, escolher PNG do disco, remover foto, edição remota, conferência no Prism.
- **Feito (PR #606, commits `7d92203`→`c1ff3af` + registro)**: `CheckpointStore`: `editCheckpointName`/`editCheckpointScreenshot` (hash alcançável em Main/laterais via um `rev-list` só; `validateName`/`validatePng`; metadado `.git/checkpoint-meta/names` `<hash>\t<nome>\n`, 1 MiB na leitura e na escrita, UTF-8 estrito, temporário aleatório, falha fechada em pasta/arquivo/symlink/formato; limpeza de rótulos fora das timelines no `deleteCheckpoint`), rótulo aplicado em `listCheckpoints`/`checkpointAt`/`resolveCheckpoint`. `EditCheckpointFlow` (matriz sem mudança/nome/foto/ambos/falhas/timeout) usado por `EditCheckpointScreen` (nome pré-preenchido, checkbox `Take screenshot` desmarcado e escondido com mundo fechado, `Saving changes...`, `Checkpoint updated.`, aviso de screenshot, `Could not edit the checkpoint: ...`); botão `Edit` na linha secundária da `CheckpointTimelineScreen` (3 botões `Previous`/`Edit`/`Next` só local e com seleção; helpers em `TimelineLayout`; `TimelineUiState.canEdit`); `README.md` e nota no ADR 0009; `PENDING.md` P-23/`OVERVIEW.md`.
- **Testes/CI**: rodada vermelha `7d92203`: `Pack` 53194585467 falhou / `CI Private Files` 53194585515 verde; job `mods (checkpoint)` com 290 testes e 8 falhas: **7 por `AssertionFailedError`** (`CheckpointStoreTest`: `deleteCheckpointRemovesOnlyUnreachableCheckpointNames`, `editCheckpointScreenshotRejectsUnknownCheckpointAndInvalidPngWithoutTouchingExistingPhoto`, `editCheckpointScreenshotReplacesPngForExistingCheckpointWithoutChangingHistory`, `editCheckpointNameValidatesInputAndRejectsUnknownHashesWithoutWriting`, `editCheckpointNameShowsLabelInMainAndSideTimelinesWithoutRewritingHistory`; `CheckpointTextTest.editResultAndScreenshotFailureUseApprovedWording`; `TimelineUiStateTest.canEditFollowsSelectionInMainAndSideWithoutConfirmation`) e **1 por `java.nio.file.NoSuchFileException` em `CheckpointStoreTest.java:1420`** (`editCheckpointNameMetadataCorruptionAndSymlinkAreRejectedFailClosed`, leitura do `names` que o esqueleto não criou, antes da asserção — não conta como asserção). Verde `a47a90d`: `Pack` 53195077094 / `CI Private Files` 53195077072, 291 testes no `checkpoint` (com `TimelineLayoutTest.editButtonRowDoesNotOverlapTheActionButtonRow`, caracterização verde de primeira; não conta na rodada vermelha). Deltas pós-revisão: `cbb638c` `Pack` 53196481544 / `CI Private Files` 53196481495 (306); `d5028ba` `Pack` 53197753278 / `CI Private Files` 53197753195 (310); `c1ff3af` `Pack` 53198454193 / `CI Private Files` 53198454181 (310). A versão final dos testes não teve rodada vermelha própria; prova nas mutações.
- **Revisões**: `security-auditor` e `adversarial-reviewer` leram `origin/main..a47a90d` e os deltas `a47a90d..cbb638c` e `cbb638c..d5028ba` (relatórios literais `/tmp/opencode/oficina-p23-local/relatorio-{security,adversarial}{,-delta,-delta2}.md`). Primeira rodada: security sem crítico/alto/médio (baixos: alcance `--all`, temp hardlink, UTF-8 replacement; corrigidos; caminho local em erro mantido como padrão), adversarial crítico C1 (`Edit` sobre `Previous`/`Next`), importante I1 (`EditCheckpointScreen` sem teste de decisão), I2 (teste de layout), I3 (lacunas de store) e sugestões S1–S6; delta: adversarial importante I1 (vaga do `Edit` em remoto) e I2 (teto de escrita sem teste), sugestões S1–S5; aplicados C1/I1/I2/I3/S1/S2/S3/S5 e no delta I1/I2/S1/S2/S3/S5 (flow normalizado/testes, linha de 3 botões, reachability única, teto testado, fallback `unknown error`, `cleanDisplay` no Throwable, limpeza coerente, docs). Não aplicados/registrados como limite em P-23: limpeza de screenshots segue `rev-list --all`, `createTempFile` 0600/`names-*.tmp` órfão em crash, largura < ~144 px da linha secundária, `null`/blank no flow quando o atual também é `null`/blank, S2/S5/S6 (nome antigo não resolve por nome, duplicados permitidos, foto sobrescrita sem backup, `names` lido pelo servidor).
- **Mutações**: 14 PRs rascunho `mut/p23-m01`..`m14` (#607–#620, base `feat/p23-edit-checkpoint-local` em `c1ff3af`; patches/previsão em `/tmp/opencode/oficina-p23-local/{mut,previsao.txt}`), fechados por `fechar-mutacoes.sh`; **14 mortas**, todas com os nomes previstos (lidas por `ci-falhas-lote.sh ... 607 620 Pack`): m01 #607 `41e9b17` run 53198712964 `--all` no lugar das pontas → `editRejectsCommitReachableOnlyThroughNonTimelineRef`; m02 #608 `f4ab72f` run 53198723802 lateral trocada pela main → `deleteCheckpointRemovesOnlyUnreachableCheckpointNames`, `editCheckpointNameAndScreenshotWorkForSideOnlyCheckpoint`; m03 #609 `4fd39f8` run 53198734659 limpeza de nomes desligada → `deleteCheckpointRemovesNameMetadataFileWhenEmpty`, `deleteCheckpointRemovesOnlyUnreachableCheckpointNames`; m04 #610 `e6b2442` run 53198745360 guarda de newline final trocada → `editCheckpointNameMetadataCorruptionAndSymlinkAreRejectedFailClosed`; m05 #611 `57b49dd` run 53198754852 decoder UTF-8 volta a substituir → o mesmo; m06 #612 `c6c5136` run 53198767120 teto de escrita desligado → `editCheckpointNameAcceptsNameMetadataAtExactByteCap`, `editCheckpointNameRejectsNameMetadataOverTheByteCapAndPreservesFile`; m07 #613 `31b237e` run 53198778499 checagem de alcance da foto desligada → `editCheckpointScreenshotRejectsUnknownCheckpointAndInvalidPngWithoutTouchingExistingPhoto`, `editRejectsCommitReachableOnlyThroughNonTimelineRef`, `invalidEditsPreserveExistingNameMetadataAndPhoto`; m08 #614 `685196a` run 53198791941 texto de `editResult` trocado → `editResultAndScreenshotFailureUseApprovedWording`, `nameAndPhotoUpdatesBoth`, `nameOnlyUpdatesLabelWithoutCreatingScreenshot`, `photoOnlyReplacesScreenshotWithoutCreatingNamesMetadata`; m09 #615 `bb2b2d8` run 53198802046 guarda de sem-mudança desligada → `noChangeDoesNotTouchStore`, `trimmedSameNameIsNoChangeAndNullNameIsReportedAsError`; m10 #616 `9962ec6` run 53198812373 falha só-foto vira aviso → `photoOnlyFailureDoesNotClaimUpdated`; m11 #617 `dd88654` run 53198823450 condição do timeout invertida → `captureTimeoutWithNameChangeAppliesNameAndWarns`, `captureTimeoutWithPhotoOnlyReturnsError`; m12 #618 `d3a7423` run 53198834604 `canEdit` ignora confirmação → `canEditFollowsSelectionInMainAndSideWithoutConfirmation`; m13 #619 `a0f6464` run 53198843521 contagem de botões ignora remoto → `secondaryRowButtonCountIncludesEditOnlyWhenLocalAndEditable`; m14 #620 `cc4e39f` run 53198854736 fórmula antiga de largura → `secondaryRowButtonsDoNotOverlapAndStayInsideTheScreen`. Nenhum sobrevivente; sem `workflow_dispatch`.
- **Não verificado**: nada da UI no Prism 26.4.1 (posição/clique do botão Edit e da linha de 3 botões, checkbox, foco, captura/tick/timeout/thread/`removed`, mundo aberto/fechado, sem-mudança, mensagens parciais, miniatura nova, volta para a mesma lateral, rótulo em cartões/confirmações); `EditCheckpointScreen` e a fiação `addEditButton`/`addActionButtons` só por compilação/CI (a matriz de decisão está em `EditCheckpointFlowTest`, mas a tela/wiring não tem teste); larguras < ~160 px da linha secundária; permissões 0600 do `names`/temp órfão em crash não medidos; custo do `rev-list` em mundo grande; Windows; servidor remoto não alterado (PR 2).
- **Fica**: P-23 aberta pelo PR 2 remoto + conferência manual no Prism/Crafty do PR 1; P-01/P-06/P-10/P-14/P-15/P-17/P-19/P-22 (manual/setup), P-20 (setup Modrinth/limites residuais), P-07, P-02/P-09, P-12/P-13/P-16/P-21 nos limites já registrados. Produto da vez (anchor): nada.

### 2027-01-01 — Sessão 48 (P-10: primeiro uso real do `checkpoint` em Crafty; P-23: pedido de editar commits)

- **Pedido/decisão**: o dono reportou que o mod funcionou no **Crafty** (servidor dedicado Fabric) e pediu o registro; disse que **não testou Go back**. Pediu também (ideia/feature request) poder **editar commits** do checkpoint, tanto **foto** (screenshot) quanto **texto** (mensagem). Nenhuma mudança de código nesta sessão.
- **Feito (PR #605, commit só de registro)**: `PENDING.md` P-10 ganhou o registro do primeiro uso real no Crafty (parcial: passos não detalhados, Go back não testado, restante segue não verificado); novo **P-23** (editar commits — texto e foto; escopo a decidir); `OVERVIEW.md`/`SESSIONS.md` atualizados.
- **Não verificado**: o que exatamente o dono exercitou no Crafty (Save remoto, screenshot/miniatura, Rename/Delete, `.git` persistido, mensagens/erros) e Go back/Switch com Restart; a feature de P-23 não foi desenhada nem implementada. Produto da vez (anchor): nada.

### 2027-01-01 — Sessão 47 (P-21: desenho da moldura dos controles do `simplebutbetter` testado com `GuiGraphicsExtractor` mockado)

- **Pedido/decisão**: na abertura, o dono seguiu a recomendação e autorizou: fechar a lacuna de teste de `SimpleButBetterClient.drawControlsChrome` (`SimpleButBetterClient.java:231-238`) com `GuiGraphicsExtractor` mockado, mesmo padrão dos PRs #583/#587; `drawControlsChrome` passou de `private` a package-private (teste no mesmo pacote), sem mudar o corpo. Fora de escopo: produção além da visibilidade, fiação `SimpleButBetterClient.onInitializeClient`/`ScreenEvents` e `SortClient.register()`/eventos (P-12/P-16), conferência visual no Prism (P-12/P-13/P-16/P-21).
- **Feito (PR #594, commits `7d2acfa`→`10d01c7` + registro)**: `SimpleButBetterClientTest` ganhou 3 testes de caracterização com `GuiGraphicsExtractor` mockado (`InOrder` + `verifyNoMoreInteractions`): `controlsChromeDrawsFrameAndAccentWithOddRemainder` (279×169 → `outline(248,4,26,70,FRAME)`, `fill(248,4,250,74,ACCENT)`), `controlsChromeFollowsLargeEvenOffsetsOnWiderScreen` (500×400 → `outline(359,120,26,70)`, `fill(359,120,361,190)`), `controlsChromeTruncatesNegativeOddRemainderOnNarrowScreen` (275×165 → `outline(247,3,26,70)`, `fill(247,3,249,73)`); helper `screenWithSize`; 132 testes no `simplebutbetter` (129 antes); `PENDING.md` P-21/`OVERVIEW.md`. O 3º cenário veio da revisão adversarial (sugestão de resto negativo ímpar).
- **Testes/CI**: testes de caracterização (nascem verdes; sem rodada vermelha por asserção; prova nas mutações). CI verde `7d2acfa`: `Pack` 53179378241 / `CI Private Files` 53179378069 (2 testes, 131 no módulo); delta `10d01c7`: `Pack` 53179910649 / `CI Private Files` 53179910718 (3 testes, 132 `PASSED` no job `mods (simplebutbetter)`). Delta só de teste, sem releitura.
- **Revisões**: só `adversarial-reviewer` (não é §4; relatório literal `/tmp/opencode/oficina-p47-controls-chrome/relatorio-adversarial.md`): sem crítico/importante aberto. Sugestão 1 aplicada em `10d01c7` (cobre resto negativo ímpar/tela menor que a GUI, que pegaria mutação `/2`→`>>1`); sugestão 2 aplicada (nomes `...WithOddRemainder`, `...LargeEvenOffsetsOnWiderScreen`, `...TruncatesNegativeOddRemainderOnNarrowScreen`); sugestões 3 (`screenWithSize` no `Fixture`) e 4 (`verifyNoMoreInteractions` ok) não aplicadas/registradas. Importante 1 era a tabela de mutações e o registro (feitos aqui), com a ressalva de mutações em linhas de produção fora do diff por ser PR de teste de caracterização.
- **Mutações**: 10 PRs rascunho `mut/p47-m1`..`m10` (#595–#604, base `test/simplebutbetter-controls-chrome` em `10d01c7`; patches `/tmp/opencode/oficina-p47-controls-chrome/mut/`, previsão `/tmp/opencode/oficina-p47-controls-chrome/previsao.txt`), fechados por `fechar-mutacoes.sh`; **10 mortas**, todas com os nomes previstos (lidas por `ci-falhas-lote.sh ... 595 604 Pack`): m1 #595 `d2d1bea` run 53180211462 cor `FRAME`→`ACCENT` no outline → os 3 testes; m2 #596 `d81b865` run 53180223157 troca `guiLeft`/`guiTop` nos argumentos de `controlsFrame` → `controlsChromeFollowsLargeEvenOffsetsOnWiderScreen` (nos outros dois os deslocamentos são iguais); m3 #597 `6d22a23` run 53180235967 `screen.width`→`screen.height` no `guiLeft` → os 3; m4 #598 `f136bee` run 53180248828 `screen.height`→`screen.width` no `guiTop` → os 3; m5 #599 `179ed73` run 53180262989 `outline(x,y,width,height)`→`outline(x,y,height,width)` → os 3; m6 #600 `8fe6bb3` run 53180275977 `x + 2`→`x + 1` no `fill` → os 3; m7 #601 `f6e82f4` run 53180287473 `y + height`→`y + width` no `fill` → os 3; m8 #602 `176ae50` run 53180301113 ordem `fill`/`outline` trocada → os 3 (InOrder); m9 #603 `91ca5e0` run 53180312237 `(screen.width - GUI_WIDTH) / 2`→`>> 1` → `controlsChromeTruncatesNegativeOddRemainderOnNarrowScreen`; m10 #604 `1cf55f2` run 53180323347 `(screen.height - GUI_HEIGHT) / 2`→`>> 1` → o mesmo. Nenhum sobrevivente; sem `workflow_dispatch`.
- **Não verificado**: o chamador `afterForeground`/`if (activeState.controlsVisible)` (`SimpleButBetterClient.java:75-79`) chama `drawControlsChrome` e segue sem teste unitário (Fabric `ScreenEvents`; os testes provam as chamadas de desenho, não que o jogo as invoca); render real no jogo/Prism (P-21/P-12/P-16 seguem abertas); Java/Gradle não rodam na VM (só CI); a linha mutada (`SimpleButBetterClient.java:233-238`) é produção fora do diff (só a visibilidade em `:231` está no diff; PR de teste de caracterização).
- **Fica**: P-21 aberta só pela conferência visual no Prism; P-12/P-13/P-16 abertos pela conferência no Prism e pela fiação `onInitializeClient`/`ScreenEvents`/`SortClient.register()` sem teste unitário; P-01/P-06/P-10/P-14/P-15/P-17/P-19/P-22 (manual/setup), P-20 (setup Modrinth/limites residuais), P-07, P-02/P-09. Produto da vez (anchor): nada.

### 2027-01-01 — Sessão 46 (P-21: desenho de `panel`, `header`, `note` e `dashedLine` do `CheckpointChrome`)

- **Pedido/decisão**: na abertura, o dono seguiu a recomendação: fechar as lacunas de teste das demais linhas de desenho de `CheckpointChrome` (`CheckpointChrome.java:21-64`: `panel`, `header`, `note`, `dashedLine`) com `GuiGraphicsExtractor` mockado, sem mudar produção e sem dependência nova (Mockito 5.18.0 já está em `testImplementation` desde o PR #583). Fora de escopo: código de produção, telas do `checkpoint`, conferência visual no Prism (P-21 segue aberta), demais limites de P-21.
- **Feito (PR #587, commits `ad52ff6`→`6b10429` + registro)**: `CheckpointChromeTest` ganhou 9 testes de caracterização: `panelDrawsFillOutlineAndAccent`, `panelClampsAccentToNarrowWidth`, `panelDrawsNothingForNonPositiveSize` (0/-1 largura, 0/-5 altura), `headerDrawsPanelWithHeaderGeometry` (largura 500), `noteDrawsPanelAtRequestedYWithRequestedAccent` (500/31/19, RED), `dashedLineDrawsDashesAndClipsLastDash` (100→116), `dashedLineDrawsNothingForEmptyOrReversedRange`, `dashedLineStopsAtExactPeriodBoundary` (100→114, 2 traços), `dashedLineClipsDashShorterThanDashOn` (100→102); 282 testes no `checkpoint` (273 antes; 15 em `CheckpointChromeTest`) e `PENDING.md` P-21/`OVERVIEW.md`.
- **Testes/CI**: testes de caracterização (nascem verdes; sem rodada vermelha por asserção; prova nas mutações). CI verde `ad52ff6`: `Pack` 53176619507 / `CI Private Files` 53176619453; delta pós-revisão `6b10429`: `Pack` 53177371950 / `CI Private Files` 53177371930, com 282 `PASSED` no job `mods (checkpoint)` e 15 `CheckpointChromeTest` `PASSED`.
- **Revisões**: só `adversarial-reviewer` (não é §4; relatório literal `/tmp/opencode/oficina-p46-chrome-draw/relatorio-adversarial.md`): sem crítico; Importante 1 era a tabela de mutações ausente e a frase "provam" no corpo antes de medir (corrigido no corpo final); Importante 2 era o registro ausente neste PR (feito aqui); Importante 3 era a fronteira exata de período em `dashedLine` (`y < toY`→`y <= toY` sobrevivia) — aplicados `dashedLineStopsAtExactPeriodBoundary` e `dashedLineClipsDashShorterThanDashOn` em `6b10429`; sugestão 4 (valores não canônicos em `header`/`note`) aplicada; sugestão 5 ("equivalente por leitura, não provado") aplicada. Sem crítico/importante aberto; delta só de teste, sem releitura.
- **Mutações**: 6 PRs rascunho `mut/p46-m1`..`m6` (#588–#593, base `test/checkpoint-chrome-draw-helpers` em `6b10429`; patches `/tmp/opencode/oficina-p46-chrome-draw/mut/`, previsão `/tmp/opencode/oficina-p46-chrome-draw/previsao.txt`), fechados por `fechar-mutacoes.sh`; **6 mortas**, todas com os nomes previstos (lidas por `ci-falhas-lote.sh ... 588 593 Pack`): m1 #588 `eed3c9c` run 53177638820 guarda `<=0`→`<0` → `panelDrawsNothingForNonPositiveSize`; m2 #589 `a7d4bf9` run 53177649775 sem clamp do acento → `panelClampsAccentToNarrowWidth`, `footerClampsAccentToNarrowPanel`; m3 #590 `1949ef8` run 53177662602 `HEADER_X`→`NOTE_X` no `header` → `headerDrawsPanelWithHeaderGeometry`; m4 #591 `77642f1` run 53177673964 `NOTE_X`→`HEADER_X` no `note` → `noteDrawsPanelAtRequestedYWithRequestedAccent`; m5 #592 `e82d7d1` run 53177685429 sem `Math.min(y + DASH_ON, toY)` → `dashedLineClipsDashShorterThanDashOn`, `dashedLineDrawsDashesAndClipsLastDash`; m6 #593 `a337e2e` run 53177695709 `y < toY`→`y <= toY` → `dashedLineStopsAtExactPeriodBoundary`. A guarda `toY <= fromY` de `dashedLine` é equivalente por leitura, não provado (o laço `y < toY` já não roda quando `toY <= fromY`, sem efeito colateral); não publicada. Nenhum sobrevivente; sem `workflow_dispatch`.
- **Não verificado**: render real no jogo/Prism (o mock prova chamadas de desenho, não efeito visual; P-21 continua aberta por conferência visual, contraste e estados); Java/Gradle não rodam na VM (só CI); equivalência da guarda `toY <= fromY` por leitura, não provada.
- **Fica**: P-21 aberta só pela conferência visual no Prism/limites de contraste; P-01/P-06/P-10/P-12–P-15/P-17/P-19/P-22 (manual/setup), P-20 (setup Modrinth/limites residuais), P-07, P-02/P-09. Produto da vez (anchor): nada.

### 2027-01-01 — Sessão 45 (P-21: desenho de `CheckpointChrome.footer` testado com `GuiGraphicsExtractor` mockado)

- **Pedido/decisão**: na abertura, o dono seguiu a recomendação e aprovou o plano + a adição de `org.mockito:mockito-core:5.18.0` só em `testImplementation` no `checkpoint` (mesma versão do `simplebutbetter`; alternativa seam em produção descartada): fechar as lacunas de teste da linha de desenho de `CheckpointChrome.footer` (`CheckpointChrome.java:48-54`), sem mudar produção. Fora de escopo: conferência visual no Prism (P-21 segue aberta), `CONFIRM_PANEL_BOTTOM`, contraste e demais limites de P-21.
- **Feito (PR #583, commits `15ec7b3`→`fd94690` + registro)**: `mods/checkpoint/build.gradle`/`gradle.properties` ganharam `mockito_version=5.18.0` e `testImplementation "org.mockito:mockito-core:${project.mockito_version}"`; `CheckpointChromeTest` ganhou 4 testes de caracterização com `GuiGraphicsExtractor` mockado (`InOrder` + `verifyNoMoreInteractions`/`verifyNoInteractions`): `footerDrawsPanelInBoundsWithBrassAccent` (427×240/174 → `fill(8,185,419,236,CARD)`, `outline(8,185,411,51,CARD_BORDER)`, `fill(8,185,11,236,BRASS)`), `footerDrawsAtMinimumHeightBoundary` (427×121/65 → `y=66`), `footerClampsAccentToNarrowPanel` (largura 17 → painel 1, acento 1) e `footerDrawsNothingWithoutRoom` (120/0, 121/66, largura 16 → nenhuma chamada). 273 testes no `checkpoint` (269 antes); `PENDING.md` P-21, `OVERVIEW.md`.
- **Testes/CI**: testes de caracterização (nascem verdes; sem rodada vermelha por asserção; prova nas mutações). CI verde `15ec7b3`: `Pack` 53172446386 / `CI Private Files` 53172446272; delta pós-revisão `fd94690`: `Pack` 53173184971 / `CI Private Files` 53173184877, com 6 `CheckpointChromeTest` `PASSED` e 273 no job `mods (checkpoint)`.
- **Revisões**: só `adversarial-reviewer` (não é §4; relatório literal `/tmp/opencode/oficina-p45-footer-draw/relatorio-adversarial.md`): sem crítico; Importante 1 era atualizar o P-21 neste PR (feito no registro); Importante 2 era registrar que as mutações atingem linhas de produção fora do diff por ser PR de teste de caracterização (feito no corpo do PR e aqui); sugestão 4 aplicada em `fd94690` (teste no limiar mínimo); sugestões 3/5 anotadas no corpo/Tabela. Sem crítico/importante aberto; delta só de teste, sem releitura.
- **Mutações**: 3 PRs rascunho `mut/p45-m1`..`m3` (#584–#586, base `test/p21-footer-draw` em `fd94690`, patches `/tmp/opencode/oficina-p45-footer-draw/mut/`, previsão `/tmp/opencode/oficina-p45-footer-draw/previsao.txt`), fechados por `fechar-mutacoes.sh`; **3 mortas**, todas com os nomes previstos (lidas por `ci-falhas-lote.sh ... 584 586 Pack`): m1 #584 `caab906` run 53173454674 `bounds[1],bounds[0]` → `footerClampsAccentToNarrowPanel`, `footerDrawsAtMinimumHeightBoundary`, `footerDrawsPanelInBoundsWithBrassAccent`; m2 #585 `11837d1` run 53173466428 sem `if (bounds == null) return` → `footerDrawsNothingWithoutRoom` (NPE em `CheckpointChromeTest.java:52`); m3 #586 `65d7d67` run 53173476380 `BRASS`→`YELLOW` → os 3 testes de desenho. A 4ª ("geometria inline antiga") é equivalente por leitura: `footer` antigo tinha as mesmas recusas e `panel` já retorna para largura <= 0, mesmos draws para todo `(width, height, contentBottom)`; não publicada. Nenhum sobrevivente; sem `workflow_dispatch`.
- **Não verificado**: render real no jogo/Prism (o mock prova chamadas de desenho, não efeito visual; P-21 continua aberta por conferência visual, contraste e estados); Java/Gradle não rodam na VM (só CI); equivalentes de `footerPanel` em larguras/alturas fora dos casos testados.
- **Fica**: P-21 aberta só pela conferência visual no Prism/limites de contraste; P-01/P-06/P-10/P-12–P-15/P-17/P-19/P-22 (manual/setup), P-20 (setup Modrinth/limites residuais), P-07, P-02/P-09. Produto da vez (anchor): nada.

### 2027-01-01 — Sessão 44 (P-12/P-16: testes de mixins, sort e entrypoint no `simplebutbetter`)

- **Pedido/decisão**: na abertura, o dono seguiu a recomendação ("sim pode seguir") e aprovou o plano ("aprovo"): fechar lacunas de teste do `simplebutbetter` sem mudar produção — `MixinTargetsTest` lê `@Accessor`/`@Invoker` das 4 interfaces, `SortClientTest` cobre `updatePositions` por reflexão e novo `SimpleButBetterModTest` cobre `onInitialize` e handlers de reroll/sort; `onInitializeClient`/`ScreenEvents` e Prism ficam fora. Mudança do plano: a anotação `@Mixin` não é lida por reflexão; o teste mapeia interface→alvo explicitamente.
- **Feito (PR #572, commits `6dc8311`→`5d65cc5` + registro)**: `MixinTargetsTest.mixinAnnotationsMatchTargetMembers` lê `@Accessor.value()`/`@Invoker.value()` de `MerchantMenuAccessor`, `MerchantScreenAccessor`, `ContainerScreenAccessor` e `AbstractVillagerAccessor`, confere campo/método no alvo (campo e método alvo não estáticos, tipo/retorno compatíveis; 7 métodos); `SortClientTest.updatePositionsPlacesButtonsFromAccessorAndScreenWidth` chama `updatePositions` por reflexão em 3 cenários (`10/30/200/320` → `168,8`/`190,8`; `125/9/176/426` → `303,9`/`325,9`; `125/9/176/340` → `259,0`/`281,0`); `SimpleButBetterModTest` (arquivo novo) tem 3 testes: registro dos dois payloads em `PayloadTypeRegistry.serverboundPlay()` e de um receiver por tipo; handler de reroll obtém `context.player()`/`context.server()` e agenda `RerollServer.handle(player)` via `execute` (não antes do runnable); handler de sort agenda `SortServer.handle(player, modo)` para `ROWS` e `COLUMNS` conforme `payload.mode()`. 5 testes novos; 129 no `simplebutbetter` (124 antes).
- **Testes/CI**: testes de caracterização (nascem verdes; sem rodada vermelha por asserção; prova nas mutações). CI verde `6dc8311`: `Pack` 53168684568 / `CI Private Files` 53168684601; delta pós-revisão `5d65cc5`: `Pack` 53169235222 / `CI Private Files` 53169235406; job `mods (simplebutbetter)` com 129 `PASSED`.
- **Revisões**: só `adversarial-reviewer` (relatório literal `/tmp/opencode/oficina-p44-simplebutbetter-tests/relatorio-adversarial.md`): Importante 1 (sort só exercitava `COLUMNS`, então modo fixo em `COLUMNS` sobreviveria) e Importante 2 (`updatePositions` usava `imageWidth` 176 nos dois cenários e `screen.width` não se distinguia de constante `>=345`), aplicados em `5d65cc5` com os dois modos no sort e 3 cenários (imageWidth 200; largura 340), mais sugestões 3/4/5 (comentário do mapeamento explícito, `value()` obrigatório documentado, método alvo do `@Invoker` não estático). Sem crítico/importante aberto; delta só de teste, sem releitura.
- **Mutações**: 10 PRs rascunho `mut/p44-m1`..`m10` (#573–#582, base `test/simplebutbetter-wiring-mixins` em `5d65cc5`; patches em `/tmp/opencode/oficina-p44-simplebutbetter-tests/patches/`, previsão em `.../previsao.txt`), fechados por `fechar-mutacoes.sh`; **10 mortas**, todas com os nomes previstos (lidas por `ci-falhas-lote.sh ... 573 582 Pack`): m1 #573 `cb83324` run 53169524700 `@Accessor` `trader`→`traderx` → `MixinTargetsTest.mixinAnnotationsMatchTargetMembers`; m2 #574 `ca893c3` run 53169535159 `@Invoker` `updateTrades`→`updateTradesX` → o mesmo; m3 #575 `11b514e` run 53169545149 colunas com `positions[0/1]` → `SortClientTest.updatePositionsPlacesButtonsFromAccessorAndScreenWidth`; m4 #576 `450ce1c` run 53169556212 `screen.width`→`0` → o mesmo; m5 #577 `c7da4c1` run 53169568716 sem `register` do sort → `SimpleButBetterModTest.onInitializeRegistersPayloadTypesAndReceivers`; m6 #578 `2eaebdc` run 53169582570 `SortServer.handle(player, SortMode.ROWS)` → `sortReceiverSchedulesHandleWithPayloadMode`; m7 #579 `94d99d0` run 53169591685 reroll sem `execute` → `rerollReceiverSchedulesHandleOnServerThread`; m8 #580 `2434e61` run 53169602721 `SortMode.COLUMNS` fixo no lugar de `payload.mode()` → `sortReceiverSchedulesHandleWithPayloadMode`; m9 #581 `079a906` run 53169613139 `getImageWidth()`→`176` → `updatePositionsPlacesButtonsFromAccessorAndScreenWidth`; m10 #582 `79069ba` run 53169624856 `screen.width`→`426` → o mesmo. Nenhum sobrevivente; sem `workflow_dispatch`.
- **Não verificado**: Prism 26.4.1 (P-12/P-13/P-16 continuam abertos para conferência manual); `SimpleButBetterClient.onInitializeClient`/`ScreenEvents` sem teste unitário; mocks não provam comportamento real do Minecraft/Fabric; `@Mixin` não é lido por reflexão (mapeamento explícito; novo accessor precisa entrar no mapa); `SortClient.register()`/eventos Fabric sem teste.
- **Fica**: P-12 e P-16 abertos só pelos itens manuais no Prism (e `SortClient.register()`/eventos sem teste); P-13/P-21 idem; P-20 (setup Modrinth e limites residuais), P-22 (CurseForge), P-07, P-01/P-06/P-10–P-17/P-19 e P-02/P-09. Produto da vez (anchor): nada.

### 2027-01-01 — Sessão 43 (P-20: erro de download no caminho sha256 do `mrpack.py`)

- **Pedido/decisão**: na abertura, o dono seguiu a recomendação e aprovou o plano escolhendo a redação 2 (recomendada): fechar o limite residual de P-20 no `tools/mrpack.py` (falha de download esgotada engolida por `except MrpackError: continue` virava "nenhum arquivo ... bate com o hash"). Decidido: continuar tentando os próximos candidatos, guardar só o primeiro erro de download, mensagem `"{rel_meta}: não consegui conferir o sha256 da versão {version_id}: {download_error}"` com `from download_error`, mantendo a mensagem antiga quando não houve falha de download. Fora de escopo: setup real do Modrinth, prazo total/timeout, ordem `headers`→`close()`, `_download_bytes` para sha512, outras mensagens, `modrinth_publish.py`.
- **Feito (PR #567, commits `dfd64d7`→`5b35ada`→`a09905e` + registro)**: `tools/mrpack.py` ganhou `download_error = None` no laço de candidatos de `build_mrpack`; `except MrpackError as exc` guarda o primeiro erro e mantém o `continue`; no `if chosen is None`, se `download_error is not None` levanta `MrpackError` com a redação escolhida e `from download_error`, senão mantém a mensagem de hash. `tools/tests/test_modrinth.py`: 5 testes novos (`test_sha256_download_failure_reports_download_error`, `test_sha256_first_candidate_download_failure_still_tries_next`, `test_sha256_hash_mismatch_without_download_error_keeps_message`, `test_sha256_download_error_not_hidden_by_hash_mismatch_candidate`, `test_sha256_keeps_first_of_two_download_failures`), conferindo mensagem exata, `__cause__`, tentativas/sleeps, ordem de URLs e contagem de chamadas; 279 testes no total (274 antes).
- **Testes/CI**: rodada vermelha `dfd64d7` (`Pack` 53164866380, `CI Private Files` 53164866389 verde): 2 falhas por asserção (`test_sha256_download_failure_reports_download_error`, `test_sha256_download_error_not_hidden_by_hash_mismatch_candidate`) e 2 controles verdes; verde `5b35ada`: `Pack` 53165186628 / `CI Private Files` 53165186681; delta de testes `a09905e` (após revisão): `Pack` 53165697397 / `CI Private Files` 53165697390 (`Ran 279 tests`, verde). A versão final dos testes não teve rodada vermelha própria; prova nas mutações.
- **Revisões**: `security-auditor` e `adversarial-reviewer` leram `origin/main..5b35ada` (relatórios literais `/tmp/opencode/oficina-p43-mrpack-sha256/relatorio-{security,adversarial}.md`): security sem achados; adversarial Importante 1 (nenhum teste fixava "reportar só o primeiro erro de download") e sugestão 1 (`from download_error` não asserido), aplicados em `a09905e` com o teste `test_sha256_keeps_first_of_two_download_failures` e asserções de `__cause__`; Importante 2 (frase do PENDING) aplicado no registro deste PR. Só teste depois da revisão (sem delta de lógica de produção), sem releitura.
- **Mutações**: 4 PRs rascunho `mut/p43-m1`..`m4` (#568–#571, base `fix/mrpack-sha256-download-error` em `a09905e`; previsão em `/tmp/opencode/oficina-p43-mrpack-sha256/previsao.txt`), fechados por `fechar-mutacoes.sh`; **4 mortas**, todas com os nomes previstos (lidas por `ci-falhas-lote.sh ... 568 571 Pack`): m1 #568 `a57e064` run 53165983093 sem guardar o erro → os 3 testes de mensagem nova; m2 #569 `c8910df` run 53165998665 sobrescrevendo `download_error` → `test_sha256_keeps_first_of_two_download_failures`; m3 #570 `291ac70` run 53166012413 sem `from download_error` → os 2 testes com `__cause__`; m4 #571 `82356db` run 53166027325 `continue`→`break` → `test_sha256_keeps_first_of_two_download_failures` e `test_sha256_first_candidate_download_failure_still_tries_next` (este por `MrpackError` não tratada, não asserção). Nenhum sobrevivente; sem `workflow_dispatch`.
- **Não verificado**: API/CDN reais (testes usam opener falso; upload/setup real do Modrinth segue em P-20); limites residuais de P-20 continuam (prazo total/timeout, ordem `headers`→`close()`, `_download_bytes` só com sha256; nome reservado de Windows só lógica no Linux; teto total 64 MiB); Windows.
- **Fica**: P-20 aberta pelo setup real do Modrinth e limites residuais; P-19 (conferência manual), P-22 (CurseForge), P-07, P-01/P-06/P-10–P-17/P-21 e P-02/P-09. Produto da vez (anchor): nada.

### 2027-01-01 — Sessão 42 (P-19: symlink em componentes intermediários no `site.py`)

- **Pedido/decisão**: na abertura, o dono seguiu a recomendação e aprovou o plano ("sim"): fechar no `site.py` isolado a lacuna de P-19 (symlink em componentes intermediários de `mods/<id>/src/...` e `versions/<mc>/...`), opção A com helper `_reject_symlink_components(path, root)` percorrendo os componentes abaixo de `repo_root` e lançando `SiteError("symlink não permitido em <componente>")`, com chamadas em `_profile_modules` (`path.parent`), `_own_mods` (`mods_dir` e `metadata_path.parent`) e `_source_origins` (`root.parent`), preservando checks e mensagens finais existentes. Fora de escopo: `compose.py`, `mrpack.py`, `curseforge.py`, assets (`_load_config`), symlinks em `_site`, ancestrais acima de `repo_root`, HTML/CSS/conteúdo, deploy/navegador (resto de P-19).
- **Feito (PR #560, commits `4f5e962`→`a72c7c0`→`bc04e31` + registro)**: `tools/site.py` ganhou `_reject_symlink_components(path, root)` (percorre `path.relative_to(root).parts` montando `current` e recusa `current.is_symlink()`; docstring diz que não checa `root`) e 5 chamadas: `_source_origins` (`root.parent`, antes de `root.is_symlink()`), `_profile_modules` (`path.parent`, antes de `_read_toml`), `_own_mods` (`mods_dir`, antes de `is_dir`; e `metadata_path.parent`, antes de `metadata_path.is_symlink()`). `tools/tests/test_site.py`: 5 testes novos em `SiteTestCase` (`test_site_rejects_symlinked_own_mod_intermediate_src`, `..._mods_dir` com alvo externo vazio, `..._profile_path`, `..._version_dir`, `..._modules_tree`), cada um conferindo "symlink", o caminho do componente e ausência de `index.html`; 274 testes no total (269 antes). Nota de custo: `_reject_symlink_components` de uma linha por componente (caminhos curtos), sem dependência nova.
- **Testes/CI**: rodada vermelha `4f5e962` (`Pack` 53158942319, `CI Private Files` 53158942391 verde): os 5 testes novos falharam com `SiteError not raised` (`Ran 274 tests ... FAILED (failures=5)`), antes do fix o build concluía sem erro nos 5 cenários; verde da implementação `a72c7c0`: `Pack` 53159250357 / `CI Private Files` 53159250187; delta da revisão `bc04e31`: `Pack` 53160099460 / `CI Private Files` 53160099487. A versão final dos testes (delta) não teve rodada vermelha própria; prova nas mutações.
- **Revisões**: `security-auditor` e `adversarial-reviewer` leram `origin/main..a72c7c0` (relatórios literais `/tmp/opencode/oficina-p42-site-symlinks/relatorio-{security,adversarial}.md`): sem crítico/importante/médio de segurança; adversarial achou I1 (o teste de `mods` symlink passava pela linha de `metadata_path.parent` mesmo sem a linha de `mods_dir`) e M1 (registro ausente). Aplicados no delta `bc04e31`: teste de `mods` symlink aponta para `TemporaryDirectory()` vazio (isola a linha de `mods_dir`), docstring do helper (security sugestão 3 / adversarial B1). Não aplicados: security baixo 1 (TOCTOU entre `is_symlink()` e leitura; pré-existente, modelo de ameaça é symlink commitado), security baixo 2 (`assets_dir` programático com ancestral symlink; CLI só usa `site`, já checado), security sugestão 4/B2 (alvos fora do repo nos outros testes e lacunas pré-existentes `mod_dir.is_symlink()`/dangling symlink seguem como limites); `relative_to` fora de `root` continua `ValueError` (nenhum chamador real). Sem achado crítico/importante aberto.
- **Mutações**: 6 PRs rascunho `mut/p42-m01`..`m06` (#561–#566, base `fix/site-symlink-components` em `bc04e31`; patches e previsão em `/tmp/opencode/oficina-p42-site-symlinks/{patches,previsao.txt}`), fechados por `fechar-mutacoes.sh`; **6 mortas**, todas com os nomes previstos (lidas por `ci-falhas-lote.sh ... 561 566 Pack`): m01 #561 `da4222a` run 53160832930 sem a chamada em `metadata_path.parent` → `test_site_rejects_symlinked_own_mod_intermediate_src`; m02 #562 `d413f6f` run 53160846508 sem a chamada em `mods_dir` → `test_site_rejects_symlinked_mods_dir`; m03 #563 `9e7c6f2` run 53160859303 sem a chamada em `_profile_modules` → `test_site_rejects_symlinked_profile_path`; m04 #564 `a3dc7ec` run 53160870090 sem a chamada em `_source_origins` → `test_site_rejects_symlinked_modules_tree`; m05 #565 `9c21259` run 53160883331 helper checando só o último componente → `test_site_rejects_symlinked_own_mod_intermediate_src`; m06 #566 `734b8e2` run 53160895355 helper retornando em vez de lançar → os 5 testes. Nenhum sobrevivente; sem `workflow_dispatch`.
- **Não verificado**: Windows/junctions/hardlinks (CI Linux); TOCTOU com escrita concorrente na árvore (só leitura); `assets_dir` programático com ancestral symlink (fora da CLI); ancestral acima de `repo_root` (incluindo `repo_root` symlink, fora do escopo); `mod_dir.is_symlink()` e symlink pendurado sem teste próprio (lacunas pré-existentes); Python do runner (3.12) × 3.14 das sondas; resto de P-19 (navegador real/Pages/deploy).
- **Fica**: P-19 aberta só pelo lado manual (navegador real desktop/estreito, contraste, foco, links relativos em `/oficina/`, cópia do comando, deploy ao vivo do Pages e nome `Vanilla But Better` no visual), com a parte de symlink fechada nesta sessão; P-20 (setup real Modrinth e limites residuais), P-22 (CurseForge), P-07, P-01/P-06/P-10–P-17/P-21 e P-02/P-09. Produto da vez (anchor): nada.

### 2027-01-01 — Sessão 41 (P-20: retry do download transitório do CDN no mrpack)

- **Pedido/decisão**: na abertura, o dono seguiu a recomendação (limite residual do P-20) e aprovou o plano ("sim"): repetir GET transitório do CDN em `tools/mrpack.py` `_download_bytes` (opção A: dentro do próprio download), 3 tentativas (`API_RETRY_ATTEMPTS`), backoff 1s/2s via `retry_delay_seconds`, `Retry-After` só de `HTTPError` em 429/5xx (teto 10s; ausente/inválido/`ValueError`/4xx≠429/`_CdnUrlError`/`_DownloadLimitError` sem retry), `headers` lido antes de `exc.close()` best-effort e zerado a cada exceção, `Request` novo por tentativa, `timeout=60` por tentativa, limite de bytes fora do `try`, mensagem final `não consegui baixar {url}: {exc}` e `MrpackError` inalterados. Fora de escopo: `modrinth_url.py`, `_fetch_version`, `modrinth_publish.py`, `curseforge.py`, cache, prazo total, chamada real e workflow.
- **Feito (PR #549, commits `8d6d99c`→`5e0b92e`→`c9d6721` + registro)**: `tools/mrpack.py` `_download_bytes` ganhou laço `for attempt in range(API_RETRY_ATTEMPTS)` com `Request` novo por tentativa, `timeout=60`; captura `(URLError, TimeoutError, OSError, ValueError, HTTPException)`, guarda `exc.headers` e fecha `HTTPError` best-effort (`except OSError: pass`) antes de retentar; usa `_is_retryable_fetch_error` (429/5xx via `is_retryable_status`, rede/`HTTPException`; `ValueError` não) e `retry_delay_seconds(attempt, headers)`; `_CdnUrlError` e `_DownloadLimitError` continuam fora do retry; teto de bytes conferido depois do `try`. `tools/tests/test_modrinth.py`: 10 testes novos (status transitório/backoff, `Retry-After` segundos/teto/inválido, misto status→rede, erros de rede, desistência em 3, não-retry de 404/404+`Retry-After`/`ValueError`, não-retry de `_CdnUrlError` pós-open/`_CdnUrlError` no open/limite, close do corpo no retry/404, `Request` distinto + `User-Agent` + timeout, corpos fechados também na 3ª falha) e `test_download_bytes_wraps_low_level_exceptions` ajustado (`ValueError` 1 chamada; `HTTPException` 3 chamadas, sleeps `[1.0, 2.0]`); 269 testes no total (259 no `origin/main`; a Sessão 40 registrou 258, contagem real medida no `origin/main`: 259 `def test_`).
- **Testes/CI**: rodada vermelha `8d6d99c` (`Pack` 53154437370, `CI Private Files` 53154437445 verde): 9 métodos falharam por asserção (`test_download_bytes_clamps_retry_after_header`, `closes_http_error_body`, `gives_up_after_three_transient_failures`, `honors_retry_after_seconds`, `invalid_retry_after_falls_back_to_backoff`, `retries_network_errors`, `retries_transient_status_with_backoff`, `retry_after_applies_only_to_status_attempt`, `wraps_low_level_exceptions`); o contador do unittest deu `failures=12` porque `retries_network_errors` tem 4 subTests; 2 métodos passaram de primeira (`does_not_retry_non_transient_failures`, `does_not_retry_cdn_url_error_or_download_limit`). Verde da implementação `5e0b92e`: `Pack` 53154721332 / `CI Private Files` 53154721308; delta de testes `c9d6721`: `Pack` 53155481042 / `CI Private Files` 53155481124. A versão final dos testes (delta das revisões) não teve rodada vermelha própria; prova nas mutações.
- **Revisões**: `security-auditor` e `adversarial-reviewer` leram `origin/main..5e0b92e` (relatórios literais `/tmp/opencode/oficina-p41-download-retry/relatorio-{security,adversarial}.md`): sem crítico/importante/médio. Aplicados no delta `c9d6721` (só testes): `_CdnUrlError` levantado dentro de `open()` sem retry (security S2), corpos dos 3 `HTTPError` fechados na desistência (adversarial B2), `User-Agent` do `Request` conferido (adversarial S1); registro atualizado (adversarial M1) e texto de risco corrigido (B1: `timeout=60` é de inatividade, não prazo total; custo por candidato). Não aplicados: security S1 (restringir `HTTPException`/`OSError` genéricos no helper compartilhado mudaria `_fetch_version`, fora de escopo), adversarial S2 (`continue` redundante mantido para não gerar delta de lógica de produção) e B3 (ordem `headers`→`close()` não é distinguível com `HTTPError` padrão; limite registrado).
- **Mutações**: 10 PRs rascunho `mut/p41-m01`..`m10` (#550–#559, base `fix/mrpack-download-retry` em `c9d6721`; patches e previsão em `/tmp/opencode/oficina-p41-download-retry/{patches,previsao.txt}`), fechados por `fechar-mutacoes.sh`; **10 mortas**, todas com os nomes previstos (lidas por `ci-falhas-lote.sh ... 550 559 Pack`): m01 #550 1908cf0 run 53155758363 os 9 previstos; m02 #551 fa5056f run 53155771619 os 3 previstos; m03 #552 0bffa5f run 53155781888 os 2 previstos + `test_download_bytes_closes_http_error_body` além da previsão (o retry de 404 faz o `SequenceOpener` estourar no teste de close); m04 #553 98624fb run 53155793329 os 3 previstos; m05 #554 11011cd run 53155804681 os 6 previstos; m06 #555 1be3583 run 53155815422 os 2 previstos; m07 #556 0330bed run 53155827427 o 1 previsto; m08 #557 de120f1 run 53155839160 o 1 previsto; m09 #558 132fb54 run 53155850895 os 2 previstos (ERROR do unittest: `ValueError` não embrulhado); m10 #559 45d1d55 run 53155859782 os 3 previstos. Nenhum sobrevivente; sem `workflow_dispatch`.
- **Não verificado**: nenhuma chamada real ao CDN com 429/5xx/`Retry-After`/falha de rede (openers falsos e `time.sleep` mockado); Python 3.12 do runner × 3.14 das sondas; pior caso de tempo é conta, e `timeout=60` é timeout de inatividade de socket (não prazo de parede) sem orçamento por build — o custo é por candidato do `build_mrpack`; `except OSError: pass` do `close()` não exercitado com close falhando; a ordem `headers` antes de `close()` não é distinguível com `HTTPError` padrão (sobrevive a teste); o fluxo público `build_mrpack` com CDN 503 nas 3 tentativas continua virando "nenhum arquivo ... bate com o hash" (pré-existente, não testado em integração); `_download_bytes` só roda em pack com `hash-format = "sha256"` (o pack atual usa `sha512`).
- **Fica**: P-20 aberta (setup real do Modrinth/projetos/tokens/upload/validação remota; limites residuais: sem cache, amplificação de tempo por candidato/sem prazo de parede, erro final do download engolido pelo `build_mrpack`, nomes de Windows), P-22 (CurseForge), P-07 (medição/decisão), P-01/P-06/P-10–P-17/P-19/P-21 (Prism/Crafty/navegador). Produto da vez (anchor): nada.

### 2027-01-01 — Sessão 40 (P-20: `Retry-After` no retry de GET transitório do Modrinth)

- **Pedido/decisão**: na abertura, o dono seguiu a recomendação (fatia residual do P-20) e aprovou o plano ("aprovo"): honrar `Retry-After` (delay-seconds ou data HTTP) nos GET transitórios (429/5xx) do Modrinth em `mrpack.py` e `modrinth_publish.py`, opção A (substitui o backoff daquela tentativa, teto 10 s, inválido/ausente volta ao backoff 1s/2s, data passada/zero → 0.0, data sem timezone → UTC); header só em status retryável de GET; POST e erro de rede como antes; fora de escopo: cache das chamadas, `_download_bytes` do CDN, `Retry-After` em erro de rede, chamada real com falha induzida e mudança de workflow.
- **Feito (PR #532, commits `5d7a406`→`64c5047`→`0bbf91a`→`f237f2d` + registro)**: `tools/modrinth_url.py` ganhou `API_RETRY_AFTER_MAX_SECONDS = 10.0` e `retry_delay_seconds(attempt, headers=None, *, now=None)` com `_header_value` (dict/`Message`/case-insensitive) e `_parse_retry_after` (só `str`; `isascii()`+`isdigit()`; `digits = text.lstrip("0") or "0"`; comparação de comprimento com os dígitos do teto antes do `int`; data via `parsedate_to_datetime` com `TypeError/ValueError/IndexError/OverflowError` capturados, naive → UTC, `<=0` → 0.0, teto 10 s); `tools/mrpack.py` `_fetch_version` guarda `exc.headers` do `HTTPError` antes do `close` e passa ao helper; `tools/modrinth_publish.py` `_urllib_request` devolve `(status, headers, payload)` no sucesso e no `HTTPError` (headers antes do `close`) e `_request` passa `response_headers` só no ramo de status retryável (erro de rede chama o helper sem header; POST segue `can_retry` falso); `tools/tests/test_modrinth.py` ajustou `FakeResponse`/`FakeTransport`/`SequenceTransport` ao retorno de 3 elementos e ganhou 12 testes novos (helper, mrpack, publicação), 258 no total.
- **Testes/CI**: rodada vermelha `5d7a406` (esqueleto do helper devolvendo o backoff 1s/2s + plumbing do transporte, sem ler header): `Pack` 53088089314 falhou no job `test`/`Testes do compositor` com 9 métodos novos falhando por asserção (`test_retry_delay_accepts_retry_after_boundaries`, `..._honors_retry_after_header`, `..._parses_http_date_retry_after`, `test_fetch_version_clamps_retry_after_header`, `test_fetch_version_honors_retry_after_seconds`, `test_fetch_version_retry_after_applies_only_to_status_attempt`, `test_get_project_honors_retry_after_from_urllib_http_error`, `test_get_project_honors_retry_after_header`, `test_request_clamps_and_falls_back_retry_after_header`); `CI Private Files` 53088089371 verde; 3 métodos novos passaram de primeira (fallback inválido do helper, fallback inválido do mrpack, POST ignora header). `64c5047` verde: `Pack` 53088356554 / `CI Private Files` 53088356591. Delta `0bbf91a` verde: `Pack` 53089011529 / `CI Private Files` 53089011533. Delta2 `f237f2d` verde: `Pack` 53089395404 / `CI Private Files` 53089395382. A versão final dos testes dos deltas (casos novos do helper, 404 com `Retry-After`, misto da publicação, zeros à esquerda) **não teve rodada vermelha própria**; prova nas revisões/sondas e nas 16 mutações.
- **Revisões**: `security-auditor` e `adversarial-reviewer` leram `origin/main..64c5047` (relatórios literais `/tmp/opencode/oficina-p40-retry-after/relatorio-{security,adversarial}.md`), o delta `64c5047..0bbf91a` (`...-delta.md`) e o delta2 `0bbf91a..f237f2d` (`...-delta2.md`): sem crítico/alto/médio no final. Aplicados: teste misto da publicação `429 Retry-After 4 → _TransientNetworkError → 200` (`sleeps == [4.0, 2.0]`), 404 com `Retry-After` sem sleep nos dois módulos, casos `{"RETRY-AFTER": "6"}`, `{"Retry-After": "٥"}` e `"9"*5000` no helper, `HTTPError` de teste com `Message`, `isinstance` único no `mrpack`; no delta2, ambos acharam a regressão do `int(text)` com >4300 zeros à esquerda (`"0"*5000+"5"` levantava `ValueError`), corrigida com `digits` sem zeros + limite derivado do teto e testes `"0"*5000`→0.0, `"0"*5000+"5"`→5.0, `"0"*5000+"11"`→10.0. Segurança (baixa, aceita no plano): teto é por tentativa (pior caso ~21 chamadas × 2 × 10 s ≈ 7 min no job `test` de 20 min; ~2 min na publicação); sem teto agregado.
- **Mutações**: 16 PRs rascunho `mut/p40-m01`..`m16` (#533–#548, base `fix/modrinth-retry-after` em `f237f2d`; patches `/tmp/opencode/oficina-p40-retry-after/patches/`, previsão `.../previsao.txt`), fechados por `fechar-mutacoes.sh`; **16 mortas** na 1ª rodada, todas com os nomes previstos (lidas por `ci-falhas-lote.sh ... 533 548 Pack`): m01 #533 4872d1d run 53089686126 os 3 previstos (`test_retry_delay_accepts_retry_after_boundaries` com ERROR no subteste `"9"*5000`, `test_fetch_version_clamps_retry_after_header`, `test_request_clamps_and_falls_back_retry_after_header`); m02 #534 b3822c7 run 53089697925 `test_retry_delay_parses_http_date_retry_after`; m03 #535 e83dcd5 run 53089708307 `test_retry_delay_honors_retry_after_header`; m04 #536 4c37f98 run 53089718915 `test_retry_delay_falls_back_on_invalid_retry_after`; m05 #537 62e1120 run 53089728036 `test_retry_delay_parses_http_date_retry_after`; m06 #538 b4a7511 run 53089738897 o mesmo (ERROR: data naive comparada com aware); m07 #539 c931c2d run 53089747943 os 10 previstos; m08 #540 c9c4ee5 run 53089757282 os 3 do mrpack previstos; m09 #541 3ca078b run 53089768677 `test_get_project_honors_retry_after_from_urllib_http_error`; m10 #542 ff80082 run 53089777938 os 4 previstos da publicação; m11 #543 9258c48 run 53089787300 `test_request_get_retry_after_applies_only_to_status_attempt`; m12 #544 4f2145b run 53089796664 os 3 de POST previstos; m13 #545 3fa9a55 run 53089807149 os 2 previstos + `test_retry_delay_accepts_retry_after_boundaries` além da previsão (caso `"0"*5000` → 0.0 passa pelo `if retry_after` falsy); m14 #546 030f52f run 53089815216 `test_request_get_does_not_retry_non_transient_status` + `test_http_error_body_detail_is_preserved` além da previsão (a mutação retenta 422 e o corpo do mesmo `HTTPError` já consumido/fechado deixa o detalhe vazio); m15 #547 69f9820 run 53089825010 os 2 previstos do mrpack; m16 #548 162ee50 run 53089833450 os 2 previstos (ERROR `int("")` com `lstrip` sem fallback `"0"`). Nenhum sobrevivente; sem `workflow_dispatch`.
- **Não verificado**: nenhuma chamada real à API do Modrinth com 429/5xx/`Retry-After` nem proxy/TLS real (testes usam openers/transportes falsos); Python 3.12 do runner × 3.14 das sondas (limite de 4300 dígitos do `int` existe desde 3.11); pior caso de tempo do job `test`/publicação com `Retry-After: 10` repetido é conta, não medição; `_download_bytes` continua sem retry; cache das chamadas segue ausente; `parsedate_to_datetime` aceita formatos antigos além do IMF-fixdate; job `publish` real segue sem rodar (setup/segredo em P-20).
- **Fica**: P-20 aberta (setup real do Modrinth/projetos/tokens/upload/validação remota; limites residuais agora sem `Retry-After` e sem cache), P-22 (CurseForge), P-07 (medição/decisão), P-01/P-06/P-10–P-17/P-19/P-21 (Prism/Crafty/navegador). Produto da vez (anchor): nada.

### 2027-01-01 — Sessão 39 (P-10/P-21: fallback do pending e geometria do rodapé no `checkpoint`)

- **Pedido/decisão**: depois das opções 1 (P-20) e 2 (P-07), o dono escolheu a opção 3 e aprovou o plano ("sim"): fechar a lacuna de P-10 (`PendingRestore.write` → fallback não atômico), testar a geometria do rodapé de `CheckpointChrome` (P-21) e remover do P-21 a afirmação defasada de `listTop`/`listHeight` (já não existem no código). Sem mudar comportamento; testes de caracterização (nascem verdes; prova por mutações). Fora de escopo: desenho de `footer` com `GuiGraphicsExtractor` falso, `CONFIRM_PANEL_BOTTOM` e conferência visual no Prism.
- **Feito (PR #524, commit `c4fc871` + registro)**: `PendingRestore` ganhou `static MoveOperation writeMove = Files::move` (package-private, comentário de execução sequencial do JUnit) usada por `write`; `PendingRestoreTest.writeFallsBackToNonAtomicReplaceWhenAtomicMoveIsUnsupported` chama `PendingRestore.write(file, HASH)` com mover falso que lança `AtomicMoveNotSupportedException` em `ATOMIC_MOVE`, delega a `Files.move` no fallback e confere 2 tentativas/opções, conteúdo `version=2\naction=restore\nhash=...`, `read` e `.tmp` apagado (restaura `writeMove` em `finally`); `CheckpointChrome` ganhou `FOOTER_HEIGHT=51`, `FOOTER_BOTTOM_OFFSET=55` e `footerPanel(width,height,contentBottom)` (docstring do layout `{x,y,width,height}`, `null` se `height<=120 || height-55<=contentBottom || width-16<=0`), com `footer` desenhando a partir dele; novo `client/CheckpointChromeTest` puro (limites 120/121/175/176/229/230/239/240, `contentBottom` 120/174, largura 16/17); PENDING P-10/P-21, OVERVIEW.
- **Testes/CI**: testes nasceram verdes (caracterização; sem rodada vermelha — não há comportamento novo e não há Java/Gradle na VM; os métodos novos nem existiam antes, então rodada vermelha seria erro de compilação e não conta); `Pack` 53085120402 / `CI Private Files` 53085120423 verdes em `c4fc871`; log do job `mods (checkpoint)` 164383610871 com **269 PASSED, 0 SKIPPED** (266 + 3 testes novos). Registro (este) no CI final.
- **Revisões**: só `adversarial-reviewer` (não é §4): relatório literal `/tmp/opencode/oficina-p39-gaps/relatorio-adversarial.md` (`origin/main..c4fc871`); sem crítico. Importante 2.1: a linha de desenho de `footer` não é exercitada (mutações de desenho sobrevivem) — não foi feito teste com `GuiGraphicsExtractor` falso (exigiria instanciar classe do Minecraft/possível dependência; padrão do projeto é testar a geometria pura, como `controlsFrame`); limite registrado no P-21 e as 4 mutações de desenho ficam **não verificadas**; não fechei a cobertura total do rodapé no registro. Sugestões 3.1/3.2 aplicadas só em comentário/docstring (`writeMove` sequencial; layout do array de `footerPanel`) no commit de registro (comentário, dispensado de releitura).
- **Mutações**: 7 PRs rascunho `mut/p39-m01`..`m07` (#525–#531, base `test/checkpoint-gaps` em `c4fc871`; patches `/tmp/opencode/oficina-p39-gaps/patches-p39/`, previsão `/tmp/opencode/oficina-p39-gaps/previsao-p39.txt`), fechados por `fechar-mutacoes.sh`; **7 mortas** na 1ª rodada, com os nomes previstos: m01 #525 552774a run 53085604456 `PendingRestoreTest > writeFallsBackToNonAtomicReplaceWhenAtomicMoveIsUnsupported()` (inline `Files.move` atômico no `write`); m02 #526 778c5ed run 53085617223 o mesmo (`write` ignora `writeMove` e usa `Files::move`); m03 #527 64e91f7 run 53085629077 `CheckpointChromeTest > footerPanelUsesHeightAndContentBottomBoundaries()` (`height <= 121`); m04 #528 fa621bd run 53085641827 o mesmo (`<=` → `<` no `contentBottom`; o `ci-falhas-lote.sh` teve timeout de rede do `gh` nesse PR e ele foi lido com `ci-falhas.sh`); m05 #529 84831f6 run 53085652397 os 2 (`footerPanelRequiresPositivePanelWidth()`, `footerPanelUsesHeightAndContentBottomBoundaries()`; y com -1); m06 #530 2cdacc4 run 53085664840 `footerPanelRequiresPositivePanelWidth()` (`panelWidth < 0`); m07 #531 03e45f4 run 53085674756 os 2 (largura devolvida `width - HEADER_X`). Nenhum sobrevivente; sem `workflow_dispatch`.
- **Não verificado**: linha de desenho de `footer` (4 mutações listadas: geometria inline antiga, índices trocados, remover `bounds == null`, cor diferente); valor inicial de `writeMove` (só indiretamente pelos outros testes de `write`); `PendingRestore.write` em filesystem real sem move atômico (o teste usa mover falso que lança `AtomicMoveNotSupportedException`; `Files.move` real só no fallback); Windows; `footerPanel` em larguras/alturas fora dos casos testados; Prism (P-21 continua aberta para conferência visual).
- **Fica**: P-10 (continua aberta pelos itens manuais de Crafty/Prism), P-21 (continua aberta; geometria testada, desenho de `footer` sem teste e conferência visual pendente), P-07 (medição/limiar/lock), P-20/P-22 (setup manual), P-01/P-06/P-12–P-19. Opções 1–3 pedidas pelo dono concluídas. Produto da vez (anchor): nada.

### 2027-01-01 — Sessão 38 (P-07: `git gc --auto` no `checkpoint` após Save e Delete)

- **Pedido/decisão**: depois da opção 1 (P-20), o dono escolheu a opção 2 (P-07, `git gc` no `checkpoint`) e aprovou o plano ("sim"): `git gc --auto` best-effort depois de Save com mudanças e de Delete commits, limiares padrão do git, sem `--prune=now`/expirar reflog, sem gc em restore/switch/rename, sem `.git/index.lock` automático e sem medir em mundo real (P-07 continua aberta para isso).
- **Feito (PR #515, commits `c8b6566`→`b5b3e73`→`d6ec815` + registro)**: `CheckpointStore.CANONICAL_CONFIG` ganhou `[maintenance] auto = false` (o `git commit` deixa de disparar `maintenance run --auto --quiet --detach`, medido em git 2.56) e `[gc] autoDetach = false` (gc explícito em primeiro plano em todas as versões, sem depender do `--no-detach` de 2.47+); `maybeRunAutoGc()` roda `git gc --auto --quiet` via `runAllowFailure` e em exit ≠ 0/exceção só loga `LOGGER.warn` (nunca falha Save/Delete); chamado no fim de `saveCheckpointInternal` (só quando há commit, depois de `rev-parse HEAD`) e de `deleteCheckpoint` (depois de `update-ref` e `cleanupOrphanScreenshots`); comentário no config explica as duas chaves. `CheckpointStoreTest`: 5 testes novos com fake git que loga argv e delega ao git real (`GcRunner`), incluindo `git config --get maintenance.auto`/`gc.autoDetach` = false. README, ADR 0004 (limite do DELETE remoto de 30 s/thread do servidor), ADR 0009, PENDING P-07, OVERVIEW.
- **Testes/CI**: rodada vermelha `c8b6566`: `Pack` 53081813265 falhou nos 5 testes novos (`saveCheckpointRunsAutoGcInForegroundAfterCommit`, `saveCheckpointWithoutChangesDoesNotRunGc`, `deleteCheckpointRunsAutoGcAfterRefUpdateAndCleanup`, `autoGcFailureDoesNotFailSave`, `autoGcFailureDoesNotFailDelete`), `CI Private Files` 53081813275 verde. Implementação `b5b3e73`: `Pack` 53082084655 / `CI Private Files` 53082084617 verdes. Delta `d6ec815` (troca `--no-detach` por `[gc] autoDetach=false`, testes de config efetiva): `Pack` 53082969121 / `CI Private Files` 53082969120 verdes. **A versão final dos testes (asserções depois do delta `d6ec815`) não teve rodada vermelha própria**; as mutações cobrem o delta. Registro (este) no CI final.
- **Revisões**: só `adversarial-reviewer` (não é §4; como nas Sessões 34/35). Relatórios literais: `/tmp/opencode/oficina-p07-gc/relatorio-adversarial.md` (diff `origin/main..b5b3e73`) e `relatorio-adversarial-delta.md` (delta `b5b3e73..d6ec815`). Sem crítico. Aplicados: I-1 (troca de `--no-detach` — só existe desde git 2.47 — por `[gc] autoDetach=false` + testes de `git config --get`), S-3 (comentário do config); redação do comentário ajustada depois da releitura (delta só de comentário, dispensado de releitura). Registrados como limites (decisão do plano aprovado): I-2 (`gc --auto` com `gc.auto=6700` padrão quase nunca dispara; `--auto` por contagem, não tamanho; falta medir em mundo real/decidir baixar limiar/forçar no Delete) e I-3 (gc síncrono na thread do servidor e DELETE remoto com timeout de 30 s pode mostrar erro com delete já aplicado). Não aplicados/declarados sem teste: S-1 (ramo `RuntimeException`/timeout do gc e morte de processos descendentes no timeout de 600 s), S-2 (testes pulados no Windows; efeito foreground só provado por sonda do revisor/git 2.56). Mudança do revisor fora do plano: `[gc] autoDetach=false` e comentário; só compatibilidade, reversível.
- **Mutações**: 8 PRs rascunho `mut/p38-m01`..`m08` (#516–#523, base `feat/checkpoint-auto-gc` em `d6ec815`; patches `/tmp/opencode/oficina-p07-gc/patches-p07/`, previsão `/tmp/opencode/oficina-p07-gc/previsao-p07.txt`), fechados por `fechar-mutacoes.sh`; **8 mortas** na 1ª rodada, com os nomes previstos (`ci-falhas-lote.sh ... 516 523 Pack`): m01 #516 f2c0e85 run 53083324721 `saveCheckpointRunsAutoGcInForegroundAfterCommit()`; m02 #517 9b46b9d run 53083335215 o mesmo; m03 #523 b27a020 run 53083405076 `saveCheckpointRunsAutoGcInForegroundAfterCommit()` + `deleteCheckpointRunsAutoGcAfterRefUpdateAndCleanup()` (o `gh pr create` do `mutacao.sh` falhou com GraphQL uma vez; branch publicada, PR aberto à mão); m04 #518 25e9567 run 53083353305 os 3 previstos (`autoGcFailureDoesNotFailSave()`, `saveCheckpointRunsAutoGcInForegroundAfterCommit()`, `saveCheckpointWithoutChangesDoesNotRunGc()`); m05 #519 6343c90 run 53083364320 os 2 (`autoGcFailureDoesNotFailDelete()`, `deleteCheckpointRunsAutoGcAfterRefUpdateAndCleanup()`); m06 #520 60c7d7d run 53083372463 os 2 (`autoGcFailureDoesNotFailDelete()`, `autoGcFailureDoesNotFailSave()`); m07 #521 37c7079 run 53083381429 `saveCheckpointRunsAutoGcInForegroundAfterCommit()`; m08 #522 06d953d run 53083391238 `deleteCheckpointRunsAutoGcAfterRefUpdateAndCleanup()`. Nenhum sobrevivente; sem `workflow_dispatch`.
- **Não verificado**: tempo real do gc em mundo grande e se passa dos 30 s do DELETE remoto/do watchdog do servidor; limiar efetivo do `gc --auto` com `gc.auto` padrão (o revisor mediu 7.003 objetos soltos sem pack na 2.56) e se o ganho de espaço do benchmark aparece; git < 2.47/2.39/2.43 não medido (só 2.56 na VM; `gc.autoDetach`/`maintenance.auto` vêm de doc/fonte); em git < 2.30 `maintenance.auto` não existe; timeout de 600 s/descendentes e ramo `RuntimeException` sem teste; Windows (5 testes novos pulados por `assumeFalse`); Prism/Crafty.
- **Fica**: P-07 aberta (medição em mundo real, decidir limiar/`--prune=now` no Delete, `.git/index.lock`); P-20/P-22 com setup manual; P-01/P-06/P-10–P-21 manuais; próxima opção pedida pelo dono: 3 (lacunas de teste P-10/P-21). Produto da vez (anchor): nada.

### 2027-01-01 — Sessão 37 (P-20: retry em GET transitório do Modrinth no `mrpack` e na publicação)

- **Pedido/decisão**: o dono perguntou o que dava para fazer sem depender de verificação manual/setup e escolheu, como ordem, as três frentes propostas: (1) retry do GET ao Modrinth (P-20), (2) `git gc` no `checkpoint` (P-07, precisa de decisão dele) e (3) lacunas de teste (P-10/P-21). Aprovou o plano do retry ("sim"): 3 tentativas com backoff 1s/2s, só GET transitório (429/5xx, `URLError`/`TimeoutError`/`OSError`/`HTTPException`), sem `Retry-After`, `_download_bytes` fora e mensagens finais inalteradas.
- **Feito (PR #501, commits `db39e75`→`329b968`→`45f31b8` + registro)**: `tools/modrinth_url.py` ganhou `API_RETRY_ATTEMPTS = 3`, `API_RETRY_DELAY_SECONDS = 1.0` e `is_retryable_status` (429 ou 500–599); `tools/mrpack.py` `_fetch_version` repete tentativa transitória com `Request` novo por tentativa, fecha `HTTPError` em best-effort (`try/except OSError`) e mantém `não consegui consultar a versão ... no Modrinth: ...`; `tools/modrinth_publish.py` `ModrinthApi._urllib_request` distingue erro de rede transitório (`_TransientNetworkError(PublishError)`) e `_request` repete só GET (429/5xx ou `_TransientNetworkError`), nunca POST, fechando `HTTPError` em `finally` best-effort; comentário do transporte injetado (demais erros devem ser `PublishError`). `tools/tests/test_modrinth.py`: 17 testes novos e ajustes nos existentes de caminho transitório (sleep mockado e contagem de chamadas).
- **Testes/CI**: rodada vermelha antes da implementação: `test_modrinth.py` com 84 testes, 6 failures + 5 errors (11 testes falhando; 12 novos, 1 já passava antes). Verde local: 246 testes no total (89 em `test_modrinth.py`; 1 `UserWarning` pré-existente do zipfile em `test_curseforge`). CI: `db39e75` `Pack` 53076257039 / `CI Private Files` 53076257032 verdes; `329b968` `Pack` 53076904036 / `CI Private Files` 53076904099 verdes; `45f31b8` `Pack` 53077315737 / `CI Private Files` 53077315760 verdes; registro (este) no CI final.
- **Revisões**: `security-auditor` e `adversarial-reviewer` leram `origin/main..db39e75` (relatórios literais `/tmp/opencode/oficina-p20/relatorio-{security,adversarial}.md`), o delta `db39e75..329b968` (`...-delta.md`) e o micro-delta `329b968..45f31b8` (`...-delta2.md`): sem crítico/alto/médio no final. Aplicados no delta `329b968`: `Request` novo por tentativa (achado baixo do security), testes de `TimeoutError`/`OSError` (GET e POST), limites de `is_retryable_status` (429/500/599), redirect/URL final sem retry na publicação (com `opener.calls`/`sleeps`), sufixo `: {exc}` na mensagem do `mrpack`, `HTTPError.close()`. Aplicados no delta2 `45f31b8`: close best-effort (`try/except OSError`), testes observando `closed` (`test_fetch_version_closes_http_error_body`, `BrokenBody.closed`, `body.closed`) e comentário do transporte. Mudanças minhas fora do plano (do revisor, só reduzem risco/recurso): `Request` por tentativa, `HTTPError.close()` em best-effort e seus testes. Não aplicados: normalizar exceções de transporte injetado (só documentado) e teste do `close()` levantando `OSError` (mutação do `try/except` não foi lançada); `except MrpackError: raise` mantido.
- **Mutações**: 13 PRs rascunho `mut/p20-m01`..`m13` (#502–#514, base `fix/modrinth-retry` em `45f31b8`; patches `/tmp/opencode/oficina-p20-retry/patches/`, previsão `/tmp/opencode/oficina-p20-retry/previsao.txt`), fechados por `fechar-mutacoes.sh`; **13 mortas** na 1ª rodada, com os nomes previstos (lidos por `ci-falhas.sh` no workflow `Pack`): m01 #502 53077703706 `test_is_retryable_status_boundaries`; m02 #503 53077712314 `test_fetch_version_retries_timeout_and_oserror` (ERROR); m03 #504 53077721806 os 6 previstos (2 FAIL + 4 ERROR: `gives_up...`, `wraps_decode...`, `closes_http_error_body`, `retries_network_errors...`, `retries_timeout...`, `retries_transient_status...`); m04 #505 53077731271 `gives_up...`, `retries_network_errors...`, `wraps_decode...`; m05 #506 53077743859 `does_not_retry_non_transient...`, `wraps_decode...`; m06 #507 53077756509 `closes_http_error_body`; m07 #508 53077768562 `gives_up...`, `wraps_decode...`; m08 #509 53077779646 `post_is_never_retried...`, `post_network_error_is_not_retried`; m09 #510 53077790117 `list_versions_retries_429...` (ERROR); m10 #511 53077801742 `get_project_retries_timeout...`, `post_network_error_is_not_retried` (2 ERROR); m11 #512 53077813989 `http_error_body_read_failure...`, `list_versions_retries_429...`, `request_gives_up...`; m12 #513 53077823764 `http_error_body_detail...`, `http_error_body_read_failure...`; m13 #514 53077834871 `get_project_distinguishes...`, `urllib_transport_wraps...`, `get_project_retries_timeout...`, `get_project_retries_transient_network...` (2 FAIL + 2 ERROR). Nenhum sobrevivente; sem `workflow_dispatch`.
- **Não verificado**: nenhuma chamada real com falha induzida (testes usam openers/transportes falsos); `_download_bytes` continua sem retry; `Retry-After` não é lido; `close()` real de socket levantando `OSError` não exercitado; pior caso de tempo do job `test` com 3 timeouts (30 s/60 s cada + backoff) não medido contra a API real; o `try/except OSError` do close não tem teste próprio.
- **Fica**: P-20 aberta (setup Modrinth/projetos/tokens/upload real; retry agora feito), P-22 (setup CurseForge), e as opções 2 (`git gc` no `checkpoint`, P-07 — precisa de decisão) e 3 (lacunas de teste P-10/P-21) que o dono pediu depois; demais P-01/P-06/P-10–P-21 manuais. Produto da vez (anchor): nada.

### 2027-01-01 — Sessão 36 (P-22: publicação no CurseForge — modpack + mods próprios, job no `Pack`)

- **Pedido/decisão**: o dono disse "bora continuar" depois de P-17; escolheu P-22 (CurseForge) e respondeu: publicar **modpack + mods próprios** (`checkpoint` e `simplebutbetter`), **automação no `Pack`** (token em secret/environment), **"só o que existe no CurseForge"** para os recursos visuais e **seguir com zip gerado pelo script e testar a moderação** (plano B: exportar manualmente pelo CurseForge App). Aprovou o plano incluindo a mudança de CI no `pack.yml` (§4) e o ADR 0014 ("pode").
- **Feito (PR #475, commits `08a67c8`→`5f2dcb6` + registro)**: `project/curseforge.toml` (IDs/slugs dos 3 projetos começando em 0; `[upload] changelog`; `[packages]` com `project`/`file`/`sha512` do `.pw.toml`/`cf_sha1` do arquivo CF — 15 mods + 4 resource packs; `[omit]` com Fancy Glint+, Fancy Items+, Isometric Cubic Sun & Moon e TrueLightFX Lite; nota do Jade CF 26.4.1); `tools/curseforge.py` (stdlib: `build_pack`/`_prepare_pack`/`_write_pack` gera `.zip` determinístico com `manifest.json` + `overrides/` modo diretório 0755, sem `.pw.toml`/jars; `AuthorApi` e `CoreApi` com host fixo/redirect recusado/teto/redaction/validação de segredo, `resolve_game_versions` por tipo, validação de projetos/arquivos/`isAvailable`/`cf_sha1` antes do upload, duplicata por SHA-1 `algo=1`, `bump`, `--dry-run` sem POST, falha parcial lista o já feito; upload de mods com `relations` Fabric API e depois modpack só com Minecraft+Fabric; `publish_curseforge` no `pack.yml` com environment `curseforge`, secrets `CURSEFORGE_TOKEN`/`CURSEFORGE_API_KEY`, variable **de repositório** `CURSEFORGE_ENABLED=true`, artefato `pack-site` `_site/v`); README/SPEC/OVERVIEW/INDEX/ADR 0014/PENDING P-22.
- **Testes/CI**: rodada vermelha `08a67c8` (esqueleto + 15 testes novos): `Pack` 53067560142 falhou com os 15 por stub (219 testes no total), `CI Private Files` 53067560067 verde; implementação `896835d`: `Pack` 53067872162 falhou só no teste de mapping (chave `.pw.toml` com `stem` errado), corrigido `75127f3` → `Pack` 53068162771 / `CI Private Files` 53068162735 verdes; redaction `72ad611` → 53068420801/53068420855 verdes; delta das revisões `01244cb` → `Pack` 53070143811 falhou só no closure do teste de redação, corrigido `e4f5704` → 53070411282/53070411236 verdes; testes `isAvailable`/author/symlink/ADR `b8e5643` → 53071104027/53071104024 verdes; reforço do teste de teto `5f2dcb6` → 53072242633/53072242649 verdes; registro (este) no CI final. 227 testes no total (204 + 23 `test_curseforge`).
- **Revisões**: `security-auditor` e `adversarial-reviewer` leram `origin/main..72ad611` (relatórios literais `/tmp/opencode/oficina-p17/relatorio-{security,adversarial}-p22.md`) e relera o delta `72ad611..e4f5704` (`...-p22-delta.md`): sem crítico; aplicados no delta `01244cb`: redaction antes do corte, validação/redação de segredo em exceções, validação do perfil antes do upload e no dry-run, aviso de Files em erro pós-POST, hash só SHA-1/algo 1, IDs/slugs únicos/upload estrito, `_is_api_url` sem `..`/`%`/controle, zip `overrides/` como diretório 0755, modpack só MC+Fabric, `isAvailable`, `author` do `pack.toml`, host/www e LambDynamicLights tag 26.4 documentados; `b8e5643` cobriu `isAvailable`/author/symlink e ajustou o ADR (sobras do delta); `5f2dcb6` reforçou a asserção de teto de resposta. Delta declarado OK para base das mutações; sem achado crítico/importante aberto.
- **Mutações**: 23 PRs rascunho `mut/p22-m01`..`m23` (#476–#498, base `b8e5643`, patches `/tmp/opencode/oficina-p17/patches-p22/`, previsão `previsao-p22.txt`), fechados por `fechar-mutacoes.sh`; 21 mortas na primeira rodada com os nomes previstos (`Pack`, job `test`): m01 #476 53071348936 e m02 #477 53071360171 `test_build_is_deterministic...`; m03 #478 53071372818 `test_build_rejects_duplicate_project...` + `test_publish_validates_profile_before_upload...`; m04 #479 53071383853 `test_build_rejects_unmapped...`; m05 #480 53071396270 `test_build_rejects_broken_and_directory_symlinks`; m06 #481 53071405287 `test_build_rejects_duplicate_project...`; m07 #482 53071415408 `test_resolve_game_versions...`; m08 #483 53071426254 e m09 #484 53071436793 `test_author_api_multipart...`; m12 #487 53071469042 `test_upload_500...`; m13 #488 53071479637 `test_error_detail_redacts...`; m14 #489 53071492413 `test_secret_validation...`; m15 #490 53071501842 `test_publish_skips_public_duplicate...` (ERROR do unittest, exceção não tratada, não asserção); m16 #491 53071513044 os 2 previstos (`skips_public_duplicate` + `validates_profile...`); m17 #492 53071524566 `test_publish_dry_run...` (ERROR do unittest); m18 #493 53071533662 e m19 #494 53071544499 `test_load_config_rejects_duplicate...`; m20 #495 53071555275 `test_publish_uploads_mods_then_pack...`; m21 #496 53071564396 `test_publish_validates_projects...`; m22 #497 53071574359 e m23 #498 53071585903 `test_publish_stops_on_unavailable...`. **m10 (#485) e m11 (#486) sobreviveram** (falso verde: o erro de JSON inválido mascarava o teto de resposta); teste reforçado em `5f2dcb6` para exigir "excede o teto", e republicadas `m10b` #499 53072493437 e `m11b` #500 53072502707, ambas mortas no previsto `test_author_and_core_reject_invalid_base_url_and_oversized_response`; fechadas por `fechar-mutacoes.sh`.
- **Não verificado (P-22)**: nenhum POST/upload real no CurseForge (nenhum projeto/token existe ainda); `classId` 4471, nomes de tipo/versão do catálogo autenticado, host `www.curseforge.com`, `gameVersions` do modpack (só MC+Fabric; documentação de terceiros, não medida com token), tag só `26.4` do LambDynamicLights no CF, `isAvailable` de pendentes, moderação do manifest gerado (plano B: App) e extração no launcher/CurseForge App ficam para o primeiro envio real; `--dry-run` valida perfil/catálogo/projetos/arquivos mas não gera o zip nem a colisão final de projectID/fileID (pós-upload). O setup manual (conta, 3 projetos, token de upload, API key grátis, environment/secrets, variable de repositório `CURSEFORGE_ENABLED=true`, preencher `[projects]`) é do dono.
- **Fica**: P-22 (implementado; falta setup/upload real e moderação), P-17 (conferência visual no Prism), P-06/P-10/P-16/P-19/P-21, P-20, P-07/P-11/P-12/P-13/P-14/P-15, P-02/P-09. Produto da vez (anchor): nada.

### 2027-01-01 — Sessão 35 (P-17: ItemPhysic Lite + CreativeCore no `visual`, item dropado deitado no chão)

- **Pedido/decisão**: o dono abriu a sessão para trabalhar em P-17 (ideia anotada em 2026-12-30: "itens dropados caírem no chão em vez de ficarem flutuando"); esclareceu que é **só efeito visual** (não muda a física/drop: no chão o item deve ficar **deitado e parado**, sem o hover/bob e o giro do vanilla) e que tanto faz onde implementar ("eu sei que tem mod que faz isso"). Passo 0 na API do Modrinth (facetas `versions:26.4.1`, `categories:fabric`, `project_type:mod`): **ItemPhysic Lite** 1.6.13 (`OuyCgP8t`, versão `zeSCv7un`, `environment: client`, 4,0M downloads, repo ativo; fonte do jar lida: `submit` deita o sprite e no chão o item 2D tem `XRot=0` e yaw parado, sem o hover/bob do vanilla; no ar tomba e na água/lava a rotação segue a viscosidade do fluido; blocos 3D com `oldRotation=false` não são endireitados no chão; exige **CreativeCore** `>=2.14.0`) e **CreativeCore** 2.14.28 (`OsZiaDHq`, `sNncWsDz`, 59M downloads, `environment: "*"`/servidor opcional, mixins de servidor/rede e `bus-7.2.0.jar` embutido; `side = "client"` porque só serve ao Lite no cliente e o pack não tem perfil de servidor). Descartados ItemPhysic Full (muda mecânica/servidor), Inventory Interactions/Floating Item Display (não cobrem), código próprio no `simplebutbetter` (mixin novo a manter contra o renderer de render states do 26.4.1) e mod novo `mods/<id>/` (custo já rejeitado na ADR 0012). Licença: ambos LGPL (Modrinth lista LGPL-2.1-only para o Lite; `fabric.mod.json` do jar e GitHub dizem LGPL-3.0-only); ficam como mods de terceiro do Modrinth, sem cópia no repo MIT. O dono respondeu "segue a recomendação" (opção A) e aprovou o plano ("pode").
- **Feito (PR #474, commits `64532a6`, `0580526` e delta `ab05469` + registro)**: `versions/26.4.1/modules/visual/mods/itemphysic-lite.pw.toml` e `creativecore.pw.toml` (sha512, URL `cdn.modrinth.com`, `[update.modrinth]`, `side = "client"`, sem `[option]`); no módulo `visual` porque módulo não depende de módulo, é o único que precisa deles e o perfil `padrao` já o liga; `README.md` (tabela do `visual`); ADR 0013 (passo 0, decisão, alternativas, limites); `PENDING.md` P-17, `OVERVIEW.md`, `INDEX.md`, esta entrada. Sem código, sem config no repo.
- **Testes/CI**: sem teste novo (mudança é `.pw.toml` de terceiros + docs; comportamento visual não é executável no CI); `Pack` 53062963779 (testes do compositor + `build-all` com packwiz + determinismo do site; `mods (checkpoint)`, `mods (simplebutbetter)` e `test` verdes; `deploy`/`publish` pulados em PR) e `CI Private Files` 53062963914 verdes em `64532a6`; registro `0580526`: `Pack` 53063284351 e `CI Private Files` 53063284327 verdes; delta `ab05469`: `Pack` 53063926432 e `CI Private Files` 53063926422 verdes (o job `test` também gera o `.mrpack` e confere os hashes contra a API do Modrinth).
- **Revisões/mutações**: sem mutações (não há código nosso). `security-auditor` e `adversarial-reviewer` leram o diff (`origin/main..0580526`), relatórios literais em `/tmp/opencode/oficina-p17/relatorio-{security,adversarial}.md`: sem crítico/alto/médio; achados aplicados no delta `ab05469` (só doc, sem releitura obrigatória) — `security`: precisão sobre CreativeCore (`environment: "*"`, mixins de servidor/rede, `bus-7.2.0.jar` embutido, `side = "client"` justificado na ADR) e `adversarial`: I-1 (PENDING/ADR prometiam vanilla no ar/água; corrigido para o comportamento real do mod: tomba no ar e usa viscosidade na água; blocos 3D com `oldRotation=false` não endireitam), I-2 (CreativeCore não é client-only; `side = "client"` justificado), S-1 (README: "exige `2.14.28`" → lista de pinos), S-2 (só o `Pack` prova composição/hashes/site; `CI Private Files` só guard), S-4 (descrição da fonte: `XRot=0`/yaw parado só no item 2D no chão; `bobOffset` ainda desloca em z), S-5 (INDEX ADR 0007 remete ao 0013), S-6 (conferência no Prism inclui Iris/ImmediatelyFast e defaults reais do config). Sem achado crítico/importante aberto.
- **Não verificado (P-17)**: comportamento visual no Prism 26.4.1 (item 2D deitado/parado sem hover/giro; itens no ar/água com tombo/viscosidade do mod; blocos 3D/pilhas e `oldRotation=false`; coexistência com `checkpoint`/`simplebutbetter`, Iris/ImmediatelyFast e resource packs; config gerada pelo CreativeCore e defaults lidos na fonte: `oldRotation=false`, `rotateSpeed=1.0`, `blockRequireOffset={snow,soul_sand,mud}`, `blockBelowRequireOffset={}`, `vanillaRendered` vazia); se o visual default não agradar, ajuste de config numa fatia própria. No servidor, o ItemPhysic Lite é `environment: client`; o CreativeCore suporta servidor mas fica `side = "client"` no pack (sem perfil de servidor).
- **Fica**: P-17 (conferência visual no Prism), P-06/P-10/P-16/P-19/P-21 (Prism/Crafty/navegador), P-20 (setup real/upload), P-07/P-11/P-12/P-13/P-14/P-15, P-22 (CurseForge), P-02/P-09. Produto da vez (anchor): nada.

### 2027-01-01 — Sessão 34 (P-10: testes do fallback de move e do RuntimeException no delete do pending)

- **Pedido/decisão**: a abertura recomendou fechar as duas ramificações sem teste de P-10 no `checkpoint` (`RuntimeException` no delete do pending em `PendingRestoreApplier.java:28` e fallback `AtomicMoveNotSupportedException` em `PendingRestore.java:112`; conferido que `PendingRestoreTest`/`PendingRestoreApplierTest` não as exercitavam), sessão individual; o dono respondeu "sim".
- **Feito (PR #470, commits `97b99cc`→`0100585` + registro)**: `PendingRestore.write` chama `moveIntoPlace(temp, target, Files::move)`; `moveIntoPlace` package-private com `@FunctionalInterface MoveOperation` mantém a tentativa atômica (`ATOMIC_MOVE`+`REPLACE_EXISTING`) e o fallback (`REPLACE_EXISTING`), sem mudar comportamento; `PendingRestoreTest.moveIntoPlaceFallsBackToNonAtomicReplaceWhenAtomicMoveIsUnsupported` usa mover falso que lança `AtomicMoveNotSupportedException`, confere as opções como conjunto nas duas tentativas, sobrescreve alvo `old` com `content` e consome o temp; `PendingRestoreApplierTest.restoreAppliedButPendingDeleteRuntimeFailureReportsItAndKeepsPending` roda `PendingRestoreApplier.apply` em JVM filha com git falso que, no primeiro `read-tree`, move `config/checkpoint` e deixa symlink no lugar (mesmo padrão do `SwitchRunner`), confere `IOException` com frase/path/causa completos, mundo restaurado (`world`), `Base` no topo da Main, pending preservado em `moved-checkpoint` e symlink no diretório.
- **Testes/CI**: testes nasceram verdes (caracterização, sem rodada vermelha por asserção); `Pack` 53058538434 e `CI Private Files` 53058538433 verdes em `97b99cc` (os dois novos PASSED). Delta `0100585` (revisão: remove overload de 2 args, asserções completas de mensagem/causa, assumptions de SO/bash no início do teste, alvo `old` e opções como `Set`): `Pack` 53059050921 e `CI Private Files` 53059050849 verdes (261 testes no `checkpoint`).
- **Revisões**: `adversarial-reviewer` em 2 rodadas (diff `origin/main..97b99cc` e delta `97b99cc..0100585`), relatórios literais em `/tmp/opencode/oficina-p10/relatorio-adversarial.md` e `relatorio-adversarial-delta.md`; sem crítico/importante aberto no delta. Aplicados: 2.1 (overload removido; limite de fiação registrado em P-10/corpo), 2.2 (frase inteira do `IOException` com `pendingFile` e motivo + causa exata), 3.1 (assumptions de SO/bash antes do setup), 3.2 (alvo pré-existente e opções como conjunto). Sem `security-auditor` (não é §4). Observação não bloqueante: `assumeFalse(realGit.isEmpty())` segue no helper (padrão dos testes vizinhos).
- **Mutações**: 3 PRs rascunho `mut/p10-m01`..`mut/p10-m03` (#471–#473, base `0100585`, patches/previsão em `/tmp/opencode/oficina-p10/patches/` e `previsao.txt`), fechados por `fechar-mutacoes.sh`, nenhum sobrevivente; nomes lidos do log de cada run e confirmados pelo `ci-falhas.sh` (lê o formato Gradle; rodado no run 53059370356): m01 #471 run 53059370356 (`catch (IOException | RuntimeException)` → só `IOException`) caiu só em `restoreAppliedButPendingDeleteRuntimeFailureReportsItAndKeepsPending`; m02 #472 run 53059380203 (fallback relança `AtomicMoveNotSupportedException`) e m03 #473 run 53059391215 (fallback volta a pedir `ATOMIC_MOVE`) caíram só em `moveIntoPlaceFallsBackToNonAtomicReplaceWhenAtomicMoveIsUnsupported`. Não mutadas (limites): fiação de `write` a `Files::move` e o ramo não atômico no filesystem real; `PendingRestore.write` só é exercitado no filesystem do CI, que suporta `ATOMIC_MOVE`.
- **Não verificado**: Windows/ausência de bash/git; Crafty/Prism reais; linhas de fiação Fabric/`selection.includeDedicated` e logs/catch do `CheckpointServer` seguem sem asserção; ramo de fallback não é acionado no filesystem do CI (só pela costura).
- **Fica**: P-10 (testes manuais no Crafty/Prism e fiação/logs sem asserção; os dois ramos de código agora cobertos pelo teste de costura/git falso), P-06/P-16 (Prism), P-20/P-19/P-21, P-07, P-12/P-13/P-14/P-15/P-11/P-17/P-22. Produto da vez (anchor): nada.

### 2026-12-31 — Sessão 33 (P-06: testes de lacuna do restore legado e reuso de Timeline N)

- **Pedido/decisão**: a abertura recomendou fechar as duas lacunas de teste JUnit do `checkpoint` registradas em P-06 (restore em repo legado `versoes` criando lateral e reuso de id/nome `Timeline N` após consumir uma lateral; `CheckpointStoreTest.java:332` e `CheckpointTimelineTest.java` sem teste), em sessão individual; o dono respondeu "segue a recomendação".
- **Feito (PR #466, commits `8618202`→`8fc2925` + registro)**: dois testes de caracterização em `CheckpointTimelineTest`: `restoreOnLegacyVersoesRepoPreservesOldMainAsSideTimeline` (repo com marcador/hooks legados `versoes`, instância nova de `CheckpointStore`, restore de A preserva B em `t1`/`Timeline 1`, move `main` para A, aplica arquivos e lista `Main`+lateral) e `restoreAfterConsumedSideTimelineReusesItsIdAndName` (restore A cria `t1`; switch consome `t1` e cria `t2`; save C; restore A cria NOVO `t1`/`Timeline 1` apontando para `hashC`, com `t2` ainda em `hashA`; fixa o menor id/nome livre). Delta da revisão `8fc2925` aplicou commit C (para o nome reusado apontar para hash diferente), comentário, `CheckpointStore` novo e removeu asserções de marcador/hooks que iam além do ADR. Sem lógica de produção.
- **Testes/CI**: rodada `8618202` (Pack 53056362700) falhou só em 1 asserção do teste legado (esperava que restore criasse `checkpoint-hooks`; restore só valida, não migra) — fixture corrigida em `c6179bf`; `Pack` 53056597821 e `CI Private Files` 53056597819 verdes (259 testes no `checkpoint`). Delta `8fc2925`: `Pack` 53057160294 e `CI Private Files` 53057160282 verdes; os dois testes PASSED no log. Testes de caracterização: sem rodada vermelha por asserção; prova nas mutações.
- **Revisões**: `adversarial-reviewer` em 2 rodadas (diff `origin/main..c6179bf` e delta `c6179bf..8fc2925`), relatórios literais em `/tmp/opencode/oficina-timeline-tests/relatorio-adversarial.md` e `relatorio-adversarial-delta.md`; sem crítico/importante aberto no delta (importante 1 = tabela de mutações, publicada abaixo; importantes/sugestões aplicados: cenário com C, comentário, instância nova, remover asserções de marcador/hooks). Limite registrado: `t2`/`Timeline 2` continua listada apontando para o mesmo hash da `Main` após o segundo restore (comportamento atual assertado; ADR 0009 não decide deduplicar).
- **Mutações**: 3 PRs rascunho `mut/tl-m01`..`mut/tl-m03` (#467–#469, base `8fc2925`, patches/previsão em `/tmp/opencode/oficina-timeline-tests/patches/` e `previsao.txt`), fechados por `fechar-mutacoes.sh`, nenhum sobrevivente; nomes lidos do log de cada run (o `ci-falhas.sh` também lê o formato Gradle; conferido na Sessão 34): m01 #467 run 53057479391 (`nextTimelineId` também pula quando `t(n+1)` ocupado) caiu só em `restoreAfterConsumedSideTimelineReusesItsIdAndName`; m02 #468 run 53057489710 (`nextTimelineName` idem) caiu só no mesmo teste; m03 #469 run 53057501063 (marcador legado exige `MARKER_CONTENT`) caiu em `restoreOnLegacyVersoesRepoPreservesOldMainAsSideTimeline`, `legacyVersoesMarkerAndLegacyHooksDirStillOpenAndSave` e `rejectsNonEmptyLegacyHooksDir` (os 3 previstos).
- **Não verificado**: Prism 26.4.1 e testes manuais de P-06 continuam; `RuntimeException` do delete do pending e fallback `AtomicMoveNotSupportedException` (P-10) seguem sem teste; `.git` gerado de fato pela versão `versoes` antiga não foi usado (fixture por troca de marcador/hooks).
- **Fica**: P-06 (testes manuais no Prism; as duas lacunas de teste JUnit fechadas), P-10 (testes manuais/limites), P-16/P-12/P-13, P-20/P-19/P-21, P-07, P-17/P-22. Produto da vez (anchor): nada.

### 2026-12-31 — Sessão 32 (P-16: ordenar contêineres em linhas/colunas no `simplebutbetter`, ADR 0012)

- **Pedido/decisão**: o dono pediu para trabalhar nas ideias sem detalhamento (P-16/P-17/P-22) e escolheu P-16 (mod de ordenar baú); respondeu: escopo = o máximo de contêineres de armazenamento (baú/duplo/armadilha/barril/baú de ender, shulker, hopper, dispenser/dropper; Crafter e menus modados fora), ordem = agrupar pilhas + id do item, gatilho = só botões 20×20 (sem keybind/config/texto), e ajustou para dois modos — linhas e colunas — com dois botões `⇄` (linhas) e `⇅` (colunas), descrição do mod na opção A (fabric.mod.json/site/Modrinth: "…reroll trades…, and sort storage containers with one click.") e aprovou o plano + ADR 0012. O diretório `mods/simplebutbetter/` foi escolhido sobre mod novo (reusa build/CI/jar/Pages/Modrinth; `compose.py:674-718` injeta todo `mods/<id>` em todos os perfis/versões) e sobre adotar Inventory Sorting/Sort It Out!/Client Sort (keybind/config/Cloth Config e contrato diferente; passo 0 registrado no ADR 0012). O `arquiteto` leu as opções e o plano (achados aplicados: helper único de menu/geometria, cópia antes de escrever + `slot.set`/`broadcastChanges`, `SortClient` com `register()` chamado pelo `SimpleButBetterClient`, sem segundo entrypoint).
- **Feito (PR #443, commits `4965a87`→`75d6a37` + registro)**: `SortMode` (ROWS/COLUMNS), `SortRequestPayload` (id `simplebutbetter:sort`, codec de 1 booleano COLUMNS=true), `SortRules` (regra pura: `ContainerScope` valida grade `slots/columns/rows`; `containerScope` reconhece `ChestMenu` `rows*9` (rows<1 → null), `ShulkerBoxMenu` 9×3, `HopperMenu` 5×1, `DispenserMenu` 3×3; `sort` agrupa por `ItemStack.isSameItemSameComponents`, ordena por id `namespace:path` estável, divide por `getMaxStackSize()`, vazios no fim, ROWS row-major e COLUMNS column-major; pilha com `count>maxStackSize` devolve a entrada inalterada), `SortServer` (valida `mode != null`, `player.containerMenu`/`containerScope`/`stillValid`; lê cópias de `getSlot(0..slots-1)`, escreve com `slot.set` e chama `broadcastChanges`), `client/SortClient` (dois botões 20×20 `⇄`/`⇅` em `AbstractContainerScreen` de menus suportados; posição acima da moldura alinhada à direita, fallback à direita da GUI se couber, senão `y=0`; estado em `WeakHashMap` por tela; listeners `beforeExtract`/`remove` uma vez por tela; clique envia o payload do modo), `mixin/ContainerScreenAccessor` (`leftPos`/`topPos`/`imageWidth`) no `client` do `simplebutbetter.mixins.json`; registro do payload/receiver em `SimpleButBetterMod.onInitialize`; `SimpleButBetterClient.onInitializeClient` chama `SortClient.register()`; descrição do `fabric.mod.json` (opção A), `modrinth/descriptions/simplebutbetter.md`, README/SPEC/OVERVIEW/INDEX/PENDING/ADR 0012. `MinecraftTestSupport` passou a ligar os componentes de item no bootstrap (`DATA_COMPONENT_INITIALIZERS.build(createReloadableLookup(createWorldLookup()))`) para permitir `ItemStack` real nos testes. Testes novos: `SortRulesTest` (15), `SortServerTest` (9), `SortRequestPayloadTest` (3), `client/SortClientTest` (6), + `ModResourcesTest.mixinsJsonListsClientAccessors` e `MixinTargetsTest.abstractContainerScreenHasFieldsUsedByClientAccessor` (lê `@Accessor.value()` por reflexão); 124 testes no `simplebutbetter`.
- **Testes/CI**: rodada vermelha `4965a87` (esqueleto que compila + testes): `Pack` 53050622534 job `mods (simplebutbetter)` com 23 falhas por asserção (10 de `SortRulesTest`, 8 de `SortServerTest`, 3 de `SortClientTest`, 2 de `SortRequestPayloadTest`); passaram de primeira (caracterização): `SortRulesTest.emptyContainerStaysEmpty`, `SortServerTest.nonStorageMenuIsIgnored`, `SortRequestPayloadTest.typeIdUsesModNamespaceAndSortPath`/`payloadTypeIsTheDeclaredType`, `MixinTargetsTest` do accessor; `CI Private Files` 53050622532 verde. Implementação `d9cbabb`: `Pack` 53050835783 falhou no compile (`SortClient::createState` recebia `Screen` como método referência; `computeIfAbsent` exigia `Screen`); `cad7ed6` corrigiu o tipo e caiu com 16 erros `NPE: Components not bound yet` em `new ItemStack` (não é falha de asserção; bootstrap não ligava componentes no 26.4.1); `52a335e` (`createLookup()` inexistente) não compilou; `8177893` (`createWorldLookup`/`createReloadableLookup`) deixou 2 falhas de fixture (27 slots esperados, lista com 9); `72e98d1` corrigiu a fixture → `Pack` 53051686655 e `CI Private Files` 53051686662 verdes (124 testes). Delta `d4e3732` + `b4da4f2` (achados das revisões): `Pack` 53052929840 e `CI Private Files` 53052929732 verdes. Delta2 `75d6a37`: `Pack` 53053456335 e `CI Private Files` 53053456280 verdes.
- **Revisões**: `adversarial-reviewer` e `security-auditor` em 3 rodadas (inicial `origin/main..72e98d1`, delta `72e98d1..b4da4f2`, delta2 `b4da4f2..75d6a37`), relatórios literais em `/tmp/opencode/oficina-p16/relatorio-{adversarial,security}.md`, `-delta.md` e `-delta2.md`; sem crítico/importante aberto no delta2. Aplicados: botões acima da moldura + fallback à direita/topo (não cobrem slots); `SortRules` valida geometria/modo e devolve entrada inalterada para `count>maxStackSize`; `containerScope` `ChestMenu rows<1` → null; ramo `needed>slots` inalcançável removido; listener de tela registrado uma vez; javadoc do mod; testes de clique isolados por botão (`rowsButtonSendsOnlyRows`/`columnsButtonSendsOnlyColumns`), glifos/tamanho reais dos botões, round-trip do booleano, índices literais 9×3/9×6, reflexão do `@Accessor`, bloco `"client"` do `mixins.json`; `MinecraftTestSupport` como acima. Não aplicados (limites escritos no ADR 0012/PENDING P-16): subclasse modada de menu vanilla (`instanceof`); sem cooldown no sort; fallback `y=top` pode ficar negativo se `top<0` e `y=0` pode encostar 2 px na primeira fileira em tela minúscula; fiação `onInitialize`/`register`/`updatePositions`/eventos Fabric sem teste unitário; `broadcastChanges()` para outros viewers e comportamento visual/glifo no Prism.
- **Mutações**: 22 PRs rascunho (#444–#465; 21 mutações válidas — m12 não compilou e foi refeita como m12b), base `p16-sort-containers` em `75d6a37`, patches/previsão em `/tmp/opencode/oficina-p16/patches/` e `previsao.txt`; todos fechados por `fechar-mutacoes.sh`, nenhum sobrevivente, todos mortos no `Pack`/`mods (simplebutbetter)` com os nomes previstos: m01 #444 run 53054061618 `typeIdUsesModNamespaceAndSortPath`; m02 #445 53054073163 e m03 #446 53054084738 `codecRoundTripsRowsAndColumns`; m04 #447 53054096152 `invalidScopeGeometryIsRejected`; m05 #448 53054112531 `scopesMatchSupportedVanillaMenus` + `nonStorageMenuIsIgnored`; m06 #449 53054123375 `scopesMatchSupportedVanillaMenus` + `sortsDoubleChestUpTo53`; m07 #450 53054134905 `nullModeIsRejected`; m08 #451 53054146553 `overstackedInputIsReturnedUnchanged`; m09 #452 53054156978 `preservesTotalsAndFillsFromStart` + `sameItemDifferentComponentsStaySeparateAndStable`; m10 #453 53054167083 `nonStackableNeverMergeAboveOne` + `sortsDoubleChestUpTo53`; m11 #454 53054177777 `nonStackableNeverMergeAboveOne` + `preservesTotalsAndFillsFromStart` + `splitsAtMaxStackSize`; m12 #455 (comparador `.reversed()` sem tipo explícito) falhou na compilação (não contou, refeita) → m12b #465 run 53054911055 com os 14 previstos (`mergesAndSortsByItemId`, `splitsAtMaxStackSize`, `sameItemDifferentComponentsStaySeparateAndStable`, `sortsByFullItemId`, `rowsFillsRowMajor`, `columnsFillsColumnMajor`, `columnsUsesDoubleChestSixRows`, `columnsUsesThreeByThreeGeometry`, `sortsSingleChestContainerSlotsOnly`, `sortsDoubleChestUpTo53`, `sortsShulkerBoxFirst27Slots`, `sortsHopperFirst5Slots`, `sortsDispenserFirst9Slots`, `columnsModeUsesColumnMajorOrder`); m13 #456 53054199438 `columnsFillsColumnMajor` + `columnsUsesDoubleChestSixRows` + `columnsUsesThreeByThreeGeometry` + `columnsModeUsesColumnMajorOrder`; m14 #457 53054211084 `staleMenuIsIgnored`; m15 #458 53054223610 `sortsDispenserFirst9Slots` + `sortsDoubleChestUpTo53` + `sortsHopperFirst5Slots` + `sortsShulkerBoxFirst27Slots`; m16 #459 53054235961 os 7 testes de servidor que conferem `broadcastChanges`; m17 #460 53054245825 `rowsButtonSendsOnlyRows`; m18 #461 53054255989 `columnsButtonSendsOnlyColumns`; m19 #462 53054266044 e m20 #463 53054278772 `buttonsAreTwentyPixelsWithApprovedGlyphs`; m22 #464 53054287798 `buttonPositionsFallBackToRightOfGuiWhenNoRoomAbove` + `buttonPositionsFallBackToTopEdgeWhenNoRoomAboveOrRight`. Não mutados: guardas sem teste direto (ex.: `mode == null` no `SortServer`, `stacks.size()!=scope.slots()`), fiação `onInitialize`/`register`/`updatePositions` e `mixins.json`/descrição (o teste de `mixins.json` cobre a lista; não mutado).
- **Não verificado**: conferência no Prism 26.4.1 (botões acima/direita/topo, clique, glifos `⇄`/`⇅`, aplicação do `ContainerScreenAccessor`, resize/eventos Fabric, `broadcastChanges` para outros viewers, servidor sem o mod); `register`/`onInitialize` sem teste unitário; sem cooldown; subclasse modada de menu vanilla; `broadcastChanges` de outros viewers; caixas de borda `top<0`/tela minúscula; setup real do Modrinth (P-20) e demais testes manuais do PENDING.
- **Fica**: P-16 implementado (conferência manual no Prism), P-17/P-22 ideias, P-20 (setup real/upload e limites restantes), P-19, P-21, P-07, P-06/P-10. Produto da vez (anchor): nada.

### 2026-12-31 — Sessão 31 (P-20 residual: URL da API do Modrinth compartilhada e endurecida)

- **Pedido/decisão**: a abertura recomendou fechar os resíduos de código do P-20 (dedupe `_is_api_url`/`_ApiRedirectHandler`, URL inicial de `_fetch_version`, path/query de `ModrinthApi`, `NotImplementedError`); o dono respondeu "segue a recomendação".
- **Feito (PR #425, commits `4ae1e43`→`3c6fff2`)**: novo `tools/modrinth_url.py` (folha, stdlib) com `API_HOST`/`API_BASE`, `is_api_url` e `ApiRedirectHandler(error_type)`; `mrpack.py` e `modrinth_publish.py` importam o helper (cada um monta `_API_OPENER` com a sua classe de erro) e não têm mais cópias; `_fetch_version` valida a URL inicial com `is_api_url` antes do `Request`; `is_api_url` exige `https://api.modrinth.com/v2` (path `/v2` ou `/v2/...`, sem query/fragment, sem segmentos `.`/`..`, sem `%` no path, sem `\` nem ASCII de controle/espaço/não-ASCII) e `ModrinthApi` valida `base_url` por ela (sem `+ "/"`); `NotImplementedError` saiu da tupla de `RuntimeError` (subclasse). `test_modrinth.py`: casos novos/estendidos para URL inicial, `base_url` (path/query/fragment/`..`/`%2e%2e`/barra final), `is_api_url` (path/query/fragment/`%`/`%252e%252e`/`\`/controle/DEL/NBSP), handler instalado dos dois openers levantando `MrpackError`/`PublishError`.
- **Testes/CI**: rodada vermelha `4ae1e43` (só testes): `Pack` 53037350902 job `test`/`Testes do compositor` com 21 falhas por asserção (203 testes; `ci-falhas.sh` não lista nomes de `unittest`, lidos do log) — `test_fetch_version_rejects_initial_url_outside_api_before_opening` (3), `test_fetch_api_opener_uses_redirect_handler_and_is_api_url` (5), `test_api_opener_uses_redirect_handler_and_rejects_other_hosts` (3), `test_api_rejects_base_url_outside_modrinth` (5), `test_is_api_url_rejects_other_hosts_and_userinfo` (5); `CI Private Files` 53037350979 verde. Implementação `a9490ec`: `Pack` 53037764434 e `CI Private Files` 53037764297 verdes (203 testes). Delta 1 `a9186d8` (achados das revisões: `%`/`\`/`?`/`#`/controle, `API_BASE` compartilhado, `base_url` sem `+ "/"`, handler instalado/teste de erro, remoção da fábrica): `Pack` 53038601765 e `CI Private Files` 53038601750 verdes. Delta 2 `3c6fff2` (sugestão da arquitetura: `isascii()` e teste de `base_url` com barra): `Pack` 53039157219 e `CI Private Files` 53039157170 verdes (204 testes). Os testes de `.`/`..`/`%2e%2e`/`%5c`/`\`/`?`/`#`/controle/NBSP e o teste do handler instalado nasceram nos commits de delta, depois da rodada vermelha original (sem rodada vermelha própria; prova nas mutações).
- **Revisões**: `adversarial-reviewer`, `security-auditor` e `revisao-de-arquitetura` (arquiteto leu o plano antes; relatórios literais em `/tmp/opencode/oficina-p20-resid/relatorio-{adversarial,security,arquitetura}.md`, `-delta.md` e `-delta2.md`). Sem achado crítico/importante aberto no delta 2. Aplicados: teste do handler instalado exercitando `MrpackError`/`PublishError`; recusa de `%` no path, `\`, `?`/`#` crus, ASCII de controle/espaço/não-ASCII; `API_BASE` único; `base_url` validada direto; `build_api_opener` removido; teste de `base_url` com barra final. Mudança minha fora do plano, reversível (vinda da revisão): recusa de `%`/não-ASCII no path e de `\`/controle; custa que um redirect real do Modrinth com `%`/não-ASCII no path passe a ser recusado (não medido contra o serviço).
- **Mutações**: 17 PRs rascunho `mut/p20res-m01`..`mut/p20res-m17` (#426–#442, base `3c6fff2`, patches/previsão em `/tmp/opencode/oficina-p20-resid/patches/` e `previsao.txt`), todos fechados por `fechar-mutacoes.sh`; nenhum sobrevivente, todos mortos no `Pack`/`test` com os nomes previstos (lidos do log porque `ci-falhas.sh` não lista nomes de `unittest`): m01 #426 run 53039639656 `test_is_api_url_rejects_other_hosts_and_userinfo`; m02 #427 53039653979 `test_fetch_api_opener_uses_redirect_handler_and_is_api_url` + `test_is_api_url_rejects_other_hosts_and_userinfo`; m03 #428 53039666323 `test_is_api_url_rejects_other_hosts_and_userinfo`; m04 #429 53039677580 `test_api_rejects_base_url_outside_modrinth` + `test_fetch_api_opener_uses_redirect_handler_and_is_api_url` + `test_is_api_url_rejects_other_hosts_and_userinfo`; m05 #430 53039691571 os mesmos 3; m06 #431 53039703364 `test_fetch_api_opener_uses_redirect_handler_and_is_api_url` + `test_is_api_url_rejects_other_hosts_and_userinfo`; m07 #432 53039714959 os mesmos 3 do m04; m08 #433 53039728899 `test_api_opener_uses_redirect_handler_and_rejects_other_hosts` + `test_api_rejects_base_url_outside_modrinth` + `test_fetch_api_opener_uses_redirect_handler_and_is_api_url` + `test_is_api_url_rejects_other_hosts_and_userinfo`; m09 #434 53039739222 `test_is_api_url_rejects_other_hosts_and_userinfo`; m10 #435 53039753750 `test_api_opener_uses_redirect_handler_and_rejects_other_hosts` + `test_api_rejects_base_url_outside_modrinth` + `test_fetch_api_opener_uses_redirect_handler_and_is_api_url` + `test_fetch_version_rejects_initial_url_outside_api_before_opening` + `test_is_api_url_rejects_other_hosts_and_userinfo`; m11 #436 53039765889 `test_api_opener_uses_redirect_handler_and_rejects_other_hosts` + `test_fetch_api_opener_uses_redirect_handler_and_is_api_url`; m12 #437 53039778475 os mesmos 2 (por `ERROR` de tipo de exceção, não `FAIL`); m13 #438 53039790922 `test_fetch_api_opener_uses_redirect_handler_and_is_api_url` (por `ERROR`); m14 #439 53039802158 `test_api_opener_uses_redirect_handler_and_rejects_other_hosts` (por `ERROR`); m15 #440 53039813202 `test_fetch_version_rejects_initial_url_outside_api_before_opening`; m16 #441 53039826467 `test_api_rejects_base_url_outside_modrinth`; m17 #442 53039839340 `test_api_accepts_base_url_with_trailing_slash`. Não mutados: `not parts.query`/`not parts.fragment` (redundantes com a recusa crua de `?`/`#`), `NotImplementedError` (equivalente a `RuntimeError`) e ramos preservados de host/esquema/porta/userinfo/final URL (testes antigos).
- **Não verificado (P-20)**: setup real do Modrinth (projetos/environment/secret/variable) e `publish` real/upload/validação remota; API/CDN e redirects reais com `%`/não-ASCII/path fora de `/v2` passam a ser recusados (não exercitados contra o serviço).
- **Fica**: P-22, P-20 (setup real/upload e limites restantes), P-19, P-21, P-07, P-06/P-10, P-16/P-17. Produto da vez (anchor): nada.

### 2026-12-31 — Sessão 30 (modpack renomeado para Vanilla But Better — ADR 0011; P-22 CurseForge anotado)

- **Pedido/decisão**: no meio da abertura do P-20 residual, o dono pediu que o modpack passasse a se chamar **Vanilla But Better** e anotou CurseForge para depois; respondeu que o repo `oficina` é o guarda-chuva das ideias de Minecraft e o nome do modpack é só o do pack, escolheu slug/arquivo `vanilla-but-better` e pediu P-22 junto. Plano aprovado explicitamente com a mudança do glob em `.github/workflows/pack.yml` (§4). O P-20 residual (dedupe `_is_api_url`/`_ApiRedirectHandler`, URL inicial de `_fetch_version`, path/query de `ModrinthApi`, `NotImplementedError`) ficou parado, sem branch nem edição.
- **Feito (PR #411, commits `676d5e4`→`a469077` + registro)**: `versions/26.4.1/pack.toml` `name = "Vanilla But Better"`; `tools/mrpack.py` separa o nome de exibição (`manifest.name`) do slug do arquivo (`_pack_slug`: `name.lower()`, `[^a-z0-9_-]+` → `-`, `strip("-")`, vazio → `MrpackError`; saída `vanilla-but-better-<versão>.mrpack`); `tools/site.py` usa `_esc(pack_name)` no `<h1>` e na `<meta name="description">` (marca do topo, rodapé, "Mods da oficina" e links do repo/Pages continuam `oficina`); `site/config.toml` `modrinth_modpack` e `project/modrinth.toml` `modpack` = `vanilla-but-better` (slug livre no Modrinth verificado por `/v2/project/vanilla-but-better` → 404 em 2026-12-31); `modrinth/descriptions/oficina.md`→`vanilla-but-better.md` e `modrinth/icons/oficina.{png,svg}`→`vanilla-but-better.{png,svg}` (arte igual); `pack.yml:222` glob `mrpack/vanilla-but-better-*.mrpack`; README (nome do modpack, slug do Modrinth, nome da instância no Prism), `project/SPEC.md`, `project/OVERVIEW.md`, `project/INDEX.md`; ADR 0011 e nota no ADR 0010; P-22 (CurseForge, ideia futura, sem plano/código) e P-20 com o slug novo e o glob; P-19 com a conferência visual do `h1`/`title`/`meta` novos e do hero com o nome mais longo.
- **Testes/CI**: rodada vermelha `676d5e4` (só testes): `Pack` 53029873929 falhou em `Testes do compositor` com 18 falhas por asserção + 5 erros `MrpackError: nome do pack impróprio para arquivo: 'Vanilla But Better'` (o `h1`/meta do site continuavam `oficina`; `test_rejects_pack_name_without_file_slug` passou de primeira por ser caracterização do erro antigo); `CI Private Files` 53029873982 verde. Implementação `eb1ac31`: `Pack` 53030222574 e `CI Private Files` 53030222566 verdes. `a074c2e` (só import `tomllib`) e `e576630` acrescentaram `RepoNamingTest.test_real_pack_and_modrinth_slug_stay_in_sync` (lê arquivos reais: `versions/26.4.1/pack.toml`, `site/config.toml`, `project/modrinth.toml`, descrição/ícones e `.github/workflows/pack.yml`) já depois da implementação, sem rodada vermelha própria; `Pack` 53030552964 e `CI Private Files` 53030552978 verdes em `e576630`. Delta `a469077` (achados das revisões: regex do slug `[^a-z0-9_-]+`, teste com `Vanilla.But  Better+`, ADR/P-19/ADR 0010): `Pack` 53031259646 e `CI Private Files` 53031259595 verdes; o teste alterado no delta não teve rodada vermelha própria (prova nas mutações).
- **Revisões**: `adversarial-reviewer` e `security-auditor` em `origin/main..e576630`, relatórios literais em `/tmp/opencode/oficina-vbb/relatorio-{adversarial,security}.md`; delta `e576630..a469077` relido pelos dois (`relatorio-adversarial-delta.md`, `relatorio-security-delta.md`), sem achado novo. Aplicado: alfabeto do slug restrito a `[a-z0-9_-]` (fecha `.`/`..`/pontas e divergência com `MODRINTH_ID_RE`), ADR 0011 deixou de afirmar `NAME_RE` inexistente, P-19 ganhou o hero/nome novo, ADR 0010 aponta o ADR 0011, esta entrada da Sessão 30. Os residuais do P-20 continuam como estavam.
- **Mutações**: 13 PRs rascunho `mut/vbb-m01`..`mut/vbb-m13` (#412–#424, base `a469077`, patches/previsão em `/tmp/opencode/oficina-vbb/patches/` e `previsao.txt`), todos fechados por `fechar-mutacoes.sh`; nenhum sobrevivente, todos mortos no job `Pack`/`Testes do compositor` (o `ci-falhas.sh` não lista nomes do unittest; nomes lidos do log de cada run): m01 #412 run 53031758164 `test_builds_manifest_and_overrides_deterministically`, `test_main_writes_mrpack_and_reports_errors`, `test_pack_name_derives_lowercase_slug_for_filename`, `test_real_pack_and_modrinth_slug_stay_in_sync` (4); m02 #413 53031769604 `test_pack_name_derives_lowercase_slug_for_filename` **+ `test_rejects_pack_name_without_file_slug` além da previsão** (sem `strip`, `###` vira `-` não vazio; 2); m03 #414 53031784618 os 4 do m01; m04 #415 53031797338 `test_rejects_pack_name_without_file_slug`; m05 #416 53031808175 os 3 do filename (`builds`/`main`/`slug`, sem `RepoNamingTest`); m06 #417 53031823144 `test_site_escapes_pack_name` + `test_site_renders_all_sections_with_relative_links`; m07 #418 53031834809 `test_site_escapes_pack_name`; m08 #419 53031846951 `test_site_renders_all_sections_with_relative_links` + `test_site_escapes_pack_name`; m09 #420 53031859173 `test_site_escapes_pack_name`; m10 #421 53031872419, m11 #422 53031886033, m12 #423 53031898571, m13 #424 53031909823 todos `test_real_pack_and_modrinth_slug_stay_in_sync`.
- **Não verificado (P-20/P-19/P-22)**: criação/reserva do projeto `vanilla-but-better` no Modrinth (slug genérico pode ser registrado por terceiros), nomes/environment/secret do Modrinth, job `publish` real (fica `SKIPPED` em PR; glob coberto só pelo teste de sincronia), upload/validação remota do `.mrpack`; Prism real; visual do site (nome mais longo no hero, P-19); CurseForge (P-22, só ideia anotada).
- **Fica**: P-22 (CurseForge), P-20 (criar/reservar projeto `vanilla-but-better` e o resto do setup real; residuais de código do P-20 parados), P-19, P-21, P-07, P-06/P-10, P-16/P-17. Produto da vez (anchor): nada.

### 2026-12-31 — Sessão 29 (P-20: limites e endurecimento do Modrinth — download, API e publicação)

- **Pedido/decisão**: `segue a recomendação` na abertura → fatia de código do P-20 (endurecer `tools/mrpack.py` e `tools/modrinth_publish.py` nos limites registrados; projeto/environment/secret reais no Modrinth ficam com o dono).
- **Feito (PR #391, commits `5aeda5d`→`db6e853` + registro)**: `mrpack.py` valida host/URL do CDN (`_is_cdn_url`, https, host exato, sem userinfo, porta 443/ausente, path `/`) em candidatos e no escolhido, usa `_CdnRedirectHandler`/`_DOWNLOAD_OPENER` próprios (valida `Location` antes de seguir e reconfere `geturl()`), teto de download por arquivo (64 MiB) e total por build (64 MiB somado entre `.pw.toml`, inclusive `download_bytes` injetado; mensagens separadas para teto por arquivo e total); `_CdnUrlError`/`_DownloadLimitError` não são engolidos como "hash não bate"; `_valid_filename` recusa `<>:"|?*`, ponto final, espaços e nomes reservados de Windows (`CON`/`PRN`/`AUX`/`NUL`/`CONIN$`/`CONOUT$`/`COM1-9`/`LPT1-9`); `_fetch_version` usa `_ApiRedirectHandler`/`_API_OPENER` próprios, reconfere URL final e limita resposta JSON a `MAX_API_BYTES` (4 MiB); `ValueError`/`http.client.HTTPException`/JSON inválido viram `MrpackError`. `modrinth_publish.py` separa HTTP 404 (`_HttpStatusError`) de auth/rede em `get_project`; `_gradle_property` aceita espaços ao redor do `=`; `_decode_json`/leitura de `gradle.properties`/`fabric.mod.json` embrulham erro em `PublishError`; `_urllib_request` usa `_API_OPENER`/`_ApiRedirectHandler` próprios, valida `base_url` no construtor e URL inicial/final contra `api.modrinth.com` (https, sem userinfo, porta 443/ausente), limita resposta (e corpo de `HTTPError`) a 4 MiB e embrulha falha de `exc.read()` em `(código, b"")`; `_require_upload_filename` (`FILE_RE`) valida os nomes dos dois jars e do `.mrpack` antes de qualquer publicação; `main` lê e valida os dois mods e o manifest do `.mrpack` (inclusive `zlib.error`/`RuntimeError`/`NotImplementedError`, manifest não-objeto) antes de publicar qualquer artefato; testes novos em `tools/tests/test_modrinth.py` (CDN/redirect/opener, nomes de Windows, limites exatos e leitura limitada dos tetos, soma entre mods, `_gradle_property`, multipart, `HTTPError`, erro de JSON/UTF-8, `main` sem publicação parcial, symlink, caminho repetido).
- **Testes/CI**: rodada vermelha em `5aeda5d` (commit só de testes): `Pack` 53020430218 `test` com 25 falhas e 5 erros (os 15 métodos de comportamento novo; 9 métodos de caracterização verdes de primeira: symlink, repetição, `mrpack.main`, 3 de multipart, `main`/`main` sem token/`main` com manifest inválido — lista lida no log); `CI Private Files` 53020430103 verde. Implementação `b798bd7`: `Pack` 53020776475 falhou só em `test_download_bytes_returns_bytes_within_limit` (dado do teste: 5 bytes com teto 4 deveria ser 4 bytes); `CI Private Files` 53020776363 verde. `7254180` adicionou `test_sha256_total_cap_with_real_downloader` (verde de primeira, sem rodada vermelha própria) e corrigiu o dado: `Pack` 53021131566 e `CI Private Files` 53021131589 verdes. Delta 1 `d6d59c4`: `Pack` 53022425879 e `CI Private Files` 53022425874 verdes. Delta 2 `93b450e`: `Pack` 53023336551 falhou só em `test_sha256_exact_total_cap_is_accepted` (fixture esperava só `sodium.jar`, o build também leva `fabric-api.jar`); `CI Private Files` 53023336652 verde; corrigido em `3d7c93d`: `Pack` 53023681357 (196 testes) e `CI Private Files` 53023681375 verdes. Delta 3 `db6e853` (testes de teto entre mods, `RuntimeError` do `.mrpack` e comentário cruzado; sem lógica nova): `Pack` 53024356691 e `CI Private Files` 53024356645 verdes. Os testes dos deltas 1–3 nasceram depois da implementação (sem rodada vermelha própria; prova nas mutações, que cobriram também os achados D1–D4/T1 das releituras).
- **Revisões**: `adversarial-reviewer` e `security-auditor` em 3 rodadas (inicial `origin/main..7254180`, delta `7254180..d6d59c4`, delta 2 `d6d59c4..3d7c93d`), relatórios literais em `/tmp/opencode/oficina-p20/relatorio-{adversarial,security}.md`, `-delta.md` e `-delta2.md`. Sem achados críticos/altos/médios. Aplicados: testes de wiring dos openers e `_CdnUrlError` nas duas origens (handler e `geturl()`), `_is_api_url` fechado (userinfo/porta/sem path), `_CdnUrlError` não engolido no laço sha256, `FILE_RE` de upload antes de publicar, `_decode_json`/manifest/metadados/`gradle.properties` embrulhados, validação completa antes de qualquer `publish_artifact` (sem publicação parcial), `zlib.error`/`RuntimeError`/`NotImplementedError`, `base_url`/URL inicial/final da API pinadas nos dois scripts, teto 4 MiB em `_fetch_version` e `_urllib_request`, `exc.read()` do `HTTPError` embrulhado, leitura limitada/limite exato testados (`read_sizes`), teto total exato e soma entre `.pw.toml`, `BrokenBody.close`, `CONIN$`/`CONOUT$`. Não aplicados (registrados em P-20): `_fetch_version` não valida a URL inicial contra `_is_api_url` (confia em `API_BASE` + `NAME_RE`), `ModrinthApi` aceita `base_url` sem `/v2` e com query/fragment (host/porta continuam fixos), `NotImplementedError` redundante com `RuntimeError`, nomes de Windows não medidos em Windows real. Delta 3 é teste/comentário: dispensada releitura nova.
- **Mutações**: 19 PRs rascunho `mut/p20-m01`..`mut/p20-m19` (#392–#410, base `db6e853`, patches/previsão em `/tmp/opencode/oficina-p20/patches/`), todos fechados por `fechar-mutacoes.sh`; nenhum sobrevivente, todos mortos no job `Pack`/`test` com o nome previsto: m01 #392 run 53024742161 `test_is_cdn_url_accepts_only_modrinth_cdn_https`; m02 #393 53024757582 `test_rejects_reserved_windows_filename` + `test_rejects_reserved_windows_names_and_characters`; m03 #394 53024768167 `test_rejects_reserved_windows_names_and_characters`; m04 #395 53024781301 `test_redirect_handler_rejects_targets_outside_cdn` (error) + `test_sha256_handler_redirect_outside_cdn_aborts_build`; m05 #396 53024794297 `test_download_bytes_caps_size_and_checks_final_url` (+3 testes de teto com downloader real); m06 #397 53024808403 `test_sha256_total_download_cap`, `test_sha256_total_cap_rejects_extra_candidate`, `test_sha256_total_cap_with_real_downloader`, `test_sha256_total_cap_sums_across_mods`; m07 #398 53024822304 `test_sha256_exact_total_cap_is_accepted` (error); m08 #399 53024835216 `test_fetch_api_opener_uses_redirect_handler_and_is_api_url`; m09 #400 53024850320 `test_fetch_version_rejects_oversized_response_and_reads_capped` + `test_fetch_version_accepts_exact_api_limit`; m10 #401 53024862341 `test_get_project_distinguishes_not_found_from_auth_and_network`; m11 #402 53024876858 `test_urllib_request_rejects_initial_url_outside_api_before_opening`; m12 #403 53024889997 `test_api_rejects_base_url_outside_modrinth`; m13 #404 53024903102 `test_responses_with_invalid_json_raise_publish_error` (error); m14 #405 53024915296 `test_urllib_request_rejects_oversized_response_and_reads_capped` + `test_urllib_request_accepts_exact_api_limit`; m15 #406 53024926675 `test_multipart_rejects_invalid_filename`, `test_main_rejects_invalid_upload_filename_without_publishing`, `test_main_rejects_invalid_mod_version_filename_without_publishing`; m16 #407 53024940424 `test_gradle_property_accepts_spaces_around_equals` (error); m17 #408 53024954131 `test_http_error_body_read_failure_becomes_publish_error` (error); m18 #409 53024965898 `test_api_opener_uses_redirect_handler_and_rejects_other_hosts`; m19 #410 53024980631 `test_urllib_request_rejects_final_url_outside_api`.
- **Não verificado (P-20)**: projetos/environment/secret/variable do Modrinth, `publish` real, upload real, validação remota do `.mrpack`, API/CDN reais (só uma chamada de leitura de `/v2/version/<id>` para medir o tamanho da resposta: 1140 bytes; teto 4 MiB com folga), comportamento dos nomes reservados na extração em Windows real, `_CdnRedirectHandler`/`_ApiRedirectHandler` contra redirect real.
- **Fica**: P-20 (setup real do Modrinth/upload/validação remota; limites residuais), P-21 (conferência visual/UI), P-19, P-07, P-06/P-10 (testes manuais), P-16/P-17. Produto da vez (anchor): nada.

### 2026-12-31 — Sessão 28 (UI in-game: paleta “oficina à noite” e painéis no checkpoint e no simplebutbetter — PR 3 de 3)

- **Pedido/decisão**: `siga a recomendação` na abertura → PR 3 do ADR 0010 (UI in-game, opção A: restyle de paleta/estilo sobre os widgets atuais do `checkpoint` e controles do `simplebutbetter`; mantém `TimelineLayout`, textos, fluxo, hit-test e testes; sem novos assets). Plano aprovado pelo dono ("Aprovar e implementar").
- **Feito (PR #382, commits `927dc8a`→`6e3e2ad` + registro)**: `CheckpointColors` com a paleta de `site/style.css` (`paper`, `muted`, `muted` escurecido para `DARK_GRAY`, `danger`, `node`, `current`, `brass`, `line`, `select`, `panel`, `panel-2`; `CARD_SELECTED` = `--select` 20% sobre `--panel-2`, piso por canal); novo `CheckpointChrome` (painel translúcido com borda e filete de acento, `header`/`note`/`footer`, linha tracejada) aplicado nas 7 telas (`CheckpointTimelineScreen`, `CheckpointWorldsScreen`, `SaveCheckpointScreen`, `RemoteSaveCheckpointScreen`, `RenameTimelineScreen`, `TimelineActionScreen`, `WaitingScreen`), com painéis desenhados antes de `super.extractRenderState` (acima do fundo, abaixo dos widgets); `SimpleButBetterColors` (`line`/`brass`) e moldura/trilho em `ScreenEvents.afterForeground` fora dos 3 botões (`controlsFrame`, `controlsVisible`; conferido na fonte de `fabric-screen-api-v1 6.0.9` do Maven que `afterForeground` dispara em `AbstractContainerScreen`); `build.gradle` dos dois mods com `inputs.file("../../site/style.css")` na task `test`.
- **Testes**: `CheckpointColorsTest` ampliado (paleta lida do CSS, fills com alpha, `textPaletteHasContrastOnOpaquePanel` só contra `--panel` opaco, `derivedColorsAreOpaqueAndFillsDistinct` com blend exato `0xDD334257`; os 3 testes antigos intactos) e `SimpleButBetterColorsTest` (paleta lida do CSS); `SimpleButBetterClientTest` ganhou `controlsFrameSurroundsTheThreeButtonsWithPadding` e `controlsVisibleTracksEligibility` (verdes de primeira, sem rodada vermelha; a rodada vermelha cobriu só os testes de paleta/esqueleto).
- **CI**: vermelho `Pack` 53015048158 em `927dc8a`: `mods (checkpoint)` 256 testes/2 falhas por asserção (`CheckpointColorsTest.paletteMatchesSiteStylesheet` e `derivedColorsKeepTextReadableAndFillsDistinct`) e `mods (simplebutbetter)` 87/1 (`SimpleButBetterColorsTest.paletteMatchesSiteStylesheet`). Verdes: `758ec3e` Pack 53015295205 (257/89 testes), `8e63500` Pack 53016358278, `6e3e2ad` Pack 53017159755.
- **Revisões**: `adversarial-reviewer` e `security-auditor` em 3 rodadas (inicial `origin/main...758ec3e`, delta `758ec3e..8e63500`, delta 2 `8e63500..6e3e2ad`), relatórios literais em `/tmp/opencode/oficina-ui/relatorio-{adversarial,security}.md`, `-delta.md` e `-delta2.md`. Sem achados de segurança. Adversarial: sem críticos; aplicados no `8e63500`/`6e3e2ad`: sobreposição dos painéis em 240 px e rodapé só com folga acima do conteúdo (`CheckpointChrome.footer(..., contentBottom)`), consistência de nota/rodapé, teste de contraste/escopo explícito em `--panel`, `requiredColor`, regra do blend comentada e igualdade exata na moldura; registro/P-21 neste commit. Não aplicados (registrados em P-21): `footerFits` puro/teste do rodapé, agrupamento de `listTop`/`listHeight` em Worlds, comentário do `CONFIRM_PANEL_BOTTOM`, nota do `DARK_GRAY` sem painel.
- **Mutações**: 8 PRs rascunho `mut/ui-m01`..`mut/ui-m08` (#383–#390), fechados por `fechar-mutacoes.sh`; todos mortos no job previsto e com o nome previsto (`Pack`): m01 `NODE_SELECTED` vira current, PR 383 run 53017763133, `CheckpointColorsTest.paletteMatchesSiteStylesheet`; m02 `CARD` opaco, PR 384 run 53017778150, `paletteMatchesSiteStylesheet` + `derivedColorsAreOpaqueAndFillsDistinct`; m03 blend errado, PR 385 run 53017790888, `derivedColorsAreOpaqueAndFillsDistinct`; m04 `DARK_GRAY` de baixo contraste, PR 386 run 53017804766, `textPaletteHasContrastOnOpaquePanel`; m05 `ACCENT` errado, PR 387 run 53017819347, `SimpleButBetterColorsTest.paletteMatchesSiteStylesheet`; m06 `FRAME` errado, PR 388 run 53017832342, o mesmo; m07 `padding` 1, PR 389 run 53017848812, `controlsFrameSurroundsTheThreeButtonsWithPadding`; m08 `controlsVisible=!show`, PR 390 run 53017863410, `controlsVisibleTracksEligibility`. Nenhum sobrevivente. Linhas de desenho (`CheckpointChrome.panel/header/note/footer/dashedLine`, `drawControlsChrome`, registro `afterForeground`) não têm teste unitário — limite em P-21.
- **Não verificado (P-21)**: nada visual em Prism/jogo (paleta/painéis, contraste em card selecionado `GRAY`/`CARD_SELECTED` ≈4,1–4,4:1, `DARK_GRAY` sem painel, alturas 120/121/229/230/239/240, loading/erro, moldura do villager com outros mods, `afterForeground` no jogo real).
- **Fica**: P-21 (conferência visual no Prism), P-20 (setup/medição real do Modrinth), P-19, P-07, P-06/P-10 (testes manuais), P-16/P-17. Produto da vez (anchor): nada.

### 2026-12-31 — Sessão 27 (Modrinth: `.mrpack` e publicação automática — PR 2 de 3)

- **Pedido/decisão**: PR 2 do plano aprovado (ADR 0010): `.mrpack` determinístico e publicação do modpack + `checkpoint` + `simplebutbetter` no Modrinth via job no `Pack` com `MODRINTH_TOKEN`. Etapa 0 leu a fonte do `packwiz modrinth export` no commit fixado: ele baixa todos os arquivos e muta o pack; trocou-se por gerador próprio (`tools/mrpack.py`) usando a API pública do Modrinth para URL/hashes/tamanho dos terceiros (conferindo `sha1`/`sha512`/`sha256` conforme `hash-format` contra o `.pw.toml`; `sha256` baixa o arquivo), jars próprios/configs em `overrides/`, zip com timestamp fixo e ordem sorted. `tools/modrinth_publish.py` publica idempotente (mesma versão+mesmo sha512 pula; mesma versão+hash diferente pede bump), multipart com boundary aleatório, valida filename/slug/versão; `pack.yml` ganhou `Gerar .mrpack` no `test` (e upload do artefato só na main) e o job `publish` (`needs: [mods,test]`, só push main + `vars.MODRINTH_ENABLED=='true'`, `environment: modrinth`, `permissions: contents: read`, checkout sem credenciais, token só no env do passo, artifacts do próprio run). Site ganhou links Modrinth opcionais; `project/modrinth.toml`, `modrinth/icons/` (512 PNG + SVG), `modrinth/descriptions/`, README/ADR/SPEC/INDEX/OVERVIEW/PENDING (P-20).
- **Feito**: PR #377. Testes `tools/tests/test_modrinth.py` (mrpack determinismo/manifest/overrides/hash divergente/versão sem arquivo/filename inseguro/URL fora do CDN/sha1+`config/pack.toml` aninhado/token vazio/criação/skip/recusa hash diferente/projeto ausente) + links no `test_site.py`.
- **CI**: vermelho `85c4ec3` (Pack 53008345258); implementação `4a574d9` (Pack 53008786339 / CI Private Files 53008786330); delta `2282e27` (53009510448/53009510096); `4d4c94e` (53010020214/53010020224); `03f6bd6` (Pack 53011001044 / CI Private Files 53011000897); `a34f97f` (Pack 53012359357 / CI Private Files 53012359345); `33340bc` + `927522a` (Pack 53012885156 / CI Private Files 53012885152; shadowing do `download` no sha256 corrigido e testado com 2 candidatos, FILE_RE morto removido, OVERVIEW). Mutações 4 PRs #378–#381 (`mut/modrinth-m01..m04`, base `03f6bd6`), fechados, todos mortos no `Pack` com 132 testes: m01 hash-format só sha512 → `test_accepts_sha1_and_keeps_nested_pack_toml`; m02 volta a omitir `config/pack.toml` → o mesmo; m03 skip ignora hash → `test_publish_rejects_same_version_with_different_hash`; m04 project_id vira slug → `test_publish_creates_version_when_absent`.
- **Revisões**: adversarial/security inicial (`3648559..4a574d9`) e delta (`4a574d9..4d4c94e`) em `/tmp/opencode/oficina-modrinth/relatorio-{adversarial,security}.md` e `-delta.md`; sem críticos. Aplicados: boundary aleatório, validações filename/versão/slug, sha1 e `sha256`, `config/pack.toml` aninhado, filename alinhado ao compose, testes sha1/aninhado/URL CDN/token vazio, docs corrigidas. O delta final `03f6bd6` (pós-delta adversarial) só mexe em `mrpack.py`/teste/docs; sem releitura própria — registrado.
- **Não verificado (P-20)**: projetos Modrinth/environment `modrinth`/secret `MODRINTH_TOKEN`/variable `MODRINTH_ENABLED` não existem ainda; job `publish` nunca rodou de verdade; upload real, validação remota do `.mrpack`, campos da API de versões e multipart real não exercitados; limites conhecidos em P-20 (`get_project` confunde auth/rede com projeto inexistente, `_gradle_property` sem espaços, glob fixo do mrpack, 21 chamadas à API por run sem cache, `_download_bytes` sem reconferir host em redirect/teto acumulado/HTTPException, testes faltantes de symlink/repetição/multipart/main).
- **Fica**: PR 3 (UI in-game, opção A), P-20 (concluir setup e testar publicação real), P-19, P-07, demais PENDING. Produto da vez (anchor): nada.

### 2026-12-31 — Sessão 26 (site oficial da oficina no GitHub Pages — PR 1 de 3)

- **Pedido**: o dono pediu uma página bonita/simples com tudo (modpack, mods individuais, resource
  packs/shader packs, fácil de baixar, sempre atualizada), o modpack + os 2 mods próprios no
  Modrinth via GitHub Action com `MODRINTH_TOKEN`, e telas in-game mais bonitas. Respondeu às
  perguntas: páginas = telas in-game dos mods; Modrinth = modpack + `checkpoint` +
  `simplebutbetter`; publicação por Action; aprovou o plano de 3 PRs (site → Modrinth → UI) com a
  opção A desta fatia. O `arquiteto` leu o desenho e cortou duas coisas: site em módulo separado
  do `compose.py` e publicação em job do `pack.yml` (não workflow separado).
- **Decisão (ADR 0010)**: `tools/site.py` (Python stdlib) lê o `_site` já composto
  (`v/<mc>/<perfil>/`: `pack.toml`, `.pw.toml`, jars) e o repo só para agrupar módulos/perfis e
  ler `mods/<id>/src/main/resources/fabric.mod.json`; assets/config em `site/`
  (`config.toml`, `style.css`, `logo.svg`); `site/config.toml` define `base_url`, `repo_url`,
  `default_version`, `default_profile` (obrigatórios; perfil/versão do topo/comando é o
  configurado, não o último lexicográfico). Gera `index.html` + `assets/` na raiz do `_site` sem
  tocar em `/v/...`; links relativos (Pages é projeto), `html.escape(quote=True)` em texto e
  atributos, escape único de URL/comando, sem JS/CDN/fonte externa; `mod-id` do Modrinth validado
  (`[A-Za-z0-9_-]+`); ids de módulo validados (`^[a-z][a-z0-9-]*$`, sem duplicata); jar próprio
  casado pelo id mais longo; origens por perfil (core + módulos do perfil, como o compose);
  symlink rejeitado em config/assets/site/_site/v/versões/perfis/pastas de metadados/mods/jars;
  `OSError` vira `SiteError`; determinístico (ordenação fixa, sem relógio).
- **Feito**: `tools/site.py`; `site/config.toml`, `site/style.css`, `site/logo.svg`;
  `tools/tests/test_site.py` (15 testes: render/links relativos, determinismo entre
  `PYTHONHASHSEED` 1 e 2, escape de texto/atributo/duplo escape, default com 2 versões/perfis e
  default ausente, jar por id mais longo, origens por perfil, entradas inválidas — ghost
  `.pw.toml`, jar desconhecido, minecraft divergente, `mod-id` inválido, `fabric.mod.json`
  lista, módulo inválido —, sem JS/CSS externo, symlink em asset e em `fabric.mod.json`);
  `.github/workflows/pack.yml` chama `site.py` depois de cada `build-all` e antes do
  `diff -ru _site _site2`; `README.md`, `project/SPEC.md`, ADR 0010, `INDEX.md`, `OVERVIEW.md`,
  `PENDING.md` (P-19), esta entrada; PR #368.
- **Testes/CI**: esqueleto `eb36bc8` falhou por conflito de import (`import site` pegava o módulo
  da stdlib) e `e26cccd`/`53002555856` falhou com 5 falhas + 1 erro (fixture errado); rodada
  vermelha válida em `b1a68ba`: `Pack` 53002900056 com 122 testes e 6 falhas por asserção (os 6
  testes originais de `test_site.py`). Implementação `a414856` verde (`Pack` 53003423359, `CI
  Private Files` 53003423376, 122 testes). Delta `ffcd819` verde em `972f177` após corrigir
  ordem do teste novo (`ffcd819` teve `Pack` 53004769599 com 2 falhas por defeito do teste,
  corrigido em `972f177`; `Pack` 53005122593, `CI Private Files` 53005122588, 131 testes).
  Delta 2 `702dee6` verde (`Pack` 53006132877, `CI Private Files` 53006132930, 131 testes). Docs
  `7011499` verdes (`Pack` 53006799762, `CI Private Files` 53006799776). Os testes novos dos
  deltas foram adicionados depois da rodada vermelha original (cobertura adicional; prova nas
  mutações).
- **Revisões**: `adversarial-reviewer` e `security-auditor` em 3 rodadas (inicial
  `e878f87..a414856`, delta `a414856..972f177`, delta 2 `972f177..702dee6`), relatórios literais
  em `/tmp/opencode/oficina-site/relatorio-{adversarial,security}.md`, `-delta.md` e
  `-delta2.md`. Sem críticos. Aplicados: default explícito + erro se ausente; jar por id mais
  longo; origens por perfil e módulo `core` separado; escape único de URL/comando e teste dentro
  do bloco `<pre>`; `mod-id` com regex; `fabric.mod.json` objeto/erros em `SiteError`; symlink
  rejeitado nos destinos e nas entradas do `_site`/repo (raízes, `fabric.mod.json`, versões,
  perfis, pastas de metadados/mods/jars); `OSError` → `SiteError`; `modules` do perfil validado
  (regex/duplicata/ausente); mensagem de `.pw.toml` sem origem; `h3` nos módulos, skip link com
  `tabindex=-1`, rótulo de download com mc/perfil, remoção de dead code; testes de default
  distinguindo versão, comando isolado, sem JS/CSS externo + logo, `PYTHONHASHSEED`, symlink.
  Ficou como limite conhecido (baixo, registrado em P-19): symlink em componentes intermediários
  de `mods/<id>/src/...` e `versions/<mc>/...` (o compose recusa no fluxo do CI); teste do logo
  SVG não usa parser XML.
- **Mutações**: 8 PRs rascunho #369–#376 (`mut/site-m01`..`m08`, base `7011499`), gerados por
  `/tmp/opencode/oficina-site/patches/` (previsão `previsao.txt`), todos fechados por
  `fechar-mutacoes.sh`; nenhum sobrevivente, 131 testes e queda no `Pack` (`CI Private Files`
  passou em todos): `m01` (`_esc` sem `quote=True`) `test_site_escapes_attributes_and_does_not_double_escape_command`;
  `m02` (ignora `default_version` e casa só perfil)
  `test_site_uses_configured_default_profile_and_version` e
  `test_site_rejects_missing_default_profile`; `m03` (jar por id mais curto, erro no teste)
  `test_site_matches_own_jars_by_longest_mod_id`; `m04` (sem checagem minecraft×pasta)
  `test_site_rejects_invalid_inputs_with_clear_errors`; `m05` (sem regex de `mod-id`) o mesmo;
  `m06` (duplo escape do comando) `test_site_escapes_attributes_and_does_not_double_escape_command`;
  `m07` (sem checar symlink de asset) `test_site_rejects_symlinked_assets`; `m08` (nome do item
  sem escape) `test_site_escapes_names_and_descriptions`. Não mutados: ramos de OSError/symlink
  sem teste dedicado, validação de módulo (só id inválido testado).
- **Não verificado**: nada em navegador real/Pages ao vivo (P-19: layout desktop/estreito,
  contraste, foco, links relativos em `/oficina/`, cópia do comando; o deploy só ocorre na
  `main`); Modrinth (PR 2) e telas in-game (PR 3) ainda não implementados; determinismo do
  `.mrpack`/regras de upload a medir na etapa 0 do PR 2.
- **Fica**: PR 2 (Modrinth: `.mrpack` + job `publish` com `MODRINTH_TOKEN` + site links), PR 3
  (UI in-game), P-19, P-07 (medição/gc/lock), testes manuais Prism/Crafty, P-16/P-17. Produto da
  vez (anchor): nada.

### 2026-12-31 — Sessão 25 (P-07: limpeza de `.png.tmp` de screenshots deixados por crash)

- **Pedido**: depois da Sessão 24, o dono disse "pode seguir nessa"; recomendei limpar os
  `.png.tmp` deixados por crash na gravação de screenshot (P-07) e ele confirmou o plano.
- **Decisão**: `cleanupOrphanScreenshots` (chamado após o `update-ref` do `deleteCheckpoint`)
  também apaga arquivo regular `<40|64 hex>.png.tmp` (temp de `saveScreenshot`, fora do artefato
  final e nunca lido), independente de alcançabilidade e mesmo se o `rev-list` falhar; `.png`
  continua exigindo hash não alcançável por nenhuma ref (`rev-list --all`). O `rev-list` passou
  a ser preguiçoso: só é chamado quando há `.png` válido, uma vez (`!reachableFailed &&
  reachable == null`); se falhar, loga warn, marca `reachableFailed` e mantém todos os `.png`
  (não apaga nada por engano). Pressupõe um processo no mundo (modelo do ADR 0009:135; lock do
  store serializa `saveScreenshot`/`deleteCheckpoint`). Nomes inválidos/maiúsculas/diretórios/
  symlinks ficam; `screenshots`/`checkpoint-meta` não-normal e falhas só logam warn sem
  propagar.
- **Feito**: `CheckpointStore.java` (`cleanupOrphanScreenshots` com sufixo `.png.tmp` e
  `rev-list` preguiçoso), `CheckpointStoreTest.java` (3 testes novos:
  `deleteCheckpointRemovesScreenshotTempFilesEvenForReachableCommits`,
  `deleteCheckpointKeepsPngAndRemovesTempsWhenRevListFails`,
  `deleteCheckpointSkipsRevListWhenOnlyTempsExist`; helpers `runDeleteWithFailingRevList` com
  fake git no PATH e `DeleteRunner` em processo filho), `README.md`, ADR 0009 (`:63` resumo,
  `:142-148` detalhe), `PENDING.md` (P-07), `OVERVIEW.md`, esta entrada; PR #359.
- **Testes/CI**: rodada vermelha em `400b1d0` (commit só de teste): `Pack` 52997389401 com 252
  testes e 1 falha por asserção
  (`deleteCheckpointRemovesScreenshotTempFilesEvenForReachableCommits`); `CI Private Files`
  52997389399 verde. Implementação `23e5188` verde (`Pack` 52997589386, `CI Private Files`
  52997589400, 252 testes). Delta `a1c6bd2` (rev-list preguiçoso + docs; testes inalterados)
  verde (`Pack` 52998229158, `CI Private Files` 52998229159). Delta 2 `657a932` (2 testes
  novos de `rev-list`) **falhou** `Pack` 52998757701 (254 testes, 1 falha em
  `deleteCheckpointKeepsPngAndRemovesTempsWhenRevListFails`): era defeito do teste comparar a
  saída exata (`assertEquals`), e o warn slf4j do processo filho entra na saída; o outro teste
  novo (`deleteCheckpointSkipsRevListWhenOnlyTempsExist`) passou de primeira. `de4d0f8`
  ajustou para linha `OK` + `endsWith` + assert de log, verde (`Pack` 52999023019, `CI Private
  Files` 52999022998). Delta 3 `f3e58a1` (asserção de log no rev-list falho + `DeleteRunner`
  sai 1 no erro; só teste) verde (`Pack` 52999584659, `CI Private Files` 52999584664). Os
  testes novos de `rev-list` são caracterização (a falha de `657a932` foi do próprio teste, não
  do produto); a prova dos ramos vem da tabela de mutações; os deltas de teste depois de
  `ba5e63a` não tiveram rodada vermelha própria de comportamento.
- **Revisões**: `adversarial-reviewer` e `security-auditor` em 3 rodadas (inicial
  `0393a4a..23e5188`, delta `23e5188..a1c6bd2`, delta 2 `a1c6bd2..de4d0f8`; delta 3
  `f3e58a1` é só teste e dispensa releitura), relatórios literais em
  `/tmp/opencode/oficina-p07-tmp/relatorio-{adversarial,security}.md`, `-delta.md` e
  `-delta2.md`. Sem críticos. Aplicados: docs com `.png.tmp` (ADR/README/PENDING/OVERVIEW,
  low do security e importante 1 do adversarial); `rev-list` preguiçoso (sugestão 1 do
  adversarial) + testes de falha do `rev-list` e de `rev-list` pulado só com temporários
  (cobertura); asserção do log de `rev-list` falho e ausência do log de cleanup quebrado
  (importante 1 do delta 2 adversarial); `DeleteRunner` sai 1 no erro e linha `OK 1` exata
  (sugestão 1 do security/adversarial); frase-resumo do ADR `:63` ("PNGs órfãos e temporários
  `.png.tmp`"). Não aplicado (baixa só de teste): escapar o caminho do `realGit` no script
  fake herdado de `runRestoreWithFakeGit`; symlink/FIFO no cleanup segue defesa em
  profundidade não exercitada (o validate recusa symlink antes; teste existente de fail-closed).
- **Mutações**: 8 PRs rascunho #360–#367 (`mut/p07tmp-m01`..`m08`, base `f3e58a1`), gerados por
  `/tmp/opencode/oficina-p07-tmp/patches/` (previsão `previsao.txt`), todos fechados por
  `fechar-mutacoes.sh`; nenhum sobrevivente, todos com 254 testes e queda no `Pack` (`CI
  Private Files` passou em todos), nomes lidos no log de cada run: `m01` (remove o tratamento
  de `.png.tmp`) `deleteCheckpointRemovesScreenshotTempFilesEvenForReachableCommits`,
  `deleteCheckpointKeepsPngAndRemovesTempsWhenRevListFails`,
  `deleteCheckpointSkipsRevListWhenOnlyTempsExist`; `m02` (aplica a checagem de alcançável
  também ao `.png.tmp`) os 3 mesmos; `m03` (falha do `rev-list` vira `reachable` vazio, apaga
  todos os `.png`) `deleteCheckpointKeepsPngAndRemovesTempsWhenRevListFails`; `m04` (tira a
  guarda de regex do hash) `deleteCheckpointRemovesOnlyUnreachableScreenshots` e
  `deleteCheckpointRemovesScreenshotTempFilesEvenForReachableCommits`; `m05` (tira
  `isRegularFile`, apaga diretórios vazios com nome de hash) os 2 mesmos; `m06` (tira
  `!reachableFailed` do preguiçoso: reconsulta `rev-list` a cada `.png` falho, contagem > 1)
  `deleteCheckpointKeepsPngAndRemovesTempsWhenRevListFails`; `m07` (tira `reachableFailed ||`: NPE no `.png` após falha,
  loga "Could not clean up...") `deleteCheckpointKeepsPngAndRemovesTempsWhenRevListFails` (asserção de log); `m08` inverte
  para `!reachableFailed && reachable.contains` (apaga `.png` na falha) `deleteCheckpointKeepsPngAndRemovesTempsWhenRevListFails`.
  Não mutados: catches de runtime/symlink (defesa em profundidade), helper de teste.
- **Não verificado**: nada no Prism/Crafty (mudança no store, JUnit com git real e fake git
  para `rev-list`); Windows/filesystem de rede; dois processos concorrentes no mesmo mundo
  (modelo ADR 0009); `rev-list` falho agora tem teste com fake git.
- **Fica**: P-07 (medição de tamanho, `git gc`, lock), P-10 e P-06/P-12/P-13/P-14/P-15
  (testes manuais Prism/Crafty), P-16/P-17. Produto da vez (anchor): nada.

### 2026-12-31 — Sessão 24 (P-07: limpeza de screenshots órfãos ao excluir commits)

- **Pedido**: na abertura o dono pediu para continuar; recomendei a fatia de limpeza do P-07
  (ADR 0009:141 deixou "PNGs órfãos após excluir commits" para o P-07) e ele aprovou o plano.
- **Decisão**: `deleteCheckpoint` passa a apagar os PNGs de `.git/checkpoint-meta/screenshots/`
  cujo hash não ficou alcançável por nenhuma ref (`git rev-list --all`, que cobre `main`,
  `refs/checkpoint/timelines/*` e `HEAD`): no multiverso um commit excluído da `Main` pode
  continuar vivo numa lateral (restore preserva o topo antigo), e o PNG fica. A varredura é de
  toda a pasta (pega órfãos históricos), não só dos hashes recém-excluídos; só arquivo regular
  cujo nome é `<40|64 hex>.png` é apagado; outros nomes/tipos ficam. Roda depois do `update-ref`;
  falha de `rev-list`, de inspeção da pasta (via `screenshotsDir(dotGit, false)`, que valida
  `checkpoint-meta` e `screenshots` com NOFOLLOW) ou de I/O/`RuntimeException` no laço (inclusive
  `DirectoryIteratorException`/`SecurityException`) só loga `warn` e nunca propaga depois do
  delete efetivado. Symlink pré-existente sob `.git` já é recusado por
  `validateAndSanitizeOwnRepo`/`rejectSymlinksUnder` antes do `update-ref` (fail-closed). Ficam
  fora: `.png.tmp` deixados por crash, `git gc`, lock, medição de tamanho.
- **Feito**: `CheckpointStore.java` (`LOGGER` slf4j, `cleanupOrphanScreenshots`, chamada em
  `deleteCheckpoint`), `CheckpointStoreTest` (5 testes: `deleteCheckpointRemovesOnlyUnreachableScreenshots`,
  `deleteCheckpointKeepsScreenshotsReachableFromSideTimelines`, `deleteCheckpointIgnoresNonDirectoryScreenshotsPath`,
  `deleteCheckpointFailsClosedOnSymlinkInScreenshotsFolder`; na verdade 4 novos, sendo 2 de
  caracterização), `RemoteCheckpointServiceTest` (assert do PNG no `opDeleteTruncates...`),
  `README.md`, ADR 0009 (inclui frases de exclusão e espaço em disco), `PENDING.md` (P-07),
  `OVERVIEW.md`, esta entrada; PR #348.
- **Testes/CI**: rodada vermelha em `ba5e63a` (commit só de teste): `Pack` 52989210783 com 251
  testes e 3 falhas por asserção
  (`deleteCheckpointRemovesOnlyUnreachableScreenshots`,
  `deleteCheckpointKeepsScreenshotsReachableFromSideTimelines`,
  `RemoteCheckpointServiceTest.opDeleteTruncatesTargetAndNewerAndReportsRemovedAndEmptied`);
  `CI Private Files` 52989210741 verde. Os outros 2 testes novos passaram de primeira no
  esqueleto e são caracterização/recusa, não contam entre os 3:
  `deleteCheckpointIgnoresNonDirectoryScreenshotsPath` (arquivo no lugar da pasta `screenshots`)
  e `deleteCheckpointFailsClosedOnSymlinkInScreenshotsFolder` (quem recusa é
  `validateAndSanitizeOwnRepo`, antes do `update-ref`). Implementação `ecd3b4f` verde (`Pack`
  52989437942, `CI Private Files` 52989437882, 251 testes). Delta `d7df289` verde (`Pack`
  52990378654, `CI Private Files` 52990378671): cleanup valida `checkpoint-meta`/`screenshots`
  via `screenshotsDir(false)` e captura `IOException | RuntimeException` do laço. Delta 2
  `f6c2720` verde (`Pack` 52990848400, `CI Private Files` 52990848353): `RuntimeException` da
  inspeção e docs (README/ADR/PENDING/OVERVIEW). Docs `c9ccdf7` verde (`Pack` 52991386641, `CI
  Private Files` 52991386940): frases residuais do ADR 0009. Os testes não mudaram depois de
  `ba5e63a` (a rodada vermelha vale para a versão final deles); as mudanças de código dos deltas
  são cobertas pelas mutações.
- **Revisões**: `adversarial-reviewer` e `security-auditor` em 3 rodadas (inicial
  `f3603f7..ecd3b4f`, delta `ecd3b4f..d7df289`, delta 2 `d7df289..f6c2720`; correção de docs
  `c9ccdf7` dispensa releitura), relatórios literais em
  `/tmp/opencode/oficina-p07/relatorio-{adversarial,security}.md`, `-delta.md` e `-delta2.md`.
  Sem críticos. Aplicados: security baixo 1 (capturar `DirectoryIteratorException`/
  `SecurityException` do laço — o cleanup nunca propaga) e baixo 2 (TOCTOU no componente
  `checkpoint-meta` — cleanup usa `screenshotsDir(false)`, e depois também captura
  `RuntimeException` da inspeção); adversarial importante 1 (os 2 testes de caracterização
  registrados como verdes de primeira), importante 2 (o catch de runtime), importante 3 e
  sugestões (docs corrigidas; ADR 0009 `:63`, `:141` e `:255` sem contradição; `.png.tmp`
  registrado no P-07); sugestão de logar warn na inspeção não-normal aplicada.
- **Mutações**: 10 PRs rascunho (#349–#358, `mut/p07-m01`..`m09` e `m08b`, base `c9ccdf7`),
  gerados por `/tmp/opencode/oficina-p07/patches/` (previsão `previsao.txt`), todos fechados
  por `fechar-mutacoes.sh`. `m08` (#356) **não conta**: caiu no `compileJava` (`IOException is
  never thrown` no `try` por trocar `deleteIfExists` por `exists`); refeito como `m08b` (#358,
  `Files.size(entry)` no lugar) que caiu nos testes previstos. As 9 válidas foram derrubadas com
  251 testes no `Pack` (`CI Private Files` passou em todas), nomes lidos no log de cada run:
  `m01` (#349, tira a chamada de cleanup) `deleteCheckpointRemovesOnlyUnreachableScreenshots`,
  `deleteCheckpointKeepsScreenshotsReachableFromSideTimelines`,
  `opDeleteTruncatesTargetAndNewerAndReportsRemovedAndEmptied`; `m02` (#350, tira a guarda de
  alcançável) os dois testes de store; `m03` (#351, cleanup antes do `update-ref`) os 3 mesmos
  de m01; `m04` (#352, tira a guarda de regex/nome) `deleteCheckpointRemovesOnlyUnreachableScreenshots`;
  `m05` (#353, tira o filtro `.png`) o mesmo; `m06` (#354, tira `isRegularFile`, apaga
  diretório vazio com nome de hash) o mesmo; `m07` (#355, `rev-list --branches` no lugar de
  `--all`) `deleteCheckpointKeepsScreenshotsReachableFromSideTimelines`; `m08b` (#358, não
  apaga de fato) os 3 de m01; `m09` (#357, cleanup só quando `parent != null`)
  `opDeleteTruncatesTargetAndNewerAndReportsRemovedAndEmptied`. Não mutado/não verificado por
  leitura: os catches de `RuntimeException`/`DirectoryIteratorException`/`SecurityException`
  do cleanup (sem teste dedicado) e a janela TOCTOU concorrente aceita no ADR 0009.
- **Não verificado**: nada no Prism/Crafty (mudança no store, JUnit com git real e serviço
  remoto); Windows/filesystem de rede; custo de `rev-list --all` em histórico grande; medição
  real do tamanho do `.git`/pasta de screenshots.
- **Fica**: P-07 (medição de tamanho, `.png.tmp` de crash, `git gc`, lock), P-10 e
  P-06/P-12/P-13/P-14/P-15 (testes manuais Prism/Crafty), P-16/P-17. Produto da vez (anchor):
  nada.

### 2026-12-31 — Sessão 23 (P-18: nomes de timeline usam a mesma chave lower-case)

- **Pedido**: na abertura o dono aceitou a recomendação de fechar o P-18; depois aprovou o plano
  e a opção A (chave `toLowerCase(Locale.ROOT)` em todos os pontos, sem migração de metadado).
- **Decisão (ADR 0009)**: `CheckpointStore` compara nomes de timeline pela chave única
  `timelineNameKey` (`toLowerCase(Locale.ROOT)`) em busca por nome (`findSideTimeline`),
  duplicidade (`renameTimeline` e `readTimelineMetadata`), checagem de `Main` de consulta
  (`listCheckpoints`, `renameTimeline`, `resolveSideTimeline`, `isMainQuery`), auto-nome
  (`containsName`), formato de id `tN` e Rename remoto (`RemoteCheckpointService.handleRename`,
  que passou a usar o helper público compartilhado). A reserva de `Main` ficou mais estrita que
  a chave: `validateTimelineName` rejeita `isMainQuery` ou `equalsIgnoreCase(MAIN_ID/MAIN_NAME)`,
  cobrindo variantes Unicode (`maın`, `maİn`, `MAıN`) que a chave lower-case não iguala a
  `main`. Limite conhecido documentado no ADR 0009: confusáveis que `equalsIgnoreCase` iguala e
  o lowercase não (`I`/`ı`, `σ`/`ς`) continuam nomes distintos e são resolvidos sem ambiguidade
  pela chave, mas a tela pode mostrar abas semelhantes.
- **Feito**: `CheckpointStore.java` (`timelineNameKey` pública, `isMainQuery`, chamadas em
  `listCheckpoints`, `renameTimeline`, `resolveSideTimeline`, `findSideTimeline`, `containsName`,
  `readTimelineMetadata`, `validateTimelineName`), `RemoteCheckpointService.java`
  (`handleRename` usa `CheckpointStore.timelineNameKey`), testes em `CheckpointTimelineTest`
  (`unicodeTimelineNamesResolveByTheSameLowercaseKey`,
  `mainNameResolutionUsesTheLowercaseKey`,
  `autoTimelineNameSkipsOnlyNamesWithTheSameLowercaseKey`, caso `t1\tmaın` em
  `timelineMetadataCorruptionAndSymlinkAreRejectedFailClosed`) e `RemoteCheckpointServiceTest`
  (`I`/`i` duplicado e `ı`/`I` aceito em `opRenameNormalizesNameAndRejectsDuplicate`, `maın` em
  `opRenameRejectsInvalidNamesWithStoreMessage`); `README.md` não descreve a regra (nada a
  mudar); ADR 0009, `OVERVIEW.md`, `PENDING.md`, esta entrada; PR #335.
- **Testes/CI**: rodada vermelha em `5861c55` (commit só de teste): `Pack` 52983005935 com 247
  testes e 3 falhas por asserção (`unicodeTimelineNamesResolveByTheSameLowercaseKey`,
  `mainNameResolutionUsesTheLowercaseKey`, `autoTimelineNameSkipsOnlyNamesWithTheSameLowercaseKey`);
  `CI Private Files` 52983006008 verde. Implementação `c0bd3ff` verde (`Pack` 52983257148, `CI
  Private Files` 52983257153, 247 testes). Delta `7a0e6ee` (reserva de `Main` endurecida, chave
  compartilhada com o remoto, testes negativos de `maın`) verde (`Pack` 52984197166, `CI
  Private Files` 52984197112). Delta 2 `5321204` (comentário da reserva + par `ı`/`I` no teste
  remoto; sem mudança de lógica de produção) verde (`Pack` 52984790674, `CI Private Files`
  52984790675). **A versão final dos testes novos e dos deltas não teve rodada vermelha própria**
  (os deltas vieram depois da rodada vermelha; cobertura pelas mutações).
- **Revisões**: `adversarial-reviewer` e `security-auditor` em 2 rodadas (inicial
  `5cc5286..c0bd3ff`, delta `c0bd3ff..7a0e6ee`), relatórios literais em
  `/tmp/opencode/oficina-p18/relatorio-adversarial.md`, `relatorio-security.md`,
  `relatorio-adversarial-delta.md`, `relatorio-security-delta.md`. Sem críticos. Aplicados:
  achado importante do adversarial (testes não distinguiam `resolveSideTimeline` para `maın`:
  acrescentados `listCheckpoints`/`renameTimeline`/`switchTimeline("maın")` → `Could not find
  timeline` e `switchTimeline("ı")`); achado baixo do security (reserva de `Main` voltava a
  aceitar `maın`/`maİn`/`MAıN`: endurecida com `equalsIgnoreCase`, testes no store, metadado e
  remoto); sugestões de ambos (chave compartilhada com o rename remoto, teste discriminante
  `ı`/`I` e comentário da reserva). O limite de confusáveis visuais (achado baixo 2 do security)
  ficou documentado no ADR 0009/PENDING, sem mudar a regra.
- **Mutações**: 12 PRs rascunho #336–#347 (`mut/p18-m01`..`m12`, base `5321204`), gerados por
  `/tmp/opencode/oficina-p18/patches/` a partir da tabela (`previsao.txt`), todos fechados por
  `fechar-mutacoes.sh`; nenhum sobrevivente, todos com 247 testes e queda no `Pack` (o `CI
  Private Files` passou em todos), nomes lidos no log de cada run: `m01` (`findSideTimeline` com
  `equals` exato) `listCheckpointsByTimelineReturnsSideHistoryAndRejectsUnknown` e
  `unicodeTimelineNamesResolveByTheSameLowercaseKey`; `m02` (`findSideTimeline` com
  `equalsIgnoreCase`) `unicodeTimelineNamesResolveByTheSameLowercaseKey`; `m03` (`containsName`
  com `equalsIgnoreCase`) `autoTimelineNameSkipsOnlyNamesWithTheSameLowercaseKey`; `m04`
  (`readTimelineMetadata` com chave upper-case) `unicodeTimelineNamesResolveByTheSameLowercaseKey`,
  além do previsto `autoTimelineNameSkipsOnlyNamesWithTheSameLowercaseKey` e
  `opRenameNormalizesNameAndRejectsDuplicate` (chaves upper de `TıMELINE 1`/`TIMELINE 1` e
  `ı`/`I` colidem); `m05` (`isMainQuery` com `equalsIgnoreCase`)
  `mainNameResolutionUsesTheLowercaseKey`; `m06` (`validateTimelineName` só com `isMainQuery`)
  `mainNameResolutionUsesTheLowercaseKey`,
  `timelineMetadataCorruptionAndSymlinkAreRejectedFailClosed`,
  `opRenameRejectsInvalidNamesWithStoreMessage`; `m07` (`resolveSideTimeline` com
  `equalsIgnoreCase`) `mainNameResolutionUsesTheLowercaseKey`; `m08` (`renameTimeline` checagem de
  `Main` com `equalsIgnoreCase`) `mainNameResolutionUsesTheLowercaseKey`; `m09` (`listCheckpoints`
  checagem de `Main` com `equalsIgnoreCase`) `mainNameResolutionUsesTheLowercaseKey`; `m10`
  (duplicidade do `renameTimeline` com `equalsIgnoreCase`)
  `unicodeTimelineNamesResolveByTheSameLowercaseKey`, além do previsto
  `autoTimelineNameSkipsOnlyNamesWithTheSameLowercaseKey` e
  `opRenameNormalizesNameAndRejectsDuplicate` (mesmo motivo do m04);
  `m11` (`validateTimelineName` id `tN` sem a chave) `renameTimelineChangesNamePersistsAndValidates`;
  `m12` (pré-checagem do rename remoto com `equalsIgnoreCase`)
  `opRenameNormalizesNameAndRejectsDuplicate`. Não mutados: `RemoteCheckpointService` além da
  pré-checagem de duplicidade, telas/UI e demais handlers remotos (usam id canônico/hash).
- **Não verificado**: nada no Prism/Crafty (a mudança é de comparação de strings no store e no
  handler remoto, com JUnit de git real e do serviço remoto; nenhuma tela mudou); semântica de
  `equalsIgnoreCase`/`toLowerCase` exercitada indiretamente pelo JUnit, não por sonda local.
- **Fica**: P-10 e P-06/P-12/P-13/P-14/P-15 (testes manuais Prism/Crafty), P-07, P-16/P-17.
  Produto da vez (anchor): nada.

### 2026-12-31 — Sessão 22 (checkpoint Fatias 4b-4a e 4b-4b: botão só para op, screenshot e miniaturas remotos)

- **Pedido**: na abertura o dono escolheu a Fatia 4b-4 ("miniaturas/screenshot remotos e
  esconder o botão de não-op") e depois aprovou o plano com as opções recomendadas: preview
  320×180 ≤256 KiB para o screenshot remoto, falha de screenshot espelhando o local, e dois PRs
  na mesma sessão (PR 1 = botão de não-op; PR 2 = screenshot/miniaturas remotos). O PR 1 foi a
  4b-4a (PR #283, mesclado) e o PR 2 a 4b-4b (PR #304), abaixo.
- **Decisão (ADR 0004/0009, Fatia 4b-4a)**: no servidor dedicado, o botão **Checkpoints** do
  menu de pausa só aparece para op. Nova kind `CAPABILITY=7` (pedido com string vazia
  obrigatória; resposta `ok` com `bool allowed` + `int features`; `FEATURES=0` nesta fatia,
  bitmask reservado para a 4b-4b); `VERSION=1` e kinds 1–6 intactos. O portão de permissão
  ficou `kind != CAPABILITY && !allowed` (os outros kinds seguem negando não-op com
  `NEED_CHEATS`; `CAPABILITY` responde `allowed` sem efeito, op ou não-op; integrado/LAN e
  malformado ignorados). `CAPABILITY` expira em 5 s (`CAPABILITY_TIMEOUT_NANOS`), independente
  de LIST. Cliente: estado puro `RemoteCapability` (`UNKNOWN/ALLOWED/DENIED/LEGACY`,
  `apply(response, error)`), pedido cancelado e geração no `requestCapability`, zera no
  disconnect; botão só entra com `ALLOWED`/`LEGACY`, resposta negada remove o botão daquela
  tela; na mesma tela (resize) com estado visível recoloca na hora, em tela nova só `LEGACY`
  recoloca na hora (servidor antigo: 5 s na primeira abertura, seguintes na hora); op/deop vale
  na abertura seguinte; sem duplicar botão (dedup por rótulo) e `capabilityScreen` zerado no
  disconnect. Limite documentado: qualquer erro do pedido `CAPABILITY` (inclusive resposta
  malformada/kind divergente/falha de envio) vira `LEGACY` (botão visível; impacto só visual,
  servidor continua negando ações); `hasFeature` só é usado por testes nesta fatia.
- **Feito**: `RemoteProtocol.java` (`Kind.CAPABILITY`, `Response.allowed/features`,
  encode/decode, argumento vazio obrigatório), `RemoteCapability.java` (novo, puro),
  `RemoteCheckpointService.java` (portão + `handleCapability`), `RemoteRequestRegistry.java`
  (timeout de 5 s), `RemoteCheckpointClient.java` (`requestCapability`, `capabilityVisible`,
  `capabilityLegacy`, cancelamento/geração, clear), `CheckpointClient.java` (pedido no
  `AFTER_INIT` remoto, adicionar/remover botão, `capabilityScreen`), testes
  (`RemoteProtocolTest`, `RemoteRequestRegistryTest`, `RemoteCheckpointServiceTest`,
  `RemoteCapabilityTest`); `README.md`, `SPEC.md`, `OVERVIEW.md`, `INDEX.md`, `PENDING.md`
  (P-10), ADR 0004/0009 e esta entrada; PR #283.
- **Testes/CI**: rodada vermelha em `193e99b` (`test(checkpoint): esqueleto...`): `Pack`
  52969590777 falhou com 221 testes e 2 falhas por asserção
  (`RemoteCheckpointServiceTest.capabilityReportsAllowedAndFeaturesWithoutSideEffects` e
  `RemoteRequestRegistryTest.capabilityRequestsExpireAtShortTimeoutQuickly`); passaram de
  primeira no esqueleto: `capabilityRequestsAndResponsesRoundTripWithFeatures`,
  `deliversCapabilityResponsesAndRejectsDifferentKind`, `startsUnknownAndBecomesVisibleOnlyWhenAllowedOrLegacy`
  e `featuresAreReportedOnlyWhenAllowedAndMaskedTogether`. Implementação `39ffdb7` verde no
  `Pack` 52969834808 e `CI Private Files` 52969834813. Delta 1 `8be5185` verde (`Pack`
  52971078126, `CI Private Files` 52971078122) com 223 testes (ganhou
  `capabilityStillExpiresWhenListTimeoutIsDisabled` e
  `applyMapsResponsesAndErrorsToTheAccessState`; versão final dos testes novos não teve rodada
  vermelha própria — cobertura pelas mutações). Delta 2 `177b19d` verde (`Pack` 52971821967,
  `CI Private Files` 52971821944). Commit base das mutações e de docs `6ad3331`.
- **Revisões**: `adversarial-reviewer` e `security-auditor` em 3 rodadas (inicial
  `ad32b04..38edb42`, delta `38edb42..8be5185`, delta 2 `8be5185..177b19d`), relatórios
  literais em `/tmp/opencode/oficina-fatia4b4a/relatorio-adversarial.md`,
  `relatorio-security.md`, `relatorio-adversarial-delta.md`,
  `relatorio-security-delta.md`, `relatorio-adversarial-delta2.md`,
  `relatorio-security-delta2.md`. Sem críticos/importantes de segurança; aplicados: argumento
  vazio obrigatório no `CAPABILITY` (sugestão S3 do security), timeout fixo (S2), cancelamento
  do pedido anterior + geração/eviction (S1/I1), mapeamento em `RemoteCapability.apply`
  testado e falta de teste do mapeamento (I3), README/ADR com fallback de servidor antigo (I4),
  remoção do botão em resposta negada e cache imediato restrito a resize/tela nova (D1), texto
  do ADR reescrito (D2), portão reestruturado com `case CAPABILITY` alcançável (D3), caso
  literal `allow(1)`/`hasFeature(1|2)` e registro de `hasFeature` (D4), P-10 qualificado (D5),
  `PENDING.md` com coluna Status corrigida (I1), `SESSIONS.md` (I2, esta entrada) e README
  `na primeira abertura` (E1).
- **Mutações**: 20 PRs rascunho #284–#303 (`mut/22-m01`..`m20`, base `6ad3331`), gerados por
  `/tmp/opencode/oficina-fatia4b4a/gerar_mut.py` (previsão `previsao.txt`), todos fechados por
  `fechar-mutacoes.sh`; nenhum sobrevivente, todos com 223 testes e queda nos testes previstos
  (nomes lidos com `gh run view --log`; `Pack` falhou e `CI Private Files` passou em todos):
  `m01` (encode de `allowed` sempre 0) `capabilityRequestsAndResponsesRoundTripWithFeatures`,
  `deliversCapabilityResponsesAndRejectsDifferentKind`,
  `capabilityReportsAllowedAndFeaturesWithoutSideEffects`; `m02` (encode de `features`
  sempre 0) `capabilityRequestsAndResponsesRoundTripWithFeatures`,
  `deliversCapabilityResponsesAndRejectsDifferentKind`; `m03` (sem recusa de `features < 0`
  no decode) `capabilityRequestsAndResponsesRoundTripWithFeatures`; `m04` (sem recusa de
  argumento não vazio no encode) `capabilityRequestsAndResponsesRoundTripWithFeatures`; `m05`
  (sem recusa no decode) `capabilityRequestsAndResponsesRoundTripWithFeatures` e
  `malformedActionRequestsAreIgnored`; `m06` (`CAPABILITY` id 7→8)
  `capabilityRequestsAndResponsesRoundTripWithFeatures` e `malformedActionRequestsAreIgnored`;
  `m07` (timeout de CAPABILITY vira o de LIST) `capabilityRequestsExpireAtShortTimeoutQuickly`
  e `capabilityStillExpiresWhenListTimeoutIsDisabled`; `m08` (valor 5 s→2 s)
  `capabilityRequestsExpireAtShortTimeoutQuickly`; `m09` (portão sem a exceção de CAPABILITY)
  `capabilityReportsAllowedAndFeaturesWithoutSideEffects`; `m10` (`handleCapability` ignora
  `allowed`) o mesmo; `m11` (`FEATURES` vira 1) o mesmo; `m12` (`visible` sem LEGACY)
  `startsUnknownAndBecomesVisibleOnlyWhenAllowedOrLegacy` e
  `applyMapsResponsesAndErrorsToTheAccessState`; `m13` (`visible` inclui DENIED) os dois
  mesmos; `m14` (`hasFeature` sem exigir ALLOWED) `featuresAreReportedOnlyWhenAllowedAndMaskedTogether`,
  `applyMapsResponsesAndErrorsToTheAccessState` e `startsUnknownAndBecomesVisibleOnlyWhenAllowedOrLegacy`
  (este além do previsto); `m15` (`hasFeature` sem `feature != 0`)
  `featuresAreReportedOnlyWhenAllowedAndMaskedTogether`; `m16` (máscara vira `!= 0`) o mesmo;
  `m17` (`apply` ignora `error`) `applyMapsResponsesAndErrorsToTheAccessState`; `m18`
  (`apply` inverte `!response.ok()`) o mesmo; `m19` (`apply` faz `allow(0)`) o mesmo; `m20`
  (`allow` sem normalizar negativo) `featuresAreReportedOnlyWhenAllowedAndMaskedTogether`. Não
  mutados: `RemoteCheckpointClient` e `CheckpointClient` (fiação Fabric/tela sem JUnit; só
  compilação/CI e leitura).
- **Não verificado**: nada da fiação da tela/canal no Prism/Crafty real (P-10): botão ausente
  para não-op, presente para op depois da resposta, op/deop, resize/recolocação/remoção por
  `Screens.getWidgets`, fallback de 5 s na primeira abertura com servidor antigo, cliente antigo
  × servidor novo e erro de protocolo/kind divergente virando LEGACY; protocolo/serviço/
  registry/`RemoteCapability` têm JUnit.
- **Fica (4b-4a)**: Fatia 4b-4b (screenshot/miniaturas remotos) no PR seguinte desta sessão.

**Fatia 4b-4b (PR #304, branch `fatia-4b-4b-screenshot-remoto`)**

- **Pedido/decisão**: plano aprovado A/A/A: preview 320×180 ≤256 KiB no Save remoto
  (`SAVE_SCREENSHOT=8`), miniaturas 32×18 na lista (`THUMBNAILS=9`), falha de screenshot
  espelhando o local, `FEATURES=3` (`FEATURE_THUMBNAILS=1` | `FEATURE_SCREENSHOT=2`). Cliente
  captura sem GUI, faz center-crop 16:9 e reduz para 320×180 PNG validado por `RemoteScreenshot`
  (PNG válido, 320×180, ≤256 KiB), envia em chunks pelo novo payload C2S
  `checkpoint:remote_upload` (até 72 chunks de 4096 B = 288 KiB); servidor remonta por jogador
  em `RemoteUploadAssembler` (até 4 pendentes, timeout de ociosidade de 2 min, evicção do mais
  antigo, limpo no disconnect/stop; só op; recusa vira erro `unknown error`/`NEED_CHEATS`),
  salva o checkpoint e, só se o hash for não nulo, grava `<hash>.png` em
  `.git/checkpoint-meta/screenshots` (fora do commit); falha de screenshot mantém o checkpoint
  e devolve `screenshotError` (só as duas mensagens fixas de validação; o resto vira `unknown
  error`, log só no servidor); cliente usa `CheckpointText.screenshotFailed(String)` (texto
  local). `THUMBNAILS` aceita até 3 hashes 40/64 hex (mais de 3 tokens → `unknown error`;
  inválidos/desconhecidos ignorados; duplicados removidos), lê com teto de 256 KiB por arquivo
  (`CheckpointStore.readScreenshots(hashes, maxFileBytes)`), só devolve arquivo que passa
  `RemoteScreenshot.validate` (3×256 KiB = 768 KiB < 1 MiB), e o encode/decode do protocolo
  revalida PNG/dimensão/tamanho antes de `NativeImage.read` no cliente. `VERSION=1` e kinds 1–7
  intactos; cliente antigo × servidor novo ok; cliente novo × servidor antigo (features 0 ou
  LEGACY) sem checkbox/miniaturas. `RemoteCheckpointClient` (`saveWithScreenshot`, `thumbnails`,
  `hasFeature`), `RemoteSaveCheckpointScreen` (checkbox, captura/timeout, upload, mensagens),
  `CheckpointScreenshotCapture.prepareRemoteScreenshot`, `CheckpointTimelineScreen` (miniaturas
  por página com token/cancelamento, log de falha) e `CheckpointServer`/`CheckpointNetwork`
  (payload/receiver/disconnect/stop) só compilação/CI e leitura. Limite conhecido: preview
  320×180 (não full-res), screenshots fora do gc (P-07), timeout/evicção do assembler não avisa
  o cliente (Back cancela a espera local; `SAVE_SCREENSHOT` sem timeout como `SAVE`).
- **Feito**: `RemoteProtocol.java` (kinds 8/9, `Request.screenshot`, `Thumbnail`,
  `Response.screenshotError/thumbnails`, `splitUploadChunks`, features), `RemoteScreenshot.java`
  (novo, puro), `RemoteUploadAssembler.java` (novo, puro), `RemoteUploadPayload.java` (novo),
  `CheckpointNetwork.java`, `CheckpointServer.java`, `RemoteCheckpointService.java`
  (`handleSaveWithScreenshot`, `handleThumbnails`, `screenshotErrorMessage`, `FEATURES=3`),
  `RemoteRequestRegistry.java` (timeouts), `CheckpointStore.java` (`validatePng` package-private
  + `readScreenshots(hashes, maxFileBytes)`), `CheckpointText.java` (`screenshotFailed(String)`),
  `RemoteCheckpointClient.java`, `RemoteSaveCheckpointScreen.java`,
  `CheckpointScreenshotCapture.java`, `CheckpointTimelineScreen.java`; testes novos/ajustados em
  `RemoteProtocolTest`, `RemoteRequestRegistryTest`, `RemoteCheckpointServiceTest`,
  `RemoteScreenshotTest`, `RemoteUploadAssemblerTest`, `CheckpointStoreTest`,
  `CheckpointTextTest`; `README.md`, `SPEC.md`, `OVERVIEW.md`, `INDEX.md`, `PENDING.md` (P-10),
  ADR 0004/0009 e esta entrada; PR #304.
- **Testes/CI**: esqueleto `ee6d5f1` e `b4333d2` não compilaram (construtor de `Response` e
  ambiguidade de `screenshotFailed(null)`/tipo do PNG nos testes; não contam como rodada
  vermelha); `54ee910` compilou e falhou por asserção: `Pack` 52975085026 com 241 testes e 10
  falhas (`saveWithScreenshotFailure...`, `opSaveWithScreenshot...`,
  `opThumbnailsReturns...`, `opThumbnailsSkips...`, `saveWithScreenshotWithoutChanges...`,
  `invalidNamesAreRejected...` — 6 do serviço; `RemoteScreenshotTest.rejects...`;
  `RemoteUploadAssemblerTest.reassembles...`, `rejectsMalformed...`, `boundsPending...`); passaram
  de primeira no esqueleto: round-trips de protocolo/capabilities, `uploadChunksSplitAndCheckLimits`,
  registry (entrega e timeouts), `screenshotFailedString...`,
  `nonOpSaveWithScreenshotAndThumbnailsAreDeniedWithoutSideEffects`,
  `integratedServerIgnoresSaveWithScreenshotAndThumbnails`,
  `malformedActionRequestsAreIgnored`, `capabilityReportsAllowedAndFeaturesWithoutSideEffects` e
  `RemoteScreenshotTest.accepts320x180PngWithinLimits`. Implementação `7ded3f1` falhou 2 testes
  (testes: limite do protocolo >256 KiB e contagem de pending no assembler), corrigida em
  `8f6e2d5` verde (`Pack` 52975841767, `CI Private Files` 52975841646, 241 testes). Docs
  `ab12551`; fixes `58887e6` verde (`Pack` 52977225954, `CI Private Files` 52977225905),
  `b3efc03` verde (`Pack` 52977562540, `CI Private Files` 52977562636), `ded8551` verde (`Pack`
  52978355277, `CI Private Files` 52978355119); reforços de teste `0a36072` verde (`Pack`
  52978864333, `CI Private Files` 52978864431) e `800ecec` (base das mutações) verde (`Pack`
  52979190210, `CI Private Files` 52979190100).
- **Revisões**: `adversarial-reviewer` e `security-auditor` em 3 rodadas (inicial
  `d533e1a..ab12551`, delta `ab12551..b3efc03`, delta 2 `b3efc03..ded8551`), relatórios literais
  em `/tmp/opencode/oficina-fatia4b4b/relatorio-{adversarial,security}.md`, `-delta.md` e
  `-delta2.md`. Sem críticos/importantes de segurança; achado importante do security (PNG de
  servidor hostil sem validação antes de `NativeImage.read`) fechado validando o PNG no
  encode/decode de `THUMBNAILS`; sugestões aplicadas: `screenshotErrorMessage` com allowlist
  (sem vazar caminho), `readScreenshots(hashes, max)` com teto de 256 KiB, assembler com idle
  timeout/evicção/resposta de erro (inclusive não-op no 1º chunk, validação antes da evicção,
  `UPLOADS.clear()` no stop), log de falha de miniaturas, cancelamento da captura no
  fechar/removed, teste do teto de 1024 (`SAVE`), chunk vazio/duplicado, limite reduzido no
  store, mensagens de `Invalid thumbnail length.`, `null` do `RemoteScreenshot`, e textos do
  ADR/README precisados (dimensão reusa "too big"; validação é de formato/dimensão/tamanho; o
  conteúdo ainda é decodificado com try/catch). `handleSaveResult`/telas/fiação Fabric seguem
  sem JUnit (limite registrado).
- **Mutações**: 30 PRs rascunho #305–#334 (`mut/22b-m01`..`m30`, base `800ecec`), gerados por
  `/tmp/opencode/oficina-fatia4b4b/gerar_mut.py` (previsão `previsao.txt`), todos fechados por
  `fechar-mutacoes.sh`; nenhum sobrevivente, todos com 244 testes e queda nos testes previstos
  (nomes lidos com `gh run view --log`; `Pack` falhou e `CI Private Files` passou em todos):
  `m01` (encode aceita screenshot vazio) `saveScreenshotAndThumbnailsRequestsRoundTrip`; `m02`
  (encode sem teto de 256 KiB) o mesmo; `m03` (decode sem validação de length do screenshot)
  `saveScreenshotAndThumbnailsRequestsRoundTrip` e `malformedActionRequestsAreIgnored`; `m04`
  (decode sem teto de 1024 para kinds antigos) `requestRoundTripsAndRejectsMalformedData`;
  `m05` (encode de `SAVE_SCREENSHOT` omite `screenshotError`)
  `saveScreenshotAndThumbnailsResponsesRoundTrip`,
  `deliversSaveScreenshotAndThumbnailsResponsesAndRejectsWrongKind`,
  `saveWithScreenshotFailureKeepsCheckpointAndReportsError`; `m06` (decode não converte erro
  vazio em nulo) `saveScreenshotAndThumbnailsResponsesRoundTrip`,
  `opSaveWithScreenshotStoresCheckpointAndPng`,
  `saveWithScreenshotWithoutChangesSkipsPngAndReportsNothingChanged`; `m07` (encode sem limite
  de 3 miniaturas) `saveScreenshotAndThumbnailsResponsesRoundTrip`; `m08` (encode não valida
  PNG) o mesmo; `m09` (decode sem teto de thumbnail) o mesmo; `m10` (decode não valida PNG) o
  mesmo; `m11` (split de upload sem teto) `uploadChunksSplitAndCheckLimits`; `m12`
  (`RemoteScreenshot` sem teto de bytes) `rejectsNullOrInvalidOrWrongSizeOrOversizedPng`; `m13`
  (sem checagem 320×180) `rejectsNullOrInvalidOrWrongSizeOrOversizedPng` e, além do previsto,
  `saveWithScreenshotFailureKeepsCheckpointAndReportsError` e
  `opThumbnailsSkipsInvalidOrOversizedStoredFiles`; `m14` (assembler sem teto de chunk)
  `rejectsMalformedChunksAndClearsPendingUpload` e, além do previsto,
  `boundsPendingUploadsEvictsOldestAndSupportsCancelAndClear` (caso novo de chunk grande com
  mapa cheio); `m15` (assembler sem checagem de duplicado)
  `rejectsMalformedChunksAndClearsPendingUpload`; `m16` (sem evicção do mais antigo)
  `boundsPendingUploadsEvictsOldestAndSupportsCancelAndClear`; `m17` (expiração com `>` em vez
  de `>=`) `pendingUploadsExpireAfterIdleTimeout`; `m18` (valida/grava screenshot mesmo sem hash)
  `saveWithScreenshotWithoutChangesSkipsPngAndReportsNothingChanged`; `m19` (não grava o
  screenshot) `opSaveWithScreenshotStoresCheckpointAndPng` e, além do previsto,
  `opThumbnailsReturnsStoredPngsInRequestedOrderAndSkipsUnknownHashes`,
  `opThumbnailsSkipsInvalidOrOversizedStoredFiles`,
  `saveWithScreenshotWithoutChangesSkipsPngAndReportsNothingChanged`; `m20` (allowlist de
  `screenshotErrorMessage` vira qualquer mensagem)
  `screenshotErrorMessageKeepsValidationTextAndHidesPaths`; `m21` (sem limite de 3 tokens em
  `THUMBNAILS`) `opThumbnailsReturnsStoredPngsInRequestedOrderAndSkipsUnknownHashes`; `m22`
  (sem regex de hash) o mesmo; `m23` (sem validar PNG ao montar thumbnails)
  `opThumbnailsSkipsInvalidOrOversizedStoredFiles`; `m24` (`SAVE_SCREENSHOT` com timeout de
  LIST) `saveScreenshotAndThumbnailsDeliverAndHaveExpectedTimeouts`; `m25` (`THUMBNAILS` sem
  timeout de LIST) o mesmo; `m26` (`screenshotFailed(String)` sem ponto final)
  `screenshotFailedStringUsesMessageAndCleansFormatting`; `m27` (`readScreenshots` sem validar
  limite) `readScreenshotsEnforcesReducedLimitAndValidatesIt`; `m28` (teto de leitura comparado
  com 32 MiB) o mesmo; `m29` (`FEATURES` só com thumbnails)
  `capabilityReportsAllowedAndFeaturesWithoutSideEffects`; `m30` (`FEATURE_THUMBNAILS` = 3) o
  mesmo. Não mutados: `RemoteUploadPayload`, `CheckpointServer.onRemoteUpload`/`sendUploadError`
  e `UPLOADS.clear()`, `RemoteCheckpointClient`, `RemoteSaveCheckpointScreen` (inclusive
  `handleSaveResult`), `CheckpointTimelineScreen`, `CheckpointScreenshotCapture.prepareRemoteScreenshot`
  e `CheckpointNetwork` (fiação Fabric/UI sem JUnit; só compilação/CI e leitura);
  `CheckpointStore.readScreenshots(hashes, max)` chamado com o teto default no serviço mudaria
  só a memória, não a saída (o teto em si é provado no `CheckpointStoreTest`).
- **Não verificado**: nada do fluxo 4b-4b em jogo (P-10): checkbox/captura/recorte/upload em
  chunks, mensagens, miniaturas (carregar/trocar página/timeline/cancelar), disconnect no meio
  do upload, cliente/servidor em versões mistas, upload real em rede lenta; protocolo/serviço/
  `RemoteUploadAssembler`/`RemoteScreenshot`/registry/store/textos têm JUnit; payload/telas/
  fiação Fabric só compilação/CI e leitura.
- **Fica**: P-10 e P-06/P-12/P-13/P-14/P-15 (testes manuais Prism/Crafty), P-18, P-16/P-17,
  P-07. Produto da vez (anchor): nada.

### 2026-12-31 — Sessão 21 (checkpoint Fatia 4b-3: Rename/Delete remotos no servidor dedicado)

- **Pedido**: na abertura o dono escolheu a Fatia 4b-3 ("segue a recomendação") e aprovou o
  plano e a opção A ("Aprovar e implementar (Recomendada)"): `RENAME` com duas strings tipadas
  (id `tN` + nome) e `DELETE` com payload estruturado `deletedCount`/`emptied`, executando na
  hora (refs/metadado, sem pendente/restart), reusando textos locais. Depois, com os achados das
  revisões, escolheu proteger o Delete contra lista velha com topo esperado e o texto novo
  `The checkpoint list changed. Reopen Checkpoints and try again.`.
- **Decisão (ADR 0004/0009, Fatia 4b-3)**: na tela remota (**Checkpoints**), a `Main` com
  checkpoint selecionado ganha **Delete commits** (cascata e confirmação iguais às do local) e as
  laterais ganham **Rename** (`RenameTimelineScreen` em modo remoto, validação do nome no
  cliente e no servidor, sucesso volta à aba renomeada). Protocolo `VERSION=1`, kinds novos
  `RENAME=5` (id+nome) e `DELETE=6` (hash + `mainTopHash` visto no LIST); kinds 1–4 intactos.
  Servidor: permissão `COMMANDS_GAMEMASTER` antes de qualquer efeito (`NEED_CHEATS`); integrado/
  LAN ignorado; malformado ignorado; RENAME valida id canônico de lateral (`TIMELINE_NOT_FOUND`),
  `validateTimelineName` e duplicado (mensagem do store limpa/truncada em 180, `§`→`section
  sign`); DELETE exige o topo atual da Main igual ao `mainTopHash` recebido (senão
  `LIST_CHANGED` = texto aprovado, sem apagar nada), valida hash canônico da Main
  (`CHECKPOINT_NOT_FOUND`), chama `deleteCheckpoint` e relê para `emptied` (falha loga e mantém
  `false`); erro de store/servidor loga stack e devolve `unknown error`. RENAME/DELETE com
  timeout de 30 s no registry; durante a espera a tela fica ocupada sem cancelar. Limites
  documentados: handlers remotos serializados na thread do servidor, checagem de topo e delete
  são duas chamadas ao store (não atômicas numa só); sem rate limit para op (`git` síncrono na
  thread do servidor); Delete do alvo de um Go back armado faz o restore falhar a cada stop até o
  admin remover o pendente; Go back remoto em repo SHA-256 segue limitado a hash de 40 hex
  (`PendingRestore`). `CheckpointStore.resolve` passou a testar hash completo de 64 hex antes do
  nome (repo SHA-256); helper `duplicateTimelineNameMessage` único para store/servidor. Fora da
  fatia: miniaturas/screenshot remotos e esconder o botão de não-op.
- **Feito**: `RemoteProtocol.java` (`Kind.RENAME/DELETE`, `Request.secondArgument`,
  `Response.deletedCount/emptied`, `renamed/deleted`, encode/decode), `RemoteCheckpointService.java`
  (`LIST_CHANGED`, `handleRename`, `handleDelete`, `validationError`), `RemoteRequestRegistry.java`
  (timeout), `RemoteCheckpointClient.java` (`rename`/`delete`), `CheckpointTimelineScreen.java`
  (botões/confirmação/delete remotos, construtor remoto com timelineId, guarda de canSwitch),
  `RenameTimelineScreen.java` (modo remoto, cancelamento em `removed()`), `CheckpointStore.java`
  (`resolve` 64 hex package-private + `duplicateTimelineNameMessage`), testes novos/ajustados em
  `RemoteProtocolTest`, `RemoteRequestRegistryTest`, `RemoteCheckpointServiceTest` e
  `CheckpointStoreTest`; `README.md`, `SPEC.md`, `OVERVIEW.md`, `INDEX.md`, `PENDING.md`
  (P-10/P-18), ADR 0004/0009 e esta entrada; PR #262.
- **Testes/CI**: rodada vermelha em `15c447d` (esqueleto compilável + testes): `Pack`
  52892168842 falhou com 211 testes e 14 falhas por asserção (13 novos/alterados que falharam:
  `RemoteProtocolTest` 2 novos + `responseDecodeRejectsMalformedOrOversizedData` ajustado porque
  kind 5 agora é RENAME; `RemoteRequestRegistryTest` 2; `RemoteCheckpointServiceTest` 8 novos +
  `malformedActionRequestsAreIgnored` estendido; 3 novos passaram de primeira: recusa de kind
  errado no registry, não-op negado e integrado ignorado). Implementação em `c5ff42b` caiu em
  1 teste (`opDeleteReportsExactRemovedCountsAndEmptiedFlag`, contagem esperada errada do teste:
  cascata errada e falta de 3º checkpoint); `69768a6` caiu no mesmo teste (faltava checkpoint
  mais antigo para `emptied=false` com 2 removidos); `0c882b0` verde no `Pack` 52892786653 e
  `CI Private Files` 52892786682 (211 testes). `bc0452c` (docs) verde (`Pack` 52893078084,
  `CI Private Files` 52893078074). Delta das revisões `d99241f`/`6f55226`/`f18beda` verde
  (`Pack` 52895020987, `CI Private Files` 52895020996); reforço de testes/docs `2194832` e
  `a18e3ff` verde (`Pack` 52895856781, `CI Private Files` 52895856748). No tip são 215 testes
  do `checkpoint` (211 + 4 acrescentados depois: `resolve` 64 hex, topo velho, `mainTopHash` do
  LIST→DELETE/Main vazia, duplicado com truncamento em 180/reforço de caixa alta; os testes que
  mudaram depois da rodada vermelha não tiveram rodada vermelha própria — cobertura pelas
  mutações).
- **Revisões**: `adversarial-reviewer` e `security-auditor` em 2 rodadas (inicial
  `7b5b6ba..bc0452c` e delta `bc0452c..f18beda`), relatórios literais em
  `/tmp/opencode/oficina-fatia4b3/relatorio-{adversarial,security}.md` e
  `-delta.md`. Sem achados críticos; nenhum importante de segurança. Aplicados: I-2 (topo
  esperado no DELETE + `LIST_CHANGED`, decisão do dono, com testes de topo velho/vazio e Main
  vazia); S-1/S-5 (`resolve` 64 hex + teste); S-4 (`duplicateTimelineNameMessage`); S-6 (teste
  de `encodeResponse` com `deletedCount=0`); S-7/SD-2/SD-4/SD-6/SD-7 (textos do ADR 0004/0009 e
  README, pendente preso ao deletar alvo de Go back, Go back limitado a 40 hex em SHA-256); S-2
  do security (predicado `toLowerCase` × `equalsIgnoreCase` do store) ficou como P-18
  (pré-existente, fluxos remotos usam id/hash); D-1/SD-6 (checagem de topo + delete não é uma
  operação atômica única no store) ficou documentado como limite (handlers remotos na thread do
  servidor). Mudança minha, fora do plano, reversível (só reduz risco; custo: um método
  público estático de mensagem e `resolve` package-private + teste): `resolve` 64 hex e helper
  `duplicateTimelineNameMessage`.
- **Mutações**: 20 PRs rascunho #263–#282 (`mut/21-m01`..`m20`, base `a18e3ff`), gerados por
  `/tmp/opencode/oficina-fatia4b3/gerar_mut.py` (previsão `previsao.txt`), todos fechados por
  `fechar-mutacoes.sh`; nenhum sobrevivente, todos com 215 testes e queda em testes previstos
  (nomes lidos com `gh run view --log`, pois o `ci-falhas.sh` não lê o `FAILED` do Gradle):
  `m01`/`m02` (guardas de 2ª string em `encodeRequest`) `renameAndDeleteRequestsRoundTripWithNewKinds`;
  `m03`/`m04`/`m05` (guardas `count<1` em `deleted`/encode/decode) `renameAndDeleteResponsesRoundTrip`;
  `m06` (encode de `emptied` sempre 0) `renameAndDeleteResponsesRoundTrip`,
  `deliversActionResultsForRenameAndDelete`, `opDeleteTruncates...`,
  `opDeleteReportsExact...`, `opDeleteAcceptsMainTop...`; `m07` (timeout de RENAME/DELETE no de
  SAVE) `renameAndDeleteRequestsExpireLikeListRequests`; `m08` (`resolve` só 40 hex)
  `resolvePrefersFull64HexHashOverCheckpointNamedLikeHash`; `m09` (mensagem de duplicado com
  aspas simples) `opRenameNormalizes...` e `opRenameTruncatesLongDuplicateMessage`; `m10`
  (aceita Main no alvo de Rename) `opRenameRejectsInvalidOrUnknownTimelineWithoutChanges`;
  `m11` (desliga pré-checagem de duplicado) `opRenameNormalizes...` e
  `opRenameTruncatesLongDuplicateMessage`; `m12` (sem `toLowerCase` no duplicado) os dois
  mesmos (o segundo além do previsto); `m13` (pula `validateTimelineName`)
  `opRenameRejectsInvalidNamesWithStoreMessage`; `m14` (tira `currentTop == null`) e `m15`
  (desliga guarda de topo) `opDeleteRejectsStaleMainTop...` (m15) e
  `opDeleteAcceptsMainTop...`; `m16` (hash por `startsWith`) e `m17` (desliga
  `canonical == null`) `opDeleteRejectsInvalidOrNonMainHashes...`; `m18` (`emptied=false`)
  `opDeleteTruncates...`, `opDeleteReportsExact...`, `opDeleteAcceptsMainTop...`; `m19`
  (`deletedCount` sempre 1) `opDeleteTruncates...` e `opDeleteReportsExact...`; `m20` (sem
  trocar `§` por `section sign`) `invalidNamesAreRejectedBeforeSavingWorldOrCreatingRepo` e
  `opRenameRejectsInvalidNamesWithStoreMessage`. Não mutados: `CheckpointTimelineScreen`,
  `RenameTimelineScreen`, `RemoteCheckpointClient` (sem JUnit; só compilação/CI/leitura); o
  `cleanDisplay`/`truncate` de `validationError` no servidor fica sem prova própria porque o
  `decodeResponse` do cliente já limpa/trunca em 180 (defesa em profundidade; o teste
  `opRenameTruncatesLongDuplicateMessage` fixa o texto final).
- **Não verificado**: nada do fluxo Rename/Delete/Crafty/Prism 26.4.1 (P-10): canal Fabric,
  botões/confirmação/resultado, Rename aplicado e lista atualizada, Delete com topo velho
  (`LIST_CHANGED` aparece com `Could not delete checkpoints: ...` e a tela recarrega), restart
  aplicando pendente, recusa de não-op, cliente/servidor em versões diferentes; telas remotas e
  fiação Fabric só compilação/CI e leitura; protocolo/serviço/registry/store têm JUnit. Não
  medidos: resposta perdida/timeout depois de renomear/excluir, corrida de Rename entre ops,
  repo SHA-256 real, `PendingRestore` com 64 hex (Go back remoto em SHA-256 segue recusado).
- **Fica**: próxima fatia do servidor dedicado = miniaturas/screenshot remotos e esconder o
  botão de não-op; P-10 (teste manual Crafty/Prism), P-06/P-12/P-13/P-14/P-15 (teste manual
  Prism), P-18 (comparação de nome de timeline no store), ideias P-16/P-17. Produto da vez
  (anchor): nada.

### 2026-12-30 — Sessão 20 (checkpoint Fatia 4b-2: Go back/Switch remotos no servidor dedicado)

- **Pedido**: na abertura o dono escolheu a Fatia 4b-2 ("segue a recomendação") e aprovou as
  opções recomendadas ("segue a recomendação"): textos remotos com "the server will apply it
  when it restarts" e resultado "... scheduled. Restart the server to apply it.", e pendente
  existente sobrescrito pelo novo pedido (último vence).
- **Decisão (ADR 0004 Etapa 2 / Fatia 4b-2; ADR 0009)**: na tela remota (**Checkpoints**), a
  `Main` com checkpoint selecionado ganha **Go back to this checkpoint** e as laterais **Switch
  to this timeline**, com confirmação; o servidor só agenda em `config/checkpoint/pending-restore.txt`
  v2 (`version=2` + `action=restore` + `hash=<40 hex>` ou `action=switch` + `timeline=tN`;
  `version=1` continua lido como restore), validando o alvo canônico contra a Main/laterais
  reais (`COMMANDS_GAMEMASTER` em todo pedido; malformado ignorado; alvo inválido devolve
  `Could not find that checkpoint.`/`Could not find that timeline.`; erro de store/servidor
  loga e devolve `unknown error`). O `PendingRestoreApplier` aplica no `SERVER_STOPPED`:
  restore via `restoreCheckpointByHash`, switch via `switchTimeline` (regras do ADR 0009);
  devolve `Applied` (pendente + resultado) para o log por ação; pendente apagado só no sucesso.
  Protocolo `Kind.GO_BACK` (3) e `Kind.SWITCH` (4), resposta com o mesmo kind sem payload
  (`Response.scheduled`), `VERSION` continua 1 (cliente antigo × servidor novo ok; cliente novo
  × servidor antigo estoura timeout de 30 s como LIST); Go back/Switch usam o timeout de 30 s
  do LIST (`SAVE` sem timeout); durante a espera a tela fica ocupada sem cancelar. Cliente:
  `RemoteCheckpointClient.goBack/switchTimeline`; resultado/erro abre nova tela remota com a
  lista recarregada; mensagem de agendamento some ao recarregar/fechar e o pendente some quando
  o servidor para e aplica. Rename/Delete remotos, miniaturas/screenshot remotos e esconder o
  botão de não-op ficam para 4b-3.
- **Feito**: `PendingRestore.java` (Action RESTORE/SWITCH, formato v2 + leitura v1),
  `PendingRestoreApplier.java` (`Applied`, dispatch restore/switch), `RemoteProtocol.java`,
  `RemoteCheckpointService.java` (`pendingFile`, `handleGoBack`/`handleSwitch`),
  `RemoteRequestRegistry.java` (switch explícito de timeout), `CheckpointServer.java` (passa
  `pendingFile`, log por ação), `CheckpointStore.java` (`isValidTimelineId`), `CheckpointText.java`
  (`restoreConfirmRemote`, `switchConfirmRemote`, `restoreScheduled`, `switchScheduled`),
  `client/RemoteCheckpointClient.java` (`goBack`/`switchTimeline`),
  `client/CheckpointTimelineScreen.java` (botões, confirmação, agendamento e resultado
  remotos); testes novos/ajustados em `PendingRestoreTest`, `PendingRestoreApplierTest`,
  `RemoteProtocolTest`, `RemoteRequestRegistryTest`, `RemoteCheckpointServiceTest`,
  `CheckpointServerTest`, `CheckpointTextTest`; ADR 0004/0009, README, SPEC, OVERVIEW, INDEX,
  PENDING (P-10) e esta entrada.
- **Testes/CI**: primeiro push `9957ab5` não compilou (`PendingRestoreApplierTest` sem `throws
  IOException` no helper); corrigido em `48565be`, cuja rodada `Pack` 52875200723 foi a vermelha:
  20 testes falharam por asserção/erro (CheckpointServerTest 2, CheckpointTextTest 1,
  PendingRestoreApplierTest 4, PendingRestoreTest 3, RemoteCheckpointServiceTest 7,
  RemoteProtocolTest 1, RemoteRequestRegistryTest 2; um deles é o `writeOverwrites` existente
  ajustado) e 6 testes novos já passavam no esqueleto (kind novo no round-trip de pedido,
  validação de id de timeline, negação a não-op/integrado, falha de store virando `unknown
  error` e expiração de GO_BACK/SWITCH pelo timeout existente). Depois da implementação, `337face`:
  `Pack` 52875511064 e `CI Private Files` 52875511013 verdes, 190 testes do `checkpoint`
  (165 anteriores + 25 novos; os outros 86 são do `simplebutbetter`). Foram ajustadas depois da
  rodada vermelha (portanto sem rodada vermelha própria; cobertura pelas mutações): a lista de
  checkpoints após Switch em `PendingRestoreApplierTest` e `CheckpointServerTest`
  (`Later, Base`, porque `Base` é ancestral do commit `Later`), a proteção de hash maiúsculo em
  `RemoteCheckpointServiceTest` (hash de git sem letras) e o caso malformado
  `{1,3,0,0,0,1,'t'}` → `{1,3,0,0,0,5,'t'}` (o primeiro era GO_BACK "t" bem-formado e virava
  erro, não pedido malformado). Depois da implementação, `1620890` (correções das revisões):
  `Pack` 52876760100 e `CI Private Files` 52876760098 verdes; `72a5147` (delta2): `Pack`
  52889113930 e `CI Private Files` 52889113931 verdes; `d3516dc` (só testes): `Pack`
  52889499248 e `CI Private Files` 52889499229 verdes; no tip são 196 testes do `checkpoint`
  (190 + 3 de symlink/pai no `1620890`, +1 de servidor symlinkado no `72a5147`, +2 de
  normalização/ancestral no `d3516dc`).
- **Revisões**: `adversarial-reviewer` e `security-auditor` em 3 rodadas: inicial (`27e2e88`),
  delta (`1620890`) e delta2 (`72a5147`); relatórios literais em
  `/tmp/opencode/oficina-fatia4b2/relatorio-{adversarial,security}.md`,
  `-delta.md` e `-delta2.md`. Sem achados críticos/importantes no início; no delta, os dois
  apontaram que a checagem de symlink desde a raiz quebrava servidor em caminho com symlink
  (macOS/NAS). Aplicado em `1620890`: recusa de symlink/não-diretório nos diretórios pais do
  pendente (write/read/delete), mensagens/logs genéricos "pending action"/"pending checkpoint
  action", log do switch sem ambiguidade, aviso do start sobre pendente possivelmente já
  aplicado, limites operacionais no ADR/README/P-10 (parada graciosa, SAVE posterior, replay
  após falha de delete, sem fsync, SHA-256) e teste de não-op preservando pendente existente.
  Aplicado em `72a5147`: checagem restrita a `config/` e `checkpoint/` abaixo do diretório do
  servidor (ancestrais/servidor com symlink permitidos), caminho normalizado usado em todo o
  I/O, limite TOCTOU local no javadoc/ADR, citação "pending action file" no ADR e testes de
  mensagem exata/read/delete com pai não-diretório/servidor symlinkado. Decisão do dono em
  2026-12-30 (opção A, "segue a recomendação"): manter os textos aprovados de
  confirmação/resultado (`when it restarts`/`Restart the server to apply it.`) e registrar os
  limites no ADR/README/P-10. Em `d3516dc`, só testes (normalização com `..`/link, delete e
  ancestral symlinkados, tipo do `config` não vacuamente verdadeiro, mensagem exata nas
  recusas de alvo); delta2 sem achados críticos/importantes.
- **Mutações**: 25 PRs rascunho #237–#261 (`mut/20-m01`..`m25`, base `d3516dc`), gerados por
  script (`/tmp/opencode/oficina-fatia4b2/gerar_mut.py`, previsão `previsao.txt`), todos
  fechados por `fechar-mutacoes.sh`. Todas caíram nos testes previstos (0 sobreviventes; nomes
  lidos por `gh run view --log` porque o `ci-falhas.sh` não reconhece o `FAILED` do Gradle):
  `m01` restore grava `HEADER_V1` → 15 falhas, incluindo a prevista
  `versionTwoRestoreAndSwitchRoundTripWithExactFormat` e os testes que releem restore gravado
  (`PendingRestoreApplierTest` restore/lock/unknown, `CheckpointServerTest.dedicatedServerReadsAndAppliesPending`,
  `PendingRestoreTest` round-trip/overwrite/norm/symlink, `RemoteCheckpointServiceTest`
  `opGoBackSchedules...`/`scheduleGoBackThenSwitch...`/`nonOp...`); `m02` (validação de id de
  switch desligada) `writeRejectsInvalidSwitchTimelineIds`+`readRejectsCorruptOrInvalidContent`;
  `m03` (validação de hash de restore desligada) `writeRejectsInvalidHashes`+`readRejectsCorruptOrInvalidContent`;
  `m04` (leitura v1 desligada) `readAcceptsLegacyVersionOneAndBothVersionTwoActions`; `m05`
  (`lines.length >= 4`) `readRejectsCorruptOrInvalidContent`; `m06` (sem `normalize` no
  write) `writeReadAndDeleteUseTheNormalizedTargetPath`; `m07` (`isUnsafeDirectory` só symlink)
  `writeReadAndDeleteRejectNonDirectoryParentComponent`; `m08`/`m09` (cada uma das duas
  checagens de `config`) `writeAndReadRejectSymlinkedConfigDirectory` + extra
  `writeReadAndDeleteRejectNonDirectoryParentComponent`; `m10` (switch→restore) e `m11` (delete
  só no restore) os 4 previstos (`appliesSwitch...`, `switchAppliedButPendingCleanup...`,
  `dedicatedServerReadsAndAppliesPendingSwitch`, `scheduledSwitchAppliesAtServerStop`); `m12`
  (rótulo Restore/Switch trocado) as duas falhas de cleanup; `m13` (`scheduled` aceita SAVE)
  `scheduledActionResponsesRoundTripWithoutPayload`; `m14` (encode GO_BACK quebrado) os 4
  previstos (`scheduledActionResponsesRoundTripWithoutPayload`, `deliversScheduledActionResultForGoBack`,
  `opGoBackSchedules...`, `scheduleGoBackThenSwitch...`); `m15` (sem `requireEnd` nos kinds
  novos) `responseDecodeRejectsMalformedOrOversizedData`; `m16` (timeout de SWITCH = SAVE)
  `goBackAndSwitchRequestsExpireLikeListRequests`; `m17` (SAVE = timeout de LIST)
  `saveRequestsDoNotExpireByDefaultButListRequestsDo`; `m18` (Go back pega o primeiro commit)
  `opGoBackSchedules...`+`opGoBackRejects...`; `m19` (switch grava restore)
  `opSwitchSchedules...`+`scheduledSwitchAppliesAtServerStop`+`scheduleGoBackThenSwitch...`;
  `m20` (erro de switch vira CHECKPOINT_NOT_FOUND) `opSwitchRejectsInvalidOrUnknownTimelinesWithoutWritingPending`;
  `m21` (erro do store vaza `CheckpointText.error(t)`) `storeFailureOnScheduledActionsBecomesGenericError`;
  `m22`/`m23`/`m24` (sufixo de lateral antiga, variante `sameTop`, truncamento 60 em
  `restoreScheduled`) `remoteConfirmationsAndScheduledResultsUseServerRestartWording`; `m25`
  (`isValidTimelineId` só não-nulo) `writeRejectsInvalidSwitchTimelineIds`+`readRejectsCorruptOrInvalidContent`.
  Não mutados (sem JUnit): `RemoteCheckpointClient.goBack/switchTimeline`,
  `CheckpointTimelineScreen` remota e os logs do `CheckpointServer`.
- **Não verificado**: nada no Crafty/Prism 26.4.1 (P-10): canal Fabric, botões remotos,
  confirmação/agendamento, sobrescrita do pendente, restart aplicando restore/switch no stop e
  mensagens; a tela (`CheckpointTimelineScreen` remota) e a fiação Fabric só têm compilação/CI
  e leitura; protocolo/serviço/applier/pendente/textos têm JUnit. Não medidos: resposta
  perdida/timeout depois de o servidor gravar o pendente, dois ops sobrescrevendo o pendente,
  aplicar restore/switch em mundo grande no stop, e cliente/servidor em versões diferentes no
  jogo real. Cliente/UI remota e logs do `CheckpointServer` não foram cobertos por mutações.

### 2026-12-30 — Sessão 19 (checkpoint Fatia 4b-1: tela remota de lista/Save no servidor dedicado)

- **Pedido**: na abertura o dono escolheu seguir para a Fatia 4b-1 ("bora seguir ent") e aprovou
  as opções recomendadas ("segue a recomendação"): tela remota mínima no menu de pausa em
  servidor dedicado (listar timelines/checkpoints e Save para op, sem screenshot), texto de lista
  grande `The checkpoint list is too large to show here.`, título `Checkpoints — <servidor>`
  (fallback `Server`) e não-op vendo `Could not read checkpoints: You need cheats to use
  Checkpoints.`.
- **Decisão (ADR 0004 Etapa 2 / ADR 0009 Fatia 4b-1)**: protocolo Fabric com
  `checkpoint:remote_request` (C2S, `requestId` + corpo binário versionado `LIST`/`SAVE`) e
  `checkpoint:remote_response` (S2C, `requestId`, chunks de até 4096 B, teto de 1 MiB; pedido
  ≤1 KiB, string ≤2 KiB, listas ≤1024 timelines/8192 checkpoints). Servidor dedicado somente;
  `RemoteCheckpointService` confere `Permissions.COMMANDS_GAMEMASTER` a cada pedido, lê
  `CheckpointStore` de `server.getWorldPath(LevelResource.ROOT)`, salva com
  `server.saveEverything(false,true,true)` + `saveCheckpoint(name)` na thread do servidor;
  integrado/LAN é ignorado; pedido malformado é ignorado; erro do store só loga no servidor e
  vira `unknown error` na resposta. Cliente: `ClientPlayNetworking.canSend` +
  `ServerData.isLan()` controlam o botão do menu de pausa; `CheckpointTimelineScreen` em modo
  remoto reusa abas/layout/estado/textos, sem screenshots, Main só com **Save
  checkpoint**/**Close** e laterais só **Close**; `RemoteSaveCheckpointScreen` valida o nome e
  envia `SAVE`; `RemoteResponseAssembler`/`RemoteRequestRegistry` remontam por `requestId`,
  ignoram resposta antiga, conferem `kind`, têm teto de 8 pendências, timeout de 30 s no
  `LIST` e nenhum no `SAVE`, que tem o botão **Back (the checkpoint is still being saved)** na
  espera; decode rejeita >1 MiB e saneia/trunca strings (`cleanDisplay` antes de `truncate`:
  erro 180, nome/mensagem 200, data/id 64, hash 128); disconnect só seta flag `volatile`
  drenada no tick (`DEFERRED`/`REGISTRY` ficam na thread do cliente), callbacks de encode/envio
  são enfileirados e o `tick` isola exceções. `CheckpointText.saveResult` é compartilhado com o
  fluxo local.
- **Feito**: `remote/RemoteProtocol.java`, `RemoteCheckpointService.java`,
  `RemoteResponseAssembler.java`, `RemoteRequestRegistry.java`, `RemoteRequestPayload.java`,
  `RemoteResponsePayload.java`, `CheckpointNetwork.java` (novos);
  `client/RemoteCheckpointClient.java`, `client/RemoteSaveCheckpointScreen.java` (novos);
  `CheckpointMod.java`, `CheckpointServer.java`, `CheckpointClient.java`,
  `CheckpointTimelineScreen.java`, `CheckpointText.java`, `CheckpointSaveFlow.java`; testes
  `RemoteProtocolTest`, `RemoteCheckpointServiceTest`, `RemoteResponseAssemblerTest`,
  `RemoteRequestRegistryTest` (novos) e caso novo em `CheckpointTextTest`; ADR 0004/0009,
  README (seção Crafty), OVERVIEW, INDEX, PENDING (P-10), SPEC e esta entrada.
- **Testes/CI**: rodada vermelha `6cbc9af` (Pack 52832433870): 154 testes, 20 falharam por
  asserção (os novos de `CheckpointTextTest`, `RemoteProtocolTest`,
  `RemoteCheckpointServiceTest`, `RemoteRequestRegistryTest` e 3 de
  `RemoteResponseAssemblerTest`); `RemoteResponseAssemblerTest.ignoresUnknownRequestsAndSupportsCancelAndClear`
  passou no esqueleto e é provado pelas mutações. `8a6fe8f` (Pack 52832877324 e CI Private Files
  52832877451) verde com a implementação e os registros. Correções de revisão: `da4c8e1` (Pack
  52835396790 vermelho em 2 expectativas de teste), `061d6d7` (52835656544 vermelho em 1),
  `750ef23` (52835892977 vermelho em 1), `0232087` (52836305343/52836305391 verdes), `5a72415`
  e `b78afe0` (52837834063/52837834436 verdes), `ed821af` (cancelado pelo push seguinte) e
  `c862486` (52838713669/52838713625 verdes). Os testes acrescentados depois da rodada
  vermelha (limites 1024/1025, 2048/2049, sanitização, kind, timeout/expire/cap/reentrância,
  erros genéricos, `section sign`) não tiveram rodada vermelha própria; a cobertura é pelas
  mutações abaixo. Rodada vermelha/verde final do PR é a de `c862486` (165 testes; a contagem
  final após novos testes de registry foi lida no CI; ver `Mutações`).
- **Revisões**: `adversarial-reviewer` e `security-auditor` em 4 rodadas (inicial `34be20c`,
  delta `0232087`, delta2 `b78afe0`, delta3 `c862486`), relatórios literais em
  `/tmp/opencode/oficina-fatia4b1/relatorio-{adversarial,security}.md` e
  `-delta{,-delta2,-delta3}.md`. Achados aplicados: `RemoteRequestRegistry` com timeout por
  kind (`LIST` 30 s/`SAVE` 0), teto de 8, evicção após inserir com rollback se callback lança,
  `expire` isolando/relançando o primeiro erro, `kind` conferido, callback fora do try; fila
  `DEFERRED` drenada no tick e falha de encode/envio enfileirada; `DISCONNECT` só seta flag
  `volatile` drenada no tick do cliente; `SAVE` ocupado bloqueia Esc/Cancel e mostra Back
  (texto do `WaitingScreen`), timeout de `LIST` 30 s; `RemoteCheckpointService` loga erro só no
  servidor e responde `unknown error`, troca `§` por `section sign` na validação, sanitiza
  `mainTopHash` lateral; `RemoteProtocol.decodeResponse` rejeita >1 MiB e sanitiza/trunca
  strings (ordem `cleanDisplay` antes de `truncate`); `RemoteSaveCheckpointScreen` preserva o
  nome digitado; testes de limites/bordas/sanitização/registry. Delta3 sem achados
  críticos/importantes/baixos; sugestões não aplicadas foram registradas como limites no ADR
  0004 (`clearRequested` como `volatile boolean`, mensagem do callback de evicção, fila/telas
  sem JUnit, timeout de 30 s desde o begin, Back sem reload). Rate limit de op segue adiado e
  documentado.
- **Mutações**: 28 PRs rascunho #208–#235 (`mut/19-m01`..`m28`, base `c862486`), gerados por
  script (`/tmp/opencode/oficina-fatia4b1/gerar_mut.py`, previsão `previsao.txt`), todos
  fechados por `fechar-mutacoes.sh`. Todas caíram nos testes previstos, salvo `m12` que derrubou
  também `evictionCallbackExceptionRollsBackNewRequestAndPropagates` além dos dois previstos
  (`evictsOldestPendingWhenPendingCapIsReachedAndIgnoresItsLateChunks`,
  `evictionCallbackCanStartAnotherRequestWithoutExceedingCap`): `m01`–`m02`
  `requestRoundTripsAndRejectsMalformedData`; `m03` `encodeEnforcesTimelineAndStringLimits`;
  `m04`–`m05` `responseSizeLimitAndChunkSplit`; `m06`
  `responseDecodeRejectsMalformedOrOversizedData`; `m07`–`m08`
  `responseDecodeSanitizesLongAndFormattedStrings`; `m09`
  `rejectsResponseWhoseKindDiffersFromRequest`; `m10`
  `callbackExceptionIsNotSwallowedAndPendingIsAlreadyGone`; `m11` (3)
  `expiresTimedOutRequestsOnTickAndIgnoresLateChunks` +
  `negativeNanoTimeClockStillExpiresListRequests` +
  `expireProcessesEveryExpiredCallbackEvenIfOneThrows`; `m13`
  `evictionCallbackExceptionRollsBackNewRequestAndPropagates`; `m14`
  `expireProcessesEveryExpiredCallbackEvenIfOneThrows`; `m15`
  `saveRequestsDoNotExpireByDefaultButListRequestsDo`; `m16`
  `negativeNanoTimeClockStillExpiresListRequests`; `m17`
  `failCancelAndClearReleasePendingCallbacks`; `m18`
  `integratedServerRequestIsIgnoredWithoutTouchingWorld`; `m19`
  `nonOpListAndSaveAreDeniedWithoutSideEffects`; `m20`
  `listReturnsTimelinesCheckpointsAndMainTopForOp`; `m21`–`m22` (2)
  `malformedRequestIsIgnoredAndStoreFailureBecomesErrorResponse` +
  `opSaveSavesWorldThenCommitsAndSecondSaveReportsNoChange`; `m23`/`m24`/`m25` (1 cada)
  `malformedRequestIsIgnoredAndStoreFailureBecomesErrorResponse`/
  `oversizedListResponseBecomesFriendlyError`/
  `invalidNamesAreRejectedBeforeSavingWorldOrCreatingRepo`; `m26` (2)
  `saveResultShowsSavedHashOrUnchangedMessage` +
  `finishSaveWithoutChangesDoesNotStoreScreenshot`; `m27`–`m28`
  `rejectsMalformedChunkHeadersAndDropsRequest`. Nenhum sobrevivente.
- **Não verificado**: nada no Crafty/Prism 26.4.1 (P-10): canal Fabric no servidor dedicado,
  botão do menu de pausa, tela remota/abas/paginação, Save remoto/mensagens, Back durante Save,
  recusa de não-op, cliente sem mod/servidor sem mod, LAN, payload grande/rede lenta, vários ops
  simultâneos; fiação Fabric/Minecraft, `DEFERRED`/`clearRequested`, `RemoteSaveCheckpointScreen`
  e botões só por compilação/CI e leitura do jar; sugestões não aplicadas e limites completos
  no ADR 0004.

### 2026-12-30 — Sessão 18 (checkpoint Fatia 4a: voltar/trocar in-world no singleplayer)

- **Pedido**: na abertura o dono escolheu a Fatia 4a do ADR 0009 ("segue a recomendação") e
  depois aprovou as opções recomendadas ("segue a recomendação"): reabrir o mundo
  automaticamente com o resultado no chat (A) e os textos in-world recomendados (A).
- **Decisão (ADR 0009, Fatia 4a)**: `TimelineUiState.canGoBack/canSwitch` não dependem mais de
  `worldClosed`; no menu de pausa do singleplayer **Go back to this checkpoint** e **Switch to
  this timeline** confirmam avisando que o jogo vai sair do mundo, aplicar e reabrir. O fluxo
  chama `Minecraft.disconnectFromWorld(ClientLevel.DEFAULT_QUIT_MESSAGE)` (salvar e sair
  vanilla, que bloqueia até o `IntegratedServer` encerrar e soltar `session.lock`), mostra
  `TimelineActionScreen.waiting` sem Esc/botões e roda `restoreCheckpoint`/`switchTimeline` na
  thread virtual. Em sucesso arma `JoinNotice` e reabre o mundo com
  `createWorldOpenFlows().openWorld(<pasta>, onFail = voltar ao título e limpar o aviso)`; o
  resultado aparece no chat uma vez ao entrar (`ClientTickEvents.END_CLIENT_TICK` +
  `LocalPlayer.sendSystemMessage`), e o aviso é descartado se outro mundo carregar ou se uma
  `TitleScreen` inicializar depois (inclusive falha de `createWorldAccess` que volta ao título
  sem chamar `onFail`). Em erro do store depois de sair (rollback feito), a tela de erro no
  título mostra a mensagem vermelha com **Open world** e **Back to title**; falha de
  `disconnect` antes de o servidor zerar mantém a timeline com o mundo aberto; teardown parcial
  (`singleplayerServer` nulo mas `disconnectFromWorld` não retornou) mostra a tela de erro só
  com **Back to title** (mundo não garantidamente fechado). `worldClosed=true` (tela de mundos
  no título) continua como antes. Fora de escopo: servidor dedicado/tela remota (Fatia 4b). O
  botão **Open world** continua na tela mesmo quando o erro de rollback falho do store pede
  para conferir a pasta (o texto vermelho avisa); o erro do store dentro de `client.execute`
  chama `setScreenAndShow` direto (sem o fallback do `showError`, sugestão não aplicada).
- **Feito**: `TimelineUiState.java`, `CheckpointText.java` (`restoreConfirm`, `switchConfirm`
  com `inWorld`, `restoreResult`, `goingBack`, `switchingTo`), `client/JoinNotice.java` (novo),
  `client/TimelineActionScreen.java` (novo: espera sem Esc/botões; erro com **Open world** e
  **Back to title**, ou só **Back to title** quando `worldDir == null`),
  `client/InWorldTimelineFlow.java` (novo: `runAfterLeaving`, `showError` com fallback para
  `TitleScreen`, `openWorld`), `client/CheckpointClient.java` (tick do `JoinNotice` e
  `clearNotice` no `TitleScreen`), `client/CheckpointTimelineScreen.java` (ações in-world e
  remoção da dica "Leave the world..."); testes `TimelineUiStateTest`, `CheckpointTextTest`,
  `client/JoinNoticeTest` (novo); ADR 0009, README, OVERVIEW, INDEX, PENDING (P-06) e SPEC.
- **Testes/CI**: rodada vermelha `b122472` (Pack 52799923291): 133 testes, 7 falharam por
  asserção (`CheckpointTextTest`: `restoreResultAndWaitingMessagesUseTheLimits`,
  `confirmationsAndResultsTruncateLongNamesAndHandleNull`,
  `restoreConfirmMentionsLeavingAndReopeningOnlyInWorld`,
  `switchConfirmInWorldWarnsThatTheWorldLeavesAndReopens`; `TimelineUiStateTest`:
  `actionFlagsFollowViewSelectionAndConfirmation`; `JoinNoticeTest`:
  `returnsTheArmedMessageOnceForTheMatchingWorldOnly`, `normalizesTheWorldPath`). Os outros 2
  testes de `JoinNoticeTest` (`clearsTheMessageWhenADifferentWorldIsJoined`,
  `clearDropsTheArmedMessage`) passaram no esqueleto e são provados pelas mutações. `71e878d`
  (Pack 52800172908) caiu só em `CheckpointTextTest.java:146` (expectativa 60/61 do teste);
  corrigido em `85f5eef` (Pack 52800426542 verde). Revisões/correções em `edc9d45` (Pack
  52802029339 verde) e `46c52f7` (Pack 52802852307 verde). O teste de normalização do `arm`
  foi reforçado em `338c564` (Pack 52804242419 verde). Asserções acrescentadas depois da
  rodada vermelha (borda 60/61 de `restoreResult`, bordas 50/51 de `goingBack`/`switchingTo`,
  `arm` com `.` no `JoinNoticeTest`) não tiveram rodada vermelha própria; a cobertura delas é
  pelas mutações `m12`–`m14` e `m15b`.
- **Revisões**: `adversarial-reviewer` e `security-auditor` em `85f5eef`
  (`/tmp/opencode/oficina-fatia4/relatorio-{adversarial,security}.md`), delta em `edc9d45`
  (`...-delta.md`) e delta2 em `46c52f7` (`...-delta2.md`). Aplicados: tratamento único de
  `disconnectFromWorld`/`runAfterLeaving` com `leftWorld` (não atualiza tela antiga depois de
  sair) e `showError` com fallback para `TitleScreen`; `TimelineActionScreen` com `waiting`
  separado de `worldDir` e ramo só **Back to title** para teardown parcial
  (`error(message, null)`); `clearNotice()` no `TitleScreen` (fecha o aviso atrasado quando
  `openWorld` falha sem `onFail`); textos do ADR/PENDING corrigidos (callback `onFail`,
  cobertura real, limite do **Open world** em rollback falho, limite do `setScreenAndShow`
  direto no erro do store); bordas 50/51 em `CheckpointTextTest`; teste de normalização do
  `arm` em `JoinNoticeTest`. Delta2 limpo (só sugestão residual não aplicada, registrada no
  ADR/SESSIONS).
- **Mutações**: 20 PRs rascunho, gerados por script sobre a base `46c52f7` (m01–m14, m16–m19,
  PRs #187–#200 e #202–#205) e `338c564` (m15b, #206), fechados por `fechar-mutacoes.sh`
  (`/tmp/opencode/oficina-fatia4/previsao.txt`). Todas as 18 primeiras caíram exatamente nos
  testes previstos: `m01`–`m04` `actionFlagsFollowViewSelectionAndConfirmation`; `m05`
  `switchConfirmDependsOnWhetherMainHasCommitsKept` +
  `switchConfirmInWorldWarnsThatTheWorldLeavesAndReopens`; `m06`–`m07`
  `switchConfirmInWorldWarnsThatTheWorldLeavesAndReopens`; `m08`–`m09`
  `restoreConfirmMentionsLeavingAndReopeningOnlyInWorld`; `m10`–`m14`
  `restoreResultAndWaitingMessagesUseTheLimits`; `m16`
  `clearsTheMessageWhenADifferentWorldIsJoined`; `m17` (3)
  `clearDropsTheArmedMessage` + `clearsTheMessageWhenADifferentWorldIsJoined` +
  `returnsTheArmedMessageOnceForTheMatchingWorldOnly`; `m18`–`m19`
  `returnsTheArmedMessageOnceForTheMatchingWorldOnly`. `m15` (#201, Pack 52803731498) sobreviveu
  porque `normalizesTheWorldPath` só exercia o `takeFor`; o teste foi reforçado em `338c564` e
  `m15b` (#206, Pack 52804636425) derrubou `normalizesTheWorldPath`. Nenhuma outra falha
  inesperada nos logs.
- **Não verificado**: nada do fluxo in-world no Prism 26.4.1 (sair, aplicar, reabrir,
  mensagem no chat, telas de espera/erro, botões e Esc; P-06); `TimelineActionScreen` e a
  fiação (`disconnectFromWorld`, `createWorldOpenFlows`, evento de tick do Fabric API,
  `LocalPlayer.sendSystemMessage`, eventos de tela) só por compilação/CI e leitura do
  bytecode/API 26.4.1/Fabric API 0.170.1+26.4.1; corrida real de `session.lock` entre dois
  processos e Windows não medidos; queda do processo durante a thread virtual não medida
  (limite pré-existente).

### 2026-12-30 — Sessão 17 (checkpoint Fatia 3: screenshot opcional no Save e miniatura na timeline)

- **Pedido**: na abertura o dono escolheu a Fatia 3 do ADR 0009 ("segue a recomendação") e
  aprovou o plano recomendado ("gostei das suas recomendações"): captura automática do mundo
  sem UI no Save (checkbox "Take screenshot" **marcada por padrão** com o mundo aberto,
  escondida com o mundo fechado), PNG em `.git/checkpoint-meta/screenshots/<hash>.png` fora do
  commit, miniatura 32×18 no cartão e os textos "Take screenshot" / `Checkpoint saved, but the
  screenshot could not be saved: <erro>.`.
- **Decisão (ADR 0009, Fatia 3)**: `SaveCheckpointScreen` ganha a checkbox (só `!worldClosed`;
  Save sem mudanças continua devolvendo `Nothing changed since the last checkpoint.` e descarta
  o PNG; falha de captura/gravação mantém o checkpoint salvo); `GameRendererMixin` (client-only,
  `checkpoint.mixins.json`) injeta antes de `GuiRenderer.render()` e
  `CheckpointScreenshotCapture` usa `Screenshot.takeScreenshot(mainRenderTarget)` + encode PNG
  em thread virtual temporário, com timeout de 100 ticks (`ScreenshotCaptureState` puro),
  cancelamento e `captureGeneration` para ignorar callback de tentativa antiga; o PNG não
  altera o commit/hash (fica em `.git/checkpoint-meta/screenshots`, um por hash). O
  `CheckpointStore` valida hash 40/64 hex minúsculo, assinatura PNG, IHDR (comprimento 13, CRC,
  bit depth/color type, compressão/filtro/interlace, dimensões <=16 384 e <=16 777 216 pixels),
  tamanho <=32 MiB e IEND; recusa symlink (via `rejectSymlinksUnder` do `.git`) e
  diretório/FIFO (`!isRegularFile(NOFOLLOW)`); grava com temporário + `ATOMIC_MOVE` (fallback).
  `readScreenshots` valida o repo uma vez e devolve `ScreenshotBatch(screenshots, errors)` com
  erro isolado por hash; `readScreenshot` é estrito. A timeline lê o lote na thread virtual,
  confere token antes do lote e antes de cada decode (token `volatile`), decodifica/corta
  (`ScreenshotGeometry.centerCrop`) e reduz para 32×18 na thread virtual, registra a textura na
  thread de render com `TextureResources.from2dImage` + `ExternalTextureProvider` +
  `TextureManager.registerProvider` e desenha com `GuiPipeline.TEXTURED`; `releaseScreenshotTextures`
  faz `TextureManager.release(id)` e depois `TextureResources.close()` (porque
  `ExternalTextureProvider.releaseTexture` é no-op); `TimelineLayout.fitsThumbnail` só mostra a
  miniatura quando há 20 px de texto ao lado (>=140 de largura); falha de carregamento repõe o
  estado e libera texturas. `CheckpointSaveFlow.finishSave` (novo, no core) concentra as regras
  de resultado testadas com git real. `CheckpointText.screenshotFailed` não duplica ponto. PNGs
  órfãos após excluir commits não são apagados nesta fatia (P-07); TOCTOU de troca concorrente
  de `checkpoint-meta`/`screenshots` por outro processo local fica como limite documentado no
  ADR (mesmo modelo dos metadados de timeline).
- **Feito**: `CheckpointStore.java`, `CheckpointSaveFlow.java` (novo), `CheckpointText.java`,
  `ScreenshotCaptureState.java` (novo), `client/CheckpointScreenshotCapture.java` (novo),
  `client/mixin/GameRendererMixin.java` (novo), `checkpoint.mixins.json` (novo),
  `fabric.mod.json` (mixins), `client/SaveCheckpointScreen.java`,
  `client/CheckpointTimelineScreen.java`, `client/ScreenshotGeometry.java` (novo),
  `client/TimelineLayout.java`; testes novos/atualizados (`CheckpointStoreTest`,
  `CheckpointSaveFlowTest`, `CheckpointTextTest`, `ScreenshotCaptureStateTest`,
  `ScreenshotGeometryTest`, `TimelineLayoutTest`); ADR 0009, README, OVERVIEW, INDEX e
  PENDING (P-06/P-07).
- **Testes/CI**: rodada vermelha `bff9be7` (Pack 52777950237): 117 testes, 10 falharam por
  asserção (os 10 testes novos de esqueleto: store x4, texto, geometria x4, layout). `a0abd8f`
  (Pack 52778625459) caiu só na compilação (`RenderPipelines`/`DynamicTexture` não existem na
  26.4 — trocados por `GuiPipeline.TEXTURED`/`TextureResources.from2dImage` em `7372d22`);
  `7372d22` (Pack 52779004020), `0d0f452` (Pack 52782377142), `959e05f` (Pack 52784613315) e
  `e57cabc` (Pack 52785707818; 126 testes) verdes. `ci-falhas.sh` não lê o Gradle/JUnit; nomes
  lidos no log do run. Testes acrescentados depois da rodada vermelha
  (`CheckpointSaveFlowTest`, `ScreenshotCaptureStateTest`, casos novos de IHDR/IEND/limites)
  não tiveram rodada vermelha própria; a cobertura deles é provada pelas mutações abaixo.
- **Revisões**: `adversarial-reviewer` em `308b776`
  (`/tmp/opencode/oficina-fatia3/relatorio-adversarial.md`): achou textura GPU nunca fechada
  (`TextureManager.release` é no-op para `ExternalTextureProvider`), teste de symlink passando
  pela guarda genérica, ausência de teste do `finishSave` extraído e falta da Sessão 17; mais
  sugestões (ADR "desmarcada" vs escondida, ponto duplo, validação por checkpoint, timeout sem
  teste, largura estreita). `security-auditor` (`relatorio-security.md`): médio M1 (PNG validado
  só por 8 bytes e decode na thread de render), baixos B1 (TOCTOU documentado) e B2 (decode
  pesado na render thread), sugestões S1–S3. Aplicados em `0d0f452` (IHDR/dimensões/IEND,
  decode na thread virtual, `CheckpointSaveFlow` + testes, close de `TextureResources`,
  timeout, `fitsThumbnail`, textos/ADR) e no delta seguinte `6b6b937`/`959e05f` (lote com
  `ScreenshotBatch` e erro por hash, reset de estado em falha, token antes do lote, limite de
  pixels em 16 777 216 com testes de borda, timeout testável
  `ScreenshotCaptureState`, `releaseScreenshotTextures` fecha recurso mesmo sem `minecraft`,
  constantes de layout). Deltas: `relatorio-security-delta.md` (achado baixo de estado preso
  após erro no lote), `relatorio-adversarial-delta.md` (repetiu o achado e cobrou testes de
  IEND/limites), `relatorio-security-delta2.md` (achado baixo de callback tardio após retry →
  `captureGeneration` em `4ae42bd`), `relatorio-adversarial-delta2.md` (constante de timeout
  sem oráculo, ordem do lote, constantes de layout → `e57cabc`), `relatorio-security-delta3.md`
  e `relatorio-adversarial-delta3.md` limpos em `e57cabc`.
- **Mutações**: 17 PRs rascunho #169–#185 (`mut/17-m01`..`mut/17-m17`, base `e57cabc`, uma
  chamada de `mutacao-patch.sh` cada; previsão em `/tmp/opencode/oficina-fatia3/previsao.txt`;
  fechadas por `fechar-mutacoes.sh`). Todas derrubaram exatamente os testes previstos:
  `m01`–`m04` `pngValidationRequiresHeaderCrcDimensionsAndIend`; `m05`
  `readScreenshotsIsolatesInvalidFilesInTheBatch`; `m06`
  `saveScreenshotRejectsInvalidHashAndInvalidPng`; `m07` (2)
  `saveScreenshotRejectsInvalidHashAndInvalidPng` + `pngValidationRequiresHeaderCrcDimensionsAndIend`;
  `m08`–`m10` os três testes de `CheckpointSaveFlowTest`; `m11` (3)
  `CheckpointTextTest.screenshotFailureMessageUsesFirstLineAndHandlesNull` +
  `CheckpointSaveFlowTest.finishSaveKeepsCheckpointWhenCaptureFailsOrTimesOut` +
  `...ScreenshotCannotBeStored`; `m12` (3) os testes `wider`/`taller`/`odd` de
  `ScreenshotGeometryTest`; `m13`/`m14` `thumbnailFitsInsideCardAndShortensTextArea`; `m15`/`m16`
  `timesOutOnTheExactHundredthTick`; `m17` `beginRestartsTheCountdown`. Nenhum sobrevivente.
- **Não verificado**: nada da captura/miniatura/checkbox/timeout/liberação GPU no Prism 26.4.1
  (P-06); o mixin `GameRenderer.render()V → GuiRenderer.render()V`, `Screenshot.takeScreenshot`,
  `NativeImage.read`/`resizeSubRectTo` e `TextureManager` só têm compilação/CI e leitura do
  bytecode 26.4.1 (o `Screenshot`/`TextureResources` foi conferido pelo revisor no
  `client-26.4.1.jar`); `captureGeneration`/timeout só por leitura (a classe pura
  `ScreenshotCaptureState` tem JUnit); teto de 16 777 216 pixels aceita 4K/5K e recusa 6K/8K
  (o checkpoint salva com aviso; limite não perguntado ao dono); PNGs órfãos/limpeza e tamanho
  do `.git` (P-07); TOCTOU de diretório e Windows não medidos; PNGs com IDAT malicioso não
  foram exercitados no decoder.

### 2026-12-30 — Sessão 16 (checkpoint Fatia 2: tela multiverso com abas, Rename, Switch e Delete commits)

- **Pedido**: o dono escolheu a Fatia 2 do ADR 0009 na abertura de sessão ("segue a recomendação")
  e respondeu ao plano: listar os commits da timeline lateral em leitura (novo
  `listCheckpoints(timelineIdOrName)`), liberar renomear e excluir commits também com o mundo
  aberto (ESC), e aprovar os textos novos em inglês.
- **Decisão (ADR 0009, seção Fatia 2)**: `CheckpointTimelineScreen` repaginada com abas no topo
  (`Main` + laterais, 4 por página com `<`/`>`), 3 checkpoints por página, `Current` na `Main`
  com borda verde (`CARD_BORDER_CURRENT`), commits da lateral em leitura, `Rename` por
  `RenameTimelineScreen`, `Switch to this timeline` (só com mundo fechado; consome a lateral,
  guarda o topo da Main como lateral nova se houver commits, e o texto trata o caso de a lateral
  já estar no topo da Main), `Delete commits` em cascata com confirmação (funciona com mundo
  aberto; arquivos do disco não mudam e esvaziar deixa o próximo Save criar a raiz). Estado de
  seleção/página/confirmação em `TimelineUiState` puro; confirmações num painel sobre os cartões
  com botões em faixa própria (`height - 52`, separada da linha de ação em `height - 28`) para
  duplo clique não confirmar a ação; Esc cancela a confirmação pendente; textos quebrados por
  `CheckpointText.wrap` (sem `fitTwoLines`). Validação de nomes (fora do plano aprovado, achado
  do security-auditor): `validateName`/`validateTimelineName` rejeitam `§` e `Character.FORMAT`
  (nomes antigos com esses caracteres no metadado falham fechado) e
  `CheckpointText.cleanDisplay` limpa `§`/`Cf` dos assuntos de commits já existentes na leitura.
- **Feito**: `CheckpointStore.java` (`listCheckpoints(timelineIdOrName)`, `hasFormattingCharacter`,
  `parseCheckpointLog` com `cleanDisplay`), `CheckpointText.java` (`wrap`, `cleanDisplay`,
  `deleteConfirm`, `deleteResult`, `switchConfirm` com `sameTop`, `switchResult`, `renameResult`),
  `client/TimelineLayout.java` (PER_PAGE 3, `ROW_START` 84, barra/abas e offsets dos botões),
  `client/TimelineUiState.java` novo, `client/CheckpointColors.java` (`CARD_BORDER_CURRENT`),
  `client/CheckpointTimelineScreen.java` (repaginada), `client/RenameTimelineScreen.java` novo;
  testes JUnit novos/atualizados (`CheckpointTimelineTest`, `CheckpointStoreTest`,
  `CheckpointTextTest`, `TimelineLayoutTest`, `TimelineUiStateTest`, `CheckpointColorsTest`);
  README, ADR 0009, OVERVIEW, INDEX, PENDING (P-06).
- **Testes/CI**: rodada vermelha `a12d488` (Pack 52767945388 / `mods (checkpoint)`): 100 testes
  rodaram, 25 falharam por asserção no esqueleto compilando (`startsOnMainWithNothingSelected`
  passou já no esqueleto, fixa só o estado inicial). `9e7cbf5`: Pack 52768188070 / CI Private
  Files 52768187939 (verdes, 100 testes). `22a65e8`: 52768567826 / 52768567813 (verdes).
  `888bc2f`: Pack 52770739491 caiu só em `wrapBreaksWordsAndSplitsWordsWiderThanTheLine` (o
  teste esperava duas linhas para `"a\nb"`, e `wrap` normaliza para `"a b"`; 105 testes, defeito
  do teste corrigido em `8e7f607`); `8e7f607`: 52770994859 / 52770994894 (verdes).
  `89ed303`: Pack 52772145716 caiu só em
  `listCheckpointsSanitizesFormattingCharactersFromLegacySubjects` (faltava o commit "A" na
  expectativa do histórico; 107 testes, defeito do teste corrigido em `35848d4`); `35848d4`:
  Pack 52772394831 / CI Private Files 52772394809 (verdes, 107 testes). O `ci-falhas.sh` não lê o
  Gradle/JUnit; nomes lidos com `gh run view --log | grep FAILED`.
- **Revisões**: `adversarial-reviewer` em `22a65e8` (`/tmp/opencode/oficina-fatia2/relatorio-adversarial.md`):
  1 crítico (duplo clique confirmava restore/switch/delete porque os botões de confirmação
  ocupavam a mesma faixa dos de ação), 5 importantes (parent do Rename encadeava tela velha;
  página de abas não revelava a timeline após Rename/fallback; textos de confirmação/dica
  truncados em 427x240; dica da lateral mandava para a tela inicial estando nela; lacunas de
  testes), sugestões (beginConfirm na lateral, SESSIONS, canSave/dotGit, delete com lista velha,
  message persistindo/Esc, docs). `security-auditor` (`relatorio-security.md`): 2 baixos (`§`/bidi
  aceitos em nomes; Switch prometendo lateral nova com a lateral no mesmo commit da Main) e 1
  sugestão (`beginConfirm` fora da Main). Aplicados em `888bc2f`/`8e7f607` (exceto sugestões
  cosméticas: `cleanDisplay` remove o `§` mas mantém o caractere de código legado, ex. "§aCasa" →
  "aCasa"; concorrência entre processos já documentada). Deltas 1 e 2 dos dois: primeiro delta do
  security achou loop infinito do `wrap` com code point astral maior que `maxWidth` e assuntos
  antigos com `§`/`Cf` crus (corrigidos em `89ed303`/`35848d4` junto do S4 do adversarial:
  releitura pós-delete em try próprio); delta 2 dos dois limpo
  (`relatorio-adversarial-delta2.md`/`relatorio-security-delta2.md`).
- **Mutações**: 17 PRs rascunho #151–#167 (`mut/16-m01`..`mut/16-m17`, base `35848d4`, uma
  chamada de `mutacao-patch.sh` cada, fechadas por `fechar-mutacoes.sh`). Todas derrubaram os
  testes previstos; extras além da previsão: `m01` (totalTabPages truncado) também derrubou
  `clampKeepsPagesAndSelectionInsideTheLists` (a página 2 virava 1 no clamp de 9 timelines);
  `m04` (`ROW_START` 64) também derrubou `hitTestMapsPointsToCheckpointIndicesOnTheCurrentPage`
  (borda inferior do cartão caía na linha de baixo). Nenhum sobrevivente. Previsão em
  `/tmp/opencode/oficina-fatia2/previsao.txt`.
- **Exceção autorizada pelo dono (2026-12-30, pergunta do `merge-gate`)**: validar nomes novos
  recusando `§`/`Cf`, metadado legado com esses caracteres falhando fechado, `cleanDisplay` em
  assuntos antigos e o texto de erro em inglês — autorizada mantendo tudo neste PR; README
  ajustado (Delete commits aparece com checkpoint selecionado, inclusive com o mundo aberto;
  Go back só com o mundo fechado).
- **Não verificado**: nada da tela no Prism (P-06): abas/borda/Current, Rename, Switch, Delete,
  painel/wrap em 427x240, duplo clique e fio das threads virtuais/`loadToken` só pelo
  compilador/CI; Windows e `git gc`/lock (P-07); concorrência entre duas instâncias no
  delete/rename (limite já documentado no ADR).

### 2026-12-30 — Sessão 15 (checkpoint multiverso — Fatia 1: Main atual, timelines laterais, excluir commits, sem comandos)

- **Pedido**: o dono voltou a um checkpoint antigo, continuou jogando e pediu um "multiverso"
  no `checkpoint`; escolheu (2026-12-30) `Main` sempre atual, timelines laterais auto-nomeadas
  (`Timeline 1`, …), **sem commits automáticos** (quem salva é ele), excluir commits em cascata
  em vez de excluir timeline, renomear timeline lateral, remover os comandos `/checkpoint` e
  deixar repaginada da tela/screenshot/servidor para fatias seguintes. Plano da Fatia 1
  aprovado ("sim").
- **Decisão (ADR 0009)**: `refs/heads/main` = timeline atual; laterais em
  `refs/checkpoint/timelines/tN` com nome em `.git/checkpoint-meta/timelines` (validado em toda
  operação; `Main` e nomes `tN` reservados; arquivo apagado quando vazio). Voltar a checkpoint
  antigo preserva o topo da Main como lateral auto-nomeada, move `main` e aplica arquivos com
  `read-tree --reset -u` + `clean -fdx -e session.lock` (mudanças não salvas e arquivos não
  rastreados são descartados; `session.lock` fica) — sem `Before going back to`/`Back to:`.
  Voltar ao topo só reaplica/descarta sem fork. Trocar timeline consome a lateral escolhida e
  preserva o topo anterior como lateral nova; renomear só laterais; excluir checkpoint trunca
  ele e os mais novos (primeiro esvazia a timeline; próximo Save cria raiz). Rollback em falha
  de `read-tree`/`clean` (também descarta não salvas; mensagem avisa); compensação de
  ref/metadado em falha de escrita/delete (janela de `kill -9` documentada, falha fechada).
  Comandos removidos (`CheckpointCommand`/`CheckpointAccess` e testes); `PendingRestore`/
  `CheckpointServer` ficam para a fatia do servidor. `deleteCheckpoint`/`renameTimeline` não
  pegam `session.lock` (só refs/metadado); restore/switch exigem mundo fechado.
- **Feito**: `CheckpointStore.java`, novo `Timeline.java`, `RestoreResult.java`,
  `CheckpointTimelineScreen.java` (textos de confirmação/resultado atualizados para o
  descarte), `CheckpointServer.java` (log), `CheckpointMod.java` (sem comando), remoção de
  `CheckpointCommand`/`CheckpointAccess` e dos testes deles; `CheckpointTimelineTest` novo e
  atualização de `CheckpointStoreTest`/`CheckpointServerTest`/`PendingRestoreApplierTest`;
  ADR 0009, notas nos ADRs 0002/0003/0004, README, SPEC, OVERVIEW, INDEX e PENDING (P-06/P-10).
- **Testes/CI**: rodada vermelha `eef5488` (Pack 52756357787): 17 testes falharam por
  asserção/UnsupportedOperation no esqueleto (esqueleto compilou; 79 testes rodaram). Verdes:
  `5d9c732` (Pack `52757087695`, CI Private Files `52757087738`, 75 testes),
  `432062d` (Pack `52758669081`, CI Private Files `52758669256`; achados das revisões),
  `a9e2b09` (Pack `52759518304`, CI Private Files `52759518301`, 80 testes; correção do
  adversarial). O `ci-falhas.sh` não reconhece o formato Gradle/JUnit; nomes lidos com
  `gh run view --log | grep FAILED`.
- **Revisões**: `adversarial-reviewer` em `5d9c732`
  (`/tmp/opencode/oficina-checkpoint-timelines/relatorio-adversarial.md`): crítico texto da tela
  prometendo backup; importantes arquivos não rastreados não removidos, perda de não salvas no
  rollback (documentada), inconsistência ref/metadado, nome×id, validação refs×metadado fora de
  algumas operações, `alreadyAtTarget`/docs/testes; `security-auditor`
  (`relatorio-security.md`): 1 alto (textos), 2 baixos (ref/metadado, nome×id), 1 sugestão
  (`session.lock` em delete); aplicados em `432062d`. Deltas
  (`relatorio-security-delta.md`/`relatorio-adversarial-delta.md`): segurança limpa; adversarial
  achou importante o rollback de `switchTimeline` com Main vazia mentindo "checkpoint anterior",
  corrigido em `a9e2b09` com testes de `clean` falhando e Main vazia; delta 2 dos dois limpo
  (`relatorio-security-delta2.md`/`relatorio-adversarial-delta2.md`). Sugestões não aplicadas:
  dupla chamada de `loadSideTimelines()` (custo pequeno) e mensagem do ramo de falha dupla
  (applyTree + update-ref -d) com Main vazia ainda citando "previous timeline is still saved".
- **Mutações**: 13 PRs rascunho #136–#148 `mut/15-m01`..`mut/15-m13` (base `a9e2b09`, uma
  chamada de `mutacao-patch.sh` cada; fechadas por `fechar-mutacoes.sh`). Todas derrubaram os
  testes previstos (lidos dos logs dos runs). Extras além da previsão: `m02` (tirar
  `-e session.lock` do `clean`) também derrubou `switchTimelineRefusesWhileSessionLockIsHeld...`
  e `deleteAndRenameDoNotNeedSessionLock...` (o `session.lock` sumia antes de abrir);
  `m05` (não apagar ref da lateral consumida) derrubou também
  `deleteFirstCommitEmptiesMainAndKeepsSideTimeline` (validação refs×metadado);
  `m10` (não apagar `main` no commit raiz) derrubou também
  `switchTimelineWithEmptyMain...` e `deleteAndRename...` (esperavam Main vazia);
  `m12` (nome fixo `Timeline 1`) derrubou também `renameTimelineChanges...` e
  `deleteAndRename...` (nome duplicado no metadado).
- **Não verificado**: nada de UI/Prism nesta fatia (P-06; repaginada/Fatias 2–4 depois);
  Windows; janela de `kill -9` entre metadado e ref; falha dupla de compensação; restore em
  repo legado `versoes` criando lateral e reuso de id/nome `Timeline N` após consumir uma lateral
  (sem teste dedicado); Crafty/servidor (P-10).

### 2026-12-30 — Sessão 14 (módulo `visual`: resource pack Default Dark Mode, UI/inventário escura)

- **Pedido**: o dono gostou de texturas que deixam o inventário/UI escura e escolheu o
  resource pack **Default Dark Mode** ("pode ser o default por enquanto", só o base, sem o
  add-on Expansion).
- **Decisão (ADR 0007 atualizado)**: `versions/26.4.1/modules/visual/resourcepacks/default-dark-mode.pw.toml`
  com `name = "Default Dark Mode"`, `filename` sanitizado
  `default-dark-mode-26.4-2026.12.0.zip`, `side = "client"`, hash sha512 e URL do Modrinth
  (projeto `6SLU7tS5`, slug `default-dark-mode`, versão `26.4+ (2026.12.0)` id `ukB3pohL`,
  licença CC-BY-NC-SA-4.0, client-side; o sha512 do zip baixado do CDN confere com o
  metadado). Sem cópia do zip no repo, como os outros packs do `visual`. Ordem manual
  recomendada: Default Dark Mode no topo, acima do Faithful 64x (escurece a UI/inventário
  mesmo com o Faithful abaixo).
- **Feito**: `.pw.toml` novo; README (tabela do `visual`, ordem de ativação, receita de
  resource pack), ADR 0007, INDEX, OVERVIEW e PENDING (P-14 atualizado com o Default Dark
  Mode).
- **Testes/CI**: `db18f09` — `Pack` run 52749344866 (jobs `guard`, `mods (checkpoint)`,
  `mods (simplebutbetter)` e `test` verdes; `deploy` skipped em PR) e `CI Private Files`
  run 52749345044 verdes. Sem rodada vermelha e sem testes novos: mudança só de metadado de
  pack e documentação; o `Pack` validou o `.pw.toml` (compositor) e montou o pack com
  packwiz real e `_verify_built_pack` no job `test`.
- **Revisões**: sem `adversarial-reviewer`/`security-auditor` (não toca código, CI ou
  segredo; só um metadado de resource pack e docs).
- **Mutações**: nenhuma (não há código alterado).
- **Não verificado**: download do zip pelo `packwiz-installer`, ativação/ordem e aparência
  real da UI escura no Prism 26.4.1 (P-14); o add-on Default Dark Mode: Expansion foi
  adiado por decisão do dono.

### 2026-12-29 — Sessão 13 (mods próprios entregues pelo pack/Pages; `Pack` absorve o `Mod`)

- **Pedido**: o dono quis acabar com baixar o artefato do Actions e copiar à mão os jars
  `checkpoint`/`simplebutbetter` para `minecraft/mods/`; escolheu publicar os jars próprios
  pelo pack/Pages (opção 1). No plano respondeu "manda bala"; pela regra do AGENTS §3 A isso
  não valeu como escolha explícita da opção recomendada (retirar `.github/workflows/mod.yml`),
  então a sessão seguiu a recomendada, registrou no ADR 0008 e no corpo do PR, e manteve o PR
  em rascunho. Depois, questionado, o dono confirmou explicitamente a opção (a) — retirar o
  `mod.yml` e deixar o build no `Pack` ("manda bala, a", 2026-12-30); o commit de registro foi
  atualizado e o merge é do dono (mexe em CI).
- **Decisão (ADR 0008)**: `tools/compose.py` aceita `--mod-jar <id>=<caminho>` (repetível),
  exige um jar por `mods/<id>/`, valida zip/`fabric.mod.json` (exatamente uma entrada, teto
  1 MiB)/id/versão (regex e igual a `mod_version`)/nome `<id>-<versão>.jar`, jar regular até
  4 MiB/4096 entradas, `gradle.properties` regular sem symlink e alvo `minecraft_version`
  existente; injeta o jar como solto `mods/<id>-<versão>.jar` só na versão que casa, com
  colisão normalizada contra metadados/arquivos/pastas; `_verify_built_pack` confere sha256
  (em blocos) de todo arquivo indexado e rejeita `[[files]]` duplicado e `hash-format` não
  sha256. O `Pack` ganhou o job `mods` (matriz, JDK 25/Gradle 9.9.4, `cache-read-only` em
  PR) e o `test` baixa os artefatos e passa `--mod-jar`; `mod.yml` foi removido (ruleset só
  exige `guard`; os artefatos continuam publicados pelo `Pack`); os passos de montagem exigem
  exatamente um jar por mod em `_jars/`. README/SPEC/OVERVIEW/INDEX/PENDING/ADR 0008
  atualizados.
- **Feito**: `tools/compose.py`, `tools/tests/test_compose.py`, `.github/workflows/pack.yml`,
  remoção de `.github/workflows/mod.yml`, `mods/*/gradle.properties` (comentário do
  workflow), ADR 0008, README, SPEC, OVERVIEW, INDEX e PENDING (P-15).
- **Testes/CI**: rodada vermelha `f2b812d` (Pack run 52664272122): 9 testes novos
  falharam por asserção no esqueleto (`test_build_all_injects_own_mod_jar_with_index_hash`,
  `test_build_all_requires_jar_for_each_own_mod`,
  `test_build_all_rejects_unknown_or_duplicate_jar_id`,
  `test_build_all_rejects_invalid_own_mod_jar`,
  `test_main_accepts_mod_jar_and_rejects_bad_syntax`,
  `test_own_mod_jar_collides_with_module_metadata_destination`,
  `test_own_mod_jar_only_in_matching_minecraft_version`,
  `test_own_mod_jar_target_without_version_fails`,
  `test_verify_built_pack_rejects_wrong_file_hash`). Verdes: `dbe9474` (Pack 52664493392;
  118 testes porque `OwnModJarTests` herdava `BuildTests`), `bc5e21c` (52664826830),
  `6b5962b` (52665944154; 114 testes, base dos revisores), `7c5dbc7` (52666424695; 116
  testes) e `5548513` (52667638927; 116 testes, jobs `mods (checkpoint)`,
  `mods (simplebutbetter)` e `test` verdes; `Montar site (1)/(2)` com packwiz real e
  `_verify_built_pack` conferindo os jars; `deploy` skipped em PR). A versão final dos testes
  não teve rodada vermelha própria: a vermelha é do esqueleto com a versão inicial; depois
  dela `BuildTestBase` tirou a herança duplicada, entraram os testes de reforço da revisão
  (symlink de `mods`/`gradle.properties`, colisão entre jars próprios, metadata
  duplicada/limites, hash ausente/formato, compressão não suportada, `validate_all`) e duas
  expectativas viraram `grande demais` depois de m04/m05 (abaixo); tudo verde no CI e
  coberto pelas mutações.
- **Revisões**: `adversarial-reviewer` em `bc5e21c`
  (`/tmp/opencode/oficina-mods-proprios/relatorio-adversarial.md`) apontou 2 importantes
  (INDEX contradizia o ADR 0005; registro ausente e P-15 sem run) e sugestões (symlink em
  `gradle.properties`, symlink pendente em `mods/`, versão x `mod_version`, exceções do zip,
  hash em blocos, herança duplicada nos testes, furos de teste, glob de jar, docs);
  `security-auditor` (`/tmp/opencode/oficina-mods-proprios/relatorio-security.md`) apontou 4
  baixos e 2 sugestões (symlink pendente, `fabric.mod.json` duplicado, teto de zip, entrada
  duplicada no índice, symlink em `gradle.properties`, cache do Gradle em PR); aplicados em
  `6b5962b`. Deltas `relatorio-adversarial-delta.md`/`relatorio-security-delta.md`:
  achados fechados, nenhum achado novo; o adversarial manteve só o registro em aberto
  (fechado neste commit) e sugeriu 2 testes (hash ausente/compressão), feitos em `7c5dbc7`.
  Sem crítico/alto/médio/baixo aberto.
- **Mutações**: 20 PRs rascunho #112-#131 `mut/13-m01`..`mut/13-m20` (base `7c5dbc7`);
  `m01`..`m20` derrubaram os testes previstos, exceto `m04` (teto do metadata) e `m05` (teto
  do jar), que sobreviveram por falso verde: a fixture morava em `jars/grande` e a substring
  esperada `grande` casava com o caminho; a causa foi lida no teste, a expectativa trocou
  para `grande demais` em `5548513`, e as duas foram refeitas como `mut/13-m21` (#132, run
  52667953690, derrubou `test_build_all_rejects_invalid_own_mod_jar`) e `mut/13-m22` (#133,
  run 52667967156, derrubou `test_own_mod_jar_rejects_duplicate_metadata_and_limits`). `m08`
  caiu por `ERROR`/KeyError nos 2 testes previstos
  (`test_build_all_requires_jar_for_each_own_mod`,
  `test_validate_all_with_mod_jars_checks_and_requires`) em vez de asserção; os demais nomes
  bateram com a previsão. As 22 PRs foram fechadas e as branches `mut/*` apagadas por
  `fechar-mutacoes.sh`; o YAML do workflow não foi mutado (a prova são os jobs reais do
  `Pack`).
- **Não verificado**: primeiro sync real no Prism 26.4.1 dos jars próprios (P-15); remoção de
  jars antigos copiados à mão em `minecraft/mods/`; deploy no Pages só publica depois do
  merge; `packwiz-installer` v0.5.14 baixando arquivo sem `metafile` foi lido na fonte
  (`metadata/IndexFile.kt:35-60`, `target/path/HttpUrlPath.kt:10-35`,
  `UpdateManager.kt:236`), não executado; o merge é do dono (mexe em CI). Portar mod
  próprio para outra versão do Minecraft segue em P-05.

### 2026-12-29 — Sessão 12 (módulo `visual`: texturas, resource packs e shader leve; metadados de resourcepack/shaderpack)

- **Pedido**: o dono quis o lado visual do pack para o notebook (que roda ~120 fps, pode baixar
  um pouco): Faithful 64x, sol e lua 3D quadrados, encantamentos mais visíveis (contorno/ícone no
  nome), fogo e escudo mais baixos, shader leve só para iluminar um pouco mais e tocha brilhando
  na mão. Escolheu um shader só e o mais leve; "os dois" era sobre contorno/nome (ícone), não os
  dois shaders.
- **Decisão (ADR 0007)**: `tools/compose.py` aceita `shaderpacks/` como pasta de módulo e
  `.pw.toml` no nível raiz de `mods/`, `resourcepacks/` e `shaderpacks/` (`mods` → `.jar`;
  `resourcepacks`/`shaderpacks` → `.zip`; `shaderpacks/` só metadados; `resourcepacks/` aceita
  arquivos soltos). A URL precisa terminar na extensão da pasta (caixa indiferente na URL);
  qualquer colisão de caminho (inclusive destino de metadado), ignorando caixa/Unicode NFC
  (NFC + casefold), contra metadado/arquivo/pasta solta ou arquivo x pasta falha. Módulo
  `versions/26.4.1/modules/visual/`: mods **Iris** `1.12.5+26.4.1-fabric` e
  **LambDynamicLights** `4.14.1+26.4`; resource packs **Faithful 64x**, **Isometric Cubic Sun &
  Moon**, **Low Fire**, **Low Shield**, **Fancy Items+** e **Fancy Glint+**; shader pack
  **TrueLightFX Lite** `v5.7`. Não achei pack 26.4.1 com ícone no nome do item; ficou o contorno
  dos Fancy. Like/sem cópia de terceiros: tudo referenciado no Modrinth; nomes locais sanitizados
  sem espaço. O Iris exige Sodium (`sodium >=0.9.3-`), então `sodium.pw.toml` subiu de
  `modules/performance/` para `core/` (regra de independência entre módulos). Perfil `padrao` =
  `performance` + `qol` + `visual`. Sem configs automáticas: ativação e ordem dos resource packs
  (Fancy Items+ > Fancy Glint+ > Isometric Cubic Sun & Moon > Low Fire > Low Shield > Faithful
  64x) e seleção do shader no Iris são manuais no jogo (README).
- **Feito**: `tools/compose.py` (metadados por pasta, extensão de URL, colisão normalizada por
  NFC/casefold e ancestral de diretório), `tools/tests/test_compose.py` (97 testes no `Pack`,
  cobrindo resourcepacks/shaderpacks, URL/extensão, colisões de caixa/Unicode, destino/solto/
  pasta, cross-módulo/core e caso negativo de irmão), 9 `.pw.toml` do módulo `visual`, perfil
  `padrao`, ADR 0007, ADR 0001 (`shaderpacks/`), README, SPEC, OVERVIEW, INDEX e PENDING (P-14
  novo; P-04 ajustado para o módulo visual só referenciar terceiros).
- **Testes/CI**: `db85e5d` (runs `Pack` 52656691821, `Mod` 52656691674, `CI Private Files`
  52656691648), `671a60a` (52657629529/52657629528/52657629580), `0aeb7af`
  (52658267013/52658266984/52658266863), `689460f` (52658735129/52658735124/52658735168),
  `51795dc` (52659174862/52659174935/52659174923) e `8c7a59a`
  (52659684857/52659685014/52659684850) verdes. Os testes do compositor foram adicionados
  junto da implementação (sem rodada vermelha por asserção); a prova são as mutações abaixo
  (6/3/4 testes previstos derrubados). Em `8c7a59a` foram 2 testes novos e 1 fortalecido; o
  caso negativo `test_sibling_name_is_not_collision_with_dir_prefix` é caracterização sem
  mutação correspondente.
- **Revisões**: `adversarial-reviewer` em `db85e5d` (`/tmp/opencode/oficina-visual/relatorio-adversarial.md`)
  apontou 2 importantes (Sodium em `performance` quebrando independência do `visual`; ordem dos
  packs incompleta) e sugestões (ADR/metafile, registro P-14/OVERVIEW/INDEX/P-04, créditos de
  licença, colisão por pasta/mensagens, testes); `security-auditor` em `db85e5d`
  (`/tmp/opencode/oficina-visual/relatorio-security.md`) apontou 2 baixos (colisão de `filename`
  com solto em `resourcepacks/`; URL sem extensão da pasta). Deltas revisados e fechados:
  `relatorio-adversarial-delta.md`/`relatorio-security-delta.md` (671a60a),
  `relatorio-adversarial-delta3.md`/`relatorio-security-delta3.md` (0aeb7af: OVERVIEW,
  casefold/NFC, URL maiúscula, docs),
  `relatorio-adversarial-delta4.md`/`relatorio-security-delta4.md` (689460f: NFC/NFD e
  arquivo x pasta),
  `relatorio-adversarial-delta5.md`/`relatorio-security-delta5.md` (51795dc: prefixo por
  ancestral em vez de adjacência, mensagem/docstring) e
  `relatorio-adversarial-delta6.md`/`relatorio-security-delta6.md` (f54ee0a, teste/registro;
  achados de nomenclatura/asserção aplicados em seguida). Sem crítico/alto/médio/baixo aberto.
- **Mutações**: 3 em 3 PRs rascunho `mut/12-m01`..`mut/12-m03` (#108-#110, base
  `feat/visual-texturas`, derrubadas com os nomes previstos): `12-m01` (`_fold_path` vira
  identidade) derrubou 6 testes de caixa/Unicode (`run` 52659749682); `12-m02` (desliga a
  extensão da URL) derrubou 3 testes de URL (`52659772039`); `12-m03` (desliga a checagem de
  ancestral) derrubou 4 testes arquivo x pasta (`52659791113`). O `ci-falhas.sh` não reconhece o
  formato `unittest` (saiu 3): nomes lidos do log do job `Testes do compositor`. PRs fechados e
  branches apagadas por `fechar-mutacoes.sh`.
- **Não verificado**: P-14 no Prism 26.4.1 (baixar os zips pelo `packwiz-installer`, ativar e
  ordenar os resource packs, selecionar TrueLightFX Lite no Iris, FPS com 64x/shader, luz da
  tocha na mão, se o Faithful sobrescreve algum ajuste); P-04 (resource pack nosso como pasta);
  ícone no nome do item (nenhum pack 26.4.1 encontrado).

### 2026-12-29 — Sessão 11 (estrutura multi-versão: teste de coexistência, receita no README e alvo dos mods em `gradle.properties`)

- **Pedido**: o dono quer o repo estruturalmente pronto para receber outras versões do Minecraft
  (mais antiga ou mais nova) sem redesenhar a estrutura; escolheu a opção B ("b") para os mods
  próprios (parametrizar o alvo em `gradle.properties`, em vez de dividir fonte por versão) e
  perguntou se a estrutura de pastas está pronta e organizada.
- **Feito**: `tools/tests/test_compose.py` ganhou `make_version` e 3 testes (`validate_all`
  cobre todas as versões, pega módulo quebrado numa versão posterior `26.5.0` e `build_all`
  publica `1.21.11`/`26.4.1` em pastas separadas com o mesmo id de módulo `performance` e
  configs distintas); README com "Criar o pack para outra versão do Minecraft" e "Mods próprios
  (`mods/<id>/`)"; SPEC registra o alvo. `mods/checkpoint` e `mods/simplebutbetter`:
  `java_version=25` em `gradle.properties`, `build.gradle` expande `fabric.mod.json` e
  `*.mixins.json` com `minecraft_version`/`loader_version`/`java_version` e usa `java_version`
  em `options.release`/`JavaVersion.toVersion`; testes JUnit `ModResourcesTest` em cada mod
  conferem os valores expandidos contra `gradle.properties`. Estrutura de pastas mantida
  (`versions/<mc>/` e `mods/<id>/`).
- **Testes/CI**: `f271534` verde (runs `Pack` 52647468379, `Mod` 52647468455, `CI Private
  Files` 52647468521); `88f2809` verde (runs 52648198822, 52648198965, 52648199033). Os testes
  JUnit novos conferem `fabric.mod.json` (e `simplebutbetter.mixins.json`) processados sem `${`
  e com os valores de `gradle.properties`; não houve rodada vermelha (testes de caracterização/
  reforço e mudança sem alterar comportamento; os testes novos do compositor passam sobre o
  código que já suportava múltiplas versões).
- **Revisões**: `adversarial-reviewer` do diff
  (`/tmp/opencode/oficina-multiversao/relatorio-adversarial.md`) apontou 2 importantes (README
  prometia que só `gradle.properties` bastava, mas o workflow `Mod` fixa JDK 25/Gradle 9.9.4;
  registro do projeto não atualizado) e 3 sugestões (faltava teste dos JSONs expandidos; teste
  de versão quebrada usava `1.21.11`, que ordena antes de `26.4.1`; teste de `build_all` usava
  ids de módulo diferentes entre versões); todas aplicadas em `88f2809` (README/comentários,
  `ModResourcesTest` e `test_compose.py`), `92f4acd` (registro) e `f32313f` (mutações). O
  revisor conferiu os jars do run `Mod` 52647468455: `fabric.mod.json` de ambos com
  `>=0.20.1`/`~26.4.1`/`>=25` e mixin com `JAVA_25`.
- **Mutações**: 3 em 3 PRs rascunho `mut/11-m01`..`mut/11-m03` (#104-#106, base
  `feat/estrutura-multi-versao`), todas derrubadas: `11-m01` (tirar `*.mixins.json` do
  `filesMatching` do `simplebutbetter`; run `Mod` 52648722975) caiu em
  `mixinsUseTheTargetJavaLevelFromGradleProperties` (`ModResourcesTest.java:33`, `assertFalse`
  de `${`); `11-m02` (`java_version: '24'` no `expand` do `checkpoint`; run 52648772828) caiu em
  `fabricModJsonUsesTheTargetFromGradleProperties` (`:25`, `assertTrue` do `>=25`); `11-m03`
  (`minecraft_version: '26.4.0'` no `expand` do `simplebutbetter`; run 52648797637) caiu em
  `fabricModJsonUsesTheTargetFromGradleProperties` (`:24`, `assertTrue` de `~26.4.1`). O
  `ci-falhas.sh` não reconhece o formato Gradle (saiu 3): os nomes vieram do log do job `Test
  and build the mod`. PRs fechados e branches apagadas por `fechar-mutacoes.sh`. Os 3 testes de
  `test_compose.py` são caracterização de `compose.py` (linhas não tocadas pelo PR); mutação
  nas linhas de `_discover_versions`/`build_all` fica como não verificada nesta fatia.
- **Não verificado**: criar uma segunda versão real em `versions/` (migração segue não
  exercitada, P-05); portar mod próprio para outra versão do Minecraft/Java (JDK/Gradle do
  workflow continuam fixos); suporte simultâneo a duas versões do mesmo mod (fora de escopo;
  exigiria projeto/pasta por versão).

### 2026-12-29 — Sessão 10 (mod `simplebutbetter`: auto-reroll com alvo na oferta selecionada)

- **Pedido**: continuar o mod depois da primeira fatia (PR #27 mesclado em `0724f93`); o dono
  respondeu às perguntas de produto: (1) todas as opções de alvo (item, item+preço, oferta
  exata), (2) controles direto na `MerchantScreen`, (3) sem limite de tentativas mas sem deixar
  pedir item impossível e cair em loop infinito; depois aprovou “alvo só de oferta selecionada”
  e tooltips em inglês (“segue a recomendação”).
- **Decisão (ADR 0006)**: alvo = snapshot (`TradeTarget`: `result`, `baseCostA`, `costB` copiados)
  da oferta selecionada; modos `EXACT_OFFER` (`=`), `RESULT_AT_MOST_PRICE` (`≤`), `RESULT_ONLY`
  (`*`), custos base (sem desconto temporário); `AutoReroll` manda o payload vazio existente a
  cada 4 ticks do cliente, ignora a oferta de referência pela identidade da `MerchantOffers`,
  para ao casar/tela inelegível/fechar/trocar modo/clicar de novo; servidor/payload intactos.
- **Feito**: `TradeTarget.java`, `AutoReroll.java`, `MerchantScreenAccessor.java` (client mixin
  em `simplebutbetter.mixins.json`), `SimpleButBetterClient` com estado por tela
  (`WeakHashMap`), três botões em coluna `left+250` y 6/28/50, ciclo de modo, tooltips literais
  em inglês, `ScreenEvents.afterTick`/`remove`, `updateButtons`/`cycleMode`/`toggleAuto`/`tick`
  package-private testáveis; testes novos `TradeTargetTest` (13), `AutoRerollTest` (9),
  `SimpleButBetterClientTest` (22), `MixinTargetsTest` +1 (3) — 84 testes no job
  `simplebutbetter`. ADR 0006, README, INDEX, SPEC, OVERVIEW, P-13.
- **Testes/CI**: rodada vermelha em `b3d4932` (run `Mod` `52638237279`): 78 testes, 18 falhas de
  asserção — 11 diretas de `TradeTargetTest` (4) e `AutoRerollTest` (7), mais 7 de
  `SimpleButBetterClientTest` que falharam **indiretamente** porque o cliente já tinha o código
  final e chamava o esqueleto de `AutoReroll`/`TradeTarget` (não provam o cliente pela rodada
  vermelha; a prova do cliente é a tabela de mutações e a leitura). `eab4d96` implementou
  `TradeTarget`/`AutoReroll` (run `Mod` `52638457573` verde), `4f1079a` ampliou casos/tooltip
  (52638652998 verde), `f836b5d` atualizou ADR/registros (52638852695 verde, 80 testes),
  `10d53e0` aplicou reforços de teste/docs da revisão (run `Mod` `52640778226` verde, 84 testes).
- **Revisões**: `adversarial-reviewer` do delta (`f836b5d`;
  `/tmp/opencode/oficina-sbb-tests/relatorio-adversarial-auto.md`) apontou 3 importantes: teste
  de alvo selecionado era falso verde (corrigido em `26fd697`, ofertas distintas e `matches`
  por oferta, prova que pega `offers.get(0)`); rodada vermelha não cobre cliente/mixin (escopo
  corrigido aqui; cliente provado por mutações, entrypoints/eventos só por leitura/Prism); docs
  defasados/ADR adiantando mutações (README/INDEX/SPEC/OVERVIEW/ADR 0006 corrigidos em
  `10d53e0`). Sugestões aplicadas: tooltip exato capturado por botão com `MockedStatic`
  (`Tooltip.create`), `matches(null)`/campos não-estáticos no `MixinTargetsTest`, teste de
  `tick(null)`; `AutoReroll.start` com estado anterior e a string das anotações `@Accessor`
  ficam como limite declarado (`MixinTargetsTest` só confere campos reais). `security-auditor` do
  delta (`/tmp/opencode/oficina-sbb-tests/relatorio-security-auto.md`): sem crítico/alto/médio;
  observação de listeners no resize foi conferida na fonte da Fabric API (`ScreenMixin.java`
  `beforeInit` recria todos os eventos, `resize` inclusive — não acumula; falso positivo);
  recusa silenciosa do servidor documentada em ADR 0006/P-13; frase de mutações fechada aqui.
- **Mutações**: 35 em 35 PRs rascunho `mut/10-m01`..`mut/10-m35` (#68–#102, base
  `feat/simplebutbetter-auto-reroll`), todas derrubadas; 34 bateram a previsão por nome e a
  `10-m01` (`<=` → `<` na comparação de custo) derrubou também
  `toggleAutoStartsWithSelectedOfferSnapshotAndCurrentMode` (o teste de auto usa custo 0 vs 0),
  além de `maxPriceMatchesEqualBaseCost`. PRs/branches fechados por `fechar-mutacoes.sh`; nenhum
  sobrevivente.
- **Não verificado**: execução real no Prism 26.4.1 (três botões/posição/glifos/tooltips,
  seleção de oferta, loop nos três modos, paradas, resize, servidor dedicado) — P-13; entrypoints
  `onInitializeClient`, handlers de `remove`/`afterTick` e aplicação do mixin client só por
  leitura.

### 2026-12-29 — Sessão 9 (testes automatizados do `simplebutbetter`: RerollServer, botão, payload e alvos dos mixins)

- **Pedido**: fechar a lacuna de testes da P-12 apontada na Sessão 8, com Mockito 5.18.0 só em
  `testImplementation` (aprovado pelo dono), na mesma branch `feat/simplebutbetter-reroll` e PR #27.
- **Feito**: `RerollServerTest` (26 testes com Mockito: menu/trader/jogador/`ServerLevel`,
  profissão, nível/XP/ofertas usadas nas duas posições, cooldown por jogador e tick 0, recusa não
  inicia cooldown, devolução das slots 0/1 como cópia e limpeza da slot 2 antes do reroll, ordem
  `setOffers(null)`→`getOffers()` do villager, caminho do wandering trader com
  `clear`→`updateTrades`→`updateSellItem`→`sendMerchantOffers` com nível 1 e valores do trader);
  `SimpleButBetterClientTest` (7: posição/visibilidade/`active` do botão por nível, XP, XP
  negativo, oferta usada na 1ª e na 2ª posição e sem ofertas); `RerollRequestPayloadTest` (3: id
  literal `simplebutbetter:reroll`, `type()` e codec que não escreve/lê e devolve o singleton);
  `MixinTargetsTest` (2: reflexão sobre `MerchantMenu.trader` e
  `AbstractVillager.updateTrades(ServerLevel)` no jar real); `RerollRulesTest` ganhou tick 0 e XP
  negativo. `MinecraftTestSupport` centraliza `SharedConstants.tryDetectVersion()` +
  `Bootstrap.bootStrap()`; `SimpleButBetterClient.updateButton` passou a package-private;
  `exceptionFormat='full'` no `testLogging`.
- **Testes/CI**: os testes novos nasceram verdes (caracterização, sem rodada vermelha): 46 no job
  `simplebutbetter` do run `Mod` 52622209350 (`Pack` 52622209401, `CI Private Files` 52622209371)
  em `f0b7769`. Até chegar nele, 4 rodadas de ajuste: compilação (`containerId` final no
  `AbstractContainerMenu`, `WanderingTrader` não tem `setOffers`), `Bootstrap` não rodado (25
  falhas de `ExceptionInInitializerError`), `Holder` selado (mocado `Holder.Reference`) e um
  `when(...).thenReturn(Setup.offers(...))` com stubbing aninhado no teste do `AbstractVillager`
  genérico.
- **Revisões**: `adversarial-reviewer` do delta
  (`/tmp/opencode/oficina-sbb-tests/relatorio-adversarial-delta2.md`) apontou 11 itens importantes;
  aplicados: `InOrder` completo no villager, efeitos colaterais nas recusas (`getOffers` uma vez,
  `never` em `setOffers`/`sendMerchantOffers`/`invokeUpdateTrades`/`updateSellItem`), duas
  combinações de `(showProgressBar, canRestock)`, ofertas frescas não vazias e usada na 1ª e 2ª
  posição (servidor e cliente), cooldown no tick 0, `AbstractVillager` genérico, `Level` que não é
  `ServerLevel`, payload com id literal/`type()`/`verifyNoInteractions` depois do decode,
  `canShowButton` com XP negativo, limpeza do `LAST_REROLL_TICK` por `@BeforeEach` via reflexão e
  helper de bootstrap. Limites conhecidos: `SimpleButBetterMod.onInitialize` e
  `SimpleButBetterClient.onInitializeClient` (registro do receiver/eventos do botão) e a string
  das anotações `@Accessor`/`@Invoker` não são exercitados pelos testes unitários;
  `MixinTargetsTest` só prova que os membros existem no jar do Minecraft. `security-auditor` do
  delta: sem achado crítico, alto ou médio (só observação de textos defasados, corrigida neste
  PR); relatório em `/tmp/opencode/oficina-sbb-tests/relatorio-security-delta2.md`.
- **Mutações**: 39 mutações em 39 PRs rascunho `mut/9-m01`..`mut/9-m39` (#28-#66, base
  `feat/simplebutbetter-reroll`), todas derrubadas; 38 bateram a previsão por nome e a `9-m05`
  (`anyOfferUsed` sempre false) derrubou também `refusedAttemptDoesNotStartCooldown`, além dos 4
  previstos (a 1ª tentativa com oferta usada deixou de ser recusada). PRs fechados e branches
  apagadas por `fechar-mutacoes.sh`; nenhum sobrevivente.
- **Não verificado**: execução real no Prism 26.4.1 (mixins aplicados, botão/símbolo, reroll,
  itens, servidor dedicado) — segue na P-12.

### 2026-12-29 — Sessão 8 (mod `simplebutbetter`: botão-símbolo de reroll de trocas)

- **Pedido**: o dono quer o mod próprio `simplebutbetter` para pequenas conveniências sem mudar
  mecânica; primeira fatia: botão na tela de troca para rerolar trocas de villager **e wandering
  trader** sem quebrar/colocar a bancada, só antes de qualquer troca (trava igual à do vanilla),
  botão só com símbolo `⇄`, sem texto/config/keybind, e **invisível** (não desabilitado) quando
  travado. O dono confirmou a mudança de CI (`mod.yml`) e as suposições.
- **Feito (branch `feat/simplebutbetter-reroll`, PR #27)**: novo projeto Gradle em
  `mods/simplebutbetter/` (Loom 1.20.2, MC 26.4.1, Java 25, Fabric API 0.170.1, id
  `simplebutbetter`): `RerollRules` (regras puras), `RerollRequestPayload` (payload C2S vazio),
  `SimpleButBetterMod` (registro/receptor), `RerollServer` (validação server-side, cooldown de
  4 ticks por jogador, devolução das slots de pagamento via `placeItemBackInInventory`, reroll
  via `setOffers(null)+getOffers()` no villager e `clear()+updateTrades(ServerLevel)` no
  wandering trader, pacote com nível 1/valores do trader), `SimpleButBetterClient` (botão único
  por screen via `ScreenEvents.AFTER_INIT`/`beforeExtract`, reaproveitado no resize,
  visibilidade por `RerollRules.canShowButton` com `level == 1`), mixins accessor/invoker
  (`MerchantMenu.trader`, `AbstractVillager.updateTrades`). Job `simplebutbetter` adicionado ao
  `.github/workflows/mod.yml` (artefato `simplebutbetter-jar`). ADR 0005, README, SPEC, OVERVIEW,
  INDEX e P-12 atualizados.
- **Testes/CI**: teste vermelho de `RerollRulesTest` no esqueleto `e35ecdf`: 3 falhas de
  asserção (`freshNoviceVillagerCanReroll`, `freshWanderingTraderCanReroll`,
  `buttonShowsOnlyWhenFreshAndHasOffers`, run `Mod` 52610184006; as três negativas já passavam
  com o stub `false`). Em `9a15ba0` a compilação falhou em `button.visible` protegido no
  `AbstractWidget` (`Mod` 52610684206), corrigido com `setVisible` em `de54daa` (`Mod`
  52610925605, `Pack` 52610925607 e `CI Private Files` 52610925802 verdes, 6 testes passando).
  Em `45ecc1a`, após as revisões, `Mod` 52612866568, `Pack` 52612866441 e `CI Private Files`
  52612866481 verdes (7 testes de `RerollRulesTest` passando no log).
- **Revisões**: `security-auditor` (`/tmp/opencode/oficina-sbb/relatorio-security.md` e
  `relatorio-security-delta.md`) e `adversarial-reviewer`
  (`/tmp/opencode/oficina-sbb/relatorio-adversarial.md` e `relatorio-adversarial-delta.md`):
  fechados perda de item em criativo (troca para `placeItemBackInInventory`), botão duplicado no
  resize (`WeakHashMap<Screen, Button>`), nível 0 do wandering trader (envio de nível 1 e valores
  do trader; cliente exige `level == 1`), cooldown de 4 ticks por jogador, chamada dupla de
  `updateSpecialPrices`/`VillagerAccessor` removida e `remap = false` alinhado nos dois mixins.
  Limites conhecidos (não corrigidos): testes só das regras puras — `RerollServer`/slots/botão/
  resize/pacote sem asserção automatizada (P-12); `anyOfferUsed` duplicado com comentário; SESSIONS
  e corpo do PR atualizados antes de sair de rascunho. Delta final sem achado crítico/importante.
- **Não verificado**: execução real no Prism 26.4.1 (mixins, botão aparecer/sumir, reroll de
  villager e wandering trader, atualização da tela, devolução das slots, servidor dedicado),
  glifo `⇄` no fonte, compatibilidade com outros mods de trocas — P-12.
- **Fica**: testar o jar `simplebutbetter-jar` no Prism com `checkpoint-0.1.0.jar`; depois
  avaliar a fase futura (escolher troca/preço e auto-reroll).

### 2026-12-29 — Sessão 7 (pilha de otimização: FerriteCore + BadOptimizations; medição pendente)

- **Pedido**: o dono aprovou a recomendação da investigação de otimização (pilha pronta + medição
  antes de criar/forkar mod), mas levantou a preocupação com mods que precisam existir em várias
  versões, descontinuação e dependências. Por isso a primeira leva ficou restrita a mods com
  licença permissiva (MIT/ISC), sem dependência extra (só Fabric Loader/Minecraft) e com faixa de
  Minecraft larga no `fabric.mod.json`; os candidatos com licença restritiva, Cloth Config, fork
  pequeno ou alpha ficaram para depois da medição.
- **Feito** (branch `perf/otimizacoes-26.4.1`): `versions/26.4.1/modules/performance/mods/`
  ganhou `ferrite-core.pw.toml` (FerriteCore `9.0.0-fabric`, `side=both`, SHA-512 conferido no
  download) e `badoptimizations.pw.toml` (BadOptimizations `3.0.2`, `side=client`, SHA-512
  conferido). Os jars baixados em `/tmp/opencode/perf-jars` confirmam: FerriteCore `environment=*`,
  `license=MIT`, `depends minecraft >=26.1 <27`; BadOptimizations `environment=client`,
  `license=ISC`, `depends minecraft >=26.1`; nenhum depende de Fabric API ou de outro mod.
  README, OVERVIEW e PENDING (P-11) atualizados. Sem código Java nesta sessão.
- **Testes/CI**: `python3 -m unittest discover -s tools/tests -v` local: 68 testes OK. Em
  `548e454` (PR #26): `CI Private Files` 52601133868, `Mod` 52601133715 e `Pack`
  52601133534 verdes.
- **Não verificado**: carregamento e ganho real no Prism/Minecraft (FPS, MSPT, memória, startup
  com spark) — P-11; o CI do `Pack` só valida composição, hash e `packwiz refresh`.
- **Fica**: medir no Prism com spark e só depois decidir candidatos adiados e micro-mod/fork
  (P-11); P-01/P-06/P-07/P-10 continuam como estavam.

### 2026-12-29 — Sessão 6 (mais testes da Etapa 1; sem servidor real ainda)

- **Pedido**: o dono não vai testar no Crafty agora e pediu o máximo de testes possível
  para evitar erros na Etapa 1.
- **Feito** (branch `test/checkpoint-server-hardening`, PR #19): 13 testes novos (59 → 72):
  `CheckpointCommandTest` (árvore do comando: save/list/help nos dois modos, argumento `name`
  e executor; `restore` só no dedicado), `CheckpointServerTest` (gate dedicado/não dedicado
  sem tocar pending/mundo; dedicado lê/aplica; pending corrompido ignorado no não dedicado e
  rejeitado com `Invalid pending restore file.`), `PendingRestoreTest` (delete recusa symlink/
  diretório; erro de permissão de leitura propaga em vez de virar vazio; erro de permissão de
  escrita do pending; sobrescrita de pending regular sem sobrar `.tmp`), `PendingRestoreApplierTest`
  (restore aplicado + falha ao apagar pending reporta e mantém pending/mundo restaurado) e
  `CheckpointStoreTest` (rollback com git falso em JVM filha: falha de `read-tree` com rollback
  ok, falha de `read-tree` com rollback falho, falha no `diff` do restore, falha no `commit` do
  restore; PATH só no filho, timeout de 60 s, contagem de chamadas e conteúdo do mundo).
  Para testar sem MinecraftServer, extraí `CheckpointCommand.buildCommandTree(boolean)` e
  `CheckpointServer.readPending/applyPending(boolean, ...)`; o early return de
  `isDedicatedServer()` continua no chamador antes dos getters de path (comportamento igual).
- **Testes/CI**: os testes novos são caracterização da Etapa 1 (não houve implementação de
  produção nesta sessão; a rodada vermelha de `d6371a4` foi na Sessão 5). Em `6bc1696` o CI
  caiu 1 teste por expectativa errada (`CheckpointServerTest` esperava `Before going back`
  quando não havia mudança pendente), corrigido em `f3743b3`; em `76f3e4a` caiu 1 por
  asserção errada no nó (`save` sem executor; o executor está no argumento `name`), corrigido
  em `c261e10`. `7ea5a70` verde em `Mod`/`Pack`/`CI Private Files` com 72 testes (runs
  52591182914/52591182902/52591182873).
- **Revisões**: `security-auditor` (`/tmp/opencode/oficina-pr19/relatorio-security.md` e
  `relatorio-security-delta.md`) e `adversarial-reviewer`
  (`/tmp/opencode/oficina-pr19/relatorio-adversarial.md` e `relatorio-adversarial-delta.md`):
  sem achado crítico/importante no delta final; fechados guardas POSIX/root, timeouts de
  `waitFor`/lookup de git, early return restaurado, asserts de argumento/executor, mensagem do
  pending corrompido e comentário no teste de rollback falho. Limites conhecidos (não bugs):
  as linhas de fiação `CheckpointCommand.register` (`selection.includeDedicated`) e
  `CheckpointServer.onServerStarting/onServerStopped` (`server.isDedicatedServer()` + eventos
  Fabric) não têm asserção; logs/catch de `CheckpointServer`, ramo `RuntimeException` do
  delete do pending e fallback `AtomicMoveNotSupportedException` não têm teste; o hook real do
  Minecraft continua não executado (P-10).
- **Mutações** (PRs descartáveis #20–#24, fechados com `fechar-mutacoes.sh`):
  `mut/m1-gate` (`9aa846f`) previu `nonDedicatedServerNeverReadsOrAppliesPending` → 1 falha
  (52591231858); `mut/m2-command-tree` (`f065fcc`) previu
  `dedicatedCommandTreeHasRestoreAndBothHaveSaveListHelp` → 1 falha (52591248685);
  `mut/m3-rollback` (`f937fb6`) previu `restoreRollbackRestoresPreAttemptFilesWhenFirstReadTreeFails`,
  `restoreReportsRollbackFailureWhenSecondReadTreeAlsoFails`,
  `restoreCommitFailureRollsBackToPreAttemptFiles`, `restoreDiffFailureRollsBackToPreAttemptFiles`
  → 4 falhas (52591266482); `mut/m4-delete-check` (`1061ce7`) previu
  `deleteRejectsSymlinkAndDirectory` → 1 falha (52591284352);
  `mut/m5-cleanup` (`0a0fd48`) previu
  `restoreAppliedButPendingCleanupFailureReportsItAndKeepsPending` → 1 falha (52591301713).
  Todas caíram exatamente nos testes previstos.
- **Não verificado**: tudo que depende de servidor real (P-10: Crafty/Fabric 26.4.1,
  `SERVER_STOPPED` após `storageSource.close()`, Restart/kill/timeout, permissão op/não-op em
  runtime), Windows/macOS (testes POSIX pulam via `assume`), logs/ramos de erro citados acima,
  Etapa 2 (tela remota via rede).
- **Fica**: instalar/testar no Crafty quando o dono quiser (P-10); Etapa 2 depois.

### 2026-12-29 — Sessão 5 (mod `checkpoint` em servidor dedicado: Etapa 1)

- **Pedido**: com o mundo rodando num servidor separado gerenciado pelo Crafty, o dono quer os
  saves/checkpoints no disco do servidor e vendo a mesma linha do tempo de qualquer computador;
  só quem tem cheats/op no servidor pode mexer; restore concluído pelo botão **Restart** do
  Crafty. Aprovou a opção A (mod no servidor + cliente) dividida em duas etapas: Etapa 1 sem
  rede/GUI remota (comandos no servidor) e Etapa 2 (tela remota via payloads).
- **Decisões do dono**: servidor Fabric 26.4.1 (ainda a instalar) + Fabric API + `git` na
  máquina/container; singleplayer continua como estava (regra de jogador sozinho, sem exigir
  cheats); no dedicado exige `Permissions.COMMANDS_GAMEMASTER` (cheats/op) e jogador presente;
  restore pelo Restart do Crafty; textos visíveis em inglês apresentados como opções A/B/C —
  o dono escolheu a **opção A** (`You need cheats to use Checkpoints.` / `Restore scheduled.
  Restart the server to apply it.`) em 2026-12-29, depois de o PR #13 já estar pronto.
- **Feito** (branch `feat/checkpoint-server`, PR #13): `fabric.mod.json` `environment: "*"`;
  `CheckpointAccess` (singleplayer sozinho; dedicado exige cheats/op; substitui
  `CommandAccess`); `CheckpointCommand` registra em dedicado com `selection.includeDedicated`
  (save/list/help/restore) e no integrado sem restore, com mensagens de ajuda por modo;
  `CheckpointServer` no `SERVER_STOPPED` aplica pending (só dedicado) e avisa no
  `SERVER_STARTING`; `PendingRestore` em `config/checkpoint/pending-restore.txt`
  (`version=1` + hash 40 hex, até 256 bytes, leitura `NOFOLLOW_LINKS` limitada, escrita temp +
  move atômico, recusa symlink/diretório); `PendingRestoreApplier` usa
  `CheckpointStore.restoreCheckpointByHash` (hash exato, sem fallback nome/prefixo) e distingue
  falha ao apagar pending; `CheckpointStore` ganhou `resolveCheckpoint`/`restoreCheckpointByHash`
  (refatorado `restoreTarget`); README (seção Crafty/servidor), SPEC, OVERVIEW, INDEX, PENDING
  (P-10 aberta), ADR 0004. O desenho inicial em `SERVER_STARTING` foi descartado na revisão:
  no 26.4.1 o `Main` já leu `level.dat`/`WorldStem` e já segurou `session.lock` antes do
  evento; no `SERVER_STOPPED` (mixin Fabric em TAIL de `stopServer`, depois de
  `LevelStorageAccess.close()`) o lock está liberado e o start seguinte lê o mundo restaurado.
- **Testes**: 59 testes JUnit no CI. Rodada vermelha em `d6371a4`: 54 testes, 10 falhas de
  asserção (CheckpointAccessTest 2, PendingRestoreTest 4, PendingRestoreApplierTest 4; os testes
  de `missing` passam no esqueleto vazio, como esperado). Commit de implementação `d566c60`
  verde (54 testes). Depois da revisão: `0164447` (57 testes), `d881ce2` (58 testes),
  `8a9c4e9` (59 testes, só teste extra) — verdes em `Mod`, `Pack` e `CI Private Files`
  (runs `52583425562/52583425707/52583425984`, `52585056127/52585056032/52585055965`,
  `52586089034/52586089021/52586089015`, `52586593550/52586593611/52586593568`).
- **Revisões**: `adversarial-reviewer` (`/tmp/opencode/oficina-pr13/relatorio-adversarial.md`
  e `relatorio-adversarial-delta.md`/`-delta2.md`) achou 2 críticos e 3 importantes no
  `d566c60`: lock preso no `SERVER_STARTING` e `WorldStem` já carregado (fechados passando para
  `SERVER_STOPPED`), log falso de "mundo inalterado"/`Throwable`, contradições de docs e falta
  da Sessão 5; `security-auditor` (`relatorio-security.md`, `-delta.md`, `-delta2.md`) confirmou
  os mesmos 2 altos + TOCTOU/log/gate de dedicado (fechados; último delta sem achado). Fechados
  ainda: `restoreCheckpointByHash` estrito com teste de nome/prefixo, escrita segura do pending,
  leitura distinguindo ausente de erro de I/O, `selection.includeDedicated`, docs corrigidos.
  Ficou sem teste dedicado o ramo “restore aplicado, delete do pending falhou” e o gate/log do
  `CheckpointServer` (sugestão não bloqueante); execução real fica em P-10.
- **Mutações** (PRs descartáveis #14–#18, fechados com `fechar-mutacoes.sh`): `mut/m1-cheats`
  (`7fbcc2c`) previu `dedicatedServerRequiresCheatsEvenWithOtherPlayers` → 1 falha (run
  52586623324); `mut/m2-header` (`efc6355`) previu `readRejectsCorruptOrInvalidContent` → 1
  falha (52586641147); `mut/m3-delete` (`d77bc13`) previu
  `appliesRestoreDeletesPendingAndCreatesSafetyCheckpoint` e `alreadyAtTargetStillDeletesPending`
  → 2 falhas (52586660051); `mut/m4-prefix` (`ec6e015`) previu
  `restoreByExactHashDoesNotFallBackToNameOrPrefix` → 1 falha (52586679946);
  `mut/m5-hash-strict` (`0198262`) previu `unknownHashMatchingCheckpointNameIsRejected` → 1
  falha (52586693839). Todas caíram exatamente nos testes previstos.
- **Não verificado**: servidor Crafty/Fabric 26.4.1 real (instalação, permissão, reboot,
  `SERVER_STOPPED` depois de `storageSource.close()`, Restart gracioso, kill/timeout no meio do
  restore), Windows/container Docker, console/RCON (recusado por exigir jogador), ramo de falha
  no delete do pending e rollback falho, Etapa 2 (tela remota via rede, não implementada).
- **Fica**: instalar Fabric no servidor e testar a Etapa 1 no Crafty (P-10); Etapa 2 (tela
  remota via rede) depois. Os textos escolhidos foram a opção A.

### 2026-12-29 — Sessão 4 (registro da confirmação do checkpoint no Prism)

- **Pedido**: o dono baixou o `checkpoint-jar` do run 52578248782 da `main` (merge do PR #5),
  testou no Prism 12.0.0 e confirmou que funcionou; pediu para registrar.
- **Feito** (branch `docs/p06-prism`, PR #12): P-06 atualizada com a confirmação do dono e
  mantida aberta para o que não foi detalhado (cada passo da tela nova — desenho, clique no
  ponto/cartão, paginação, Save, Go back —, consistência/tempo em mundo grande, fluxo pausa →
  `WaitingScreen` → `server.execute`, sair da espera antes da tarefa e pausa de saves via
  mixin); OVERVIEW atualizado; esta entrada. Sem mudança de código.
- **CI**: `6762dd4` verde (`Mod` 52579509288, `Pack` 52579509294, `CI Private Files`
  52579509339); o commit final só acrescenta esta entrada.
- **Não verificado**: o dono não detalhou por escrito quais passos da tela nova exercitou; P-07
  (GC/lock/tamanho) e P-09 (nome/id) seguem abertas; Windows não testado.
- **Fica**: exercitar o restante do fluxo no Prism e medir mundo grande (P-06/P-07); conferir
  nome/id para publicação (P-09).

- **Pedido**: na abertura, o dono pediu um nome melhor para o mod, além da tradução (P-08), e
  achou a tela de versões pouco didática, querendo uma linha do tempo mais nítida.
- **Decisões do dono**: nome **Checkpoint** (opções apresentadas: Checkpoint, Rewind, Chronicle,
  Worldmarks), checkpoint mais recente no topo e tudo num PR só. Interface e vocabulário em
  inglês (`/checkpoint save|list|help`). ADR 0003.
- **Busca de nome**: o Modrinth já tem o mod "Checkpoints" (`checkpoints`, Forge 1.20.1/1.21,
  MIT, outro autor); o id singular `checkpoint` não foi conferido para publicação (P-09).
- **Feito** (branch `checkpoint-rename-timeline`, PR #5): `mods/versoes` → `mods/checkpoint`;
  pacote `dev.masterlxz.oficina.checkpoint`, classes/ids em inglês, artefato `checkpoint-jar`,
  job `checkpoint`; tradução completa de código, comandos, mensagens, logs, telas, testes e
  workflow. Classes `Checkpoint`, `CheckpointStore`, `CheckpointText`, telas
  `CheckpointTimelineScreen`, `CheckpointWorldsScreen`, `SaveCheckpointScreen`, `WaitingScreen`,
  `CheckpointClient`, `CheckpointColors`. Compatibilidade: `.git` criado pela versão anterior
  (marcador `versoes-oficina`/`versoes-hooks`) continua aceito; repo novo usa
  `checkpoint-oficina`/`checkpoint-hooks` e identidade `oficina-checkpoint
  <checkpoint@localhost>`. Tela nova: linha do tempo vertical (`TimelineLayout` +
  `CheckpointTimelineScreen`) com 4 checkpoints por página, mais novo no topo (`Current`),
  linha e ponto, seleção por clique no ponto ou no cartão, **Go back to this checkpoint** com
  confirmação, **Save checkpoint** e **Close**, texto didático no topo. README/SPEC/OVERVIEW/
  INDEX/PENDING/ADR 0002 (nota)/ADR 0003 atualizados; P-08 resolvida, P-09 aberta, P-06
  atualizada (tela nova precisa ser vista no Prism).
- **Testes**: 42 testes JUnit no CI. Rodada vermelha em `d013e59`: 38 testes, 4 falhas de
  asserção em `TimelineLayoutTest` (páginas, faixas, posições e hit-test) antes de implementar
  o layout. `CheckpointStoreTest` ganhou `.git` legado real (sem `checkpoint-hooks`), rejeição
  de marcador legado com conteúdo errado e de `versoes-hooks` não vazio, e restauração por
  hash completo com precedência sobre nome igual ao hash; `CheckpointTextTest` cobre
  `Current`/data/hash; `CheckpointColorsTest` cobre o alfa dos preenchimentos. A versão final
  de `TimelineLayoutTest` (asserções de ponto/cartão e `HIT_LEFT`) e os testes acrescentados
  depois (legado/hash/nome curto) não tiveram rodada vermelha medida; a prova deles são as
  mutações.
- **Mutações** (PRs descartáveis #6–#11, fechados com `fechar-mutacoes.sh`): `mut/m1-gap`
  (`f439cac`) previu `hitTestIgnoresOutsideCardGapsAndEmptyPages` → 1 falha, run 52577034983;
  `mut/m2-hit-left` (`a680b93`) não contou (erro de compilação `illegal forward reference`),
  refeita em `mut/m2b-hit-left` (`24970ce`) prevendo `rowsAreStackedNewestOnTopWithGapAndCardBounds`
  e `hitTestMapsPointsToCheckpointIndicesOnTheCurrentPage` → 2 falhas, run 52577400506;
  `mut/m3-legacy-marker` (`5fbe57a`) previu `legacyVersoesMarkerAndLegacyHooksDirStillOpenAndSave`
  e `rejectsNonEmptyLegacyHooksDir` → 2 falhas, run 52577067367; `mut/m4-current-marker`
  (`37102b6`) previu `subtitleShowsCurrentMarkerOnlyForCurrentAndIncludesDateAndHash` → 1
  falha, run 52577086609; `mut/m5-full-hash` (`d70ceeb`) previu
  `restoreByFullHashWinsOverACheckpointNamedWithThatHash` → 1 falha, run 52577103153. Todas
  caíram exatamente nos testes previstos.
- **Revisões**: `adversarial-reviewer` (relatório literal em
  `/tmp/opencode/oficina-pr5/relatorio-adversarial.md`) e `security-auditor`
  (`/tmp/opencode/oficina-pr5/relatorio-security.md`) leram `d3788c6`. Fechados: clique no
  ponto/cartão (`HIT_LEFT`), teste legado real + negativos, frase do ADR sobre docs em
  português com termos em inglês, texto da confirmação, largura do rótulo da `WaitingScreen` e
  dois endurecimentos de segurança (marcador lido com tamanho limitado; hash tem prioridade
  sobre nome em `resolve`). A auditoria de segurança não teve achado crítico/importante.
- **CI**: `d3788c6` verde (`Mod` 52575092906, `Pack` 52575092972, `CI Private Files`
  52575093120); `c896303` verde (`Mod` 52576314604, `Pack` 52576314655, `CI Private Files`
  52576314610); `f211ef3` verde com 42 testes (`Mod` 52576870725, `Pack` 52576870838, `CI
  Private Files` 52576870720).
- **Não verificado**: tela nova no jogo real no Prism (desenho, clique, paginação,
  confirmação; P-06), mundo legado real da Sessão 2, Windows, tempo/GC/locks (P-07). O CI prova
  compilação, os 42 testes e o layout puro.
- **Fica**: baixar o `checkpoint-jar` do workflow `Mod` e testar a linha do tempo no Prism
  (P-06); conferir nome/id para publicação futura (P-09).

### 2026-12-29 — Sessão 2 (mod `versoes`: esqueleto com `/versoes` e núcleo git)

- **Pedido**: tela no Minecraft para versionar mundos (guardar versões com nome, ver linha do
  tempo, voltar a uma versão antiga), com termos simples e sem branches; o dono quer tudo no
  mesmo repositório do `oficina`; já houve protótipo no `mcgit` (launcher Rust).
- **Decisões do dono**: tudo no monorepo (`mods/versoes/`), sem repo novo; git do sistema em vez
  de JGit (evidência do FastBack: JGit menos performático/confiável); versões dentro de
  `saves/<mundo>/.git`; restore = salvar a versão atual, sair pro título, restaurar, reabrir o
  mesmo mundo; versões manuais primeiro; CI novo `mod.yml` autorizado; jar copiado à mão para o
  Prism até decidir a distribuição pelo pack/Modrinth. ADR 0002.
- **Busca de pronto**: FastBack (Fabric 26.4.1, GPL-2.0, 228 mil downloads, comandos, exige
  git+git-lfs, restore em mundo novo, sem tela) é referência de comportamento, não de código;
  Ignis/GitMC/ChronoVault/AposaBackup não cobrem 26.4.1 ou o caso. Veredito: criar (aprendizado
  + UX).
- **Feito** (branch `mod-versoes-esqueleto`, PR #4): `mods/versoes/` com
  Gradle/Fabric Loom 1.20.2, Java 25, MC 26.4.1 + Fabric 0.20.1 + Fabric API `0.170.1+26.4.1`;
  `SnapshotStore` (init, commit nomeado, lista, restore não destrutivo com backup e
  `read-tree --reset -u` + commit novo, `session.lock` fora do índice, identidade local,
  validação do nome), `WorldFolders`/`VersionText`, `VersoesCommand` (`/versoes salvar <nome>`,
  `/versoes lista`, só `selection.includeIntegrated`), telas (`VersoesMundosScreen`,
  `VersoesHistoricoScreen`, `GuardarVersaoScreen`, `TelaEsperaScreen`; botões **Versões** na tela
  inicial e no menu de pausa; restore só com o mundo fechado na tela inicial) e 31 testes JUnit;
  workflow `Mod` (job `versoes`, leitura, actions por SHA) testa/compila e sobe `versoes-jar`.
  `SPEC.md`/`OVERVIEW.md`/ADR 0002/INDEX/README ajustados; P-06 e P-07 abertas.
- **Revisões**: `security-auditor` e `adversarial-reviewer` leram `9ae294f` (relatórios literais
  em `/tmp/opencode/oficina-pr4/relatorio-*.md`); achados fechados em `1d3e179..a0b5321`
  (`.git` próprio com marcador, git por caminho absoluto, hooks/worktree/fsmonitor/excludes
  isolados por `-c`, `add --force :(exclude)session.lock`, trava de `session.lock` no restore,
  rollback em falha de `diff`/`commit`, nome longo, mensagens condicionais ao backup,
  `.requires` singleplayer sozinho no comando, cores ARGB opacas, carregamento assíncrono das
  listas, `Throwable` nos workers, layout/truncamento, docs). O delta de segurança achou um
  bypass de BOM no `.git/config` (filtro executava); fechado em `697728f`/`43bc956` regravando
  `.git/config` num conteúdo canônico mínimo antes de qualquer git, rejeitando symlinks em
  qualquer nível do `.git`, limpando variáveis `GIT_*` do ambiente e mantendo o lock do
  `session.lock` durante todo o restore/salvar fechado. A reauditoria achou que o antigo
  `versoes-empty-config` dentro do mundo ainda servia de `GIT_CONFIG_GLOBAL` no caminho de
  `listSnapshots`; fechado em `f8b992f` usando um arquivo vazio em `java.io.tmpdir`, fora do
  mundo (`EMPTY_CONFIG_FILE`), e o delta adversarial fechou `GIT_CONFIG_PARAMETERS`/extras,
  `createEmptyConfigFile` fora do mundo, teste de lock com processo filho real (`LockHolder`),
  fixture dentro do `@TempDir` e truncamento por largura (`VersionText.fit`) nas telas. A
  revisão final adversarial achou o subtítulo da `TelaEsperaScreen` sem `fit` e falta de saída
  na espera; fechados em `8a2a099` com botão **Voltar** na espera, `fit` no título/subtítulo,
  `catch (Throwable)` nos `client.execute` e `ReentrantLock` por mundo no `SnapshotStore` para
  serializar save/restore/lista no mesmo JVM.
- **CI**: `7ecee3e` (`CI Private Files`, `Pack`, `Mod` verdes; runs `52544600803`,
  `52544601381`, `52544601544`), `15259c2` (run `Mod` `52546238590`), `d505220` (`52548394951`),
  `9ae294f` (`52550553318`), `a0b5321` (`52554510871`), `0a6bf1d` (`52555039965`), `abbf3c3`
  (`52555643577`), `697728f` (`52556350470`), `43bc956` (`52556659170`), `5b51f4c`
  (`52556911107`), `f8b992f` (`52557664052`), `d04c3e0` (`52558175395`), `8a2a099`
  (`52559321518`), `3cf361a` (`52559635430`), `5aaa49f` (`52564850325`), `875383a`
  (`52565357565`), `189b2b6` (`52567143725`), `789c1cd` (`52567581739`) e `b649a3a` (31
  testes, runs `52568735131` Mod, `52568735193` Pack, `52568735319` guard): verdes, artefato
  `versoes-jar` (51.689 bytes, sha256
  `4a99feb969dd4c0650143a86bb676dea18992d0e60e9efe2d6bb67f134f152ee`). `3debcb9` falhou no
  compilador (sobrou um `StringArgumentType.getString`); corrigido em `189b2b6`.
- **Teste real no Prism 12.0.0 (2026-12-29)**: primeiro a instância não tinha Fabric API
  (corrigido baixando `fabric-api-0.170.1+26.4.1.jar`); depois, clicar em Singleplayer travava
  na tela de carregamento. O `latest.log` mostrou `UnsupportedOperationException: Unsupported
  predicate: ...VersoesCommand$$Lambda... use vanilla's PermissionProviderCheck or fabric's
  PermissionPredicates instead` no `CommandBox.convertNodePermissionCheck` ao carregar os
  comandos. Causa: a Fabric API 26.4.1 recusa `.requires(predicado comum)` no comando; corrigido
  em `5aaa49f` com `CommandAccess.allowed(...)` checado dentro de `help`/`save`/`list`
  (`/versoes` continua só no singleplayer sozinho) e teste `CommandAccessTest`. Com o jar novo
  (`4ce28f…`), o mesmo clique mostrou o segundo erro: `UnsupportedOperationException: Invalid
  argument type: string()` em `SerializableArgument.castOrThrow` na linha
  `Commands.argument("nome", StringArgumentType.greedyString())` — a Fabric API 26.4.1 rejeita
  o argumento do Brigadier e exige o `StringArgument` do Minecraft. Corrigido em
  `3debcb9`/`189b2b6` com `net.minecraft.commands.arguments.StringArgument.greedyString()` e
  `context.getArgument("nome", String.class)`. O teste real parou nesses dois crashes.
  Depois do jar final (`4a99feb9…`, 31 testes), o dono testou no Prism 12.0.0 e **funcionou**:
  o Singleplayer abriu, o mod carregou e o fluxo básico de telas/versões foi exercitado.
  O dono pediu para deixar o código, comandos e telas em inglês, para uma próxima sessão
  (registrado em P-08; não foi feito agora para não aumentar esta sessão).
- **Não verificado**: P-06 (tempo/consistência em mundo real grande, fluxo pausa → tela de
  espera → servidor, sair da espera antes da tarefa); P-07 (tamanho/GC/locks).
  P-08: tradução para inglês do mod e da interface.
  Restore no menu de pausa sem sair do mundo ficou fora; o restore hoje é na tela inicial
  (mundo fechado), mudança em relação à ideia inicial de sair e reabrir.
- **Fica**: baixar o artefato `versoes-jar` do run final, copiar o jar para `mods/` da
  instância no Prism e testar botões, telas, comandos e o voltar com o mundo fechado (fecha
  P-06); o PR #4 fica para o dono mesclar/testar (texto novo de UI é decisão do dono).

### 2026-12-29 — Sessão 1 (criação do projeto e pack inicial)

- **Pedido**: criar projeto pessoal de Minecraft modular (mods/texturas em módulos no mesmo
  repo), público MIT, no GitHub, com atualização fácil/automática pelo Prism Launcher e
  possibilidade de migrar de versão do Minecraft.
- **Decisão do dono**: nome `oficina`, dono `masterlxz`, Minecraft 26.4.1, Fabric (escolhido
  com base nas medições: Fabric estável; NeoForge beta; Forge sem versão recomendada em
  26.4.1), modularidade em pastas + perfis, GitHub Actions + Pages autorizados. Mods próprios em
  Java só se precisar.
- **Feito**: repo público `masterlxz/oficina` criado (commit inicial `86edf3d`); secret
  scanning/push protection, vulnerability alerts e relato privado ligados pela API; PR #1
  (`fundacao-governanca`) com guard/template/SECURITY; PR #2 (`pack-inicial`) com compositor
  Python, testes, pack inicial 26.4.1 (core Fabric API; `performance`: Sodium, Lithium,
  ImmediatelyFast; `qol`: ModMenu, Placeholder API, Mouse Tweaks, Jade, AppleSkin; perfil
  `padrao`) e workflow `Pack` + Pages. ADR 0001.
- **Auditoria de segurança (commit inicial, 2026-12-29)**: email pessoal nos metadados →
  reescrito o histórico para o noreply do GitHub; bootstrap baixava o instalador "latest" →
  README e workflow passam a fixar `packwiz-installer.jar` v0.5.14 com
  `--bootstrap-no-update --bootstrap-main-jar` e SHA-256 dos dois jars; SHA-256 sem instrução de
  conferência → comando `sha256sum`/`Get-FileHash` no README; promessa de confirmação de
  loader qualificada (P-03); README marcado "em construção" no commit inicial e atualizado no
  PR #2. `project/` público mantido por ser o registro do workspace.
- **Revisões (PR #2)**: `security-auditor` e `adversarial-reviewer` leram o PR e o delta;
  fechados `.pw.toml`/`.jar` fora de `mods/`, `download.mode`/CurseForge, `--out` apagando
  diretório arbitrário (agora só `_site*` com marcador e troca por staging), `packwiz` relativo,
  duplicidade de `mod-id`, symlink em `pack.toml`/perfis/versão, `mods/` só em um nível,
  allowlists de chaves, matriz `core`/`core+módulo`/perfis no build, verificação de índice/hash
  pelo compositor e `.jar` rastreado barrado no CI. `security-auditor` do PR #1 também aprovou
  o delta do guard (falha fechada em erro de ferramenta e `LC_ALL=C`) em `7f86ef9`.
- **CI**: PR #1 `CI Private Files` sucesso (runs 52450312200 e 52451330877 no head `7f86ef9`).
  PR #2 rodada vermelha: `Pack` falhou 30/30 testes do esqueleto (run 52450326439, commit
  `f77a758`); verde com o pack inicial (run 52450586876, `cb4715a7`); verde após revisões
  (run 52452075054, `020be49`, 65 testes); delta final de testes/workflow no commit `c4b762e`
  com `Pack` verde (run 52453175504, 68 testes, matriz provada pelo conteúdo, `.jar` sem caixa;
  deploy pulado por ser PR). Commits seguintes só de registro/doc repetem o mesmo `Pack`.
- **Aplicação (2026-12-29)**: PR #1 mesclado (squash `7271ab5`); `guard` verde na `main`
  (run `52454223794`); ruleset `protect-main` criado (id `30767462`, ativo: `deletion`,
  `non_fast_forward`, `pull_request`, `required_status_checks` → `guard`; bypass só de admin
  via PR) e `sha_pinning_required: true`, lidos pela API; proteção clássica 404 (esperado);
  licença `MIT`, secret scanning/push protection `enabled`, relato privado `{"enabled":true}`,
  `delete_branch_on_merge: true`. Pages criado com `build_type = workflow` antes do merge.
  PR #2 mesclado (squash `fcdc4ed`) depois de trazer a `main` para a branch (head `bb8b830`,
  `guard` + `Pack` verdes); push na `main` rodou `guard` (run `52454587552`, success) e `Pack`
  (run `52454587628`, jobs `test` e `deploy` success). URL pública: `pack.toml` e `index.toml`
  HTTP 200; SHA-256 do `index.toml` `0812cdca0494decb8dbd23585a1f148b9d357f9c9601d1a5ed0781cc8d99343f`
  confere com o `[index].hash` do `pack.toml`; 9 entradas `.pw.toml` no índice. PR do
  workspace #622 mesclado (`c8b8bd9`).
- **Não verificado**: ver `PENDING.md` (P-01 a P-05); P-01 agora é só o primeiro sync/jogo real
  no Prism 12 (Pages já verificado); P-02 nome em marca/pacotes, P-03 diálogo de loader,
  P-04 resource pack como pasta, P-05 migração de versão.
- **Fica**: você abre o Prism conforme o README (instância Fabric 26.4.1, dois jars com hash
  conferido, comando de pré-lançamento); mudanças de mods/perfis são pedidas pelo chat.
