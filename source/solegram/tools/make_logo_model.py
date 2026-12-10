"""Builds the 3D Solegram logo for the intro screen: TMessagesProj/src/main/assets/models/solegram_logo.binobj.

The logo's SVG (viewBox 34.9 36.295 38.2 35.41): a half-sun (radius 18.6, flat base with 1.24 rounded corners) over two
capsule stripes. Each part is extruded with a rounded bevel, centred on z, as the approved three.js preview did
(sun: depth 7, bevel 1.6 / 2.2; stripes: depth 5, bevel 1.1 / 1.6). Every shape is convex and its outline smooth, so
the caps are fans and the walls use the outline's own normals.

Format (Telegram's ObjLoader, big-endian): floats[positions] floats[uv] floats[normals] int corners, then per corner
three ints (position, uv, normal index). uv carries the colours: u = the part (0.1 sun, 0.5 stripe 1, 0.9 stripe 2),
v = 1 - gradient position (ObjLoader flips v back; 0 at the part's top, 1 at its bottom).
Run: python3 -I solegram/tools/make_logo_model.py
"""
import math, os, struct

SCALE = 1.65          # the logo to the size of Telegram's star (about ±33 wide)
CX, CY = 54.0, 54.0   # the logo's centre in SVG units

def to_model(x, y):
    return ((x - CX) * SCALE, -(y - CY) * SCALE)

def arc(cx, cy, r, a0, a1, n):
    return [(cx + r * math.cos(a0 + (a1 - a0) * i / n), cy + r * math.sin(a0 + (a1 - a0) * i / n)) for i in range(n)]

def sun_outline():
    # SVG y down. The half circle from the left base point over the top to the right one, then the small rounded
    # corners and the flat base back (counter-clockwise in model space, y up)
    pts = []
    pts += arc(54.0, 55.395, 18.6, math.pi, 2 * math.pi, 96)          # left → top → right (SVG angles, y down)
    pts += arc(71.36, 55.395, 1.24, 0, math.pi / 2, 6)                # right corner down to the base
    pts += [(71.36 - (71.36 - 36.64) * i / 24, 56.635) for i in range(4)]  # the flat base, right to left
    pts += arc(36.64, 55.395, 1.24, math.pi / 2, math.pi, 6)          # left corner up
    return pts

def capsule_outline(x0, x1, y_top, h):
    r = h / 2; cy = y_top + r
    pts = []
    pts += [(x0 + r + (x1 - x0 - 2 * r) * i / 4, y_top) for i in range(4)]      # top edge, left → right
    pts += arc(x1 - r, cy, r, -math.pi / 2, math.pi / 2, 16)                       # right cap
    pts += [(x1 - r - (x1 - x0 - 2 * r) * i / 4, y_top + h) for i in range(4)]  # bottom edge, right → left
    pts += arc(x0 + r, cy, r, math.pi / 2, 3 * math.pi / 2, 16)                    # left cap
    return pts

def model_outline(svg_pts):
    pts = [to_model(x, y) for x, y in svg_pts]
    # counter-clockwise in model space
    area = sum(pts[i][0] * pts[(i + 1) % len(pts)][1] - pts[(i + 1) % len(pts)][0] * pts[i][1] for i in range(len(pts)))
    if area < 0:
        pts.reverse()
    return pts

def outward_normals(pts):
    n = len(pts); out = []
    for i in range(n):
        p0, p1, p2 = pts[i - 1], pts[i], pts[(i + 1) % n]
        e1 = (p1[0] - p0[0], p1[1] - p0[1]); e2 = (p2[0] - p1[0], p2[1] - p1[1])
        n1 = (e1[1], -e1[0]); n2 = (e2[1], -e2[0])   # right-hand normals of a CCW outline point outwards
        l1 = math.hypot(*n1) or 1; l2 = math.hypot(*n2) or 1
        nx = n1[0] / l1 + n2[0] / l2; ny = n1[1] / l1 + n2[1] / l2
        l = math.hypot(nx, ny) or 1
        out.append((nx / l, ny / l))
    return out

class Mesh:
    def __init__(self):
        self.pos = []; self.uv = []; self.nrm = []
    def tri(self, a, b, c):
        for p, n, t in (a, b, c):
            self.pos.append(p); self.nrm.append(n); self.uv.append(t)

