"""Premium surfaces for the rooms: what a fine cinema or lounge is made of, in Cycles.

Each is Blender 4's Principled BSDF with the layer that makes the material read as itself: velvet's
sheen at grazing angles, leather's and lacquer's clear coat catching the lamps, brushed brass's
streaks; and a fine relief from procedural textures in object space, so nothing needs an image file
or a UV. The rooms' pictures are seen from one seat at about 11 pixels a degree, so the relief is
sized to read at a metre or two (a seat, an armrest) and to settle into tone further off.

grade() is the colour: AgX, which rolls highlights off as film does, where 'Standard' clipped them
and left the room flat and grey.
"""
import math
import bpy


def _new(name):
    m = bpy.data.materials.new(name)
    m.use_nodes = True
    nt = m.node_tree
    return m, nt, nt.nodes["Principled BSDF"]


def _coords(nt, scale):
    co = nt.nodes.new("ShaderNodeTexCoord")
    mp = nt.nodes.new("ShaderNodeMapping")
    mp.inputs["Scale"].default_value = (scale, scale, scale)
    nt.links.new(co.outputs["Object"], mp.inputs["Vector"])
    return mp.outputs["Vector"]


def _noise(nt, vec, scale, detail=4.0, rough=0.5):
    n = nt.nodes.new("ShaderNodeTexNoise")
    n.inputs["Scale"].default_value = scale
    n.inputs["Detail"].default_value = detail
    n.inputs["Roughness"].default_value = rough
    nt.links.new(vec, n.inputs["Vector"])
    return n.outputs["Fac"]


def _math(nt, op, a, b=None, clamp=False):
    m = nt.nodes.new("ShaderNodeMath")
    m.operation = op
    m.use_clamp = clamp
    for i, v in enumerate((a, b)):
        if v is None: continue
        if isinstance(v, (int, float)): m.inputs[i].default_value = v
        else: nt.links.new(v, m.inputs[i])
    return m.outputs[0]


def _ramp(nt, fac, a, b, at=(0.0, 1.0)):
    r = nt.nodes.new("ShaderNodeValToRGB")
    r.color_ramp.elements[0].position, r.color_ramp.elements[1].position = at
    r.color_ramp.elements[0].color = (*a, 1)
    r.color_ramp.elements[1].color = (*b, 1)
    nt.links.new(fac, r.inputs["Fac"])
    return r.outputs["Color"]


def _bump(nt, b, height, strength, distance=0.004):
    bn = nt.nodes.new("ShaderNodeBump")
    bn.inputs["Strength"].default_value = strength
    bn.inputs["Distance"].default_value = distance
    nt.links.new(height, bn.inputs["Height"])
    nt.links.new(bn.outputs["Normal"], b.inputs["Normal"])
    return bn.outputs["Normal"]


def _shade(c, f):
    return tuple(min(1.0, x * f) for x in c)


def velvet(name, color, sheen=1.0, trim=None, hem=0.0):
    """Velvet: dark where you look straight at it, glowing at the edges of every fold (sheen), its
    pile lying a little differently patch by patch (crushed), and a fine nap to the touch. With
    [trim], a gold fringe along the hem, the foot's [hem] of a curtain's height (its UVs' v)."""
    m, nt, b = _new(name)
    vec = _coords(nt, 1.0)
    pile = _noise(nt, vec, 5.0, 4.0, 0.6)
    cloth = _ramp(nt, pile, _shade(color, 0.7), _shade(color, 1.25), (0.3, 0.75))
    nap = _noise(nt, vec, 900.0, 2.0)
    b.inputs["Sheen Roughness"].default_value = 0.3
    b.inputs["Sheen Tint"].default_value = (*_shade(color, 2.2), 1)
    b.inputs["Specular IOR Level"].default_value = 0.12
    if trim is None:
        nt.links.new(cloth, b.inputs["Base Color"])
        b.inputs["Roughness"].default_value = 1.0
        b.inputs["Sheen Weight"].default_value = sheen
        _bump(nt, b, nap, 0.05, 0.001)
        return m
    co = nt.nodes.new("ShaderNodeTexCoord")
    sep = nt.nodes.new("ShaderNodeSeparateXYZ")
    nt.links.new(co.outputs["UV"], sep.inputs["Vector"])
    gold = _math(nt, 'LESS_THAN', sep.outputs["Y"], hem)
    mix = nt.nodes.new("ShaderNodeMix"); mix.data_type = 'RGBA'
    nt.links.new(gold, mix.inputs["Factor"]); nt.links.new(cloth, mix.inputs[6]); mix.inputs[7].default_value = (*trim, 1)
    nt.links.new(mix.outputs[2], b.inputs["Base Color"])
    nt.links.new(gold, b.inputs["Metallic"])
    nt.links.new(_math(nt, 'SUBTRACT', 1.0, _math(nt, 'MULTIPLY', gold, 0.6)), b.inputs["Roughness"])
    nt.links.new(_math(nt, 'MULTIPLY', _math(nt, 'SUBTRACT', 1.0, gold), sheen), b.inputs["Sheen Weight"])
    # The fringe hangs in strands: a fine vertical ribbing in the gold band only.
    strands = nt.nodes.new("ShaderNodeTexWave")
    strands.wave_type = 'BANDS'; strands.bands_direction = 'X'
    strands.inputs["Scale"].default_value = 140.0
    nt.links.new(vec, strands.inputs["Vector"])
    _bump(nt, b, _math(nt, 'ADD', _math(nt, 'MULTIPLY', strands.outputs["Fac"], gold), _math(nt, 'MULTIPLY', nap, 0.05)), 0.4, 0.002)
    return m


