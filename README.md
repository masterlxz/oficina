# Oficina

Repositório/projeto das ideias de Minecraft do dono. O modpack publicado aqui se chama
**Vanilla But Better** (slug/arquivo `vanilla-but-better`): modpack modular pessoal para
**Minecraft Java 26.4.1** com **Fabric 0.20.1**, distribuído pelo GitHub Pages e sincronizado
automaticamente pelo **Prism Launcher** antes de cada abertura.

> **Estado:** Minecraft 26.4.1 + Fabric 0.20.1. Pack publicado no GitHub Pages em
> `https://masterlxz.github.io/oficina/v/26.4.1/padrao/pack.toml` (deploy verificado em
> 2026-12-29; primeiro uso no Prism ainda não verificado, P-01).

A página oficial fica em <https://masterlxz.github.io/oficina/> e é gerada no CI por
`tools/site.py` a partir do pack composto (`_site`), a cada publicação na `main`; o perfil/versão
padrão do topo vêm de `site/config.toml` (`default_version`/`default_profile`).

O repositório guarda só o nosso conteúdo (listas de mods, configs e, quando houver, texturas).
Mods, resource packs e shader packs de terceiros não são copiados para cá: cada `.pw.toml`
referencia o arquivo oficial no Modrinth com URL e hash. Os mods próprios (`checkpoint` e
`simplebutbetter`) são compilados no CI e os jars são publicados pelo próprio pack no Pages;
nenhum `.jar` é rastreado no repositório. Este repositório é licenciado em MIT (`LICENSE`); cada
um mantém a própria licença.

- Estado do projeto: [`project/OVERVIEW.md`](project/OVERVIEW.md)
- Decisões: [`project/adr/`](project/adr/)
- Pendências: [`project/PENDING.md`](project/PENDING.md)

## Modrinth

O modpack e os dois mods próprios têm páginas no Modrinth (slugs em `project/modrinth.toml`:
`vanilla-but-better`, `oficina-checkpoint` e `simplebutbetter`). Para ligar a publicação automática (uma
vez, em Settings do repositório):

1. Crie os três projetos no Modrinth (nome/ícone em `modrinth/icons/`, descrições em
   `modrinth/descriptions/`; o slug de cada um tem de bater com `project/modrinth.toml`).
2. Crie o environment `modrinth` com regra de deployment só para a branch `main` e adicione o
   secret `MODRINTH_TOKEN` (token pessoal do Modrinth) nele.
3. Crie a variable `MODRINTH_ENABLED=true`.

Enquanto a variable não existir, o job `publish` do `Pack` fica pulado. Quando ligado, cada
push na `main` gera o `.mrpack` (`tools/mrpack.py`) e publica `checkpoint-<versao>.jar`,
`simplebutbetter-<versao>.jar` e o modpack (`tools/modrinth_publish.py`), pulando o que já
existe com o mesmo hash e falhando se a mesma versão mudar de conteúdo (faça bump de
`mod_version`/`version`).

## CurseForge

O mesmo `Pack` publica o modpack **Vanilla But Better** e os mods próprios `checkpoint` e
`simplebutbetter` no CurseForge (`tools/curseforge.py`, ADR 0014). O pack do CurseForge é
parcial: usa só o que existe no CurseForge — fica sem **Fancy Items+**, **Fancy Glint+**,
**Isometric Cubic Sun & Moon** e **TrueLightFX Lite** (o Modrinth/Pages continua completo), e
**Jade** usa 26.4.1 (o `.pw.toml` do Modrinth usa 26.4.3). O mapeamento pinado
(`project/curseforge.toml`) guarda `projectID`/`fileID`/hashes de cada arquivo.

Para ligar (uma vez, no site do CurseForge e no GitHub):

1. Crie sua conta e os três projetos no CurseForge, com ícone/descrição (os ícones estão em
   `modrinth/icons/` e as descrições em `modrinth/descriptions/`): o modpack **Vanilla But
   Better** (classe Modpacks, Minecraft 26.4.1, Fabric) e os mods **oficina-checkpoint** e
   **simplebutbetter** (classe Mods, Fabric). Se o CurseForge atribuir outro slug, ajuste
   `[project_slugs]` em `project/curseforge.toml`.
2. Copie o **Project ID** numérico de cada página para `[projects]` em
   `project/curseforge.toml` (`modpack`, `checkpoint`, `simplebutbetter`; 0 = não preenchido).
