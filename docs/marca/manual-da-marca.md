# Manual da marca Lampião

Versão em Markdown do [manual no Claude](https://claude.ai/artifact/XSUbRLRLtz8WKx9KKomYxn). Os arquivos citados estão em [`marca/lampiao/`](../../marca/lampiao/) e os tokens de design em [`tokens.json`](tokens.json).

Lampião é um sistema local de informação, comunicação e serviços para quando a internet cair. Ele roda na máquina de casa e na rede local. A marca vem da roça do interior paulista: um lampião a querosene, a luz que não depende da rede.

![Lampião, versão horizontal em cor](../../marca/lampiao/png/lampiao-horizontal-cor.png)

## Ideia

- O símbolo é um lampião visto de frente, com argola, chaminé, globo e tanque. A chama é a única parte em cor.
- A frase-guia é "a luz que continua acesa quando a rede apaga". Use-a em telas de abertura e na documentação, nunca como slogan publicitário.

## Voz

- Escreva em português do Brasil, em frases curtas e diretas. Diga o que fazer e o que acontece.
- Use os nomes que as pessoas conhecem: "biblioteca", "mapas", "mensagens", e não os nomes dos programas por trás.
- Não use emoji, pontos de exclamação ou tom de alarme. Em crise, o texto acalma: "Sem internet. Tudo aqui continua funcionando."
- Escreva o nome sempre como "Lampião", com acento e inicial maiúscula no texto corrido. A grafia toda em minúsculas aparece só no logotipo.

## Logo

### Versões

| Versão | Arquivo | Quando usar |
|---|---|---|
| Horizontal | `lampiao-horizontal-cor.svg` | Padrão: cabeçalho do sistema, documentos, apresentações |
| Vertical | `lampiao-vertical-cor.svg` | Tela de abertura, capas, espaços quadrados |
| Símbolo | `lampiao-simbolo-cor.svg` | Ícones, avatares, quando o nome já aparece por perto |
| Fundo escuro | `*-cor-fundo-escuro.svg` | Sobre `noite` ou `superficie` no tema escuro |
| Uma cor | `*-preto.svg`, `*-white.svg` | Impressão P&B, gravação, carimbo, fotocópia |
| Tamanho pequeno | `lampiao-simbolo-pequeno-preto.svg` | Símbolo abaixo de 32 px: traços mais grossos, chama maior |
| Ícone de app | `web/lampiao-app-icon.svg` | Favicon, atalho, PWA: lampião `papel` com chama `chama` sobre `noite` |

![Lampião sobre fundo escuro](../../marca/lampiao/png/lampiao-horizontal-cor-fundo-escuro.png)

### Cores no logo

- Sobre fundo claro: lampião e nome em `noite`, chama em `chama`.
- Sobre fundo escuro: lampião e nome em `papel`, chama em `chama`.
- Em uma cor, a chama fica vazada e mostra o fundo.

### Área de proteção

Deixe livre em volta do logo, em todos os lados, um espaço igual à altura da chaminé (o trapézio abaixo da argola). Nenhum texto, borda ou imagem entra nessa área.

### Tamanho mínimo

- Horizontal: 24 px de altura na tela, 8 mm impresso.
- Símbolo: 32 px. Abaixo disso, use `lampiao-simbolo-pequeno-preto.svg` ou os favicons em `web/`.

### Não fazer

- Não estique, gire, incline nem contorne o logo.
- Não troque a cor da chama nem aplique degradê, brilho ou sombra.
- Não use a chama em `chama` sobre fundo `papel` sem o corpo do lampião em volta.
- Não coloque o logo em cor sobre fotos ou fundos com pouco contraste. Use a versão em uma cor.
- Não redesenhe o nome com outra fonte nem mude o espaçamento entre as letras.

## Cores

- Use `superficie` como fundo, `tinta` para o texto principal e `tinta-suave` para o secundário. Os dois temas usam as mesmas regras.
- `chama` é a cor de identidade: a chama do símbolo, um botão principal por tela, o indicador de "funcionando offline". Ela não deve passar de 10% da tela.
- Texto sobre `chama` usa `sobre-chama`, nunca branco.
- Links e texto em âmbar usam `chama-texto`. O valor de `chama` sobre `papel` não atinge o contraste mínimo para texto.
- `noite` e `papel` são as cores fixas da marca, para peças que não mudam com o tema (ícone de app, impressos).
- O anel de foco usa `foco`: 2 px sólidos, com 2 px de folga na cor da superfície.
- Estados (erro, alerta, sucesso) sempre levam uma palavra ou um ícone junto da cor.

Referência para impressão: Noite `#1B2230` (RGB 27 34 48), Chama `#F2A83B` (RGB 242 168 59), Papel `#F4EFE6` (RGB 244 239 230). Os valores CMYK e Pantone ainda não foram definidos. Confira-os numa prova de gráfica antes de imprimir.

## Tipografia

- Títulos em `titulo-1`, `titulo-2` e `titulo-3` (Inter Display, semibold).
- Texto corrido em `corpo`, notas em `corpo-pequeno` e rótulos em `legenda` (Inter).
- Caminhos, comandos e endereços de rede em `codigo` (JetBrains Mono).
- O nome no logo é Inter Display SemiBold convertida em contornos, então não depende da fonte instalada. Inter e JetBrains Mono usam a licença SIL OFL e podem ser usadas sem custo, inclusive em logo.
- Como o sistema roda sem internet, instale as fontes localmente (pacotes `inter-font` e `ttf-jetbrains-mono` no CachyOS/Arch) e não carregue fontes de CDN.

## Iconografia

- Desenhe os ícones da interface com traço de 1,75 px numa grade de 24 px, cantos e pontas arredondados, em `tinta`. A argola do lampião segue a mesma lógica geométrica.
- Use ícones de traço do conjunto Lucide (licença ISC), copiados para o sistema. Não use emoji.
- O símbolo do lampião não é ícone de interface. Ele aparece só como marca.

## Arquivos

Os arquivos de produção (SVG, PNG, favicon.ico, ícones de PWA, `site.webmanifest` e o trecho de `<head>`) estão em [`marca/lampiao/`](../../marca/lampiao/), organizados em `svg/`, `png/` e `web/`. As três rodadas de conceitos que levaram ao Lampião estão em [`marca/conceitos/`](../../marca/conceitos/).

## Pendências

- Não foi feita busca de marca registrada para o nome "Lampião".
- O nome usa Inter sem desenho próprio. Personalizar uma letra, por exemplo o til do "ã" como uma pequena chama, daria mais identidade à marca.
