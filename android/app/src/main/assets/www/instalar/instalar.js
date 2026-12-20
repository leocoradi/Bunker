// Instalação guiada: o que guardar no celular (biblioteca, mapas, IA), o resumo com o espaço e o progresso.
// Nada sai daqui sem passar pelo app: ele confere as escolhas de novo antes de baixar.
"use strict";

const { acao, api, tamanho, el } = Lampiao;
const PASSOS = ["inicio", "biblioteca", "mapas", "ia", "resumo"];
const $ = id => document.getElementById(id);

let estado = null;      // /api/estado
let catalogo = null;    // /api/catalogo
let regioes = [];       // /instalar/regioes.json
let atual = 0;
let acompanhando = null;
const esc = { armazenamento: null, biblioteca: new Set(), mapas: { pais: "BR", regiao: null, cidades: [], locais: true }, querMapas: true, ia: "celular", modelo: null };

// ---------- telas ----------

function mostrar(nome) {
  for (const s of document.querySelectorAll(".passo")) s.hidden = s.dataset.passo !== nome;
  const i = PASSOS.indexOf(nome);
  const trilha = $("trilha");
  trilha.hidden = i < 0;
  trilha.replaceChildren(...PASSOS.map((_, j) => { const li = el("li"); if (j <= i) li.dataset.feito = ""; return li; }));
  $("anterior").hidden = i <= 0;
  if (i >= 0) {
    atual = i;
    $("seguinte").textContent = nome === "resumo" ? "Baixar" : "Continuar";
    $("seguinte").disabled = false;
    if (nome === "resumo") montarResumo();
  }
  scrollTo(0, 0);
  document.querySelector(`[data-passo="${nome}"] h2`)?.focus?.();
}

$("seguinte").addEventListener("click", async () => {
  const nome = PASSOS[atual];
  if ($("seguinte").dataset.modo === "inicio") { location.href = "/"; return; }
  if (nome === "resumo") return comecar();
  mostrar(PASSOS[atual + 1]);
});
$("anterior").addEventListener("click", async () => {
  if ($("anterior").dataset.modo === "parar") return parar();
  if ($("anterior").dataset.modo === "repetir") return comecar();
  mostrar(PASSOS[Math.max(0, atual - 1)]);
});

// ---------- 1. onde guardar ----------

function opcao({ tipo, nome, valor, titulo, tamanhoTexto = "", detalhe = "", marcado = false, desativado = false, etiqueta = "" }) {
  const label = el("label", "opcao");
  const input = el("input");
  input.type = tipo;
  input.name = nome;
  input.value = valor;
  input.checked = marcado;
  input.disabled = desativado;
  const t = el("span", "titulo", titulo);
  if (etiqueta) t.append(el("span", "etiqueta", etiqueta));
  label.append(input, t, el("span", "tamanho", tamanhoTexto), el("span", "detalhe", detalhe));
  return label;
}

function montarArmazenamento() {
  const fs = $("armazenamento");
  const lista = estado.armazenamentos ?? [];
  esc.armazenamento ??= estado.armazenamento ?? lista[0]?.id ?? 0;
  fs.replaceChildren(fs.firstElementChild, ...lista.map(a => opcao({
    tipo: "radio", nome: "armazenamento", valor: String(a.id), titulo: a.nome,
    tamanhoTexto: tamanho(a.livre) + " livres", detalhe: `de ${tamanho(a.total)}`,
    marcado: a.id === esc.armazenamento,
  })));
  fs.hidden = lista.length < 2;
  fs.addEventListener("change", e => { esc.armazenamento = Number(e.target.value); });
}

// ---------- 2. biblioteca ----------

function livroInfo(id) { return catalogo?.livros?.find(l => l.id === id); }

function textoTamanho(l) {
  if (!l) return "";
  if (l.disponivel === false) return "indisponível";
  return l.tamanho ? tamanho(l.tamanho) : "";
}

