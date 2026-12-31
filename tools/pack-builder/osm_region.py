"""Build a bounded Delhi development region from an offline OSM API 0.6 snapshot."""

from __future__ import annotations

import argparse
import base64
import hashlib
import json
import math
import sqlite3
import tempfile
import zipfile
from collections import defaultdict
from datetime import date
from itertools import pairwise
from pathlib import Path

import mapbox_vector_tile
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import padding, rsa
from defusedxml import ElementTree
from pack_builder import INDIA_FORMAT, build_deterministic_pack, write_india_archive
from shapely.affinity import affine_transform
from shapely.geometry import LineString, Point, Polygon, box

REGION = "in-del-pragati-lab"
EXTENDED = (77.230, 28.608, 77.250, 28.624)
BOUNDS = (77.234, 28.610, 77.244, 28.618)
CREDITS = (
    "© OpenStreetMap contributors · ODbL 1.0 · https://www.openstreetmap.org/copyright"
)
ROADS = {
    "primary",
    "secondary",
    "tertiary",
    "residential",
    "unclassified",
    "living_street",
    "primary_link",
    "secondary_link",
    "tertiary_link",
}


def tags(element):
    return {t.attrib["k"]: t.attrib["v"] for t in element.findall("tag")}


def direction(info):
    """Return forward, reverse or both. Omit unsupported access profiles."""
    if info.get("highway") not in ROADS or info.get("area") == "yes":
        return None
    if any(k in info for k in ("construction", "proposed", "ford")):
        return None
    for key, value in info.items():
        if key.split(":")[0] in {"access", "vehicle", "motor_vehicle", "motorcar"} and (
            ":" in key or value not in {"yes", "permissive", "designated"}
        ):
            return None
        if key.startswith("oneway:") and key != "oneway:bicycle":
            return None
    default = "yes" if info.get("junction") == "roundabout" else "no"
    return {"yes": 1, "true": 1, "1": 1, "-1": -1, "no": 0, "false": 0, "0": 0}.get(
        info.get("oneway", default)
    )


def distance(a, b):
    lon, lat = map(math.radians, a)
    x, y = map(math.radians, b)
    h = (
        math.sin((y - lat) / 2) ** 2
        + math.cos(lat) * math.cos(y) * math.sin((x - lon) / 2) ** 2
    )
    return round(12742000 * math.asin(math.sqrt(h)), 3)


def restrictions(root, arcs):
    """Reject ambiguous/via-way restrictions instead of silently legalizing a turn."""
    banned = set()
    for relation in root.findall("relation"):
        info = tags(relation)
        if not info.get("type", "").startswith("restriction"):
            continue
        members = relation.findall("member")
        refs = {m.attrib["role"]: m.attrib["ref"] for m in members}
        if not any(m.get("type") == "way" and m.get("ref") in arcs for m in members):
            continue
        kind = info.get("restriction", "")
        if (
            len(members) != 3
            or set(refs) != {"from", "via", "to"}
            or any(
                m.get("type") != ("node" if m.get("role") == "via" else "way")
                for m in members
            )
            or "except" in info
            or any(k.startswith("restriction:") for k in info)
            or kind
            not in {
                "no_left_turn",
                "no_right_turn",
                "no_straight_on",
                "no_u_turn",
                "only_left_turn",
                "only_right_turn",
                "only_straight_on",
            }
        ):
            raise ValueError("Unsupported restriction " + relation.attrib["id"])
        via = refs["via"]
        incoming = {a for a, b in arcs.get(refs["from"], ()) if b == via}
        targets = {b for a, b in arcs.get(refs["to"], ()) if a == via}
        if len(incoming) != 1 or len(targets) != 1:
            raise ValueError(
                "Ambiguous or incomplete restriction " + relation.attrib["id"]
            )
        if kind.startswith("only_"):
            targets = {
                b for edges in arcs.values() for a, b in edges if a == via
            } - targets
        banned.update((a, via, b) for a in incoming for b in targets)
    return sorted(banned)


