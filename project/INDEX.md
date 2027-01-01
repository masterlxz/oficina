# Oficina: estado do projeto

## Como usar este arquivo

| Para saber sobre | Leia |
|---|---|
| Requisitos, regras de módulo e como mudar o pack | `SPEC.md` |
| Visão geral, decisões vigentes e stack | `OVERVIEW.md` |
| Itens em aberto e o que não foi verificado | `PENDING.md` |
| Decisões tomadas e seus motivos | `adr/` |
| Log de sessões (mais recente no topo) | `SESSIONS.md` |

**Ao começar uma sessão:** leia `OVERVIEW.md`, a última entrada de `SESSIONS.md` e `PENDING.md`.
**Ao terminar:** atualize `SESSIONS.md`, `PENDING.md` e `OVERVIEW.md` se mudar o estado.
**Fluxo:** branch por tarefa, PR por intenção, CI verde antes de mesclar.

## Decisões vigentes

- ADR 0001: layout modular (`versions/<mc>/` + `core/` + `modules/<id>/` + perfis), packwiz +
  Prism, repo público MIT.
- ADR 0002 (nomes históricos; atualizado pelo ADR 0003 e pelo ADR 0009): mod próprio `versoes`
  no monorepo (`mods/versoes/`, ADR 0001 ajustado), git do sistema dentro de
  `saves/<mundo>/.git`; a linha única sem branches foi substituída pelas timelines do ADR 0009.
- ADR 0003: mod renomeado para `checkpoint` (`mods/checkpoint/`), código/interface em inglês,
  linha do tempo vertical (mais recente no topo); aceita `.git` da versão anterior (`versoes`);
  os comandos e commits automáticos citados foram substituídos pelo ADR 0009.
- ADR 0004: mod universal em servidor dedicado Fabric (permissão por cheats/op, `PendingRestore`
  fora do mundo aplicado no `SERVER_STOPPED` com mundo fechado/lock liberado e Restart do
  Crafty); os comandos `/checkpoint` foram removidos no ADR 0009. Na Fatia 4b-1 a Etapa 2
  começou: tela remota no menu de pausa (payloads Fabric, usuário op) lista
  timelines/checkpoints e faz Save no servidor dedicado, sem screenshot; na Sessão 20 (Fatia
  4b-2) Go back/Switch remotos agendam restore/switch no `pending-restore.txt` v2, aplicado no
  `SERVER_STOPPED`; na Sessão 21 (Fatia 4b-3) Rename e Delete remotos executam na hora no
  servidor (metadado/refs, sem pendente/restart; protocolo v1 com kinds RENAME/DELETE); na
  Sessão 22 (Fatia 4b-4a) o botão **Checkpoints** só aparece para op via handshake
  `CAPABILITY`; na Sessão 22 (Fatia 4b-4b) o Save remoto ganhou screenshot opcional (preview
  320×180 ≤ 256 KiB) e a lista remota miniaturas 32×18 (`THUMBNAILS`).
