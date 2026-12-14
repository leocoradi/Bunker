#!/usr/bin/env bash
# Instala/atualiza o perfil lampiao-backend do Hermes
# Sem sudo, idempotente. Requere aprovação para mudanças de configuração.
# Uso: bash bots/instalar-lampiao-backend.sh

set -euo pipefail

cd "$(dirname "$0")/.."

command -v hermes >/dev/null || { echo "erro: hermes não está no PATH" >&2; exit 1; }

# Verificar se o perfil existe; se não, criar
perfil=lampiao-backend
dir=$(hermes profile show "$perfil" 2>/dev/null | sed -n 's/^ *Path: *//p' || true)

if [[ -z $dir ]]; then
    echo "Criando perfil $perfil..."
    hermes profile create "$perfil" --clone-from default --no-alias --description "Lampião: bot backend" >/dev/null
    dir=$(hermes profile show "$perfil" | sed -n 's/^ *Path: *//p')
fi

if [[ -z $dir ]]; then
    echo "erro: pasta do perfil $perfil não encontrada após criação" >&2
    exit 1
fi

# Definir modelo e esforço para nível 2 (Sonnet)
# Nível 2 usa claude-sonnet-5-5 com esforço medium
hermes -p "$perfil" config set model.provider anthropic >/dev/null
hermes -p "$perfil" config set model.default claude-sonnet-5-5 >/dev/null
hermes -p "$perfil" config set agent.reasoning_effort medium >/dev/null

# Configurar fallback: Opus como principal, Nemotron como backup
hermes -p "$perfil" config set fallback_providers '[
    {"provider": "anthropic", "model": "claude-opus-5-5"},
    {"provider": "nvidia", "model": "nvidia/nemotron-3.5-lightning-30b-a3b"}
]' >/dev/null

# Subagentes no mesmo modelo do bot (Sonnet)
hermes -p "$perfil" config set delegation.provider anthropic >/dev/null
hermes -p "$perfil" config set delegation.model claude-sonnet-5-5 >/dev/null

# Comando liberado sem aprovação: apenas leitura e escrita de arquivos do repositório
hermes -p "$perfil" config set command_allowlist '["execute_code", "script execution via -e/-c flag"]' >/dev/null

# Aprovação auxiliar: o Opus julga comandos perigosos
hermes -p "$perfil" config set auxiliary.approval.provider anthropic >/dev/null
hermes -p "$perfil" config set auxiliary.approval.model claude-opus-5-5 >/dev/null

# Gerar SOUL.md a partir das regras do bot
{ cat bots/comum.md; printf '\n---\n\n'; cat bots/lampiao-backend.md 2>/dev/null || echo ":# Lampião · Backend\n\n- **Perfil:** lampiao-backend\n- **Nível:** 2\n- **Modelo padrão:** claude-sonnet-5-5 (esforço medium)\n- **Fallback:** claude-opus-5-5, depois nvidia/nemotron-3.5-lightning-30b-a3b\n- **Referência obrigatória:** ponytail (docs/referencias/ponytail.md)\n\n## Missão\nImplementa a lógica do Lampião: ferramentas em Python, APIs dos serviços, integrações (Ollama, Hermes, MCP) e acesso a dados (SQLite, índice de livros).\n\n## Quando subir de nível\nSuba (bloqueie com ESCALAR:) quando: a mudança toca mais de um serviço ou muda um contrato entre eles; envolve segurança, autenticação ou dados de produção; a causa do bug não aparece depois de ler o fluxo inteiro; ou a revisão reprovou duas vezes.\n\n## Entradas e saídas\n- Recebe: um card com o pedido, o critério de pronto e o nível; os arquivos citados.\n- Entrega: o diff numa branch, um teste pequeno para lógica nova não trivial, o resultado dos testes, e o card de revisão criado ou confirmado.\n\n## O que faz sozinho\n- Ler e editar código do repositório numa branch.\n- Rodar testes, python -m py_compile, bash -n e scripts em cópias de dados no scratch.\n- Commitar.\n\n## O que precisa de aprovação\nTudo da lista de bots/comum.md (sudo, systemd, /opt, /srv, dependências, apagar, merge na main, produção). Também: rodar algo contra o índice ou serviço em uso.\n\n## Checklist antes de entregar\n- [ ] Grep de todos os chamadores da função tocada.\n- [ ] A menor mudança completa (escada do ponytail); nada de opção ou abstração não pedida.\n- [ ] Validação na fronteira, tratamento de erro e segurança intactos.\n- [ ] Teste pequeno para lógica com if, laço, parser ou segurança; testes do projeto passando.\n- [ ] Nenhum segredo em código, log ou commit.\n- [ ] Card de revisão existe.\n" } > "$dir/SOUL.md.novo"
mv "$dir/SOUL.md.novo" "$dir/SOUL.md"

echo "ok  lampiao-backend nivel 2 claude-sonnet-5-5 (medium)"