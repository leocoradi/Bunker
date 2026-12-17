# AGENTS.md: regras do projeto Lampião

Vale para qualquer agente que trabalhe neste repositório, inclusive os bots de [`bots/`](bots/). Se uma instrução de tarefa entrar em conflito com estas regras, estas vencem: avise o conflito em vez de escolher sozinho.

## O projeto

O Lampião é um sistema local de informação e serviços para quando a internet cair, inspirado no Project N.O.M.A.D. Roda nativo num PC com CachyOS e é acessado pela rede da casa. A arquitetura está em [`docs/arquitetura.md`](docs/arquitetura.md), as decisões em [`docs/decisoes.md`](docs/decisoes.md) e o caminho até elas em [`docs/historico.md`](docs/historico.md). Leia os dois primeiros antes de propor mudança de estrutura.

## Regras fixas

- **Português do Brasil** em tudo: respostas, commits, comentários, documentação, textos de tela.
- **Serviços nativos com systemd e Caddy. Nada de Docker.**
- **Minimalismo (lógica do ponytail):** não construa o que não foi pedido; prefira biblioteca padrão e recursos nativos; nunca corte validação, tratamento de erro ou segurança. Resumo em [`docs/referencias/ponytail.md`](docs/referencias/ponytail.md).
- **Visual:** a marca está em [`docs/marca/manual-da-marca.md`](docs/marca/manual-da-marca.md) e [`docs/marca/tokens.json`](docs/marca/tokens.json); o bom gosto segue [`docs/referencias/taste-skill.md`](docs/referencias/taste-skill.md). Se os dois divergirem, a marca vence.
- **Tudo funciona offline** depois de montado. Nada de CDN, fonte remota, telemetria ou chamada externa no caminho do usuário.
- **Antes de instalar algo ou mudar o sistema, diga o que vai fazer e espere o ok do usuário.**
- **Sudo fica com o usuário.** Arquivos do repositório chegam à máquina só por [`sistema/instalar.sh`](sistema/instalar.sh), que lê tudo de um commit (`--conferir` antes mostra o que muda). Arquivo novo que vai para a máquina entra na lista `ITENS` dele (o que estiver em `painel/` entra sozinho). Nada específico de um computador entra no repositório (nem na documentação: use `BASE`, `IP`, `<repositório>`): nas unidades, Caddyfiles e `sysusers.d`, use `__DONO__`, `__CASA__`, `__BASE__`, `__IP__` e `__REDE__`, que o instalador preenche a partir de `/etc/lampiao/lampiao.conf` ([modelo](sistema/lampiao.conf.exemplo)). Passo novo de preparo da máquina (pacote, pasta, `enable`) entra em [`sistema/preparar.sh`](sistema/preparar.sh), idempotente, e no [manual](docs/manual.md). Scripts com sudo de uso único (trocar índice, migrar pasta) ficam em `<BASE>/admin/`, com `set -euo pipefail`, idempotentes e passando em `bash -n`. O agente escreve; o usuário roda.
- **Mantenha `docs/arquitetura.md` descrevendo o sistema como ele é** (sem datas nem caminhos de um computador), registre cada decisão nova com data em `docs/historico.md`, e mantenha [`docs/manual.md`](docs/manual.md) com tudo que muda a instalação, o uso ou a manutenção.
- **Commits pequenos e descritivos**, push ao terminar cada etapa, depois da revisão quando ela for exigida (`bots/comum.md`). Nunca merge na `main` sem o usuário.
- Blocos de comando para o usuário são para o shell **fish**: sem `❯` e sem linhas de saída.
- Credenciais nunca aparecem em saída, log, commit ou card. `~/.hermes/config.yaml` só se lê filtrado (`grep -viE 'key|token|secret'`).
- Não invente informação. Se faltar contexto, pergunte.

## Produção (não mexa sem ok)

- Código instalado em `/opt/lampiao/`, dados em `/srv/lampiao/`, units em `/etc/systemd/system/lampiao-*`, Caddy em `/etc/caddy/`.
- O chat offline (`lampiao-chat`, porta 8090) e o índice `/srv/lampiao/conhecimento/indice/livros.sqlite` estão em uso.

## Time de bots

As funções, o roteamento por complexidade e as regras comuns estão em [`docs/bots.md`](docs/bots.md) e [`bots/`](bots/). As tarefas ficam no Kanban do Hermes, board `default`, tenant `lampiao`.