function montarBiblioteca() {
  const livros = catalogo?.livros ?? [];
  const ja = new Set(estado.tem?.biblioteca ?? []);
  const wiki = livros.filter(l => l.grupo === "wikipedia");
  const escolhida = wiki.find(l => esc.biblioteca.has(l.id))?.id ?? "";
  $("wikipedia").replaceChildren($("wikipedia").firstElementChild,
    ...wiki.map(l => opcao({ tipo: "radio", nome: "wikipedia", valor: l.id, titulo: l.nome, tamanhoTexto: textoTamanho(l),
      detalhe: l.descricao, marcado: l.id === escolhida, desativado: l.disponivel === false, etiqueta: ja.has(l.id) ? "já baixado" : "" })),
    opcao({ tipo: "radio", nome: "wikipedia", valor: "", titulo: "Sem Wikipédia", detalhe: "Dá para baixar depois.", marcado: escolhida === "" }));
  $("extras").replaceChildren($("extras").firstElementChild,
    ...livros.filter(l => l.grupo !== "wikipedia").map(l => opcao({ tipo: "checkbox", nome: "extra", valor: l.id, titulo: l.nome,
      tamanhoTexto: textoTamanho(l), detalhe: l.descricao, marcado: esc.biblioteca.has(l.id), desativado: l.disponivel === false,
      etiqueta: ja.has(l.id) ? "já baixado" : "" })));
}

$("wikipedia").addEventListener("change", e => {
  for (const l of catalogo.livros) if (l.grupo === "wikipedia") esc.biblioteca.delete(l.id);
  if (e.target.value) esc.biblioteca.add(e.target.value);
});
$("extras").addEventListener("change", e => {
  if (e.target.checked) esc.biblioteca.add(e.target.value); else esc.biblioteca.delete(e.target.value);
});

// ---------- 3. mapas ----------

const porNome = (a, b) => a.n.localeCompare(b.n, "pt-BR");

function montarPaises() {
  const sel = $("pais");
  sel.replaceChildren(...[...regioes].sort(porNome).map(p => new Option(p.n, p.c)));
  sel.value = esc.mapas.pais;
  montarRegioes();
}

function montarRegioes() {
  const pais = regioes.find(p => p.c === esc.mapas.pais);
  const sel = $("regiao");
  sel.replaceChildren(new Option("Nenhum", ""), ...[...(pais?.r ?? [])].sort(porNome).map(r => new Option(r.n, r.n)));
  sel.value = esc.mapas.regiao ?? "";
  sel.disabled = !pais?.r?.length;
}

function montarCidades() {
  const ul = $("cidades");
  ul.replaceChildren(...esc.mapas.cidades.map((c, i) => {
    const li = el("li");
    const tirar = el("button", "icone-botao");
    tirar.type = "button";
    tirar.setAttribute("aria-label", "Tirar " + c.nome);
    tirar.append(Lampiao.icone("fechar"));
    tirar.addEventListener("click", () => { esc.mapas.cidades.splice(i, 1); montarCidades(); });
    li.append(el("span", "nome", c.nome), tirar);
    return li;
  }));
  const cheio = esc.mapas.cidades.length >= 6;
  $("cidade").disabled = cheio;
  $("busca-cidade").querySelector("button").disabled = cheio;
}

function mostrarQuerMapas() {
  esc.querMapas = document.querySelector('input[name="quer-mapas"]:checked').value === "sim";
  $("escolha-mapas").hidden = !esc.querMapas;
}

$("quer-mapas").addEventListener("change", mostrarQuerMapas);
$("pais").addEventListener("change", e => {
  esc.mapas.pais = e.target.value;
  esc.mapas.regiao = null;
  esc.mapas.cidades = [];
  montarRegioes();
  montarCidades();
  $("resultados").replaceChildren();
});
$("regiao").addEventListener("change", e => { esc.mapas.regiao = e.target.value || null; });
$("locais").addEventListener("change", e => { esc.mapas.locais = e.target.checked; });

$("busca-cidade").addEventListener("submit", async e => {
  e.preventDefault();
  const q = $("cidade").value.trim();
  const status = $("cidade-estado");
  if (q.length < 2) { status.textContent = "Digite pelo menos 2 letras."; return; }
  status.textContent = "Procurando.";
  $("resultados").replaceChildren();
  try {
    const r = await api("cidades?q=" + encodeURIComponent(q) + "&pais=" + encodeURIComponent(esc.mapas.pais));
    const lista = r.cidades ?? [];
    status.textContent = lista.length ? `${lista.length} resultado${lista.length > 1 ? "s" : ""}. Toque na cidade certa.` : "Nenhuma cidade com esse nome neste país.";
    $("resultados").replaceChildren(...lista.map(c => {
      const li = el("li");
      const b = el("button");
      b.type = "button";
      b.append(c.nome, el("span", "detalhe", c.grande ? "Área grande demais para as ruas (mais de 2 graus de lado)" : c.detalhe));
      b.disabled = !!c.grande;
      b.addEventListener("click", () => {
        if (!esc.mapas.cidades.some(x => x.nome === c.nome && String(x.caixa) === String(c.caixa))) esc.mapas.cidades.push({ nome: c.nome, caixa: c.caixa });
        $("resultados").replaceChildren();
        $("cidade").value = "";
        status.textContent = c.nome + " entrou na lista.";
        montarCidades();
      });
      li.append(b);
      return li;
    }));
  } catch (erro) {
    status.textContent = erro.message;
  }
});

