# 0007: Módulo visual — resource packs e shader packs por metadados do Modrinth

**Data:** 2026-12-29. **Status:** aprovado pelo dono (2026-12-29, plano de texturas/iluminação
com Faithful 64x, sol/lua cúbicos, Low Fire/Low Shield, contornos Fancy Items+/Fancy Glint+,
shader TrueLightFX Lite e luz dinâmica de tocha com LambDynamicLights).

## Contexto

O dono quer o lado visual do pack sem copiar texturas de terceiros para o repositório (os packs
têm licenças próprias, incluindo ARR e custom) e mantendo a distribuição por metadados como os
mods. O `versions/26.4.1` só aceitava `.pw.toml` em `mods/` e pastas `mods/`, `config/` e
`resourcepacks/`; `shaderpacks/` não existia. O packwiz no commit fixado
(`170b22d785959dda5876b54b7f16e1b807a57fb6`) suporta metadados Modrinth de resource pack e
shader pack (`resourcepacks/*.pw.toml`, `shaderpacks/*.pw.toml`) e o instalador coloca os
arquivos nas pastas do jogo — ele não ativa resource packs nem escolhe shader no jogo.

## Decisão

- `tools/compose.py` aceita `shaderpacks/` como pasta de módulo; `.pw.toml` é permitido no
  nível raiz de `mods/`, `resourcepacks/` e `shaderpacks/`.
- A extensão do binário depende da pasta: `mods` → `.jar`; `resourcepacks`/`shaderpacks` →
  `.zip`, e a URL também precisa terminar nessa extensão (caixa indiferente na URL).
  Continuam as validações: https em `cdn.modrinth.com`, hash sha1/sha256/sha512,
  `update.modrinth`, sem `[option]`, sem colisão de id. Qualquer colisão de caminho no pack
  (inclusive destino `pasta/filename` de metadado), ignorando caixa/Unicode NFC, com outro
  metadado, arquivo ou pasta solta, falha; a normalização só vale para comparar (o caminho
  copiado/indexado continua o original). `shaderpacks/` só aceita metadados (`.pw.toml`);
  `resourcepacks/` continua aceitando arquivos soltos (resource pack nosso como pasta, P-04).
- `versions/26.4.1/modules/visual/`: `mods/` Iris e LambDynamicLights; `resourcepacks/`
  Faithful 64x, Isometric Cubic Sun & Moon, Low Fire, Low Shield, Fancy Items+, Fancy Glint+ e
  Default Dark Mode (acrescentado na Sessão 14 a pedido do dono, mesmo esquema de metadado
  Modrinth: projeto `6SLU7tS5`, versão `26.4+ (2026.12.0)` id `ukB3pohL`, CC-BY-NC-SA-4.0,
  client-side); `shaderpacks/` TrueLightFX Lite. Os nomes locais foram sanitizados (sem
  espaço) mantendo URL/hash/versão originais do Modrinth. O perfil `padrao` inclui `visual`.
- O Iris exige Sodium (`sodium >=0.9.3-`); pela regra de módulo, o `sodium.pw.toml` saiu de
  `modules/performance/` e subiu para `core/`, para `visual` continuar independente de
  `performance`.
- A ativação é manual no jogo (resource packs e shader no Iris); o packwiz só baixa os
  arquivos. Ordem recomendada dos resource packs (cima vence): Default Dark Mode no topo
  (interface/inventário escura, acima do Faithful 64x caso ele traga texturas de GUI);
  Fancy Items+ acima de Fancy Glint+, ambos acima de Isometric Cubic Sun & Moon, Low Fire e
  Low Shield, e todos esses acima do Faithful 64x (o Faithful traz texturas de sol/lua e fogo
  que, se ficar por cima, sobrescreve os ajustes).

## Alternativas descartadas

- Copiar zips/texturas de terceiros para o repo: licenças próprias (Faithful, ARR), tamanho e
  quebra do princípio de referenciar o Modrinth.
- Um módulo por textura: complexidade sem ganho; desligar o visual inteiro é editar o perfil.
- MakeUp Ultra Fast em vez de TrueLightFX Lite: o dono escolheu um shader e o mais leve/simples
  para o notebook; MakeUp fica como alternativa futura.
- Sodium Dynamic Lights: mais dependências (`txnilib` e `sodium-options-api`) para o mesmo
  efeito; LambDynamicLights precisa só do Fabric API que já está no `core`.

## Consequências

- `compose.py` e os testes crescem um pouco; o contrato agora distingue três tipos de
  metadados.
- O CI prova composição/validação e build; FPS, aparência e ativação real no Prism ficam em
  P-14 (não verificado).
- P-04 (resource pack nosso como pasta) continua não medido.

## Não verificado

- Desempenho real dos shaders/texturas no Prism do notebook, ativação manual, ordem dos
  resource packs e download dos zips pelo `packwiz-installer` (P-14).
- O `_verify_built_pack` exige `metafile = true` para todo `.pw.toml` no índice e o CI `Pack`
  verde já provou que `packwiz refresh` gera isso para `resourcepacks/` e `shaderpacks/`; o
  que segue não medido é o instalador baixar/instalar os arquivos e o jogo carregar.