def leather(name, color, coat=0.25):
    """Leather: a soft sheen of clear coat over a pebbled grain, a little darker where it's worn."""
    m, nt, b = _new(name)
    vec = _coords(nt, 1.0)
    vor = nt.nodes.new("ShaderNodeTexVoronoi")
    vor.inputs["Scale"].default_value = 220.0
    nt.links.new(vec, vor.inputs["Vector"])
    nt.links.new(_ramp(nt, _noise(nt, vec, 4.0), _shade(color, 0.85), _shade(color, 1.1), (0.35, 0.65)), b.inputs["Base Color"])
    b.inputs["Roughness"].default_value = 0.45
    b.inputs["Coat Weight"].default_value = coat
    b.inputs["Coat Roughness"].default_value = 0.3
    _bump(nt, b, vor.outputs["Distance"], 0.25, 0.0015)
    return m


def wood(name, light, dark, scale=1.0, gloss=0.8, grain='Z', rough=0.5):
    """Lacquered wood: fine annual rings running along [grain] (the axis the board runs along),
    slow clouds of figure, a speckle of pores, under a clear coat that catches every lamp. The rings
    are kept quiet, the two tones close: bold, wide rings read as zebra rather than walnut or oak."""
    m, nt, b = _new(name)
    vec = _coords(nt, scale)
    rings = nt.nodes.new("ShaderNodeTexWave")
    rings.wave_type = 'RINGS'; rings.rings_direction = grain
    rings.inputs["Scale"].default_value = 9.0
    rings.inputs["Distortion"].default_value = 1.4
    rings.inputs["Detail"].default_value = 2.0
    rings.inputs["Detail Scale"].default_value = 1.2
    nt.links.new(vec, rings.inputs["Vector"])
    figure = _noise(nt, vec, 2.5, 4.0, 0.55)
    pores = _noise(nt, vec, 160.0, 2.0)
    fac = _math(nt, 'ADD', _math(nt, 'ADD', _math(nt, 'MULTIPLY', rings.outputs["Fac"], 0.45), _math(nt, 'MULTIPLY', figure, 0.4)),
                _math(nt, 'MULTIPLY', pores, 0.15))
    mid = tuple(l * 0.5 + d * 0.5 for l, d in zip(light, dark))
    nt.links.new(_ramp(nt, fac, mid, light, (0.25, 0.75)), b.inputs["Base Color"])
    b.inputs["Roughness"].default_value = rough
    b.inputs["Coat Weight"].default_value = gloss
    b.inputs["Coat Roughness"].default_value = 0.07
    _bump(nt, b, _math(nt, 'ADD', _math(nt, 'MULTIPLY', rings.outputs["Fac"], 0.5), pores), 0.03, 0.002)
    return m


def brass(name, color=(0.80, 0.58, 0.26), rough=0.28):
    """Brushed brass: a warm metal, its polish drawn into streaks along the brush."""
    m, nt, b = _new(name)
    vec = _coords(nt, 1.0)
    b.inputs["Base Color"].default_value = (*color, 1)
    b.inputs["Metallic"].default_value = 1.0
    nt.links.new(_math(nt, 'ADD', _math(nt, 'MULTIPLY', _noise(nt, vec, 30.0, 2.0), 0.12), rough - 0.06), b.inputs["Roughness"])
    b.inputs["Anisotropic"].default_value = 0.6
    return m


def metal(name, color=(0.62, 0.62, 0.64), rough=0.35):
    """Brushed steel or aluminium: a step's nosing, a rail."""
    m = brass(name, color, rough)
    m.node_tree.nodes["Principled BSDF"].inputs["Anisotropic"].default_value = 0.4
    return m


def fabric(name, color, sheen=0.25, channels=0.0, axis='Y'):
    """Woven fabric (a wall's acoustic panel, a speaker's grille): a fine basket weave, a whisper of
    sheen, and the dye a touch uneven. With [channels] (per metre), quilted in soft channels across
    [axis], as an upholstered wall in a screening room is."""
    m, nt, b = _new(name)
    vec = _coords(nt, 1.0)
    weave = []
    for ax in ('X', 'Y'):
        w = nt.nodes.new("ShaderNodeTexWave")
        w.wave_type = 'BANDS'; w.bands_direction = ax
        w.inputs["Scale"].default_value = 520.0
        w.inputs["Distortion"].default_value = 0.0
        nt.links.new(vec, w.inputs["Vector"])
        weave.append(w.outputs["Fac"])
    height = _math(nt, 'MULTIPLY', _math(nt, 'MULTIPLY', weave[0], weave[1]), 0.06)
    shade = _ramp(nt, _noise(nt, vec, 1.5, 3.0), _shade(color, 0.92), _shade(color, 1.08))
    if channels:
        ch = nt.nodes.new("ShaderNodeTexWave")
        ch.wave_type = 'BANDS'; ch.bands_direction = axis; ch.wave_profile = 'SIN'
        ch.inputs["Scale"].default_value = channels
        ch.inputs["Distortion"].default_value = 0.0
        nt.links.new(vec, ch.inputs["Vector"])
        # A seam is a deep, dark crease; the channel between it a soft pillow.
        pillow = _math(nt, 'POWER', ch.outputs["Fac"], 0.35)
        height = _math(nt, 'ADD', height, pillow)
        crease = nt.nodes.new("ShaderNodeMix"); crease.data_type = 'RGBA'
        nt.links.new(_math(nt, 'LESS_THAN', ch.outputs["Fac"], 0.04), crease.inputs["Factor"])
        nt.links.new(shade, crease.inputs[6]); crease.inputs[7].default_value = (*_shade(color, 0.72), 1)
        shade = crease.outputs[2]
    nt.links.new(shade, b.inputs["Base Color"])
    b.inputs["Roughness"].default_value = 1.0
    b.inputs["Sheen Weight"].default_value = sheen
    b.inputs["Sheen Tint"].default_value = (*_shade(color, 2.0), 1)
    b.inputs["Specular IOR Level"].default_value = 0.2
    _bump(nt, b, height, 0.4 if channels else 0.12, 0.006 if channels else 0.001)
    return m


