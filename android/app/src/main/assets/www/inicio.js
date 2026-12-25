// Início do app: as partes baixadas (biblioteca, mapas, IA) e o andamento dos downloads.
"use strict";

const { api, tamanho, icone, el } = Lampiao;

function parte({ nome, descricao, icone: ic, endereco, ativa }) {
  const li = el("li", "parte");
  if (!ativa) li.setAttribute("aria-disabled", "true");
  const a = el("a");
  a.href = ativa ? endereco : "/instalar/";
  a.append(icone(ic), el("span", "nome", nome), icone("seta", "icone pequeno seta"), el("span", "descricao", descricao));
  if (!ativa) a.removeAttribute("href");
  li.append(a);
  return li;
}

// Assuntos de crise: com a IA no celular, a pergunta pronta; sem ela, a busca na biblioteca pelo título.
const TEMAS = [
  { nome: "Água", icone: "agua", detalhe: "Deixar a água segura para beber", pergunta: "Como deixar a água segura para beber?", busca: "Água potável" },
  { nome: "Saúde e primeiros socorros", icone: "saude", detalhe: "Ferimentos, febre e remédios", pergunta: "Como fazer os primeiros socorros num corte profundo?", busca: "Primeiros socorros" },
  { nome: "Onde ir", icone: "mapas", detalhe: "Farmácias, hospitais e material de construção no mapa", mapa: "/mapas/?locais=farmacia,hospital,construcao" },
  { nome: "Luz e energia", icone: "energia", detalhe: "Iluminação, baterias e placas solares", pergunta: "Como ter luz e carregar o celular sem energia da rua?", busca: "Energia solar" },
  { nome: "Comida", icone: "comida", detalhe: "Guardar e conservar alimentos", pergunta: "Como conservar alimentos sem geladeira?", busca: "Conservação de alimentos" },
  { nome: "Comunicação", icone: "radio", detalhe: "Falar com a família sem celular nem internet", pergunta: "Como me comunicar por rádio sem internet nem celular?", busca: "Radioamadorismo" },
  { nome: "Consertos e casa", icone: "ferramenta", detalhe: "Encanamento, parte elétrica e reparos", pergunta: "Como consertar um vazamento num cano de água?", busca: "Instalação elétrica" },
];

function temas(livros, areas, comIA) {
  const itens = [];
  for (const t of TEMAS) {
    let href = null;
    if (t.mapa) href = areas ? t.mapa : null;
    else if (comIA) href = "/ia/?pergunta=" + encodeURIComponent(t.pergunta);
    else if (livros) href = "/biblioteca/?q=" + encodeURIComponent(t.busca);
    if (!href) continue;
    const li = el("li");
    const a = el("a", "linha");
    a.href = href;
    const texto = el("span", "texto");
    texto.append(el("span", "titulo", t.nome), el("span", "detalhe", t.detalhe));
    a.append(icone(t.icone), texto, icone("seta", "icone pequeno"));
    li.append(a);
    itens.push(li);
  }
  document.getElementById("temas").replaceChildren(...itens);
  document.getElementById("comece").hidden = itens.length === 0;
}

async function montar() {
  let e;
  try {
    e = await api("estado");
  } catch (erro) {
    document.getElementById("partes").replaceChildren(el("li", "aviso", erro.message));
    return;
  }
  const livros = e.livros ?? [];
  const areas = e.areas ?? [];
  // Primeira vez (nada escolhido nem baixado): direto para a instalação.
  if (!e.escolhas && !e.tarefa && !livros.length && !areas.length) { location.replace("/instalar/"); return; }
  const ia = e.escolhas?.ia;
  const lista = [
    parte({ nome: "Biblioteca", icone: "biblioteca", endereco: "/biblioteca/", ativa: livros.length > 0,
      descricao: livros.length ? livros.map(l => l.titulo).join(", ") : "Nenhum livro baixado ainda." }),
    parte({ nome: "Mapas", icone: "mapas", endereco: "/mapas/", ativa: areas.length > 0,
      descricao: areas.length ? areas.join(", ") : "Nenhum mapa baixado ainda." }),
  ];
  if (ia === "celular") {
    lista.push(parte({ nome: "Perguntar à IA", icone: "ia", endereco: "/ia/", ativa: !!e.tem?.ia,
      descricao: e.tem?.ia ? "Responde com os artigos da biblioteca, sem internet." : "O modelo ainda não foi baixado." }));
  } else if (ia === "fora") {
    lista.push(parte({ nome: "IA de fora", icone: "globo", endereco: "/ia/fora.html", ativa: true,
      descricao: "Uma IA na internet consulta a biblioteca e os mapas deste celular." }));
  }
  document.getElementById("partes").replaceChildren(...lista);
  temas(livros.length > 0, areas.length > 0, ia === "celular" && !!e.tem?.ia);
  document.getElementById("versao-nova").hidden = e.atualizacao?.situacao !== "disponivel";

  const t = e.tarefa;
  const faixa = document.getElementById("baixando");
  if (t && t.situacao !== "pronto") {
    const prontos = t.passos.filter(p => p.estado === "pronto").length;
    const texto = t.situacao === "baixando" ? `Baixando: ${prontos} de ${t.passos.length} prontos.` : "Alguns downloads não terminaram.";
    const a = el("a", "", "Ver downloads");
    a.href = "/instalar/?progresso";
    const p = el("p", "", texto + " ");
    p.append(a);
    faixa.replaceChildren(p);
    faixa.hidden = false;
    if (t.situacao === "baixando") setTimeout(montar, 3000);
  } else {
    faixa.hidden = true;
  }
  const disco = e.armazenamentos?.find(a => a.id === e.armazenamento);
  document.getElementById("espaco").textContent = disco ? `${disco.nome}: ${tamanho(disco.livre)} livres de ${tamanho(disco.total)}.` : "";
}

montar();
document.addEventListener("visibilitychange", () => { if (!document.hidden) montar(); });