3. Gere o **token de upload** em <https://www.curseforge.com/account/api-tokens> e a **API key**
   da Core API (CurseForge for Studios) em <https://console.curseforge.com>.
4. No GitHub, crie o environment `curseforge` (regra de deployment só na branch `main`) com os
   secrets `CURSEFORGE_TOKEN` e `CURSEFORGE_API_KEY`; crie `CURSEFORGE_ENABLED=true` como
   **variable de repositório** (Settings → Secrets and variables → Actions → Variables), não
   dentro do environment — o `if` do job avalia `vars` antes de o environment existir.

Enquanto a variable não existir, o job `publish_curseforge` fica pulado. Quando ligado, cada
push na `main` sobe os dois jars e o zip do pack (gerado de `_site/v`, `manifest.json` +
`overrides/`). O upload do CurseForge **não é idempotente**: o script pula arquivo público com
mesmo nome e hash, falha se o nome já existe com outro hash (faça bump de versão) e nunca
repete um POST após erro incerto — se falhar no upload, confira a página *Files* do projeto
antes de rodar de novo. A primeira publicação passa pela moderação do CurseForge; se o zip
gerado for recusado, exporte o pack manualmente pelo CurseForge App.

## O que está no pack

| Parte | Conteúdo |
|---|---|
| `core/` | Sempre incluído: **Fabric API** `0.170.1+26.4.1`, **Sodium** `0.9.4+mc26.4` (exigido pelo Iris no `visual`) |
| `modules/performance/` | **Lithium** `0.27.1+mc26.4`, **ImmediatelyFast** `1.18.1+26.4.1`, **FerriteCore** `9.0.0`, **BadOptimizations** `3.0.2` |
| `modules/qol/` | **ModMenu** `22.0.0-rc.3` (beta), **Placeholder API** `3.3.0+26.4`, **Mouse Tweaks** `26.4-2.32`, **Jade** `26.4.3`, **AppleSkin** `3.0.10+mc26.4` |
| `modules/visual/` | **Iris** `1.12.5+26.4.1`, **LambDynamicLights** `4.14.1+26.4`, **ItemPhysic Lite** `1.6.13`, **CreativeCore** `2.14.28`; resource packs **Faithful 64x**, **Isometric Cubic Sun & Moon**, **Low Fire**, **Low Shield**, **Fancy Items+**, **Fancy Glint+**, **Default Dark Mode**; shader **TrueLightFX Lite** `v5.7` |

Perfil publicado agora: `padrao` = `performance` + `qol` + `visual`, em
`versions/26.4.1/profiles/padrao.toml`.

No jogo, os resource packs e o shader não são ativados automaticamente: ative os resource
packs em *Options* → *Resource Packs*, nesta ordem (de cima para baixo, o de cima vence):
**Default Dark Mode**, **Fancy Items+**, **Fancy Glint+**, **Isometric Cubic Sun & Moon**,
**Low Fire**, **Low Shield**, **Faithful 64x** (os seis primeiros acima do Faithful; o
Default Dark Mode no topo escurece a interface/inventário mesmo com o Faithful abaixo). Em
*Options* → *Video Settings* → *Shader Packs* (Iris), selecione **TrueLightFX Lite**.

## Jogar no Prism Launcher

Pré-requisitos: Java 25 (o Minecraft 26.4.1 exige Java 25) e Prism Launcher 12 ou mais novo.

1. **Criar a instância:** *Add Instance* → *Vanilla* → Minecraft **26.4.1** → *Install Loader* →
   **Fabric** `0.20.1` → nome `Vanilla But Better`.