def carpet(name, ground, line, pitch=0.62):
    """A cinema's carpet: deep pile in [ground], an art-deco lattice of thin [line] diamonds every
    [pitch] metres, and a small medallion where its lines cross."""
    m, nt, b = _new(name)
    co = nt.nodes.new("ShaderNodeTexCoord")
    sep = nt.nodes.new("ShaderNodeSeparateXYZ")
    nt.links.new(co.outputs["Object"], sep.inputs["Vector"])
    x, y = sep.outputs["X"], sep.outputs["Y"]
    k = 1.0 / pitch

    def stripe(u):
        # Distance to the nearest line of a family, in metres: near 0 on the line.
        f = _math(nt, 'FRACT', _math(nt, 'MULTIPLY', u, k))
        return _math(nt, 'MULTIPLY', _math(nt, 'MINIMUM', f, _math(nt, 'SUBTRACT', 1.0, f)), pitch)

    a = stripe(_math(nt, 'ADD', x, y))
    c = stripe(_math(nt, 'SUBTRACT', x, y))
    lines = _math(nt, 'LESS_THAN', _math(nt, 'MINIMUM', a, c), 0.012)
    medal = _math(nt, 'LESS_THAN', _math(nt, 'MAXIMUM', a, c), 0.035)
    mask = _math(nt, 'MAXIMUM', lines, medal)
    pile = _noise(nt, co.outputs["Object"], 260.0, 3.0)
    ground_c = _ramp(nt, pile, _shade(ground, 0.8), _shade(ground, 1.15))
    mix = nt.nodes.new("ShaderNodeMix"); mix.data_type = 'RGBA'
    nt.links.new(mask, mix.inputs["Factor"])
    nt.links.new(ground_c, mix.inputs[6]); mix.inputs[7].default_value = (*line, 1)
    nt.links.new(mix.outputs[2], b.inputs["Base Color"])
    b.inputs["Roughness"].default_value = 1.0
    b.inputs["Sheen Weight"].default_value = 0.3
    b.inputs["Specular IOR Level"].default_value = 0.1
    _bump(nt, b, pile, 0.2, 0.002)
    return m


def stars(name, ground=(0.010, 0.010, 0.016), per_m=3.2, size=0.022, strength=30.0):
    """A fibre-optic star ceiling, as the finest cinemas and screening rooms have: thousands of
    points of light, each its own size and brightness, a few a little warmer or cooler, over a deep
    midnight ceiling. Stays lit with the house lights down (no "lamp:" name), as the real ones do."""
    m, nt, b = _new(name)
    co = nt.nodes.new("ShaderNodeTexCoord")
    mp = nt.nodes.new("ShaderNodeMapping")
    mp.inputs["Scale"].default_value = (per_m, per_m, per_m)
    nt.links.new(co.outputs["Object"], mp.inputs["Vector"])
    vor = nt.nodes.new("ShaderNodeTexVoronoi")
    vor.voronoi_dimensions = '3D'
    vor.inputs["Randomness"].default_value = 1.0
    nt.links.new(mp.outputs["Vector"], vor.inputs["Vector"])
    rnd = nt.nodes.new("ShaderNodeSeparateColor")
    nt.links.new(vor.outputs["Color"], rnd.inputs["Color"])
    # Each cell's own star: two cells in three lit, each a size and a brightness of its own.
    lit = _math(nt, 'GREATER_THAN', rnd.outputs["Green"], 0.33)
    radius = _math(nt, 'MULTIPLY', _math(nt, 'ADD', rnd.outputs["Red"], 0.5), size * per_m)
    core = _math(nt, 'SUBTRACT', 1.0, _math(nt, 'DIVIDE', vor.outputs["Distance"], radius), clamp=True)
    glow = _math(nt, 'POWER', core, 2.0)
    bright = _math(nt, 'MULTIPLY', _math(nt, 'MULTIPLY', glow, lit), _math(nt, 'ADD', _math(nt, 'POWER', rnd.outputs["Blue"], 3.0), 0.15))
    tint = _ramp(nt, rnd.outputs["Red"], (1.0, 0.86, 0.70), (0.80, 0.88, 1.0))
    b.inputs["Base Color"].default_value = (*ground, 1)
    b.inputs["Roughness"].default_value = 0.9
    nt.links.new(tint, b.inputs["Emission Color"])
    nt.links.new(_math(nt, 'MULTIPLY', bright, strength), b.inputs["Emission Strength"])
    return m