def graph_from_osm(root, version, bounds=BOUNDS):
    west, south, east, north = bounds
    nodes = {}
    for n in root.findall("node"):
        x, y = float(n.attrib["lon"]), float(n.attrib["lat"])
        if (
            west <= x <= east
            and south <= y <= north
            and not {"barrier", "ford"} & tags(n).keys()
        ):
            nodes[n.attrib["id"]] = (x, y)
    arcs = defaultdict(list)
    names = defaultdict(set)
    edges = []
    lines = []
    for way in root.findall("way"):
        info = tags(way)
        mode = direction(info)
        if mode is None:
            continue
        refs = [n.attrib["ref"] for n in way.findall("nd")]
        if mode == -1:
            refs.reverse()
        label = info.get("name:en") or info.get("name") or info.get("ref")
        for a, b in pairwise(refs):
            # Never bridge a missing, restricted or out-of-bounds geometry node.
            if a not in nodes or b not in nodes:
                continue
            metres = distance(nodes[a], nodes[b])
            if metres <= 0:
                raise ValueError("Coincident road vertices")
            for node in (a, b):
                names[node].add(label or "")
            cue = "Follow " + label if label else "Continue on the road"
            edge = {
                "from": a,
                "to": b,
                "one_way": bool(mode),
                "distance_m": metres,
                "road_class": info["highway"],
                "instruction": cue,
                "car_allowed": True,
            }
            arcs[way.attrib["id"]].append((a, b))
            if not mode:
                edge["reverse_instruction"] = cue
                arcs[way.attrib["id"]].append((b, a))
            edges.append(edge)
            lines.append((nodes[a], nodes[b], label or "", info["highway"]))
    if not edges:
        raise ValueError("No supported roads inside Delhi pilot bounds")
    junctions = {
        n: {
            "lon": nodes[n][0],
            "lat": nodes[n][1],
            "label": " / ".join(sorted(names[n] - {""})) or f"Road point {n}",
        }
        for n in sorted(names)
    }
    return {
        "region_id": REGION,
        "version": version,
        "nodes": list(junctions),
        "junctions": junctions,
        "edges": edges,
        "forbidden_turns": restrictions(root, arcs),
    }, lines


def mercator(point, z):
    lon, lat = point
    scale = 2**z
    return (
        (lon + 180) / 360 * scale,
        (1 - math.asinh(math.tan(math.radians(lat))) / math.pi) / 2 * scale,
    )


def context_features(root, graph, bounds):
    """Attach nearby mapped names to road points without creating car edges."""
    coverage = box(*bounds)
    points = {
        e.attrib["id"]: (float(e.attrib["lon"]), float(e.attrib["lat"]))
        for e in root.findall("node")
    }
    buildings = []
    places = []
    buckets = defaultdict(list)
    for node, loc in graph["junctions"].items():
        buckets[int(loc["lon"] * 1000), int(loc["lat"] * 1000)].append(
            (node, (loc["lon"], loc["lat"]))
        )

    def add(point, info):
        if not coverage.covers(Point(point)) or info.get("access") in {"private", "no"}:
            return
        address = " ".join(
            info.get("addr:" + k, "")
            for k in ("housenumber", "street", "place", "postcode")
        ).strip()
        name = info.get("name:en") or info.get("name") or ""
        if not info.get("addr:housenumber") and not name:
            return
        if not any(
            k in info
            for k in (
                "amenity",
                "tourism",
                "shop",
                "office",
                "leisure",
                "railway",
                "building",
                "addr:housenumber",
            )
        ):
            return
        label = " · ".join(filter(None, [name, address]))
        if len(label.encode("utf-16-le")) > 360 or not label.isprintable():
            return
        places.append((point, label))
        x, y = (int(v * 1000) for v in point)
        candidates = sorted(
            (distance(point, xy), node)
            for i in range(x - 1, x + 2)
            for j in range(y - 1, y + 2)
            for node, xy in buckets[i, j]
        )
        if (
            not candidates
            or candidates[0][0] > 75
            or (len(candidates) > 1 and candidates[1][0] - candidates[0][0] < 2)
        ):
            return
        listings = graph["junctions"][candidates[0][1]].setdefault("listings", [])
        if label not in listings and len(listings) < 64:
            listings.append(label)

    for node in root.findall("node"):
        add(points[node.attrib["id"]], tags(node))
    for way in root.findall("way"):
        info = tags(way)
        refs = [n.attrib["ref"] for n in way.findall("nd")]
        if len(refs) < 4 or refs[0] != refs[-1] or not all(n in points for n in refs):
            continue
        polygon = Polygon([points[n] for n in refs])
        if not polygon.is_valid or not coverage.covers(polygon):
            continue
        if info.get("building") not in (None, "no"):
            buildings.append(list(polygon.exterior.coords))
        add(polygon.representative_point().coords[0], info)
    return buildings, places


