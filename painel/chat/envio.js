// "Adicionar PDF": manda o arquivo para /conhecimento/api/enviar e mostra a fila da indexação.
// Só aparece no PC do Lampião (o Caddy responde /conhecimento/api/pode com 204 só lá).
"use strict";

const TAMANHO_MAX = 500 * 1024 * 1024;  // igual ao lampiao-envio e ao Caddy
const secao = document.getElementById("envio");
const arquivo = document.getElementById("arquivo");
const escolher = document.getElementById("escolher");
const progresso = document.getElementById("progresso");
const situacao = document.getElementById("envio-estado");
const fila = document.getElementById("fila");
let espera = null;  // timer da próxima conferência da fila

function lista(titulo, itens) {
  const p = document.createElement("p");
  p.textContent = titulo;
  const ul = document.createElement("ul");
  ul.append(...itens.map(t => Object.assign(document.createElement("li"), { textContent: t })));
  return [p, ul];
}

async function conferirFila() {
  clearTimeout(espera);
  try {
    const r = await fetch("/conhecimento/api/estado", { cache: "no-store", signal: AbortSignal.timeout(10000) });
    if (!r.ok) throw new Error();
    const d = await r.json();
    const partes = [];
    if (d.na_fila > 0) {
      const titulo = d.indexando ? `Indexando agora (${d.na_fila} na fila):` : `Esperando o indexador (${d.na_fila} na fila):`;
      partes.push(...lista(titulo, d.fila.map(String)));
    }
    if (Array.isArray(d.recentes) && d.recentes.length) {
      partes.push(...lista("Últimos livros indexados:", d.recentes.map(l =>
        `${l.titulo}: ${l.trechos > 0 ? `${l.trechos} trechos` : "sem texto aproveitável"}`)));
    }
    fila.replaceChildren(...partes);
    // Com fila, reconfere a cada 10 s; sem fila, para.
    if (d.na_fila > 0) espera = setTimeout(conferirFila, 10000);
  } catch {
    fila.textContent = "Não consegui conferir a fila da indexação agora.";
    espera = setTimeout(conferirFila, 30000);
  }
}

function enviar(f) {
  if (f.size > TAMANHO_MAX) { situacao.textContent = "O arquivo passa de 500 MB."; return; }
  if (!f.size) { situacao.textContent = "O arquivo está vazio."; return; }
  // XMLHttpRequest em vez de fetch: só ele mostra o progresso do envio.
  const x = new XMLHttpRequest();
  x.open("POST", "/conhecimento/api/enviar?nome=" + encodeURIComponent(f.name));
  x.setRequestHeader("Content-Type", "application/pdf");
  x.upload.onprogress = e => { if (e.lengthComputable) progresso.value = Math.round(100 * e.loaded / e.total); };
  x.onloadend = () => {
    escolher.disabled = false;
    progresso.hidden = true;
    let d = {};
    try { d = JSON.parse(x.responseText); } catch {}
    if (x.status === 201) {
      situacao.textContent = `"${d.nome}" salvo. Entra na busca depois de indexado.`;
      conferirFila();
    } else if (x.status === 0) {
      situacao.textContent = "O envio caiu. Confira se o Lampião está ligado e tente de novo.";
    } else {
      situacao.textContent = typeof d.erro === "string" ? d.erro : "Este serviço está desligado ou recusou o arquivo.";
    }
  };
  escolher.disabled = true;
  progresso.value = 0;
  progresso.hidden = false;
  situacao.textContent = `Enviando "${f.name}".`;
  x.send(f);
}

escolher.addEventListener("click", () => arquivo.click());
arquivo.addEventListener("change", () => {
  if (arquivo.files.length) enviar(arquivo.files[0]);
  arquivo.value = "";  // o mesmo arquivo pode ser escolhido de novo
});

fetch("/conhecimento/api/pode", { cache: "no-store" }).then(r => {
  if (!r.ok) return;
  secao.hidden = false;
  conferirFila();
}, () => {});
