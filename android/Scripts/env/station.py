"""Lumiere's space station: an observation lounge in low orbit, modelled and lit, rendered from its back row.

    Blender -b --python station.py -- preview OUT  (PANO=ahead PANO_SKY=orbit.jpg PANO_SKY_ROLL=28 for the 360 picture)

Built round its screen, 4 m across on the forward bulkhead (the Quest's Space Station place); the sizes
are how near you sit. The planet is the point (the user's words, 2026-11-15: "very visible"): from 400 km
its edge is 20 degrees below the eye line, and the old module's windows stopped at 16, so it never showed.
Now the whole left side is glass from the deck up over the crown, with a wide glass floor beside you, and
the view is banked (PANO_SKY_ROLL) so the planet rises above your eyes on the left and fills what's below.
The room is a lounge, not a lab: walnut panelling and a leather sofa down the right, warm cove light
along the deck and crown, brushed ribs, a plant by the screen, the hatch behind you with a photo taped by
it, a laptop on its arm, and a notebook, a pen and a water pouch drifting free.

Frame: the origin on the deck under the screen's middle, the screen's face at z = 0, x to your left, z
toward the screen.
"""
import sys
import os
import math
import json
import random

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from envkit import *  # noqa: E402,F401,F403
from envkit import _mesh_object  # noqa: E402,F401
import bmesh  # noqa: E402
from mathutils import Vector, Matrix  # noqa: E402
from cinema import rod  # noqa: E402
from finishes import fabric, metal, leather, carpet, wood, glaze, grade  # noqa: E402
from plants import bush, leaf_material  # noqa: E402

SCREEN_W = 4.0
SCREEN_H = SCREEN_W * 9 / 16
SCREEN_MID = 1.5
SCREEN_FACE = -0.005        # the screen's face, in its surround on the bulkhead
DEGREES = [55, 70, 85, 100, 115]
DISTANCES = [SCREEN_W / (2 * math.tan(math.radians(d / 2))) for d in DEGREES]
BACK = -6.4
HALF = 2.3
HEIGHT = 3.0
QUICK = os.environ.get("QUALITY", "final") == "quick"
RES = (960, 540) if QUICK else (1600, 900)
EYE = 1.2


def glass(name, tint=(0.92, 0.96, 1.0), sheen=0.07):
    """A window: the view straight through (camera rays still see the sky), a faint reflection of the room."""
    m = bpy.data.materials.new(name)
    m.use_nodes = True
    nt = m.node_tree
    for x in list(nt.nodes):
        if x.type != 'OUTPUT_MATERIAL': nt.nodes.remove(x)
    tr = nt.nodes.new("ShaderNodeBsdfTransparent"); tr.inputs[0].default_value = (*tint, 1)
    gl = nt.nodes.new("ShaderNodeBsdfGlossy"); gl.inputs["Roughness"].default_value = 0.03
    mix = nt.nodes.new("ShaderNodeMixShader"); mix.inputs[0].default_value = sheen
    nt.links.new(tr.outputs[0], mix.inputs[1]); nt.links.new(gl.outputs[0], mix.inputs[2])
    nt.links.new(mix.outputs[0], nt.nodes["Material Output"].inputs["Surface"])
    return m


