"""Plants for the rooms: leaves with a true outline, a fold along the midrib, a droop and a ripple,
veins and a waxy sheen, light coming through them when it's behind them, on petioles from a tapered,
gently bent trunk. A fiddle-leaf fig (the cabin) and a leafy bush (the station), each grown from a seed
so every render grows the same plant. The rooms' plants were ellipsoids and icospheres: toys.

Coordinates as envkit's: the seat frame (x left, y up, z ahead) for where things go; leaves are made
in their own frame (base at the origin, midrib along +x, face up +z) and turned into Blender's.
"""
import math
import random
import bpy
import bmesh
from mathutils import Matrix, Vector
from envkit import P, _mesh_object, join


def leaf_material(name, color=(0.045, 0.15, 0.035), vein=(0.12, 0.26, 0.07), light=(0.35, 0.55, 0.12)):
    """A leaf's surface: a glossy, waxy green with a paler midrib and veins (from the leaf's own UVs),
    a little uneven, and a share of translucency, so a leaf with a lamp or a window behind it glows."""
    m = bpy.data.materials.new(name)
    m.use_nodes = True
    nt = m.node_tree
    for n in list(nt.nodes):
        if n.type != 'OUTPUT_MATERIAL': nt.nodes.remove(n)
    out = nt.nodes["Material Output"]
    b = nt.nodes.new("ShaderNodeBsdfPrincipled")
    co = nt.nodes.new("ShaderNodeTexCoord")
    sep = nt.nodes.new("ShaderNodeSeparateXYZ")
    nt.links.new(co.outputs["UV"], sep.inputs["Vector"])

    def op(kind, a, bb=None):
        n = nt.nodes.new("ShaderNodeMath"); n.operation = kind
        for i, v in enumerate((a, bb)):
            if v is None: continue
            if isinstance(v, (int, float)): n.inputs[i].default_value = v
            else: nt.links.new(v, n.inputs[i])
        return n.outputs[0]
    u, v = sep.outputs["X"], sep.outputs["Y"]
    across = op('ABSOLUTE', op('SUBTRACT', v, 0.5))                # 0 on the midrib, 0.5 at the edge
    midrib = op('LESS_THAN', across, 0.018)
    side = op('FRACT', op('MULTIPLY', op('SUBTRACT', u, op('MULTIPLY', across, 0.9)), 7.0))
    veins = op('MULTIPLY', op('LESS_THAN', side, 0.06), op('GREATER_THAN', across, 0.03))
    lines = op('MINIMUM', op('ADD', midrib, op('MULTIPLY', veins, 0.6)), 1.0)
    noise = nt.nodes.new("ShaderNodeTexNoise"); noise.inputs["Scale"].default_value = 25.0
    nt.links.new(co.outputs["Object"], noise.inputs["Vector"])
    base = nt.nodes.new("ShaderNodeValToRGB")
    base.color_ramp.elements[0].color = (*[c * 0.8 for c in color], 1)
    base.color_ramp.elements[1].color = (*[c * 1.2 for c in color], 1)
    nt.links.new(noise.outputs["Fac"], base.inputs["Fac"])
    mix = nt.nodes.new("ShaderNodeMix"); mix.data_type = 'RGBA'
    nt.links.new(lines, mix.inputs["Factor"]); nt.links.new(base.outputs["Color"], mix.inputs[6]); mix.inputs[7].default_value = (*vein, 1)
    nt.links.new(mix.outputs[2], b.inputs["Base Color"])
    b.inputs["Roughness"].default_value = 0.45
    b.inputs["Coat Weight"].default_value = 0.12
    b.inputs["Coat Roughness"].default_value = 0.3
    bump = nt.nodes.new("ShaderNodeBump"); bump.inputs["Strength"].default_value = 0.25; bump.inputs["Distance"].default_value = 0.002
    nt.links.new(lines, bump.inputs["Height"]); nt.links.new(bump.outputs["Normal"], b.inputs["Normal"])
    tr = nt.nodes.new("ShaderNodeBsdfTranslucent"); tr.inputs["Color"].default_value = (*light, 1)
    both = nt.nodes.new("ShaderNodeMixShader"); both.inputs[0].default_value = 0.22
    nt.links.new(b.outputs[0], both.inputs[1]); nt.links.new(tr.outputs[0], both.inputs[2])
    nt.links.new(both.outputs[0], out.inputs["Surface"])
    return m


