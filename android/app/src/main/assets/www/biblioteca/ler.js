// Leitura: o artigo abre numa moldura de outra origem (livros.lampiao), que não alcança o app.
"use strict";

const { api, el } = Lampiao;
const params = new URLSearchParams(location.search);
const livro = params.get("livro") ?? "";
const caminho = params.get("caminho") ?? "";
const LIVROS = "https://livros.lampiao/";
// Cada pedaço do caminho é escapado; as barras continuam barras (os links relativos do livro dependem delas).
const url = (l, c) => LIVROS + encodeURIComponent(l) + "/" + c.split("/").map(encodeURIComponent).join("/");

document.getElementById("artigo").src = url(livro, caminho);
api("livros").then(({ livros }) => {
  const l = livros.find(x => x.id === livro);
  if (l) { document.getElementById("titulo").textContent = l.titulo; document.title = l.titulo + " · Lampião"; }
}).catch(() => {});

const busca = document.getElementById("busca");
const abrir = document.getElementById("abrir-busca");
const campo = document.getElementById("texto");
const lista = document.getElementById("sugestoes");

function fecharBusca() {
  busca.hidden = true;
  lista.hidden = true;
  document.getElementById("titulo").hidden = false;
  abrir.setAttribute("aria-expanded", "false");
}

abrir.addEventListener("click", () => {
  if (!busca.hidden) { fecharBusca(); return; }
  busca.hidden = false;
  document.getElementById("titulo").hidden = true;
  abrir.setAttribute("aria-expanded", "true");
  campo.focus();
});

let pedido = 0;
let tempo = null;
campo.addEventListener("input", () => {
  clearTimeout(tempo);
  tempo = setTimeout(async () => {
    const q = campo.value.trim();
    const meu = ++pedido;
    if (q.length < 2) { lista.hidden = true; return; }
    try {
      const { resultados } = await api("sugerir?q=" + encodeURIComponent(q) + "&livro=" + encodeURIComponent(livro));
      if (meu !== pedido) return;
      lista.replaceChildren(...(resultados.length ? resultados : [{ titulo: "Nenhum título começa assim." }]).map(r => {
        const li = el("li");
        if (!r.caminho) { li.append(el("p", "nota", r.titulo)); return li; }
        const a = el("a", "", r.titulo);
        a.href = "#";
        a.addEventListener("click", e => {
          e.preventDefault();
          document.getElementById("artigo").src = url(livro, r.caminho);
          campo.value = "";
          fecharBusca();
        });
        li.append(a);
        return li;
      }));
      lista.hidden = false;
    } catch { lista.hidden = true; }
  }, 200);
});
busca.addEventListener("submit", e => { e.preventDefault(); lista.querySelector("a")?.click(); });
document.addEventListener("keydown", e => { if (e.key === "Escape" && !busca.hidden) fecharBusca(); });
