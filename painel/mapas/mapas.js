// Mapa offline: recortes .pmtiles servidos pelo Caddy, lidos aos pedaços (Range) pelo navegador.
// Bibliotecas, fontes e ícones vêm de /mapas/arquivos/, baixados por ferramentas/lampiao-mapas.
const BASE = new URL("/mapas/arquivos/", location.origin).href;
const seletor = document.getElementById("area");
const estado = document.getElementById("estado");
const escuro = matchMedia("(prefers-color-scheme: dark)");
// A impressão força o tema claro (papel branco, menos tinta); fora dela, segue o aparelho.
let temaImpressao = null;
const temaAtual = () => temaImpressao ?? (escuro.matches ? "dark" : "light");
// Locais úteis (locais.json, do OpenStreetMap): pontos por cima de qualquer recorte.
const TIPOS = {
  farmacia: { nome: "Farmácias", cor: "#1F8A4C" },
  hospital: { nome: "Hospitais", cor: "#C8323C" },
  construcao: { nome: "Material de construção", cor: "#2F5FB3" },
};

function avisar(texto) {
  estado.textContent = texto;
}

// Sem mapa nenhum: some a moldura vazia e fica só o aviso.
function semMapas(texto) {
  avisar(texto);
  seletor.replaceChildren(new Option("Sem mapas"));
  document.getElementById("mapa").hidden = true;
}

async function lerAreas() {
  const r = await fetch(BASE + "areas.json", { cache: "no-store" });
  if (!r.ok) throw new Error(r.status);
  const areas = await r.json();
  if (!Array.isArray(areas)) throw new Error("formato");
  return areas.filter(a => a && typeof a.nome === "string" &&
    typeof a.arquivo === "string" && /^[a-z0-9-]+\.pmtiles$/.test(a.arquivo));
}

async function lerLocais() {
  try {
    const r = await fetch(BASE + "locais.json", { cache: "no-store" });
    if (!r.ok) return [];
    const dados = await r.json();
    const texto = v => (typeof v === "string" ? v : "");
    return (Array.isArray(dados?.features) ? dados.features : [])
      .filter(f => f?.geometry?.type === "Point" && Array.isArray(f.geometry.coordinates) &&
        f.geometry.coordinates.length === 2 && f.geometry.coordinates.every(Number.isFinite) &&
        Object.hasOwn(TIPOS, f.properties?.tipo) && texto(f.properties.nome))
      .map(f => ({
        type: "Feature",
        geometry: { type: "Point", coordinates: f.geometry.coordinates },
        properties: {
          nome: f.properties.nome, tipo: f.properties.tipo, endereco: texto(f.properties.endereco),
          telefone: texto(f.properties.telefone), horario: texto(f.properties.horario),
        },
      }));
  } catch {
    return [];
  }
}

// Ficha do local: só texto (textContent), nunca HTML vindo do arquivo.
function ficha(p) {
  const div = document.createElement("div");
  div.className = "ficha-local";
  const titulo = document.createElement("strong");
  titulo.textContent = p.nome;
  div.append(titulo);
  for (const linha of [TIPOS[p.tipo].nome, p.endereco, p.telefone && "Tel. " + p.telefone, p.horario && "Horário: " + p.horario]) {
    if (!linha) continue;
    const el = document.createElement("p");
    el.textContent = linha;
    div.append(el);
  }
  return div;
}

function estilo(area) {
  const tema = temaAtual();
  return {
    version: 8,
    glyphs: BASE + "fontes/{fontstack}/{range}.pbf",
    sprite: BASE + "sprites/" + tema,
    sources: {
      protomaps: {
        type: "vector",
        url: "pmtiles://" + BASE + area.arquivo,
        attribution: "© OpenStreetMap, Protomaps",
      },
    },
    layers: basemaps.layers("protomaps", basemaps.namedFlavor(tema), { lang: "pt" }),
  };
}

