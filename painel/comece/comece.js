// "Comece aqui": esconde os caminhos que levam a um serviço que não está instalado.
// O instalador deixa em /servicos.json só os cartões instalados; cada caminho diz em data-precisa o endereço do cartão.
// Sem a lista (erro de rede), mostra tudo: melhor um link que não abre do que esconder o que existe.
"use strict";

// Páginas do próprio painel que podem ainda não existir nesta versão (o guia do rádio): o link só aparece se a página responder.
// O endereço fica fora do HTML para a checagem de links do instalador não acusar a página que ainda não chegou.
for (const li of document.querySelectorAll("[data-pagina]")) {
  fetch(li.dataset.pagina, { method: "HEAD", cache: "no-store", signal: AbortSignal.timeout(5000) })
    .then(r => { if (r.ok) { li.querySelector("a").href = li.dataset.pagina; li.hidden = false; li.closest(".tema").querySelector(".nada").hidden = true; } }, () => {});
}

(async () => {
  let enderecos;
  try {
    const r = await fetch("/servicos.json", { cache: "no-store", signal: AbortSignal.timeout(5000) });
    if (!r.ok) return;
    const lista = await r.json();
    if (!Array.isArray(lista)) return;
    enderecos = new Set(lista.map(s => s?.endereco).filter(e => typeof e === "string"));
  } catch { return; }
  for (const li of document.querySelectorAll("[data-precisa]")) li.hidden = !enderecos.has(li.dataset.precisa);
  for (const tema of document.querySelectorAll(".tema")) {
    tema.querySelector(".nada").hidden = tema.querySelector(".acoes > li:not([hidden])") !== null;
  }
})();
