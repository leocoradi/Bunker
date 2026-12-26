# Comunicação sem internet

Referência do Lampião para falar com a família e ouvir notícias quando a internet cair: o que funciona, o que a Anatel permite, o que comprar, como configurar o Meshtastic e como montar um plano de contato. A versão para a família, sem as fontes, fica no painel em `/radio/` ([`painel/radio/`](../painel/radio/index.html)) e se imprime em papel. A [proposta de integração](#proposta-de-integração-ao-painel) do rádio ao painel está no fim e ainda não foi construída.

As regras mudam. Cada afirmação sobre lei ou firmware abaixo vem de uma fonte listada em [Fontes](#fontes), consultada em 25/12/2026. Antes de comprar, confira de novo.

## O que continua funcionando

| Meio | Faz | Alcance | Licença | Depende de |
|---|---|---|---|---|
| Rádio AM/FM/ondas curtas | Só ouvir notícias e avisos | Da cidade (FM) ao continente (ondas curtas à noite) | Nenhuma para receber | Pilha, manivela ou painel solar |
| Alerta da Defesa Civil (cell broadcast) | Aviso na tela do celular, sem app | Área de risco escolhida pela Defesa Civil | Nenhuma | Torre de celular 4G ou 5G no ar |
| Meshtastic (LoRa) | Texto curto e posição, de rádio em rádio | Varia muito com altura e relevo; cresce com o número de rádios da região | Nenhuma (radiação restrita), aparelho homologado | Bateria; celular por Bluetooth ou o próprio rádio com tela |
| Rádio comunicador de uso geral (462/467 MHz) | Voz entre rádios do mesmo canal | Curto: bairro, condomínio, trilha | Nenhuma, aparelho homologado | Pilha ou bateria |
| Rádio do Cidadão (PX, 27 MHz) | Voz | Maior que o de uso geral, com antena externa | Cadastro gratuito no Mosaico | Bateria de carro ou fonte |
| Radioamador | Voz e dados, local (VHF/UHF) a continental (HF) | Depende da faixa | COER (prova gratuita da Anatel) e licença da estação | Equipamento e antena |

Observado nas fontes: o alerta da Defesa Civil aparece em celulares compatíveis ligados às redes 4G ou 5G da área de risco. A página da Anatel não diz se precisa de internet de dados. Suposição: com as torres sem energia, o alerta não chega, então o rádio AM/FM continua sendo a fonte de notícia que menos depende de infraestrutura.

## Meshtastic

Rede de mensagens de texto por rádio LoRa. Cada rádio (nó) retransmite as mensagens dos outros, sem operadora e sem internet. Passa texto curto, posição e telemetria; não passa voz nem imagem.

### Região: ANZ ou BR_902

A Anatel trata a faixa de 902 a 907,5 MHz e a de 915 a 928 MHz como radiação restrita, que dispensa licença de estação (Resolução 680/2017; requisitos técnicos no Ato 14.448/2017, atualizado pelo Ato 14.158/2025, obrigatório desde 06/04/2026). O firmware do Meshtastic tem uma região para cada faixa:

| Região no app | Faixa | Quem usa |
|---|---|---|
| `ANZ` | 915,0 a 928,0 MHz | A maior parte da comunidade brasileira. O firmware já descreve essa região como "também usada no Brasil", e o app Android passou a mostrar o Brasil no nome dela |
| `BR_902` | 902,0 a 907,5 MHz | Região própria do Brasil, com menos nós |

Um nó só conversa com outro na mesma região e no mesmo preset. **O Lampião recomenda `ANZ` com o preset padrão `LONG_FAST`**, porque é onde estão os outros nós; troque só se o grupo da sua região combinar outra coisa.

O teto de potência do firmware nas duas regiões é 30 dBm (1 W), e a documentação do Meshtastic avisa que esse teto é do firmware, não da lei. Não conferi no texto oficial o limite exato da Anatel para LoRa nessas faixas; os rádios comuns (SX1262) saem de fábrica abaixo disso. Não aumente a potência nem use amplificador sem conferir o Ato.

### Homologação

A Lei Geral de Telecomunicações exige que todo transmissor usado no Brasil seja homologado pela Anatel, mesmo os que dispensam licença. Muitos kits LoRa vendidos em sites estrangeiros não têm selo. Antes de comprar, procure o número de homologação no anúncio ou na etiqueta e confira no sistema de certificação da Anatel. Não sei quais modelos de Meshtastic têm homologação hoje: isso precisa ser conferido modelo a modelo.

### O que comprar

Sem preço aqui, porque muda toda semana. A regra é comprar **dois rádios**, para testar um contra o outro mesmo sem vizinhos na rede, e sempre a versão de **915 MHz** (nunca 433 nem 868).

| Uso | Tipo de placa | Exemplos | Por quê |
|---|---|---|---|
| Portátil, no bolso | nRF52 com GPS | LilyGO T-Echo, SenseCAP T1000-E | Gasta pouca bateria, já vem em caixa |
| Fixo no telhado, com painel solar | nRF52 | RAK WisBlock (núcleo 4631) | Gasta pouco; é o padrão para repetidor |
| Mesa, perto da tomada, ligado ao PC | ESP32 | Heltec V3 | Barato e fácil de achar; gasta mais bateria; tem Wi-Fi |

Junto: antena de 915 MHz de boa qualidade (a de fábrica costuma ser fraca), bateria 18650 ou bateria interna, cabo USB de dados e, para o nó fixo, um painel solar pequeno com controlador. Altura conta mais que potência: o mesmo rádio no telhado alcança muito mais que dentro de casa.

### Configurar

Faça com internet, antes de precisar, e guarde uma cópia do firmware no HD.

1. **Nunca ligue o rádio sem a antena.** Transmitir sem antena pode queimar o módulo.
2. Grave o firmware pelo [flasher](https://flasher.meshtastic.org/) num navegador Chromium com cabo USB (o Chromium do CachyOS serve). A série atual é a 2.8.
3. Instale o app Meshtastic no celular (Android ou iPhone) e pareie por Bluetooth.
4. Em LoRa: região `ANZ`, preset `LONG_FAST`. Em Usuário: um nome curto que a família reconheça. Em Dispositivo: papel `CLIENT`. Use `ROUTER` só no nó fixo bem alto.
5. Crie o **canal da família**: canal secundário com nome curto e chave aleatória de 256 bits. Passe o QR code do canal pessoalmente, celular a celular. O canal primário padrão tem chave conhecida por todos: trate-o como público e não ponha a posição exata da casa nele.
6. Teste os dois rádios: um em casa, outro andando pelo bairro. Anote até onde chegou.

Para achar nós perto de você e o grupo da região, a comunidade usa o mapa [meshmap.net](https://meshmap.net/) e grupos "Meshtastic Brasil". Isso também depende de internet: faça antes.

## Rádio de voz

**Uso geral, sem licença.** Os rádios comunicadores de 462 a 467 MHz, com até 0,5 W, se compram e se usam sem COER nem licença, desde que homologados (selo da Anatel na caixa). Alcance curto, muito menor que o de um rádio de radioamador. Combine com a família um canal e, se o rádio tiver, um código de privacidade (subtom). Quem estiver no mesmo canal ouve tudo: não diga onde fica a casa nem o que há nela.

**Rádios de duas bandas (VHF/UHF) baratos.** Muitos transmitem nas faixas de radioamador (144 a 148 MHz e 430 a 440 MHz). Transmitir nelas sem COER e licença é atividade clandestina (Lei 9.472/1997, art. 183), com pena de detenção. Ouvir não é crime. Se quiser transmitir com eles, tire o COER.

**Rádio do Cidadão (PX).** Desde 10/08/2020 não há licença nova: basta um cadastro gratuito no Mosaico (dispensa de autorização), sem taxa e sem validade.

**Radioamador.** A prova (COER) é gratuita e online, com câmera, em três matérias; a classe C é a de entrada. Depois vem a licença da estação, com taxas pequenas (uma fonte não oficial lista valores de março de 2026; confira na Anatel). Em várias cidades os radioamadores apoiam a Defesa Civil em desastres, o que faz do COER o caminho mais completo para quem quer ir além do texto curto.

## Plano de contato da família

O plano vale mais que o equipamento. A página `/radio/` traz o formulário para imprimir, preencher à mão e guardar com cada pessoa e no kit de emergência. Ele combina, antes da crise:

- **Quem é quem:** nome, telefone, nome do nó Meshtastic de cada pessoa.
- **Contato de fora:** um parente em outra cidade. Ligação de longa distância às vezes passa quando a local está congestionada, e todos avisam a mesma pessoa.
- **Pontos de encontro:** um perto de casa (para incêndio ou vazamento) e um fora do bairro (para quando não dá para voltar), com o caminho.
- **Horários de escuta:** por exemplo, os primeiros 10 minutos de cada hora cheia, com rádio ligado e Meshtastic aberto. Economiza bateria e garante que alguém escuta.
- **Canais:** o canal Meshtastic da família e o canal (e código) do rádio de uso geral.
- **Mensagem padrão:** QUEM, ONDE, COMO ESTÁ, DO QUE PRECISA. Exemplo: `ANA - ESCOLA - BEM - ESPERO BUSCAR 17H`. Cabe no limite do Meshtastic e se entende mesmo cortada.
- **Senha de "estou bem de verdade":** uma palavra combinada, para quem estiver sob coação poder avisar sem dizer.

Ensaie uma vez por ano: todos usam o plano por uma tarde, sem celular de dados.

## Proposta de integração ao painel

Não construída. Cada etapa precisa de um rádio de verdade para ser provada, e a regra do projeto é não entregar código sem prova.

**Etapa 1. Meshtastic Web servido pelo Lampião (`/radio/app/`).** O cliente oficial para navegador fala com o rádio por Web Serial (USB) e Web Bluetooth, que exigem Chromium e HTTPS (o Lampião já tem HTTPS na rede da casa). Servido do próprio PC, funciona sem internet: no PC, o rádio fica no USB; no celular Android com Chrome, por Bluetooth. Montar a cópia exige Node.js 24, pnpm e JDK 21, então o melhor caminho é compilar no GitHub Actions e o instalador só copiar os arquivos estáticos. Falta provar: compilar, servir de `/radio/app/` e conectar a um rádio real pelo USB e pelo Bluetooth.

**Etapa 2. Mensagens da família no painel (serviço `lampiao-radio`).** Um rádio fixo (ESP32 ou RAK) fica no USB do PC. Um serviço em Python com a biblioteca `meshtastic` (versão 2.7 no PyPI) grava as mensagens do canal da família em SQLite e as mostra numa página do painel, com caixa para responder. Assim quem está em casa lê as mensagens em qualquer aparelho da rede, sem rádio próprio. Cuidados: enviar para a rede de rádio a partir de qualquer aparelho da casa precisa de controle (só no PC, como os interruptores, ou com código); limite de tamanho e de frequência de envio; nada do canal público gravado. Falta provar: o serviço com rádio real e o comportamento quando o rádio é desconectado.

**Etapa 3. Posições no mapa.** As posições que os nós da família compartilham aparecem como marcadores no mapa do Lampião. Depende da etapa 2.

Recomendação: começar pela etapa 1, que é só arquivo estático e já dá ao PC um cliente sem internet. A etapa 2 é a que muda o dia a dia da casa, mas só vale depois de testar dois rádios por algumas semanas.

## Fontes

Consultadas em 25/12/2026. Datas entre parênteses são as da própria página.

- Anatel, [Rádio do Cidadão](https://www.gov.br/anatel/pt-br/regulado/outorga/radioamador-e-radio-cidadao/radio-do-cidadao) (modificada em 03/03/2026): dispensa de autorização desde 10/08/2020, cadastro sem taxa; Resoluções 680/2017, 720/2020, 772/2025 e 777/2025.
- Anatel, [Ato nº 14.448/2017](https://informacoes.anatel.gov.br/legislacao/atos-de-certificacao-de-produtos/2017/1139-ato-14448): requisitos técnicos de equipamentos de radiação restrita.
- ABCP Certificação, [Ato 14.448/2017 com atualização do Ato 14.158/2025](https://abcpcertificacao.com.br/blog/ato-anatel-14448-radiacao-restrita/) (29/10/2026): Ato 14.158 de 01/10/2025, obrigatório desde 06/04/2026.
- Anatel, [Defesa Civil Alerta](https://www.gov.br/anatel/pt-br/dados/utilidade-publica/alertas-de-desastres/defesa-civil-alerta) (17/11/2025): cell broadcast em celulares 4G e 5G.
- Meshtastic, [configuração LoRa](https://meshtastic.org/docs/configuration/radio/lora) (firmware 2.8): faixas de `ANZ` e `BR_902`, teto de 30 dBm, preset padrão `LONG_FAST`.
- Meshtastic, [PR #1129 dos protobufs](https://github.com/meshtastic/protobufs/pull/1129) (aberto em 05/10/2026): o firmware descreve `ANZ` como também usada no Brasil.
- Meshtastic Brasil, [frequência e região](https://www.meshbrasil.com/meshtastic-frequencia-brasil.html) (sem data, 2026): comunidade usa `ANZ`.
- Meshtastic, [README do cliente web](https://github.com/meshtastic/web) (v2.8.3): Web Serial e Web Bluetooth só em Chromium; build com Node.js 24, pnpm e JDK 21.
- FEMEMG, [Montanhismo e a rádio comunicação](https://fememg.org.br/montanhismo-e-a-radio-comunicacao/) (24/11/2021): uso geral em 462,53 a 462,74 e 467,53 a 467,74 MHz até 500 mW; faixas de radioamador; Lei 9.472/1997, art. 183.
- Seu Mochilão, [rádio comunicador para trilha](https://seumochilao.com.br/radio-comunicador-trilha/) (04/11/2026): homologação obrigatória para uso e venda.
- BiPTT, [rádio comunicador precisa de licença?](https://biptt.com.br/radio-comunicador-licenca-anatel/) (07/12/2026): homologação vale mesmo sem licença (LGT, arts. 19, XIII e 162, §2º).
- Antena Ativa, [como tirar licença de radioamador](https://antenaativa.com.br/tirar-licenca-radioamador-brasil/) (01/10/2026, blog, não oficial): prova online e gratuita, classes, taxas de março de 2026.
- Versões conferidas no próprio dia: última tag do firmware `v2.8.4`, do cliente web `v2.8.3`, biblioteca Python `meshtastic` 2.7.11 no PyPI.
