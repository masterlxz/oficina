# Pendências do projeto

> Última atualização: 2026-12-29 (Sessão 2)

| ID | Item | Origem | Status |
|---|---|---|---|
| P-01 | Primeiro sync/abertura real no Prism Launcher 12 não é verificado pelo CI (o CI prova composição, hashes e geração do pack; não prova que o Minecraft inicia sem crash nem conflito de mods). A publicação no Pages foi verificada em 2026-12-29 (deploy success, run 52454587628; URL 200; hash do `index.toml` confere) — ver `SESSIONS.md`. Falta registrar o que o jogo mostrou quando o dono jogar. | Sessão 1 | Aberta |
| P-02 | Nome `oficina` não foi conferido em registro de marca, npm, PyPI ou crates.io; só `masterlxz/oficina` no GitHub (404 antes de criar). | Sessão 1 | Aberta |
| P-03 | Comportamento do `packwiz-installer-bootstrap` ao migrar Minecraft/loader no `mmc-pack.json` (diálogo de confirmação do Prism) não foi medido nesta instalação; a leitura da v0.5.14 mostra o diálogo e a escrita após confirmação. | Sessão 1 | Aberta |
| P-04 | Resource pack nosso como pasta (sem zip) é indexado pelo packwiz e carregado pelo Minecraft: não medido ainda; entra quando existir o primeiro módulo `visual`. | Sessão 1 | Aberta |
| P-05 | Migração para uma versão futura do Minecraft (`versions/<nova>/`) ainda não exercitada; o build já publica todas as versões encontradas. | Sessão 1 | Aberta |
| P-06 | Mod `versoes` (`mods/versoes/`) teve o fluxo básico testado pelo dono no Prism 12.0.0 (2026-12-29) e funcionou, mas ainda faltam medir/verificar: consistência dos arquivos e tempo em mundo real grande, o fluxo pausa → `TelaEsperaScreen` → `server.execute`, sair da espera antes de a tarefa do servidor rodar, e pausa de saves automáticos via mixin (não necessária até aqui). | Sessão 2 | Aberta |
| P-07 | Tamanho do `.git`, coleta de lixo e recuperação de lock não medidos no mod: o benchmark do mcgit (40 MB, 7 snapshots) cresceu ~5,3 MB/snapshot sem gc e voltou ao tamanho de ~1 com `git gc --aggressive`; falta medir em mundo real, decidir se o mod roda gc e o que fazer com `.git/index.lock` antigo após interrupção (o timeout agora mostra o caminho do lock na mensagem). | Sessão 2 | Aberta |
| P-08 | Passar o `versoes` para inglês (decisão do dono em 2026-12-29, adiada para depois da Sessão 2): código (classes, métodos, variáveis e comentários), mensagens, comandos (`/versoes` → `/versions` e subcomandos), telas (títulos, botões, dicas e erros) e o `README.md`/registros que descrevem a interface. Fazer numa sessão própria, incluindo o que já foi feito nesta sessão. | Sessão 2 | Aberta |
