# 0013: ItemPhysic Lite no módulo `visual` (P-17: item dropado deitado no chão)

**Data:** 2027-01-01. **Status:** aprovado pelo dono na Sessão 35 (opção A — adotar ItemPhysic
Lite + CreativeCore — após a busca de pronto; o dono respondeu "segue a recomendação").

## Contexto

P-17 (anotado pelo dono em 2026-12-30, sem detalhamento) pedia um mod para itens dropados não
ficarem flutuando. Na Sessão 35 o dono esclareceu que é **só efeito visual** (não muda a física
nem o drop): quando o item está no chão (`onGround()`), o sprite 2D deve ficar **deitado e
parado** (sem o hover de 0,0625 + bob e sem o giro do vanilla). A opção apresentada ao dono
dizia que no ar/água o visual vanilla continuaria; o mod adotado não faz isso (tomba no ar e
aplica viscosidade na água, ver abaixo), o que o dono aceitou ao escolher a opção A, que já
citava o tombo. O dono disse que tanto fazia onde implementar e lembrou que existe mod que faz
isso.

## Passo 0: existe algo pronto? (medido em 2027-01-01)

Busca na API pública do Modrinth (`/v2/search`, facetas `versions:26.4.1`, `categories:fabric`,
`project_type:mod`; termos "item physic", "dropped item ground", "items lay on ground", "item
bob", "item float", "item drop visual", "item resting", "item renderer", "item entity"):

- **ItemPhysic Lite** (`itemphysic-lite`, `OuyCgP8t`; 1.6.13 para Fabric 26.4.1, arquivo
  `ItemPhysicLite_FABRIC_v1.6.13_mc26.4.jar`, 28.074 bytes; client-only, "items fall to the
  ground and do not float"; 4.047.551 downloads; 81 versões, última 2026-12-10; repo
  `CreativeMD/ItemPhysicLite` ativo em 2026-12-31, LGPL-3.0 no GitHub; exige **CreativeCore**
  `>=2.14.0` e Fabric API). **Fit:** a fonte do jar (jar de fontes 1.6.13) foi lida: o `submit`
  deita o sprite (`Axis.XP` + `Axis.ZP`), ignora o hover/bob do vanilla (usa `bobOffset` só como
  deslocamento fixo pequeno em z: `-0.04`/`-0.14 - bobOffset*0.05/(2π)`), e no chão o item 2D
  tem `XRot` zerado e yaw parado (`ClientPhysic`/`ItemEntityRendererMixin`); blocos 3D têm
  caminho próprio; **no ar tomba** (`rotateBy *= 2`) e na água/lava multiplica a rotação pela
  viscosidade do fluido (comportamento do mod, extra além do pedido); no chão, bloco 3D com
  `oldRotation=false` (default) não é endireitado. Config via CreativeCore (`ItemPhysicLiteConfig`;
  defaults lidos: `oldRotation=false`, `rotateSpeed=1.0`, `blockRequireOffset={snow,soul_sand,mud}`,
  `blockBelowRequireOffset={}`, `vanillaRendered` whitelist vazia).
  **Atenção de licença:** o Modrinth lista LGPL-2.1-only, o `fabric.mod.json` do jar e o GitHub
  dizem LGPL-3.0-only; nos dois casos é LGPL e o mod é baixado pelo packwiz direto do Modrinth
  (não é copiado nem linkado ao nosso código MIT). **Veredito: adotar.**
- **CreativeCore** (`creativecore`, `OsZiaDHq`; 2.14.28 para Fabric 26.4.1, arquivo
  `CreativeCore_FABRIC_v2.14.28_mc26.4.jar`, 1.422.944 bytes; 59.138.189 downloads, 351 versões,
  última 2026-12-18; repo `CreativeMD/CreativeCore` ativo em 2026-12-31, LGPL-3.0; dependência
  obrigatória do ItemPhysic Lite; `environment: "*"`, servidor opcional, entrypoint `main` e
  mixins de servidor/rede além dos de cliente; o jar embute `META-INF/jars/bus-7.2.0.jar` e
  stubs `net.neoforged`, achado do `security-auditor`). **Adotar como dependência do ItemPhysic
  Lite, só na instalação do cliente (`side = "client"`).**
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
- **Por que `side = "client"` nos dois:** ItemPhysic Lite é `environment: "client"`; CreativeCore
  aceita servidor (`environment: "*"`, servidor opcional), mas fica `side = "client"` porque só é
  usado pelo ItemPhysic Lite no cliente e o pack não tem perfil de servidor (o `.mrpack` marca
  `server: unsupported`). Se um mod nosso de servidor um dia precisar do CreativeCore, isso é
  decisão nova (`side`/`core`).
- Sem `[option]`, sem config no repositório (defaults do mod) e sem jar copiado.

## Alternativas descartadas

- **Implementar no `simplebutbetter`** (ver passo 0): código e manutenção próprios para um efeito
  que o pronto já entrega; o dono escolheu a opção A.
- **ItemPhysic Full**: muda mecânica/servidor, fora do "só efeito visual".
- **Configurar o ItemPhysicLite/CreativeCore no repo**: só se o default desagradar no Prism
  (vira ajuste posterior).

## Consequências e limites

- O pack ganha dois mods de terceiro instalados só no cliente (`side = "client"`): ItemPhysic
  Lite (~28 KB, `environment: "client"`) e CreativeCore (~1,4 MB, `environment: "*"`, servidor
  opcional, usado só no cliente pelo Lite; traz mixins de servidor/rede, `bus-7.2.0.jar` embutido
  e stubs NeoForged). A licença LGPL deles continua valendo e vale só para os jars baixados do
  Modrinth; o `sha512` do `.pw.toml` garante integridade do artefato, não o comportamento do
  código de terceiro.
- Reverter é baixo: apagar os dois `.pw.toml` (e as linhas de README/OVERVIEW/PENDING).
- `Pack` prova composição, hashes (o `tools/mrpack.py` confere contra a API do Modrinth) e
  determinismo do site; `CI Private Files` só roda o guard; **nenhum** prova o visual em jogo.
  Fica para a conferência no Prism (P-17): item 2D deitado e parado no chão, sem o hover/giro
  do vanilla; item no ar/água tombando/rotacionando com a viscosidade do mod (diferente do
  vanilla, extra além do pedido); blocos 3D e pilhas (default `oldRotation=false` não endireita
  bloco no chão); coexistência com `checkpoint`/`simplebutbetter`, com Iris/ImmediatelyFast e
  resource packs; config gerada pelo CreativeCore (defaults acima).
- Atualizar para outra versão do Minecraft exige trocar os dois `.pw.toml` (builds Fabric da
  versão nova) junto do restante da pasta `versions/<nova>/`.
