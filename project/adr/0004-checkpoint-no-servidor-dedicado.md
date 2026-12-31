# 0004: Checkpoints no servidor dedicado (Etapa 1)

**Data:** 2026-12-29. **Status:** aprovado pelo dono (2026-12-29: "pode seguir com a
recomendação" + "gostei da A" + "pode seguir", com servidor Fabric 26.4.1 no Crafty, restore
pelo botão Restart e uso restrito a quem tem cheats/op). Complementa os ADRs 0002 e 0003.
**Nota (Sessão 15):** os comandos `/checkpoint` foram removidos na Fatia 1 do multiverso (ADR
0009); `PendingRestore`/`CheckpointServer` ficam no código para a fatia do servidor dedicado
(com tela remota, sem comandos). **Nota (Sessão 19):** a Etapa 2 começou pela Fatia 4b-1 (tela
remota no menu de pausa: listar timelines/checkpoints e Save, só para op); restore/troca
agendados, Rename e Delete remotos ficam para 4b-2/4b-3. Decisão registrada abaixo.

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
  linhas (`version=1` e `hash=<40 hex minúsculo>`), no máximo 256 bytes, é escrito em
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

## Alternativas descartadas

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
- A Etapa 2 (tela remota) ainda não existe: no multiplayer o botão **Checkpoints** do menu de
  pausa continua ausente; a tela inicial continua listando só mundos locais.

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
