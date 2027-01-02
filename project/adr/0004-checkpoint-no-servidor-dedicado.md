# 0004: Checkpoints no servidor dedicado (Etapa 1)

**Data:** 2026-12-29. **Status:** aprovado pelo dono (2026-12-29: "pode seguir com a
recomendação" + "gostei da A" + "pode seguir", com servidor Fabric 26.4.1 no Crafty, restore
pelo botão Restart e uso restrito a quem tem cheats/op). Complementa os ADRs 0002 e 0003.
**Nota (Sessão 15):** os comandos `/checkpoint` foram removidos na Fatia 1 do multiverso (ADR
0009); `PendingRestore`/`CheckpointServer` ficam no código para a fatia do servidor dedicado
(com tela remota, sem comandos). **Nota (Sessão 19):** a Etapa 2 começou pela Fatia 4b-1 (tela
remota no menu de pausa: listar timelines/checkpoints e Save, só para op); restore/troca
agendados, Rename e Delete remotos ficam para 4b-2/4b-3. Decisão registrada abaixo.
**Nota (Sessão 20):** a Fatia 4b-2 implementou Go back/Switch remotos: o servidor grava a
ação em `pending-restore.txt` v2 (`action=restore`/`action=switch`) e aplica no `SERVER_STOPPED`
(pendente v1 continua aceito); Rename/Delete remotos, miniaturas/screenshot remotos e esconder
o botão de não-op ficam para 4b-3. Decisão abaixo.
**Nota (Sessão 21):** a Fatia 4b-3 implementou Rename e Delete remotos: o servidor renomeia a
timeline lateral (metadado) e exclui commits da Main (refs) na hora, sem pendente/restart; o
DELETE exige o topo da Main visto na lista e recusa se a Main mudou desde então;
miniaturas/screenshot remotos e esconder o botão de não-op ficam para a próxima fatia. Decisão
abaixo.
**Nota (Sessão 22):** a Fatia 4b-4a escondeu o botão **Checkpoints** de não-op no servidor
dedicado via handshake `CAPABILITY` (o servidor responde `allowed` + `features`; o cliente só
mostra o botão depois de `allowed=true`; timeout de 5 s cai em modo legado para servidor
antigo). Miniaturas/screenshot remotos ficam para a 4b-4b. Decisão abaixo.
**Nota (Sessão 22, Fatia 4b-4b):** a 4b-4b implementou o screenshot opcional no Save remoto
(preview 320×180, até 256 KiB, enviado em chunks) e as miniaturas 32×18 na tela remota
(`THUMBNAILS`); `CAPABILITY` passa a anunciar `FEATURES = 1|2`. Decisão abaixo.
**Nota (Sessão 38, P-07):** Save (com mudanças) e Delete agora rodam `git gc --auto --quiet`
best-effort no `CheckpointStore` sob o lock/`session.lock` depois da operação (falha só loga).
No servidor dedicado isso roda na thread do servidor (o git já era síncrono aqui) e o DELETE
remoto, que tem timeout de cliente de 30 s, pode estourar o tempo enquanto o gc roda depois de
o delete já ter sido aplicado; Save remoto não tem timeout do cliente (WaitingScreen). Limite
registrado em P-07; gc assíncrono/outro timeout ficam fora desta fatia.
**Nota (Sessão 50, P-23, PR #621 — edição remota):** `Kind.EDIT=10`, request
`[hash][nome][flag 0/1][PNG opcional]` (dois argumentos e flag depois das strings; PNG só com
flag 1, 1..256 KiB, preview 320×180), response `EDIT` com `screenshotError` (string ou vazio);
`FEATURE_EDIT=4`, `RemoteCheckpointService.FEATURES=7` (1|2|4). `handleEdit` (atrás do portão
op): hash 40/64 completo em Main ou lateral (percorre as timelines), `validateName`,
`RemoteScreenshot.validate` antes de gravar, mesmas regras de resultado parcial do local pelo
store (`names`/PNG); erro de store vira `unknown error` sem caminho; não chama `saveWorld`.
`RemoteCheckpointClient.edit` manda nome sozinho em `remote_request` e com PNG em chunks no
`remote_upload`; `EditCheckpointScreen` remoto só aparece com `FEATURE_EDIT` (checkbox só com
`FEATURE_SCREENSHOT`), cancela o pedido no `removed()`, usa timeout de captura de 100 ticks e
volta para a mesma timeline. Compatibilidade: kinds 1–9 byte a byte iguais; cliente antigo não
pede 10; servidor antigo anuncia 1|2 e o cliente novo esconde `Edit`. `EDIT` usa o timeout de
lista de 30 s como RENAME/DELETE (diferente de SAVE_SCREENSHOT=0): se o servidor aplicar depois
do timeout, o cliente mostra `Could not edit the checkpoint: unknown error` e a tela de edição
remota fica ocupada sem botão Back até o timeout (limite registrado em P-23). Custo:
cada `EDIT` percorre `listTimelines`/`listCheckpoints` de cada lateral e um `rev-list` no store
na thread do servidor, sem rate limit para op (como DELETE); não medido.

## Contexto

O dono joga de mais de um computador e passou a rodar o mundo num servidor dedicado
administrado pelo Crafty Controller. Quer que os saves fiquem no disco do servidor e que
qualquer computador conectado veja a mesma linha do tempo, mas só quem tem cheats/op pode
mexer nela. O mod atual é só cliente (`environment: client`), lê o mundo local do singleplayer
e não tem como rodar no servidor.

## Decisão (Etapa 1, este PR)

- **Mesmo jar universal:** `fabric.mod.json` passa a `environment: "*"`; o `CheckpointStore`
  atual (que recebe um `Path`) roda no servidor sobre `server.getWorldPath(LevelResource.ROOT)`.
  O entrypoint `main` registra comandos e o ciclo de vida do servidor; o `client` continua só no
  cliente.
- **Permissão por cheats/op:** no servidor dedicado o comando exige jogador presente e
  `player.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER)` (nível 2+, o mesmo
  "cheats/op" do 26.4; o API antigo `hasPermissions(int)` não existe mais no 26.4). Sem isso o
  servidor recusa com `You need cheats to use Checkpoints.`. O singleplayer mantém a regra
  anterior (jogador sozinho no integrated); a tela inicial local não muda.
- **Comandos:** `/checkpoint save <nome>`, `/checkpoint list`, `/checkpoint help` em
  singleplayer e servidor; `/checkpoint restore <nome|hash>` é registrado só no servidor
  dedicado (`selection.includeDedicated`). `save` continua chamando `saveEverything` e
  gravando o commit na thread do servidor (pode congelar por alguns segundos em mundo grande).
- **Restore encenado (nunca ao vivo):** `restore` valida o alvo na lista do servidor
  (`resolveCheckpoint`), grava `PendingRestore` em
  `<serverDirectory>/config/checkpoint/pending-restore.txt` (fora do mundo, para não entrar no
  git) e responde `Restore scheduled. Restart the server to apply it.`. O arquivo tem duas
  linhas (`version=1` e `hash=<40/64 hex minúsculo>`), no máximo 256 bytes, é escrito em
  temporário + move atômico (fallback replace), recusa symlink e arquivo não regular, e o
  restore do pending usa `restoreCheckpointByHash` (hash exato, sem fallback por nome/prefixo).
- **Aplicação na parada (não no start):** no `SERVER_STARTING` o Minecraft 26.4.1 já leu
  `level.dat`/`WorldStem` no `Main` e já segurou `session.lock` antes do evento, então trocar
  arquivos ali deixa memória e disco inconsistentes e falha no lock. O pending é aplicado no
  `ServerLifecycleEvents.SERVER_STOPPED` (depois de os níveis fecharem e o
  `storageSource.close()` liberar o `session.lock`), chamando
  `CheckpointStore.restoreCheckpointByHash` (que salva `Before going back to <nome>` se o estado
  mudou, aplica e registra `Back to: <nome>`, ou só retorna `alreadyAtTarget` se já era o alvo) e
  apagando o pending só no sucesso. O start seguinte já lê o mundo restaurado. Se o pending
  estiver corrompido, o alvo sumiu ou o restore falhar, o log mostra a causa real e o pending é
  mantido para inspeção/remoção manual; se o restore já foi aplicado mas o delete do pending
  falhar, a mensagem diz isso; se o rollback do store também falhar, o log não afirma que o
  mundo ficou inalterado (o admin precisa conferir antes de liberar jogadores, inclusive
  segurando auto-restart do Crafty se houver). Se o servidor cair ou for morto sem
  `SERVER_STOPPED`, o pending fica para a próxima parada graciosa e o start avisa no log.
- **Sem rede/GUI remota nesta etapa:** o cliente conectado não ganha tela nem packet; o
  gerenciamento no servidor é por chat (`/checkpoint ...`) de quem tem cheats. A tela remota
  via payloads Fabric fica para a Etapa 2, com `CheckpointSource` local/remoto.

## Decisão (Etapa 2 / Fatia 4b-1, este PR)

- **Tela remota no menu de pausa:** conectado a um servidor dedicado com o mod (o cliente
  confere `ClientPlayNetworking.canSend`), o menu de pausa ganha **Checkpoints** quando o
  servidor não é LAN (`ServerData.isLan()`); abre a `CheckpointTimelineScreen` em modo remoto
  com o título `Checkpoints — <nome do servidor>` (nome limpo; fallback `Server`). Singleplayer
  e a tela de mundos no título continuam no caminho local; servidor sem o mod não mostra o botão.
- **Protocolo (payloads Fabric, sem comandos):** `checkpoint:remote_request` (C2S: `requestId`
  + corpo binário versionado: `LIST <timelineId>` ou `SAVE <nome>`) e
  `checkpoint:remote_response` (S2C: `requestId`, `chunkIndex`, `chunkCount`, chunk de até
  4096 B). Respostas são quebradas em chunks com teto de 1 MiB (`MAX_RESPONSE_BYTES`); pedido
  limitado a 1 KiB e strings a 2 KiB; listas limitadas a 1024 timelines/8192 checkpoints. O
  cliente remonta por `requestId` (`RemoteResponseAssembler`/`RemoteRequestRegistry`), ignora
  resposta de pedido desconhecido/antigo e limpa pendências no disconnect; `LIST` tem timeout
  de 30 s conferido no tick do cliente, `SAVE` não expira por tempo (o jogador tem o botão
  **Back (the checkpoint is still being saved)**, que cancela a espera e volta à tela anterior;
  o servidor pode concluir depois), há teto de 8 pedidos pendentes (o mais antigo é liberado
  com erro) e a tela cancela o pedido ao fechar (`removed()`). O cliente só aceita resposta de
  `kind` igual ao pedido e saneia/trunca no decode strings de servidor hostil
  (`cleanDisplay`/`truncate`: nome 200, data 64, hash 128, erro 180 code points). Resposta de
  lista grande demais vira erro `The checkpoint list is too large to show here.` (depois do
  prefixo da tela).
- **Servidor (`RemoteCheckpointService` + `CheckpointServer`):** só atende servidor dedicado
  (`isDedicatedServer()`; integrado/LAN é ignorado, sem tocar o mundo); em toda requisição
  exige `player.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER)` (senão
  `You need cheats to use Checkpoints.`). `LIST` lê o `CheckpointStore` de
  `server.getWorldPath(LevelResource.ROOT)` (timeline desconhecida cai em `Main`, como no
  local; `mainTopHash` vem do topo da `Main`); `SAVE` valida o nome com
  `CheckpointStore.validateName`, chama `server.saveEverything(false, true, true)` e
  `saveCheckpoint(name)` na thread do servidor (bloqueia ticks como o save local), devolvendo o
  hash ou vazio quando nada mudou. Pedido malformado é ignorado; erro de validação de nome
  devolve a mensagem fixa do store; erro do store/servidor é logado só no servidor (com stack) e
  o cliente recebe só `unknown error` (não vaza caminho absoluto nem detalhe de arquivo para
  op); a mensagem fixa de nome inválido troca `§` por `section sign` antes de responder.
  Nenhum caminho de arquivo vem do cliente; nomes de commit longos são limpos/truncados na
  resposta (200 code points). `LIST`/`SAVE` rodam sem rate limit/cooldown (op é privilegiado e o
  ADR já aceita o Save bloqueante; rajadas de op podem prender a thread do servidor — decisão de
  produto adiada). `SAVE` lento ou servidor que ignora o `SAVE` não prende o jogador: o botão
  Back na tela de espera cancela só a espera local (o servidor pode commitar depois).
- **Tela remota (4b-1 é leitura + Save):** abas/paginação/layout/`TimelineUiState`/textos
  existentes; sem miniaturas de screenshot; na `Main` só **Save checkpoint** e **Close**, nas
  laterais só **Close** (sem Go back/Switch/Delete/Rename). O Save remoto usa
  `RemoteSaveCheckpointScreen` (nome validado no cliente e no servidor; sem checkbox de
  screenshot; `saving...`; erro do servidor/rede no mesmo padrão `Could not save the
  checkpoint: ...`; sucesso com `Checkpoint saved: "nome" (hash).` ou `Nothing changed since the
  last checkpoint.` via `CheckpointText.saveResult`, compartilhado com o fluxo local).
- **Fora da Fatia 4b-1:** Go back/Switch remotos (agendar `PendingRestore`/ação no stop),
  Rename, Delete commits, screenshots/miniaturas remotas e esconder o botão de não-op (o
  não-op vê `Could not read checkpoints: You need cheats to use Checkpoints.`).

## Decisão (Etapa 2 / Fatia 4b-2, este PR)

- **Go back e Switch remotos no servidor dedicado:** na tela remota (**Checkpoints** no menu de
  pausa, só op/cheats), a `Main` com checkpoint selecionado ganha **Go back to this checkpoint**
  e as laterais ganham **Switch to this timeline**, com a mesma tela de confirmação do local.
  Os textos remotos dizem que o servidor aplica no restart e avisam que mudanças não salvas são
  descartadas (`Go back to checkpoint "<nome>"? The server will apply it when it restarts.
  Unsaved changes will be discarded.` + sufixo de lateral preservada para checkpoint antigo;
  `Switch to "<nome>"? The server will apply it when it restarts. <variante de lateral>
  Unsaved changes will be discarded.`); o resultado é `Going back to "<nome>" scheduled. Restart
  the server to apply it.` ou `Switch to "<nome>" scheduled. Restart the server to apply it.`.
  Rename/Delete remotos, miniaturas/screenshot remotos e esconder o botão de não-op ficam para
  4b-3.
- **Aplicação só no stop/restart:** o servidor não mexe no mundo ao vivo; grava a ação em
  `<serverDirectory>/config/checkpoint/pending-restore.txt` e o cliente mostra o agendamento.
  O `PendingRestoreApplier` roda no `SERVER_STOPPED` (mundo fechado/lock liberado): `restore`
  chama `restoreCheckpointByHash` (preserva o topo atual da Main como lateral e descarta
  mudanças não salvas); `switch` chama `switchTimeline` (consome a lateral escolhida e preserva
  o topo atual da Main como lateral nova — ADR 0009). O log do servidor diz qual ação foi
  aplicada e qual lateral foi preservada; falha mantém o pendente e o mundo como o store deixou
  (rollback/fail-closed do ADR 0009).
- **Arquivo pendente v2 (compatível com v1):** mesmo arquivo `pending-restore.txt`, agora
  `version=2` com `action=restore` + `hash=<40/64 hex>` ou `action=switch` + `timeline=tN` (até 256
  B, escrita atômica via temp, recusa symlink/diretório, id `t[1-9][0-9]{0,8}` e hash minúsculo
  validados); `version=1` (`hash=...`) continua sendo lido como `restore` para servidores com
  pendente antigo. O alvo gravado é o valor canônico lido da Main/laterais reais, nunca a
  string crua do cliente. Pedido novo sobrescreve o pendente anterior (o último vence, como no
  antigo `/checkpoint restore`); um pendente é apagado só quando o applier aplica com sucesso
  (se o delete falhar, a mensagem diz "Restore/Switch applied, but could not delete pending
  action file ..." e o arquivo fica para inspeção; o jogador não cancela pela tela). A recusa de
  symlink/não-diretório cobre só `config/` e `checkpoint/` abaixo do diretório do servidor (não
  ancestrais acima dele, para um servidor em caminho com symlink continuar funcionando); as
  operações são por caminho, então trocar esses diretórios entre a checagem e o I/O é um limite
  local conhecido.
- **Protocolo (sem bump de versão):** `checkpoint:remote_request` ganha `Kind.GO_BACK` (id 3,
  argumento hash de 40/64 hex) e `Kind.SWITCH` (id 4, argumento id `tN`); a resposta de sucesso
  tem o mesmo `kind` e nenhum payload (`Response.scheduled`); `VERSION` continua 1, então
  cliente antigo fala com servidor novo (LIST/SAVE iguais) e cliente novo com servidor antigo
  ignora o pedido e estoura timeout de 30 s como no LIST. Go back/Switch usam o timeout de 30 s
  do LIST no `RemoteRequestRegistry` (SAVE continua sem timeout); durante a espera a tela fica
  ocupada sem cancelar. Toda requisição continua exigindo `COMMANDS_GAMEMASTER`; pedido
  malformado é ignorado; alvo inexistente/inválido devolve mensagem fixa
  `Could not find that checkpoint.`/`Could not find that timeline.`; falha de store/servidor
  loga no servidor e devolve `unknown error` (sem vazar caminho).
- **Cliente:** `RemoteCheckpointClient.goBack/switchTimeline` usam o mesmo registry/fila
  diferida do LIST/SAVE; o resultado/erro abre a tela remota novamente com a mensagem padrão
  (`Could not go back: ...`, `Could not switch timeline: ...`) e a lista recarrega; a mensagem
  de agendamento some ao recarregar/fechar a tela, e o pendente some quando o servidor para e
  aplica (ou o admin corrige/remove o arquivo).

## Decisão (Etapa 2 / Fatia 4b-3, este PR)

- **Rename e Delete remotos executam na hora, sem pendente/restart:** a tela remota (**Checkpoints**
  no menu de pausa, só op/cheats) ganha **Delete commits** na Main com checkpoint selecionado
  (mesma cascata e confirmação do local: apaga o selecionado e os mais novos, avisando quando a
  Main esvazia) e **Rename** nas laterais (mesma tela de rename do local, validando o nome no
  cliente e no servidor; sucesso volta à lista na aba renomeada). Rename só grava o metadado de
  nomes e Delete só move refs, então os dois rodam com o mundo aberto, como no singleplayer
  (`CheckpointStore` serializa por mundo com lock); nenhum toca arquivos de mundo em disco.
- **Protocolo (mesmo `VERSION = 1`):** `Kind.RENAME` (id 5) leva duas strings no corpo (id `tN`
  da lateral + nome novo) e resposta de sucesso com o mesmo kind e sem payload; `Kind.DELETE`
  (id 6) leva duas strings (hash do checkpoint — 40/64 hex — e o `mainTopHash` da Main que o
  cliente viu no LIST) e resposta com `int deletedCount` (≥ 1) + `bool emptied`. Os kinds 1–4
  ficam byte a byte iguais; cliente novo × servidor antigo ignora o pedido e estoura o timeout
  de 30 s (como um kind desconhecido), e cliente antigo fala com servidor novo. RENAME e DELETE
  usam o timeout de 30 s do LIST; durante a espera a tela fica ocupada sem cancelar (com o
  timeout de 30 s como saída).
- **Servidor (`RemoteCheckpointService`):** toda requisição continua exigindo
  `COMMANDS_GAMEMASTER`; não-op recebe `You need cheats to use Checkpoints.` antes de qualquer
  efeito; integrado/LAN é ignorado; pedido malformado é ignorado. RENAME valida o alvo pelo id
  canônico de uma lateral existente (`TIMELINE_NOT_FOUND` para Main, id desconhecido ou string
  fora da forma), valida o nome com `CheckpointStore.validateTimelineName` e recusa nome já
  usado por outra timeline (mesma mensagem fixa do store, limpa e truncada em 180 code points,
  trocando `§` por `section sign`, como o SAVE); o alvo é sempre o id canônico lido do store,
  nunca o nome cru do cliente. DELETE exige que o topo atual da Main bata com o `mainTopHash`
  recebido; se a Main mudou desde a lista (outro op salvou, por exemplo), devolve
  `The checkpoint list changed. Reopen Checkpoints and try again.` (`LIST_CHANGED`) sem apagar
  nada — a cascata não pega commits que o op não viu. Com o topo batendo, valida o hash contra
  os checkpoints reais da Main (`CHECKPOINT_NOT_FOUND` para hash desconhecido, de lateral,
  maiúsculo ou fora da forma), chama `deleteCheckpoint` e relê a lista para reportar `emptied`
  (falha na releitura loga e mantém `emptied=false`, como no local). Falha de store/servidor
  loga só no servidor com stack e devolve `unknown error` (sem vazar caminho). Os handlers
  remotos rodam serializados na thread do servidor (como LIST/SAVE), então a checagem de topo e
  o delete do mesmo pedido não intercalam com outro pedido remoto; RENAME/DELETE, como LIST/SAVE,
  não têm rate limit para op e rodam `git` de forma síncrona na thread do servidor (rajadas de
  op podem prendê-la — decisão de produto adiada).
- **Fora da Fatia 4b-3:** miniaturas/screenshot remotos e esconder o botão de não-op (ficam para
  a próxima fatia).

## Decisão (Etapa 2 / Fatia 4b-4a, este PR)

- **Handshake `CAPABILITY`:** nova kind de pedido `CAPABILITY` (id 7, corpo obrigatoriamente
  com string vazia — argumento não vazio é recusado no encode/decode) e resposta de sucesso
  com o mesmo kind, `bool allowed` e `int features` (máscara de features do servidor;
  `FEATURES = 0` nesta fatia, bits reservados para a 4b-4b). `VERSION` continua 1 e os kinds 1–6
  ficam byte a byte iguais. O portão de `NEED_CHEATS` é `kind != CAPABILITY && !allowed`, então
  `CAPABILITY` passa para o handler mesmo sem permissão: op recebe `allowed=true` e não-op
  recebe `ok=true` com `allowed=false` (não é erro) sem nenhum efeito (não abre repo, não grava
  pending, não chama `saveEverything`); integrado/LAN é ignorado e pedido malformado é ignorado,
  como nos outros kinds. `features` negativo é recusado no encode/decode; o cliente ignora bits
  desconhecidos.
- **Timeout curto da capability:** `CAPABILITY` expira em 5 s (`CAPABILITY_TIMEOUT_NANOS`),
  independente do timeout de LIST (30 s), mesmo com LIST sem timeout; `SAVE` continua sem
  timeout. O resto do registry (limite de pendências, descarte de resposta de kind diferente,
  expiração no tick) é o mesmo.
- **Botão só para op no cliente:** ao abrir o menu de pausa num servidor dedicado com o mod
  (mesmas condições do botão antigo: `canSend`, servidor não nulo e fora de LAN), o cliente pede
  `CAPABILITY` e **só adiciona** o botão **Checkpoints** quando a resposta permite (`allowed=true`)
  ou quando o pedido falha por timeout/rede (`LEGACY`: servidor antigo que não conhece o kind,
  cai no comportamento anterior com o botão visível e sem features). Resposta de erro do
  servidor novo (`ok=false`) é tratada como negada: o callback **remove** o botão daquela tela
  se ele existia. O mapeamento resposta/erro -> estado é `RemoteCapability.apply(...)` (puro,
  testado nas combinações allowed true/false, `ok=false`, `error` e `response=null`). O estado é
  `UNKNOWN -> ALLOWED/DENIED/LEGACY` (`RemoteCapability`), zera no disconnect e é re-pedido a
  cada `AFTER_INIT` da pausa (abertura ou resize): o pedido de capability anterior ainda
  pendente é cancelado antes de enviar o novo (o resize não acumula pendências nem dispara
  eviction). Draw do botão: na **mesma tela** (resize) com estado visível (`ALLOWED`/`LEGACY`)
  o botão é recolocado na hora, sem esperar a resposta; numa **tela nova** (abertura/reabertura)
  só o estado `LEGACY` (servidor antigo) mostra o botão na hora — `ALLOWED` de uma abertura
  anterior não é reaproveitado sem confirmar, porque o jogador pode ter sido deopado. Op/deop no
  meio da sessão: abrir a pausa depois do deop manda o refresh, a resposta negada não mostra o
  botão (e removeria o de uma tela já visível), então vale já na primeira abertura seguinte;
  se o deop acontecer com a pausa aberta, o botão só some no resize seguinte (quando a resposta
  negada chega) ou ao reabrir a pausa; o clique continua recusado pelo servidor com
  `NEED_CHEATS`. O botão não duplica (dedup pelo rótulo `Checkpoints`). `hasFeature` só é usado
  pelos testes nesta fatia; o bitmask fica para a 4b-4b. Singleplayer, LAN e a tela inicial não
  mudam.
- **Compatibilidade:** cliente antigo × servidor novo segue igual (cliente antigo não pede
  `CAPABILITY` e vê o botão como antes; kinds 1–6 intactos; o não-op continua recebendo
  `You need cheats to use Checkpoints.` ao clicar). Cliente novo × servidor antigo: o servidor
  ignora `CAPABILITY` (kind desconhecido) e a **primeira** abertura de pausa da sessão espera
  5 s até o fallback `LEGACY` mostrar o botão; decidido `LEGACY`, as aberturas seguintes e
  resizes mostram o botão na hora (com refresh em segundo plano); não medido em jogo.
- **Limite conhecido do mapeamento de erro:** qualquer erro do pedido `CAPABILITY` vira
  `LEGACY` (botão visível), inclusive resposta malformada/kind divergente de um servidor novo ou
  falha de envio; só a negação explícita (`ok=false` ou `allowed=false`) esconde o botão. O
  impacto é só visual: todo kind de ação continua atrás do portão `COMMANDS_GAMEMASTER` no
  servidor, que responde `NEED_CHEATS`. A eviction por `MAX_PENDING` no resize foi eliminada
  cancelando o pedido pendente anterior.

## Decisão (Etapa 2 / Fatia 4b-4b, este PR)

- **Screenshot no Save remoto (`SAVE_SCREENSHOT=8`):** o `RemoteSaveCheckpointScreen` ganha a
  caixa **Take screenshot** (mesmo rótulo e padrão marcado do local) só quando o servidor
  anuncia `FEATURE_SCREENSHOT` no `CAPABILITY` (servidor antigo continua só com `SAVE`). A
  captura é no cliente (`CheckpointScreenshotCapture`, sem GUI, timeout de 100 ticks como no
  local); o cliente faz center-crop 16:9 e redimensiona para **320×180** PNG, valida com
  `RemoteScreenshot` (PNG válido, 320×180 exato, ≤ 256 KiB) e envia o pedido em chunks no novo
  payload `checkpoint:remote_upload` (`requestId`, `chunkIndex`, `chunkCount`, chunk ≤ 4096 B;
  até 72 chunks = 288 KiB). O pedido `SAVE_SCREENSHOT` leva `[nome][bytes do PNG]` (string do
  nome como no `SAVE`); a resposta é `saveHash` (pode ser nulo) + `screenshotError` (string
  limpa/truncada em 180 ou nula). `VERSION=1` e os kinds 1–7 ficam byte a byte iguais.
- **Validação e gravação no servidor:** `RemoteUploadAssembler` (puro) remonta por jogador com
  até 4 uploads pendentes e limpa no disconnect (e descarta malformado/fora dos tetos;
  `CheckpointServer` só aceita upload de op, no servidor dedicado). `handleSaveWithScreenshot`
  valida o nome como no `SAVE`, chama `saveEverything`, salva o checkpoint e, **só se o hash
  for não nulo**, valida o PNG com `RemoteScreenshot` e grava em
  `.git/checkpoint-meta/screenshots/<hash>.png` (formato fora do commit, como no local). Se o
  screenshot falhar (PNG inválido, dimensão errada, gravação), o checkpoint fica salvo e a
  resposta traz `screenshotError` com uma das mensagens existentes de validação (`The checkpoint
  screenshot is not a valid PNG image.` para PNG inválido/nulo, `The checkpoint screenshot is
  too big.` para >256 KiB ou dimensão diferente de 320×180 — a regra de dimensão reusa o texto
  de tamanho em vez de criar texto novo); outras
  falhas de store/I/O (que podem conter caminho absoluto do servidor) só são logadas no servidor
  e viram `unknown error` na resposta (`screenshotErrorMessage`, allowlist das duas mensagens de
  validação); se o hash for vazio ("Nothing changed"), nenhuma screenshot é validada nem
  gravada, como no local.
- **Mensagem de falha espelha o local:** o cliente mostra `CheckpointText.saveResult` no
  sucesso, `CheckpointText.screenshotFailed` (novo overload de `String`, mesmo texto do local:
  `Checkpoint saved, but the screenshot could not be saved: <erro>.`) para `screenshotError` ou
  para falha de captura/preparo no cliente (qualquer falha que deixe `screenshot` nulo — captura
  com erro, preparo/recorte/validação que falhou, timeout de 100 ticks ou captura já em curso —
  ainda salva pelo `SAVE` comum), e os mesmos textos de erro de `SAVE` (`Could not save the checkpoint: ...`) para
  falha do pedido. `Back (the checkpoint is still being saved)` continua cancelando só a espera
  local; o servidor pode terminar o save/upload depois.
- **Miniaturas na tela remota (`THUMBNAILS=9`):** o pedido leva até 3 hashes 40/64 hex
  separados por vírgula (mais de 3 tokens → erro genérico `unknown error`; token inválido ou
  desconhecido é ignorado; duplicado é removido; vazio devolve lista vazia). A resposta leva até
  3 pares `(hash, PNG)` com cada PNG ≤ 256 KiB (o total máximo 3×256 KiB = 768 KiB cabe no teto
  de 1 MiB da resposta em chunks); o servidor lê `CheckpointStore.readScreenshots(hashes,
  RemoteScreenshot.MAX_BYTES)` (teto por arquivo na leitura, sem alocar até 32 MiB) e só inclui
  arquivo que passa `RemoteScreenshot.validate` (arquivo > 256 KiB ou com dimensão errada é
  omitido com log; erro por arquivo é logado sem derrubar a página). O encode e o decode de
  `THUMBNAILS` também validam cada PNG com `RemoteScreenshot.validate` (formato, dimensão 320×180
  e tamanho ≤ 256 KiB) antes de `NativeImage.read` no cliente; o conteúdo PNG ainda é decodificado
  na virtual thread com try/catch e log (`decodeScreenshotThumbnail`). O cliente
  (`CheckpointTimelineScreen`) pede as miniaturas da página visível quando
  `FEATURE_THUMBNAILS` está no `CAPABILITY`, com token/cancelamento próprios e limpeza no
  `removed()`, decodifica/reduz para 32×18 na virtual thread e registra as texturas pelo mesmo
  caminho do local; falha só loga (como no local); servidor sem a feature não recebe o pedido.
- **Features e compatibilidade:** `RemoteProtocol.FEATURE_THUMBNAILS = 1`,
  `FEATURE_SCREENSHOT = 2`, `RemoteCheckpointService.FEATURES = 3`. Cliente antigo × servidor
  novo: kinds 1–7 intactos; cliente antigo nunca pede 8/9 e não tem checkbox/miniaturas. Cliente
  novo × servidor antigo: `CAPABILITY` responde `features = 0` (ou cai em `LEGACY`), então não
  mostra checkbox nem pede `THUMBNAILS` (nada de timeout extra de 30 s) e a tela remota fica
  como na 4b-4a. Não medido em jogo.
- **Limites conhecidos:** o arquivo remoto é um preview 320×180 (não full-res como o local; é o
  que a miniatura 32×18 mostra); screenshots remotas continuam fora do `git gc` e sem limpeza
  (P-07); upload pendente no assembler expira por ociosidade em 2 min (`PENDING_TIMEOUT_NANOS`)
  e, com os 4 pendentes ocupados, um pedido novo descarta o mais antigo (cleanup no disconnect
  também); memória limitada por 4 uploads × 288 KiB; `SAVE_SCREENSHOT` roda `git` na thread do
  servidor como `SAVE`, sem timeout no cliente (o Back cancela só a espera local), e uma recusa
  do assembler responde erro `unknown error` em vez de silenciar (para não-op, responde
  `NEED_CHEATS` uma vez, só no primeiro chunk); falha ao gravar screenshot não desfaz o
  checkpoint (decisão do dono, igual ao local); `THUMBNAILS` só devolve arquivos existentes e
  válidos, sem mensagem própria quando o arquivo é omitido; o timeout/evicção do assembler não
  avisa o cliente (um upload que expira no meio só é cancelado pelo Back da tela; o `SAVE_SCREENSHOT`
  segue sem timeout de cliente como o `SAVE`).

## Alternativas descartadas

- **Checar permissão só no cliente (sem handshake):** descartado; o cliente não tem o conjunto
  de permissões do servidor e o API antigo `hasPermissions(int)` não existe no 26.4 (ver acima).
- **Mandar capability num push no join:** descartado; não refresca op/deop no meio da sessão
  sem outro evento, e pedir na abertura da pausa é sempre fresco e simples.
- **Subir `VERSION` para 2:** descartado; quebraria cliente antigo × servidor novo em LIST/SAVE,
  que hoje são compatíveis.
- **Switch remoto como restore pelo topo da lateral:** descartado; não consome a lateral
  escolhida e a deixaria viva como lateral duplicada (ADR 0009).
- **Auto-restart do servidor ao agendar:** descartado; o mod não derruba o servidor (kick de
  jogadores, depende do Crafty); o restart segue manual/Crafty como na Etapa 1.
- **Segundo arquivo de pendente para Switch:** descartado; dois pendentes poderiam disputar o
  stop; o formato v2 no mesmo arquivo lê o v1.
- **Restore ao vivo com o servidor rodando:** o mundo está carregado e segura o `session.lock`;
  trocar arquivos por baixo do servidor corrompe chunks/mundo e o próprio store recusa com o
  lock. Descartado; o Restart do Crafty fecha o mundo e o `SERVER_STOPPED` aplica com o mundo
  fechado.
- **Aplicar no `SERVER_STARTING`:** foi o primeiro desenho, mas no 26.4.1 o `Main` já leu
  `level.dat`/`WorldStem` e já travou `session.lock` antes do evento; o restore falha no lock ou
  deixa memória antiga sobrescrever `level.dat`. Descartado por leitura do bytecode 26.4.1 e do
  mixin do Fabric 26.4.1 (ver `Não verificado` para o Crafty real).
- **Serviço/daemon HTTP externo no Crafty:** mais infra, porta e autenticação própria para
  manter; o mod já tem o mesmo `git` no servidor. Descartado para agora.
- **Só servidor na build (jar separado):** o mesmo jar universal evita duas publicações e o
  cliente continua funcionando no singleplayer.
- **Permissão por lista de UUID no mod:** o Minecraft já tem op/cheats (`Permissions`), e o
  dono pediu justamente "quem tem cheats naquele mundo".

## Consequências

- O servidor precisa de Fabric 26.4.1 + Fabric API, o jar em `mods/` e `git` no `PATH` do
  processo (se o Crafty roda em container, `git` precisa existir na imagem/container).
- `save` bloqueia a thread do servidor durante o git (mesmo custo do singleplayer).
- Quem não tem cheats não consegue nem listar; quem é op pode usar por chat mesmo sem o mod no
  cliente (o comando é do servidor).
- Pending de restore fica fora do mundo e não é copiado pelo commit; um erro persistente mantém
  o arquivo e a tentativa se repete a cada parada graciosa até alguém corrigir/remover. Se o
  servidor for morto sem parada graciosa, é preciso outra parada (mais um Restart) para aplicar.
- A tela remota cobre listar/Save (4b-1), Go back/Switch agendados (4b-2), Rename/Delete
  imediatos (4b-3), o botão só para op depois do handshake `CAPABILITY` (4b-4a) e o screenshot
  opcional no Save + miniaturas 32×18 na lista (4b-4b, preview 320×180 ≤ 256 KiB); no servidor
  dedicado, mudar o mundo exige um stop/restart gracioso, e o último pedido de op antes do
  stop vence o pendente. A tela inicial continua listando só mundos locais. Um
  SAVE remoto entre o agendamento e o stop pode mudar a lateral preservada/criada e o
  `alreadyAtTarget` que o stop decide; um Delete remoto do alvo de um Go back armado (ou de um
  commit mais antigo, que leva o alvo junto) faz o restore falhar no stop (`Could not find
  checkpoint ...`), mantendo o pendente armado e falhando de novo a cada parada graciosa até o
  admin remover o arquivo (Rename não afeta o alvo do Switch, que é o id `tN`; Delete só age na
  Main, não nas laterais).
- O pendente só é aplicado numa parada graciosa (`SERVER_STOPPED`): crash/kill não aplica e deixa
  o arquivo armado para a próxima parada graciosa (o start avisa no log). Um `SAVE` feito entre
  o agendamento e o stop muda a Main e, com isso, a lateral preservada/criada e o
  `alreadyAtTarget` do Go back são decididos no stop, não na confirmação. Se a ação for aplicada
  mas o delete do pendente falhar, o arquivo fica: no stop seguinte um `switch` falha
  (`Could not find timeline ...`, pois a lateral foi consumida) e um `restore` pode reaplicar o
  alvo antigo, revertendo checkpoints salvos depois (preservando o topo atual como lateral); o
  admin deve inspecionar o mundo e remover o arquivo antes de parar de novo.

## Não verificado

- Execução num servidor Crafty/Fabric 26.4.1 real: instalação do jar/Fabric API/`git`,
  `/checkpoint save|list|restore`, permissão de op vs não-op, ordem real do
  `SERVER_STOPPED`/`storageSource.close()` e o Restart do Crafty; coberto só por compilação CI,
  leitura do bytecode 26.4.1/Fabric 26.4.1 e testes JUnit da regra de acesso, do arquivo de
  pending e do `PendingRestoreApplier` em mundo temporário.
- Kill/timeout de stop do Crafty no meio do `restore` (mundo grande): o `read-tree` não é
  atômico entre arquivos; o pending fica e o próximo start avisa, mas o mundo pode estar
  parcialmente atualizado e precisa ser conferido antes de liberar jogadores.
- Windows no host do servidor e container Docker do Crafty; o caminho de `git` depende de onde
  o processo roda.
- Tela remota no cliente (Etapa 2) e mudanças em `fabric.mod.json` para servidor sem Fabric API
  (dependência continua obrigatória).
- Fatia 4b-1: nada da tela/canal no servidor Crafty real ou no Prism 26.4.1 (P-10); a fiação
  Fabric (`PayloadTypeRegistry`/`ServerPlayNetworking`/`ClientPlayNetworking`, thread dos
  handlers, `canSend`, botão do menu de pausa) só tem compilação/CI e leitura do jar;
  protocolo/serviço/registro têm JUnit. Não medidos: custo de
  `LIST`/`SAVE` em repo/mundo grandes na thread do servidor, payload de 1 MiB real na rede,
  vários ops simultâneos, `ServerData.isLan()` em todos os tipos de servidor, servidor sem o mod
  e cliente com mod, e o caminho de `RemoteSaveCheckpointScreen` (nome/Salvamento) na tela.
- Fatia 4b-4a: nada da fiação do cliente no Prism/Crafty real (P-10): pedido de `CAPABILITY` ao
  abrir a pausa, botão ausente para não-op e presente para op (depois da resposta), re-pedido a
  cada pausa, recolocação imediata em resize com estado visível, remoção do botão em negação,
  cancelamento do pedido pendente anterior, fallback `LEGACY` de 5 s na primeira abertura com
  servidor antigo (seguintes na hora), dedup em resize e `getMessage`/`Screens.getWidgets`
  (inclusive `removeIf` na lista de widgets) só têm compilação/CI e leitura; protocolo/serviço/
  registry e `RemoteCapability` (inclusive `apply`) têm JUnit. Não medidos: cliente antigo ×
  servidor novo em jogo, op/deop no meio da sessão, ordem/timing real de `AFTER_INIT`/resize e
  resposta em voo, e erro de protocolo/kind divergente tratado como `LEGACY` (limite acima).
- Fatia 4b-4b: nada do fluxo de screenshot/miniaturas remotos no Prism/Crafty real (P-10):
  checkbox `Take screenshot`, captura/recorte/redimensionamento para 320×180, upload em chunks
  pelo payload `checkpoint:remote_upload`, remontagem no servidor (limites/disconnect), Save
  remoto com screenshot/erro e mensagem, miniaturas 32×18 na lista remota (carregar, trocar
  página/timeline, cancelar no fechar) só têm compilação/CI e leitura; protocolo/serviço/
  `RemoteUploadAssembler`/`RemoteScreenshot`/registry/textos têm JUnit. Não medidos: upload
  real de até 288 KiB em rede lenta/instável, timeout de `SAVE_SCREENSHOT` (sem timeout como
  `SAVE`), dois ops salvando/baixando miniaturas ao mesmo tempo, disconnect no meio do upload,
  cliente antigo × servidor novo (não envia 8/9) e cliente novo × servidor antigo (sem
  checkbox/miniaturas), e o recorte de janelas não-16:9 na prática.
- Fatia 4b-2: nada do fluxo Go back/Switch remotos no Crafty/Prism real (canal Fabric,
  botões/confirmação/agendamento, restart aplicando e mensagem; P-10); a tela
  (`CheckpointTimelineScreen` remota) e a fiação Fabric só têm compilação/CI e leitura;
  protocolo/serviço/applier/pendente/textos têm JUnit. Não medidos: resposta perdida/timeout
  depois de o servidor gravar o pendente, dois ops sobrescrevendo o pendente, aplicar
  restore/switch em mundo grande no stop, e cliente/servidor em versões diferentes no jogo real.
  Durabilidade sem `fsync` do temp/diretório (herdada do v1; queda de energia pode perder o
  pendente) e as mensagens de
  confirmação/resultado dizem "when it restarts"/"Restart the server to apply it." mesmo quando
  a aplicação acontece em qualquer parada graciosa (não em crash/kill), decisão de texto do
  dono registrada na Sessão 20.
  Também não medidos: timeout de 30 s do `LIST` contado do `begin` (e versão incompatível, que
  o servidor ignora e o cliente só descobre pelo timeout), botão Back no `SAVE` em andamento
  (o servidor pode terminar e commitar depois sem aviso; a tela volta à lista antiga sem
  reload), rajadas de op sem rate limit, e `isLan()==false` em conexão direta a mundo LAN
  (ponto funcional: o botão pode aparecer e a tela fica em Loading até 30 s/Back, sem exposição
  do mundo integrado; integrado é ignorado no servidor). A fila `DEFERRED`, a flag
  `clearRequested` e as telas/ fiação não têm JUnit (só compilação/CI e leitura); sugestões
  aceitas como limite: `clearRequested` é `volatile boolean` (não `AtomicBoolean`), exceção do
  callback de evicção vira erro do novo pedido sem log próprio, e a fila/`tick` não têm teste
  extraído.
- Fatia 4b-3: nada do fluxo Rename/Delete remotos no Crafty/Prism real (canal Fabric, botões,
  confirmação/resultado, rename aplicado, lista atualizada e recusa de lista velha com
  `LIST_CHANGED`; P-10); a tela (incluindo `RenameTimelineScreen` em modo remoto) e a fiação
  Fabric só têm compilação/CI e leitura; protocolo/serviço/registry têm JUnit (inclui o Delete
  com topo velho/vazio e Main vazia recusados por `LIST_CHANGED`, e o `mainTopHash` vindo do
  LIST aceito pelo DELETE). Não medidos: resposta perdida/timeout depois de o servidor
  renomear/excluir (o cliente fica em erro/timeout e a lista antiga pode ficar até recarregar),
  Rename concorrente entre dois ops (a checagem de duplicado do serviço é fora do lock do
  store; o store revalida e devolve erro genérico se houver corrida), Delete com o store sendo
  chamado por outra thread/processo entre a checagem do topo e o delete (hoje os handlers
  remotos rodam na thread do servidor; a checagem e o delete são duas chamadas ao store, não
  uma operação atômica única), Delete do alvo de um Go back armado (falha a cada stop até o
  admin remover o pendente; documentado acima) e repo SHA-256 com checkpoint nomeado com o
  hash de outro (o `resolve` testa 64 hex como hash antes do nome, coberto por
  `CheckpointStoreTest`). **Repo SHA-256 real (Sessão 55):** o `CheckpointStore` preserva
  `[extensions] objectformat = sha256` / `repositoryformatversion = 1` (dois configs canônicos
  fixos; o SHA-1 continua byte a byte); a evidência do formato vem de `refs/heads/main`,
  `packed-refs`, refs de timeline, `pack-<40|64>.{pack,idx,rev}` e objetos soltos (prioridade
  fixa e menor nome por fonte; orçamento de 512 entradas na raiz de `objects` e 4096 por fonte;
  estouro descarta a fonte e cai no config); em repo vazio o config é lido com um parser de
  subconjunto do git (BOM único aceito; duplo e sintaxe inválida → null; config >64 KiB →
  null); `PendingRestore` aceita hash 40/64 hex e o Go back remoto agenda/aplica em repo
  SHA-256; coberto por `CheckpointStoreTest`, `PendingRestoreTest` e
  `RemoteCheckpointServiceTest`. Limites: config >64 KiB em repo vazio SHA-256 cai em SHA-1;
  refs faltando + config sem extensões + mais entradas que o orçamento também cai em SHA-1
  (sem perda de dado; repo já adulterado); `GIT_DEFAULT_HASH` herdado é a entrada para criar
  mundo SHA-256 novo (mantido fora de `GIT_ENV_TO_CLEAR`); Crafty/Prism real não medidos.
