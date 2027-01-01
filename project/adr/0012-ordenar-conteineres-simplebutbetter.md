# 0012: Ordenar contêineres no `simplebutbetter` (P-16)

**Data:** 2026-12-31. **Status:** aprovado pelo dono na Sessão 32 (P-16: mod de ordenar itens de
contêiner; escopo máximo de armazenamento — baú/duplo/armadilha/barril/baú de ender, shulker,
hopper e dispenser/dropper; ordem por id do item agrupando pilhas; só botões 20×20; dois modos
linhas/colunas com `⇄`/`⇅`; descrição do mod na opção A; ADR 0012).

## Contexto

O dono anotou em P-16 (2026-12-30) a ideia de um mod para organizar os itens de um baú num botão,
sem plano. Busca de pronto em 2026-12-31 (Modrinth, termos "chest sort"/"inventory sort"):
**Inventory Sorting** (MIT, ~3,8M downloads, suporta 26.4.1 via 3.0.3, client opcional/server
obrigatório, botão + keybind + comandos + config e exige Cloth Config para a UI), **Sort It Out!**
(MIT, 26.4.1, configurável, botão configurável) e **Client Sort** (Apache-2.0, 26.4.1, client
obrigatório/server opcional); **Sorted** e **Chest Sort** são All-Rights-Reserved. Os prontos
existem e são mantidos, mas trazem keybind/config/Cloth Config e não entregam o contrato pedido
(botão único de dois modos, merge por item+componentes, ordem por id, servidor autoritativo, sem
config). O `simplebutbetter` (ADR 0005/0006) já tem entrypoint, payload, regra pura, testes e o
job `Pack`; um `mods/<id>/` novo custaria matriz do CI, downloads/montagem, `modrinth_publish.py`,
`site.py`, `--mod-jar` em toda chamada e docs, e hoje todo `mods/<id>/` entra em todos os perfis e
versões que casam (sem ganho de ligar/desligar por perfil).

## Decisão

- **Dentro do `simplebutbetter`, em pacote próprio:** `SortMode`, `SortRequestPayload`,
  `SortRules` (regra pura), `SortServer`, `client/SortClient` (`register()` chamado pelo
  `SimpleButBetterClient`), `mixin/ContainerScreenAccessor`; registro do payload/receiver em
  `SimpleButBetterMod.onInitialize`; sem novo mod nem dependência.
- **Dois botões 20×20** nas telas de `ChestMenu` (baú simples/duplo/armadilha/barril/baú de
  ender), `ShulkerBoxMenu`, `HopperMenu` e `DispenserMenu`: `⇄` linhas (preenche linha a linha, da
  esquerda para a direita) e `⇅` colunas (preenche coluna a coluna, de cima para baixo). Posição:
  acima da moldura alinhados à direita; se não couber acima, à direita da GUI quando couber na
  tela; senão no topo (`y = 0`). Sem tooltip, keybind ou config.
- **Payload `simplebutbetter:sort`** com um só booleano (`COLUMNS` = true, `ROWS` = false). O
  servidor usa `player.containerMenu`, reconhece o menu por `SortRules.containerScope`, recusa
  `stillValid` falso, lê cópias de `getSlot(0..slots-1)`, ordena e escreve só nesse intervalo com
  `slot.set`, chamando `broadcastChanges()`.
- **Ordenação:** agrupa por `ItemStack.isSameItemSameComponents` (mesmo item e mesmos
  componentes), soma as contagens; ordena pelo id do item (`namespace:path` crescente; empate
  mantém a ordem de primeira aparição); divide em pilhas até `getMaxStackSize()`; vazios no fim.
  `ROWS` preenche row-major; `COLUMNS` preenche column-major na grade de cada menu (9×linhas no
  baú, 9×3 no shulker, 5×1 no hopper, 3×3 no dispenser). Pilha com `count > maxStackSize` devolve
  a entrada inalterada (defesa contra estado anormal; `SortServer` já copiou antes).
- **Fora de escopo:** inventário do jogador; `CrafterMenu`, fornalha, mesa, anvil e outros menus;
  menus modados (limite: `instanceof` assume subclasse com layout vanilla; não suportada);
  cooldown (sort é idempotente e lê até 54 slots; se houver abuso, seguir o padrão de 4 ticks do
  reroll); keybind/config/tooltip.
- **Textos:** descrição do `fabric.mod.json`/site e da página Modrinth passa a citar também a
  ordenação (redação aprovada pelo dono); README em pt-BR atualizado; conferência visual no Prism
  fica em P-16/P-12/P-13.

## Alternativas descartadas

- **Mod novo `mods/<id>/`:** matriz do `pack.yml`, download/montagem, `modrinth_publish.py`,
  `site.py`, `--mod-jar` obrigatório e docs duplicados; reverter é mais caro e não há ganho de
  instalação por perfil.
- **Adotar Inventory Sorting/Sort It Out!/Client Sort:** keybind/config/Cloth Config e
  comportamento de ordenação/escopo fora do contrato pedido; ADR 0005 já descartou o mesmo caminho
  para as trocas.
- **Ordenar no cliente:** não vale em servidor/multiplayer e confia no cliente; o servidor é a
  fronteira de confiança.
- **Ordenar por nome exibido ou por quantidade:** nome muda com o idioma; id é determinístico.
- **Um botão alternando o modo / keybind / cooldown:** o dono escolheu dois botões; sort é barato
  e idempotente.

## Consequências e limites

- Reverter é baixo: apagar o pacote `sort`, `SortClient` e os registros/entradas de mixin; sem
  migração de dados.
- Testes JUnit cobrem regras (ordem, merge, componentes, split, grade, overstack), servidor
  (mocks: escopo dos 4 menus, inventário do jogador intocado, `stillValid`, `broadcastChanges`),
  payload (round-trip do booleano), botões (glifo, 20×20, clique envia só o modo certo, fallback de
  posição) e os campos do `@Accessor`/`mixins.json`.
- **Não cobertos por teste unitário:** `SimpleButBetterMod.onInitialize` (coberto na Sessão 44,
  PR #572), `SortClient.register()`/eventos por tela (cobertos na Sessão 51, PR #639, com
  `ScreenExtensions`/eventos mockados; `SortClient` passou a registrar `beforeExtract`/`remove`
  em todo `AFTER_INIT`, corrigindo o resize), registro de `ContainerScreenAccessor` em runtime
  (aplicação do mixin), `updatePositions` (coberto na Sessão 44) e `ScreenEvents` reais
  (despacho pelo `ScreenMixin`/Minecraft), `broadcastChanges()` para outros viewers de um
  contêiner compartilhado e o comportamento em servidor sem o mod. Ficam para conferência no
  Prism (P-16/P-12/P-13).
- **Posição/visual:** botões acima/direita/topo conforme a tela; em tela muito baixa (`top < 0`) o
  fallback à direita ainda usa `y = top` (pode ficar fora da tela) e em tela muito estreita o
  fallback `y = 0` pode encostar 2 px na primeira fileira de slots; decisão visual (botões fora da
  moldura) fica para a conferência no Prism.
- **Limites conhecidos:** `ChestMenu` modado com `getRowCount() < 1` devolve `null`; `rows * 9`
  sem guarda de overflow acima de ~238 milhões de linhas (teórico); subclasse modada de menu
  vanilla com layout diferente não é suportada.
- Nada de §4: sem criptografia, dinheiro, segredo, dependência nova ou comando privilegiado.