def grade(look="AgX - Medium High Contrast", exposure=1.0):
    """The picture's colour: AgX with [look], at [exposure] (a multiple, as the rooms' EXPOSURE is)."""
    s = bpy.context.scene
    s.view_settings.view_transform = 'AgX'
    s.view_settings.look = look
    s.view_settings.exposure = math.log2(exposure)
    s.cycles.denoising_quality = 'HIGH'


def planks(name, light, dark, width=0.24, gloss=0.35, grain='Y'):
    """A floor of boards [width] wide across x: each board its own shade and figure (a hash of which
    board it is), the grain running along it, under a satin oil."""
    m = wood(name, light, dark, scale=1.0, gloss=gloss, grain=grain)
    nt = m.node_tree
    b = nt.nodes["Principled BSDF"]
    co = nt.nodes.new("ShaderNodeTexCoord")
    sep = nt.nodes.new("ShaderNodeSeparateXYZ")
    nt.links.new(co.outputs["Object"], sep.inputs["Vector"])
    board = _math(nt, 'FLOOR', _math(nt, 'DIVIDE', sep.outputs["X"], width))
    hashed = nt.nodes.new("ShaderNodeTexWhiteNoise"); hashed.noise_dimensions = '1D'
    nt.links.new(board, hashed.inputs["W"])
    grain = b.inputs["Base Color"].links[0].from_socket
    shade = nt.nodes.new("ShaderNodeMix"); shade.data_type = 'RGBA'; shade.blend_type = 'MULTIPLY'
    nt.links.new(_math(nt, 'MULTIPLY', hashed.outputs["Value"], 0.55), shade.inputs["Factor"])
    nt.links.new(grain, shade.inputs[6]); shade.inputs[7].default_value = (0.62, 0.55, 0.50, 1)
    nt.links.new(shade.outputs[2], b.inputs["Base Color"])
    return m


def uv_box(obj, lo, hi):
    """UVs for a box made by envkit.box from [lo] to [hi] (seat frame): u across x, v along z, 0 to 1, so
    a material can draw a border round it (a rug's)."""
    import bmesh
    bm = bmesh.new(); bm.from_mesh(obj.data)
    uv = bm.loops.layers.uv.new("UVMap")
    for f in bm.faces:
        for loop in f.loops:
            x, by, _ = loop.vert.co
            loop[uv].uv = ((x - lo[0]) / (hi[0] - lo[0]), (-by - lo[2]) / (hi[2] - lo[2]))
    bm.to_mesh(obj.data); bm.free()
    return obj


def rug(name, field, border, motif, w, d, band=0.22):
    """A wool rug [w] by [d] metres (its UVs from uv_box): a [border] band [band] wide round a [field]
    with a lattice of small [motif] diamonds, and a soft pile."""
    m, nt, b = _new(name)
    co = nt.nodes.new("ShaderNodeTexCoord")
    sep = nt.nodes.new("ShaderNodeSeparateXYZ")
    nt.links.new(co.outputs["UV"], sep.inputs["Vector"])
    u = _math(nt, 'MULTIPLY', sep.outputs["X"], w)
    v = _math(nt, 'MULTIPLY', sep.outputs["Y"], d)
    edge = _math(nt, 'MINIMUM', _math(nt, 'MINIMUM', u, _math(nt, 'SUBTRACT', w, u)),
                 _math(nt, 'MINIMUM', v, _math(nt, 'SUBTRACT', d, v)))
    in_band = _math(nt, 'LESS_THAN', edge, band)
    pin = _math(nt, 'LESS_THAN', _math(nt, 'ABSOLUTE', _math(nt, 'SUBTRACT', edge, band * 0.55)), 0.012)
    k = 1.0 / 0.32

    def stripe(t):
        f = _math(nt, 'FRACT', _math(nt, 'MULTIPLY', t, k))
        return _math(nt, 'MINIMUM', f, _math(nt, 'SUBTRACT', 1.0, f))
    lattice = _math(nt, 'LESS_THAN', _math(nt, 'ADD', stripe(_math(nt, 'ADD', u, v)), stripe(_math(nt, 'SUBTRACT', u, v))), 0.16)
    pile = _noise(nt, co.outputs["Object"], 220.0, 3.0)
    colour = _ramp(nt, pile, _shade(field, 0.88), _shade(field, 1.1))
    for mask, c in ((lattice, motif), (in_band, border), (pin, motif)):
        mix = nt.nodes.new("ShaderNodeMix"); mix.data_type = 'RGBA'
        nt.links.new(mask, mix.inputs["Factor"]); nt.links.new(colour, mix.inputs[6]); mix.inputs[7].default_value = (*c, 1)
        colour = mix.outputs[2]
    nt.links.new(colour, b.inputs["Base Color"])
    b.inputs["Roughness"].default_value = 1.0
    b.inputs["Sheen Weight"].default_value = 0.4
    b.inputs["Specular IOR Level"].default_value = 0.1
    _bump(nt, b, pile, 0.25, 0.002)
    return m


def plaster(name, color):
    """Limewashed plaster: soft clouds of a lighter and darker wash, and a trowelled surface."""
    m, nt, b = _new(name)
    vec = _coords(nt, 1.0)
    nt.links.new(_ramp(nt, _noise(nt, vec, 1.2, 6.0, 0.6), _shade(color, 0.9), _shade(color, 1.07)), b.inputs["Base Color"])
    b.inputs["Roughness"].default_value = 0.92
    _bump(nt, b, _noise(nt, vec, 18.0, 8.0, 0.65), 0.15, 0.003)
    return m


