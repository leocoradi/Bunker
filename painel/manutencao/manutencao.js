// Manutenção: mostra o diagnóstico de /manutencao/api/diagnostico e conversa com o Qwen4 sobre ele.
// Ações (ligar, desligar, reiniciar) só com o clique do usuário, pelo mesmo /controle/ dos interruptores do painel.
"use strict";

const MENSAGENS_MAX = 12;  // iguais aos limites do lampiao-manutencao
const TEXTO_MAX = 4000;
const unidade = /^lampiao-[a-z0-9-]+\.service$/;
const VERBOS = ["ligar", "desligar", "reiniciar"];
const NOMES = { ok: "OK", atencao: "Atenção", falha: "Falha" };

const lista = document.getElementById("itens");
const resumo = document.getElementById("resumo");
const avisoAcao = document.getElementById("aviso-acao");
const botaoDiag = document.getElementById("diagnosticar");
const conversa = document.getElementById("conversa");
const form = document.getElementById("pergunta");
const campo = document.getElementById("texto");
const botao = document.getElementById("enviar");
const estado = document.getElementById("estado");

const historico = [];
let emCurso = null;

async function lerErro(r) {
  if (r.status === 403) return "A manutenção só funciona no PC do Lampião.";
  try { return (await r.json()).erro ?? `Erro ${r.status}.`; } catch { return `Erro ${r.status}.`; }
}

function el(tag, classe, texto) {
  const e = document.createElement(tag);
  if (classe) e.className = classe;
  if (texto !== undefined) e.textContent = texto;
  return e;
}

const espera = ms => new Promise(ok => setTimeout(ok, ms));

async function controle(verbo, servico) {
  const r = await fetch(`/controle/${verbo}?servico=${encodeURIComponent(servico)}`,
    { method: "POST", cache: "no-store", signal: AbortSignal.timeout(30000) });
  if (!r.ok) throw new Error(r.status === 403 ? "só no PC do Lampião" : `código ${r.status}`);
}

// Reiniciar = desligar e ligar: o polkit do Lampião só libera start e stop.
async function executar(a, botaoAcao) {
  if (!confirm(`${a.rotulo}?`)) return;
  botaoAcao.disabled = true;
  avisoAcao.hidden = false;
  avisoAcao.textContent = `${a.rotulo}: mandando.`;
  try {
    if (a.verbo !== "ligar") await controle("desligar", a.servico);
    if (a.verbo !== "desligar") await controle("ligar", a.servico);
    avisoAcao.textContent = `${a.rotulo}: feito. Conferindo de novo em alguns segundos.`;
    await espera(5000);
    await diagnosticar();
  } catch (e) {
    avisoAcao.textContent = `${a.rotulo}: não deu (${e.name === "TimeoutError" ? "sem resposta" : e.message}).`;
    botaoAcao.disabled = false;
  }
}

function botoesDeAcao(acoes) {
  const validas = (Array.isArray(acoes) ? acoes : []).filter(a =>
    a && VERBOS.includes(a.verbo) && typeof a.servico === "string" && unidade.test(a.servico) && typeof a.rotulo === "string");
  if (!validas.length) return null;
  const div = el("div", "acoes-ia");
  for (const a of validas) {
    const b = el("button", "botao", a.rotulo);
    b.type = "button";
    b.addEventListener("click", () => executar(a, b));
    div.append(b);
  }
  return div;
}

