// IA de fora: liga o servidor MCP do celular e mostra como configurar a IA no outro aparelho.
"use strict";

const { acao, api } = Lampiao;
const $ = id => document.getElementById(id);

function mostrar(e) {
  $("ligado").checked = e.ligado;
  const ip = e.enderecos[0];
  $("situacao").textContent = !e.ligado ? "Desligado."
    : ip ? "Ligado enquanto o app estiver aberto." : "Ligado, mas o celular não está em nenhuma rede Wi-Fi.";
  $("dados").hidden = !e.ligado;
  const url = `http://${ip ?? "<IP do celular>"}:${e.porta}/mcp`;
  $("endereco").textContent = url;
  $("codigo").textContent = e.codigo;
  $("cmd-code").textContent =
    `claude mcp add --transport http lampiao-celular ${url} --header "Authorization: Bearer ${e.codigo}"`;
  $("cmd-desktop").textContent = JSON.stringify({
    "lampiao-celular": {
      command: "npx",
      args: ["mcp-remote@0.19.0", url, "--allow-http", "--header", "Authorization:${AUTORIZACAO}"],
      env: { AUTORIZACAO: `Bearer ${e.codigo}` },
    },
  }, null, 2);
}

async function fazer(nome) {
  $("erro").hidden = true;
  try { mostrar(await acao(nome)); } catch (e) { $("erro").textContent = e.message; $("erro").hidden = false; }
}

$("ligado").addEventListener("change", ev => fazer(ev.target.checked ? "fora-ligar" : "fora-desligar"));
$("trocar").addEventListener("click", () => fazer("fora-trocar-codigo"));
api("fora").then(mostrar).catch(e => { $("erro").textContent = e.message; $("erro").hidden = false; });
