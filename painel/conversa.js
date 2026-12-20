// Conversa em streaming usada por /chat/ e /manutencao/: balões, histórico só nesta página (recarregar apaga),
// leitura da resposta em JSON por linha (NDJSON) e o botão que vira "Parar". Cada página passa o que muda.
"use strict";

const MENSAGENS_MAX = 12;  // iguais aos limites de ferramentas/servico.py
const TEXTO_MAX = 4000;

function el(tag, classe, texto) {
  const e = document.createElement(tag);
  if (classe) e.className = classe;
  if (texto !== undefined) e.textContent = texto;
  return e;
}

async function lerErro(r) {
  if (r.status === 403) return "Esta página só funciona no PC do Lampião.";
  try { return (await r.json()).erro ?? `Erro ${r.status}.`; } catch { return `Erro ${r.status}.`; }
}

// opcoes: endereco (POST), corpo(mensagens) -> objeto do pedido, esperando (texto do balão enquanto espera),
// semResposta (texto quando o serviço não responde) e, opcionais, antes() -> false cancela, aoOcupar(sim),
// aoEvento(d, li) para cada linha da resposta (fontes, ações) e aoErro(motivo, li).
function iniciarConversa(opcoes) {
  const { endereco, corpo, esperando, semResposta } = opcoes;
  const antes = opcoes.antes ?? (async () => true);
  const aoOcupar = opcoes.aoOcupar ?? (() => {});
  const aoEvento = opcoes.aoEvento ?? (() => {});
  const aoErro = opcoes.aoErro ?? (() => {});
  const conversa = document.getElementById("conversa");
  const form = document.getElementById("pergunta");
  const campo = document.getElementById("texto");
  const botao = document.getElementById("enviar");
  const historico = [];  // {papel, texto}, só as trocas que terminaram bem
  let emCurso = null;    // AbortController da resposta em andamento

  function balao(papel, texto) {
    const li = el("li", `mensagem ${papel}`);
    const p = el("p", "texto", texto);
    li.append(p);
    conversa.append(li);
    li.scrollIntoView({ block: "end" });
    return { li, p };
  }

  function ocupado(sim) {
    botao.textContent = sim ? "Parar" : "Perguntar";
    botao.type = sim ? "button" : "submit";
    campo.disabled = sim;
    aoOcupar(sim);
  }

  async function perguntar(texto) {
    if (!(await antes())) return;
    // Número ímpar para a conversa enviada sempre começar por uma pergunta.
    const pedido = [...historico, { papel: "usuario", texto }].slice(-(MENSAGENS_MAX - 1));
    balao("usuario", texto);
    const { li, p } = balao("assistente", esperando);
    li.dataset.estado = "esperando";
    emCurso = new AbortController();
    ocupado(true);
    let resposta = "", terminou = false;
    try {
      const r = await fetch(endereco, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(corpo(pedido)),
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
          if (d.fontes) p.textContent = "Escrevendo.";
          if (d.texto) {
            resposta += d.texto;
            p.textContent = resposta;
            li.dataset.estado = "escrevendo";
          }
          if (d.fim) terminou = true;
          aoEvento(d, li);
        }
      }
      if (!terminou) throw new Error("A resposta parou no meio.");
      historico.push({ papel: "usuario", texto }, { papel: "assistente", texto: resposta.slice(0, TEXTO_MAX) || "…" });
    } catch (e) {
      const motivo = e.name === "AbortError" ? "Você parou a resposta."
        : e instanceof TypeError ? semResposta : e.message;
      if (!resposta) p.remove();
      li.append(el("p", "erro", motivo));
      aoErro(motivo, li);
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
}