// ---------- 4. IA ----------

function montarModelos() {
  const fs = $("modelos");
  const ram = estado.ramGb ?? 0;
  const modelos = catalogo?.modelos ?? [];
  // O maior modelo cabe em 8 GB, mas fica lento; o equilibrado responde melhor no dia a dia.
  const recomendado = [...modelos].reverse().find(m => m.chave !== "melhor" && ram >= m.ramGb)?.chave ?? modelos[0]?.chave;
  esc.modelo ??= estado.tem?.ia ?? recomendado;
  $("ram").textContent = ram ? `Este celular tem ${ram.toLocaleString("pt-BR")} GB de memória.` : "";
  fs.replaceChildren(fs.firstElementChild, $("ram"), ...modelos.map(m => opcao({
    tipo: "radio", nome: "modelo", valor: m.chave, titulo: m.nome,
    tamanhoTexto: tamanho(m.tamanho ?? m.gb * 1024 ** 3), detalhe: m.descricao, marcado: m.chave === esc.modelo,
    etiqueta: m.chave === recomendado ? "recomendado" : estado.tem?.ia === m.chave ? "já baixado" : "",
  })));
  mostrarModelos();
}

function mostrarModelos() {
  esc.ia = document.querySelector('input[name="ia"]:checked')?.value ?? "nenhuma";
  $("modelos").hidden = esc.ia !== "celular";
}
$("tipo-ia").addEventListener("change", mostrarModelos);
$("modelos").addEventListener("change", e => { esc.modelo = e.target.value; });

// ---------- 5. resumo ----------

function escolhas() {
  return {
    biblioteca: [...esc.biblioteca],
    mapas: esc.querMapas ? { pais: esc.mapas.pais, regiao: esc.mapas.regiao, cidades: esc.mapas.cidades, locais: esc.mapas.locais } : null,
    ia: esc.ia,
    modelo: esc.ia === "celular" ? esc.modelo : null,
  };
}

// Tamanho dos mapas: o app lê os índices do mapa-múndi (uns segundos) e o resumo se redesenha com o número.
let medida = { chave: "", bytes: null, erro: false };
function medirMapas(mapas, chave) {
  medida = { chave, bytes: null, erro: false };
  const redesenhar = () => { if (medida.chave === chave && PASSOS[atual] === "resumo") montarResumo(); };
  acao("medir-mapas", { mapas }).then(
    bytes => { if (medida.chave === chave) medida.bytes = bytes; redesenhar(); },
    () => { if (medida.chave === chave) medida.erro = true; redesenhar(); });
}