def materials():
    M = {}
    M["hull"] = fabric("panel", (0.46, 0.44, 0.42), sheen=0.2, channels=1.5)
    M["frame"] = metal("frame", (0.36, 0.36, 0.38), rough=0.35)
    M["dark"] = leather("dark", (0.035, 0.035, 0.04), coat=0.2)
    M["deck"] = carpet("decking", (0.12, 0.115, 0.115), (0.17, 0.16, 0.16), pitch=0.5)
    M["walnut"] = wood("walnut", (0.30, 0.16, 0.075), (0.12, 0.06, 0.028), scale=1.6, gloss=0.7)
    M["leather"] = leather("leather", (0.36, 0.16, 0.07), coat=0.35)
    M["rail"] = metal("rail", (0.72, 0.70, 0.66), rough=0.15)
    M["pot"] = glaze("pot", (0.75, 0.72, 0.66))
    M["blue"] = material("velcro", (0.10, 0.18, 0.35), rough=0.8)
    M["green"] = leaf_material("leaf", (0.06, 0.19, 0.045))
    M["stem"] = material("stem", (0.08, 0.10, 0.04), rough=0.7)
    M["soil"] = material("soil", (0.025, 0.018, 0.012), rough=1)
    M["laptop"] = material("laptop", (0.15, 0.15, 0.16), rough=0.3)
    M["paper"] = material("paper", (0.85, 0.84, 0.80), rough=0.9)
    M["pouch"] = material("pouch", (0.55, 0.60, 0.70), rough=0.3)
    M["photo"] = textured("photo", (0.55, 0.45, 0.35), (0.25, 0.35, 0.50), "carpet", scale=20, rough=0.4)
    M["glass"] = glass("window")
    M["floorglass"] = glass("floorglass", (0.85, 0.9, 0.95), 0.1)
    M["screen"] = lamp("screen", (0.05, 0.05, 0.055))
    M["cove"] = lamp("cove", (1.0, 0.62, 0.32))
    M["status"] = glow("statusg", (0.2, 1.0, 0.5))
    M["statusr"] = glow("statusr", (1.0, 0.25, 0.1))
    M["laptopscreen"] = glow("laptopscreen", (0.45, 0.6, 0.9))
    return M


def section(t):
    """The module's cross-section, round from the deck's left edge up over and down to its right: (x, y) at t 0..1."""
    # A rounded rectangle: straight walls, a curved crown, the deck flat between.
    pts = [(HALF, 0.0), (HALF, 1.9)]
    for i in range(1, 12):
        a = math.pi * i / 12
        pts.append((HALF * math.cos(a), 1.9 + (HEIGHT - 1.9) * math.sin(a)))
    pts += [(-HALF, 1.9), (-HALF, 0.0)]
    return pts


GLASS_X = 0.25       # the left of the module is glass wherever it is further left than this
FLOOR_X = 0.35       # and so is the deck
VIEW_BAYS = 5        # every bay but the last, by the hatch


def quad(name, pts, mat, thick=0.0):
    bm = bmesh.new()
    bm.faces.new([bm.verts.new(P(*p)) for p in pts])
    o = _mesh_object(name, bm, mat)
    if thick: o.modifiers.new("t", 'SOLIDIFY').thickness = thick
    return o


