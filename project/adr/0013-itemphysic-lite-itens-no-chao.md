# 0013: ItemPhysic Lite no módulo `visual` (P-17: item dropado deitado no chão)

**Data:** 2027-01-01. **Status:** aprovado pelo dono na Sessão 35 (opção A — adotar ItemPhysic
Lite + CreativeCore — após a busca de pronto; o dono respondeu "segue a recomendação").

## Contexto

P-17 (anotado pelo dono em 2026-12-30, sem detalhamento) pedia um mod para itens dropados não
ficarem flutuando. Na Sessão 35 o dono esclareceu que é **só efeito visual** (não muda a física
nem o drop): quando o item está parado no chão, o sprite deve ficar **deitado e parado** (sem o
hover de 0,0625 + bob e sem o giro do vanilla); no ar/água o comportamento vanilla continua.
O dono disse que tanto fazia onde implementar e lembrou que existe mod que faz isso.

## Passo 0: existe algo pronto? (medido em 2027-01-01)

Busca na API pública do Modrinth (`/v2/search`, facetas `versions:26.4.1`, `categories:fabric`,
`project_type:mod`; termos "item physic", "dropped item ground", "items lay on ground", "item
bob", "item float", "item drop visual", "item resting", "item renderer", "item entity"):

- **ItemPhysic Lite** (`itemphysic-lite`, `OuyCgP8t`; 1.6.13 para Fabric 26.4.1, arquivo
  `ItemPhysicLite_FABRIC_v1.6.13_mc26.4.jar`, 28.074 bytes; client-only, "items fall to the
  ground and do not float"; 4.047.551 downloads; 81 versões, última 2026-12-10; repo
  `CreativeMD/ItemPhysicLite` ativo em 2026-12-31, LGPL-3.0 no GitHub; exige **CreativeCore**
  `>=2.14.0` e Fabric API). **Fit:** a fonte do jar (jar de fontes 1.6.13) foi lida: o `submit`
  deita o sprite (`Axis.XP` + `Axis.ZP`), ignora o bob do vanilla, e no chão o item 2D tem
  `XRot` zerado e yaw parado (`ClientPhysic`/`ItemEntityRendererMixin`); blocos 3D têm caminho
  próprio; tomba no ar (extra além do pedido). Tem config via CreativeCore (`ItemPhysicLiteConfig`:
  `oldRotation`, `rotateSpeed`, `blockRequireOffset`, `blockBelowRequireOffset`, `vanillaRendered`).
  **Atenção de licença:** o Modrinth lista LGPL-2.1-only, o `fabric.mod.json` do jar e o GitHub
  dizem LGPL-3.0-only; nos dois casos é LGPL e o mod é baixado pelo packwiz direto do Modrinth
  (não é copiado nem linkado ao nosso código MIT). **Veredito: adotar.**
- **CreativeCore** (`creativecore`, `OsZiaDHq`; 2.14.28 para Fabric 26.4.1, arquivo
  `CreativeCore_FABRIC_v2.14.28_mc26.4.jar`, 1.422.944 bytes; 59.138.189 downloads, 351 versões,
  última 2026-12-18; repo `CreativeMD/CreativeCore` ativo em 2026-12-31, LGPL-3.0; dependência
  obrigatória do ItemPhysic Lite). **Adotar como dependência do ItemPhysic Lite.**
- **ItemPhysic Full** (`itemphysic`, 1.8.19, LGPL-2.1 no Modrinth): mesma proposta visual mais
  mecânica de servidor (comer/dropar/queimar/água, clique direito para pegar etc.); descartado
  porque o pedido é só visual e client-side.
- **Inventory Interactions** (CC-BY-ND-4.0, partículas de física) e **Floating Item Display**
  (CC-BY-NC-SA-4.0, ícone flutuante em cima de bloco colocado): não cobrem itens dropados no
  chão; descartados.
- **Código próprio no `simplebutbetter`** (mixin cliente em `ItemEntityRenderer` +
  `ItemEntityRenderState`): atenderia ao contrato exato, sem dependência e com testes próprios,
  mas é código/mixin novo contra o renderer de render states do 26.4.1 (manutenção a cada versão
  do MC, verificação só no Prism). Ficou como alternativa não escolhida.
- **Mod novo `mods/<id>/`:** mesmo custo de código próprio mais matriz do `pack.yml`, downloads,
  `site.py`, `modrinth_publish.py`, `--mod-jar` e docs; descartado como na ADR 0012.

## Decisão

- Adicionar dois `.pw.toml` pinados em `versions/26.4.1/modules/visual/mods/`:
  - **ItemPhysic Lite** 1.6.13 (`OuyCgP8t`, versão `zeSCv7un`, `side = "client"`);
  - **CreativeCore** 2.14.28 (`OsZiaDHq`, versão `sNncWsDz`, `side = "client"`).
- Os dois ficam no módulo **`visual`** (módulo não depende de módulo; `visual` é o único que
  precisa deles e o perfil `padrao` já o liga; desligar `visual` tira os dois juntos).
- Sem `[option]`, sem config no repositório (defaults do mod) e sem jar copiado.

## Alternativas descartadas

- **Implementar no `simplebutbetter`** (ver passo 0): código e manutenção próprios para um efeito
  que o pronto já entrega; o dono escolheu a opção A.
- **ItemPhysic Full**: muda mecânica/servidor, fora do "só efeito visual".
- **Configurar o ItemPhysicLite/CreativeCore no repo**: só se o default desagradar no Prism
  (vira ajuste posterior).

## Consequências e limites

- O pack ganha dois mods de terceiro client-side (CreativeCore ~1,4 MB + ItemPhysic Lite
  ~28 KB); a licença LGPL deles continua valendo e vale só para os jars baixados do Modrinth.
- Reverter é baixo: apagar os dois `.pw.toml` (e as linhas de README/OVERVIEW/PENDING).
- `Pack`/`CI Private Files` provam composição, hashes e determinismo do site; **não** provam o
  visual em jogo. Fica para a conferência no Prism (P-17): item 2D deitado e parado no chão,
  sem hover/giro; item no ar/água com o comportamento do mod; blocos 3D; coexistência com
  `checkpoint`/`simplebutbetter`; config gerada pelo CreativeCore (defaults; `rotateSpeed`,
  `oldRotation`, offsets de blocos).
- Atualizar para outra versão do Minecraft exige trocar os dois `.pw.toml` (builds Fabric da
  versão nova) junto do restante da pasta `versions/<nova>/`.