def extrude(mesh, svg_pts, depth, bevel_size, bevel_thick, part_u, bevel_steps=6):
    pts = model_outline(svg_pts)
    nrm = outward_normals(pts)
    s = SCALE
    depth *= s; bevel_size *= s; bevel_thick *= s
    ys = [p[1] for p in pts]
    y_top, y_bot = max(ys) + bevel_size, min(ys) - bevel_size
    def uv(y):
        t = (y_top - y) / (y_top - y_bot)
        return (part_u, 1.0 - max(0.0, min(1.0, t)))
    # rings from the front cap's edge round the bevel, down the wall, round the back bevel
    rings = []   # (offset, z, nz-weight a) per ring
    for j in range(bevel_steps + 1):
        a = (math.pi / 2) * j / bevel_steps
        rings.append((bevel_size * math.sin(a), depth / 2 + bevel_thick * math.cos(a), a))
    for j in range(bevel_steps, -1, -1):
        a = (math.pi / 2) * j / bevel_steps
        rings.append((bevel_size * math.sin(a), -depth / 2 - bevel_thick * math.cos(a), math.pi - a))
    def ring_vertex(i, r):
        off, z, a = r
        p = pts[i]; n = nrm[i]
        x, y = p[0] + n[0] * off, p[1] + n[1] * off
        # the normal of an elliptic quarter: outward part ∝ thickness·sin, z part ∝ size·cos
        nx, ny, nz = n[0] * bevel_thick * math.sin(a), n[1] * bevel_thick * math.sin(a), bevel_size * math.cos(a)
        l = math.sqrt(nx * nx + ny * ny + nz * nz) or 1
        return ((x, y, z), (nx / l, ny / l, nz / l), uv(y))
    N = len(pts)
    for k in range(len(rings) - 1):
        for i in range(N):
            i2 = (i + 1) % N
            a = ring_vertex(i, rings[k]); b = ring_vertex(i2, rings[k])
            c = ring_vertex(i2, rings[k + 1]); d = ring_vertex(i, rings[k + 1])
            mesh.tri(a, b, c); mesh.tri(a, c, d)
    # caps: fans from the centroid (all shapes are convex)
    cxm = sum(p[0] for p in pts) / N; cym = sum(p[1] for p in pts) / N
    zf = depth / 2 + bevel_thick; zb = -zf
    for i in range(N):
        i2 = (i + 1) % N
        p, q = pts[i], pts[i2]
        mesh.tri(((cxm, cym, zf), (0, 0, 1), uv(cym)), ((p[0], p[1], zf), (0, 0, 1), uv(p[1])), ((q[0], q[1], zf), (0, 0, 1), uv(q[1])))
        mesh.tri(((cxm, cym, zb), (0, 0, -1), uv(cym)), ((q[0], q[1], zb), (0, 0, -1), uv(q[1])), ((p[0], p[1], zb), (0, 0, -1), uv(p[1])))

SNOW_U = 0.98   # uv.x of the snow: the shader paints it as snow

def lumps(seed, t):
    """Smooth bumps along a part's top: a few sines with fixed phases."""
    r = [math.sin(seed * 12.9898 + k * 78.233) * 43758.5453 for k in range(6)]
    ph = [v - math.floor(v) for v in r]
    return (0.55 * math.sin(t * 9.0 + ph[0] * 6.28) + 0.30 * math.sin(t * 17.0 + ph[1] * 6.28)
            + 0.15 * math.sin(t * 31.0 + ph[2] * 6.28))

def catmull(points, sub=3):
    out = []
    n = len(points)
    for i in range(n - 1):
        p0 = points[max(0, i - 1)]; p1 = points[i]; p2 = points[i + 1]; p3 = points[min(n - 1, i + 2)]
        for k in range(sub):
            t = k / sub; t2 = t * t; t3 = t2 * t
            out.append(tuple(0.5 * ((2 * p1[j]) + (-p0[j] + p2[j]) * t + (2 * p0[j] - 5 * p1[j] + 4 * p2[j] - p3[j]) * t2
                                    + (-p0[j] + 3 * p1[j] - 3 * p2[j] + p3[j]) * t3) for j in range(2)))
    out.append(points[-1])
    return out

def smoothstep(e0, e1, x):
    t = max(0.0, min(1.0, (x - e0) / (e1 - e0)))
    return t * t * (3 - 2 * t)