def build(M):
    hull, things, glows = [], [], []
    ribs = [0.08 - 1.1 * i for i in range(7)]
    ring = section(0)
    for z in ribs:
        for (x0, y0), (x1, y1) in zip(ring, ring[1:]):
            hull.append(rod("rib", (x0 * 0.98, y0, z), (x1 * 0.98, y1, z), 0.05 if min(x0, x1) < GLASS_X else 0.035, M["frame"], sides=8))
    for i, (za, zb) in enumerate(zip(ribs, ribs[1:])):
        for (x0, y0), (x1, y1) in zip(ring, ring[1:]):
            corners = [(x0, y0, za - 0.05), (x1, y1, za - 0.05), (x1, y1, zb + 0.05), (x0, y0, zb + 0.05)]
            if i < VIEW_BAYS and min(x0, x1) >= GLASS_X - 1e-3:
                hull.append(quad("window", corners, M["glass"]))        # the view
                continue
            right_wall = abs(x0 - x1) < 1e-3 and x0 < 0
            if right_wall:
                # Walnut to shoulder height, a porthole band above it in bays 1 and 2, panel to the crown.
                lo, hi = (0.95, 1.75) if i in (1, 2) else (1.1, 1.1)
                for ya, yb, mat in ((0.0, 1.1 if lo == hi else lo, M["walnut"]), (hi, 1.9, M["hull"])):
                    hull.append(panel("wall", x0 + 0.04, 1, [(za - 0.06, ya), (za - 0.06, yb), (zb + 0.06, yb), (zb + 0.06, ya)], 0.04, mat, bevel=0.01, segments=1))
                if lo != hi:
                    hull.append(quad("porthole", [(x0, lo, za - 0.06), (x0, hi, za - 0.06), (x0, hi, zb + 0.06), (x0, lo, zb + 0.06)], M["glass"]))
                    for y in (lo, hi):
                        hull.append(panel("sill", x0, 1, [(za - 0.06, y - 0.04), (za - 0.06, y + 0.04), (zb + 0.06, y + 0.04), (zb + 0.06, y - 0.04)], 0.09, M["walnut"]))
                continue
            hull.append(quad("panel", corners, M["hull"], 0.04))
    # The deck: dark plates to the glass, the glass floor beside you on mullions, and deck again by the hatch.
    view_end = ribs[VIEW_BAYS]
    hull.append(box("deck", (-HALF, -0.05, BACK), (FLOOR_X, 0.0, 0.1), M["deck"]))
    hull.append(box("deckaft", (FLOOR_X, -0.05, BACK), (HALF, 0.0, view_end), M["deck"]))
    hull.append(quad("floorglass", [(FLOOR_X, -0.01, 0.1), (HALF, -0.01, 0.1), (HALF, -0.01, view_end), (FLOOR_X, -0.01, view_end)], M["floorglass"]))
    for x in (FLOOR_X, (FLOOR_X + HALF) / 2, HALF):
        hull.append(box("mullion", (x - 0.03, -0.06, view_end), (x + 0.03, 0.0, 0.1), M["frame"]))
    for z in ribs[:VIEW_BAYS + 1]:
        hull.append(box("mullion", (FLOOR_X, -0.06, z - 0.03), (HALF, 0.0, z + 0.03), M["frame"]))
    # Cove light: a warm strip along the deck's edge on both sides, and one along the crown's right shoulder.
    glows.append(box("cove", (FLOOR_X - 0.02, 0.0, view_end), (FLOOR_X + 0.02, 0.02, 0.0), M["cove"]))
    glows.append(box("cove", (-HALF + 0.05, 0.0, BACK + 0.1), (-HALF + 0.09, 0.03, 0.0), M["cove"]))
    area("coveright", (-HALF + 0.3, 0.08, (BACK + 0.0) / 2), abs(BACK) - 0.4, 60, (1.0, 0.62, 0.32), aim=(-HALF + 0.3, 2.0, BACK / 2), size_y=0.05)
    area("coveleft", (FLOOR_X, 0.08, view_end / 2), abs(view_end), 25, (1.0, 0.62, 0.32), aim=(0.0, 2.0, view_end / 2), size_y=0.05)
    glows.append(box("cove", (-1.25, 2.76, BACK + 0.2), (-1.19, 2.78, -0.2), M["cove"]))
    area("crown", (-1.2, 2.7, BACK / 2), abs(BACK) - 0.6, 90, (1.0, 0.68, 0.40), aim=(0.2, 0.0, BACK / 2), size_y=0.06)
    # The forward bulkhead: the screen in a dark surround; the aft bulkhead with the hatch, lit warm.
    hull.append(back_panel("bulkhead", 0.1, -1, ring, 0.05, M["walnut"]))
    hull.append(box("surround", (-SCREEN_W / 2 - 0.12, SCREEN_MID - SCREEN_H / 2 - 0.12, 0.0), (SCREEN_W / 2 + 0.12, SCREEN_MID + SCREEN_H / 2 + 0.12, 0.05), M["dark"], bevel=0.03, segments=2))
    glows.append(box("screen", (-SCREEN_W / 2, SCREEN_MID - SCREEN_H / 2, SCREEN_FACE), (SCREEN_W / 2, SCREEN_MID + SCREEN_H / 2, 0.0), M["screen"]))
    drawn_screen(SCREEN_W, SCREEN_H, SCREEN_MID, SCREEN_FACE)
    hull.append(back_panel("aft", BACK, 1, ring, 0.05, M["hull"]))
    hull.append(box("hatchring", (-0.75, 0.25, BACK), (0.75, 2.15, BACK + 0.12), M["frame"], bevel=0.08, segments=3))
    hull.append(box("hatch", (-0.6, 0.38, BACK + 0.08), (0.6, 2.02, BACK + 0.16), M["walnut"], bevel=0.06, segments=3))
    hull.append(cylinder("wheel", 0, BACK + 0.22, 0.22, 1.15, 1.2, M["rail"], segments=24))
    glows.append(box("hatchlight", (-0.7, 2.18, BACK + 0.05), (0.7, 2.2, BACK + 0.1), M["cove"]))
    point("hatchlight", (0, 2.1, BACK + 0.3), 15, (1.0, 0.65, 0.38), radius=0.2)
    things.append(box("photo", (0.95, 1.45, BACK + 0.06), (1.2, 1.62, BACK + 0.065), M["photo"]))
    things.append(box("tape", (1.03, 1.6, BACK + 0.066), (1.12, 1.64, BACK + 0.07), M["paper"]))
    for i in range(6):
        glows.append(box("status", (-1.6 + i * 0.12, 2.3, BACK + 0.05), (-1.53 + i * 0.12, 2.36, BACK + 0.06), M["status"] if i % 3 else M["statusr"]))
    # A handrail along the glass at hip height, and along the right wall.
    for x in (HALF - 0.12, -(HALF - 0.12)):
        things.append(rod("handrail", (x, 1.0, -0.3), (x, 1.0, BACK + 0.3), 0.018, M["rail"], sides=8))
        for z in ribs[1:-1]:
            things.append(rod("standoff", (x + (0.07 if x > 0 else -0.07), 1.0, z + 0.1), (x, 1.0, z + 0.1), 0.012, M["rail"], sides=6))
    # A leather sofa down the right wall, facing the view; a low table with a mug.
    sx0, sx1, sz0, sz1 = -HALF + 0.06, -HALF + 0.78, -5.2, -3.4
    things.append(box("sofabase", (sx0, 0.0, sz0), (sx1, 0.24, sz1), M["dark"], bevel=0.02, segments=1))
    things.append(box("seat", (sx0, 0.24, sz0 + 0.04), (sx1, 0.44, sz1 - 0.04), M["leather"], bevel=0.06, segments=3))
    things.append(box("back", (sx0, 0.44, sz0 + 0.04), (sx0 + 0.2, 0.86, sz1 - 0.04), M["leather"], bevel=0.07, segments=3))
    for z in (sz0 + 0.02, sz1 - 0.2):
        things.append(box("arm", (sx0, 0.24, z), (sx1, 0.6, z + 0.18), M["leather"], bevel=0.06, segments=3))
    things.append(cylinder("table", -1.15, -4.3, 0.32, 0.36, 0.40, M["walnut"], segments=32))
    things.append(cylinder("tableleg", -1.15, -4.3, 0.04, 0.0, 0.36, M["rail"], segments=12))
    things.append(cylinder("mug", -1.05, -4.2, 0.045, 0.40, 0.50, M["pot"], segments=16))
    # A plant in the forward right corner.
    things.append(cylinder("pot", -1.85, -0.45, 0.2, 0.0, 0.42, M["pot"], segments=24))
    # A leafy bush (plants.py), in dark soil.
    things.append(cylinder("soil", -1.85, -0.45, 0.185, 0.39, 0.405, M["soil"], segments=24))
    things.append(bush(-1.85, -0.45, 0.40, 0.85, M["green"], M["stem"]))
    # The laptop on its arm by the right portholes.
    lx = -(HALF - 0.1)
    things.append(rod("arm1", (lx, 1.3, -2.2), (lx + 0.5, 1.2, -2.0), 0.02, M["rail"], sides=6))
    things.append(rod("arm2", (lx + 0.5, 1.2, -2.0), (lx + 0.75, 1.15, -1.8), 0.02, M["rail"], sides=6))
    things.append(tilt(box("laptopbase", (lx + 0.6, 1.13, -2.0), (lx + 0.95, 1.15, -1.75), M["laptop"], bevel=0.005, segments=1), 0, (1.14, -1.9)))
    things.append(box("laptoplid", (lx + 0.6, 1.15, -2.02), (lx + 0.95, 1.38, -2.0), M["laptop"]))
    glows.append(box("laptopscreen", (lx + 0.62, 1.17, -1.999), (lx + 0.93, 1.36, -1.995), M["laptopscreen"]))
    # Things drifting free.
    things.append(tilt(box("notebook", (0.9, 1.9, -1.4), (1.12, 1.92, -1.1), M["blue"], bevel=0.004, segments=1), 25, (1.91, -1.25)))
    things.append(rod("pen", (-0.8, 2.2, -2.8), (-0.68, 2.27, -2.7), 0.006, M["laptop"], sides=6))
    bm = bmesh.new()
    bmesh.ops.create_uvsphere(bm, u_segments=12, v_segments=8, radius=0.07)
    bmesh.ops.scale(bm, vec=(1.0, 0.5, 1.4), verts=bm.verts)
    bmesh.ops.translate(bm, vec=P(-1.3, 1.8, -3.4), verts=bm.verts)
    things.append(_mesh_object("pouch", bm, M["pouch"], smooth=True))
    return hull, things, glows