def _leaf(bm, length, width, shape, fold, droop, ripple, nu=14, nv=8):
    """One leaf into [bm], in its own frame, with UVs: u along the midrib from the base, v across."""
    uv = bm.loops.layers.uv.get("UVMap") or bm.loops.layers.uv.new("UVMap")
    grid = []
    for i in range(nu + 1):
        t = i / nu
        if shape == "fiddle":   # broad toward the tip, waisted below, a short point at the end
            w = width * math.sin(math.pi * min(t, 0.995) ** 0.75) ** 0.6 * (0.55 + 0.45 * t)
        else:                   # ovate: widest a third of the way, tapering to a point
            w = width * math.sin(math.pi * t ** 0.85) ** 0.85
        row = []
        for j in range(nv + 1):
            s = -1.0 + 2.0 * j / nv
            x = t * length
            y = s * w
            z = fold * abs(s) * w - droop * length * t * t + ripple * width * math.sin(9.0 * t + 4.0 * s) * abs(s)
            row.append((bm.verts.new((x, y, z)), (t, (s + 1) / 2)))
        grid.append(row)
    for i in range(nu):
        for j in range(nv):
            quad = (grid[i][j], grid[i][j + 1], grid[i + 1][j + 1], grid[i + 1][j])
            f = bm.faces.new([vv for vv, _ in quad])
            for loop, (_, c) in zip(f.loops, quad): loop[uv].uv = c


def _rod(name, a, b, r0, r1, mat, sides=8):
    """A tapered round piece from [a] to [b] (seat frame), [r0] wide at a and [r1] at b."""
    va, vb = Vector(P(*a)), Vector(P(*b))
    d = vb - va
    bm = bmesh.new()
    bmesh.ops.create_cone(bm, cap_ends=True, segments=sides, radius1=r0, radius2=r1, depth=d.length)
    q = Vector((0, 0, 1)).rotation_difference(d.normalized())
    bmesh.ops.transform(bm, matrix=Matrix.Translation((va + vb) / 2) @ q.to_matrix().to_4x4(), verts=bm.verts)
    return _mesh_object(name, bm, mat, smooth=True)


def _trunk(x, y0, z, height, r0, r1, bark, seed, segments=6, lean=0.06):
    """A trunk up from (x, y0, z), bending a little segment by segment; its points, base to top."""
    rnd = random.Random(seed)
    pts = [(x, y0, z)]
    for k in range(1, segments + 1):
        px, py, pz = pts[-1]
        pts.append((px + rnd.uniform(-lean, lean), y0 + height * k / segments, pz + rnd.uniform(-lean, lean)))
    parts = [_rod("trunk", a, b, r0 + (r1 - r0) * k / segments, r0 + (r1 - r0) * (k + 1) / segments, bark)
             for k, (a, b) in enumerate(zip(pts, pts[1:]))]
    return pts, parts


def _place(bm, base, az, el, roll):
    """Turn a leaf made in its own frame to grow from [base] (seat frame) toward azimuth [az] (radians,
    Blender's, about up), [el] above level, rolled [roll] about its midrib."""
    m = Matrix.Translation(Vector(P(*base))) @ Matrix.Rotation(az, 4, 'Z') @ Matrix.Rotation(-el, 4, 'Y') @ Matrix.Rotation(roll, 4, 'X')
    bmesh.ops.transform(bm, matrix=m, verts=bm.verts)


def fiddle_fig(x, z, pot_top, height, leaf_mat, bark, seed=3):
    """A fiddle-leaf fig standing in a pot whose soil is at [pot_top]: a slender trunk with a few
    branches above half its height, and broad, wavy leaves spiralling up each on short petioles,
    larger and more upright toward the crown, spreading out round it."""
    pts, objs = _trunk(x, pot_top - 0.05, z, height * 0.82, 0.034, 0.014, bark, seed)
    rnd = random.Random(seed)
    stems = [(pts, 0.25, 1.0, 38)]
    for k in range(3):
        at = pts[3 + k % 2]
        az = k * 2.1 + rnd.uniform(-0.3, 0.3)
        reach = rnd.uniform(0.28, 0.4)
        tip = (at[0] + reach * math.cos(az), at[1] + rnd.uniform(0.35, 0.55), at[2] - reach * math.sin(az))
        objs.append(_rod("branch", at, tip, 0.016, 0.008, bark, sides=6))
        stems.append(([at, tip], 0.0, 1.0, 12))
    for line, lo, hi, n in stems:
        y0, y1 = line[0][1], line[-1][1]
        for k in range(n):
            t = k / max(n - 1, 1)
            f = min(lo + (hi - lo) * t, 0.999)   # the last leaf at the end of its stem, not back at its start
            a, b = line[min(int(f * (len(line) - 1)), len(line) - 2)], line[min(int(f * (len(line) - 1)) + 1, len(line) - 1)]
            g = f * (len(line) - 1) - int(f * (len(line) - 1))
            base = (a[0] + (b[0] - a[0]) * g, max(pot_top + 0.3, a[1] + (b[1] - a[1]) * g), a[2] + (b[2] - a[2]) * g)
            az = k * 2.39996 + rnd.uniform(-0.3, 0.3)
            el = math.radians(rnd.uniform(-5, 15) + 25 * t)
            out = 0.06 + 0.07 * rnd.random()
            tip = (base[0] + out * math.cos(az), base[1] + 0.04, base[2] - out * math.sin(az))
            objs.append(_rod("petiole", base, tip, 0.007, 0.004, bark, sides=5))
            bm = bmesh.new()
            size = 0.85 + 0.45 * t + 0.15 * rnd.random()
            _leaf(bm, 0.34 * size, 0.14 * size, "fiddle", fold=0.22, droop=0.16 + 0.12 * rnd.random(), ripple=0.06)
            _place(bm, tip, az, el, rnd.uniform(-0.35, 0.35))
            objs.append(_mesh_object("leaf", bm, leaf_mat, smooth=True))
    return join(objs, "fig")