async function montar() {
  let areas, locais, maplibregl;
  try {
    [areas, locais] = await Promise.all([lerAreas(), lerLocais()]);
    maplibregl = await import(BASE + "lib/maplibre-gl.mjs");
    if (typeof pmtiles === "undefined" || typeof basemaps === "undefined") throw new Error("bibliotecas");
  } catch {
    semMapas("Nenhum mapa baixado ainda. O passo a passo está no manual do Lampião, na parte de conteúdo.");
    return;
  }
  if (areas.length === 0) {
    semMapas("Nenhum mapa baixado ainda.");
    return;
  }

  const protocolo = new pmtiles.Protocol();
  maplibregl.addProtocol("pmtiles", protocolo.tile);
  const arquivos = areas.map(a => {
    const p = new pmtiles.PMTiles(BASE + a.arquivo);
    protocolo.add(p);
    return p;
  });

  seletor.replaceChildren(...areas.map((a, i) => new Option(a.nome, i)));
  seletor.disabled = false;

  // preserveDrawingBuffer: o botão Imprimir copia a imagem do canvas.
  const mapa = new maplibregl.Map({
    container: "mapa", style: estilo(areas[0]), maxZoom: 18,
    canvasContextAttributes: { preserveDrawingBuffer: true },
  });
  // Antes do primeiro "style.load", para as camadas dos locais entrarem já no primeiro estilo.
  const visiveis = mostrarLocais(maplibregl, mapa, locais);
  const areaAtual = () => areas[Number(seletor.value)];
  prepararImpressao(mapa, () => areaAtual().nome, () => mapa.setStyle(estilo(areaAtual()), { diff: false }), locais, visiveis);
  mapa.addControl(new maplibregl.NavigationControl());
  mapa.addControl(new maplibregl.GeolocateControl({ trackUserLocation: true }));
  mapa.addControl(new maplibregl.ScaleControl({ unit: "metric" }));
  mapa.on("error", e => {
    console.error(e.error?.message ?? e.error, e.error?.stack ?? "");
    avisar("Parte do mapa não carregou. Recarregue a página.");
  });

  async function enquadrar(i) {
    try {
      const h = await arquivos[i].getHeader();
      mapa.fitBounds([[h.minLon, h.minLat], [h.maxLon, h.maxLat]], { animate: false });
      avisar("");
    } catch {
      avisar(`Não deu para abrir o arquivo de ${areas[i].nome}.`);
    }
  }

  seletor.addEventListener("change", () => {
    const i = Number(seletor.value);
    mapa.setStyle(estilo(areas[i]), { diff: false });
    enquadrar(i);
  });
  escuro.addEventListener("change", () => mapa.setStyle(estilo(areas[Number(seletor.value)]), { diff: false }));
  enquadrar(0);
}

// Imprime o que está na tela: imagem do mapa, escala, data e os locais visíveis na área.
function prepararImpressao(mapa, nomeArea, reestilizar, locais, visiveis) {
  const botao = document.getElementById("imprimir");
  const img = document.getElementById("impressao-mapa");
  const legenda = document.getElementById("impressao-legenda");
  const lista = document.getElementById("impressao-locais");
  botao.addEventListener("click", () => {
    botao.disabled = true;
    const trocarTema = temaAtual() !== "light";
    // "idle": estilo e pedaços do mapa carregados, nada mais para desenhar.
    mapa.once("idle", () => {
      img.onload = () => {
        if (trocarTema) {
          temaImpressao = null;
          reestilizar();
        }
        botao.disabled = false;
        print();
      };
      img.src = mapa.getCanvas().toDataURL("image/png");
    });
    const area = mapa.getBounds();
    const escala = document.querySelector(".maplibregl-ctrl-scale")?.textContent ?? "";
    img.alt = "Mapa: " + nomeArea();
    legenda.textContent = `${nomeArea()} · escala ${escala} · impresso em ${new Date().toLocaleDateString("pt-BR")} · © OpenStreetMap, Protomaps`;
    lista.replaceChildren(...locais
      .filter(f => visiveis.has(f.properties.tipo) && area.contains(f.geometry.coordinates))
      .sort((a, b) => a.properties.tipo.localeCompare(b.properties.tipo) || a.properties.nome.localeCompare(b.properties.nome, "pt-BR"))
      .map(f => {
        const li = document.createElement("li");
        const p = f.properties;
        li.textContent = [TIPOS[p.tipo].nome, p.nome, p.endereco, p.telefone && "Tel. " + p.telefone].filter(Boolean).join(" · ");
        return li;
      }));
    if (trocarTema) {
      temaImpressao = "light";
      reestilizar();
    } else {
      mapa.triggerRepaint();
    }
  });
  botao.disabled = false;
}

// Devolve o conjunto de tipos marcados, que a impressão também usa.
// Vindo do "Comece aqui" (/mapas/?locais=farmacia,hospital): só esses tipos marcados e a lista aberta.
const pedidos = (new URLSearchParams(location.search).get("locais") ?? "").split(",").filter(t => Object.hasOwn(TIPOS, t));

