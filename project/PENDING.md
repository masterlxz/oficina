# Pendências do projeto

> Última atualização: 2026-12-29 (Sessão 1)

| ID | Item | Origem | Status |
|---|---|---|---|
| P-01 | Primeiro sync/abertura real no Prism Launcher 12 não é verificado pelo CI (o CI prova composição, hashes e geração do pack; não prova que o Minecraft inicia sem crash nem conflito de mods). A publicação no Pages também não foi verificada no início da Sessão 1 (deploy só roda na main e Pages ainda não estava configurado). Registrar o que o jogo mostrou quando o dono jogar e o primeiro deploy verde. | Sessão 1 | Aberta |
| P-02 | Nome `oficina` não foi conferido em registro de marca, npm, PyPI ou crates.io; só `masterlxz/oficina` no GitHub (404 antes de criar). | Sessão 1 | Aberta |
| P-03 | Comportamento do `packwiz-installer-bootstrap` ao migrar Minecraft/loader no `mmc-pack.json` (diálogo de confirmação do Prism) não foi medido nesta instalação; a leitura da v0.5.14 mostra o diálogo e a escrita após confirmação. | Sessão 1 | Aberta |
| P-04 | Resource pack nosso como pasta (sem zip) é indexado pelo packwiz e carregado pelo Minecraft: não medido ainda; entra quando existir o primeiro módulo `visual`. | Sessão 1 | Aberta |
| P-05 | Migração para uma versão futura do Minecraft (`versions/<nova>/`) ainda não exercitada; o build já publica todas as versões encontradas. | Sessão 1 | Aberta |