def glaze(name, color):
    """Glazed ceramic: the colour under a clear glass coat."""
    m, nt, b = _new(name)
    b.inputs["Base Color"].default_value = (*color, 1)
    b.inputs["Roughness"].default_value = 0.4
    b.inputs["Coat Weight"].default_value = 1.0
    b.inputs["Coat Roughness"].default_value = 0.05
    return m



def paint(name, color, gloss=0.5, wear=0.0):
    """Painted metal or wood: the colour under a clear coat [gloss] strong, a faint orange peel, and
    with [wear] (0 to 1) rubbed paler and rougher in patches, as a much-used deck rail is."""
    m, nt, b = _new(name)
    vec = _coords(nt, 1.0)
    if wear:
        rub = _math(nt, 'MULTIPLY', _math(nt, 'GREATER_THAN', _noise(nt, vec, 6.0, 6.0, 0.7), 1.0 - 0.45 * wear), 1.0)
        mix = nt.nodes.new("ShaderNodeMix"); mix.data_type = 'RGBA'
        nt.links.new(rub, mix.inputs["Factor"]); mix.inputs[6].default_value = (*color, 1); mix.inputs[7].default_value = (*_shade(color, 1.35), 1)
        nt.links.new(mix.outputs[2], b.inputs["Base Color"])
        nt.links.new(_math(nt, 'ADD', _math(nt, 'MULTIPLY', rub, 0.35), 0.4), b.inputs["Roughness"])
    else:
        b.inputs["Base Color"].default_value = (*color, 1)
        b.inputs["Roughness"].default_value = 0.4
    b.inputs["Coat Weight"].default_value = gloss
    b.inputs["Coat Roughness"].default_value = 0.15
    _bump(nt, b, _noise(nt, vec, 400.0, 2.0), 0.03, 0.001)
    return m


def tread(name, color=(0.42, 0.42, 0.43), pitch=0.032):
    """Diamond tread plate: steel with raised bars [pitch] apart, alternating their slant cell by cell,
    worn bright on the bars and duller between them."""
    m, nt, b = _new(name)
    co = nt.nodes.new("ShaderNodeTexCoord")
    sep = nt.nodes.new("ShaderNodeSeparateXYZ")
    nt.links.new(co.outputs["Object"], sep.inputs["Vector"])
    k = 1.0 / pitch
    x, y = _math(nt, 'MULTIPLY', sep.outputs["X"], k), _math(nt, 'MULTIPLY', sep.outputs["Y"], k)
    fx, fy = _math(nt, 'FRACT', x), _math(nt, 'FRACT', y)
    checker = _math(nt, 'MODULO', _math(nt, 'ADD', _math(nt, 'FLOOR', x), _math(nt, 'FLOOR', y)), 2.0)
    one = _math(nt, 'ABSOLUTE', _math(nt, 'SUBTRACT', fx, fy))
    other = _math(nt, 'ABSOLUTE', _math(nt, 'SUBTRACT', _math(nt, 'ADD', fx, fy), 1.0))
    slant = nt.nodes.new("ShaderNodeMix"); slant.data_type = 'FLOAT'
    nt.links.new(checker, slant.inputs["Factor"]); nt.links.new(one, slant.inputs[2]); nt.links.new(other, slant.inputs[3])
    centre = _math(nt, 'ADD', _math(nt, 'ABSOLUTE', _math(nt, 'SUBTRACT', fx, 0.5)), _math(nt, 'ABSOLUTE', _math(nt, 'SUBTRACT', fy, 0.5)))
    bar = _math(nt, 'MULTIPLY', _math(nt, 'LESS_THAN', slant.outputs[0], 0.14), _math(nt, 'LESS_THAN', centre, 0.62))
    b.inputs["Base Color"].default_value = (*color, 1)
    b.inputs["Metallic"].default_value = 1.0
    nt.links.new(_math(nt, 'SUBTRACT', 0.5, _math(nt, 'MULTIPLY', bar, 0.18)), b.inputs["Roughness"])
    _bump(nt, b, _math(nt, 'ADD', bar, _math(nt, 'MULTIPLY', _noise(nt, co.outputs["Object"], 60.0, 3.0), 0.15)), 0.5, 0.003)
    return m


def foil(name, color=(0.80, 0.58, 0.20)):
    """Gold insulating foil, as a spacecraft's: bright metal crinkled every way."""
    m, nt, b = _new(name)
    vec = _coords(nt, 1.0)
    vor = nt.nodes.new("ShaderNodeTexVoronoi"); vor.inputs["Scale"].default_value = 28.0
    nt.links.new(vec, vor.inputs["Vector"])
    b.inputs["Base Color"].default_value = (*color, 1)
    b.inputs["Metallic"].default_value = 1.0
    b.inputs["Roughness"].default_value = 0.22
    _bump(nt, b, _math(nt, 'ADD', vor.outputs["Distance"], _math(nt, 'MULTIPLY', _noise(nt, vec, 40.0, 4.0), 0.5)), 0.8, 0.004)
    return m


# --- The cabin's second pass (2026-12-20): its first premium render read as a tiled floor under a
# lacquered ceiling, a fireplace of speckled carpet and pale bread-roll logs. -----------------------

def _xyz(nt):
    co = nt.nodes.new("ShaderNodeTexCoord")
    sep = nt.nodes.new("ShaderNodeSeparateXYZ")
    nt.links.new(co.outputs["Object"], sep.inputs["Vector"])
    return co, sep.outputs["X"], sep.outputs["Y"], sep.outputs["Z"]


