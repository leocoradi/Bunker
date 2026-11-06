# Referência: taste-skill

Resumo de [Leonxlnx/taste-skill](https://github.com/Leonxlnx/taste-skill), commit `9b4bf93` (05/11/2026), versão 2.5. Fontes lidas: `skills/taste-skill/SKILL.md` e `references/system.md`, `motion.md` e `copy.md`. Os bots de aparência consultam este arquivo; ninguém reinterpreta o repositório a cada tarefa. Ao atualizar, troque o commit acima.

## O que o skill é, e o que não serve ao Lampião

O taste-skill foi feito para **sites de empresa** (a régua é figma.com e x.ai): hero numa tela só, uma seção por tela, fotografias reais, efeitos de shader em páginas de tecnologia. Ele depende de Node 22 e Chrome e baixa fotos e ícones da internet para checar e montar a página.

O painel do Lampião é outra coisa: um **app interno, offline**, com marca própria. Por isso **não se aplica**: hero, uma seção por tela, fotografias, efeitos, cenas e "momentos", a escolha sorteada de paleta e fonte (`deal`), os scripts de checagem em Node, nada que precise de internet. **Quando divergir, vence o [manual da marca](../marca/manual-da-marca.md) e os [tokens](../marca/tokens.json).**

O que vale é o núcleo de bom gosto abaixo.

## Um sistema só

- Uma grade, uma escala de espaçamento, uma escala de tipo, um raio, um botão, um cartão, um traço fino, um estilo de link. Nunca um segundo.
- Espaçamento só em passos fixos (4, 8, 12, 16, 24, 32, 48, 64, 96, 128). Título até o conteúdo 48 px (32 no celular); cartões 24 px de distância.
- Uma altura por fileira de cartões e por tipo de bloco.
- No máximo dois níveis de caixa. Nunca texto numa caixa dentro de outra caixa.
- O Lampião já tem esse sistema nos tokens da marca: use-os, não crie valores soltos.

## Hierarquia visual e tipografia

- Destaque por contraste, nunca por cor: nada de marca-texto ou barra colorida atrás de palavras.
- Texto que se lê (linhas, cartões, listas, respostas) tem 16 px ou mais, entrelinha 1,5 a 1,8, contraste 7:1. Cinza (`muted`, 4,5:1 ou mais) só para rótulos, datas e metadados. Texto grande (24 px+) inativo pelo menos 3:1.
- Nada abaixo de 13 px. Nunca parágrafo de 14 px nem texto cinza de 15 px em cartão.
- Caixa de sentença em tudo; rótulos 13 px peso 500, nunca versalete ou maiúsculas espaçadas; itálico só em citação.
- Linhas de no máximo 62 caracteres. Número nunca se separa da unidade.
- Um tamanho por tipo de elemento na tela inteira. Todo texto é texto vivo, nunca dentro de imagem, e nunca encolhe para caber.

## Cor

- A interface fica 90 a 95% neutra. Uma tinta quase preta (nunca #000) para texto, traços (12 a 15% dela), bordas de botão e ícones.
- **Uma cor de destaque no máximo**: o botão principal (o único preenchido), o anel de foco, links e pequenas marcas, abaixo de 3% da tela no resto. Rótulo 4,5:1 sobre ela, ela 3:1 sobre o fundo. No Lampião o destaque é a `chama`, como no logo.
- Três fundos (principal, alternativo, escuro). Tema claro ou escuro escolhido na carga ou por clique, nunca por rolagem.
- Nunca violeta ou lavanda.

## Componentes

- **Botões:** um principal e um secundário, 44 px de altura, rótulo 16 px, 24 px de margem lateral, no máximo dois lado a lado, largura total no celular. Exatamente um botão preenchido marca a ação principal de cada tela. Nunca botão inclinado, com gradiente, fantasma, com sombra ou um terceiro estilo.
- **Cabeçalho:** fixo, opaco, traço de 1 px embaixo, igual em qualquer rolagem: sem blur, transparência, encolher ou sombra. Página atual marcada com `aria-current="page"` e uma barra de 2 px.
- **Cartões e listas:** cartão com link sobe 2 px no hover; cartão sem link não se mexe. Listas de linhas com traço de 1 px fechando cada linha. Perguntas frequentes abertas, sem sanfona.
- **Formulários:** campos de 48 px, rótulo 13 px, texto 16 px (no celular também), alvo de toque de 44 px, no máximo seis campos, validação no envio, uma linha dizendo quando vem a resposta. Nunca sucesso falso nem modal.
- Marcador `[entre colchetes]` ou "(exemplo)" esquecido em texto visível é defeito.

## Microinterações

- Só a camada de hover e foco, e trocas que um clique faz. Nada se move sozinho, na carga, por tempo ou por rolagem: sem entrada animada, letreiro, carrossel, contador ou ponto pulsando.
- Tempos: entrada 140 ms, saída 200 ms, clique 90 ms, painel 200 ms. Curva `cubic-bezier(.2,.8,.2,1)`. Sem quique.
- Distâncias: cartão sobe 2 px, botão sobe 1 px no hover e afunda 1 px com escala 0,985 no clique, seta anda 3 px, link desenha o sublinhado da esquerda para a direita.
- Foco: anel de 2 px na cor de destaque. Campo: borda de ação e anel suave de 3 px.
- Hover só com ponteiro fino; tudo que tem hover funciona por toque e teclado. Nada redimensiona ou empurra o vizinho; sem girar, inclinar, brilho.
- Com `prefers-reduced-motion`, tudo para e nada fica escondido. Qualquer coisa ainda se movendo depois de 5 s tem botão de pausa.

## Texto

- Diga o que é e o que faz, em palavras que um estranho entende em cinco segundos. Sem metáfora, poesia ou termo inventado.
- Todo título tem um substantivo que nomeia uma coisa ("Mapas offline", "Livros da biblioteca"). Nunca ordem, pergunta, título com dois-pontos ou frase que só faz sentido depois.
- Botões: verbo e o que a pessoa recebe, 1 a 5 palavras ("Abrir mapas", "Buscar nos livros"). Nunca "Saiba mais", "Explorar", "Clique aqui".
- Poucas ações, cada uma com um só nome, igual em toda tela.
- Números com unidade, dentro da frase.
- **Nada inventado:** nenhum depoimento, número, cliente ou prova falsa.

## Anti-padrões (nunca)

Animação por rolagem, fade-in de entrada, parallax, piscar aleatório; desenho imitando logo real; violeta; um segundo sistema visual; texto em imagem; legenda explicando figura; marcador esquecido; botão fantasma ou com sombra; cabeçalho que muda ao rolar.

## O que é bom gosto, em uma frase

Parece feito para este cliente, por uma empresa séria: diz claramente o que é, mostra a coisa de verdade, usa um sistema só e responde a cada toque, sem enfeite que não serve a ninguém.