2. **Baixar e conferir os instaladores:** baixe estes dois jars e coloque-os na pasta
   `minecraft/` da instância (*Edit* → *Folder*):
   - [`packwiz-installer-bootstrap.jar` v0.0.3](https://github.com/packwiz/packwiz-installer-bootstrap/releases/download/v0.0.3/packwiz-installer-bootstrap.jar)
     — SHA-256 `a8fbb24dc604278e97f4688e82d3d91a318b98efc08d5dbfcbcbcab6443d116c`
   - [`packwiz-installer.jar` v0.5.14](https://github.com/packwiz/packwiz-installer/releases/download/v0.5.14/packwiz-installer.jar)
     — SHA-256 `c9f646908d340d84773948a9a7d98bc1dae250d35e1016dc6e2b8459760b5598`

   **Confira os hashes antes de usar** (no Linux: `sha256sum <arquivo>`; no Windows
   PowerShell: `Get-FileHash -Algorithm SHA256 <arquivo>`). O comando abaixo usa
   `--bootstrap-no-update` e `--bootstrap-main-jar`, então o bootstrap v0.0.3 **não** baixa a
   versão "latest" do instalador: roda exatamente o `packwiz-installer.jar` v0.5.14 que você
   conferiu. (Sem essas flags, o bootstrap consulta a release mais recente na internet a cada
   abertura.)
3. **Configurar o pré-lançamento:** *Edit* → *Settings* → *Custom commands* → marque
   *Custom commands* e preencha *Pre-launch command* com:

   ```text
   "$INST_JAVA" -jar packwiz-installer-bootstrap.jar --bootstrap-no-update --bootstrap-main-jar packwiz-installer.jar https://masterlxz.github.io/oficina/v/26.4.1/padrao/pack.toml
   ```

4. **Java e memória:** em *Settings* → *Java*, selecione Java 25 e reserve 4–6 GB de memória.
5. **Launch.** Na primeira abertura o instalador baixa os mods (inclusive os nossos `checkpoint`
   e `simplebutbetter`); nas seguintes ele sincroniza só o que mudou. Para trocar de perfil ou
   versão do Minecraft, mude só a URL do comando. Se a instância já tiver jars antigos de
   `checkpoint`/`simplebutbetter` copiados à mão em `minecraft/mods/`, apague-os antes do primeiro
   sync para não sobrar uma versão antiga ao lado da nova.

### Se o jogo não abrir

Rode o mesmo comando com `-g` dentro da pasta `minecraft/` da instância para ver o erro no
terminal:

```bash
<caminho-do-java-25>/bin/java -jar packwiz-installer-bootstrap.jar --bootstrap-no-update --bootstrap-main-jar packwiz-installer.jar -g https://masterlxz.github.io/oficina/v/26.4.1/padrao/pack.toml
```

Sem internet ou com o Pages fora do ar o pré-lançamento não consegue sincronizar; o erro aparece
no terminal/Prism. Pelo código da v0.5.14, o instalador pergunta antes de alterar Minecraft/loader
no `mmc-pack.json`; esse comportamento ainda não foi medido neste fluxo (P-03 do `project/PENDING.md`).

## Mod próprio: SimpleButBetter

O mod `simplebutbetter` (`mods/simplebutbetter/`) traz conveniências mínimas na tela de troca
e nos contêineres de armazenamento, sem quebrar a bancada nem inventar ofertas — usa o gerador
vanilha e o servidor continua validando tudo:

- **Trocas (`⇄`, `=`, `≤`, `*`, `▶`/`■`):** as conveniências da tela de troca descritas abaixo.
- **Ordenar contêiner (`⇄` linhas / `⇅` colunas):** dois botões 20×20 acima da moldura (ou à
  direita/topo em telas pequenas) nas telas de baú/duplo/armadilha/barril/baú de ender, shulker
  box, hopper e dispenser/dropper. O clique manda o modo ao servidor, que revalida o menu e ordena
  só os slots do contêiner (inventário do jogador intacto): junta pilhas parciais do mesmo
  item+componentes, ordena por id do item (`namespace:path`, crescente; empate estável) e joga
  vazios para o fim; em linhas preenche linha a linha, em colunas preenche coluna a coluna na
  grade do contêiner. Sem keybind/config/tooltip.
- **`⇄` (manual):** rerola as ofertas vanilhas de um villager ou wandering trader enquanto
  nenhuma troca foi feita ainda. Se já houve troca (ofertas usadas, XP > 0 ou nível diferente de
  1 no villager; oferta usada no wandering trader), os três controles **não aparecem**. Itens
  colocados nas slots de troca voltam ao inventário antes do reroll.
- **Modo (`=` / `≤` / `*`):** escolhe como o auto-reroll compara o alvo, que é sempre a oferta
  selecionada na lista: oferta exata (`=`, resultado + custos base), mesmo resultado com custo
  ≤ o custo base da referência (`≤`) ou só o mesmo resultado/item/componentes (`*`). O
  tooltip em inglês explica o modo e “Change match mode”.
- **Auto (`▶`/`■`):** repete o reroll a cada 4 ticks até a oferta-alvo aparecer; para sozinho
  quando casa, quando a tela fica inelegível/fecha, ao trocar o modo ou ao clicar de novo.
  Como o alvo é uma oferta que o servidor já gerou, ele é possível por construção (não há campo
  livre de item/preço) e não há teto de tentativas.

Os controles ficam em coluna à direita da tela de troca (20x20); botões só com símbolos, sem
keybind/config/mensagens, com tooltips literais em inglês. O jar é baixado e atualizado pelo
pack no Pages, junto dos mods de terceiros; o workflow `Pack` também o publica como artefato
`simplebutbetter-jar` (para servidor/instalação manual). Testes no Prism estão registrados como
P-12 (primeira fatia), P-13 (auto-reroll) e P-16 (ordenar contêineres) em `project/PENDING.md`.

## Mod próprio: Checkpoints

O mod `checkpoint` (`mods/checkpoint/`) guarda checkpoints nomeados do mundo usando o Git por
baixo, com interface em inglês. O jar é baixado e atualizado pelo pack no Pages, junto dos mods
de terceiros; o workflow `Pack` também o publica como artefato `checkpoint-jar` para o servidor
dedicado/instalação manual. Requer `git` instalado no `PATH` do Minecraft.

- **Na tela inicial:** botão **Checkpoints** (canto superior esquerdo) → escolha o mundo → tela
  com abas no topo para a `Main` (timeline atual) e as laterais (`Timeline 1`, `Timeline 2`, …;
  mais de quatro timelines viram páginas com `<`/`>`). A aba `Main` mostra a linha do tempo
  vertical com o checkpoint mais novo no topo, marcado como **Current** com borda verde. Clique
  num ponto ou cartão para selecionar um checkpoint; **Go back to this checkpoint** aparece
  quando há um checkpoint selecionado (com o mundo fechado ou aberto), e **Delete commits**
  aparece sempre que há um checkpoint selecionado, inclusive com o mundo aberto. Com o mundo
  aberto no singleplayer, a confirmação avisa que o jogo vai sair para o título, aplicar e
  reabrir o mundo. Voltar para um checkpoint antigo **preserva o topo
  antigo da Main como uma timeline lateral** (`Timeline 1`, `Timeline 2`, …) e move a `Main`
  para o checkpoint escolhido; **nenhum commit é criado automaticamente** — mudanças não salvas e
  arquivos novos não rastreados desde o último checkpoint são descartados (a confirmação avisa;
  o rollback de uma falha também descarta mudanças não salvas). Voltar para o próprio topo só
  reaplica os arquivos, sem criar timeline. Com o mundo aberto em outra instância (ou com o
  `session.lock` preso), o mod recusa a volta. Excluir commits remove o escolhido e todos os mais
  novos da `Main` (pede confirmação; os arquivos do mundo no disco não mudam e, se esvaziar a
  timeline, o próximo Save cria a raiz de novo). **Delete commits** não é preso ao
  `session.lock` e funciona também com o mundo aberto. O histórico pode ter várias timelines
  (ADR 0009). Checkpoints com screenshot mostram uma miniatura 32×18 à direita do cartão na
  `Main` e nas laterais (o texto encurta ao lado).
- **Timelines laterais na tela:** a aba de uma lateral mostra os commits dela em leitura (sem
  Save nem excluir), com **Rename** (nome novo em caixa, só para laterais; nunca para a `Main`)
  e **Switch to this timeline**, que pede confirmação: a lateral escolhida
  vira `Main` (e deixa de aparecer como lateral), os arquivos são aplicados e mudanças não salvas
  são descartadas; se a `Main` tiver commits, o topo atual dela vira uma lateral nova (se a
  lateral escolhida já estiver no mesmo commit do topo da `Main`, nada é guardado). Com o mundo
  aberto no singleplayer, a confirmação avisa que o jogo vai sair para o título, aplicar e
  reabrir o mundo.
- **No mundo (menu de pausa):** botão **Checkpoints** abre a mesma tela repaginada (abas,
  timeline visível, **Save checkpoint**, que salva o mundo e deixa o git rodar enquanto o jogo
  fica parado por alguns segundos). No Save com o mundo aberto, a caixa **Take screenshot**
  (marcada por padrão) captura o mundo sem a UI e guarda um PNG do checkpoint; se a captura ou
  a gravação falhar, o checkpoint ainda é salvo e a tela avisa `Checkpoint saved, but the
  screenshot could not be saved: ...`. Salvar sem mudanças continua dizendo `Nothing changed
  since the last checkpoint.` (o screenshot é descartado; não anexa ao checkpoint existente).
  **Go back to this checkpoint** e **Switch to this timeline** funcionam também com o mundo
  aberto no singleplayer: o jogo salva e sai para o título, aplica a ação com o mundo fechado,
  reabre o mundo e mostra o resultado no chat ao entrar; se a aplicação falhar (o store faz
  rollback), a tela de erro no título oferece **Open world** e **Back to title**. O servidor
  dedicado usa o mesmo jar e tem a seção própria abaixo (ADR 0004).
- **Editar checkpoint (singleplayer e servidor dedicado):** selecione um checkpoint (Main ou
  lateral) e clique em **Edit** para mudar o nome exibido e/ou marcar **Take screenshot**
  (desmarcado por padrão; no singleplayer fica escondido com o mundo fechado e no servidor
  quando o servidor não anuncia a feature de screenshot) para substituir a foto pela captura
  atual. O nome vai para `.git/checkpoint-meta/names` sem reescrever o commit (o assunto original
  continua no `git log`, mas deixa de ser encontrado por nome depois da edição); salvar sem
  mudanças não grava nada; se o nome mudar e a foto falhar, o nome fica e a tela avisa. No
  servidor dedicado, o **Edit** só aparece para op quando o servidor anuncia a feature de edição
  (servidor antigo não mostra); a foto vai como preview 320×180 ≤ 256 KiB e é validada no
  servidor.
- **Timelines e excluir commits (núcleo):** `Main` é sempre a timeline atual; as laterais ficam
  em `.git/refs/checkpoint/timelines/tN` com nome editável em `.git/checkpoint-meta/timelines`.
  Trocar de timeline consome a lateral escolhida (vira `Main`) e guarda o topo anterior como
  lateral nova; renomear só vale para laterais (nome único, até 200 caracteres, sem `Main`);
  excluir um commit remove ele e todos os mais novos da timeline (excluir o primeiro esvazia a
  timeline; os arquivos do mundo no disco não mudam; depois de Save com mudanças e de Delete
  commits o mod roda `git gc --auto --quiet` best-effort — falha só vai para o log, sem falhar o
  Save/Delete — com os limiares padrão do git (`gc.auto`: só depois de milhares de objetos
  soltos; objetos excluídos seguem a retenção padrão do git; ver P-07). Nomes de
  checkpoint e de timeline com `§` ou caracteres Unicode de formatação (`Cf`) são recusados
  (assuntos de commits antigos nesses históricos são limpos na exibição) para evitar texto
  forjado na tela.
- **Sem comandos:** `/checkpoint` foi removido; o servidor dedicado usa a tela remota no menu de
  pausa (veja a seção abaixo).
- **O que é guardado:** a pasta `saves/<mundo>/` inteira, num repositório Git dentro dela
  (`saves/<mundo>/.git`). `session.lock` fica fora do histórico. O screenshot opcional fica em
  `.git/checkpoint-meta/screenshots/<hash>.png`, dentro do `.git` do mundo e fora dos commits
  (não altera o hash do checkpoint); excluir commits apaga os PNGs de hashes que não sobraram
  em nenhuma timeline e os temporários `.png.tmp` deixados por crash, mesmo de checkpoint vivo
  (o tamanho/medição do `.git` segue em P-07; o mod roda `git gc --auto` após Save/Delete, com os
  limiares padrão do git). O primeiro salvamento cria o
  repositório; os seguintes são incrementais. O mod usa um índice Git próprio em
  `.git/checkpoint-meta/index` (`GIT_INDEX_FILE`), separado do `.git/index` legado (que fica
  intocado); para inspecionar o mundo com `git` externo, use
  `GIT_INDEX_FILE=.git/checkpoint-meta/index` ou o índice antigo estará defasado. O mod só usa um
  `.git` criado por ele (se a pasta já tiver um `.git` de outra ferramenta ou for symlink, ele
  recusa e explica na tela); mundos em pasta symlink também não aparecem na lista. Mundos já
  versionados pela versão anterior (`versoes`) continuam abrindo: o marcador e a pasta de hooks
  antigos são aceitos.

Para gerar o jar localmente (precisa de Java 25 e Gradle 9.9, ou use o CI):
`cd mods/checkpoint && gradle build` (o workflow `Pack` roda os testes com `gradle build`,
publica o artefato `checkpoint-jar` e inclui o jar no pack).

### No servidor dedicado (Fabric/Crafty)

O mesmo jar `checkpoint-*.jar` funciona no cliente e no servidor (`environment: "*"`), mas
desde a Fatia 1 do multiverso (ADR 0009) **os comandos `/checkpoint` foram removidos**. Na
Fatia 4b-1 (Etapa 2 do ADR 0004), conectado a um servidor dedicado com o mod (fora de LAN), o
menu de pausa ganha **Checkpoints** para quem tem cheats/op: o cliente pergunta ao servidor por
handshake (`CAPABILITY`) e só mostra o botão quando a permissão é confirmada (não-op não vê o
botão; quem clicar por outro caminho recebe `You need cheats to use Checkpoints.`). Com o
servidor numa versão antiga sem `CAPABILITY`, o botão aparece em modo legado depois de 5 s na
primeira abertura da sessão (nas seguintes e no resize, na hora) e `You need cheats to use
Checkpoints.` continua valendo no clique. O op vê as
timelines/checkpoints do mundo do servidor (abas, `Current`, 3 por página, miniaturas 32×18
dos checkpoints com preview remoto válido, 320×180 ≤ 256 KiB) e pode **Save checkpoint**: na Fatia 4b-4b o Save remoto
ganhou a caixa **Take screenshot** (marcada por padrão; o cliente captura sem a GUI, recorta
em 16:9 e envia um preview 320×180 ≤ 256 KiB; o servidor salva o mundo, commita e guarda o PNG
em `.git/checkpoint-meta/screenshots/<hash>.png`; se o screenshot falhar o checkpoint fica
salvo e a tela mostra `Checkpoint saved, but the screenshot could not be saved: ...`, e se
nada mudou nenhuma screenshot é gravada). As miniaturas são carregadas depois da lista pelo
pedido `THUMBNAILS` (até 3 por página; arquivos inválidos ou grandes demais são omitidos). Em
servidor antigo sem as features (`CAPABILITY` com `features = 0` ou modo legado) a caixa de
screenshot não aparece e as miniaturas não são pedidas. Na Fatia 4b-2 a `Main` com
checkpoint selecionado ganhou **Go back to this checkpoint** e as laterais **Switch to this
timeline**, com confirmação: o servidor só **agenda** a ação em
`config/checkpoint/pending-restore.txt` (v2 com `action=restore` ou `action=switch`; o v1 antigo
continua aceito) e mostra `Going back to "<nome>" scheduled. Restart the server to apply it.`
ou `Switch to "<nome>" scheduled. Restart the server to apply it.`. A ação é aplicada no
`SERVER_STOPPED` (mundo fechado/`session.lock` liberado) como no singleplayer — Go back preserva
o topo atual da Main como lateral; Switch consome a lateral escolhida e preserva o topo atual
como lateral nova — e o próximo start lê o mundo trocado; reinicie pelo Crafty. Um pedido novo
sobrescreve o pendente anterior (o último vence); falha no apply mantém o arquivo e registra a
causa no log do servidor. A ação só roda numa parada graciosa (`SERVER_STOPPED`): crash/kill não
aplica e deixa o pendente armado para a próxima parada graciosa (o start avisa no log; se a
parada anterior aplicou mas não conseguiu apagar o arquivo, o admin deve inspecionar o mundo e
remover `config/checkpoint/pending-restore.txt` antes de parar de novo). Um **Save checkpoint**
feito depois do agendamento e antes do stop pode mudar a Main: a lateral preservada/criada e o
`alreadyAtTarget` do Go back são decididos no stop, não na confirmação. Na Fatia 4b-3 a tela
remota ganhou **Delete commits** na `Main` (com checkpoint selecionado, mesma cascata e
confirmação do local) e **Rename** nas laterais (mesma tela de rename); os dois executam **na
hora** no servidor, sem pendente/restart, porque só movem refs/gravam o metadado de nomes e não
tocam nos arquivos do mundo em disco (como no singleplayer com o mundo aberto; o servidor
revalida alvo/hash/nome e recusa nome duplicado). O **Delete** leva o topo da `Main` que a
lista mostrou e é recusado com `The checkpoint list changed. Reopen Checkpoints and try again.`
se o topo da `Main` mudou desde que a lista foi carregada (por exemplo, outro op salvou ou
excluiu; nada é apagado). Cuidado: um **Delete** do alvo de
um **Go back** já agendado faz a aplicação falhar na parada e deixa o pendente armado até o
admin remover o arquivo (renomear lateral não afeta Switch). Quem não é op não vê o botão
**Checkpoints** (handshake `CAPABILITY` negado; com servidor antigo sem `CAPABILITY` o botão
aparece após 5 s na primeira abertura em modo legado — nas seguintes, na hora — e o clique
continua recusado); se tentar por outro caminho,
recebe `You need cheats to use Checkpoints.` no padrão de erro da tela. Com a feature de edição
remota no `CAPABILITY`, o op com checkpoint selecionado vê **Edit** e pode mudar o nome exibido
(rótulo no servidor, sem reescrever o commit) e/ou trocar a foto por um preview novo (320×180 ≤
256 KiB), com os mesmos avisos/erros da edição local; a lista remota mostra o rótulo novo.
A instalação segue exigindo **Fabric 26.4.1 + Fabric API**, o jar em `mods/` e `git` no `PATH`.

## Como o projeto é organizado

```text
versions/<versao-minecraft>/
  pack.toml                 # fonte: nome, versão do pack, Minecraft e loader (sem hashes)
  core/                     # sempre incluído; mesmo layout de um módulo
  modules/<id>/             # mods/ e resourcepacks/ (metadados *.pw.toml + texturas nossas), config/, shaderpacks/ (só *.pw.toml)
  profiles/<perfil>.toml    # lista de módulos habilitados
mods/<id>/                  # mod próprio: projeto Gradle independente, fora do pack
  gradle.properties         # alvo: Minecraft, loader, Loom, Fabric API e Java
  build.gradle
  src/
tools/compose.py            # monta o pack em diretório descartável e roda packwiz refresh
tools/tests/test_compose.py # testes do compositor (stdlib unittest)
```

Regras de módulo:

- Módulo **não depende de módulo**. Se dois módulos precisam do mesmo mod, ele sobe para o
  `core/`; se um só precisa, fica no módulo dele.
- Colisão de caminho entre módulos (ou com o `core/`) falha no teste com as duas origens.
- `.pw.toml` em `mods/`, `resourcepacks/` ou `shaderpacks/` (nível raiz): `mods/` aponta para
  `.jar`; `resourcepacks/`/`shaderpacks/` para `.zip`, e a URL também termina nessa extensão
  (caixa indiferente na URL). Só aceita `https` em `cdn.modrinth.com`, hash
  `sha1`/`sha256`/`sha512` válido e `update.modrinth`. Qualquer colisão de caminho (inclusive
  destino de metadado), ignorando caixa/Unicode NFC, contra outro metadado, arquivo ou pasta
  solta, falha. Bloco `[option]` do packwiz é proibido: ligar/desligar módulo é pelo perfil.
  `shaderpacks/` só aceita `.pw.toml`.
- Sem `.jar` de mod de terceiro no repositório; resource packs e shaders de terceiros são
  referenciados no Modrinth, nunca copiados.

### Mudar o pack (desenvolvimento)

- **Ligar/desligar módulo:** edite `profiles/padrao.toml` (lista `modules`).
- **Adicionar mod:** crie `modules/<id>/mods/<slug>.pw.toml` com os dados da versão do Modrinth
  (URL `cdn.modrinth.com`, hash, `update.modrinth`), compatível com o Minecraft e o Fabric da
  pasta `versions/<versao>/`.
- **Adicionar resource pack / shader pack:** crie `modules/<id>/resourcepacks/<slug>.pw.toml`
  ou `modules/<id>/shaderpacks/<slug>.pw.toml` com os mesmos campos, mas `filename` `.zip`
  (sem espaços) e URL/hash da versão do Modrinth. O packwiz/Prism baixam o zip; **ativar** o
  resource pack e escolher o shader no Iris é manual no jogo. Deixe todos os packs de ajuste
  (Default Dark Mode, Fancy Items+, Fancy Glint+, Isometric Cubic Sun & Moon, Low Fire, Low
  Shield) acima do Faithful, com Fancy Items+ acima de Fancy Glint+.
- **Montar localmente:** na raiz do repo, compile os mods próprios (`(cd mods/<id> && gradle build)`)
  e rode
  `python3 tools/compose.py build-all --packwiz <caminho-do-packwiz> --out _site --mod-jar checkpoint=mods/checkpoint/build/libs/checkpoint-<versao>.jar --mod-jar simplebutbetter=mods/simplebutbetter/build/libs/simplebutbetter-<versao>.jar`
  (Python 3.11+; o CI constrói o packwiz num commit fixado e passa os jars que ele compilou).
- **Testes:** rodam no CI (`Pack`, job `test`) e localmente com
  `python3 -m unittest discover -s tools/tests -v`.
- **Publicação:** push/merge na `main` dispara o workflow `Pack`, que testa, monta o site
  completo em `_site/v/<versao>/<perfil>/` e publica no GitHub Pages (source GitHub Actions).
  O Prism sincroniza na próxima abertura.

### Criar o pack para outra versão do Minecraft

Cada pasta `versions/<mc>/` é independente e convive com as outras: o workflow `Pack` valida e
publica todas as versões encontradas em `/v/<mc>/<perfil>/pack.toml`, e a URL antiga continua
viva. Para abrir uma versão nova sem mexer nas existentes:

1. Copie `versions/26.4.1/` para `versions/<nova>/` e edite `versions/<nova>/pack.toml`
   (`[versions] minecraft = "<nova>"`, `fabric = "<loader>"` e `description`). O compositor
   recusa se `minecraft` não bater com o nome da pasta.
2. Em cada `.pw.toml` de `core/` e `modules/`, troque a versão do Modrinth pela build Fabric
   compatível com `<nova>`: `filename`, `download.url`, `download.hash` e
   `update.modrinth.version` mudam; `update.modrinth.mod-id` permanece. Atualize o
   `fabric-api.pw.toml` em `core/`. Remova ou substitua um mod sem build para `<nova>` e ajuste
   os módulos/perfis.
3. Confira o Java exigido por `<nova>` (26.4.1 usa Java 25) e selecione-o no Prism.
4. No Prism, crie/edite a instância com `<nova>` + Fabric e aponte o comando de pré-lançamento
   para `https://masterlxz.github.io/oficina/v/<nova>/<perfil>/pack.toml`.
5. Push/merge na `main`: o `Pack` valida core, cada módulo e cada perfil de todas as versões e
   publica o site.

Core, módulos e perfis são copiados por versão (não há herança entre `versions/`): um ajuste
feito em um módulo só em uma versão não aparece nas outras.

### Mods próprios (`mods/<id>/`)

Cada mod próprio é um projeto Gradle independente, com um alvo único de Minecraft declarado em
`mods/<id>/gradle.properties`: `minecraft_version`, `loader_version`, `loom_version`,
`fabric_api_version` e `java_version`. O build usa esses valores e os expande em
`fabric.mod.json` (`depends`) e no `compatibilityLevel` do mixin; não repita o número da versão
nos JSONs. O workflow `Pack` compila os dois mods, valida o `id`/versão/nome do jar e inclui
`mods/<id>-<versao>.jar` no pack só na versão cujo `minecraft_version` casa (o jar não é
rastreado no repo). Para portar um mod a outra versão do Minecraft, edite esse arquivo e, se a
API mudou, o código Java. Atenção ao CI: o workflow `Pack` fixa hoje JDK 25 e Gradle 9.9.4 em
`.github/workflows/pack.yml`; para `java_version` maior que 25 (ou um `loom_version` que peça
outro Gradle), é preciso atualizar o workflow também (mudança de CI precisa de aprovação do
dono). Duas versões do mesmo mod coexistindo exigiriam um projeto/pasta separado por versão —
decisão a tomar quando houver demanda.

## Licença e créditos

Código, configurações e conteúdo próprio deste repositório: MIT (`LICENSE`). Mods, resource
packs e shader packs referenciados pertencem aos seus autores e são baixados das páginas
oficiais no Modrinth; as licenças de cada um continuam valendo. O
[packwiz](https://github.com/packwiz/packwiz) (MIT) e o
[packwiz-installer-bootstrap](https://github.com/packwiz/packwiz-installer-bootstrap) (MIT) são
ferramentas de terceiros usadas para montar e instalar o pack.
