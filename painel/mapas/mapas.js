// Mapa offline: recortes .pmtiles servidos pelo Caddy, lidos aos pedaços (Range) pelo navegador.
// Bibliotecas, fontes e ícones vêm de /mapas/arquivos/, baixados por ferramentas/lampiao-mapas.
const BASE = new URL("/mapas/arquivos/", location.origin).href;
const seletor = document.getElementById("area");
const estado = document.getElementById("estado");
const escuro = matchMedia("(prefers-color-scheme: dark)");

function avisar(texto) {
  estado.textContent = texto;
}

async function lerAreas() {
  const r = await fetch(BASE + "areas.json", { cache: "no-store" });
  if (!r.ok) throw new Error(r.status);
  const areas = await r.json();
  if (!Array.isArray(areas)) throw new Error("formato");
  return areas.filter(a => a && typeof a.nome === "string" &&
    typeof a.arquivo === "string" && /^[a-z0-9-]+\.pmtiles$/.test(a.arquivo));
}

function estilo(area) {
  const tema = escuro.matches ? "dark" : "light";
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
  let areas, maplibregl;
  try {
    areas = await lerAreas();
    maplibregl = await import(BASE + "lib/maplibre-gl.mjs");
    if (typeof pmtiles === "undefined" || typeof basemaps === "undefined") throw new Error("bibliotecas");
  } catch {
    avisar("Nenhum mapa baixado ainda. O passo a passo está na documentação do Lampião.");
    seletor.replaceChildren(new Option("Sem mapas"));
    return;
  }
  if (areas.length === 0) {
    avisar("Nenhum mapa baixado ainda.");
    seletor.replaceChildren(new Option("Sem mapas"));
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

  const mapa = new maplibregl.Map({ container: "mapa", style: estilo(areas[0]), maxZoom: 18 });
  mapa.addControl(new maplibregl.NavigationControl());
  mapa.addControl(new maplibregl.GeolocateControl({ trackUserLocation: true }));
  mapa.addControl(new maplibregl.ScaleControl({ unit: "metric" }));
  mapa.on("error", e => {
    console.error(e.error);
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
    mapa.setStyle(estilo(areas[i]));
    enquadrar(i);
  });
  escuro.addEventListener("change", () => mapa.setStyle(estilo(areas[Number(seletor.value)])));
  enquadrar(0);
}

montar();
