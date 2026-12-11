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

const nomes = { funcionando: "Funcionando", ligando: "Ligando", parado: "Parado" };

function mostrar(c, estado) {
  c.li.dataset.estado = estado;
  c.estado.textContent = nomes[estado];
  if (c.chave) c.chave.setAttribute("aria-checked", String(estado !== "parado"));
}

// A unidade já subiu (activating/active) mas a checagem ainda não responde: está ligando, não parada.
async function subindo(unidade) {
  try {
    const r = await fetch("/controle/estado?servico=" + encodeURIComponent(unidade), { cache: "no-store", signal: AbortSignal.timeout(5000) });
    return /^(activating|active)\b/.test(await r.text());
  } catch { return false; /* sem o gancho (ou fora do PC): fica Parado */ }
}

async function situacao(c) {
  if (await responde(c.s)) return "funcionando";
  return c.chave && (await subindo(c.s.servico)) ? "ligando" : "parado";
}

const espera = ms => new Promise(ok => setTimeout(ok, ms));

async function conferir(c) {
  let e = await situacao(c);
  mostrar(c, e);
  if (e !== "ligando" || c.religando) return;
  // Reconfere sozinho até responder (ou a unidade cair); durante um clique no interruptor, espera.
  c.religando = true;
  while (e === "ligando") {
    await espera(3000);
    if (c.ocupado) continue;
    e = await situacao(c);
    mostrar(c, e);
  }
  c.religando = false;
}

async function alternar(c, cartoes) {
  if (c.li.dataset.estado === "ligando") return; // ainda subindo: não inverte o pedido
  const ligar = c.chave.getAttribute("aria-checked") !== "true";
  const juntos = cartoes.filter(o => o.s.servico === c.s.servico);
  for (const o of juntos) {
    o.ocupado = true;
    o.chave.disabled = true;
    o.li.dataset.estado = "conferindo";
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
  const pode = fetch("/controle/pode", { cache: "no-store" }).then(r => r.ok, () => false);
  pode.then(ok => { if (ok) botaoDesligar(); });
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

// Desliga o Lampião inteiro (serviços, IA e Caddy). Para ligar de novo, o ícone do Lampião no PC.
function botaoDesligar() {
  const botao = document.getElementById("desligar-tudo");
  const aviso = document.getElementById("desligar-aviso");
  botao.hidden = false;
  botao.addEventListener("click", async () => {
    botao.disabled = true;
    aviso.textContent = "Desligando.";
    try {
      const r = await fetch("/controle/desligar-tudo", { method: "POST", cache: "no-store", signal: AbortSignal.timeout(10000) });
      if (!r.ok) throw new Error(r.status);
      aviso.textContent = "Lampião desligado. Para ligar de novo, clique no ícone do Lampião.";
    } catch {
      aviso.textContent = "Não deu para desligar. Tente de novo.";
      botao.disabled = false;
    }
  });
}

montar();
