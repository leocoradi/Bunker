# Pacotes de conteúdo

Cada arquivo `.txt` desta pasta é um pacote: uma lista de livros de distribuição livre que o `lampiao-baixar pacote <nome>` baixa e confere. O repositório guarda só os links e os metadados; os arquivos vêm da origem oficial na hora de baixar.

```fish
lampiao-baixar pacote            # lista os pacotes
lampiao-baixar pacote agua plano # baixa dois pacotes
lampiao-baixar pacote todos
```

## Formato

Uma linha por item, campos separados por `|`. Linha vazia e linha que começa com `#` são ignoradas.

| Linha | Campos |
|---|---|
| `pacote` | título do pacote, data da última revisão (AAAA-MM-DD), uma frase sobre para que serve. Uma por arquivo, antes dos itens |
| `zim` | nome do livro no [catálogo do Kiwix](https://download.kiwix.org/zim/), sem a data e sem `.zim`; título. Baixa a versão mais recente, conferida pelo SHA-256 que o Kiwix publica |
| `pdf` | `tema/arquivo.pdf` (destino dentro de `conhecimento/entrada/`), SHA-256 ou `-`, link `https://` direto para o PDF, título (editora, ano) |

O tema é uma destas pastas: `agua`, `comida`, `energia`, `plano`, `radio`, `reparos`, `saude`. Ele vira o tema do livro em "Perguntar aos livros".

## SHA-256 dos PDFs

Com o SHA-256 no pacote, o arquivo baixado só entra se for idêntico ao revisado. Com `-`, o primeiro download é aceito se for um PDF, e o SHA-256 dele fica guardado em `conhecimento/entrada/.pacotes/SHA256SUMS`: as rodadas seguintes conferem contra esse valor. Para fixar no pacote, copie o valor desse arquivo depois de abrir o PDF e conferir que é o livro certo.

Quando a origem publica uma edição nova, o SHA-256 deixa de conferir e o `lampiao-baixar` recusa o arquivo, sem mexer no que já está em `entrada/`. Revise a edição nova e troque o valor no pacote.

## O que entra

Só obras que a própria editora distribui de graça (governo, Embrapa, LABRE, Kiwix), com link direto para o PDF. Livro comercial e cópia pirata ficam de fora. Ao incluir um item, baixe o link com `curl -fL` (não com o navegador), abra o PDF, confira que é o livro inteiro, fixe o SHA-256 e atualize a data da linha `pacote`. Sites que respondem ao `curl` com uma página de verificação anti-robô (hoje, os PDFs da Anatel em gov.br e o site da LABRE para alguns arquivos) não servem: o `lampiao-baixar` recusa o que não é PDF.