def write_tiles(path, lines, bounds, buildings, places):
    db = sqlite3.connect(path)
    try:
        db.executescript("""
        CREATE TABLE metadata(name TEXT PRIMARY KEY, value TEXT);
        CREATE TABLE tiles(zoom_level INTEGER, tile_column INTEGER, tile_row INTEGER, tile_data BLOB,
                           PRIMARY KEY(zoom_level,tile_column,tile_row));
        """)
        meta = {
            "name": REGION,
            "format": "pbf",
            "minzoom": "14",
            "maxzoom": "16",
            "bounds": ",".join(map(str, bounds)),
            "attribution": CREDITS,
            "json": json.dumps(
                {
                    "vector_layers": [
                        {
                            "id": "roads",
                            "fields": {"name": "String", "class": "String"},
                        },
                        {"id": "buildings", "fields": {}},
                        {"id": "places", "fields": {"name": "String"}},
                    ]
                }
            ),
        }
        db.executemany("INSERT INTO metadata VALUES (?,?)", meta.items())
        for z in range(14, 17):
            tiles = defaultdict(list)
            for a, b, label, kind in lines:
                segment = LineString([mercator(a, z), mercator(b, z)])
                x0, y0, x1, y1 = map(math.floor, segment.bounds)
                for x in range(x0, x1 + 1):
                    for y in range(y0, y1 + 1):
                        part = segment.intersection(box(x, y, x + 1, y + 1))
                        if part.geom_type == "LineString" and part.length > 0:
                            # XYZ y grows southward. Quantize after clipping in that same frame.
                            coords = [
                                (round((u - x) * 4096), round((v - y) * 4096))
                                for u, v in part.coords
                            ]
                            if coords[0] == coords[-1]:
                                continue
                            tiles[x, y].append(
                                {
                                    "geometry": LineString(coords),
                                    "properties": {"name": label, "class": kind},
                                }
                            )
            layers = defaultdict(lambda: defaultdict(list))
            for key, features in tiles.items():
                layers[key]["roads"] = features
            for coords in buildings:
                poly = Polygon([mercator(pt, z) for pt in coords])
                x0, y0, x1, y1 = map(math.floor, poly.bounds)
                for x in range(x0, x1 + 1):
                    for y in range(y0, y1 + 1):
                        clipped = poly.intersection(box(x, y, x + 1, y + 1))
                        if (
                            clipped.geom_type in ("Polygon", "MultiPolygon")
                            and clipped.area * 4096**2 >= 4
                        ):
                            geom = affine_transform(
                                clipped, [4096, 0, 0, 4096, -4096 * x, -4096 * y]
                            )
                            layers[x, y]["buildings"].append(
                                {"geometry": geom, "properties": {}}
                            )
            for point, name in places:
                u, v = mercator(point, z)
                x, y = int(u), int(v)
                layers[x, y]["places"].append(
                    {
                        "geometry": Point((u - x) * 4096, (v - y) * 4096),
                        "properties": {"name": name},
                    }
                )
            for (x, y), contents in sorted(layers.items()):
                data = mapbox_vector_tile.encode(
                    [
                        {"name": key, "features": features}
                        for key, features in contents.items()
                    ],
                    default_options={
                        "extents": 4096,
                        "y_coord_down": True,
                    },
                )
                if not any(
                    layer["features"]
                    for layer in mapbox_vector_tile.decode(data).values()
                ):
                    raise ValueError("Empty encoded road tile")
                db.execute(
                    "INSERT INTO tiles VALUES (?,?,?,?)", (z, x, (1 << z) - 1 - y, data)
                )
        db.commit()
    finally:
        db.close()