function mostrarLocais(maplibregl, mapa, locais) {
  const visiveis = new Set(pedidos.length ? pedidos : Object.keys(TIPOS));
  if (locais.length === 0) return visiveis;
  const filtro = () => ["in", ["get", "tipo"], ["literal", [...visiveis]]];
  const popup = new maplibregl.Popup({ maxWidth: "280px" });
  const abrir = f => popup.setLngLat(f.geometry.coordinates).setDOMContent(ficha(f.properties)).addTo(mapa);

  // setStyle com diff: false (troca de área ou de tema) apaga fontes e camadas; recoloca a cada estilo novo.
  function camadas() {
    if (mapa.getSource("locais")) return;
    mapa.addSource("locais", { type: "geojson", data: { type: "FeatureCollection", features: locais } });
    mapa.addLayer({
      id: "locais", type: "circle", source: "locais", filter: filtro(),
      paint: {
        "circle-radius": ["interpolate", ["linear"], ["zoom"], 9, 3, 15, 7],
        "circle-color": ["match", ["get", "tipo"], ...Object.entries(TIPOS).flatMap(([k, t]) => [k, t.cor]), "#888"],
        "circle-stroke-width": 1.5,
        "circle-stroke-color": "#FBF8F2",
      },
    });
    mapa.addLayer({
      id: "locais-nomes", type: "symbol", source: "locais", minzoom: 14, filter: filtro(),
      layout: {
        "text-field": ["get", "nome"], "text-font": ["Noto Sans Regular"], "text-size": 12,
        "text-offset": [0, 0.9], "text-anchor": "top", "text-optional": true,
      },
      paint: {
        "text-color": temaAtual() === "dark" ? "#F4EFE6" : "#1B2230",
        "text-halo-color": temaAtual() === "dark" ? "#1B2230" : "#FBF8F2",
        "text-halo-width": 1.5,
      },
    });
  }
  mapa.on("style.load", camadas);
  mapa.on("click", "locais", e => abrir(e.features[0]));
  mapa.on("mouseenter", "locais", () => { mapa.getCanvas().style.cursor = "pointer"; });
  mapa.on("mouseleave", "locais", () => { mapa.getCanvas().style.cursor = ""; });

  // Lista acessível por teclado: um botão por local leva o mapa até ele.
  const caixa = document.getElementById("locais");
  const tipos = document.getElementById("tipos-locais");
  const lista = document.getElementById("lista-locais");
  const itens = [...locais].sort((a, b) => a.properties.nome.localeCompare(b.properties.nome, "pt-BR")).map(f => {
    const li = document.createElement("li");
    li.dataset.tipo = f.properties.tipo;
    const botao = document.createElement("button");
    botao.type = "button";
    const marca = document.createElement("span");
    marca.className = "marca-local marca-" + f.properties.tipo;
    marca.setAttribute("aria-hidden", "true");
    const detalhe = document.createElement("span");
    detalhe.className = "detalhe-local";
    detalhe.textContent = TIPOS[f.properties.tipo].nome + (f.properties.endereco ? " · " + f.properties.endereco : "");
    botao.append(marca, f.properties.nome, detalhe);
    botao.addEventListener("click", () => {
      mapa.jumpTo({ center: f.geometry.coordinates, zoom: Math.max(mapa.getZoom(), 16) });
      abrir(f);
      document.getElementById("mapa").scrollIntoView({ block: "nearest" });
    });
    li.append(botao);
    return li;
  });
  for (const li of itens) li.hidden = !visiveis.has(li.dataset.tipo);
  lista.replaceChildren(...itens);

  for (const [k, t] of Object.entries(TIPOS)) {
    const total = locais.filter(f => f.properties.tipo === k).length;
    const rotulo = document.createElement("label");
    const marcar = document.createElement("input");
    marcar.type = "checkbox";
    marcar.checked = visiveis.has(k);
    marcar.addEventListener("change", () => {
      marcar.checked ? visiveis.add(k) : visiveis.delete(k);
      for (const id of ["locais", "locais-nomes"]) if (mapa.getLayer(id)) mapa.setFilter(id, filtro());
      for (const li of itens) li.hidden = !visiveis.has(li.dataset.tipo);
    });
    const marca = document.createElement("span");
    marca.className = "marca-local marca-" + k;
    marca.setAttribute("aria-hidden", "true");
    rotulo.append(marcar, marca, `${t.nome} (${total})`);
    tipos.append(rotulo);
  }
  caixa.hidden = false;
  caixa.open = pedidos.length > 0;
  return visiveis;
}

montar();
