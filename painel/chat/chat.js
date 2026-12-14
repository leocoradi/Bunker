// Chat do painel: manda a conversa para /chat/api/perguntar e lê a resposta em JSON por linha.
// O histórico fica só nesta página; recarregar apaga.
"use strict";

const MENSAGENS_MAX = 12;  // iguais aos limites do lampiao-chat
const TEXTO_MAX = 4000;

const conversa = document.getElementById("conversa");
const form = document.getElementById("pergunta");
const campo = document.getElementById("texto");
const botao = document.getElementById("enviar");
const estado = document.getElementById("estado");
const seletor = document.getElementById("modelo");
const CHAVE = "lampiao.chat.modelo";

const historico = [];  // {papel, texto}, só as trocas que terminaram bem
let modelo = null;
let emCurso = null;    // AbortController da resposta em andamento
let mostrandoFila = false;  // controle para não repetir mensagem de fila

async function lerErro(r) {
  try { return (await r.json()).erro ?? `Erro ${r.status}.`; } catch { return `Erro ${r.status}.`; }
}

async function conferirModelo() {
  try {
    const r = await fetch("/chat/api/modelos", { cache: "no-store", signal: AbortSignal.timeout(10000) });
    if (!r.ok) throw new Error(await lerErro(r));
    const dados = await r.json();
    const lista = Array.isArray(dados.modelos) ? dados.modelos.filter(m => typeof m === "string") : [];
    if (!lista.length) throw new Error("Nenhum modelo disponível.");
    let guardado = null;
    try { guardado = localStorage.getItem(CHAVE); } catch {}
    modelo = lista.includes(guardado) ? guardado : lista.includes(dados.padrao) ? dados.padrao : lista[0];
    seletor.replaceChildren(...lista.map(m => new Option(m, m)));
    seletor.value = modelo;
    seletor.disabled = false;
    estado.textContent = "";
  } catch (e) {
    modelo = null;
    seletor.disabled = true;
    seletor.replaceChildren(new Option("Indisponível", ""));
    estado.textContent = e.name === "TimeoutError" || e instanceof TypeError
      ? "O chat não respondeu. Confira se o Lampião está ligado." : e.message;
  }
  return modelo;
}

function balao(papel, texto) {
  const li = document.createElement("li");
  li.className = `mensagem ${papel}`;
  const p = document.createElement("p");
  p.className = "texto";
  p.textContent = texto;
  li.append(p);
  conversa.append(li);
  li.scrollIntoView({ block: "end" });
  return { li, p };
}

function mostrarFontes(li, fontes) {
  if (!Array.isArray(fontes) || fontes.length === 0) return;
  const det = document.createElement("details");
  det.className = "fontes";
  const resumo = document.createElement("summary");
  resumo.textContent = `Fontes (${fontes.length})`;
  const ol = document.createElement("ol");
  for (const f of fontes) {
    const item = document.createElement("li");
    item.value = Number(f.n) || 0;
    item.textContent = `${f.livro}, p. ${f.pagina}`;
    ol.append(item);
  }
  det.append(resumo, ol);
  li.append(det);
}

seletor.addEventListener("change", () => {
  modelo = seletor.value;
  try { localStorage.setItem(CHAVE, modelo); } catch {}
});

function ocupado(sim) {
  seletor.disabled = sim || !modelo;
  botao.textContent = sim ? "Parar" : "Perguntar";
  botao.type = sim ? "button" : "submit";
  campo.disabled = sim;
}

async function perguntar(texto) {
  if (!modelo && !(await conferirModelo())) return;
  // Número ímpar para a conversa enviada sempre começar por uma pergunta.
  const pedido = [...historico, { papel: "usuario", texto }].slice(-(MENSAGENS_MAX - 1));
  balao("usuario", texto);
  const { li, p } = balao("assistente", "Procurando nos livros.");
  li.dataset.estado = "esperando";
  emCurso = new AbortController();
  ocupado(true);
  let resposta = "", terminou = false;
  try {
    const r = await fetch("/chat/api/perguntar", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ modelo, mensagens: pedido }),
      signal: emCurso.signal,
    });
    if (!r.ok) throw new Error(await lerErro(r));
    const leitor = r.body.pipeThrough(new TextDecoderStream()).getReader();
    let resto = "";
    for (;;) {
      const { value, done } = await leitor.read();
      if (done) break;
      resto += value;
      const linhas = resto.split("\n");
      resto = linhas.pop();
      for (const linha of linhas) {
        if (!linha.trim()) continue;
        const d = JSON.parse(linha);
        if (d.erro) throw new Error(d.erro);
        // Mostra mensagem de modelo ocupado na fila (única vez)
        if (d.evento === "na_fila" && !mostrandoFila) {
          mostrandoFila = true;
          const msgLi = document.createElement("li");
          msgLi.className = "mensagem sistema";
          const msgP = document.createElement("p");
          msgP.className = "texto";
          msgP.textContent = "Modelo ocupado, sua pergunta está na fila";
          msgLi.append(msgP);
          conversa.append(msgLi);
          msgLi.scrollIntoView({ block: "end" });
          if (d.mensagem) msgP.textContent = d.mensagem;
        }
        if (d.fontes) { mostrarFontes(li, d.fontes); p.textContent = "Escrevendo."; }
        if (d.texto) {
          resposta += d.texto;
          p.textContent = resposta;
          li.dataset.estado = "escrevendo";
          // Remove mensagem de se a estiver mostrando a de fila
          if (mostrandoFila) {
            msgLi.remove();
            mostrandoFila = false;
          }
        }
        if (d.fim) terminou = true;
      }
    }
    if (!terminou) throw new Error("A resposta parou no meio.");
    historico.push({ papel: "usuario", texto }, { papel: "assistente", texto: resposta.slice(0, TEXTO_MAX) || "…" });
  } catch (e) {
    const motivo = e.name === "AbortError" ? "Você parou a resposta."
      : e instanceof TypeError ? "O chat não respondeu. Confira se o Lampião está ligado." : e.message;
    const aviso = document.createElement("p");
    aviso.className = "erro";
    aviso.textContent = motivo;
    if (!resposta) p.remove();
    li.append(aviso);
    if (e.name !== "AbortError") campo.value = texto;  // para tentar de novo sem redigitar
  } finally {
    delete li.dataset.estado;
    emCurso = null;
    ocupado(false);
    campo.focus();
  }
}

form.addEventListener("submit", ev => {
  ev.preventDefault();
  const texto = campo.value.trim();
  if (!texto || emCurso) return;
  campo.value = "";
  perguntar(texto.slice(0, TEXTO_MAX));
});

botao.addEventListener("click", () => { if (emCurso) emCurso.abort(); });

// Enter envia; Shift+Enter quebra a linha.
campo.addEventListener("keydown", ev => {
  if (ev.key === "Enter" && !ev.shiftKey && !ev.isComposing) {
    ev.preventDefault();
    form.requestSubmit();
  }
});

conferirModelo();