- ADR 0009: `checkpoint` multiverso: na Fatia 1, `main` é sempre a timeline atual; voltar para
  checkpoint antigo preserva o topo antigo como timeline lateral (`Timeline N`) e move `Main`,
  sem commits automáticos; trocar timeline consome a lateral; renomear só laterais; excluir
  commit trunca ele e os mais novos; metadado em `.git/checkpoint-meta/timelines`; comandos
  removidos. Na Fatia 2 a tela foi repaginada (abas Main/laterais, `Current` com borda verde,
  commits da lateral em leitura, Rename, Switch com mundo fechado, Delete commits com confirmação,
  3 por página). Na Fatia 3 o Save ganhou screenshot opcional (caixa "Take screenshot" marcada
  por padrão com o mundo aberto; PNG em `.git/checkpoint-meta/screenshots/<hash>.png` fora do
  commit; miniatura 32×18 no cartão). Na Fatia 4a, voltar/trocar com o mundo aberto no
  singleplayer sai para o título, aplica com o mundo fechado, reabre o mundo e mostra o
  resultado no chat (erro: tela com **Open world**/**Back to title**). Na Fatia 4b-1 o menu de
  pausa em servidor dedicado com o mod ganha **Checkpoints** para op listar timelines/
  checkpoints e fazer **Save** via payloads Fabric em chunks, sem comandos; na Fatia 4b-2
  (Sessão 20) Go back/Switch remotos agendam restore/switch no pendente v2 aplicado no
  `SERVER_STOPPED`; na Sessão 21 (Fatia 4b-3) Rename e Delete remotos executam na hora no
  servidor (metadado/refs); na Sessão 22 (Fatia 4b-4a) o botão **Checkpoints** só aparece para
  op via handshake `CAPABILITY`; na Sessão 22 (Fatia 4b-4b) o Save remoto ganhou screenshot
  opcional (preview 320×180 ≤ 256 KiB) e a lista remota miniaturas 32×18 (`THUMBNAILS`).
- ADR 0005: mod `simplebutbetter` (`mods/simplebutbetter/`), interface mínima com botão-símbolo
  `⇄` na tela de troca para rerolar ofertas vanilhas de villager/wandering trader antes da
  primeira troca; some quando travado. A distribuição do jar foi mudada pelo ADR 0008: ele vai
  pelo pack/Pages; o artefato `simplebutbetter-jar` do Actions continua para servidor/instalação
  manual.
- ADR 0006: `simplebutbetter` auto-reroll com alvo na oferta selecionada (`TradeTarget` 3 modos
  `=`/`≤`/`*`, custos base; `AutoReroll` no cliente a cada 4 ticks, sem teto); três controles na
  coluna direita da tela de troca com tooltips em inglês; servidor/payload intactos.
- Estrutura multi-versão (Sessão 11): `versions/<mc>/` são independentes e o compositor publica
  todas em `/v/<mc>/<perfil>/`; alvo dos mods próprios em `mods/<id>/gradle.properties` (o
  workflow `Pack` fixa JDK 25/Gradle 9.9.4); passo a passo no README.
- ADR 0007: módulo `visual` (resource packs e shader packs referenciados por `.pw.toml` no
  Modrinth, `resourcepacks/`/`shaderpacks/` aceitos pelo compositor; Faithful 64x, Isometric
  Cubic Sun & Moon, Low Fire/Low Shield, Fancy Items+/Fancy Glint+, Default Dark Mode, Iris,
  LambDynamicLights, TrueLightFX Lite; ItemPhysic Lite e CreativeCore no ADR 0013); Sodium no
  `core/` porque o Iris exige; ativação/ordem manual (P-14).
- ADR 0008: mods próprios `checkpoint` e `simplebutbetter` compilados e entregues pelo pack no
  Pages como `mods/<id>-<versao>.jar` (arquivo solto, sem `.pw.toml`; workflow `Pack` absorve o
  `Mod`), validados por id/versão/nome e só na versão cujo `minecraft_version` casa; primeiro
  sync real no Prism em P-15.
- ADR 0010: site oficial estático no Pages gerado por `tools/site.py` (stdlib) a partir do
  `_site` composto, assets/config em `site/`, chamado no `pack.yml` antes do `diff -ru` de
  determinismo; publicação no Modrinth (modpack + `checkpoint` + `simplebutbetter`) via job `publish` no
  `pack.yml` com `MODRINTH_TOKEN` em environment restrito à `main` (`tools/mrpack.py` +
  `tools/modrinth_publish.py`; P-20 registra o que falta do lado do Modrinth e os limites
  residuais; na Sessão 29, PR #391, os dois scripts ganharam validação de host/redirect, tetos de
  download/API, nomes de Windows e classificação de erro, com validação completa antes de
  publicar); UI in-game no
  PR #382 (Sessão 28: paleta de `site/style.css` e painéis sobre os widgets atuais, sem mudar
  layout/textos/fluxo; verificação visual em P-21).
- ADR 0011: o modpack passa a se chamar **Vanilla But Better** (slug/arquivo
  `vanilla-but-better`); `oficina` continua como projeto/repositório/Pages/site e nos mods
  próprios. Modrinth do modpack usa `vanilla-but-better` (P-20); CurseForge fica em P-22.
- ADR 0012: ordenar contêineres no `simplebutbetter` (P-16): dois botões 20×20 (`⇄` linhas,
  `⇅` colunas) nas telas de `ChestMenu`/`ShulkerBoxMenu`/`HopperMenu`/`DispenserMenu`; payload
  booleano `simplebutbetter:sort`; servidor valida menu/`stillValid` e ordena só os slots do
  contêiner (merge por item+componentes, id crescente, estável; colunas em grade 9×N/9×3/5×1/3×3),
  sem inventário do jogador, Crafter ou menus modados.
- ADR 0013: P-17 item dropado no chão deitado e parado (só efeito visual, client-side): adota o
  pronto **ItemPhysic Lite** 1.6.13 + **CreativeCore** 2.14.28 no módulo `visual` (`.pw.toml`
  pinados; passo 0 e divergência de licença LGPL na ADR; conferência visual no Prism em P-17).
- ADR 0014: P-22 publicação no CurseForge (`tools/curseforge.py`, `project/curseforge.toml`, job
  `publish_curseforge` no `Pack`): modpack parcial (só o que existe no CF; sem Fancy Items+,
  Fancy Glint+, Isometric Cubic Sun & Moon e TrueLightFX Lite; Jade 26.4.1) + `checkpoint` e
  `simplebutbetter`; upload não idempotente, checagem de duplicata via Core API; setup manual
  dos 3 projetos/segredos pelo dono; risco de a moderação do CF recusar o manifest gerado.
