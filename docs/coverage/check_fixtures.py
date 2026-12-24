"""Review issue #3 synthetic data with Python's standard library."""
import heapq
import json
from pathlib import Path

if not __debug__:
    raise SystemExit("Run without Python optimization to enable fixture assertions.")

HERE = Path(__file__).resolve().parent
region = json.loads((HERE / "pilot.geojson").read_text())
cases = json.loads((HERE / "cases.json").read_text())
assert region["type"] == "Feature" and region["geometry"]["type"] == "Polygon"
ring, = region["geometry"]["coordinates"]
sides = list(zip(ring, ring[1:]))
xs, ys = zip(*ring)
assert region["id"] == cases["region"]
assert all(-180 <= x <= 180 and -90 <= y <= 90 for x, y in ring)
assert region["bbox"] == [min(xs), min(ys), max(xs), max(ys)]
assert ring[0] == ring[-1] and len(set(map(tuple, ring))) == len(ring) - 1
assert sum(x*v - u*y for (x, y), (u, v) in sides) > 0


def covered(point):
    x, y = point
    inside = False
    for (a, b), (c, d) in sides:
        if min(a, c) <= x <= max(a, c) and min(b, d) <= y <= max(b, d):
            if abs((x-a)*(d-b) - (y-b)*(c-a)) < 1e-12:
                return True
        if (b > y) != (d > y) and x < a + (y-b)*(c-a)/(d-b):
            inside = not inside
    return inside


for case in cases["point_cases"]:
    x, y = case["point"]
    in_box = min(xs) <= x <= max(xs) and min(ys) <= y <= max(ys)
    actual = covered([x, y])
    assert (in_box, actual) == (case["bbox"], case["covered"]), case
    print(case["id"], in_box, actual)

segment = cases["segment_case"]
start, end = segment["from"], segment["to"]
mid = [(a+b)/2 for a, b in zip(start, end)]
assert all(abs(x-y) < 1e-10 for x, y in zip(mid, segment["midpoint"]))
assert covered(start) and covered(end) and not covered(mid)
assert segment["expected"] == "OUTSIDE_COVERAGE"
print("segment", segment["expected"])

graph = cases["synthetic_car_graph"]


def shortest(start, end):
    queue = [(0, [start])]
    visited = set()
    while queue:
        cost, path = heapq.heappop(queue)
        if path[-1] == end:
            return path, cost
        # Arriving from another road can change which turns are legal.
        state = tuple(path[-2:])
        if state in visited:
            continue
        visited.add(state)
        for a, b, weight in graph["directed_edges"]:
            assert weight > 0
            if a == path[-1] and path[-2:] + [b] not in graph["forbidden_turns"]:
                heapq.heappush(queue, (cost + weight, path + [b]))
    return None, None


for route in graph["routes"]:
    actual = shortest(route["from"], route["to"])
    assert actual == (route["path"], route["cost"]), route
    print(route["id"], actual)
