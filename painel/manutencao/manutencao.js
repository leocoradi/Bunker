// Manutenção: mostra o diagnóstico de /manutencao/api/diagnostico e conversa com o Qwen4 sobre ele.
// Ações (ligar, desligar, reiniciar) só com o clique do usuário, pelo mesmo /controle/ dos interruptores do painel.
// A conversa em si está em /conversa.js.
"use strict";

const unidade = /^lampiao-[a-z0-9-]+\.service$/;
const VERBOS = ["ligar", "desligar", "reiniciar"];
const NOMES = { ok: "OK", atencao: "Atenção", falha: "Falha" };

const lista = document.getElementById("itens");
const resumo = document.getElementById("resumo");
const avisoAcao = document.getElementById("aviso-acao");
const botaoDiag = document.getElementById("diagnosticar");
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

iniciarConversa({
  endereco: "/manutencao/api/perguntar",
  corpo: mensagens => ({ mensagens }),
  esperando: "Conferindo o PC e lendo a documentação.",
  semResposta: "A manutenção não respondeu. Confira se o Lampião está ligado.",
  aoEvento: (d, li) => {
    if (d.fontes) mostrarFontes(li, d.fontes);
    if (d.acoes) { const div = botoesDeAcao(d.acoes); if (div) li.append(div); }
  },
  // Sem o Qwen4: oferece ligar, em vez de só dizer que está desligado.
  aoErro: (motivo, li) => {
    if (!/Qwen4 está desligado/.test(motivo)) return;
    const div = botoesDeAcao([{ verbo: "ligar", servico: "lampiao-qwen4.service", rotulo: "Ligar Qwen4 (IA local)" }]);
    if (div) li.append(div);
  },
});
botaoDiag.addEventListener("click", diagnosticar);

diagnosticar();
