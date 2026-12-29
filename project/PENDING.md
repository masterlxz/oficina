# Pendências do projeto

> Última atualização: 2026-12-29 (Sessão 2)

| ID | Item | Origem | Status |
|---|---|---|---|
| P-01 | Primeiro sync/abertura real no Prism Launcher 12 não é verificado pelo CI (o CI prova composição, hashes e geração do pack; não prova que o Minecraft inicia sem crash nem conflito de mods). A publicação no Pages foi verificada em 2026-12-29 (deploy success, run 52454587628; URL 200; hash do `index.toml` confere) — ver `SESSIONS.md`. Falta registrar o que o jogo mostrou quando o dono jogar. | Sessão 1 | Aberta |
| P-02 | Nome `oficina` não foi conferido em registro de marca, npm, PyPI ou crates.io; só `masterlxz/oficina` no GitHub (404 antes de criar). | Sessão 1 | Aberta |
| P-03 | Comportamento do `packwiz-installer-bootstrap` ao migrar Minecraft/loader no `mmc-pack.json` (diálogo de confirmação do Prism) não foi medido nesta instalação; a leitura da v0.5.14 mostra o diálogo e a escrita após confirmação. | Sessão 1 | Aberta |
| P-04 | Resource pack nosso como pasta (sem zip) é indexado pelo packwiz e carregado pelo Minecraft: não medido ainda; entra quando existir o primeiro módulo `visual`. | Sessão 1 | Aberta |
| P-05 | Migração para uma versão futura do Minecraft (`versions/<nova>/`) ainda não exercitada; o build já publica todas as versões encontradas. | Sessão 1 | Aberta |
| P-06 | Mod `versoes` (`mods/versoes/`) tem comandos, telas (tela inicial e pausa) e restore na tela inicial, mas só foi compilado e testado com mundo falso no CI: executar no Minecraft/Prism 12 real (botões, telas, `/versoes salvar`/`lista`, voltar com o mundo fechado), consistência dos arquivos durante o save/commit e tempo em mundo real não foram medidos; o salvar em mundo aberto faz `saveEverything` + git síncrono na thread do servidor (congela o jogo) e o fluxo pausa → tela de espera → `server.execute` não rodou no jogo real; pausa de saves automáticos via mixin não foi necessária até aqui. | Sessão 2 | Aberta |
| P-07 | Tamanho do `.git`, coleta de lixo e recuperação de lock não medidos no mod: o benchmark do mcgit (40 MB, 7 snapshots) cresceu ~5,3 MB/snapshot sem gc e voltou ao tamanho de ~1 com `git gc --aggressive`; falta medir em mundo real, decidir se o mod roda gc e o que fazer com `.git/index.lock` antigo após interrupção (o timeout agora mostra o caminho do lock na mensagem). | Sessão 2 | Aberta |
