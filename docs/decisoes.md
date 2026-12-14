# Decisões de projeto

Registro das decisões tomadas em 27 e 28/10/2026. O detalhamento técnico está no [mapa do N.O.M.A.D.](nomad/mapa-do-nomad.md) e na [arquitetura](arquitetura.md), que também lista as decisões em aberto.

| Tema | Decisão |
|---|---|
| Nome e marca | O sistema se chama Lampião. Logo, cores e regras de uso no [manual da marca](marca/manual-da-marca.md). |
| Plataforma | Roda inteiro num PC com CachyOS, de forma nativa (serviços systemd e Caddy), sem Docker. |
| Umbrel | Fica separado, como sistema vizinho na rede. Nada do projeto é instalado nele; o painel só mostra links e status dos apps dele. |
| Sem internet | Depois de montado, tudo funciona só com a rede local. Modelos, conteúdo, fontes de mapa, idiomas de OCR e tradução e cache de pacotes são baixados antes. Teste de aceite: desligar o roteador da internet, manter a rede local e usar cada função. |
| Conteúdo | Fontes brasileiras em primeiro lugar. Onde não há certeza de que a brasileira cobre a função, a americana do N.O.M.A.D. continua instalada como alternativa. |
| Interface de IA | O Hermes Agent (Nous Research) é a interface de conversa. Com internet, usa modelos de nuvem pela API; sem internet, passa para o Ollama local pela troca automática de provedor do Hermes. Detalhes na [arquitetura](arquitetura.md#modelo-de-conversa-nuvem-com-internet-ollama-sem). Em 10/12/2026, a IA local passou a ser o **Qwen4-35B-A3B** no `llama-server` (`lampiao-qwen4.service`, `qwen4.local`), ~17 tokens/s; o Ollama foi desligado. Em 07/11/2026, as configurações de contexto e raciocínio foram afrouxadas com base em medições do Qwen4-35B-A3B: raciocínio `off` (só `off/low/high/xhigh` aceitos; `medium` dá erro 400); histórico de **12 mensagens** cabe em 16k com 8 trechos; **8 trechos** no RAG; **reformulação e busca como ferramenta** foram avaliadas (26/30 perguntas chamaram a ferramenta) e **não adotadas**; busca com peso 0,6 da pergunta anterior. Contexto: usuário passou Qwen4 para **64k** (commit f051039, **CACHE=512**); 16k basta, 32k não compensa (+210 MiB de KV q8_0, risco de estouro de VRAM). **MENSAGENS_MAX=12** e **TEXTO_MAX=4000** porque o pior caso cabe em 16k com 8 trechos. `n_ctx` 16384. `CACHE=512` do serviço. |
| Base de conhecimento | Componente próprio do Lampião: embeddings `google/embeddinggemma-300m` com fastembed na CPU e índice em sqlite-vec, sem passar pelo Ollama e sem serviço. Trocado em 06/11/2026 no lugar do MiniLM, por benchmark de 60 perguntas: EmbeddingGemma 48/60, e5-large 44/60, MiniLM 34/60; Qwen3 descartado por lentidão. A troca do índice em produção depende de `lampiao-reembutir` e do passo com sudo (`embedding.sh`), ainda não executado. Detalhes na [arquitetura](arquitetura.md#troca-para-o-embeddinggemma-06112026). `bge-m3` fica como melhoria futura, com custo de reindexar tudo. |
| HTTPS na rede local | `tls internal` do Caddy: autoridade certificadora própria, certificado raiz instalado uma vez em cada aparelho, porta 80 só redireciona. Vaultwarden, Meshtastic Web e o painel como app exigem contexto seguro. Detalhes na [arquitetura](arquitetura.md#caddy-como-porta-de-entrada). |
| IP do PC | Fixo em `<IP>` pelo NetworkManager no próprio PC, porque não há acesso ao roteador para reserva de DHCP. Detalhes na [arquitetura](arquitetura.md#caddy-como-porta-de-entrada). |
| Modelos de conversa | Com internet, `claude-opus-5` pela API da Anthropic. Sem internet, `qwen3:4b` no Ollama, escolhido por velocidade na GTX 1060 6 GB (12,2 tokens/s com 64k de contexto, contra 5,1 do `qwen3:8b`), decidido em 28/10/2026. Trocado em 10/12/2026: sem internet, a IA local é o **Qwen4-35B-A3B** no `llama-server` (`lampiao-qwen4.service`, `qwen4.local`), ~17 tokens/s; o Ollama foi desligado. Detalhes na [arquitetura](arquitetura.md#modelo-de-conversa-nuvem-com-internet-ollama-sem). |
| Mapas | Três recortes da build do Protomaps: Brasil até o zoom 10, estado de São Paulo até o 13 e a capital até o 15, com seletor de área na página `/mapas/`. Bibliotecas, fontes e ícones servidos pelo próprio Lampião, em versões fixas. Decidido em 30/11/2026. Detalhes na [arquitetura](arquitetura.md#mapas). |
| Conhecimento da IA | RAG antes de ajuste fino. Livros e documentos entram na base de conhecimento; ajuste fino fica como segunda etapa, se o RAG não bastar. |
| Apps fora do painel (5eTools, Mango) | Atrás do mesmo Caddy, cada um com nome `.local` próprio, serviço systemd e Cockpit (só local) para ligar e desligar. Securo removido. Decidido em 10/12/2026. Detalhes na [arquitetura](arquitetura.md#apps-com-nome-próprio-e-painel-de-serviços-10122026). |

## Pendências

- Levantar no CachyOS: versão do Hermes e disponibilidade dos pacotes (`pacman -Si`). GPU (GTX 1060 6 GB) e disco (cerca de 73 GB livres no sistema e 700 GB no HD) já levantados em 27 e 28/10/2026.
- Listar os endereços dos apps do Umbrel para o painel.
- Montar a lista de conteúdo brasileiro (ZIMs, mapas, PDFs da Embrapa) com tamanhos.
- Conferir nomes dos ZIMs em português e canais do Kolibri em português.
- Medir o consumo do PC em uso leve para dimensionar a parte off-grid.
- Busca de marca registrada para o nome "Lampião".
