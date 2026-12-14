"""Converte a resposta do Overpass (JSON) em locais.json (GeoJSON) para a página de mapas.

Uso: python3 -I lampiao-locais.py <resposta-overpass.json> <saida.json>
Chamado por lampiao-mapas. Cada local vira um ponto com nome, tipo, endereço,
telefone e horário; vias e relações usam o centro que o Overpass calcula (out center).
"""
import json
import sys

SEM_NOME = {"farmacia": "Farmácia", "hospital": "Hospital", "construcao": "Material de construção"}


def tipo(tags):
    if tags.get("amenity") == "pharmacy":
        return "farmacia"
    if tags.get("amenity") == "hospital" or tags.get("healthcare") == "hospital":
        return "hospital"
    if tags.get("shop") in ("hardware", "doityourself", "building_materials") or tags.get("trade") == "building_supplies":
        return "construcao"
    return None


def converter(resposta):
    locais, vistos = [], set()
    for e in resposta.get("elements", []):
        tags = e.get("tags") or {}
        ponto = e if "lat" in e else e.get("center")
        k = tipo(tags)
        chave = (e.get("type"), e.get("id"))
        if not ponto or not k or chave in vistos:
            continue
        vistos.add(chave)
        rua = ", ".join(x for x in (tags.get("addr:street"), tags.get("addr:housenumber")) if x)
        endereco = " - ".join(x for x in (rua, tags.get("addr:suburb"), tags.get("addr:city")) if x)
        locais.append({
            "type": "Feature",
            "geometry": {"type": "Point", "coordinates": [round(float(ponto["lon"]), 6), round(float(ponto["lat"]), 6)]},
            "properties": {
                "nome": tags.get("name") or SEM_NOME[k] + " sem nome",
                "tipo": k,
                "endereco": endereco,
                "telefone": tags.get("phone") or tags.get("contact:phone") or "",
                "horario": tags.get("opening_hours") or "",
            },
        })
    return {"type": "FeatureCollection", "features": locais}


def main():
    with open(sys.argv[1], encoding="utf-8") as f:
        dados = converter(json.load(f))
    if not dados["features"]:
        sys.exit("O Overpass não devolveu nenhum local; o locais.json anterior foi mantido.")
    with open(sys.argv[2], "w", encoding="utf-8") as f:
        json.dump(dados, f, ensure_ascii=False)
    contagem = {k: sum(x["properties"]["tipo"] == k for x in dados["features"]) for k in SEM_NOME}
    print("Locais:", ", ".join(f"{n} {SEM_NOME[k].lower()}" for k, n in contagem.items()))


if __name__ == "__main__":
    main()
