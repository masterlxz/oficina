# 0003: Nome Checkpoint, interface em inglês e linha do tempo vertical

**Data:** 2026-12-29. **Status:** aprovado pelo dono (2026-12-29, entre as opções
apresentadas: nome **Checkpoint**, mais recente no topo, um PR único). Complementa o ADR 0002.
**Nota (Sessão 15):** os commits automáticos (`Before going back to`/`Back to:`) e o comando
`/checkpoint` foram substituídos pelo ADR 0009 (timelines multiverso, sem comandos).

## Contexto

A Sessão 2 entregou o mod `versoes` com interface toda em português; o dono pediu na Sessão 2
para passar código, comandos, telas e docs para inglês (P-08) e, na abertura da Sessão 3,
pediu também um nome melhor para o mod e reclamou que a tela de histórico era pouco didática
(era uma lista de cinco linhas com `hash data nome` e um botão **Voltar** por linha). Decisões
do dono na Sessão 3: nome **Checkpoint**; linha do tempo com o mais recente no topo; tudo num
PR só.

Opções de nome apresentadas: **Checkpoint** (recomendado), Rewind, Chronicle e Worldmarks.
Opções de tela apresentadas: **A** linha vertical com pontos e painel do checkpoint selecionado
(recomendada), B lista em cartões sem linha e C linha horizontal. Busca em 2026-12-29 no
Modrinth: já existe um mod "Checkpoints" (slug `checkpoints`, Forge 1.20.1/1.21, MIT, outro
autor); o id singular `checkpoint` e o nome para publicação não foram conferidos (P-09).

## Decisão

- **Nome/ids:** mod id `checkpoint`, nome exibido `Oficina — Checkpoints`, pasta
  `mods/checkpoint/`, pacote Java `dev.masterlxz.oficina.checkpoint`, arquivo do jar
  `checkpoint-<versao>.jar`, artefato `checkpoint-jar`, workflow `mod.yml` com job `checkpoint`.
- **Vocabulário (inglês):** checkpoint, timeline, **Current** (o commit mais novo é o estado
  atual), **Save checkpoint**, **Go back to this checkpoint**, **Before going back to <nome>** e
  **Back to: <nome>** (nomes automáticos no histórico). Comando `/checkpoint` com `save <nome>`,
  `list` e `help`; só singleplayer com o jogador sozinho, como antes.
- **Tela A (linha do tempo vertical):** quatro checkpoints por página, mais novo no topo; linha
  vertical à esquerda com um ponto por checkpoint (verde no atual, amarelo no selecionado),
  cartão com nome em destaque e subtítulo `data — código` (com prefixo `Current — ` no atual);
  clicar num cartão ou no ponto da linha seleciona (sem botão por linha) e, com o mundo
  fechado, aparece **Go back to this checkpoint** na barra inferior; o clique abre a
  confirmação e só então executa o restore. O mundo aberto mostra a linha do tempo e **Save checkpoint**, com aviso para sair do
  mundo para voltar. Texto didático no topo explica o modelo e que voltar não apaga nada.
- **Layout puro testável:** `TimelineLayout` concentra páginas, faixas, posições, nós e
  hit-test; JUnit cobre os limites (0/1/4/5/8/9, página fora da faixa, lacuna entre linhas,
  fora da área clicável, página vazia). O desenho e o clique reais não são testáveis em JUnit
  (ficam em P-06 para verificação no Prism).
- **Tradução/renomeação:** código, classes, mensagens, logs, telas, testes e workflow em
  inglês; o README e os registros do projeto (`SPEC`, `OVERVIEW`, `INDEX`, `PENDING`) seguem
  em português, atualizados com os nomes/comandos/telas em inglês. `Snapshot` virou
  `Checkpoint` e `SnapshotStore` virou `CheckpointStore`, `VersionText` virou `CheckpointText`.
- **Endurecimento vindo da revisão (fora do plano, reversível):** `hasOwnMarker` compara
  tamanho e lê no máximo o número de bytes esperado (antes `readString` lia o arquivo inteiro
  do marcador); `resolve` testa primeiro o hash completo (40/64 hex), depois nome exato e só então
  prefixo curto de hash (4+ hex), para a tela, que passa o hash completo do checkpoint
  selecionado, não restaurar um checkpoint cujo nome seja igual ao hash de outro, sem quebrar
  nomes hex curtos.
- **Compatibilidade de `.git` existente:** o repositório criado pela versão anterior (marcador
  `.git/versoes-oficina` com conteúdo `oficina-versoes` e pasta `.git/versoes-hooks`) continua
  sendo aceito; repositórios novos usam `.git/checkpoint-oficina` (`oficina-checkpoint`) e
  `.git/checkpoint-hooks`. A validação continua exigindo os diretórios de hooks vazios e
  regrava o `.git/config` no conteúdo canônico antes de qualquer git, agora com identidade
  `oficina-checkpoint <checkpoint@localhost>`.

## Alternativas descartadas

- **Rewind / Chronicle / Worldmarks:** Rewind é genérico e provavelmente ocupado, Chronicle
  não sugere voltar e Worldmarks é invenção; Checkpoint é o termo que jogador já entende.
- **Lista em cartões (B):** mais barata, mas não é uma linha do tempo; o dono pediu linha do
  tempo.
- **Linha horizontal (C):** aperta com muitas versões e rolagem horizontal é ruim no
  Minecraft.
- **Manter `/versions`:** o nome do mod virou Checkpoint; manter comando diferente do nome
  confundiria. `/versoes` não fica como alias (o jar é substituído à mão; sem histórico de
  distribuição).
- **Migrar o marcador antigo para o novo:** aceitar os dois sem renomear é menos código e não
  escreve no `.git` do mundo além do que já era regravado (config).

## Consequências

- Mundos já versionados na Sessão 2 continuam abrindo e salvando, com o marcador antigo aceito
  e o config reescrito para a identidade nova; o marcador antigo não é renomeado.
- O nome colide com um mod existente de mesmo nome no plural no Modrinth; para uso pessoal
  não importa, mas publicar/entregar pelo pack no futuro exige decidir nome/id (P-09).
- A tela nova precisa ser vista no Prism para fechar desenho/seleção/paginação (P-06); o CI
  prova compilação e o layout puro.
- O histórico de commits antigos do mod mantém mensagens em português; só o código e a
  interface a partir desta sessão ficam em inglês.
