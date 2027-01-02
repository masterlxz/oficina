# Oficina — especificação

## Objetivo

Manter o modpack **Vanilla But Better** (slug/arquivo `vanilla-but-better`, ADR 0011) para
Minecraft Java **26.4.1** com **Fabric 0.20.1** em um único repositório público (`oficina`,
guarda-chuva das ideias de Minecraft do dono), de forma modular: o pack é composto por um núcleo
(`core/`) mais módulos (`modules/<id>/`) e um perfil (`profiles/<perfil>.toml`) diz qual conjunto
de módulos é publicado. O dono joga pelo Prism Launcher e recebe atualizações automaticamente a
cada abertura; pedidos de mudança são feitos pelo chat e viram edições no repositório.

## Requisitos

1. Repositório público `masterlxz/oficina`, licença MIT para nosso código/configs/texturas.
2. Alvo atual: Minecraft 26.4.1 + Fabric 0.20.1. Versões futuras do Minecraft convivem em
   `versions/<versao>/`, cada uma com URL própria no Pages.
3. Distribuição por packwiz: `.pw.toml` referencia arquivos oficiais no Modrinth (`cdn.modrinth.com`)
   com hash; nenhum jar de mod de terceiro entra no repositório ou no Pages. Os jars dos mods
   próprios são compilados no CI, não são rastreados no repo e entram no pack gerado (Pages)
   como arquivos soltos `mods/<id>-<versao>.jar`.
4. Atualização no Prism por `packwiz-installer-bootstrap` no comando de pré-lançamento, apontando
   para `https://masterlxz.github.io/oficina/v/<versao>/<perfil>/pack.toml`.
5. Módulos são unidades verificáveis: só subpastas `mods/`, `config/`, `resourcepacks/`,
   `shaderpacks/`; módulo não
   depende de módulo (se dois módulos usam o mesmo mod, ele vai para o `core/`); colisão de caminho
   falha; ligar/desligar é via perfil, nunca `[option]` do packwiz.
6. `tools/compose.py` (Python stdlib) compõe um pack descartável, valida e roda `packwiz refresh`.
   O CI testa `core` sozinho, `core` + cada módulo e cada perfil, e verifica determinismo.
7. CI/Pages: workflow de teste sem permissão de escrita; deploy em job separado (`pages: write`,
   `id-token: write`), só na `main`; actions e fonte do packwiz fixadas; `guard` obrigatório pela
   ruleset. O Pages publica o pack em `/v/<mc>/<perfil>/` e o site estático gerado por
   `tools/site.py` a partir desse pack composto (assets/config em `site/`, determinístico,
   chamado duas vezes antes do `diff -ru _site _site2`).
8. Mods próprios em Java vivem em `mods/<id>/` no mesmo repositório (ADR 0002, ADR 0003,
   ADR 0004, ADR 0005, ADR 0008, ADR 0009). O primeiro é `mods/checkpoint/` (Fabric 26.4.1,
   Java 25), interface em inglês e linha do tempo vertical, testado e compilado pelo workflow
   `Pack`; o histórico é um multiverso de timelines com a `Main` sempre atual, timelines
   laterais auto-nomeadas/editáveis, sem commits automáticos e excluir commits em cascata
   (ADR 0009; comandos `/checkpoint` removidos; a Fatia 4b-1 trouxe a tela remota no menu de
   pausa em servidor dedicado para op listar timelines/checkpoints e salvar via payloads Fabric;
   a Fatia 4b-2 acrescentou Go back/Switch remotos, que agendam restore/switch no
   `pending-restore.txt` v2 e são aplicados no `SERVER_STOPPED`/Restart do Crafty; a Fatia 4b-3
   acrescentou Rename/Delete remotos, executados na hora no servidor (refs/metadado, sem
   restart); a Fatia 4b-4a escondeu o botão Checkpoints de não-op via handshake `CAPABILITY`;
   a Fatia 4b-4b acrescentou screenshot opcional no Save remoto (preview 320×180 ≤ 256 KiB
   enviado em chunks) e miniaturas 32×18 na lista remota via `THUMBNAILS`). O segundo é
   `mods/simplebutbetter/` (Fabric 26.4.1, Java 25): botão-símbolo `⇄` na tela de troca para
   rerolar ofertas vanilhas de villager/wandering trader antes da primeira troca, mais os
   controles de modo (`=`/`≤`/`*`) e auto-reroll (`▶`/`■`) com alvo na oferta selecionada (ADR
   0006; sem quebrar bancada, some quando travado, tooltips literais em inglês, sem keybind/
   config/mensagens); e, na Sessão 32 (ADR 0012), dois botões `⇄` linhas/`⇅` colunas nas telas
   de contêineres de armazenamento (`ChestMenu`, `ShulkerBoxMenu`, `HopperMenu`,
   `DispenserMenu`), com ordenação no servidor que agrupa por item+componentes, ordena por id e
   preenche em linhas ou colunas, sem tocar o inventário do jogador. O workflow `Pack` compila
   os dois mods, publica os artefatos
   (`checkpoint-jar`, `simplebutbetter-jar`) e passa `--mod-jar <id>=<caminho>` ao compositor,
   que valida o jar (`zip`, `fabric.mod.json` com `id` igual à pasta e `version` igual a
   `mod_version` de `gradle.properties`, nome `<id>-<versao>.jar`, teto de tamanho/entradas,
   hash conferido) e o inclui como arquivo solto `mods/<id>-<versao>.jar`
   no pack, só na versão cujo `minecraft_version` de `mods/<id>/gradle.properties` casa. O jar
   não é rastreado no repo; o Prism o baixa junto dos mods de terceiros, e o jar do servidor
   dedicado continua disponível no Pages/artefato.

