// Monta a lista a partir de servicos.json e confere se cada serviço responde.
// Cartões com "servico" ganham um interruptor; ele só funciona no PC do Lampião (/controle/pode).
"use strict";

const lista = document.getElementById("servicos");
const unidade = /^lampiao-[a-z0-9-]+\.service$/;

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
  const nome = document.createElement("span");
  nome.className = "nome";
  nome.textContent = s.nome;
  const estado = document.createElement("span");
  estado.className = "estado";
  estado.textContent = "Conferindo";
  const descricao = document.createElement("span");
  descricao.className = "descricao";
  descricao.textContent = s.descricao;
  a.append(nome, estado, descricao);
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

const nomes = { funcionando: "Funcionando", ligando: "Ligando", semresposta: "Ligado, sem resposta", parado: "Parado" };
// A 1ª subida do Qwen4 leva até 5–7 min; passado este limite, "Ligando" vira "Ligado, sem resposta".
const LIMITE_LIGANDO = 10 * 60 * 1000;

function mostrar(c, estado) {
  c.li.dataset.estado = estado;
  if (c.estado.textContent !== nomes[estado]) c.estado.textContent = nomes[estado]; // aria-live: só fala quando muda
  if (!c.chave) return;
  const marcado = String(estado !== "parado");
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
    e = await situacao(c);
    mostrar(c, e);
  }
  c.religando = false;
}

// Confere uma vez e devolve (o interruptor ativa já); se ainda está ligando, a reconferência segue em segundo plano.
async function conferir(c) {
  const e = await situacao(c);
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
  for (const o of juntos) o.chave.disabled = false;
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
    return;
  }
  const validos = servicos.filter(s =>
    s && typeof s.nome === "string" && typeof s.descricao === "string" &&
    typeof s.endereco === "string" &&
    (s.servico === undefined || typeof s.servico === "string" && unidade.test(s.servico)) &&
    // Endereço de outra origem (app com nome próprio) exige checagem na mesma origem: a CSP só deixa conferir aqui.
    (s.endereco.startsWith("/") ? s.checagem === undefined || typeof s.checagem === "string" && s.checagem.startsWith("/")
      : s.endereco.startsWith("https://") && typeof s.checagem === "string" && s.checagem.startsWith("/")));
  if (validos.length === 0) {
    aviso("Nenhum serviço cadastrado ainda.");
    return;
  }
  const cartoes = validos.map(cartao);
  lista.replaceChildren(...cartoes.map(c => c.li));
  // Pergunta ao mesmo tempo que confere os cartões: cada interruptor ativa assim que o seu cartão responde.
  // Guarda o código da resposta (0 = sem resposta) para explicar na tela por que não há botão.
  const resposta = fetch("/controle/pode", { cache: "no-store" }).then(r => r.status, () => 0);
  const pode = resposta.then(s => s >= 200 && s < 300);
  pode.then(ok => { if (ok) botoesGerais(cartoes); });
  resposta.then(s => { if (s < 200 || s >= 300) explicarSemBotao(s); });
  await Promise.all(cartoes.map(async c => {
    await conferir(c);
    if (!c.chave) return;
    if (await pode) {
      c.chave.disabled = false;
      c.chave.addEventListener("click", () => alternar(c, cartoes.filter(o => o.chave)));
    } else {
      c.chave.title = "Liga e desliga só no PC do Lampião.";
    }
  }));
}

// Sem botões: diz por quê, para não parecer que faltam. 403 = outro aparelho (celular, outro PC), de propósito.
function explicarSemBotao(status) {
  document.getElementById("desligar-aviso").textContent = status === 403
    ? "Ligar e desligar só no PC do Lampião. Neste aparelho a página só mostra o que está ligado."
    : "Não deu para saber se este é o PC do Lampião (controle sem resposta, código " + status + "). Os botões ficam escondidos.";
}

// Ligar tudo e Desligar o Lampião: só no PC do Lampião.
function botoesGerais(cartoes) {
  const ligar = document.getElementById("ligar-tudo");
  const desligar = document.getElementById("desligar-tudo");
  const aviso = document.getElementById("desligar-aviso");
  ligar.hidden = false;
  desligar.hidden = false;
  const enviar = async (gancho) => {
    const r = await fetch("/controle/" + gancho, { method: "POST", cache: "no-store", signal: AbortSignal.timeout(10000) });
    if (!r.ok) throw new Error(r.status);
  };
  // Liga os cinco serviços (a base já está de pé, senão esta página não abria); a IA lê o modelo do disco por minutos.
  ligar.addEventListener("click", async () => {
    ligar.disabled = desligar.disabled = true;
    aviso.textContent = "Ligando tudo.";
    try {
      await enviar("ligar-tudo");
      aviso.textContent = "Tudo mandado ligar. A IA leva alguns minutos: os cartões mostram Ligando até responder.";
      // Reconsulta os cartões: os que estão subindo aparecem como Ligando e se reconferem sozinhos.
      await espera(1500);
      await Promise.all(cartoes.map(c => c.ocupado ? null : conferir(c)));
    } catch {
      aviso.textContent = "Não deu para ligar tudo. Tente de novo.";
    }
    ligar.disabled = desligar.disabled = false;
  });
  // Para ligar de novo depois de desligar, o ícone do Lampião no PC.
  desligar.addEventListener("click", async () => {
    ligar.disabled = desligar.disabled = true;
    aviso.textContent = "Desligando.";
    try {
      await enviar("desligar-tudo");
      aviso.textContent = "Lampião desligado. Para ligar de novo, clique no ícone do Lampião.";
    } catch {
      aviso.textContent = "Não deu para desligar. Tente de novo.";
      ligar.disabled = desligar.disabled = false;
    }
  });
}

montar();
