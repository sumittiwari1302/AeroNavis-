"""Create a test-only routing workload from a local Geofabrik PBF. No map publication."""

import argparse
import hashlib
import heapq
import random
import xml.etree.ElementTree as ET
from collections import defaultdict
from itertools import pairwise
from pathlib import Path

import osmium
from osm_region import direction, graph_from_osm


def extract(source):
    root = ET.Element("osm")
    blocked = set()
    coords = {}
    ways = {}
    relations = []
    for obj in osmium.FileProcessor(source).with_locations():
        if obj.is_node():
            if "barrier" in obj.tags or "ford" in obj.tags:
                blocked.add(str(obj.id))
        elif obj.is_way() and "highway" in obj.tags:
            info = dict(obj.tags)
            mode = direction(info)
            if mode is None:
                continue
            refs = []
            for n in obj.nodes:
                ref = str(n.ref)
                refs.append(ref)
                coords[ref] = (n.lon, n.lat)
            ways[str(obj.id)] = (refs, mode, info)
        elif obj.is_relation() and obj.tags.get("type", "").startswith("restriction"):
            members = [(m.type, m.role, str(m.ref)) for m in obj.members]
            relations.append((str(obj.id), members, dict(obj.tags)))

    # Keep the production importer strict. For the benchmark only, close junctions
    # with unsupported relations and remove entire via ways for multi-way turns.
    kept = {}
    for rid, members, info in relations:
        via = [ref for typ, role, ref in members if role == "via" and typ == "n"]
        refs = {role: ref for typ, role, ref in members if typ == "w"}
        kind = info.get("restriction", "")
        if (
            len(members) == 3
            and len(via) == 1
            and set(refs) == {"from", "to"}
            and "except" not in info
            and not any(k.startswith("restriction:") for k in info)
            and kind
            in {
                "no_left_turn",
                "no_right_turn",
                "no_straight_on",
                "no_u_turn",
                "only_left_turn",
                "only_right_turn",
                "only_straight_on",
            }
        ):
            kept[rid] = (refs["from"], via[0], refs["to"], kind)
        else:
            blocked.update(via)
            if not via:
                for typ, role, ref in members:
                    if typ == "w" and ref in ways:
                        blocked.update(ways[ref][0])

    def neighbors(way, via, incoming):
        if way not in ways:
            return set()
        refs, mode, _ = ways[way]
        out = set()
        for a, b in pairwise(refs):
            if a in blocked or b in blocked:
                continue
            if a == via and (mode <= 0 if incoming else mode >= 0):
                out.add(b)
            if b == via and (mode >= 0 if incoming else mode <= 0):
                out.add(a)
        return out

    # Clipping can invalidate a neighboring mandatory turn. Close to a fixed point.
    while True:
        old = len(blocked)
        for f, v, t, _ in kept.values():
            if len(neighbors(f, v, True)) != 1 or len(neighbors(t, v, False)) != 1:
                blocked.add(v)
        if old == len(blocked):
            break
    for n, (x, y) in coords.items():
        if n not in blocked:
            ET.SubElement(root, "node", id=n, lon=str(x), lat=str(y))
    for wid, (refs, _, info) in ways.items():
        way = ET.SubElement(root, "way", id=wid)
        for ref in refs:
            ET.SubElement(way, "nd", ref=ref)
        for k, v in info.items():
            ET.SubElement(way, "tag", k=k, v=v)
    movements = []
    for rid, (f, v, t, kind) in kept.items():
        if v in blocked:
            continue
        rel = ET.SubElement(root, "relation", id=rid)
        for role, ref in (("from", f), ("via", v), ("to", t)):
            ET.SubElement(
                rel,
                "member",
                role=role,
                ref=ref,
                type="node" if role == "via" else "way",
            )
        ET.SubElement(rel, "tag", k="type", v="restriction")
        ET.SubElement(rel, "tag", k="restriction", v=kind)
        movements.append(
            (
                rid,
                kind,
                next(iter(neighbors(f, v, True))),
                v,
                next(iter(neighbors(t, v, False))),
            )
        )
    print("relations retained / source", len(movements), len(relations), flush=True)
    graph, _ = graph_from_osm(root, "bench", (-180, -90, 180, 90))
    return graph, movements


def reference(adj, bans, start, approach=""):
    """Integer millimetres, one search to many goals, keyed by directed arrival."""
    queue = [(0, approach, start)]
    seen = set()
    goals = {}
    while queue:
        cost, prev, node = heapq.heappop(queue)
        if cost > 21_000_000:
            break
        if (prev, node) in seen:
            continue
        seen.add((prev, node))
        goals.setdefault(node, cost)
        for nxt, length in adj[node].items():
            if (prev, node, nxt) not in bans:
                heapq.heappush(queue, (cost + length, node, nxt))
    return [(start, n, d) for n, d in goals.items() if d >= 20_000_000]


def generate(source, output):
    graph, movements = extract(source)
    adj = defaultdict(dict)
    for e in graph["edges"]:
        a, b = e["from"], e["to"]
        length = round(e["distance_m"] * 1000)
        adj[a][b] = min(adj[a].get(b, length), length)
        if not e["one_way"]:
            adj[b][a] = min(adj[b].get(a, length), length)
    bans = set()
    for rid, kind, a, v, b in movements:
        targets = set(adj[v]) - {b} if kind.startswith("only_") else {b}
        bans.update((a, v, x) for x in targets)
    if bans != set(graph["forbidden_turns"]):
        raise ValueError("Compiled turns disagree with source relations")
    print(
        "nodes, edges, bans",
        len(graph["nodes"]),
        len(graph["edges"]),
        len(bans),
        flush=True,
    )
    rng = random.Random(42)
    starts = sorted(adj)
    rng.shuffle(starts)
    incoming = defaultdict(list)
    for a, exits in adj.items():
        for b in exits:
            incoming[b].append(a)
    queries = []
    reroutes = []
    for start in starts[:150]:
        choices = reference(adj, bans, start)
        if choices:
            queries.append(rng.choice(choices))
        if len(queries) == 50:
            break
    for via in sorted({v for _, v, _ in bans}):
        for approach in sorted(incoming[via]):
            if not any((approach, via, nxt) in bans for nxt in adj[via]):
                continue
            choices = reference(adj, bans, via, approach)
            if choices:
                reroutes.append((*rng.choice(choices), approach))
                break
        if len(reroutes) == 50:
            break
    print("queries", len(queries), flush=True)
    if len(queries) != 50 or len(reroutes) != 50:
        raise ValueError("Insufficient 20 km queries")
    with output.open("x", encoding="utf-8") as out:

        def row(*fields):
            print(*fields, sep="\t", file=out)

        row(
            "source",
            hashlib.sha256(source.read_bytes()).hexdigest(),
            "© OpenStreetMap contributors, ODbL 1.0, Geofabrik",
        )
        for e in graph["edges"]:
            row("edge", e["from"], e["to"], e["distance_m"], int(e["one_way"]))
        for turn in sorted(bans):
            row("ban", *turn)
        for movement in movements:
            row("relation", *movement)
        for q in queries:
            row("query", *q)
        for q in reroutes:
            row("reroute", *q)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("source", type=Path)
    parser.add_argument("output", type=Path)
    args = parser.parse_args()
    generate(args.source, args.output)