## Fora de escopo agora

- zip de instância Prism, resource packs/texturas nossos, outras versões do Minecraft além de
  26.4.1, hospedagem gerenciada/outro loader.
- Publicar recursos de terceiros no Modrinth (o `.mrpack` e os mods próprios são publicados via
  job `publish` do `Pack`; ver ADR 0010 e README).
- Auto-restart do servidor e restore/troca ao vivo sem restart (Etapa 2; ADR 0004).
- Pausa de saves automáticos via mixin, compactação/`git gc` e recuperação automática de lock
  antigo de crash (o índice do mod é `.git/checkpoint-meta/index`, com lock próprio; decisões em P-07).
- Verificação em CI de que o Minecraft inicia ou de que os mods não conflitam (depende de
  jogar no Prism; registrado como não verificado).

## Como adicionar/atualizar

- **Perfil:** editar `versions/<versao>/profiles/<perfil>.toml` (chave `modules`).
- **Mod:** criar `versions/<versao>/modules/<id>/mods/<slug>.pw.toml` com `name`, `filename`,
  `side`, `[download]` (hash, URL `https://cdn.modrinth.com/...`), `[update.modrinth]`
  (`mod-id`, `version`). Sem `[option]`. `filename` termina em `.jar`.
- **Resource pack / shader pack de terceiro:** `resourcepacks/<slug>.pw.toml` ou
  `shaderpacks/<slug>.pw.toml` com o mesmo formato, mas `filename` e URL terminando em `.zip`
  (caixa indiferente na URL); colisão de caminho (inclusive destino de metadado), ignorando
  caixa/Unicode NFC, com outro metadado, arquivo ou pasta solta falha. A URL/hash/versão vêm
  do Modrinth e o arquivo não é copiado para o repo (ADR 0007). `shaderpacks/` só aceita
  `.pw.toml`; `resourcepacks/` também aceita arquivos soltos de um pack nosso.
- **Versão nova do Minecraft:** criar `versions/<nova>/` copiando/adaptando `pack.toml`, `core/`,
  `modules/` e `profiles/` (passo a passo no `README.md`); o build publica todas as versões
  existentes.
- **Mod próprio:** o alvo (Minecraft, loader, Loom, Fabric API e Java) fica em
  `mods/<id>/gradle.properties` e é expandido em `fabric.mod.json`/mixin no build. O workflow
  `Pack` fixa hoje JDK 25 e Gradle 9.9.4 em `.github/workflows/pack.yml`; `java_version` maior
  que 25 ou um `loom_version` que peça outro Gradle exige atualizar o workflow (com aprovação
  do dono). O jar entra no pack por `--mod-jar <id>=<caminho>`; sem `--mod-jar` para cada
  `mods/<id>/`, `build-all` falha, e o jar só é incluído na versão cujo `minecraft_version`
  casa (alvo sem `versions/<mc>` falha).

## CurseForge (P-22, ADR 0014)

O job `publish_curseforge` do `Pack` publica o modpack **Vanilla But Better** e os mods próprios
`checkpoint`/`simplebutbetter` no CurseForge quando `CURSEFORGE_ENABLED=true` na `main`, usando
`tools/curseforge.py` e o mapeamento pinado `project/curseforge.toml` (`projectID`/`fileID`/
hashes dos arquivos do CurseForge). O pack do CurseForge é parcial: omite Fancy Items+, Fancy
Glint+, Isometric Cubic Sun & Moon e TrueLightFX Lite (não existem no CF) e usa Jade 26.4.1
(em vez de 26.4.3); os demais mods/recursos têm o mesmo conteúdo do Modrinth. O upload do
CurseForge não é idempotente; o script checa arquivo público via Core API e não repete POST
após erro incerto. Segredos: `CURSEFORGE_TOKEN` (upload) e `CURSEFORGE_API_KEY` (Core API) no
environment `curseforge`; `CURSEFORGE_ENABLED=true` é variable de repositório.
