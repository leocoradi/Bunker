// "Comece aqui": esconde os caminhos que levam a um serviço que não está instalado.
// O instalador deixa em /servicos.json só os cartões instalados; cada caminho diz em data-precisa o endereço do cartão.
// Sem a lista (erro de rede), mostra tudo: melhor um link que não abre do que esconder o que existe.
"use strict";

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
    tema.querySelector(".nada").hidden = tema.querySelector("[data-precisa]:not([hidden])") !== null;
  }
})();