function montarResumo() {
  const e = escolhas();
  const ja = new Set(estado.tem?.biblioteca ?? []);
  const linhas = [];
  let total = 0;
  let desconhecido = false;
  for (const id of e.biblioteca) {
    const l = livroInfo(id);
    const t = ja.has(id) ? 0 : l?.tamanho;
    if (t == null) desconhecido = true; else total += t;
    linhas.push([l?.nome ?? id, ja.has(id) ? "já baixado" : t ? tamanho(t) : "tamanho no download"]);
  }
  if (e.mapas) {
    const pais = regioes.find(p => p.c === e.mapas.pais);
    const partes = [pais?.n, e.mapas.regiao, ...e.mapas.cidades.map(c => c.nome)].filter(Boolean);
    const chave = JSON.stringify(e.mapas);
    if (medida.chave !== chave) medirMapas(e.mapas, chave);
    if (medida.bytes != null) total += medida.bytes; else desconhecido = true;
    linhas.push(["Mapas: " + partes.join(", "), medida.bytes != null ? tamanho(medida.bytes) : medida.erro ? "tamanho no download" : "medindo…"]);
  }
  if (e.ia === "celular") {
    const m = catalogo?.modelos?.find(x => x.chave === e.modelo);
    const t = estado.tem?.ia === e.modelo ? 0 : (m?.tamanho ?? m?.gb * 1024 ** 3);
    total += t || 0;
    linhas.push(["IA no celular: " + (m?.nome ?? e.modelo).toLowerCase(), t ? tamanho(t) : "já baixado"]);
  } else if (e.ia === "fora") {
    linhas.push(["IA de fora, por MCP", "nada a baixar"]);
  }
  if (!linhas.length) linhas.push(["Nada escolhido", ""]);
  $("resumo").replaceChildren(...linhas.map(([a, b]) => { const li = el("li"); li.append(el("span", "", a), el("span", "valor", b)); return li; }));

  const disco = estado.armazenamentos?.find(a => a.id === esc.armazenamento) ?? estado.armazenamentos?.[0];
  const box = $("espaco");
  box.replaceChildren();
  if (disco) {
    const usado = Math.min(1, total / Math.max(1, disco.livre));
    const medidor = el("div", "medidor");
    const barra = el("span");
    barra.style.width = (usado * 100).toFixed(1) + "%";
    medidor.append(barra);
    medidor.setAttribute("role", "img");
    medidor.setAttribute("aria-label", `${tamanho(total)} de ${tamanho(disco.livre)} livres`);
    const falta = total > disco.livre - 512 * 1024 ** 2;
    box.append(el("p", "rotulo", disco.nome), medidor,
      el("p", falta ? "erro" : "nota", falta
        ? `Não cabe: são ${tamanho(total)} e há ${tamanho(disco.livre)} livres. Tire algum livro ou escolha um modelo menor.`
        : `${tamanho(total)}${desconhecido ? " mais o que ainda não foi medido" : ""}, de ${tamanho(disco.livre)} livres.`));
    $("seguinte").disabled = falta || linhas[0][0] === "Nada escolhido";
  }

  const apagar = [];
  for (const id of ja) if (!e.biblioteca.includes(id)) apagar.push(livroInfo(id)?.nome ?? id);
  if (estado.tem?.mapas && !e.mapas) apagar.push("os mapas");
  if (estado.tem?.ia && (e.ia !== "celular" || e.modelo !== estado.tem.ia)) apagar.push("o modelo de IA atual");
  $("apagar").hidden = !apagar.length;
  $("apagar").replaceChildren(el("p", "", "Vai apagar deste celular: " + apagar.join(", ") + "."));
}

async function comecar() {
  const erro = $("erro-comecar");
  erro.hidden = true;
  $("seguinte").disabled = true;
  try {
    await acao("comecar", { escolhas: escolhas(), armazenamento: esc.armazenamento });
    await acompanhar();
  } catch (e) {
    if (PASSOS[atual] === "resumo") {
      erro.textContent = e.message;
      erro.hidden = false;
      $("seguinte").disabled = false;
    } else {
      $("baixando-resumo").textContent = e.message;
    }
  }
}

async function parar() {
  $("anterior").disabled = true;
  try { await acao("parar"); } catch (e) { $("baixando-resumo").textContent = e.message; }
  $("anterior").disabled = false;
}

// ---------- downloads ----------

const NOMES = { esperando: "Na fila", rodando: "Baixando", pronto: "Pronto", erro: "Erro", cancelado: "Parado", interrompido: "Interrompido" };

function desenharTarefa(t) {
  const passos = t?.passos ?? [];
  $("tarefas").replaceChildren(...passos.map(p => {
    const li = el("li", "tarefa");
    li.dataset.estado = p.estado;
    const cab = el("div", "cabeca-tarefa");
    let situacao = NOMES[p.estado] ?? p.estado;
    if (p.estado === "rodando" && p.total > 0) situacao = `${Math.floor(100 * p.feito / p.total)}%`;
    cab.append(el("span", "nome", p.nome), el("span", "situacao", situacao));
    li.append(cab);
    if (p.estado === "rodando") {
      const barra = el("progress");
      barra.max = 100;
      if (p.total > 0) barra.value = Math.floor(100 * p.feito / p.total);
      barra.setAttribute("aria-label", p.nome);
      li.append(barra);
    }
    const detalhe = p.estado === "erro" ? p.erro : p.estado === "rodando" && p.total > 0
      ? `${tamanho(p.feito)} de ${tamanho(p.total)}${p.detalhe ? " · " + p.detalhe : ""}` : p.detalhe;
    if (detalhe) li.append(el("p", "detalhe", detalhe));
    return li;
  }));
  const rodando = t?.situacao === "baixando";
  const resumos = {
    baixando: "O download continua com a tela apagada ou o app fechado. A notificação mostra o andamento.",
    pronto: "Tudo baixado e conferido.",
    erro: "Alguns itens deram erro. O que foi baixado está conferido; tente de novo os que faltam.",
    cancelado: "Download parado. Rodar de novo continua de onde parou.",
    interrompido: "O download foi interrompido. Rodar de novo continua de onde parou.",
  };
  $("baixando-resumo").textContent = resumos[t?.situacao] ?? "";
  $("t-baixando").textContent = rodando ? "Baixando" : t?.situacao === "pronto" ? "Pronto" : "Downloads";
  const ant = $("anterior");
  ant.hidden = !(rodando || ["erro", "cancelado", "interrompido"].includes(t?.situacao));
  ant.dataset.modo = rodando ? "parar" : "repetir";
  trocarTexto(ant, rodando ? "Parar" : "Tentar de novo");
  const seg = $("seguinte");
  seg.dataset.modo = "inicio";
  seg.disabled = false;
  trocarTexto(seg, rodando ? "Usar o app" : "Ir para o início");
}

