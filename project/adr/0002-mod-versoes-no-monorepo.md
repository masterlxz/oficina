# 0002: Mod `versoes` no monorepo, com git do sistema e versões dentro do mundo

> **Nota (Sessão 3):** o nome, os ids, o idioma e a tela mudaram no ADR 0003 (`checkpoint`,
> interface em inglês, linha do tempo vertical); os nomes abaixo são o registro histórico da
> decisão original.
>
> **Nota (Sessão 15):** o modelo linear sem branches, os commits automáticos de restore e os
> comandos foram substituídos pelo ADR 0009 (timelines multiverso com `Main` sempre atual,
> sem commits automáticos, excluir commits em cascata e sem `/checkpoint`).

**Data:** 2026-12-29. **Status:** aprovado pelo dono (2026-12-29, "pode seguir com as
recomendações", "pode sim nas duas"). Ajusta o ADR 0001 e o SPEC: mods próprios saem do
"fora de escopo" e passam a viver em `mods/<id>/` no mesmo repositório.

## Contexto

O dono sempre quis uma tela dentro do Minecraft para versionar mundos: guardar versões com nome,
ver a linha do tempo e voltar a uma versão antiga, usando termos simples e sem branches. Já houve
um protótipo no `mcgit` (launcher em Rust: git do sistema, `.git` dentro de `saves/<mundo>/`,
restore não destrutivo que recusa com o mundo aberto, benchmark de 40 MB mostrando que objetos
soltos crescem ~5,3 MB por snapshot e `git gc --aggressive` volta ao tamanho de ~1). O dono quer
tudo no mesmo repositório do `oficina`, sem repo novo.

Busca de pronto (passo 0) em 2026-12-29:
- **FastBack** (`pcal43/mc-fastback`, GPL-2.0, 228 mil downloads, Fabric 26.4.1 ativo): backup
  incremental com Git e JGit/git nativo dentro de `saves/<mundo>/.git`, comandos `/backup ...`.
  Usa `git` e `git-lfs` nativos desde 0.17.1 (diz que JGit era "muito menos performático" e
  "unreliable"), pausa saves automáticos via mixin durante o `git add`, e o restore sempre cria
  um mundo novo. Não tem tela (roadmap). GPL impede copiar código para o nosso MIT.
- **Ignis** (MIT, comandos/commits/branches) só até 1.21.1; **GitMC** (MIT) só 26.1;
  **ChronoVault** só NeoForge 1.21.1; **AposaBackup** só até 26.2.
- Veredito: **criar** (aprendizado assumido + UX que nenhum pronto cobre em 26.4.1/MIT: tela,
  termos didáticos, voltar no mesmo mundo).

## Decisão

- **Layout:** mod em `mods/versoes/` (Gradle + Fabric Loom `1.20.2`, Java 25, Minecraft 26.4.1,
  Fabric loader 0.20.1, Fabric API `0.170.1+26.4.1`, mod id `versoes`). CI pelo workflow
  `mod.yml`: job `versoes` só leitura, actions fixadas por SHA, testa/compila e sobe o jar como
  artefato `versoes-jar` (retenção de 7 dias). O jar não entra no pack/Pages agora: é baixado e
  copiado à mão para `mods/` da instância no Prism.
- **Modelo de versões:** linear, sem branches/merge; cada versão é um commit com o nome escolhido
  como mensagem. Termos para o jogador: "Versão", "Linha do tempo", "Guardar versão agora",
  "Voltar para esta versão". Versão só manual por enquanto (sem snapshot automático).
- **Git:** binário `git` do sistema via `ProcessBuilder` (sem shell, argumentos em lista),
  resolvido por caminho absoluto no `PATH` (ignora entradas relativas), não JGit. Repositório
  dentro de `saves/<mundo>/.git`, identidade local `oficina-versoes <versoes@localhost>`,
  `commit.gpgsign=false`, `core.autocrlf=false`, `core.filemode=false`; `session.lock` excluído
  em `.git/info/exclude` (não vira commit). Nome da versão validado antes de criar o repositório
  (não vazio, uma linha sem controle, até 200 caracteres).
- **Segurança do repositório:** o mod só usa um `.git` criado por ele (marcador
  `.git/versoes-oficina`, sem symlinks em nenhum nível, `info/attributes`/`config.worktree`/
  `objects/info/alternates` ausentes e `versoes-hooks` vazio). Antes de qualquer comando, o
  `.git/config` é regravado num conteúdo canônico mínimo (só `[core]`, `[user]`, `[commit]`),
  inclusive contra config com BOM; `.git` estranho ou symlink é recusado. Todo comando roda com
  ambiente `GIT_CONFIG_GLOBAL=<arquivo vazio em java.io.tmpdir, fora do mundo>`,
  `GIT_CONFIG_NOSYSTEM=1`, `GIT_ATTR_NOSYSTEM=1` e
  `-c core.hooksPath=<dir vazio do mod> -c core.worktree=<mundo> -c core.fsmonitor=false
  -c core.excludesFile=<exclude do mod> -c core.attributesFile=<vazio>
  -c core.protectNTFS=true -c core.protectHFS=true`, e o commit usa `--no-verify`; hooks/filtros
  do mundo não executam. O `add` é `git add -A --force -- . ':(exclude)session.lock'`, para
  `.gitignore`/excludes do sistema não esconderem arquivos do mundo. O `session.lock` fica preso
  (`FileChannel.tryLock`) durante todo o restore e o salvar com mundo fechado; um mundo aberto
  em outra instância é recusado.
- **Snapshot:** no esqueleto, `/versoes salvar <nome>` chama `saveEverything(false, true, true)` e
  roda o git na thread do servidor (o jogo congela durante o commit); a pausa de saves
  automáticos via mixin e o trabalho em background ficam para a próxima fatia.
- **Restore:** só na tela inicial, com o mundo fechado (é o caminho seguro): antes de aplicar,
  guarda o estado atual como versão `Antes de voltar para <nome>` (se mudou), aplica a versão
  escolhida com `git read-tree --reset -u <hash>` e registra uma versão nova
  `Volta para: <nome>`; nada do histórico é apagado. Com o mundo aberto, a tela do menu de pausa
  mostra a linha do tempo e guarda versões, mas manda sair do mundo para voltar a uma versão
  antiga. (Mudança em relação à ideia inicial de sair e reabrir o mundo automaticamente dentro
  do jogo; o dono foi avisado no fechamento.)
- **Telas:** botão **Versões** na tela inicial (lista os mundos de `saves/` com `level.dat` e
  abre a linha do tempo) e no menu de pausa do singleplayer (linha do tempo do mundo atual).
  Vocabulário: "Versão", "Versões guardadas", "Guardar versão agora", "Voltar para esta versão".
  As listas são carregadas em thread virtual (a tela mostra "Carregando...") e erros voltam
  para a tela com botão de sair; cores usam ARGB opaco (`VersoesColors`).
- **Comando:** `/versoes`, `/versoes salvar <nome>`, `/versoes lista`, registrado só quando a
  seleção inclui o servidor integrado e restrito ao jogador sozinho no singleplayer
  (`getPlayer() != null`, não dedicado, `getPlayerList().getPlayers().size() == 1`); em LAN com
  convidados ninguém executa.

## Alternativas descartadas

- **Repositório separado do mod (ADR 0001 original):** o dono quis tudo no mesmo repo; o monorepo
  mantém o pack e o mod versionados juntos.
- **JGit embutido:** evidência do FastBack contra (desempenho/confiabilidade) e jar maior; o dono
  tem git no PC. Fica para reavaliar se o mod for distribuído a quem não usa git.
- **Branches/merge:** UX esquisita para mundos; o dono preferiu só a linha única.
- **Histórico fora de `saves/<mundo>/`:** exige metadado externo/UUID e cria repo órfão ao apagar
  o mundo; dentro da pasta o histórico viaja junto com cópia/backup do mundo.
- **Integrar no pack/Pages agora:** `tools/compose.py` só aceita `.pw.toml` de `cdn.modrinth.com`;
  mudar esse contrato é etapa separada com revisão de segurança (ou publicar no Modrinth).
- **Já usar um mod pronto (FastBack):** GPL-2.0, só comandos e restore em mundo novo; não cobre a
  UX pedida nem serve para aprender/copiar como MIT.

## Consequências

- O `git` precisa estar no `PATH` do processo do Minecraft. Se um dia o mod for distribuído para
  quem não tem git, reavaliar (JGit ou exigir git documentado).
- Mundo ou pasta `saves/` que seja symlink não aparece na tela (decisão de segurança); um mundo
  com `.git` de outro programa é recusado até o `.git` ser movido/apagado. Editar o
  `.git/config` para adicionar seções além de `[core]`/`[user]`/`[commit]` faz o mod recusar o
  repositório.
- O `mod.yml` é um workflow novo; o check `versoes` não é obrigatório na ruleset `protect-main`
  até decisão do dono.
- `SPEC.md` e `OVERVIEW.md` passam a citar `mods/versoes/`; integração no pack/Pages e no
  Modrinth fica pendente de decisão.
- A thread do servidor bloqueia durante `git add/commit` no esqueleto; em mundo grande isso vira
  congelamento perceptível até a próxima fatia (pausa de saves + background).

## Não verificado

- Execução real no Minecraft/Prism 12: `/versoes salvar`/`lista`, botões e telas não rodaram
  dentro do jogo ainda; a cobertura do CI é compilação + 31 testes JUnit do núcleo/telas
  auxiliares com mundo falso. No teste real no Prism 12 (2026-12-29), clicar em Singleplayer
  travava na tela de carregamento porque a Fabric API 26.4.1 recusa predicado comum em
  `.requires` e o argumento Brigadier no 26.4.1 exige `StringArgument` do Minecraft; corrigidos
  em `5aaa49f` (`CommandAccess` nos handlers) e `189b2b6` (`StringArgument.greedyString()`).
  Com o jar final, o dono testou no Prism 12.0.0 e o fluxo básico funcionou; ainda não foram
  medidos tempo/consistência em mundo grande nem GC/locks (P-06/P-07). O código, comandos e
  telas estão em português até a migração para inglês pedida pelo dono (P-08).
- Consistência dos arquivos do mundo durante o commit e tempo em mundo real; pausa de saves
  automáticos via mixin (o desenho síncrono na thread do servidor não precisou dela até aqui).
- O fluxo pausa → `TelaEsperaScreen` (não pausa) → `server.execute` → salvar/guardar no mundo
  aberto não foi exercitado no jogo real.
