"""Teste do lampiao-locais.py (resposta do Overpass -> locais.json). Roda sem rede:

  python3 ferramentas/teste_locais.py
"""
import importlib.util
import unittest
from pathlib import Path

_spec = importlib.util.spec_from_file_location("locais", Path(__file__).resolve().parent / "lampiao-locais.py")
locais = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(locais)

RESPOSTA = {"elements": [
    {"type": "node", "id": 1, "lat": -23.26, "lon": -47.29,
     "tags": {"amenity": "pharmacy", "name": "Drogaria Centro", "addr:street": "Rua Floriano Peixoto",
              "addr:housenumber": "100", "addr:city": "Cidade", "phone": "+55 11 0000-0000", "opening_hours": "Mo-Sa 08:00-20:00"}},
    {"type": "way", "id": 2, "center": {"lat": -23.27, "lon": -47.30}, "tags": {"amenity": "hospital"}},
    {"type": "node", "id": 3, "lat": -23.25, "lon": -47.28, "tags": {"trade": "building_supplies", "name": "Depósito"}},
    {"type": "node", "id": 1, "lat": -23.26, "lon": -47.29, "tags": {"amenity": "pharmacy"}},  # repetido
    {"type": "relation", "id": 4, "tags": {"amenity": "hospital"}},  # sem centro
    {"type": "node", "id": 5, "lat": -23.2, "lon": -47.2, "tags": {"shop": "bakery"}},  # fora do filtro
]}


class TesteLocais(unittest.TestCase):
    def test_converte(self):
        f = locais.converter(RESPOSTA)["features"]
        self.assertEqual([x["properties"]["tipo"] for x in f], ["farmacia", "hospital", "construcao"])
        p = f[0]["properties"]
        self.assertEqual(p["endereco"], "Rua Floriano Peixoto, 100 - Cidade")
        self.assertEqual(p["horario"], "Mo-Sa 08:00-20:00")
        self.assertEqual(f[0]["geometry"]["coordinates"], [-47.29, -23.26])
        self.assertEqual(f[1]["properties"]["nome"], "Hospital sem nome")
        self.assertEqual(f[1]["properties"]["endereco"], "")

    def test_vazio(self):
        self.assertEqual(locais.converter({"elements": []})["features"], [])


if __name__ == "__main__":
    unittest.main()
