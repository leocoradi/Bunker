// Monta a lista a partir de servicos.json e confere se cada serviço responde.
// Cartões com "servico" ganham um interruptor; ele só funciona no PC do Lampião (/controle/pode).
// Os serviços abrem em outra aba: a maioria não tem caminho de volta, e o painel fica aberto nesta.
"use strict";

const lista = document.getElementById("servicos");
const resumo = document.getElementById("resumo");
const faixa = document.getElementById("aviso");
const unidade = /^lampiao-[a-z0-9-]+\.service$/;
const nomeIcone = /^[a-z-]+$/;
const SVG = "http://www.w3.org/2000/svg";
let cartoes = [];
let podeControlar = false;
let foraDoAr = false;

function icone(nome, classe = "icone") {
  const svg = document.createElementNS(SVG, "svg");
  svg.setAttribute("class", classe);
  svg.setAttribute("aria-hidden", "true");
  const use = document.createElementNS(SVG, "use");
  use.setAttribute("href", "/icones.svg#" + nome);
  svg.append(use);
  return svg;
}

function texto(classe, conteudo) {
  const span = document.createElement("span");
  span.className = classe;
  span.textContent = conteudo;
  return span;
}

function aviso(texto) {
  const li = document.createElement("li");
  li.className = "aviso";
  li.textContent = texto;
  lista.replaceChildren(li);
}

function cartao(s) {
  const li = document.createElement("li");
  li.className = "servico";
  li.dataset.estado = "conferindo";
  const a = document.createElement("a");
  a.href = s.endereco;
  a.target = "_blank";
  a.rel = "noopener";
  const estado = texto("estado", "Conferindo");
  const abrir = texto("abrir", "Abrir");
  abrir.append(icone("outra-aba", "icone pequeno"), texto("so-leitor", " (abre em outra aba)"));
  const base = texto("base", "");
  base.append(estado, abrir);
  a.append(icone(s.icone ?? "biblioteca", "icone servico-icone"), texto("nome", s.nome), texto("descricao", s.descricao), base);
  li.append(a);
  let chave = null;
  if (s.servico) {
    li.classList.add("com-chave");
    chave = document.createElement("button");
    chave.type = "button";
    chave.className = "chave";
    chave.setAttribute("role", "switch");
    chave.setAttribute("aria-checked", "false");
    chave.setAttribute("aria-label", "Ligar e desligar " + s.nome);
    chave.disabled = true;
    li.append(chave);
  }
  return { s, li, estado, chave };
}

async function responde(s) {
  try {
    const r = await fetch(s.checagem ?? s.endereco, { cache: "no-store", signal: AbortSignal.timeout(5000) });
    return r.ok;
  } catch { return false; /* fora do ar ou sem resposta */ }
}

const nomes = { funcionando: "Funcionando", ligando: "Ligando", semresposta: "Ligado, sem resposta", parado: "Parado", desligado: "Desligado" };
// A 1ª subida do Qwen4 leva até 5–7 min; passado este limite, "Ligando" vira "Ligado, sem resposta".
const LIMITE_LIGANDO = 10 * 60 * 1000;

function mostrar(c, estado) {
  c.li.dataset.estado = estado;
  if (c.estado.textContent !== nomes[estado]) c.estado.textContent = nomes[estado]; // aria-live: só fala quando muda
  if (!c.chave) return;
  const marcado = String(estado !== "parado" && estado !== "desligado");
  if (c.chave.getAttribute("aria-checked") !== marcado) c.chave.setAttribute("aria-checked", marcado);
  if (estado === "ligando") {
    c.chave.setAttribute("aria-disabled", "true");
    c.chave.title = "Ainda ligando";
  } else {
    c.chave.removeAttribute("aria-disabled");
    if (c.chave.title === "Ainda ligando") c.chave.removeAttribute("title");
  }
}

// A unidade já subiu (activating/active) mas a checagem ainda não responde: está ligando, não parada.
async function subindo(unidade) {
  try {
    const r = await fetch("/controle/estado?servico=" + encodeURIComponent(unidade), { cache: "no-store", signal: AbortSignal.timeout(5000) });
    return /^(activating|active)\b/.test(await r.text());
  } catch { return false; /* sem o gancho (ou fora do PC): fica Parado */ }
}

async function situacao(c) {
  if (await responde(c.s)) { c.desde = null; return "funcionando"; }
  if (!c.chave || !(await subindo(c.s.servico))) { c.desde = null; return "parado"; }
  c.desde ??= Date.now();
  return Date.now() - c.desde > LIMITE_LIGANDO ? "semresposta" : "ligando";
}

const espera = ms => new Promise(ok => setTimeout(ok, ms));

// Reconfere sozinho até responder, cair ou estourar o limite; durante um clique no interruptor, espera.
async function religar(c) {
  c.religando = true;
  let e = "ligando";
  while (e === "ligando") {
    await espera(3000);
    if (c.ocupado) continue;
    if (foraDoAr) break;
    e = await situacao(c);
    if (!foraDoAr) mostrar(c, e);
    resumir();
  }
  c.religando = false;
}

