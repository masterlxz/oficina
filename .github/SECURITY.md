# Política de segurança

## Como reportar uma vulnerabilidade

**Não abra uma issue pública.** Use o relato privado do GitHub: aba **Security** do repositório,
**Report a vulnerability** (`https://github.com/masterlxz/oficina/security/advisories/new`).

Inclua o que for possível: o que acontece, passos para reproduzir, commit ou versão afetado e o
impacto que você enxerga.

## O que esperar

Este é um projeto mantido por uma pessoa, sem prazo garantido de resposta. A intenção é confirmar
o recebimento e responder o quanto antes, e creditar quem reportou, se a pessoa quiser. Não há
recompensa financeira (bug bounty).

## Escopo

Esta política cobre o código e os arquivos deste repositório (`tools/`, `versions/`, `.github/`,
`project/` e arquivos da raiz) e o site publicado pelo GitHub Pages. O pack não redistribui mods de terceiros: os `.pw.toml`
apontam para arquivos oficiais no Modrinth, com hash; problemas num mod de terceiro devem ser
reportados ao autor dele. Segredos e credenciais não devem entrar no repositório; o CI barra,
pelo nome, arquivos que parecem segredo (não olha o conteúdo).
