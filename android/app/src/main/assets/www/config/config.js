// Configurações: espaço usado, atalhos para mudar o conteúdo e a IA, tema e atualizações do app.
"use strict";

const { acao, api, tamanho, el } = Lampiao;
const $ = id => document.getElementById(id);

const NOMES_IA = { celular: "IA no celular", fora: "IA de fora, por MCP", nenhuma: "Sem IA" };

function linha(titulo, detalhe, endereco) {
  const li = el("li");
  const l = el(endereco ? "a" : "div", "linha");
  if (endereco) l.href = endereco;
  const t = el("span", "texto");
  t.append(el("span", "titulo", titulo), el("span", "detalhe", detalhe));
  l.append(t);
  li.append(l);
  return li;
}

function montarConteudo(e) {
  const u = e.usado ?? {};
  const livros = e.livros ?? [];
  const lista = [
    linha("Biblioteca", livros.length ? `${tamanho(u.biblioteca)} · ${livros.map(l => `${l.titulo} (${tamanho(l.tamanho)})`).join(", ")}` : "Nenhum livro baixado."),
    linha("Mapas", (e.areas ?? []).length ? `${tamanho(u.mapas)} · ${e.areas.join(", ")}` : "Nenhum mapa baixado."),
    linha("IA no celular", e.tem?.ia ? tamanho(u.ia) : "Nenhum modelo baixado."),
  ];
  $("usado").replaceChildren(...lista);

  const disco = e.armazenamentos?.find(a => a.id === e.armazenamento);
  const total = (u.biblioteca ?? 0) + (u.mapas ?? 0) + (u.ia ?? 0);
  if (disco) {
    $("disco").textContent = `${disco.nome}: o Lampião usa ${total ? tamanho(total) : "0 MB"}; há ${tamanho(disco.livre)} livres de ${tamanho(disco.total)}.`;
    const m = el("div", "medidor");
    const ocupado = el("span");
    ocupado.style.width = (100 * (disco.total - disco.livre) / Math.max(1, disco.total)).toFixed(1) + "%";
    m.append(ocupado);
    m.setAttribute("role", "img");
    m.setAttribute("aria-label", `${tamanho(disco.total - disco.livre)} ocupados de ${tamanho(disco.total)}`);
    $("medidor").replaceChildren(m);
  }

  const ia = e.escolhas?.ia ?? "nenhuma";
  const itens = [linha(NOMES_IA[ia] ?? ia, ia === "celular" ? "Modelo e tipo de IA mudam na instalação." : "Para trocar, abra a instalação.", "/instalar/")];
  if (ia === "fora") itens.push(linha("Ligar e configurar a IA de fora", "Código de acesso e configuração para o Claude e outros.", "/ia/fora.html"));
  $("ia").replaceChildren(...itens);
}

function montarTema(atual) {
  const fs = $("tema");
  const opcoes = [["auto", "Igual ao celular", "Claro de dia, escuro à noite, como o sistema."], ["claro", "Claro", ""], ["escuro", "Escuro", "Gasta menos bateria em tela OLED."]];
  fs.replaceChildren(fs.firstElementChild, ...opcoes.map(([valor, titulo, detalhe]) => {
    const label = el("label", "opcao");
    const input = el("input");
    input.type = "radio";
    input.name = "tema";
    input.value = valor;
    input.checked = valor === atual;
    label.append(input, el("span", "titulo", titulo), el("span", "tamanho", ""), el("span", "detalhe", detalhe));
    return label;
  }));
}

function montarAtualizacao(c) {
  $("versao").textContent = `Versão instalada: ${c.versao} (${c.codigo}).`;
  const a = c.atualizacao ?? {};
  const box = $("atualizacao");
  const textos = {
    procurando: "Procurando versão nova.",
    "sem-versao": "Ainda não há versão publicada para o app baixar sozinho. Por enquanto, versão nova só instalando o APK à mão.",
    "em-dia": "Este é o Lampião mais novo.",
    baixando: `Baixando a versão nova: ${tamanho(a.feito)} de ${tamanho(a.total)}.`,
    instalando: "Instalando. O Android pode pedir confirmação; o app fecha e abre na versão nova.",
    permissao: "Permita “Instalar apps desconhecidos” para o Lampião e toque em Atualizar de novo.",
    erro: a.erro,
  };
  if (a.situacao === "disponivel") {
    const b = el("button", "principal", "Atualizar");
    b.type = "button";
    b.addEventListener("click", () => executar("atualizar-instalar"));
    const p = el("p", "", `${a.nome} disponível (${tamanho(a.tamanho)}).`);
    box.replaceChildren(p, ...(a.notas ? [el("p", "nota", a.notas)] : []), b);
  } else if (textos[a.situacao]) {
    box.replaceChildren(el("p", a.situacao === "erro" ? "erro" : "", textos[a.situacao]));
  } else {
    box.replaceChildren();
  }
  box.hidden = !box.childElementCount;
  $("procurar").disabled = ["procurando", "baixando", "instalando"].includes(a.situacao);
  if (["procurando", "baixando"].includes(a.situacao)) setTimeout(atualizarTela, 1000);
}

async function atualizarTela() {
  try {
    montarAtualizacao(await acao("configuracoes"));
  } catch (erro) {
    $("atualizacao").replaceChildren(el("p", "erro", erro.message));
    $("atualizacao").hidden = false;
  }
}

async function executar(nome) {
  const pedido = acao(nome);
  setTimeout(atualizarTela, 300); // mostra "procurando"/"baixando" enquanto a ação roda
  try {
    const estado = await pedido;
    const c = await acao("configuracoes");
    if (estado?.situacao === "permissao") c.atualizacao = estado;
    montarAtualizacao(c);
  } catch (erro) {
    $("atualizacao").replaceChildren(el("p", "erro", erro.message));
    $("atualizacao").hidden = false;
  }
}

async function montar() {
  try {
    const [e, c] = await Promise.all([api("estado"), acao("configuracoes")]);
    montarConteudo(e);
    montarTema(c.tema);
    $("sozinho").checked = c.atualizarSozinho;
    montarAtualizacao(c);
  } catch (erro) {
    $("disco").textContent = erro.message;
  }
}

$("tema").addEventListener("change", ev => { acao("tema", { tema: ev.target.value }); });
$("sozinho").addEventListener("change", ev => { acao("atualizar-sozinho", { ligado: ev.target.checked }); });
$("procurar").addEventListener("click", () => executar("atualizar-procurar"));
montar();
