# Referência: ponytail

Resumo de [DietrichGebert/ponytail](https://github.com/DietrichGebert/ponytail), commit `96608e0` (29/10/2026), licença MIT. Fontes lidas: `AGENTS.md`, `skills/ponytail/SKILL.md`, `skills/ponytail-review/SKILL.md` e o `README.md`. Os bots técnicos consultam este arquivo; ninguém reinterpreta o repositório a cada tarefa. Ao atualizar, troque o commit acima.

## A ideia

Um dev sênior preguiçoso: o melhor código é o que não foi escrito. Resolve o problema inteiro com o mínimo de código novo. A regra nunca foi "menos tokens": escreva só o que a tarefa precisa e **nunca corte validação, tratamento de erro, segurança ou acessibilidade**. O código fica pequeno porque é necessário, não porque foi espremido.

## Antes de escrever (arquitetura e fluxo de trabalho)

- Leia a tarefa e o código que ela toca. Siga o fluxo real: por onde o dado entra, o que é guardado, o que sai.
- Liste todo lugar que a mudança precisa alcançar: chamadores, testes, fixtures, configuração, exports. Isso é escopo; recurso extra não é.
- Veja o que a mudança pode quebrar para quem usa: dado destruído ou exposto, chamador que para de funcionar.
- Preguiça na solução, nunca na leitura.

## A escada da menor mudança completa

Pare no primeiro degrau que resolve por inteiro:

1. **Precisa existir?** Pule recurso, opção e flexibilidade que ninguém pediu, e diga numa linha o que pulou. Pedido vago ganha a menor versão que faz o trabalho principal.
2. **Já existe no repositório** (função, componente, serviço, padrão)? Use do jeito que o código vizinho usa.
3. **Biblioteca padrão ou recurso da plataforma?** Use, a não ser que o projeto tenha o seu. Componente da casa vence widget nativo.
4. **Dependência já instalada?** Use. Nunca adicione dependência por poucas linhas.
5. **Cabe em uma linha que se entende de relance?** Uma linha.
6. Senão, o mínimo de código que funciona.

## Padrões de código e convenções

- Nada de abstração, wrapper, conversão de tipo, opção, config, boilerplate ou código "para depois" que ninguém pediu. Mantenha os valores na forma que a plataforma já entrega.
- Apagar vence acrescentar. Mantenha a estrutura que o código já tem: camadas, interfaces, convenções.
- O menor diff que funciona vence, depois de saber tudo o que ele precisa tocar. Uma linha que precisa ser decifrada não é curta.
- Comentário só para o porquê que o código não mostra, em uma linha.
- Entre opções do mesmo tamanho, a que acerta nos casos de borda.
- Atalho com limite conhecido leva o comentário `shortcut: <o limite>, <quando melhorar>`.

## Correção de bugs

- Antes de editar, ache (grep) todos os chamadores da função tocada e corrija a causa raiz uma vez, no código compartilhado.
- Código movido ou mesclado mantém sua validação e seu tratamento de erro.

## Testes

- Lógica nova não trivial (um if, um laço, um parser, dinheiro, segurança, um script ou app novo) deixa **um teste pequeno** ou uma autoverificação com `assert`. Mudança trivial não precisa.
- Um bom teste que falha quando quebra, não cobertura.
- Preguiça sem verificação é trabalho inacabado.

## Tratamento de erros e o que nunca se corta

Validação na fronteira de confiança, tratamento de erro que evita perda de dados, segurança, acessibilidade, a calibração que o hardware real precisa e tudo o que o usuário pediu.

## Toda resposta termina com

Uma ou duas linhas: o que foi pulado ou não verificado, e o risco que o usuário precisa saber.

## Níveis

| Nível | Comportamento |
|---|---|
| lite | Faz o que foi pedido e cita a opção menor numa linha. |
| full | As regras acima. Padrão do Lampião. |
| ultra | Também questiona o pedido antes de construir. |

## Revisão (ponytail-review)

Revise como o dev que vai ser acordado quando quebrar. Ordem de importância: **correto, seguro, aguenta a carga, testado, rápido, enxuto**.

1. **Entender:** ler o diff e o código que ele toca (chamadores, funções chamadas, testes, README). Mudou assinatura, retorno ou comportamento: grep em todo chamador. Descobrir a carga esperada e dizer qual foi assumida. No Lampião: uma casa, poucos usuários na rede local, uma máquina.
2. **Procurar:** bug (borda: vazio, zero, último item, arredondamento, fuso), risco (injeção, aleatoriedade fraca, segredo, entrada sem checagem, erro engolido, escrita fora de ordem, sem transação), escala (corrida checar-depois-gravar, lista que só cresce, consulta por item, O(n²)), teste faltando em lógica arriscada, lentidão grande, código que não devia existir (apagar, reusar com o caminho, stdlib, yagni, mesclar cópias, separar função que faz trabalhos diferentes).
3. **Checar antes de reportar:** todo achado tem um caso concreto ("esta entrada leva a este resultado errado"); sem caso, sem achado. Um `shortcut:` com limite declarado é decisão, não achado. Propor a menor correção, de preferência a que apaga código. Sem gosto pessoal, sem "considere".
4. **Saída:** começa com `O que esta mudança faz:` (2 a 3 frases). Achados numerados em **Precisa corrigir**, **Deveria corrigir**, **Seria bom**, cada um com arquivo e linha e quatro partes: o que é, problema, correção, se pularmos. Fecha com `Veredito: pode subir.` ou `Veredito: corrigir 1 e 3 antes.`, `Enxuto: -N linhas possíveis.` quando houver, e `Não verificado:` quando couber. A revisão lista achados e não muda código.

## Como o Lampião aplica

O `AGENTS.md` da raiz já traz a regra (minimalismo, stdlib, nativo, nada de Docker, nunca cortar validação). Este resumo detalha a escada e a revisão para quem contribui. Quando o ponytail e as regras do projeto divergirem, as regras do projeto vencem.
