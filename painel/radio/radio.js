// Botão Imprimir: só aparece com JavaScript; sem ele, o menu do navegador imprime igual.
const imprimir = document.getElementById("imprimir");
imprimir.hidden = false;
imprimir.addEventListener("click", () => print());
// Os blocos recolhidos também vão para o papel.
addEventListener("beforeprint", () => {
  for (const d of document.querySelectorAll("details")) d.open = true;
});