// Confere uma vez e devolve (o interruptor ativa já); se ainda está ligando, a reconferência segue em segundo plano.
async function conferir(c) {
  const e = await situacao(c);
  if (foraDoAr) return; // o Lampião caiu enquanto conferia: vale o "Desligado"
  mostrar(c, e);
  if (e === "ligando" && !c.religando) religar(c);
}

async function alternar(c, cartoes) {
  if (c.li.dataset.estado === "ligando") return; // ainda subindo: não inverte o pedido
  const ligar = c.chave.getAttribute("aria-checked") !== "true";
  const juntos = cartoes.filter(o => o.s.servico === c.s.servico);
  for (const o of juntos) {
    o.ocupado = true;
    o.chave.disabled = true;
    o.li.dataset.estado = ligar ? "ligando" : "conferindo";
    o.estado.textContent = ligar ? "Ligando" : "Desligando";
  }
  let feito = false;
  try {
    const r = await fetch("/controle/" + (ligar ? "ligar" : "desligar") + "?servico=" + encodeURIComponent(c.s.servico),
      { method: "POST", cache: "no-store", signal: AbortSignal.timeout(30000) });
    feito = r.ok;
  } catch { /* sem resposta */ }
  // O serviço leva alguns segundos para abrir a porta: confere até 20 s.
  for (let i = 0; feito && i < 20 && (await responde(c.s)) !== ligar; i++) await espera(1000);
  for (const o of juntos) o.ocupado = false;
  await Promise.all(juntos.map(conferir));
  if (!feito) for (const o of juntos) o.estado.textContent += ". Não deu para " + (ligar ? "ligar" : "desligar");
  for (const o of juntos) o.chave.disabled = foraDoAr;
  // Um serviço pode puxar outro (o chat liga a IA): os outros cartões se reconferem já, sem esperar 15 s.
  if (ligar && feito) await Promise.all(cartoes.filter(o => !juntos.includes(o) && !o.ocupado && !o.religando).map(conferir));
  resumir();
}


function resumir() {
  let t;
  if (foraDoAr) t = "Nenhum serviço funcionando.";
  else if (cartoes.some(c => c.li.dataset.estado === "conferindo")) t = "Conferindo os serviços.";
  else {
    const n = cartoes.filter(c => c.li.dataset.estado === "funcionando").length;
    t = n === cartoes.length ? "Todos os " + n + " serviços funcionando." : n + " de " + cartoes.length + " serviços funcionando.";
  }
  if (resumo.textContent !== t) resumo.textContent = t; // role=status: só fala quando muda
}

function avisar(t) {
  faixa.hidden = !t;
  if (faixa.textContent !== t) faixa.textContent = t;
}

// Qualquer resposta do Caddy (até 403/404) quer dizer que o Lampião está no ar; erro de rede, que caiu.
async function noAr() {
  try { await fetch("/servicos.json", { method: "HEAD", cache: "no-store", signal: AbortSignal.timeout(3000) }); return true; }
  catch { return false; }
}

// Sem o Caddy nenhum cartão pode estar funcionando: todos viram "Desligado", sem esperar a checagem de cada um.
function marcarForaDoAr() {
  foraDoAr = true;
  for (const c of cartoes) {
    mostrar(c, "desligado");
    if (c.chave) c.chave.disabled = true;
  }
  for (const id of ["ligar-tudo", "desligar-tudo"]) document.getElementById(id).hidden = true;
  avisar("Lampião desligado. Para ligar de novo, clique no ícone do Lampião no PC.");
  resumir();
}

function marcarNoAr() {
  if (!foraDoAr) return;
  foraDoAr = false;
  for (const c of cartoes) if (c.chave) c.chave.disabled = !podeControlar;
  for (const id of ["ligar-tudo", "desligar-tudo"]) {
    const botao = document.getElementById(id);
    botao.hidden = !podeControlar;
    botao.disabled = false;
  }
  avisar("");
}

// Reconfere tudo de tempos em tempos e ao voltar para a aba: o painel acompanha o que mudou por fora
// (outro aparelho, o menu do ícone, o Lampião desligado). Cartão no meio de um clique ou subindo segue o próprio ritmo.
const INTERVALO = 15000;
let reconferindo = false;
async function reconferir() {
  if (document.hidden || reconferindo || cartoes.length === 0) return;
  reconferindo = true;
  try {
    if (!(await noAr())) { marcarForaDoAr(); return; }
    marcarNoAr();
    await Promise.all(cartoes.filter(c => !c.ocupado && !c.religando).map(conferir));
    resumir();
  } finally { reconferindo = false; }
}

