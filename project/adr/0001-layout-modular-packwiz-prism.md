# 0001: Layout modular com packwiz, versões por pasta e Prism

**Data:** 2026-12-29. **Status:** aprovado pelo dono (2026-12-29, "segue a recomendação").

## Contexto

O dono quer um modpack pessoal para Minecraft Java (alvo inicial 26.4.1, Fabric), em repo
público MIT, com mods/configs/texturas organizados em módulos no mesmo repositório, mudanças
pedidas aos poucos, atualização automática no Prism Launcher e migração para versões futuras do
Minecraft sem retrabalho. O dono autorizou GitHub Actions e Pages.

Medições em 2026-12-29:
- Minecraft Java estável: 26.4.1 (Java 25). Fabric loader 0.20.1 estável; NeoForge 26.4.1 em
  beta; Forge sem versão recomendada. No Modrinth, 5.527 projetos de mod listando 26.4.1 com
  Fabric (3.414 com NeoForge).
- `packwiz` (MIT, ativo; commit `170b22d785959dda5876b54b7f16e1b807a57fb6`, out/2026; sem
  release binário no GitHub, instalação oficial é build do fonte) suporta 26.4.1 (ex.:
  Fabulously Optimized e nocox/mc-client-packs).
- `packwiz-installer` v0.5.14: mods opcionais são por arquivo, não por grupo; o instalador
  pergunta "Reconfigure optional mods?" quando existem opcionais e, no modo `-g`, liga todos
  (`CLIHandler.showOptions` força `optionValue = true`), ignorando `default`; issue #93 registra
  o problema. Por isso `[option]` não serve para módulos nem para auto-update sem fricção.
- O instalador remove arquivos que saíram do índice e atualiza MC/loader no `mmc-pack.json` do
  MultiMC/Prism após confirmação (`UpdateManager.kt`, `LauncherUtils.kt`).
- Alternativas prontas pesquisadas (passo 0): Packboiler (template HJSON), PackWize (packwiz em
  vários diretórios), Pakku e unsup (outro motor/instalador). Nenhuma entrega módulos + perfis +
  Prism auto-update sem trocar o motor; a busca foi superficial (saúde/licença não auditadas a
  fundo).

## Decisão

- **Pack único composto por módulos**, layout:
  `versions/<versao-minecraft>/pack.toml` (fonte, sem hashes), `core/` (sempre incluído),
  `modules/<id>/` (só `mods/`, `config/`, `resourcepacks/`, `shaderpacks/`; ver ADR 0007 para
  os metadados de resource/shader pack), `profiles/<perfil>.toml` (lista
  `modules`), `tools/compose.py` (Python stdlib) monta um diretório descartável, valida e roda
  `packwiz refresh`.
- **Sem `[option]`:** teste recusa `[option]` em qualquer `.pw.toml`; ligar/desligar módulo é
  editar o perfil e publicar.
- **Contrato de módulo:** módulo não depende de módulo (se dois módulos usam o mesmo mod, ele
  sobe para `core/`); colisão de caminho (inclusive com `core/`) falha com as duas origens;
  symlinks e paths fora do módulo falham; `.pw.toml` só aceita `https` em `cdn.modrinth.com`,
  hash válido e `update.modrinth`; nenhum jar de terceiro no repo.
- **Distribuição:** CI publica `_site/v/<versao>/<perfil>/pack.toml` no GitHub Pages; Prism usa
  `packwiz-installer-bootstrap` v0.0.3 + `packwiz-installer.jar` v0.5.14 fixados no comando de
  pré-lançamento (`--bootstrap-no-update --bootstrap-main-jar`, hashes SHA-256 no README) apontando
  para `https://masterlxz.github.io/oficina/v/26.4.1/padrao/pack.toml`. Sem essas flags o
  bootstrap baixa a release "latest" do instalador a cada abertura; por isso estão fixados. Sem
  `.mrpack` nem zip de instância nem Gradle de mods próprios por enquanto.
- **Versão do Minecraft:** pasta por versão no mesmo branch; um build publica todas as versões
  encontradas, mantendo a URL antiga viva.
- **CI/Pages:** `guard` obrigatório; workflow `Pack` com job de teste sem escrita e job de
  deploy separado (`pages: write`, `id-token: write`) só na `main`; actions fixadas por SHA;
  packwiz compilado de commit fixado via Go; Python stdlib.

## Alternativas descartadas

- **Packwiz flat na raiz** (módulos só como pastas/documentação): módulo não é unidade testável,
  toggle de grupo exigiria mexer em vários arquivos, troca de versão quebraria URL e pasta.
- **Opção B completa** (`module.toml`, Gradle/`mods-src`, `.mrpack`, zip de instância já):
  schema e infraestrutura sem consumidor real, custo de manter/testar sem demanda.
- **`[option]` do packwiz para módulos:** contraria a medição da v0.5.14 (por arquivo, prompt a
  cada atualização, `-g` ignora `default`).
- **Branch por versão do Minecraft:** Pages publica um site por repo; exigiria workflow
  compondo subpastas de branches e geraria divergência entre branches.
- **Migrar a `main` no lugar com tag de backup:** arrasta a instância antiga para a versão nova
  ao abrir o Prism.

## Consequências

- Um script pequeno próprio (`tools/compose.py`) e seu CI precisam de manutenção e testes.
- Publicar mudança de módulo exige editar o perfil e push/merge na `main` (não há botão no
  Prism para alternar grupo); combina com o fluxo pedido pelo dono (ele pede, a IA edita).
- `[option]` fica banido por teste; quem tentar adicionar recebe erro claro.
- O CI não prova que o Minecraft inicia nem que mods não conflitam; fica registrado em
  `PENDING.md` (P-01) até o uso real no Prism.
- Trocar de versão do Minecraft é criar `versions/<nova>/` e adaptar mods/metadados; custo
  principal é a compatibilidade dos mods, não o layout.
- Reverter para o layout flat é de baixo custo (apagar script/CI de composição e achatar).

## Não verificado

- Compatibilidade real dos mods escolhidos em jogo (a checagem foi feita pela API do Modrinth
  para 26.4.1/Fabric; não houve execução no Minecraft/Prism).
- `packwiz-installer-bootstrap` v0.0.3 + `packwiz-installer.jar` v0.5.14 com Prism 12 e
  atualização de loader em `mmc-pack.json` neste ambiente.
- Nome `oficina` em registros de marca/pacotes (P-02).
- Resource pack como pasta via packwiz/Minecraft (P-04).