def _vec(nt, x, y, z):
    c = nt.nodes.new("ShaderNodeCombineXYZ")
    for i, v in enumerate((x, y, z)):
        if isinstance(v, (int, float)): c.inputs[i].default_value = v
        else: nt.links.new(v, c.inputs[i])
    return c.outputs[0]


def _mix(nt, fac, a, b, blend='MIX'):
    """[a] where [fac] is 0, [b] where it is 1: each a colour tuple or a socket."""
    mix = nt.nodes.new("ShaderNodeMix"); mix.data_type = 'RGBA'; mix.blend_type = blend
    if isinstance(fac, (int, float)): mix.inputs["Factor"].default_value = fac
    else: nt.links.new(fac, mix.inputs["Factor"])
    for i, c in ((6, a), (7, b)):
        if isinstance(c, tuple): mix.inputs[i].default_value = (*c, 1)
        else: nt.links.new(c, mix.inputs[i])
    return mix.outputs[2]


def timber(name, light, dark, grain='X', rough=0.62, boards=0.0, across='X', seam=0.004, offset=0.0):
    """Oiled timber, matte: a beam's, or a boarded ceiling's. Its figure is streaked along [grain] (the
    noise stretched that way, as a sawn board's is); the annual rings are too fine to draw from the seat
    and are left as a fine texture; the two tones close. With [boards], it is boards that wide across
    [across] from [offset], each a shade of its own, a dark V-groove [seam] wide between them (none where
    the boards are laid apart already, seam=0). No clear coat: lacquer on
    the ceiling mirrored the windows, and the bolder rings of wood() read as corduroy on a beam."""
    m, nt, b = _new(name)
    co, x, y, z = _xyz(nt)
    axes = {'X': x, 'Y': y, 'Z': z}
    streak = _vec(nt, *(_math(nt, 'MULTIPLY', axes[k], 0.12 if k == grain else 1.0) for k in 'XYZ'))
    figure = _noise(nt, streak, 3.0, 5.0, 0.6)
    ticks = _noise(nt, streak, 90.0, 2.0)
    rings = nt.nodes.new("ShaderNodeTexWave")
    rings.wave_type = 'RINGS'; rings.rings_direction = grain
    rings.inputs["Scale"].default_value = 40.0
    rings.inputs["Distortion"].default_value = 3.0
    rings.inputs["Detail"].default_value = 2.0
    nt.links.new(co.outputs["Object"], rings.inputs["Vector"])
    fac = _math(nt, 'ADD', _math(nt, 'ADD', _math(nt, 'MULTIPLY', figure, 0.6), _math(nt, 'MULTIPLY', ticks, 0.25)),
                _math(nt, 'MULTIPLY', rings.outputs["Fac"], 0.15))
    colour = _ramp(nt, fac, dark, light, (0.3, 0.72))
    height = _math(nt, 'MULTIPLY', ticks, 0.3)
    if boards:
        t = _math(nt, 'SUBTRACT', axes[across], offset)
        hashed = nt.nodes.new("ShaderNodeTexWhiteNoise"); hashed.noise_dimensions = '1D'
        nt.links.new(_math(nt, 'FLOOR', _math(nt, 'DIVIDE', t, boards)), hashed.inputs["W"])
        colour = _mix(nt, _math(nt, 'MULTIPLY', hashed.outputs["Value"], 0.4), colour, (0.7, 0.64, 0.6), 'MULTIPLY')
        if seam:
            f = _math(nt, 'FRACT', _math(nt, 'DIVIDE', t, boards))
            groove = _math(nt, 'LESS_THAN', _math(nt, 'MULTIPLY', _math(nt, 'MINIMUM', f, _math(nt, 'SUBTRACT', 1.0, f)), boards), seam)
            colour = _mix(nt, groove, colour, _shade(dark, 0.35))
            height = _math(nt, 'SUBTRACT', height, groove)
    nt.links.new(colour, b.inputs["Base Color"])
    b.inputs["Roughness"].default_value = rough
    b.inputs["Specular IOR Level"].default_value = 0.35
    _bump(nt, b, height, 0.25, 0.003)
    return m


