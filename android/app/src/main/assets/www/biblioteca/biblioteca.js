// Biblioteca: os livros (.zim) do celular e a busca pelo título em todos ao mesmo tempo.
"use strict";

const { api, tamanho, icone, el } = Lampiao;
const ler = (livro, caminho) => "/biblioteca/ler.html?livro=" + encodeURIComponent(livro) + (caminho ? "&caminho=" + encodeURIComponent(caminho) : "");

function linha(href, titulo, detalhe, imagem) {
  const li = el("li");
  const a = el("a", "linha");
  a.href = href;
  if (imagem) {
    const img = el("img", "miniatura");
    img.src = imagem;
    img.alt = "";
    img.addEventListener("error", () => img.replaceWith(icone("biblioteca")));
    a.append(img);
  }
  const t = el("span", "texto");
  t.append(el("span", "titulo", titulo), el("span", "detalhe", detalhe));
  a.append(t, icone("seta", "icone pequeno"));
  li.append(a);
  return li;
}

async function montar() {
  try {
    const { livros } = await api("livros");
    const ul = document.getElementById("livros");
    if (!livros.length) {
      const li = el("li", "linha");
      const a = el("a", "", "Baixar livros");
      a.href = "/instalar/";
      li.append(el("span", "", "Nenhum livro neste celular. "), a);
      ul.replaceChildren(li);
      return;
    }
    ul.replaceChildren(...livros.map(l => linha(ler(l.id), l.titulo,
      [l.descricao, tamanho(l.tamanho)].filter(Boolean).join(" · "), "/api/ilustracao?livro=" + encodeURIComponent(l.id))));
  } catch (e) {
    document.getElementById("livros").replaceChildren(el("li", "linha aviso", e.message));
  }
}

let pedido = 0;
async function buscar() {
  const q = document.getElementById("texto").value.trim();
  const ul = document.getElementById("resultados");
  const status = document.getElementById("estado");
  const meu = ++pedido;
  if (q.length < 2) { ul.hidden = true; status.textContent = ""; return; }
  try {
    const { resultados } = await api("sugerir?q=" + encodeURIComponent(q));
    if (meu !== pedido) return; // chegou uma busca mais nova
    status.textContent = resultados.length ? "" : "Nenhum título começa assim.";
    ul.replaceChildren(...resultados.map(r => linha(ler(r.livro, r.caminho), r.titulo, r.livroTitulo)));
    ul.hidden = !resultados.length;
  } catch (e) {
    if (meu === pedido) status.textContent = e.message;
  }
}

let tempo = null;
document.getElementById("texto").addEventListener("input", () => { clearTimeout(tempo); tempo = setTimeout(buscar, 200); });
document.getElementById("busca").addEventListener("submit", e => { e.preventDefault(); buscar(); });
montar();
// Vindo do início (/biblioteca/?q=...): já busca o assunto.
const pedida = new URLSearchParams(location.search).get("q");
if (pedida) { document.getElementById("texto").value = pedida.slice(0, 200); buscar(); }
