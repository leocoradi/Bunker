# Mapa do Project N.O.M.A.D.

27/10/2026. Versão em Markdown do documento original no Claude: [Mapa do Project N.O.M.A.D.](https://claude.ai/artifact/Gkwc56Zus1d2v1qUwq5EgF).

## Resumo

O N.O.M.A.D. é um painel web ("Command Center") que instala e orquestra cerca de 18 programas de terceiros em contêineres Docker, mais algumas funções próprias: chat com IA e base de conhecimento (RAG), gerenciador de mapas, referência de medicamentos da FDA, guia de sintomas e remédios caseiros, benchmark e atualizações automáticas. Quase todo o valor de conteúdo vem de terceiros (Kiwix, Ollama, Kolibri, Protomaps); o código próprio é a cola, a curadoria de conteúdo e a interface.

- Backend: Node.js 22 + TypeScript com [AdonisJS](https://adonisjs.com/); frontend React + Inertia + Vite + Tailwind.
- Banco MySQL 8, fila e cron no Redis 7.
- Controla o Docker do host pelo socket (`/var/run/docker.sock`), padrão "Docker-outside-of-Docker". É por isso que exige Docker: cada app é um contêiner que o painel cria, atualiza e remove.
- Sem autenticação, interface só em inglês, suporte oficial apenas Debian/Ubuntu x86-64. Licença Apache 2.0.

Fonte: código em [github.com/Crosstalk-Solutions/project-nomad](https://github.com/Crosstalk-Solutions/project-nomad), lido em 27/10/2026 (README, FAQ, `admin/docs`, `service_seeder.ts`, `management_compose.yaml`, serviços em `admin/app/services`).

## Requisito: funcionar sem internet

Depois de montado, o sistema não pode depender de nenhum acesso externo; só a rede local. O NOMAD já segue essa regra no uso, mas busca coisas online em alguns pontos que precisam ser resolvidos antes de desconectar:

| O que busca online | Como deixar offline |
| --- | --- |
| Modelos de IA e de embedding (Ollama) | Baixar todos os modelos antes; o Ollama roda sem rede depois |
| Conteúdo ZIM, mapas, canais do Kolibri, PDFs | Baixar e conferir checksum antes; atualizar só quando houver internet |
| Fontes, ícones e estilos do mapa | Servir localmente junto com o arquivo PMTiles (o NOMAD já faz isso) |
| Modelos de tradução do Firefox | Traduzir uma página de cada idioma antes, para o Firefox baixar os modelos |
| Idiomas de OCR (português) | Instalar o pacote de português do Tesseract antes |
| Fonte do Excalidraw, metadados do Calibre | Aceitar a perda (só cosmético) ou embutir a fonte |
| Pacotes do sistema | Guardar o cache do pacman e um espelho local mínimo, para reinstalar sem rede |
| Hermes | Ollama local configurado como reserva automática do modelo de nuvem, com o modelo local já baixado |
| Checagem de conectividade, benchmark online, atualizações automáticas | Não incluir |

O teste de aceite é simples: desligar o roteador da internet (mantendo a rede local) e usar cada função.

## Lista completa de funções

São 27 funções: 10 do núcleo, 13 apps opcionais do catálogo ("Supply Depot") e 4 de manutenção. A coluna Origem antecipa a próxima seção.

### Núcleo

| Função | O que faz | Origem |
| --- | --- | --- |
| Biblioteca de informação | Wikipedia, referências médicas, guias de sobrevivência e livros offline em arquivos ZIM; coleções curadas em 6 categorias (Medicina, Sobrevivência, Educação, DIY/Reparo, Agricultura, Computação) com 3 níveis cada; seletor de Wikipedia (de 100 artigos até a completa) | Kiwix (`kiwix-serve`) + curadoria própria |
| Assistente de IA | Chat local com streaming, modo "thinking", imagens (modelos de visão), histórico de sessões; aceita Ollama local, Ollama remoto ou API compatível com OpenAI (LM Studio, llama.cpp) | Ollama + interface própria |
| Base de conhecimento (RAG) | Upload de PDF, DOCX, imagens (OCR), HTML, texto; também indexa artigos dos ZIMs instalados; busca semântica com filtro de relevância e citação de fontes | Qdrant + `nomic-embed-text` + pipeline próprio |
| NOMAD.md | Arquivo de instruções editável injetado como prompt de sistema no chat | Próprio |
| Mapas offline | Visualizador de mapas vetoriais, busca, marcadores; download de regiões prontas (EUA) ou recorte de qualquer país a partir da build mundial do Protomaps | Protomaps/PMTiles + MapLibre + gerenciador próprio |
| Referência de medicamentos | Bulas da FDA (openFDA, \~1,7 GB baixado, 8–10 GB indexado): busca por nome, por condição e comparação lado a lado | Dados openFDA + código próprio |
| Guia de condições e remédios caseiros | Lista de sintomas (dor, febre, tosse…) ligada a medicamentos de venda livre, remédios caseiros (CDC/NIH) e naturais | Próprio (JSON curado) |
| Plataforma de educação | Cursos da Khan Academy com contas e progresso por aluno | Kolibri |
| Ferramentas de dados | Criptografia, codificação, hashes, análise | CyberChef |
| Notas | Notas em Markdown | FlatNotes |

### Apps opcionais do catálogo

| Função | O que faz | Origem |
| --- | --- | --- |
| Stirling PDF | Mais de 50 ferramentas de PDF (juntar, OCR, assinar, converter) | Stirling-PDF |
| File Browser | Gerenciador de arquivos web das pastas de conteúdo | File Browser |
| Calibre-Web | Leitor e biblioteca de e-books | Calibre-Web |
| IT Tools | Mais de 100 utilitários (UUID, QR code, formatadores) | it-tools |
| Excalidraw | Quadro branco para diagramas | Excalidraw |
| Homebox | Inventário doméstico (itens, garantias, locais) | Homebox |
| Vaultwarden | Gerenciador de senhas compatível com Bitwarden | Vaultwarden |
| Jellyfin | Servidor de vídeo, música e fotos | Jellyfin |
| Meshtastic Web | Cliente web para rádios LoRa Meshtastic | Meshtastic |
| MeshCore Web | Cliente web para rádios LoRa MeshCore | MeshCore |
| Biblioteca traduzida | Proxy na frente do Kiwix que traduz páginas offline (hoje fr, es, de ↔ en) | Próprio (`nomad-translate`) + modelos Bergamot do Firefox |
| Creator Packs | Pacotes de vídeos de criadores para ver offline | Próprio (distribuição) |
| App personalizado | Roda qualquer imagem Docker com checagem de portas, volumes e limites | Próprio |

### Manutenção

| Função | O que faz | Origem |
| --- | --- | --- |
| Assistente de configuração | Escolha guiada de apps e coleções na primeira execução | Próprio |
| Atualizações automáticas | Do painel, dos apps e do conteúdo (ZIM, mapas), com janela de horário, carência e checagem de disco | Próprio |
| Benchmark | Nota de CPU, memória, disco e IA, com ranking online opcional | Próprio |
| Monitoramento | Uso de CPU, RAM, disco; logs dos contêineres | Próprio + Dozzle |

## Código próprio vs sistemas de terceiros

O que vale copiar do NOMAD são as ideias e a curadoria abaixo; o resto você obtém instalando os mesmos programas direto no sistema.

### Próprio (o que de fato precisaria ser reescrito)

1. **Painel unificado**: página inicial com atalhos, status de cada serviço, assistente de configuração. Boa parte dele é gestão de Docker, que deixa de existir sem Docker.
2. **Pipeline de RAG**: fatiamento de texto, OCR com tesseract.js, extração de artigos dos ZIMs para a base, filtro de relevância, orçamento de janela de contexto, avaliação de qualidade. É a parte mais trabalhosa e a mais valiosa.
3. **Interface de chat** com histórico, citação de fontes e o NOMAD.md.
4. **Gerenciador de mapas**: recorte de país/região com o binário `pmtiles extract` usando polígonos Natural Earth, mapa-base mundial em zoom baixo, marcadores.
5. **Referência de medicamentos e guia de condições**: ingestão do openFDA em banco com índice de texto e as listas JSON curadas.
6. **Curadoria de conteúdo**: os manifestos em `collections/` (catálogo de ZIMs por tema e nível, regiões de mapa, Wikipedia, creator packs, espelhos do Kiwix).
7. **Proxy de tradução** (`nomad-translate`, Python).
8. **Atualizador, benchmark e monitoramento**.

### Terceiros (instalar e configurar, sem reescrever)

Kiwix, Ollama, Qdrant, modelo `nomic-embed-text`, Kolibri, Protomaps/PMTiles, MapLibre, CyberChef, FlatNotes, Stirling PDF, File Browser, Calibre-Web, IT Tools, Excalidraw, Homebox, Vaultwarden, Jellyfin, Meshtastic Web, MeshCore Web, Bergamot, Dozzle, MySQL, Redis.

Detalhe relevante: o NOMAD não modifica esses programas. Ele só escolhe versão, portas e pastas e mostra um botão "Abrir". Então rodar cada um nativamente perde apenas a conveniência do painel, não função.

## Equivalente nativo no CachyOS sem Docker

Todas as funções têm caminho nativo. A base proposta é pequena: serviços de usuário do systemd para os programas que ficam rodando, e um único servidor web (Caddy) que entrega os apps estáticos e serve de porta de entrada. MySQL, Redis e Dozzle saem: SQLite, timers do systemd e `journalctl` cobrem o mesmo papel.

| Função | Como rodar no CachyOS | Observação |
| --- | --- | --- |
| Biblioteca (Kiwix) | `kiwix-serve` (pacote `kiwix-tools`) como serviço systemd apontando para a pasta de ZIMs | Existe também o Kiwix desktop, sem servidor |
| Assistente de IA | `ollama-cuda` ou `ollama-rocm` do repositório, serviço systemd | Usa a GPU direto, sem toolkit de contêiner |
| Banco vetorial (RAG) | Binário oficial do Qdrant como serviço, ou trocar por SQLite com extensão vetorial | Para poucos milhares de documentos, SQLite basta |
| Mapas | Binário `pmtiles` para recortar o Brasil da build mundial do Protomaps; página MapLibre servida pelo Caddy | O servidor precisa aceitar requisições parciais (Range); Caddy aceita |
| Medicamentos / condições | Script de ingestão para SQLite com busca de texto (FTS5) | Dados brasileiros: ver última seção |
| Educação (Kolibri) | `pipx install kolibri` + serviço systemd | Kolibri tem conteúdo em português |
| Ferramentas de dados | CyberChef é um arquivo HTML: basta abrir no navegador | Sem servidor |
| IT Tools, Excalidraw, Meshtastic Web, MeshCore Web | Builds estáticos servidos pelo Caddy | Meshtastic Web usa Web Serial/Bluetooth, que funciona em `localhost` |
| Notas | Uma pasta de Markdown versionada com git, aberta no editor que você já usa; FlatNotes via pip só se quiser acesso web | Evita mais um serviço |
| PDF | `ocrmypdf`, `qpdf` e `pdfarranger` do repositório; Stirling (Java) só se precisar de interface web |  |
| E-books | `calibre` do repositório; `calibre-server` já publica a biblioteca na rede | Dispensa o Calibre-Web |
| Tradução | Tradução offline nativa do Firefox (inclui português) lendo as páginas do Kiwix | Dispensa o proxy `nomad-translate` |
| Arquivos, Vaultwarden, Jellyfin, Homebox | Pacotes vaultwarden e jellyfin-server do repositório; Homebox como binário único | No PC principal o gerenciador de arquivos do desktop já resolve |
| Atualizações | Pacotes pelo `pacman`; conteúdo (ZIM, mapas) por script com timer systemd |  |
| Painel | Página inicial própria com links e status de cada serviço | Única peça nova de interface |

Nomes de pacote são do repositório Arch/CachyOS conforme meu conhecimento; confirmo com `pacman -Si` antes de montar o plano de instalação.

## Onde Hermes e Umbrel se encaixam

O projeto roda inteiro no PC com CachyOS. O Umbrel continua na mesma rede como sistema independente, e o painel só conversa com ele por HTTP, sem instalar nada lá. O Hermes substitui a tela de chat do NOMAD.

| Peça | Papel | Serviços |
| --- | --- | --- |
| PC principal (CachyOS) | Roda o projeto inteiro | Kiwix, Ollama, banco vetorial, Kolibri, mapas, apps estáticos, Vaultwarden, Jellyfin, Homebox, painel |
| Hermes | Interface de conversa e agente | Modelo de nuvem com internet, Ollama local sem; ferramentas para buscar no Kiwix, na base de conhecimento e nas notas |
| Umbrel | Sistema vizinho, independente | Mantém os próprios apps; nada do projeto é instalado nele |
| Outros dispositivos da casa | Acesso pelo navegador | Painel e apps pelo IP do PC |

Integração com o Umbrel sem instalar nada nele:

- O painel mostra links e status (resposta HTTP) dos apps do Umbrel ao lado dos próprios.
- Se o Umbrel oferecer compartilhamento de rede (a confirmar), ele pode receber o backup das pastas de conteúdo do projeto.
- O Kiwix publica busca por HTTP, então o Hermes consulta a Wikipedia offline como ferramenta, sem indexar tudo no banco vetorial.

Ponto de atenção: numa falta de energia, o projeto inteiro depende do PC com GPU. Vale medir o consumo dele em uso leve (só Kiwix e mapas, IA desligada) para dimensionar a parte off-grid.

Confirmado: o Hermes instalado é o Hermes Agent da Nous Research, que aceita qualquer endpoint compatível com OpenAI e ferramentas MCP.

## Contexto brasileiro e próximos passos

O conteúdo do NOMAD é todo americano: mapas prontos só dos EUA, medicamentos da FDA, remédios do CDC e interface em inglês. A tabela troca cada item por uma fonte brasileira. Onde não há certeza de que a brasileira cobre a função, a americana continua instalada como alternativa. "Conferido" quer dizer que abri a página da fonte em 27/10/2026.

| Função | No projeto brasileiro | Situação | Fonte americana |
| --- | --- | --- | --- |
| Interface e IA | Painel em português; instruções do Hermes (equivalente ao NOMAD.md) em português, com regra de responder citando a fonte local | Decisão de projeto | Substituída |
| Biblioteca | Wikipedia em português (`wikipedia_pt_all`, com e sem imagens), Wikcionário e Wikilivros em português | Nomes e tamanhos a conferir no app do Kiwix | Mantida: Wikipedia em inglês e as coleções do NOMAD de medicina, sobrevivência, DIY e computação |
| Mapas | Brasil inteiro em zoom médio, seu estado e cidade em zoom alto, recortados da build do Protomaps com `pmtiles extract` | O código do NOMAD já recorta qualquer país | Substituída (mapas dos EUA não servem aqui) |
| Medicamentos | Cadastro de medicamentos registrados da Anvisa (CSV em [dados.anvisa.gov.br](https://dados.anvisa.gov.br/dados/Documentacao_e_Dicionario_de_Dados_Registros_Validos_Medicamento_V1.pdf): nome, princípio ativo, classe terapêutica, situação) + RENAME (medicamentos essenciais do SUS) | Conferido, mas sem texto de bula; o Bulário Eletrônico não tem download em massa | Mantida: bulas da FDA (openFDA) para consultar indicações, doses e interações pelo princípio ativo |
| Guia de sintomas e remédios caseiros | Formulário de Fitoterápicos e Memento Fitoterápico da Farmacopeia Brasileira (Anvisa), em PDF na base de conhecimento | Links a conferir | Mantida: guia de condições e remédios do CDC/NIH |
| Agricultura e alimentos | Sisteminha Embrapa: [capítulo da Embrapa Agropecuária Oeste, 2024](https://www.infoteca.cnptia.embrapa.br/handle/doc/1169473) e [folder da Embrapa Meio-Norte, 2013](https://www.infoteca.cnptia.embrapa.br/infoteca/handle/doc/958146) (46,8 MB), mais cartilhas abertas da Infoteca-e e do Alice | Conferido | Mantida: coleção Agricultura & Food do NOMAD, para temas que a Embrapa não cobre |
| Rádio mesh | Região `BR_902` do Meshtastic: 902,0–907,5 MHz, até 30 dBm ([documentação](https://meshtastic.org/docs/settings/config/lora)) | Conferido | Substituída (o rádio deve usar a região brasileira) |
| Educação | Canais do Kolibri em português | A conferir no catálogo do Kolibri | Mantida: Khan Academy em inglês |
| Unidades e datas | Métrico, Celsius, dd/mm/aaaa | Decisão de projeto | Substituída |

O custo de manter as duas é espaço em disco e uma IA que precisa entender inglês; o Hermes pode responder em português mesmo lendo a fonte em inglês.

Decisão (27/10/2026): RAG primeiro. Para Sisteminha, off-grid e outros livros, o plano é colocar esses textos na base de conhecimento (RAG), como o NOMAD faz. O modelo cita a fonte e você adiciona livros sem retreinar. Ajuste fino (fine-tuning) ajuda em estilo e português, mas grava fatos de forma pouco confiável; vale como segunda etapa, se o RAG não bastar.

### Próximos passos

- [x] Logo e nome do projeto: Lampião (feito)
- [ ] Ler o ponytail (lógica de programação) e o taste-skill (aparência) e aplicar ao desenho do painel
- [ ] Levantar no seu CachyOS: GPU, espaço em disco, versão do Hermes e disponibilidade dos pacotes
- [ ] Listar os endereços dos apps do Umbrel para mostrar no painel
- [ ] Montar a lista de conteúdo brasileiro (ZIMs, mapas, PDFs da Embrapa) com tamanhos