class DevelopmentSigner:
    """Single-build test authority. Only the public key leaves memory."""

    def __init__(self):
        self._key = rsa.generate_private_key(public_exponent=65537, key_size=2048)
        self.spki = self._key.public_key().public_bytes(
            serialization.Encoding.DER, serialization.PublicFormat.SubjectPublicKeyInfo
        )
        self.key_id = hashlib.sha256(self.spki).hexdigest()

    def sign(self, payload):
        return base64.b64encode(
            self._key.sign(payload, padding.PKCS1v15(), hashes.SHA256())
        ).decode()

    def verify(self, payload, signature):
        from cryptography.exceptions import InvalidSignature

        try:
            self._key.public_key().verify(
                base64.b64decode(signature, validate=True),
                payload,
                padding.PKCS1v15(),
                hashes.SHA256(),
            )
        except (InvalidSignature, ValueError):
            return False
        return True


def build(source, output, snapshot):
    if source.stat().st_size > 32 * 1024**2:
        raise ValueError("Pilot XML limit is 32 MiB")
    raw = source.read_bytes()
    root = ElementTree.fromstring(raw, forbid_dtd=True)
    envelope = root.find("bounds")
    if (
        root.tag != "osm"
        or root.get("version") != "0.6"
        or envelope is None
        or tuple(
            float(envelope.attrib[k]) for k in ("minlon", "minlat", "maxlon", "maxlat")
        )
        not in (BOUNDS, EXTENDED)
    ):
        raise ValueError("Expected the Delhi pilot OSM 0.6 bounding box")
    version = snapshot.strftime("%Y.%m.%d")
    bounds = tuple(
        float(envelope.attrib[k]) for k in ("minlon", "minlat", "maxlon", "maxlat")
    )
    graph, lines = graph_from_osm(root, version, bounds)
    buildings, places = context_features(root, graph, bounds)
    signer = DevelopmentSigner()
    w, s, e, n = bounds
    metadata = {
        "region_id": REGION,
        "graph_format": INDIA_FORMAT,
        "version": version,
        "source_date": snapshot.isoformat(),
        "release_sequence": 1,
        "minimum_app_version": "0.1.0",
        "component_versions": {
            "osm_sha256": hashlib.sha256(raw).hexdigest(),
            "graph_builder": "delhi-lab-1",
        },
        "coverage_polygon": [[[w, s], [e, s], [e, n], [w, n], [w, s]]],
    }
    output.mkdir()
    folder = output / REGION / version
    folder.mkdir(parents=True)
    archive = folder / "pack.zip"
    with tempfile.TemporaryDirectory() as tmp:
        inputs = Path(tmp) / "assets"
        inputs.mkdir()
        (inputs / "graph.json").write_text(
            json.dumps(graph, sort_keys=True), encoding="utf-8"
        )
        (inputs / "ATTRIBUTION.txt").write_text(CREDITS, encoding="utf-8")
        write_tiles(inputs / "tiles.mbtiles", lines, bounds, buildings, places)
        pack = build_deterministic_pack(inputs, Path(tmp) / "pack", metadata, signer)
        digest = write_india_archive(pack, archive, signer)
        expanded = sum(f.stat().st_size for f in pack.iterdir())
    entry = {
        "region_id": REGION,
        "name": "Delhi lab · partial roads",
        "state_or_ut": "Delhi",
        "kind": "CITY",
        "version": version,
        "sequence": 1,
        "download_url": "https://example.invalid",
        "archive_bytes": archive.stat().st_size,
        "sha256": digest,
        "expanded_bytes": expanded,
        "bbox": {"min_lon": w, "min_lat": s, "max_lon": e, "max_lat": n},
    }
    with zipfile.ZipFile(output / "catalog.zip", "x") as catalog:
        catalog.writestr("all_india_regions.json", json.dumps({"regions": [entry]}))
    (output / "publisher.spki").write_bytes(base64.b64encode(signer.spki))
    return entry


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("source", type=Path)
    parser.add_argument("output", type=Path)
    parser.add_argument("--snapshot-date", required=True, type=date.fromisoformat)
    args = parser.parse_args()
    print(json.dumps(build(args.source, args.output, args.snapshot_date), indent=2))
