# 0005: Mod `simplebutbetter` (conveniências sem mudar mecânica; primeiro: reroll de trocas)

**Data:** 2026-12-29. **Status:** aprovado pelo dono na Sessão 8 (plano com botão sem texto e
confirmação da mudança de CI).

## Contexto

O dono quer um mod próprio de conveniências pequenas que não quebrem a mecânica do Minecraft, o
`simplebutbetter`, para crescer aos poucos. A primeira fatia é rerolar as trocas de um villager
sem quebrar e recolocar a bancada, com um botão na tela de troca que só existe enquanto nenhuma
troca foi feita ainda (a mesma trava do vanilla). O dono pediu depois incluir wandering trader e
o botão só com símbolo, sem texto nem config.

Busca de pronto (2026-12-29):
- **Trade Cycling** (henkelmax, All Rights Reserved, 26.4.1): botão-ícone + keybind `C` +
  escolha de posição do botão + gancho `VisibleTraders`; só `Villager` normal (não wandering
  trader); no cliente olha `showProgressBar`/XP, não checa oferta usada. ARR impede cópia.
- **VillagerCycle** (Partacus-SPQR, MIT, até 26.4): botão, keybinds de teclado/mouse, tela de
  arrastar posição, config, limites de ciclos, mensagens no chat, ModMenu/Cloth Config opcional,
  wandering trader opcional (desligado por padrão, operador no servidor). Mais que o pedido.
- **Quark's Reroll / trade-cycling-automator** (QuarkOS, MIT, até 26.3): navegador de trocas,
  escolha de item/preço, auto-reroll quebrando a bancada (ou Trade Cycling no servidor), Hall,
  configuração de custo/cooldown/permissão. É a fase futura, bem maior que o botão simples.

Nenhum é “um botão, só isso, villager + wandering trader, some quando travado”.

## Decisão

- **Mod novo em `mods/simplebutbetter/`** (Gradle/Loom `1.20.2`, Minecraft 26.4.1, Fabric Loader
  0.20.1, Fabric API `0.170.1+26.4.1`, Java 25, id `simplebutbetter`, pacote
  `dev.masterlxz.oficina.simplebutbetter`), licença MIT como o resto do repo. CI: job novo
  `simplebutbetter` no workflow `Mod` (testes JUnit, build e artefato `simplebutbetter-jar`,
  copiado à mão para `minecraft/mods/` como o `checkpoint`; não entra no pack/Pages agora).
- **Interface mínima:** um botão de 20x20 com o símbolo `⇄` (`\u21C4`), sem texto, tooltip,
  keybind, config ou mensagens; fica no canto superior direito da janela de troca. Fica
  **invisível** (`visible=false`/`active=false`) quando a tela não está elegível — não é só
  desabilitado. A elegibilidade é recalculada a cada extração de tela com os dados do
  `MerchantMenu` do cliente.
- **Regras (servidor sempre revalida; cliente é só UX):**
  - villager normal: profissão válida (não `NONE`/`NITWIT`), nível 1, XP 0 e nenhuma oferta com
    uso; 
  - wandering trader: nenhuma oferta com uso (o wandering trader do vanilla não tem XP de
    villager);
  - só aceita se o jogador é o cliente atual do `AbstractVillager`, o menu é `MerchantMenu`, o
    `menu.stillValid(player)` passa e o menu aberto é o do jogador;
  - antes de rerolar, devolve ao inventário os itens das duas slots de pagamento (slot 2 é
    resultado e é limpo), sem duplicar/perder; se o inventário não aceitar, deixa cair no chão.
- **Reroll usa o gerador vanilha:** villager `setOffers(null)` + `getOffers()` (o próprio
  `getOffers()` chama `updateTrades(ServerLevel)`, que já chama `updateSpecialPrices` para o
  jogador em negociação, reaplicando reputação/desconto e enviando as ofertas como o vanilla);
  wandering trader limpa a lista + `updateTrades(ServerLevel)` via accessor e envia o pacote
  com nível **1** (`WanderingTrader.mobInteract` abre assim) e os valores derivados do trader
  (`getVillagerXp`, `showProgressBar`, `canRestock`), não os campos do `MerchantMenu` do
  servidor (que ficam no padrão 0/false). Nenhum catálogo/lista de trocas é reescrito; qualquer
  datapack/tabela de trocas do mundo continua valendo.
- **Rede:** um payload cliente→servidor vazio (`simplebutbetter:reroll`) registrado em
  `PayloadTypeRegistry.serverboundPlay()` e tratado em `ServerPlayNetworking` com execução na
  thread do servidor; nada de confiar no cliente para checar a trava.
