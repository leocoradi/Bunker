// Monta a lista a partir de servicos.json e confere se cada serviço responde.
"use strict";

const lista = document.getElementById("servicos");

function aviso(texto) {
  const li = document.createElement("li");
  li.className = "aviso";
  li.textContent = texto;
  lista.replaceChildren(li);
}

function cartao(s) {
  const li = document.createElement("li");
  li.className = "servico";
  li.dataset.estado = "conferindo";
  const a = document.createElement("a");
  a.href = s.endereco;
  const nome = document.createElement("span");
  nome.className = "nome";
  nome.textContent = s.nome;
  const estado = document.createElement("span");
  estado.className = "estado";
  estado.textContent = "Conferindo";
  const descricao = document.createElement("span");
  descricao.className = "descricao";
  descricao.textContent = s.descricao;
  a.append(nome, estado, descricao);
  li.append(a);
  return { li, estado };
}

async function conferir(s, { li, estado }) {
  let noAr = false;
  try {
    const r = await fetch(s.checagem ?? s.endereco, { cache: "no-store", signal: AbortSignal.timeout(5000) });
    noAr = r.ok;
  } catch { /* fora do ar ou sem resposta */ }
  li.dataset.estado = noAr ? "funcionando" : "parado";
  estado.textContent = noAr ? "Funcionando" : "Parado";
}

async function montar() {
  let servicos;
  try {
    const r = await fetch("/servicos.json", { cache: "no-store" });
    if (!r.ok) throw new Error(r.status);
    servicos = await r.json();
    if (!Array.isArray(servicos)) throw new Error("formato");
  } catch {
    aviso("Não deu para ler a lista de serviços. Recarregue a página.");
    return;
  }
  const validos = servicos.filter(s =>
    s && typeof s.nome === "string" && typeof s.descricao === "string" &&
    typeof s.endereco === "string" &&
    // Endereço de outra origem (app com nome próprio) exige checagem na mesma origem: a CSP só deixa conferir aqui.
    (s.endereco.startsWith("/") ? s.checagem === undefined || typeof s.checagem === "string" && s.checagem.startsWith("/")
      : s.endereco.startsWith("https://") && typeof s.checagem === "string" && s.checagem.startsWith("/")));
  if (validos.length === 0) {
    aviso("Nenhum serviço cadastrado ainda.");
    return;
  }
  const cartoes = validos.map(cartao);
  lista.replaceChildren(...cartoes.map(c => c.li));
  validos.forEach((s, i) => conferir(s, cartoes[i]));
}

montar();
