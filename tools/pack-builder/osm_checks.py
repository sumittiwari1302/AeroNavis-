"""Isolated OSM compiler regressions. Run with requirements-osm.txt installed."""

import base64
import json
import sqlite3
import tempfile
import unittest
import zipfile
from datetime import date
from pathlib import Path

import mapbox_vector_tile
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import padding
from defusedxml import ElementTree
from osm_region import build, context_features, direction, graph_from_osm, mercator

XML = """<osm version="0.6">
<bounds minlon="77.234" minlat="28.610" maxlon="77.244" maxlat="28.618"/>
<node id="1" lat="28.611" lon="77.235"/>
<node id="2" lat="28.612" lon="77.235"/>
<node id="3" lat="28.612" lon="77.236"/>
<node id="4" lat="28.613" lon="77.235"/>
<way id="10"><nd ref="1"/><nd ref="2"/><tag k="highway" v="primary"/></way>
<way id="20"><nd ref="3"/><nd ref="2"/><tag k="highway" v="primary"/><tag k="oneway" v="-1"/></way>
<way id="30"><nd ref="2"/><nd ref="4"/><tag k="highway" v="secondary"/></way>
<relation id="100">
<member type="way" role="from" ref="10"/><member type="node" role="via" ref="2"/>
<member type="way" role="to" ref="20"/>
<tag k="type" v="restriction"/><tag k="restriction" v="no_right_turn"/>
</relation></osm>"""


class OsmRegionTests(unittest.TestCase):
    def graph(self, text):
        return graph_from_osm(ElementTree.fromstring(text), "test")[0]

    def test_direction_distance_and_restrictions(self):
        graph = self.graph(XML)
        first, reverse, _ = graph["edges"]
        self.assertAlmostEqual(111.195, first["distance_m"], places=2)
        self.assertFalse(first["one_way"])
        self.assertEqual(
            ("2", "3", True), (reverse["from"], reverse["to"], reverse["one_way"])
        )
        self.assertEqual([("1", "2", "3")], graph["forbidden_turns"])
        only = self.graph(XML.replace("no_right_turn", "only_right_turn"))
        self.assertEqual([("1", "2", "1"), ("1", "2", "4")], only["forbidden_turns"])

    def test_unsupported_turn_stops_compilation(self):
        with self.assertRaises(ValueError):
            self.graph(XML.replace('type="node" role="via"', 'type="way" role="via"'))

    def test_restricted_and_unsupported_roads(self):
        for key, value in [
            ("access", "private"),
            ("motor_vehicle", "destination"),
            ("oneway", "reversible"),
            ("vehicle:conditional", "yes @ (Mo-Fr)"),
            ("highway", "footway"),
        ]:
            self.assertIsNone(direction({"highway": "primary", key: value}))
        self.assertEqual(1, direction({"highway": "primary", "junction": "roundabout"}))

    def test_gap_never_becomes_an_edge(self):
        for ref in ("99", "5"):
            xml = XML.split("<relation")[0].replace(
                '<nd ref="1"/>', f'<nd ref="1"/><nd ref="{ref}"/>'
            )
            graph = self.graph(xml + '<node id="5" lat="30" lon="77.235"/></osm>')
            self.assertNotIn("1", graph["nodes"])

    def test_place_links_are_bounded_and_do_not_add_shortcuts(self):
        xml = XML.replace(
            "</osm>",
            """
            <node id="9" lat="28.61101" lon="77.235">
              <tag k="amenity" v="library"/><tag k="name" v="Central Library"/>
              <tag k="addr:housenumber" v="12"/><tag k="addr:street" v="Park Road"/>
            </node>
            <node id="10" lat="28.6179" lon="77.243">
              <tag k="amenity" v="hospital"/><tag k="name" v="Distant"/>
            </node>
            <node id="11" lat="28.611" lon="77.235">
              <tag k="shop" v="bakery"/><tag k="access" v="private"/><tag k="name" v="Private"/>
            </node>
            <way id="12"><nd ref="1"/><nd ref="2"/><nd ref="3"/><nd ref="1"/>
              <tag k="building" v="yes"/></way>
            </osm>""",
        )
        graph = self.graph(xml)
        buildings, places = context_features(
            ElementTree.fromstring(xml), graph, (77.234, 28.610, 77.244, 28.618)
        )
        self.assertEqual(len(buildings), 1)
        self.assertEqual(len(places), 2)
        self.assertEqual(
            graph["junctions"]["1"]["listings"], ["Central Library · 12 Park Road"]
        )
        self.assertEqual(graph["edges"], self.graph(XML)["edges"])

    def test_package_signature_and_tile_coordinates(self):
        with tempfile.TemporaryDirectory() as tmp:
            xml = Path(tmp) / "test.osm"
            xml.write_text(XML)
            output = Path(tmp) / "lab"
            build(xml, output, date(2026, 12, 31))
            key = serialization.load_der_public_key(
                base64.b64decode((output / "publisher.spki").read_bytes())
            )
            with zipfile.ZipFile(next(output.rglob("pack.zip"))) as z:
                raw = z.read("manifest.json")
                key.verify(
                    base64.b64decode(z.read("manifest.sig")),
                    raw,
                    padding.PKCS1v15(),
                    hashes.SHA256(),
                )
                self.assertIn("osm_sha256", json.loads(raw)["component_versions"])
                db = sqlite3.connect(":memory:")
                self.addCleanup(db.close)
                db.deserialize(z.read("tiles.mbtiles"))
                for zoom in range(14, 17):
                    x, y = mercator((77.235, 28.611), zoom)
                    row = db.execute(
                        "SELECT tile_data FROM tiles WHERE zoom_level=? AND tile_column=? AND tile_row=?",
                        (zoom, int(x), (1 << zoom) - 1 - int(y)),
                    ).fetchone()
                    features = mapbox_vector_tile.decode(
                        row[0], default_options={"y_coord_down": True}
                    )["roads"]["features"]
                    point = features[0]["geometry"]["coordinates"][0]
                    self.assertAlmostEqual(point[0], 4096 * (x - int(x)), delta=1)
                    self.assertAlmostEqual(point[1], 4096 * (y - int(y)), delta=1)


if __name__ == "__main__":
    unittest.main()
