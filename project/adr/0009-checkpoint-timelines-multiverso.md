# 0009: Checkpoints multiverso — `Main` sempre atual, timelines laterais e excluir commits

**Data:** 2026-12-30. **Status:** aprovado pelo dono (plano da Fatia 1 aprovado em 2026-12-30:
"sim"; plano da Fatia 2 aprovado em 2026-12-30; Fatia 3 aprovada em 2026-12-30 com a opção 1
— captura automática do mundo sem UI, PNG em `.git/checkpoint-meta/screenshots/<hash>.png` e
miniatura no cartão —, checkbox "Take screenshot" marcada por padrão e os textos recomendados:
"Take screenshot" e "Checkpoint saved, but the screenshot could not be saved: <erro>.";
Fatia 4a aprovada em 2026-12-30 com "segue a recomendação": reabrir o mundo automaticamente com
o resultado no chat e os textos in-world recomendados).
Substitui partes dos ADRs 0002, 0003 e 0004 (linha
única sem branches, commits
automáticos de restore e comandos `/checkpoint`).

**Nota (Sessão 49, P-23, PR #606 — edição local):** o nome exibido de um checkpoint pode ser
editado sem reescrever o commit, em `.git/checkpoint-meta/names` (linhas `<hash><TAB>nome`,
hash completo de 40/64 hex minúsculo, um nome por hash via `validateName`, arquivo ≤1 MiB,
escrita atômica em temporário aleatório, falha fechada em pasta/arquivo/symlink/formato inválidos;
limpeza de rótulos de hashes fora das timelines (main e laterais) no Delete, na mesma passada em
que as screenshots são limpas — a limpeza de PNG existente segue usando `rev-list --all`). O rótulo vale em
`listCheckpoints` (Main e lateral), `checkpointAt` e `resolveCheckpoint`; o commit e o histórico
não mudam, então o assunto original continua no `git log`, mas deixa de resolver por nome depois
da edição (só rótulo, hash ou prefixo); rótulos duplicados são permitidos (como nomes no Save).
A foto de um checkpoint existente pode ser substituída por uma nova captura (`<hash>.png`
sobrescrito, sem backup e sem mudar o hash). A edição remota (servidor Crafty) usa o mesmo
metadado pelo protocolo `EDIT` (kind 10) com feature 4 no `CAPABILITY`: o servidor valida hash
de checkpoint de Main/lateral, nome e preview 320×180 ≤ 256 KiB, e aplica as mesmas regras de
resultado parcial da edição local (texto fica se a foto falhar; só foto falhando não diz
"Checkpoint updated").

## Contexto

O ADR 0002 nasceu com uma linha única e sem branches: todo restore gravava
`Before going back to <nome>` (mudança pendente) e `Back to: <nome>` em cima do mesmo histórico.
O dono voltou para um checkpoint antigo, continuou jogando e pediu "tipo um multiverso": voltar
para uma versão passada deve preservar o futuro antigo em outra linha do tempo, sem gravar
commits automáticos, e ele quer escolher em qual linha jogar. Também pediu para excluir commits
(em cascata), renomear timeline, editar/excluir pela tela nas próximas fatias e remover os
comandos `/checkpoint`.

## Decisão (Fatia 1, este PR)

- **`main` é sempre a timeline atual** (`refs/heads/main`, `HEAD` simbólico obrigatório). Os
  futuros alternativos ficam em timelines laterais em
  `refs/checkpoint/timelines/t<N>` (id `t1`, `t2`, …), com nome de exibição editável em
  `.git/checkpoint-meta/timelines` (linhas `id<TAB>nome`, linha única ≤200, sem duplicado
  case-insensitive; `Main` e nomes com formato de id `tN` são reservados; o arquivo é apagado
  quando não há laterais). O store expõe `Main` como a atual e as laterais com seus nomes
  (`listTimelines`); a tela repaginada/seletor fica para a Fatia 2. Metadado/refs são validados
  a cada operação em `validateAndSanitizeOwnRepo` (falha fechada em arquivo/symlink estranho,
  ids/nomes inválidos ou refs que não batem com o metadado).
- **Voltar para checkpoint antigo** (hash diferente do topo da `main`): cria a timeline lateral
  auto-nomeada `Timeline N` apontando para o topo antigo, move `main` para o checkpoint
  escolhido e aplica os arquivos com `read-tree --reset -u` seguido de
  `git clean -fdx -e session.lock` (arquivos novos/não rastreados desde o último checkpoint são
  removidos; `session.lock` fica). **Nenhum commit automático** (`Before going back to`/`Back to:`
  não existem mais). Voltar para o próprio topo só reaplica os arquivos e descarta mudanças não
  salvas (sem fork). O mundo fechado/lock de sessão continua obrigatório para restore/troca.
  Se o `read-tree`/`clean` falhar, o rollback restaura refs e arquivos ao checkpoint anterior —
  as mudanças não salvas também são descartadas nesse caminho de erro (limite explícito), e a
  mensagem de erro diz isso. A confirmação na tela (mesmo antes da repaginada) avisa que
  mudanças não salvas serão descartadas e que o topo anterior vira timeline lateral.
- **Trocar timeline:** o topo atual da `main` vira timeline lateral nova (auto-nomeada) e a
  lateral escolhida é consumida: `main` passa a apontar para o topo dela e os arquivos são
  aplicados. Sem commits. A lateral escolhida deixa de aparecer como lateral (virou `Main`).
- **Renomear timeline:** só laterais; `Main` não renomeia. Valida nome (vazio, controle, >200,
  `Main` e formato `tN` reservados, duplicado) e grava o metadado atomicamente; refs/commits/
  arquivos intactos. Renomear não pega `session.lock` (só mexe no metadado, não nos arquivos).
- **Nomes de timeline (P-18, 2026-12-31):** busca por nome, duplicidade, checagem de `Main` de
  consulta e auto-nome (`Timeline N`) usam uma chave única `toLowerCase(Locale.ROOT)`
  (`CheckpointStore.timelineNameKey`, também usada pelo Rename remoto). A reserva de `Main` é
  mais estrita e rejeita também o que `equalsIgnoreCase("Main")` equipara (`maın`, `maİn`,
  `MAıN`). A chave não dobra confusáveis que `equalsIgnoreCase` iguala mas o lowercase não
  (ex.: `I`/`ı`, `σ`/`ς`): esses nomes podem coexistir e cada chave resolve sem ambiguidade a sua
  lateral, mas a tela pode mostrar abas semelhantes — limite conhecido, fora do escopo do P-18.
- **Excluir commits (sem excluir timeline):** excluir um checkpoint da timeline atual move
  `main` para o pai dele, removendo ele e todos os mais novos (truncar). Excluir o primeiro
  commit esvazia a timeline (`main` fica sem commits e o próximo Save cria a raiz; lateral
  escolhida vira `Main` vazia). Arquivos do mundo no disco não mudam; objetos git só saem do
  disco com `gc` (P-07). Excluir também não pega `session.lock` (só mexe em refs e apaga PNGs
  órfãos e temporários `.png.tmp`, serializado pelo lock por mundo no processo); restore/troca
  continuam exigindo o mundo fechado.
- **Sem comandos:** `CheckpointCommand`, `CheckpointAccess` e seus testes foram removidos;
  `/checkpoint` não é registrado. `PendingRestore`/`CheckpointServer` permanecem no código para
  a fatia do servidor dedicado (comandos não voltam; a tela remota virá depois).
- **Compatibilidade:** mundos já versionados abrem iguais; o histórico linear vira `Main` (sem
  migração). Os antigos checkpoints `Before going back to`/`Back to:` continuam como commits
  normais do histórico. `.git/versoes-oficina`/`versoes-hooks` legados seguem aceitos.
- **Fora desta fatia (fatias seguintes aprovadas em conversa):** repaginada da tela no ESC
  dentro do mundo com timeline visível/Current com check ou borda brilhante, popup de Save com
  nome e screenshot opcional (Fatia 3), seletores/renomear/excluir na UI, voltar/trocar
  in-world (sair para o título → aplicar → abrir de novo), e servidor dedicado (Fatia 4).

## Decisão (Fatia 2, este PR)

- **Tela repaginada (`CheckpointTimelineScreen`):** abas no topo para `Main` e as timelines
  laterais (4 por página; `<`/`>` quando há mais), 3 checkpoints por página, `Current` na `Main`
  com borda verde (`CARD_BORDER_CURRENT`) e o topo de uma lateral sem `Current`. A tela do ESC
  (mundo aberto) usa a mesma tela.
- **Aba de timeline lateral:** mostra os commits da lateral em leitura (novo
  `CheckpointStore.listCheckpoints(timelineIdOrName)`: aceita `Main`/id/nome, resolve lateral
  pelo metadado e ref, lança `There are no checkpoints in this world yet.` para lateral em mundo
  sem `.git` (sem criar repo) e `Could not find timeline` para desconhecido num mundo versionado) e oferece `Rename` (abre `RenameTimelineScreen` com caixa e `Save`/`Cancel`;
  valida com `validateTimelineName` e chama `renameTimeline`; erros ficam na tela com o texto
  digitado) e, com o mundo fechado, `Switch to this timeline` (confirmação avisa se o topo atual
  da Main será guardado como lateral nova e que mudanças não salvas são descartadas;
  `switchTimeline` consome a lateral escolhida e a tela recarrega em `Main`; se a lateral já
  está no mesmo commit do topo da Main, o aviso não promete lateral nova). A confirmação aparece
  num painel sobre a área dos cartões, com botões em faixa própria (`height - 52`) para não
  coincidir com a linha de ação (`height - 28`) e um duplo clique não confirmar a ação.
- **Validação de nomes:** `validateName` e `validateTimelineName` passam a rejeitar `§` e
  caracteres Unicode de formatação (`Cf`, como os de bidirecionalidade), para um nome não
  forjar o rótulo na tela; nomes antigos com esses caracteres (metadado de timeline) falham
  fechado como metadado inválido, e assuntos de commits já existentes são limpos na leitura
  (`CheckpointText.cleanDisplay`) antes de aparecer em cartões/confirmações.
- **Excluir commits:** na `Main`, com um checkpoint selecionado, `Delete commits` pede
  confirmação em cascata (remove o escolhido e os mais novos; avisa que os arquivos do disco não
  mudam e que esvaziar a Main deixa o próximo Save criar a raiz do zero). Funciona também com o
  mundo aberto (o store só move a ref `main`, serializado pelo lock por mundo).
- **Estado das confirmações:** `TimelineUiState` (puro, testado em JUnit) guarda timeline
  visualizada, páginas, seleção e confirmação pendente (`RESTORE`/`DELETE`/`SWITCH`); trocar de
  aba/página ou perder a seleção no `clamp` zera seleção/confirmação de checkpoint; `Cancel` só
  tira a confirmação; a tela fica sem botões (`busy`) durante a operação, ignora Esc e a
  conclusão substitui a tela por uma nova com a mensagem. Abas e cartões são desenhados e
  clicáveis fora dos widgets (hit-test em `TimelineLayout`); os botões de ação aparecem só
  quando habilitados.
- **Fora da Fatia 2 (próximas fatias):** screenshot no Save (Fatia 3), voltar/trocar in-world
  (sair para o título → aplicar → abrir de novo) e servidor dedicado (Fatia 4).

## Decisão (Fatia 3, este PR)

- **Checkbox no Save:** com o mundo aberto, `SaveCheckpointScreen` ganha a caixa
  "Take screenshot", **marcada por padrão**, escondida quando o mundo está fechado (o Save vem
  da tela inicial, onde não há frame do mundo para capturar). O nome continua sendo validado
  antes de qualquer captura.
- **Captura do mundo sem a UI:** a captura é pedida ao clicar em Save e acontece no frame
  seguinte, por um mixin em `GameRenderer` (`@Inject` antes de `GuiRenderer.render()`), quando o
  mundo já foi desenhado e a GUI ainda não; usa `Screenshot.takeScreenshot(mainRenderTarget)`.
  O PNG é codificado (`NativeImage.writeToFile`) numa thread virtual e passado ao save; um
  `CheckpointScreenshotCapture` estático guarda um único pedido pendente. Se o frame/callback
  não chegar em 100 ticks, o pedido é cancelado e o Save segue sem screenshot com o aviso de
  timeout. O mixin fica num config de cliente (`checkpoint.mixins.json`), fora do código
  servidor.
- **Onde o PNG mora:** `.git/checkpoint-meta/screenshots/<full-hash>.png`, um PNG por commit,
  **fora do conteúdo versionado** — `git add -A` não o vê, então salvar o screenshot não cria
  commit nem muda o hash do checkpoint; a pasta viaja junto com o mundo. O `CheckpointStore`
  valida hash (40/64 hex minúsculo), assinatura PNG (`89 50 4E 47 0D 0A 1A 0A`), cabeçalho
  IHDR (CRC, bit depth/color type, dimensões até 16 384 e até 16 777 216 pixels), tamanho até
  32 MiB e `IEND` (não valida o conteúdo dos pixels: o decode fica no cliente); symlink cai no
  `rejectSymlinksUnder` do `.git` e `!isRegularFile(NOFOLLOW)` recusa diretório/FIFO; grava
  com temporário + `ATOMIC_MOVE` (fallback sem atomic). `readScreenshot` é estrito e
  `readScreenshots` isola erro por hash no lote; a proteção de symlink cobre symlink
  pré-existente, não a troca concorrente de `checkpoint-meta`/`screenshots` por outro processo
  local entre a checagem e a escrita (mesmo modelo dos metadados de timeline).
- **Falhas e casos sem mudança:** se o mundo não mudou desde o último checkpoint, o Save
  continua devolvendo `Nothing changed since the last checkpoint.` e o screenshot é descartado
  (não anexa ao topo existente). Se a captura ou a gravação do PNG falhar depois de criar o
  checkpoint, o checkpoint **continua salvo** e a mensagem é `Checkpoint saved, but the
  screenshot could not be saved: <erro>.`. Excluir commits apaga os arquivos regulares
  `<40|64 hex>.png` de hashes que não ficaram alcançáveis por nenhuma ref (`rev-list --all`:
  Main e laterais; P-07, fatia de limpeza) e também `<40|64 hex>.png.tmp` (temporários de
  crash) mesmo com hash vivo e mesmo se o `rev-list` falhar (o `rev-list` só é consultado se
  houver `.png`; se falhar, só os `.png` ficam). O temporário pressupõe um processo no mundo
  (modelo do ADR 0009); `screenshots` não-normal é ignorado pela limpeza (não seguido),
  `checkpoint-meta` não-normal já é recusado antes pelo validate, e falha de limpeza só loga,
  sem desfazer o delete.
- **Miniatura na timeline:** o cartão que tem screenshot mostra um PNG 32×18 à direita
  (`TimelineLayout.thumbnailX/thumbnailY`, texto com `textMaxWidth` menor) e o cartão sem
  screenshot fica igual. O cliente lê, decodifica (`NativeImage.read`) e faz o crop central
  16:9 (`ScreenshotGeometry.centerCrop`) reduzindo para 32×18 **na thread virtual**; a thread
  de render só recebe a miniatura pronta e registra a textura via
  `TextureResources.from2dImage` + `ExternalTextureProvider` (`TextureManager.registerProvider`);
  a miniatura é desenhada com `GuiPipeline.TEXTURED`. A `CheckpointStore.readScreenshots`
  valida o repositório uma vez para a página inteira e isola erro por arquivo (um PNG inválido
  não derruba os válidos); falha de carregamento repõe o estado da tela. Trocar de página/timeline ou fechar a
  tela libera as texturas (`TextureManager.release(id)` e depois `TextureResources.close()`,
  porque `ExternalTextureProvider.releaseTexture` é no-op) e invalida leituras antigas por
  token (o worker confere o token antes do lote e antes de decodificar cada arquivo).
- **Fora da Fatia 3 (próximas fatias):** voltar/trocar in-world e servidor dedicado (Fatia 4).

## Decisão (Fatia 4a, este PR)

- **Voltar/trocar com o mundo aberto (singleplayer):** `TimelineUiState.canGoBack/canSwitch` não
  dependem mais de `worldClosed`; a tela do menu de pausa mostra **Go back to this checkpoint** e
  **Switch to this timeline** como na tela do título. `worldClosed` continua distinguindo a
  origem (tela de mundos no título x menu de pausa) para o Save/screenshot e para a confirmação.
- **Fluxo in-world:** confirmar RESTORE/SWITCH com o mundo aberto fecha o mundo pelo caminho
  vanilla (`Minecraft.disconnectFromWorld(ClientLevel.DEFAULT_QUIT_MESSAGE)` = salvar e sair
  para o título, que bloqueia até o `IntegratedServer` encerrar e soltar `session.lock`), mostra
  uma tela de espera sem Esc/botões e roda `restoreCheckpoint`/`switchTimeline` na thread
  virtual, como já era no mundo fechado. Em sucesso reabre o mundo pelo fluxo vanilla
  (`createWorldOpenFlows().openWorld(<pasta do mundo>, onFail = voltar ao título e limpar o
  aviso)`), usando o nome da pasta (`worldDir.getFileName()`), não o nome exibido;
  `worldClosed=true` (tela de mundos) continua mostrando o resultado na própria tela de
  timeline, sem sair do título.
- **Resultado e erro:** o resultado do sucesso (inclusive o nome da lateral guardada) fica
  armado em `JoinNotice` e é mostrado no chat uma vez ao entrar no mundo reaberto
  (`ClientTickEvents.END_CLIENT_TICK` + `LocalPlayer.sendSystemMessage`); se outro mundo for
  carregado antes, ou se uma `TitleScreen` for inicializada depois (inclusive os caminhos de
  falha de `createWorldAccess` que voltam ao título sem chamar o `onFail`), o aviso é
  descartado. Se o store falhar depois de sair (ele faz rollback), a tela `TimelineActionScreen`
  no título mostra o erro em vermelho com **Open world** e **Back to title**. Se o `disconnect`
  falhar antes de zerar o servidor singleplayer (mundo ainda aberto), o erro fica na tela de
  timeline; se `disconnectFromWorld` retornou (mundo fechado, `leftWorld`) e a tela de espera
  falhar, a tela de erro no título aparece com **Open world**; se a falha for um teardown
  parcial (`singleplayerServer` já nulo mas `disconnectFromWorld` não retornou), a tela de erro
  no título mostra só **Back to title** (sem **Open world**, mundo não garantidamente fechado).
- **Textos novos (in-world):** a confirmação avisa que o jogo vai sair do mundo, aplicar e
  reabrir o mundo (restore: `The game will leave the world, apply the checkpoint and reopen the
  world.`; switch: `The game will leave the world, apply this timeline and reopen the world.`),
  mantendo o aviso de mudanças não salvas. A dica antiga "Leave the world to go back or switch
  timelines..." sai da tela.
- **Fora da Fatia 4a:** servidor dedicado/tela remota (Fatia 4b).

## Decisão (Fatia 4b-1, este PR)

- **Servidor dedicado (Etapa 2, ADR 0004):** primeira fatia da tela remota sem comandos: no
  menu de pausa, conectado a um servidor dedicado com o mod (e fora de LAN), **Checkpoints** abre
  a timeline remota com abas/paginação do mesmo layout, listando timelines/checkpoints via
  payloads Fabric (`LIST`) e oferecendo **Save checkpoint** (`SAVE`, sem screenshot) na `Main`;
  laterais em leitura só com **Close**. Permissão `COMMANDS_GAMEMASTER` conferida no servidor a
  cada pedido; `Save` chama `saveEverything` + `CheckpointStore.saveCheckpoint` na thread do
  servidor; protocolo versionado/em chunks com tetos e `requestId` (respostas antigas ignoradas,
  limpeza no disconnect). `worldClosed`/local/screenshots ficam iguais no singleplayer e na tela
  de mundos. Fora desta fatia: Go back/Switch remotos (pendente no stop), Rename/Delete
  remotos, miniaturas/screenshot remotos e esconder o botão de não-op.

## Decisão (Fatia 4b-2, este PR)

- No servidor dedicado, **Go back** e **Switch** remotos (ADR 0004) apenas agendam no
  `pending-restore.txt` v2 (`action=restore`/`action=switch`); no `SERVER_STOPPED` o applier
  chama `restoreCheckpointByHash` ou `switchTimeline`, com as mesmas regras do ADR 0009
  (preservar o topo da Main como lateral, consumir a lateral no Switch, rollback/fail-closed).
  Rename/Delete remotos ficam para 4b-3 (ver a seção da Fatia 4b-3 abaixo).

## Decisão (Fatia 4b-3, este PR)

- No servidor dedicado (ADR 0004), **Rename** remoto só grava o metadado de nome (id canônico
  `tN` de uma lateral, nome validado e único, Main recusada) e **Delete** remoto apaga commits
  em cascata na Main (hash canônico; exige o `mainTopHash` visto no LIST e recusa com
  `The checkpoint list changed. Reopen Checkpoints and try again.` se a Main mudou desde a
  lista); os dois executam na hora no servidor, sem pendente/restart, porque não tocam nos
  arquivos do mundo (refs/metadado). Miniaturas/screenshot remotos ficavam para a próxima
  fatia; o esconder o botão de não-op saiu na Fatia 4b-4a (este PR): o botão **Checkpoints** do
  menu de pausa só aparece para op, depois do handshake `CAPABILITY` (ADR 0004); na 4b-4b o Save remoto
  ganhou screenshot opcional (preview 320×180) e a lista remota ganhou miniaturas 32×18
  (`THUMBNAILS`), ver ADR 0004.

## Alternativas descartadas

- **Excluir timeline como botão próprio:** o dono preferiu só excluir commits em cascata; apagar
  o primeiro commit já esvazia/apaga a timeline.
- **Commit automático no restore (`Back to:`/`Before going back to`):** decisão explícita do
  dono ("não quero nenhum commit automático, quero que a pessoa faça seus commits"); mudanças
  não salvas são descartadas com aviso na confirmação.
- **Timeline atual ganhando nome próprio a cada fork:** o dono quer que a timeline jogada seja
  sempre `Main` e as antigas virem laterais cópia do ponteiro.
- **Uma pasta de mundo por timeline:** duplica o mundo e sai do `.git` dentro do mundo.
- **Manter `/checkpoint` no singleplayer/servidor:** o dono pediu para remover os comandos;
  servidor dedicado fica para fatia própria.
- **Screenshot por escolha de PNG em `screenshots/` ou sem miniatura:** a opção recomendada
  (e escolhida pelo dono) foi captura automática do mundo + miniatura; escolher arquivo exige
  passo extra (F2 antes) e só guardar o PNG não mostra nada na tela.

## Consequências

- Operações de refs (`update-ref`) ordenadas com rollback; se o `read-tree` falhar, a `main` e
  os arquivos voltam ao checkpoint anterior e a lateral temporária é limpa; se o rollback também
  falhar, a lateral com o topo antigo é preservada e a mensagem de erro aponta o nome dela.
- Falha de escrita do metadado ou de `update-ref` no meio de uma operação é compensada
  (ref/metadado restaurados ou troca mantida com os dois consistentes). Se o processo morrer
  (`kill -9`/queda de energia) exatamente entre a escrita do metadado e a do ref, refs e
  metadado podem ficar divergentes e as operações de timeline falham fechado até remoção manual
  da linha/ref órfã; não há perda de commits.
- Reset/troca descartam mudanças não salvas e arquivos não rastreados (sem backup automático),
  inclusive no rollback de uma falha; a confirmação na UI avisa.
- Os objetos git excluídos não liberam espaço em disco até `git gc` (os PNGs órfãos saem na
  exclusão; desde a Sessão 38, PR #515, Save com mudanças e Delete chamam `git gc --auto --quiet`
  best-effort com os limiares padrão do git; P-07 continua valendo para medição/limiar/lock).
- Testes JUnit com git real cobrem o store (fork, troca, renomear, excluir, rollback, metadata
  corrompida/symlink; na Fatia 2 também `listCheckpoints` de lateral/Main/desconhecida); layout,
  cores, textos e `TimelineUiState` têm JUnit puro; a tela Minecraft em si e o uso no Prism
  ficam para as próximas fatias (P-06).

## Não verificado

- Fatia 1: nada de UI nova/Prism (o código de tela foi só ajustado às mensagens novas).
- Fatia 2: nada da tela nova no Prism (abas, borda de `Current`, Rename, Switch, Delete e textos
  em 427x240); a fiação da tela (cliques, botões, threads virtuais, `loadToken`) só é coberta
  pelo compilador/CI; `listCheckpoints` de lateral é coberto por git real em JUnit.
- Fatia 3: nada da captura/miniatura/checkbox no Prism 26.4.1; o mixin `GameRenderer` (alvo
  `render()V` antes de `GuiRenderer.render()`) e o carregamento das texturas só têm a prova do
  compilador/CI; o store (`saveScreenshot`/`readScreenshot`: hash, PNG, tamanho, symlink, não
  entrar no commit), o layout da miniatura e o cálculo de crop têm JUnit; a limpeza de PNGs
  órfãos ao excluir commits tem JUnit (Sessão 24, PR #348), mas o tamanho real da pasta, o
  limite de 32 MiB/pixels, o custo real do decode em mundo grande e a troca concorrente
  (TOCTOU) de `checkpoint-meta`/`screenshots` por outro processo local não são medidos em mundo
  real.
- Fatia 4b-2: nada do Go back/Switch remotos no Crafty/Prism real (agendamento, restart e
  aplicação no stop; ver ADR 0004 e P-10); protocolo/applier/pendente têm JUnit.
- Fatia 4a: nada do fluxo no Prism 26.4.1 (sair, aplicar, reabrir e mensagem no chat; tela de
  erro com Open world/Back to title); a fiação (`disconnectFromWorld`, `createWorldOpenFlows`,
  evento de tick do Fabric API, `LocalPlayer.sendSystemMessage`) só tem compilação/CI e leitura
  do bytecode/API; os textos de `CheckpointText`, `TimelineUiState` e o estado do `JoinNotice`
  têm JUnit; a tela `TimelineActionScreen` (desenho, botões, Esc na espera) não tem teste.
  Quando o rollback do store também falha, a mensagem pede para conferir a pasta e a tela de
  erro ainda oferece **Open world** (o plano aprovado pedia Open world/Back to title; o aviso
  vermelho fica visível antes do clique). O caminho de erro do store dentro de
  `client.execute` chama `setScreenAndShow` direto (sobreviveu à sugestão de usar o `showError`
  com fallback); uma falha de render nesse ponto fica só no log/erro da task.
- `git gc`/recuperação de lock (P-07) e teste em Windows (CI Linux).
