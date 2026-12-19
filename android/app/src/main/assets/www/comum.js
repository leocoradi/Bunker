// Funções comuns das telas do app.
// Leitura: fetch("/api/...") (o app responde de dentro, sem rede). Ações: lampiao.postMessage, canal que o app
// só abre para esta origem (os livros abrem em outra e não alcançam).
"use strict";

const Lampiao = (() => {
  const SVG = "http://www.w3.org/2000/svg";
  const espera = new Map(); // id -> {ok, falha, progresso}
  let proximo = 1;

  const canal = window.lampiao;
  if (canal) {
    canal.onmessage = ev => {
      let d;
      try { d = JSON.parse(ev.data); } catch { return; }
      const p = espera.get(d.id);
      if (!p) return;
      if (d.parcial !== undefined) { p.progresso?.(d.parcial); return; }
      espera.delete(d.id);
      if (d.erro) p.falha(new Error(d.erro)); else p.ok(d.resposta);
    };
  }

  /** Pede uma ação ao app. Respostas em partes (IA) chegam em aoParcial. */
  function acao(nome, dados = {}, aoParcial) {
    if (!canal) return Promise.reject(new Error("Abra esta tela pelo app Lampião."));
    const id = proximo++;
    return new Promise((ok, falha) => {
      espera.set(id, { ok, falha, progresso: aoParcial });
      canal.postMessage(JSON.stringify({ id, acao: nome, ...dados }));
    });
  }

  async function api(caminho, opcoes = {}) {
    const r = await fetch("/api/" + caminho, { cache: "no-store", ...opcoes });
    let corpo = null;
    try { corpo = await r.json(); } catch { /* sem corpo */ }
    if (!r.ok) throw new Error(corpo?.erro ?? `Erro ${r.status}.`);
    return corpo;
  }

  function tamanho(bytes) {
    if (bytes == null || !Number.isFinite(bytes)) return "";
    const gb = bytes / 1024 ** 3;
    if (gb >= 1) return gb.toLocaleString("pt-BR", { maximumFractionDigits: 1 }) + " GB";
    return Math.max(1, Math.round(bytes / 1024 ** 2)).toLocaleString("pt-BR") + " MB";
  }

  function icone(nome, classe = "icone") {
    const svg = document.createElementNS(SVG, "svg");
    svg.setAttribute("class", classe);
    svg.setAttribute("aria-hidden", "true");
    const use = document.createElementNS(SVG, "use");
    use.setAttribute("href", "/icones-app.svg#" + nome);
    svg.append(use);
    return svg;
  }

  /** Elemento com classe e texto (nunca HTML vindo de dado). */
  function el(tag, classe, texto) {
    const e = document.createElement(tag);
    if (classe) e.className = classe;
    if (texto != null) e.textContent = texto;
    return e;
  }

  return { acao, api, tamanho, icone, el };
})();