async function diagnosticar() {
  botaoDiag.disabled = true;
  resumo.textContent = "Conferindo o PC.";
  try {
    const r = await fetch("/manutencao/api/diagnostico", { cache: "no-store", signal: AbortSignal.timeout(60000) });
    if (!r.ok) throw new Error(await lerErro(r));
    const d = await r.json();
    const itens = Array.isArray(d.itens) ? d.itens : [];
    lista.replaceChildren(...itens.map(i => {
      const li = el("li");
      li.dataset.estado = NOMES[i.estado] ? i.estado : "atencao";
      const cab = el("p");
      cab.append(el("span", "estado", NOMES[li.dataset.estado] + ": "), el("span", "nome", String(i.nome)));
      li.append(cab, el("p", "aviso", String(i.detalhe)));
      if (Array.isArray(i.registros) && i.registros.length) {
        const det = el("details");
        det.append(el("summary", "", `Registro (${i.registros.length} linhas)`), el("pre", "", i.registros.join("\n")));
        li.append(det);
      }
      const acoes = botoesDeAcao(i.acoes);
      if (acoes) li.append(acoes);
      return li;
    }));
    const falhas = itens.filter(i => i.estado === "falha").length, atencao = itens.filter(i => i.estado === "atencao").length;
    resumo.textContent = `${d.quando}, commit ${d.commit}: ` + (falhas + atencao === 0 ? "nada errado encontrado."
      : `${falhas} falha(s) e ${atencao} ponto(s) de atenção.`);
  } catch (e) {
    resumo.textContent = e.name === "TimeoutError" || e instanceof TypeError
      ? "A manutenção não respondeu. Confira se o Lampião está ligado." : e.message;
  } finally {
    botaoDiag.disabled = false;
  }
}

function balao(papel, texto) {
  const li = el("li", `mensagem ${papel}`);
  const p = el("p", "texto", texto);
  li.append(p);
  conversa.append(li);
  li.scrollIntoView({ block: "end" });
  return { li, p };
}

function mostrarFontes(li, fontes) {
  if (!Array.isArray(fontes) || !fontes.length) return;
  const det = el("details", "fontes");
  const ol = el("ol");
  for (const f of fontes) {
    const item = el("li", "", String(f.secao));
    item.value = Number(f.n) || 0;
    ol.append(item);
  }
  det.append(el("summary", "", `Documentação usada (${fontes.length})`), ol);
  li.append(det);
}

function ocupado(sim) {
  botao.textContent = sim ? "Parar" : "Perguntar";
  botao.type = sim ? "button" : "submit";
  campo.disabled = sim;
}

async function perguntar(texto) {
  const pedido = [...historico, { papel: "usuario", texto }].slice(-(MENSAGENS_MAX - 1));
  balao("usuario", texto);
  const { li, p } = balao("assistente", "Conferindo o PC e lendo a documentação.");
  li.dataset.estado = "esperando";
  emCurso = new AbortController();
  ocupado(true);
  let resposta = "", terminou = false;
  try {
    const r = await fetch("/manutencao/api/perguntar", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ mensagens: pedido }),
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
        if (d.fontes) { mostrarFontes(li, d.fontes); p.textContent = "Escrevendo."; }
        if (d.texto) {
          resposta += d.texto;
          p.textContent = resposta;
          li.dataset.estado = "escrevendo";
        }
        if (d.acoes) { const div = botoesDeAcao(d.acoes); if (div) li.append(div); }
        if (d.fim) terminou = true;
      }
    }
    if (!terminou) throw new Error("A resposta parou no meio.");
    historico.push({ papel: "usuario", texto }, { papel: "assistente", texto: resposta.slice(0, TEXTO_MAX) || "…" });
  } catch (e) {
    const motivo = e.name === "AbortError" ? "Você parou a resposta."
      : e instanceof TypeError ? "A manutenção não respondeu. Confira se o Lampião está ligado." : e.message;
    if (!resposta) p.remove();
    li.append(el("p", "erro", motivo));
    // Sem o Qwen4: oferece ligar, em vez de só dizer que está desligado.
    if (/Qwen4 está desligado/.test(motivo)) {
      const div = botoesDeAcao([{ verbo: "ligar", servico: "lampiao-qwen4.service", rotulo: "Ligar Qwen4 (IA local)" }]);
      if (div) li.append(div);
    }
    if (e.name !== "AbortError") campo.value = texto;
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
campo.addEventListener("keydown", ev => {
  if (ev.key === "Enter" && !ev.shiftKey && !ev.isComposing) {
    ev.preventDefault();
    form.requestSubmit();
  }
});
botaoDiag.addEventListener("click", diagnosticar);

diagnosticar();