def main():
    mode, out = sys.argv[-2], os.path.abspath(sys.argv[-1])
    os.makedirs(out, exist_ok=True)
    reset(16 if QUICK else 64)
    s = bpy.context.scene
    s.cycles.max_bounces = 4
    s.cycles.diffuse_bounces = 3
    s.cycles.sample_clamp_indirect = 4.0
    # Orbit: black space, the sun through the right windows, the Earth's blue glow up through the left and below.
    s.world.node_tree.nodes["Background"].inputs[0].default_value = (0.0, 0.0, 0.0, 1)
    sun = bpy.data.lights.new("sun", 'SUN'); sun.energy = 2.5; sun.color = (1.0, 0.97, 0.92); sun.angle = math.radians(0.5)
    so = bpy.data.objects.new("sun", sun); bpy.context.collection.objects.link(so)
    so.rotation_mode = 'QUATERNION'; so.rotation_quaternion = (Vector(P(0, 0, 0)) - Vector(P(-1.0, 0.3, -0.3))).to_track_quat('-Z', 'Y')
    # The planet's light: strong and blue up through the glass on the left and the floor, faint on the right.
    area("earthglow", (HALF + 1.2, -0.6, -2.7), 6.0, 520, (0.55, 0.72, 1.0), aim=(-0.5, 1.6, -2.7), size_y=3.0)
    area("earthfloor", (1.4, -1.2, -2.7), 5.0, 180, (0.50, 0.68, 1.0), aim=(1.0, 2.0, -2.7), size_y=1.6)
    M = materials()
    hull, things, glows = build(M)
    groups = {"hull": join(hull, "hull"), "things": join(things, "things")}
    glow_obj = join(glows, "lights")
    log("triangles", {k: triangles([o]) for k, o in groups.items()}, "glows", triangles([glow_obj]))
    exposure = float(os.environ.get("EXPOSURE", "1.0"))
    grade(os.environ.get("PANO_LOOK", "AgX - Medium High Contrast"), exposure)

    def view(k):
        return (0.0, EYE, -DISTANCES[k])
    views = {"ahead": (0, SCREEN_MID, 0), "left": (5, 1.3, -2.0), "right": (-5, 1.3, -2.0), "back": (0, 1.4, -20), "up": (0, 6, -2.3)}
    if mode == "preview":
        for k, aim in views.items():
            preview(view(int(os.environ.get("PANO_SIZE", "2"))), aim, os.path.join(out, k + ".png"), res=RES, samples=24 if QUICK else 64, lens=15)
        return
    eyes = [Vector(P(dx, h, -d + dz)) for d in DISTANCES for dx in (-0.8, 0, 0.8) for h in (1.0, 1.7) for dz in (-0.4, 0.4)]
    occluders = scene_bvh(list(groups.values()) + [glow_obj])
    sizes = {"hull": 4096, "things": 2048}
    if QUICK: sizes = {k: v // 4 for k, v in sizes.items()}
    raw = {n: bake(o, sizes[n], samples=16 if QUICK else 80, eyes=eyes, scene_bvh=occluders) for n, o in groups.items()}
    for n, px in raw.items():
        finish(groups[n], px, out, exposure)
    export(list(groups.values()) + [glow_obj], os.path.join(out, "station.glb"), quality=86)
    with open(os.path.join(out, "station.json"), "w") as f:
        json.dump({"screen": {"width": SCREEN_W, "height": SCREEN_H, "middle": SCREEN_MID}}, f, indent=1)
    for o in bpy.data.objects:
        if o.type == 'LIGHT': o.hide_render = True
    s.cycles.max_bounces = 0
    for k in ("left", "back"):
        preview(view(2), views[k], os.path.join(out, "baked_" + k + ".png"), res=RES, samples=8, lens=15)


if __name__ == "__main__":
    main()
