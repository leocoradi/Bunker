// Chat do painel: escolhe o modelo e conversa por /chat/api/perguntar (a conversa em si está em /conversa.js).
"use strict";

const estado = document.getElementById("estado");
const seletor = document.getElementById("modelo");
const CHAVE = "lampiao.chat.modelo";

let modelo = null;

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

function mostrarFontes(li, fontes) {
  if (!Array.isArray(fontes) || fontes.length === 0) return;
  const det = el("details", "fontes");
  const ol = el("ol");
  for (const f of fontes) {
    const item = el("li", "", `${f.livro}, p. ${f.pagina}`);
    item.value = Number(f.n) || 0;
    ol.append(item);
  }
  det.append(el("summary", "", `Fontes (${fontes.length})`), ol);
  li.append(det);
}

seletor.addEventListener("change", () => {
  modelo = seletor.value;
  try { localStorage.setItem(CHAVE, modelo); } catch {}
});

iniciarConversa({
  endereco: "/chat/api/perguntar",
  corpo: mensagens => ({ modelo, mensagens }),
  esperando: "Procurando nos livros.",
  semResposta: "O chat não respondeu. Confira se o Lampião está ligado.",
  antes: async () => modelo !== null || (await conferirModelo()) !== null,
  aoOcupar: sim => { seletor.disabled = sim || !modelo; },
  aoEvento: (d, li) => { if (d.fontes) mostrarFontes(li, d.fontes); },
});

conferirModelo();

// Pergunta pronta, vinda de um exemplo ou do "Comece aqui" (/chat/?pergunta=...): aparece escrita, para a pessoa conferir e enviar.
const campo = document.getElementById("texto");
const exemplos = document.getElementById("exemplos");
function escrever(texto) {
  campo.value = texto.slice(0, campo.maxLength);
  campo.focus();
}
for (const b of exemplos.querySelectorAll("button")) b.addEventListener("click", () => escrever(b.textContent));
// Os exemplos saem depois da primeira pergunta; o histórico da conversa ocupa o lugar.
document.getElementById("pergunta").addEventListener("submit", () => { exemplos.hidden = true; });
const sugerida = new URLSearchParams(location.search).get("pergunta");
if (sugerida) escrever(sugerida);