def ledgestone(name, light, dark, joint, course=0.08, stone=0.42, warm=(0.46, 0.38, 0.27)):
    """Ledgestone, as a modern cabin's chimney breast is laid: thin stones [stone] long in courses [course]
    high (every third course of shorter ones), dry-stacked, so the [joint]s between them are deep shadow;
    each stone a shade of its own between [light] and [dark], now and then a [warm] one, mottled, and
    standing proud of its neighbours by its own amount, so the downlights rake across the wall. The
    courses follow whichever face they are on (by its normal), so a box's sides keep them. Its first try,
    big ashlar blocks in two greys, read as painted breeze-block."""
    m, nt, b = _new(name)
    co, x, y, z = _xyz(nt)
    geo = nt.nodes.new("ShaderNodeNewGeometry")
    sn = nt.nodes.new("ShaderNodeSeparateXYZ"); nt.links.new(geo.outputs["Normal"], sn.inputs["Vector"])
    facing_x = _math(nt, 'GREATER_THAN', _math(nt, 'ABSOLUTE', sn.outputs["X"]), _math(nt, 'ABSOLUTE', sn.outputs["Y"]))
    vec = _vec(nt, _math(nt, 'ADD', x, _math(nt, 'MULTIPLY', facing_x, _math(nt, 'SUBTRACT', y, x))), z, 0.0)

    def courses(c1, c2, mortar):
        br = nt.nodes.new("ShaderNodeTexBrick")
        br.offset = 0.5; br.offset_frequency = 2; br.squash = 0.62; br.squash_frequency = 3
        nt.links.new(vec, br.inputs["Vector"])
        for k, v in (("Scale", 1.0), ("Mortar Size", 0.005), ("Mortar Smooth", 0.1), ("Bias", 0.0),
                     ("Brick Width", stone), ("Row Height", course)):
            br.inputs[k].default_value = v
        for k, c in (("Color1", c1), ("Color2", c2), ("Mortar", mortar)):
            br.inputs[k].default_value = (*c, 1)
        return br.outputs["Color"]
    tone = courses(light, dark, joint)
    proud = _math(nt, 'MULTIPLY', courses((0.2, 0.2, 0.2), (1.0, 1.0, 1.0), (0.0, 0.0, 0.0)), 1.0)   # the same stones: each one's own amount, 0 in a joint
    mottle = _noise(nt, co.outputs["Object"], 9.0, 6.0, 0.65)
    grit = _noise(nt, co.outputs["Object"], 60.0, 3.0)
    colour = _mix(nt, _math(nt, 'GREATER_THAN', proud, 0.88), tone, warm)
    nt.links.new(_mix(nt, 1.0, colour, _ramp(nt, mottle, (0.76, 0.74, 0.72), (1.0, 0.99, 0.97)), 'MULTIPLY'), b.inputs["Base Color"])
    b.inputs["Roughness"].default_value = 0.9
    b.inputs["Specular IOR Level"].default_value = 0.3
    face = _math(nt, 'ADD', _math(nt, 'MULTIPLY', mottle, 0.25), _math(nt, 'MULTIPLY', grit, 0.15))
    height = _math(nt, 'ADD', _math(nt, 'MULTIPLY', proud, 0.7), _math(nt, 'MULTIPLY', face, _math(nt, 'GREATER_THAN', proud, 0.01)))
    _bump(nt, b, height, 0.7, 0.012)
    return m


def charred(name, embers=(1.0, 0.30, 0.05), glow=5.0):
    """A log in the fire: charred black and ashy grey, crazed into the small squares charcoal cracks
    into, the cracks glowing [embers] in patches. An emission, so it stays lit with the house lights."""
    m, nt, b = _new(name)
    co = nt.nodes.new("ShaderNodeTexCoord")
    vor = nt.nodes.new("ShaderNodeTexVoronoi"); vor.feature = 'DISTANCE_TO_EDGE'
    vor.inputs["Scale"].default_value = 30.0
    nt.links.new(co.outputs["Object"], vor.inputs["Vector"])
    crack = _math(nt, 'LESS_THAN', vor.outputs["Distance"], 0.06)
    hot = _math(nt, 'MULTIPLY', crack, _math(nt, 'GREATER_THAN', _noise(nt, co.outputs["Object"], 5.0, 3.0), 0.45))
    nt.links.new(_ramp(nt, _noise(nt, co.outputs["Object"], 18.0, 4.0), (0.016, 0.013, 0.011), (0.10, 0.095, 0.09), (0.45, 0.8)),
                 b.inputs["Base Color"])
    b.inputs["Roughness"].default_value = 0.95
    b.inputs["Emission Color"].default_value = (*embers, 1)
    nt.links.new(_math(nt, 'MULTIPLY', hot, glow), b.inputs["Emission Strength"])
    _bump(nt, b, _math(nt, 'SUBTRACT', 1.0, crack), 0.6, 0.004)
    return m


def flames(name, base, height, color=(1.0, 0.78, 0.40), tips=(1.0, 0.34, 0.06), strength=4.0):
    """Flames on a box from [base] (its world height) [height] tall: solid low down, breaking into tongues
    higher up, clear between them (the firebox's soot shows through), yellow-white at the root and orange
    at the tips. Where the old fire was one flat orange block. An emission: it stays lit with the lights."""
    m, nt, b = _new(name)
    co, x, y, z = _xyz(nt)
    h = _math(nt, 'DIVIDE', _math(nt, 'SUBTRACT', z, base), height, clamp=True)
    n = _noise(nt, _vec(nt, _math(nt, 'MULTIPLY', x, 6.0), _math(nt, 'MULTIPLY', y, 6.0), _math(nt, 'MULTIPLY', z, 1.6)), 2.2, 3.0, 0.55)
    flame = _math(nt, 'MULTIPLY', _math(nt, 'SUBTRACT', _math(nt, 'SUBTRACT', n, _math(nt, 'MULTIPLY', h, 0.75)), 0.12), 8.0, clamp=True)
    b.inputs["Base Color"].default_value = (0, 0, 0, 1)
    b.inputs["Roughness"].default_value = 1.0
    b.inputs["Specular IOR Level"].default_value = 0.0
    nt.links.new(_ramp(nt, h, color, tips, (0.1, 0.9)), b.inputs["Emission Color"])
    nt.links.new(_math(nt, 'MULTIPLY', flame, _math(nt, 'MULTIPLY', _math(nt, 'SUBTRACT', 1.0, _math(nt, 'MULTIPLY', h, 0.5)), strength)),
                 b.inputs["Emission Strength"])
    nt.links.new(flame, b.inputs["Alpha"])
    return m