async function montar() {
  let servicos;
  try {
    const r = await fetch("/servicos.json", { cache: "no-store" });
    if (!r.ok) throw new Error(r.status);
    servicos = await r.json();
    if (!Array.isArray(servicos)) throw new Error("formato");
  } catch {
    aviso("Não deu para ler a lista de serviços. Recarregue a página.");
    resumo.textContent = "";
    return;
  }
  const validos = servicos.filter(s =>
    s && typeof s.nome === "string" && typeof s.descricao === "string" &&
    typeof s.endereco === "string" &&
    (s.icone === undefined || typeof s.icone === "string" && nomeIcone.test(s.icone)) &&
    (s.servico === undefined || typeof s.servico === "string" && unidade.test(s.servico)) &&
    // Endereço de outra origem (app com nome próprio) exige checagem na mesma origem: a CSP só deixa conferir aqui.
    (s.endereco.startsWith("/") ? s.checagem === undefined || typeof s.checagem === "string" && s.checagem.startsWith("/")
      : s.endereco.startsWith("https://") && typeof s.checagem === "string" && s.checagem.startsWith("/")));
  if (validos.length === 0) {
    aviso("Nenhum serviço instalado ainda. O manual do Lampião mostra como baixar a biblioteca, os mapas e os outros apps.");
    resumo.textContent = "";
    return;
  }
  cartoes = validos.map(cartao);
  lista.replaceChildren(...cartoes.map(c => c.li));
  resumir();
  // Pergunta ao mesmo tempo que confere os cartões: cada interruptor ativa assim que o seu cartão responde.
  // Guarda o código da resposta (0 = sem resposta) para dizer na tela por que não há botões.
  const resposta = fetch("/controle/pode", { cache: "no-store" }).then(r => r.status, () => 0);
  const pode = resposta.then(s => s >= 200 && s < 300);
  resposta.then(s => {
    podeControlar = s >= 200 && s < 300;
    // A manutenção também é só do PC (mesma regra do Caddy): o link aparece junto com os botões.
    if (podeControlar) { botaoLigarTudo(); botaoDesligar(); document.getElementById("manutencao").hidden = false; }
    else explicarSemControle(s);
  });
  await Promise.all(cartoes.map(async c => {
    await conferir(c);
    resumir();
    if (!c.chave) return;
    if (await pode) {
      c.chave.disabled = foraDoAr;
      c.chave.addEventListener("click", () => alternar(c, cartoes.filter(o => o.chave)));
    } else {
      c.chave.title = "Liga e desliga só no PC do Lampião.";
    }
  }));
  setInterval(reconferir, INTERVALO);
  document.addEventListener("visibilitychange", reconferir);
}

// O desligar leva junto o Caddy e o próprio webhook, que às vezes morre antes de responder (502 ou conexão cortada).
// Por isso quem confirma é o Lampião parar de responder: até 10 s.
async function parou() {
  for (let i = 0; i < 10; i++) {
    if (!(await noAr())) return true;
    await espera(1000);
  }
  return false;
}

// Sem botões: diz por quê, para não parecer que faltam. 403 = outro aparelho (celular, outro PC), de propósito.
function explicarSemControle(status) {
  const p = document.getElementById("sem-controle");
  p.textContent = status === 403
    ? "Ligar e desligar só no PC do Lampião. Neste aparelho o painel só mostra o que está ligado."
    : "Não deu para saber se este é o PC do Lampião (controle sem resposta, código " + status + "). Os botões ficam escondidos.";
  p.hidden = false;
}

// Liga kiwix, chat, 5eTools, Mangá e IA de uma vez (a base já está de pé, senão esta página não abria).
function botaoLigarTudo() {
  const botao = document.getElementById("ligar-tudo");
  botao.hidden = foraDoAr;
  botao.addEventListener("click", async () => {
    botao.disabled = true;
    avisar("Ligando tudo.");
    try {
      const r = await fetch("/controle/ligar-tudo", { method: "POST", cache: "no-store", signal: AbortSignal.timeout(10000) });
      if (!r.ok) throw new Error(r.status);
      avisar("Tudo mandado ligar. A IA leva alguns minutos: o cartão dela mostra Ligando até responder.");
      // Os que estão subindo aparecem como Ligando e se reconferem sozinhos (religar).
      await espera(1500);
      await Promise.all(cartoes.filter(c => !c.ocupado && !c.religando).map(conferir));
      resumir();
    } catch {
      if (!foraDoAr) avisar("Não deu para ligar tudo. Tente de novo.");
    }
    botao.disabled = false;
  });
}

// Desliga o Lampião inteiro (serviços, IA e Caddy). Para ligar de novo, o ícone do Lampião no PC.
function botaoDesligar() {
  const botao = document.getElementById("desligar-tudo");
  botao.hidden = foraDoAr;
  botao.addEventListener("click", async () => {
    botao.disabled = true;
    avisar("Desligando o Lampião.");
    let ok = false;
    try {
      ok = (await fetch("/controle/desligar-tudo", { method: "POST", cache: "no-store", signal: AbortSignal.timeout(10000) })).ok;
    } catch { /* resposta perdida: confere abaixo */ }
    if (await parou()) {
      marcarForaDoAr();
    } else if (ok) {
      // Pedido aceito, mas o Caddy ainda responde: a reconferência marca "Desligado" quando ele cair.
      avisar("O Lampião ainda está desligando. O painel atualiza sozinho.");
    } else {
      avisar("Não deu para desligar. Tente de novo.");
      botao.disabled = false;
    }
  });
}

montar();
