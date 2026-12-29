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
- **Feito** (em andamento): layout opção C aprovado; ADR 0001; auditoria de segurança do
  commit inicial aplicada (email noreply, instalador fixado com hashes, qualificação da
  confirmação de loader, aviso de "em construção").
- **CI**: ainda nenhum rodou.
- **Não verificado**: ver `PENDING.md` (P-01 a P-05).
- **Fica**: preparar PRs de governança e do pack inicial; entregar comandos de merge ao dono.