def snow(mesh, svg_pts, depth, bevel_size, bevel_thick, seed, thick, drip, min_ny=0.28):
    """A drift of snow on the top of an extruded part, made as an OFFSET of the part's own surface along its normals,
    so it can never dip into it: over the back face strip, the back bevel, the top wall, the front bevel and down the
    front face strip, ending in a rounded lip that turns into the face. Thickness is fullest on the top wall; the lip's
    length waves gently with a few rounded drips; at both ends of the top the whole drift sinks under the surface, so
    there are no open edges and no caps."""
    pts = model_outline(svg_pts)
    nrm = outward_normals(pts)
    s = SCALE
    dz = depth / 2 * s
    bs = bevel_size * s
    bt = bevel_thick * s
    zf = dz + bt
    n = len(pts)
    idx = [i for i in range(n) if nrm[i][1] > min_ny]
    if not idx:
        return
    start = next(i for i in idx if (i - 1) % n not in idx)
    run = []
    i = start
    while i in idx and len(run) < n:
        run.append(i); i = (i + 1) % n
    m = len(run)
    rng = [math.sin(seed * 12.9898 + k * 78.233) * 43758.5453 for k in range(8)]
    ph = [v - math.floor(v) for v in rng]

    def surface(o_face, side, part, a=0.0, zz=0.0):
        """A point of the part's cross-section in (out, z) and its normal there. part: 'face' at o_face (<= 0),
        'bevel' at angle a (0 = on the face edge, pi/2 = on the wall), 'wall' at z = zz. side +1 front, -1 back."""
        if part == 'face':
            return (o_face, side * zf), (0.0, float(side))
        if part == 'bevel':
            o = bs * math.sin(a); z = side * (dz + bt * math.cos(a))
            no, nz = bt * math.sin(a), side * bs * math.cos(a)
            l = math.hypot(no, nz) or 1
            return (o, z), (no / l, nz / l)
        return (bs, zz), (1.0, 0.0)

    rows = []; nrows = []
    for k, i in enumerate(run):
        t = k / (m - 1)
        # fullest in the middle of the top; both ends sink under the surface (no open edges)
        body = smoothstep(0.0, 0.16, t) * smoothstep(1.0, 0.84, t)
        up = max(0.0, (nrm[i][1] - min_ny) / (1 - min_ny)) ** 0.6
        T = thick * s * (0.9 + 0.1 * math.sin(t * 5.0 + ph[0] * 6.28)) * (0.55 + 0.45 * up)
        drips = sum(max(0.0, math.sin(t * f + ph[j] * 6.28)) ** 3 for j, f in ((1, 7.0), (2, 11.0)))
        D = drip * s * (0.78 + 0.12 * math.sin(t * 5.0 + ph[4] * 6.28) + 0.22 * drips) * (0.4 + 0.6 * up) * (0.35 + 0.65 * body)
        sink = -0.25 * s
        # the cross-section: (surface point, surface normal, thickness)
        prof = []
        lip = min(T * 0.5, D * 0.45)        # thinner on the faces; never longer than the strip (no fold)
        for side in (-1, 1):
            face = []
            # the rounded lip end, then the strip towards the edge
            steps = 6
            for j in range(steps + 1):
                q = j / steps                                 # 0 at the lip's very end … 1 where the lip is full
                o = -D + lip * (1 - math.cos(q * math.pi / 2)) * 0.9
                th = lip * math.sin(q * math.pi / 2)
                face.append(('face', o, th))
            for o in (-D * 0.55, -D * 0.2, 0.0):
                face.append(('face', o, lip))
            # bury the very end a little inside the face (no visible rim)
            face.insert(0, ('face', -D - lip * 0.35, sink))
            bev = [('bevel', a, lip + (T - lip) * (a / (math.pi / 2))) for a in [math.pi / 2 * j / 6 for j in range(1, 7)]]
            seq = face + bev
            if side > 0:
                seq = seq[::-1]          # the front runs from the wall out to its lip
            prof.append((side, seq))
        back, front = prof[0], prof[1]
        cross = []
        for kind, val, th in back[1]:
            cross.append((kind, val, -1, th))
        for zz in (-dz * 0.5, 0.0, dz * 0.5):
            cross.append(('wall', zz, 0, T))
        for kind, val, th in front[1]:
            cross.append((kind, val, 1, th))
        row = []; nr = []
        p = pts[i]; nn = nrm[i]
        for kind, val, side, th in cross:
            if kind == 'face':
                (o, z), (no, nz) = surface(val, side, 'face')
            elif kind == 'bevel':
                (o, z), (no, nz) = surface(0, side, 'bevel', a=val)
            else:
                (o, z), (no, nz) = surface(0, side, 'wall', zz=val)
            thk = th * body + sink * (1 - body)
            o2, z2 = o + no * thk, z + nz * thk
            row.append((p[0] + nn[0] * o2, p[1] + nn[1] * o2, z2))
            nr.append((nn[0] * no, nn[1] * no, nz))       # the surface's normal: the side the snow must face
        rows.append(row); nrows.append(nr)
    R = len(rows); C = len(rows[0])
    def sub(a, b): return (a[0] - b[0], a[1] - b[1], a[2] - b[2])
    def cross3(a, b): return (a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0])
    def norm(v):
        l = math.sqrt(v[0] ** 2 + v[1] ** 2 + v[2] ** 2) or 1
        return (v[0] / l, v[1] / l, v[2] / l)
    nm = [[None] * C for _ in range(R)]
    for r in range(R):
        for c in range(C):
            v = norm(cross3(sub(rows[r][min(C - 1, c + 1)], rows[r][max(0, c - 1)]),
                            sub(rows[min(R - 1, r + 1)][c], rows[max(0, r - 1)][c])))
            ref = nrows[r][c]
            if v[0] * ref[0] + v[1] * ref[1] + v[2] * ref[2] < 0:
                v = (-v[0], -v[1], -v[2])
            nm[r][c] = v
    uvs = (SNOW_U, 0.5)
    for r in range(R - 1):
        for c in range(C - 1):
            a_ = (rows[r][c], nm[r][c], uvs); b_ = (rows[r + 1][c], nm[r + 1][c], uvs)
            c_ = (rows[r + 1][c + 1], nm[r + 1][c + 1], uvs); d_ = (rows[r][c + 1], nm[r][c + 1], uvs)
            mesh.tri(a_, b_, c_); mesh.tri(a_, c_, d_)

