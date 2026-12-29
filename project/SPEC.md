# Oficina — especificação

## Objetivo

Manter um modpack pessoal para Minecraft Java **26.4.1** com **Fabric 0.20.1** em um único
repositório público, de forma modular: o pack é composto por um núcleo (`core/`) mais módulos
(`modules/<id>/`) e um perfil (`profiles/<perfil>.toml`) diz qual conjunto de módulos é
publicado. O dono joga pelo Prism Launcher e recebe atualizações automaticamente a cada
abertura; pedidos de mudança são feitos pelo chat e viram edições no repositório.

## Requisitos

1. Repositório público `masterlxz/oficina`, licença MIT para nosso código/configs/texturas.
2. Alvo atual: Minecraft 26.4.1 + Fabric 0.20.1. Versões futuras do Minecraft convivem em
   `versions/<versao>/`, cada uma com URL própria no Pages.
3. Distribuição por packwiz: `.pw.toml` referencia arquivos oficiais no Modrinth (`cdn.modrinth.com`)
   com hash; nenhum jar de mod de terceiro entra no repositório ou no Pages.
4. Atualização no Prism por `packwiz-installer-bootstrap` no comando de pré-lançamento, apontando
   para `https://masterlxz.github.io/oficina/v/<versao>/<perfil>/pack.toml`.
5. Módulos são unidades verificáveis: só subpastas `mods/`, `config/`, `resourcepacks/`; módulo não
   depende de módulo (se dois módulos usam o mesmo mod, ele vai para o `core/`); colisão de caminho
   falha; ligar/desligar é via perfil, nunca `[option]` do packwiz.
6. `tools/compose.py` (Python stdlib) compõe um pack descartável, valida e roda `packwiz refresh`.
   O CI testa `core` sozinho, `core` + cada módulo e cada perfil, e verifica determinismo.
7. CI/Pages: workflow de teste sem permissão de escrita; deploy em job separado (`pages: write`,
   `id-token: write`), só na `main`; actions e fonte do packwiz fixadas; `guard` obrigatório pela
   ruleset.
8. Mods próprios em Java entram só quando houver necessidade real: projeto Gradle separado,
   jar publicado e referenciado por `.pw.toml` URL+hash. Não fazem parte da primeira fatia.

## Fora de escopo (da primeira fatia)

- Mods próprios em Java/Gradle, `.mrpack`, zip de instância Prism, resource packs/texturas
  nossos, CurseForge, servidor dedicado, outras versões do Minecraft além de 26.4.1.
- Verificação em CI de que o Minecraft inicia ou de que os mods não conflitam (depende de
  jogar no Prism; registrado como não verificado).

## Como adicionar/atualizar

- **Perfil:** editar `versions/<versao>/profiles/<perfil>.toml` (chave `modules`).
- **Mod:** criar `versions/<versao>/modules/<id>/mods/<slug>.pw.toml` com `name`, `filename`,
  `side`, `[download]` (hash, URL `https://cdn.modrinth.com/...`), `[update.modrinth]`
  (`mod-id`, `version`). Sem `[option]`.
- **Versão nova do Minecraft:** criar `versions/<nova>/` copiando/adaptando `pack.toml`, `core/`,
  `modules/` e `profiles/`; o build publica todas as versões existentes.