def wool_rug(name, field, border, line, w, d, band=0.28, pitch=0.34, trellis=None, motif=None):
    """A hand-knotted wool rug [w] by [d] metres (its UVs from uv_box): a deep [field] crossed by a fine
    trellis in [trellis] (tone on tone, a shade off the field) with a small [motif] lozenge in the middle of
    each of its lozenges; a [border] band [band] wide carrying a running chain of [line] diamonds between
    [line] pin lines; every line wavering a few millimetres, as knotting by hand leaves it; the dye's abrash
    (bands of a lighter and a darker lot across the rug) and a soft, clumped pile with wool's sheen.
    rug() drew a flat pale ground with square motifs, and this one's first try a bold ivory grid: both
    read as tiles."""
    trellis = trellis or line
    motif = motif or line
    m, nt, b = _new(name)
    co = nt.nodes.new("ShaderNodeTexCoord")
    sep = nt.nodes.new("ShaderNodeSeparateXYZ")
    nt.links.new(co.outputs["UV"], sep.inputs["Vector"])
    u0 = _math(nt, 'MULTIPLY', sep.outputs["X"], w)
    v0 = _math(nt, 'MULTIPLY', sep.outputs["Y"], d)

    def waver(seed):
        n = _noise(nt, _vec(nt, _math(nt, 'MULTIPLY', u0, 6.0), _math(nt, 'MULTIPLY', v0, 6.0), seed), 1.0, 2.0)
        return _math(nt, 'MULTIPLY', _math(nt, 'SUBTRACT', n, 0.5), 0.012)
    u = _math(nt, 'ADD', u0, waver(0.0))
    v = _math(nt, 'ADD', v0, waver(7.3))
    edge = _math(nt, 'MINIMUM', _math(nt, 'MINIMUM', u, _math(nt, 'SUBTRACT', w, u)),
                 _math(nt, 'MINIMUM', v, _math(nt, 'SUBTRACT', d, v)))

    def near(t):   # distance to the nearest line of a diagonal family, in metres
        f = _math(nt, 'FRACT', _math(nt, 'DIVIDE', t, pitch))
        return _math(nt, 'MULTIPLY', _math(nt, 'MINIMUM', f, _math(nt, 'SUBTRACT', 1.0, f)), pitch * 0.7071)
    a, c = near(_math(nt, 'ADD', u, v)), near(_math(nt, 'SUBTRACT', u, v))
    half = pitch * 0.7071 * 0.5   # how far a lozenge's middle is from its lines
    in_field = _math(nt, 'GREATER_THAN', edge, band)
    in_band = _math(nt, 'SUBTRACT', 1.0, in_field)
    lines = _math(nt, 'MULTIPLY', in_field, _math(nt, 'LESS_THAN', _math(nt, 'MINIMUM', a, c), 0.0045))
    middle = _math(nt, 'MULTIPLY', in_field, _math(nt, 'LESS_THAN', _math(nt, 'MAXIMUM', _math(nt, 'SUBTRACT', half, a), _math(nt, 'SUBTRACT', half, c)), 0.018))
    along = _math(nt, 'ABSOLUTE', _math(nt, 'SUBTRACT', _math(nt, 'FRACT', _math(nt, 'DIVIDE', _math(nt, 'ADD', u, v), 0.12)), 0.5))
    chain = _math(nt, 'MULTIPLY', in_band, _math(nt, 'LESS_THAN', _math(nt, 'ADD', _math(nt, 'ABSOLUTE', _math(nt, 'SUBTRACT', edge, band * 0.5)),
                                                                          _math(nt, 'MULTIPLY', along, 0.12)), 0.045))
    pin = _math(nt, 'LESS_THAN', _math(nt, 'ABSOLUTE', _math(nt, 'SUBTRACT', edge, band)), 0.006)
    guard = _math(nt, 'LESS_THAN', _math(nt, 'ABSOLUTE', _math(nt, 'SUBTRACT', edge, 0.045)), 0.006)
    colour = _mix(nt, in_band, field, border)
    for mask, col in ((lines, trellis), (middle, motif), (chain, line), (pin, line), (guard, line)):
        colour = _mix(nt, mask, colour, col)
    abrash = _noise(nt, _vec(nt, _math(nt, 'MULTIPLY', u0, 1.3), 0.0, 0.0), 1.0, 2.0)
    clumps = _noise(nt, co.outputs["Object"], 25.0, 3.0)
    fibre = _noise(nt, co.outputs["Object"], 300.0, 2.0)
    tone = _ramp(nt, _math(nt, 'ADD', _math(nt, 'MULTIPLY', abrash, 0.6), _math(nt, 'MULTIPLY', clumps, 0.4)), (0.82, 0.82, 0.82), (1.0, 1.0, 1.0), (0.3, 0.7))
    colour = _mix(nt, 1.0, colour, tone, 'MULTIPLY')
    nt.links.new(colour, b.inputs["Base Color"])
    nt.links.new(colour, b.inputs["Sheen Tint"])   # the pile's sheen in its own colour: white washed the border pink
    b.inputs["Roughness"].default_value = 1.0
    b.inputs["Sheen Weight"].default_value = 0.5
    b.inputs["Sheen Roughness"].default_value = 0.5
    b.inputs["Specular IOR Level"].default_value = 0.1
    _bump(nt, b, _math(nt, 'ADD', _math(nt, 'MULTIPLY', clumps, 0.5), _math(nt, 'MULTIPLY', fibre, 0.5)), 0.45, 0.003)
    return m