def build(with_snow):
    mesh = Mesh()
    extrude(mesh, sun_outline(), 7, 1.6, 2.2, 0.1)
    extrude(mesh, capsule_outline(38.345, 69.655, 59.115, 4.65), 5, 1.1, 1.6, 0.5)
    extrude(mesh, capsule_outline(45.165, 62.835, 66.555, 4.65), 5, 1.1, 1.6, 0.9)
    if with_snow:
        snow(mesh, sun_outline(), 7, 1.6, 2.2, seed=1.0, thick=1.9, drip=2.6, min_ny=0.40)
        snow(mesh, capsule_outline(38.345, 69.655, 59.115, 4.65), 5, 1.1, 1.6, seed=2.0, thick=1.05, drip=1.1, min_ny=0.45)
        snow(mesh, capsule_outline(45.165, 62.835, 66.555, 4.65), 5, 1.1, 1.6, seed=3.0, thick=1.0, drip=1.05, min_ny=0.45)
    return mesh

def index(values):
    table = {}; flat = []; idx = []
    for v in values:
        key = tuple(round(c, 4) for c in v)
        i = table.get(key)
        if i is None:
            i = table[key] = len(table); flat.extend(key)
        idx.append(i)
    return flat, idx
MODELS = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "TMessagesProj", "src", "main", "assets", "models")
for name, with_snow in (("solegram_logo.binobj", False), ("solegram_logo_snow.binobj", True)):
    mesh = build(with_snow)
    out = os.path.join(MODELS, name)
    pos_f, pos_i = index(mesh.pos); uv_f, uv_i = index(mesh.uv); n_f, n_i = index(mesh.nrm)
    with open(out, "wb") as f:
        def floats(values):
            f.write(struct.pack(">i", len(values)))
            f.write(struct.pack(">%df" % len(values), *values))
        floats(pos_f); floats(uv_f); floats(n_f)
        f.write(struct.pack(">i", len(pos_i)))
        f.write(b"".join(struct.pack(">iii", a, b, c) for a, b, c in zip(pos_i, uv_i, n_i)))
    xs = [p[0] for p in mesh.pos]; ys = [p[1] for p in mesh.pos]; zs = [p[2] for p in mesh.pos]
    print(name, "corners", len(mesh.pos), "x %.1f..%.1f y %.1f..%.1f z %.1f..%.1f" % (min(xs), max(xs), min(ys), max(ys), min(zs), max(zs)),
          "bytes", os.path.getsize(out))