function trocarTexto(e, texto) { if (e.textContent !== texto) e.textContent = texto; }

async function acompanhar() {
  // Só troca de tela na primeira vez: redesenhar os botões a cada segundo fazia o "Usar o app" piscar.
  if (document.querySelector('[data-passo="baixando"]').hidden) mostrar("baixando");
  $("voltar-inicio").hidden = false;
  clearTimeout(acompanhando);
  try {
    estado = await api("estado");
    desenharTarefa(estado.tarefa);
    if (estado.tarefa?.situacao === "baixando") acompanhando = setTimeout(acompanhar, document.hidden ? 5000 : 1000);
  } catch (e) {
    $("baixando-resumo").textContent = e.message;
    acompanhando = setTimeout(acompanhar, 3000);
  }
}
document.addEventListener("visibilitychange", () => { if (!document.hidden && PASSOS.indexOf(document.querySelector(".passo:not([hidden])")?.dataset.passo) < 0) acompanhar(); });

// ---------- início ----------

async function iniciar() {
  try {
    [estado, regioes] = await Promise.all([api("estado"), fetch("/instalar/regioes.json").then(r => r.json())]);
  } catch (e) {
    $("t-inicio").textContent = "Não deu para abrir a instalação";
    document.querySelector('[data-passo="inicio"] .lead').textContent = e.message;
    return;
  }
  const params = new URLSearchParams(location.search);
  const anterior = estado.escolhas;
  if (anterior) {
    esc.biblioteca = new Set(anterior.biblioteca ?? []);
    if (anterior.mapas) Object.assign(esc.mapas, anterior.mapas); else esc.querMapas = false;
    esc.ia = anterior.ia ?? esc.ia;
    esc.modelo = anterior.modelo ?? null;
    esc.armazenamento = estado.armazenamento;
  } else {
    esc.biblioteca.add("wikipedia_pt_all_nopic");
    const regiao = (navigator.language.split("-")[1] ?? "").toUpperCase();
    if (regioes.some(p => p.c === regiao)) esc.mapas.pais = regiao;
  }
  $("voltar-inicio").hidden = !anterior && !estado.tarefa;
  document.querySelector(`input[name="quer-mapas"][value="${esc.querMapas ? "sim" : "nao"}"]`).checked = true;
  document.querySelector(`input[name="ia"][value="${esc.ia}"]`).checked = true;
  $("locais").checked = esc.mapas.locais;
  montarArmazenamento();
  montarPaises();
  montarCidades();
  mostrarQuerMapas();
  if (estado.tarefa?.situacao === "baixando" || params.has("progresso")) acompanhar(); else mostrar("inicio");

  // O catálogo consulta a internet (Kiwix e Hugging Face): chega depois, sem travar a tela.
  try {
    catalogo = await api("catalogo");
    $("catalogo-estado").textContent = catalogo.internet ? "" : "Sem internet: os tamanhos aparecem quando o celular se conectar.";
    $("catalogo-estado").hidden = catalogo.internet;
  } catch (e) {
    catalogo = { livros: [], modelos: [] };
    $("catalogo-estado").textContent = e.message;
  }
  montarBiblioteca();
  montarModelos();
  if (PASSOS[atual] === "resumo") montarResumo();
}

iniciar();
