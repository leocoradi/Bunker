// Conversa com a IA no celular. A resposta chega em pedaços pelo canal do app (acao "perguntar").
"use strict";

const { acao, el } = Lampiao;
const $ = id => document.getElementById(id);
const conversa = []; // {papel: "usuario"|"ia", texto}
let ocupado = false;

function balao(papel, texto) {
  const li = el("li", "mensagem " + papel);
  li.append(el("p", "texto", texto));
  $("mensagens").append(li);
  $("vazia").hidden = true;
  li.scrollIntoView({ block: "end" });
  return li;
}

function fontes(li, lista) {
  if (!lista?.length) return;
  const box = el("div", "fontes");
  box.append(el("span", "rotulo", "Fontes da biblioteca"));
  const ul = el("ul");
  for (const f of lista) {
    const a = el("a", "", f.titulo);
    a.href = `/biblioteca/ler.html?livro=${encodeURIComponent(f.livro)}&caminho=${encodeURIComponent(f.caminho)}`;
    const item = el("li");
    item.append(a);
    ul.append(item);
  }
  box.append(ul);
  li.append(box);
}

function estado(rodando) {
  ocupado = rodando;
  $("enviar").hidden = rodando;
  $("parar").hidden = !rodando;
  $("texto").disabled = rodando;
  $("nova").disabled = rodando;
}

async function perguntar(ev) {
  ev.preventDefault();
  const texto = $("texto").value.trim();
  if (!texto || ocupado) return;
  $("texto").value = "";
  conversa.push({ papel: "usuario", texto });
  balao("usuario", texto);
  const li = balao("ia", "");
  li.setAttribute("aria-busy", "true");
  const p = li.querySelector(".texto");
  p.textContent = "Procurando na biblioteca…";
  let resposta = "";
  estado(true);
  try {
    await acao("perguntar", { mensagens: conversa, consultar: $("consultar").checked }, parte => {
      if (parte.fontes) { fontes(li, parte.fontes); p.textContent = "Pensando…"; }
      if (parte.texto) { resposta += parte.texto; p.textContent = resposta; li.scrollIntoView({ block: "end" }); }
    });
    if (!resposta.trim()) p.textContent = "Sem resposta.";
    conversa.push({ papel: "ia", texto: resposta });
  } catch (e) {
    p.textContent = e.message;
    p.classList.add("erro");
    conversa.pop();
  }
  li.removeAttribute("aria-busy");
  estado(false);
  $("texto").focus();
}

$("pergunta").addEventListener("submit", perguntar);
$("texto").addEventListener("keydown", ev => {
  if (ev.key === "Enter" && !ev.shiftKey) { ev.preventDefault(); $("pergunta").requestSubmit(); }
});
$("texto").addEventListener("input", () => {
  const t = $("texto");
  t.style.height = "auto";
  t.style.height = Math.min(t.scrollHeight, 160) + "px";
});
$("parar").addEventListener("click", () => acao("parar-ia").catch(() => {}));
$("nova").addEventListener("click", () => {
  conversa.length = 0;
  $("mensagens").replaceChildren();
  $("vazia").hidden = false;
});

// Pergunta pronta, vinda de um exemplo ou do início (/ia/?pergunta=...): aparece escrita, para conferir e enviar.
function escrever(texto) {
  const t = $("texto");
  t.value = texto.slice(0, t.maxLength);
  t.dispatchEvent(new Event("input")); // ajusta a altura da caixa
  t.focus();
}
for (const b of document.querySelectorAll("#exemplos button")) b.addEventListener("click", () => escrever(b.textContent));
const sugerida = new URLSearchParams(location.search).get("pergunta");
if (sugerida) escrever(sugerida);