- **Mudança de CI autorizada pelo dono** na conversa: `.github/workflows/mod.yml` ganhou o job
  `simplebutbetter` com as mesmas ações fixadas por SHA e permissões `contents: read`.
- **Limites de abuso e ciclo de vida:** cooldown curto no servidor (mínimo de 4 ticks entre
  rerolls por jogador; `RerollRules.MIN_REROLL_INTERVAL_TICKS`) e botão único por `Screen`
  reaproveitado nos re-registros de `AFTER_INIT` no redimensionamento (o `resize` do vanilla
  não limpa `renderables`).
- **Fase futura (fora desta fatia):** escolher troca/preço e re-rolar automaticamente. A regra
  continua sendo usar somente ofertas que o vanilla gera; o desenho cliente/servidor acima
  permite acrescentar critérios ao request depois. **Implementada na Sessão 10 (ADR 0006):**
  alvo na oferta selecionada, três modos (`=`, `≤`, `*`), loop no cliente e servidor intacto.

## Alternativas descartadas

- **Usar Trade Cycling/VillagerCycle prontos:** ARR ou extras que o dono não pediu; sem
  wandering trader no Trade Cycling e sem o seletor futuro no nosso nome.
- **Forkar VillagerCycle:** MIT permitiria, mas traz config/keybinds/drag/limites e não é o
  “mais simples possível” pedido.
- **Botão desabilitado ou com aviso no chat:** o dono pediu que o botão nem apareça quando
  travado; servidor ignora silenciosamente requisições fora da regra.
- **Mixin na `MerchantScreen`:** o botão usa `ScreenEvents.AFTER_INIT`/`beforeExtract` do Fabric
  API (já usado pelo `checkpoint`) para nascer/atualizar sem misturar na classe da tela; só há
  mixins de `@Accessor`/`@Invoker` (`MerchantMenu.trader`, `AbstractVillager.updateTrades`).
- **Devolver o erro ao cliente / custo / limites configuráveis:** não pedido nesta fatia;
  manter mínimo (o cooldown interno de 4 ticks existe só como proteção, não é configurável).

## Consequências

- O botão depende do menu do cliente ter ofertas/XP/level sincronizados; quando o servidor
  recusa (ex.: outra entidade modded com `MerchantMenu`), não há feedback visual.
- `updateTrades` é protegido no `AbstractVillager` e `MerchantMenu.trader` é privado: os
  accessors/invokers precisam continuar batendo com os nomes Mojang de 26.4.1; quebra futura do
  Minecraft aparece no CI/runtime.
- O comportamento em jogo (botão, reroll de villager e wandering trader, devolução de itens) só
  será medido no Prism. O CI cobre compilação e testes unitários JUnit (a partir da Sessão 9 com
  Mockito): regras puras, `RerollServer` (trava, cooldown, slots, caminhos de villager e wandering
  trader), `updateButton`, payload e existência dos membros de mixin no jar; os entrypoints
  (`onInitialize`/`onInitializeClient`) e o comportamento real do Minecraft ficam fora dos mocks.
  **Atualização (Sessão 51, PR #639):** `SimpleButBetterMod.onInitialize` foi coberto em
  `SimpleButBetterModTest` (Sessão 44) e `SimpleButBetterClient.onInitializeClient`, os eventos
  por tela e o resize foram cobertos em `ClientWiringTest` (despacho direto dos listeners; sem
  `ScreenMixin`/Minecraft real).
- O jar é manual como o `checkpoint`; publicar no pack/Modrinth fica para uma decisão futura.

## Não verificado

- Execução real no Prism/Minecraft 26.4.1: carregamento dos mixins, aparecimento/sumida do
  botão, reroll de villager e wandering trader, devolução de itens das slots, atualização da
  tela e comportamento em servidor dedicado. Os testes unitários não exercitam a fiação dos
  entrypoints no jogo (`SimpleButBetterMod.onInitialize`/`SimpleButBetterClient.onInitializeClient`
  têm teste unitário desde as Sessões 44 e 51, mas o `ScreenMixin` real/despacho Fabric e o
  `ScreenExtensions` impl ficam fora) nem o texto das anotações `@Accessor`/`@Invoker`.
- Compatibilidade com outros mods que mexem em `MerchantScreen`/`Villager` (ex.: Trade Cycling,
  VillagerCycle) — não testada.
- Glifo `⇄` no fonte padrão do Minecraft (se não renderizar, trocar o texto/ícone numa fatia
  seguinte).
