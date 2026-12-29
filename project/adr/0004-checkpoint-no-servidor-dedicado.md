# 0004: Checkpoints no servidor dedicado (Etapa 1)

**Data:** 2026-12-29. **Status:** aprovado pelo dono (2026-12-29: "pode seguir com a
recomendação" + "gostei da A" + "pode seguir", com servidor Fabric 26.4.1 no Crafty, restore
pelo botão Restart e uso restrito a quem tem cheats/op). Complementa os ADRs 0002 e 0003.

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
  dedicado (`!selection.includeIntegrated`). `save` continua chamando `saveEverything` e
  gravando o commit na thread do servidor (pode congelar por alguns segundos em mundo grande).
- **Restore encenado (nunca ao vivo):** `restore` valida o alvo na lista do servidor
  (`resolveCheckpoint`), grava `PendingRestore` em
  `<serverDirectory>/config/checkpoint/pending-restore.txt` (fora do mundo, para não entrar no
  git) e responde `Restore scheduled. Restart the server to apply it.`. O arquivo tem duas
  linhas (`version=1` e `hash=<40 hex minúsculo>`), no máximo 256 bytes, recusa symlink e
  arquivo não regular.
- **Aplicação no start:** `ServerLifecycleEvents.SERVER_STARTING` (documentado pelo Fabric como
  antes de carregar níveis/player list) lê o pending, chama `CheckpointStore.restoreCheckpoint`
  no mundo (que salva `Before going back to <nome>`, aplica e registra `Back to: <nome>`) e
  apaga o pending só no sucesso. Se o pending estiver corrompido, o alvo sumiu ou o restore
  falhar, o log registra o erro, o mundo fica como estava (rollback do store) e o pending é
  mantido para inspeção/remoção manual.
- **Sem rede/GUI remota nesta etapa:** o cliente conectado não ganha tela nem packet; o
  gerenciamento no servidor é por chat (`/checkpoint ...`) de quem tem cheats. A tela remota
  via payloads Fabric fica para a Etapa 2, com `CheckpointSource` local/remoto.

## Alternativas descartadas

- **Restore ao vivo com o servidor rodando:** o mundo está carregado e segura o `session.lock`;
  trocar arquivos por baixo do servidor corrompe chunks/mundo e o próprio store recusa com o
  lock. Descartado; o Restart do Crafty fecha o mundo e o start seguinte aplica antes de
  carregar.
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
  o arquivo e repete a tentativa a cada start até alguém corrigir/remover.
- A Etapa 2 (tela remota) ainda não existe: no multiplayer o botão **Checkpoints** do menu de
  pausa continua ausente; a tela inicial continua listando só mundos locais.

## Não verificado

- Execução num servidor Crafty/Fabric 26.4.1 real: instalação do jar/Fabric API/`git`,
  `/checkpoint save|list|restore`, permissão de op vs não-op, `SERVER_STARTING` antes de
  carregar níveis num servidor real e o Restart do Crafty; coberto só por compilação CI e
  testes JUnit da regra de acesso, do arquivo de pending e do `PendingRestoreApplier` em mundo
  temporário.
- Windows no host do servidor e container Docker do Crafty; o caminho de `git` depende de onde
  o processo roda.
- Tela remota no cliente (Etapa 2) e mudanças em `fabric.mod.json` para servidor sem Fabric API
  (dependência continua obrigatória).
