# Log de sessões

> Mais recente no topo.

### 2026-12-29 — Sessão 1 (criação do projeto e pack inicial)

- **Pedido**: criar projeto pessoal de Minecraft modular (mods/texturas em módulos no mesmo
  repo), público MIT, no GitHub, com atualização fácil/automática pelo Prism Launcher e
  possibilidade de migrar de versão do Minecraft.
- **Decisão do dono**: nome `oficina`, dono `masterlxz`, Minecraft 26.4.1, Fabric (escolhido
  com base nas medições: Fabric estável; NeoForge beta; Forge sem versão recomendada em
  26.4.1), modularidade em pastas + perfis, GitHub Actions + Pages autorizados. Mods próprios em
  Java só se precisar.
- **Feito**: repo público `masterlxz/oficina` criado (commit inicial `86edf3d`); secret
  scanning/push protection, vulnerability alerts e relato privado ligados pela API; PR #1
  (`fundacao-governanca`) com guard/template/SECURITY; PR #2 (`pack-inicial`) com compositor
  Python, testes, pack inicial 26.4.1 (core Fabric API; `performance`: Sodium, Lithium,
  ImmediatelyFast; `qol`: ModMenu, Placeholder API, Mouse Tweaks, Jade, AppleSkin; perfil
  `padrao`) e workflow `Pack` + Pages. ADR 0001.
- **Auditoria de segurança (commit inicial, 2026-12-29)**: email pessoal nos metadados →
  reescrito o histórico para o noreply do GitHub; bootstrap baixava o instalador "latest" →
  README e workflow passam a fixar `packwiz-installer.jar` v0.5.14 com
  `--bootstrap-no-update --bootstrap-main-jar` e SHA-256 dos dois jars; SHA-256 sem instrução de
  conferência → comando `sha256sum`/`Get-FileHash` no README; promessa de confirmação de
  loader qualificada (P-03); README marcado "em construção" no commit inicial e atualizado no
  PR #2. `project/` público mantido por ser o registro do workspace.
- **Revisões (PR #2)**: `security-auditor` e `adversarial-reviewer` leram o PR e o delta;
  fechados `.pw.toml`/`.jar` fora de `mods/`, `download.mode`/CurseForge, `--out` apagando
  diretório arbitrário (agora só `_site*` com marcador e troca por staging), `packwiz` relativo,
  duplicidade de `mod-id`, symlink em `pack.toml`/perfis/versão, `mods/` só em um nível,
  allowlists de chaves, matriz `core`/`core+módulo`/perfis no build, verificação de índice/hash
  pelo compositor e `.jar` rastreado barrado no CI. `security-auditor` do PR #1 também aprovou
  o delta do guard (falha fechada em erro de ferramenta e `LC_ALL=C`) em `7f86ef9`.
- **CI**: PR #1 `CI Private Files` sucesso (runs 52450312200 e 52451330877 no head `7f86ef9`).
  PR #2 rodada vermelha: `Pack` falhou 30/30 testes do esqueleto (run 52450326439, commit
  `f77a758`); verde com o pack inicial (run 52450586876, `cb4715a7`); verde após revisões
  (run 52452075054, `020be49`, 65 testes); delta final de testes/workflow no commit `c4b762e`
  com `Pack` verde (run 52453175504, 68 testes, matriz provada pelo conteúdo, `.jar` sem caixa;
  deploy pulado por ser PR). Commits seguintes só de registro/doc repetem o mesmo `Pack`.
- **Não verificado**: ver `PENDING.md` (P-01 a P-05); o job `deploy` do Pages nunca rodou (só
  roda na `main`, e o Pages ainda vai ser habilitado); ruleset/meta de repo ainda não ligados.
- **Fica**: dono mescla PR #1 e PR #2; depois ligar ruleset `protect-main` e Pages (source
  GitHub Actions), acompanhar o primeiro `deploy` na `main` e conferir a URL pública; registrar
  o resultado real no `SESSIONS.md`/`PENDING.md`.
