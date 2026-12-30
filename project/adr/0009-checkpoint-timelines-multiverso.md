# 0009: Checkpoints multiverso — `Main` sempre atual, timelines laterais e excluir commits

**Data:** 2026-12-30. **Status:** aprovado pelo dono (plano da Fatia 1 aprovado em 2026-12-30:
"sim"). Substitui partes dos ADRs 0002, 0003 e 0004 (linha única sem branches, commits
automáticos de restore e comandos `/checkpoint`).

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
  case-insensitive; `Main` é reservado). A tela mostra `Main` como a atual e as laterais com
  seus nomes. Metadado/refs são validados a cada operação (falha fechada em arquivo/symlink
  estranho ou refs que não batem com o metadado).
- **Voltar para checkpoint antigo** (hash diferente do topo da `main`): cria a timeline lateral
  auto-nomeada `Timeline N` apontando para o topo antigo, move `main` para o checkpoint
  escolhido e aplica os arquivos com `read-tree --reset -u`. **Nenhum commit automático**
  (`Before going back to`/`Back to:` não existem mais). Voltar para o próprio topo só reaplica
  os arquivos e descarta mudanças não salvas (sem fork). O mundo fechado/lock de sessão
  continua obrigatório para restore/troca.
- **Trocar timeline:** o topo atual da `main` vira timeline lateral nova (auto-nomeada) e a
  lateral escolhida é consumida: `main` passa a apontar para o topo dela e os arquivos são
  aplicados. Sem commits. A lateral escolhida deixa de aparecer como lateral (virou `Main`).
- **Renomear timeline:** só laterais; `Main` não renomeia. Valida nome (vazio, controle, >200,
  `Main` reservado, duplicado) e grava o metadado atomicamente; refs/commits/arquivos intactos.
- **Excluir commits (sem excluir timeline):** excluir um checkpoint da timeline atual move
  `main` para o pai dele, removendo ele e todos os mais novos (truncar). Excluir o primeiro
  commit esvazia a timeline (`main` fica sem commits e o próximo Save cria a raiz; lateral
  escolhida vira `Main` vazia). Arquivos do mundo no disco não mudam; objetos git só saem do
  disco com `gc` (P-07).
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

## Consequências

- Operações de refs (`update-ref`) ordenadas com rollback; se o `read-tree` falhar, a `main` e
  os arquivos voltam ao checkpoint anterior e a lateral temporária é limpa; se o rollback também
  falhar, a lateral com o topo antigo é preservada e a mensagem de erro aponta o nome dela.
- Reset/troca descartam mudanças não salvas (sem backup automático); a confirmação na UI avisa.
- Excluir commits não libera espaço em disco até `git gc`; P-07 continua valendo.
- Testes JUnit com git real cobrem o store (fork, troca, renomear, excluir, rollback, metadata
  corrompida/symlink); a UI nova e o uso no Prism ficam para as próximas fatias (P-06).

## Não verificado

- Nada de UI nova/Prism nesta fatia (o código de tela foi só ajustado às mensagens novas).
- `git gc`/recuperação de lock (P-07) e teste em Windows (CI Linux).