def bush(x, z, pot_top, size, leaf_mat, stem, seed=5):
    """A full, leafy bush in a pot: stems fanning up and out from the soil, each with ovate leaves along
    it, turned every way, the crown rounded."""
    rnd = random.Random(seed)
    objs = []
    for k in range(9):
        az = k * 2.39996 + rnd.uniform(-0.3, 0.3)
        lean = rnd.uniform(0.15, 0.55)
        h = size * rnd.uniform(0.75, 1.0)
        top = (x + h * lean * 0.5 * math.cos(az), pot_top + h, z - h * lean * 0.5 * math.sin(az))
        objs.append(_rod("stem", (x, pot_top - 0.02, z), top, 0.012, 0.006, stem, sides=6))
        for j in range(7):
            t = (j + 1) / 7
            base = (x + (top[0] - x) * t, pot_top + (top[1] - pot_top) * t, z + (top[2] - z) * t)
            for side in (-1, 1):
                bm = bmesh.new()
                s = 0.7 + 0.5 * (1 - abs(t - 0.6))
                _leaf(bm, 0.13 * s, 0.06 * s, "ovate", fold=0.25, droop=0.25, ripple=0.03, nu=10, nv=6)
                _place(bm, base, az + side * rnd.uniform(0.9, 1.6), math.radians(rnd.uniform(10, 40)), rnd.uniform(-0.4, 0.4))
                objs.append(_mesh_object("leaf", bm, leaf_mat, smooth=True))
    return join(objs, "bush")



def olive_tree(x, z, soil, height, leaf_mat, bark, seed=1):
    """An olive tree in a planter whose soil is at [soil]: a short, leaning, gnarled trunk splitting
    into a few limbs, each crowned with a cloud of narrow silver-green leaves, airy enough to see
    the sky through."""
    rnd = random.Random(seed)
    pts, objs = _trunk(x, soil - 0.02, z, height * 0.45, 0.07, 0.045, bark, seed, segments=4, lean=0.05)
    top = pts[-1]
    for k in range(4):
        az = k * 1.7 + rnd.uniform(-0.4, 0.4)
        reach = rnd.uniform(0.25, 0.45)
        tip = (top[0] + reach * math.cos(az), top[1] + rnd.uniform(0.3, 0.6), top[2] - reach * math.sin(az))
        objs.append(_rod("limb", top, tip, 0.04, 0.018, bark, sides=7))
        for j in range(330):
            # A cloud of leaves round the limb's end, denser at its middle.
            r = 0.45 * rnd.random() ** 0.5
            th, ph = rnd.uniform(0, 2 * math.pi), rnd.uniform(-0.9, 1.2)
            base = (tip[0] + r * math.cos(th) * math.cos(ph), tip[1] + 0.12 + r * math.sin(ph) * 0.7, tip[2] - r * math.sin(th) * math.cos(ph))
            bm = bmesh.new()
            _leaf(bm, rnd.uniform(0.055, 0.075), rnd.uniform(0.009, 0.013), "ovate", fold=0.2, droop=0.1, ripple=0.0, nu=6, nv=2)
            _place(bm, base, rnd.uniform(0, 2 * math.pi), math.radians(rnd.uniform(-30, 50)), rnd.uniform(-1.0, 1.0))
            objs.append(_mesh_object("leaf", bm, leaf_mat, smooth=True))
    return join(objs, "olive")
