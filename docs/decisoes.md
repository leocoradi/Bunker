# Decisões de projeto

Registro das decisões de projeto, a partir de 27/10/2026. O detalhamento técnico está no [mapa do N.O.M.A.D.](nomad/mapa-do-nomad.md) e na [arquitetura](arquitetura.md); o caminho até cada uma, com datas e medições, no [histórico](historico.md).

| Tema | Decisão |
|---|---|
| Nome e marca | O sistema se chama Lampião. Logo, cores e regras de uso no [manual da marca](marca/manual-da-marca.md). |
| Plataforma | Roda inteiro num PC com CachyOS, de forma nativa (serviços systemd e Caddy), sem Docker. |
| Outro computador | Tudo o que muda de um PC para outro fica em `/etc/lampiao/lampiao.conf` (conta, pasta, IP, rede); o instalador preenche os arquivos de `sistema/`. `preparar.sh` monta um computador novo e `lampiao-baixar` traz o conteúdo. Decidido em 17/12/2026. |
| Umbrel | Na casa de referência, fica separado, como sistema vizinho na rede. Nada do projeto é instalado nele; o painel só mostra links e status dos apps dele. |
| Sem internet | Depois de montado, tudo funciona só com a rede local. Modelos, conteúdo, fontes de mapa, idiomas de OCR e tradução e cache de pacotes são baixados antes. Teste de aceite: desligar o roteador da internet, manter a rede local e usar cada função. |
| Conteúdo | Fontes brasileiras em primeiro lugar. Onde não há certeza de que a brasileira cobre a função, a americana do N.O.M.A.D. continua instalada como alternativa. |
| Interface de IA | No painel, "Perguntar aos livros" (`lampiao-chat`) responde com a IA local e cita livro e página; o chat próprio do `llama-server` fica em `qwen4.local`. O Hermes Agent (Nous Research) é opcional e consulta os livros pelo `lampiao-mcp`. Até 10/12/2026 a interface era o Hermes, com o Ollama sem internet. Detalhes no [histórico](historico.md#modelo-de-conversa-nuvem-com-internet-ollama-sem). |
| Base de conhecimento | Componente próprio do Lampião: embeddings `google/embeddinggemma-300m` com fastembed na CPU e índice em sqlite-vec, sem passar pelo Ollama e sem serviço. Trocado em 06/11/2026 no lugar do MiniLM, por benchmark de 60 perguntas: EmbeddingGemma 48/60, e5-large 44/60, MiniLM 34/60; Qwen3 descartado por lentidão. A troca do índice em produção foi feita em dezembro (`lampiao-reembutir` terminou em 10/12/2026, depois `embedding.sh`); o chat e o MCP recusam índice de outro modelo e estão respondendo. Detalhes no [histórico](historico.md#troca-para-o-embeddinggemma-06112026). `bge-m3` fica como melhoria futura, com custo de reindexar tudo. |
| HTTPS na rede local | `tls internal` do Caddy: autoridade certificadora própria, certificado raiz instalado uma vez em cada aparelho, porta 80 só redireciona. Vaultwarden, Meshtastic Web e o painel como app exigem contexto seguro. Detalhes no [histórico](historico.md#caddy-como-porta-de-entrada). |
| IP do PC | Fixo pelo NetworkManager no próprio PC (`IP=` no `lampiao.conf`), porque nem toda casa tem acesso ao roteador para reservar o endereço. Detalhes no [histórico](historico.md#caddy-como-porta-de-entrada). |
| Modelos de conversa | Com internet, `claude-opus-5` pela API da Anthropic. Sem internet, `qwen3:4b` no Ollama, escolhido por velocidade na GTX 1060 6 GB (12,2 tokens/s com 64k de contexto, contra 5,1 do `qwen3:8b`), decidido em 28/10/2026. Trocado em 10/12/2026: sem internet, a IA local é o **Qwen4-35B-A3B** no `llama-server` (`lampiao-qwen4.service`, `qwen4.local`), ~17 tokens/s; o Ollama foi desligado. Detalhes no [histórico](historico.md#modelo-de-conversa-nuvem-com-internet-ollama-sem). |
| Mapas | Recortes da build do Protomaps, um por área (país até o zoom 10, estado até o 13, cidade até o 15), escolhidos em `/etc/lampiao/mapas.conf`, com seletor de área na página `/mapas/`. Bibliotecas, fontes e ícones servidos pelo próprio Lampião, em versões fixas. Decidido em 30/11/2026. Detalhes no [histórico](historico.md#mapas). |
| Conhecimento da IA | RAG antes de ajuste fino. Livros e documentos entram na base de conhecimento; ajuste fino fica como segunda etapa, se o RAG não bastar. |
| Apps fora do painel (5eTools, Mango) | Atrás do mesmo Caddy, cada um com nome `.local` próprio e serviço systemd, ligado e desligado pelos interruptores do painel (o Cockpit fica opcional, só no PC). Securo removido. Decidido em 10/12/2026. Detalhes no [histórico](historico.md#apps-com-nome-próprio-e-painel-de-serviços-10122026). |
| App para celular | APK Android próprio que funciona sem o PC (biblioteca, mapas e IA no aparelho), com instalação guiada na primeira abertura. O painel web do PC continua como está. Escolhido em 19/12/2026 no lugar de um PWA, porque o app precisa guardar dezenas de GB e baixar com a tela apagada. Detalhes na [arquitetura](arquitetura.md#app-para-celular). |
| Conteúdo | Pacotes versionados em `conteudo/`, baixados e conferidos pelo `lampiao-baixar pacote`. Só links e metadados de obras de distribuição livre entram no repositório. Decidido em 25/12/2026. Detalhes no [histórico](historico.md#pacotes-de-conteúdo-e-kit-impresso-25122026). |

## Pendências

- Listar os endereços dos apps do Umbrel para o painel.
- Fixar o SHA-256 dos PDFs dos pacotes (`conteudo/`) e achar link direto para os livros de energia e comida.
- Conferir nomes dos ZIMs em português.
- Medir o consumo do PC em uso leve para dimensionar a parte off-grid.
- Busca de marca registrada para o nome "Lampião".
