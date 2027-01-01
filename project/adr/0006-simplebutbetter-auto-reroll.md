# 0006: `simplebutbetter` — auto-reroll com alvo na oferta selecionada

**Data:** 2026-12-29. **Status:** aprovado pelo dono na Sessão 10 (respostas: todas as opções de
alvo; controles direto na `MerchantScreen`; sem teto de tentativas, desde que não dê para pedir
um alvo impossível; “segue a recomendação” para alvo visto e tooltips em inglês).

## Contexto

O ADR 0005 entregou a primeira fatia: botão-símbolo `⇄` para rerolar trocas de villager/wandering
trader antes da primeira troca. A fase futura anotada era escolher troca/preço e re-rolar
automaticamente. Um campo livre de item/preço deixaria o jogador pedir algo que o gerador vanilha
nunca produz e rodar o loop para sempre; as trocas são data-driven (`Registries.TRADE_SET` + loot
functions/`NumberProvider`), então provar “possível” exige interpretar todos os modificadores e
datapacks — e ainda assim poderia dar falso “impossível”.

## Decisão

- **Alvo = snapshot de uma oferta já gerada pelo servidor e selecionada na tela** (campos
  `MerchantScreen.selectedOfferIndex`/`hasSelectedTrade` lidos por `MerchantScreenAccessor`,
  mixin client). `TradeTarget.capture` copia `result`, `baseCostA` e `costB` (ItemStack copies).
  Cada modo é satisfeito pela própria oferta de referência, então o alvo é possível por
  construção, com qualquer datapack/mod que gerou a oferta.
- **Três modos** (`TradeTarget.Mode`):
  - `EXACT_OFFER` (`=`): mesmo resultado + mesmo custo A base + mesmo custo B (base), via
    `ItemStack.matches` (item, componentes, quantidade).
  - `RESULT_AT_MOST_PRICE` (`≤`): mesmo resultado, mesmo item/componentes do custo A base com
    quantidade ≤ a da referência, e custo B igual.
  - `RESULT_ONLY` (`*`): só o mesmo resultado (item + componentes + quantidade), qualquer custo.
  - Custos comparados pelo **base** (`getBaseCostA`/`getCostB`), não pelo `getCostA()` com
    desconto de reputação/Hero do Villager: o desconto pode expirar no meio do loop e tornar o
    alvo impossível; o custo base é sempre reproduzível.
- **UI na `MerchantScreen`:** coluna à direita em `left+250` (y 6/28/50), três botões 20x20:
  `⇄` manual (inalterado, sem tooltip), botão de modo que cicla `=`→`≤`→`*` (padrão `=`)
  e botão de auto `▶`/`■`. Tooltips em inglês, literais (sem lang asset): descrição do modo
  corrente + `Change match mode`, e `Start/stop auto-reroll`. Auto fica inativo até haver oferta
  selecionada; clicar no modo para o auto; clicar no auto de novo para. Os três ficam visíveis
  só quando a tela está elegível (mesma regra do `⇄`) e somem quando travada/sem ofertas.
- **Loop no cliente (`AutoReroll`):** manda o mesmo `RerollRequestPayload` vazio a cada
  `RerollRules.MIN_REROLL_INTERVAL_TICKS` (4 ticks do cliente) por `ScreenEvents.afterTick`;
  guarda a identidade da `MerchantOffers` atual para não casar com a oferta de referência antes
  do primeiro reroll (o pacote do servidor cria `MerchantOffers` nova). Para quando chega oferta
  compatível, quando a tela deixa de ser elegível, ao fechar (`ScreenEvents.remove`), ao trocar
  de modo ou clicar de novo. Sem teto de tentativas (pedido do dono). `ScreenEvents.remove`
  para o auto e esquece o estado da tela; resize re-registra eventos/botões e mantém o estado.
- **Servidor intacto:** `RerollServer`, `RerollRules` (regras/cooldown), payload e o receptor não
  mudam; o servidor continua validando cada pedido e aplicando o cooldown. O modo/alvo é só UX.
- **Mudança de CI:** nenhuma (usa o job `simplebutbetter` existente).

## Alternativas descartadas

- **Item/preço livres com catálogo do `TradeSet`:** não garante enchant/componentes/preço (loot
  functions aleatórias); exigiria validar contra o registro e daria falso impossível/possível.
- **Editar o servidor para receber alvo/validar:** amplia protocolo e superfície sem necessidade;
  o servidor já recusa fora da trava/cooldown.
- **Preço efetivo (`getCostA`):** desconto temporário expirando quebra a promessa de possível.
- **Teto de tentativas ou quebrar/recolocar bancada:** teto recusado pelo dono; quebrar bancada
  foge do propósito do mod (e do ADR 0005).
- **Persistir alvo entre telas/sessões ou config/keybind:** fora do pedido; fechar esquece.

## Consequências e limites

- Só dá para perseguir uma troca depois de vê-la ao menos uma vez (é o que garante possível);
  um alvo raro pode demorar muito, sem limite (o jogador para quando quiser).
- Preço máximo usa custo base; em villager com desconto temporário de reputação/Hero o preço
  exibido pode ser menor que o base comparado.
- Mudança de datapack/condição no meio do loop (ou condição dependente de tempo/bioma) pode
  tornar a referência não mais gerável; o loop não tem como provar isso em runtime.
- Se o servidor recusar todo pedido em silêncio (ex.: `MerchantMenu` de outro mod com trader que
  não é `AbstractVillager`, outro jogador negociando, profissão inválida), a lista de ofertas
  nunca muda e o cliente continua mandando a cada 4 ticks até o jogador parar/fechar (sem teto
  por decisão do dono; o servidor só gasta a checagem e o cooldown).
- `MerchantScreenAccessor` depende dos nomes `selectedOfferIndex`/`hasSelectedTrade` em 26.4.1;
  `MixinTargetsTest` falha no CI se sumirem/renomearem (e confere campos de instância), mas não
  confere a string `@Accessor(value=...)`; typo na anotação só aparece no Prism (P-13).
  Aplicação real do mixin só no Prism.
- Tooltips são literais em inglês no código (sem arquivo de tradução), como o resto da interface
  do mod; glifos `⇄`, `▶`, `■`, `≤`, `*` no fonte só se confirmam no Prism.
- Entrypoints (`onInitializeClient`), eventos Fabric (`afterTick`/`remove`) e resize continuam
  fora dos testes unitários (cobertos por leitura — Fabric API conferida — e P-13 no Prism); o
  resto é coberto por JUnit/Mockito (84 testes) e pela rodada de mutações da Sessão 10 (35
  derrubadas, `mut/10-m01`..`mut/10-m35`; ver `SESSIONS.md`). **Atualização (Sessão 51, PR #639):**
  `ClientWiringTest` cobre `onInitializeClient`, `ScreenEvents.AFTER_INIT` e os handlers
  `beforeExtract`/`afterForeground`/`afterTick`/`remove` e o resize despachando os listeners
  diretamente com eventos por tela mockados; `ScreenMixin` real e Prism continuam não verificados.

## Não verificado

- Execução real no Prism 26.4.1: botões novos na coluna direita (posição/sobreposição), glifos,
  tooltips, seleção de oferta, loops nos três modos, parada por match/troca/scroll, resize e
  servidor dedicado — P-13.
