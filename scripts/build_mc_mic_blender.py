import os
import math
import struct
import zlib
import bpy
import bmesh
from mathutils import Vector, Matrix

PROJECT_DIR = r"E:\cursorProject\mc-cn-mimic"
OUT_DIR = os.path.join(PROJECT_DIR, "src", "hot", "resources", "cnmimic_models")
BLEND_OUT = os.path.join(PROJECT_DIR, "blender", "floor_mic_mc.blend")
os.makedirs(OUT_DIR, exist_ok=True)
os.makedirs(os.path.dirname(BLEND_OUT), exist_ok=True)

TILE_SIZE = 32
ATLAS_SIZE = 128
TILES = {
    'iron_dark':  (0, 0),  # Weighted cast-iron base & dark stand
    'chrome':     (1, 0),  # Brushed silver telescopic tube & clamps
    'mic_body':   (2, 0),  # Matte graphite condenser mic chassis
    'mic_grille': (3, 0),  # Woven steel mesh grille (classic stage mic!)
    'brass':      (0, 1),  # Champagne gold accent ring
    'rubber':     (1, 1),  # Matte rubber feet / grip / shock-mount
    'led_idle':   (2, 1),  # Soft cyan-white accent strip
    'btn_accent': (3, 1),  # Crimson / coral accent button
    'remote_top': (0, 2),  # Brushed gunmetal faceplate
    'led_green':  (1, 2),  # Emerald LED indicator
}


def write_png(path, w, h, rgba_bytes):
    def chunk(tag, data):
        return struct.pack(">I", len(data)) + tag + data + struct.pack(">I", zlib.crc32(tag + data) & 0xFFFFFFFF)
    raw = bytearray()
    stride = w * 4
    for y in range(h):
        raw.append(0)
        raw.extend(rgba_bytes[y * stride:(y + 1) * stride])
    ihdr = struct.pack(">IIBBBBB", w, h, 8, 6, 0, 0, 0)
    png = b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", ihdr) + chunk(b"IDAT", zlib.compress(bytes(raw), 9)) + chunk(b"IEND", b"")
    with open(path, "wb") as f:
        f.write(png)


def clamp_u8(v):
    return max(0, min(255, int(round(v))))


def build_pixel_atlas(filepath):
    buf = bytearray(ATLAS_SIZE * ATLAS_SIZE * 4)

    def put(x, y, r, g, b, a=255):
        if 0 <= x < ATLAS_SIZE and 0 <= y < ATLAS_SIZE:
            idx = (y * ATLAS_SIZE + x) * 4
            buf[idx] = clamp_u8(r)
            buf[idx + 1] = clamp_u8(g)
            buf[idx + 2] = clamp_u8(b)
            buf[idx + 3] = clamp_u8(a)

    def hash_n(x, y, seed):
        n = (x * 374761393 + y * 668265263 + seed * 1442695041) & 0xFFFFFFFF
        n = ((n ^ (n >> 13)) * 1274126177) & 0xFFFFFFFF
        return ((n ^ (n >> 16)) & 0xFF) / 255.0 - 0.5

    pal = {
        'iron_dark':  (34, 38, 46),
        'chrome':     (186, 194, 208),
        'mic_body':   (52, 58, 70),
        'mic_grille': (136, 144, 158),
        'brass':      (218, 176, 92),
        'rubber':     (22, 24, 29),
        'led_idle':   (122, 210, 248),
        'btn_accent': (218, 68, 62),
        'remote_top': (68, 76, 90),
        'led_green':  (62, 224, 142),
    }

    for name, (tx, ty) in TILES.items():
        br, bg, bb = pal[name]
        x0, y0 = tx * TILE_SIZE, ty * TILE_SIZE
        seed = tx * 37 + ty * 89 + 11
        for py in range(TILE_SIZE):
            for px in range(TILE_SIZE):
                gx, gy = px // 2, py // 2
                n = hash_n(gx, gy, seed)
                delta = n * 12.0
                if name == 'mic_grille':
                    # Crisp woven MC pixel crosshatch grille pattern!
                    wire = ((gx + gy) % 2 == 0)
                    delta = (22.0 if wire else -38.0) + n * 6.0
                elif name in ('chrome', 'brass', 'remote_top'):
                    delta = hash_n(0, gy, seed) * 14.0
                elif name in ('led_idle', 'led_green', 'btn_accent'):
                    edge = min(px, py, TILE_SIZE - 1 - px, TILE_SIZE - 1 - py)
                    delta = (18.0 if edge < 3 else 0.0) + n * 6.0
                put(x0 + px, y0 + py, br + delta, bg + delta, bb + delta, 255)

    write_png(filepath, ATLAS_SIZE, ATLAS_SIZE, bytes(buf))
    print(f"[Blender-Mic] Saved 128x128 pixel-art atlas: {filepath}")


def tile_uv_rect(tile_name):
    tx, ty = TILES[tile_name]
    pad = 1.5 / ATLAS_SIZE
    u0 = tx * TILE_SIZE / ATLAS_SIZE + pad
    u1 = (tx + 1) * TILE_SIZE / ATLAS_SIZE - pad
    v1 = 1.0 - (ty * TILE_SIZE / ATLAS_SIZE + pad)
    v0 = 1.0 - ((ty + 1) * TILE_SIZE / ATLAS_SIZE - pad)
    return u0, v0, u1, v1


def set_face_uv_rect(bm, uv_layer, tile_name):
    u0, v0, u1, v1 = tile_uv_rect(tile_name)
    for f in bm.faces:
        loops = list(f.loops)
        n = len(loops)
        if n == 4:
            coords = [(u0, v0), (u1, v0), (u1, v1), (u0, v1)]
            for i, lp in enumerate(loops):
                lp[uv_layer].uv = coords[i]
        else:
            for i, lp in enumerate(loops):
                ang = 2.0 * math.pi * i / max(1, n)
                lp[uv_layer].uv = ((u0 + u1) * 0.5 + (u1 - u0) * 0.45 * math.cos(ang),
                                   (v0 + v1) * 0.5 + (v1 - v0) * 0.45 * math.sin(ang))


def add_mc_box(name, size, loc=(0, 0, 0), rot=(0, 0, 0), tile='iron_dark', chamfer=0.0, col=None, parent_mat=None):
    bm = bmesh.new()
    bmesh.ops.create_cube(bm, size=1.0)
    sx, sy, sz = size
    for v in bm.verts:
        v.co.x *= sx
        v.co.y *= sy
        v.co.z *= sz
    if chamfer > 0.0:
        bmesh.ops.bevel(bm, geom=list(bm.edges), offset=chamfer, segments=1, affect='EDGES', clamp_overlap=True)
    bmesh.ops.recalc_face_normals(bm, faces=bm.faces)
    uv_layer = bm.loops.layers.uv.new("UVMap")
    set_face_uv_rect(bm, uv_layer, tile)
    mat_loc = Matrix.Translation(Vector(loc))
    mat_rot = Matrix.Rotation(rot[2], 4, 'Z') @ Matrix.Rotation(rot[1], 4, 'Y') @ Matrix.Rotation(rot[0], 4, 'X')
    xf = mat_loc @ mat_rot
    if parent_mat is not None:
        xf = parent_mat @ xf
    bmesh.ops.transform(bm, matrix=xf, verts=bm.verts)
    mesh = bpy.data.meshes.new(name)
    bm.to_mesh(mesh)
    bm.free()
    obj = bpy.data.objects.new(name, mesh)
    (col or bpy.context.scene.collection).objects.link(obj)
    return obj


def add_mc_oct_cyl(name, r_bot, r_top, depth, segs=8, loc=(0, 0, 0), rot=(0, 0, 0), tile='chrome', col=None, parent_mat=None):
    bm = bmesh.new()
    bmesh.ops.create_cone(bm, cap_ends=True, cap_tris=False, segments=segs, radius1=r_bot, radius2=r_top, depth=depth)
    bmesh.ops.recalc_face_normals(bm, faces=bm.faces)
    uv_layer = bm.loops.layers.uv.new("UVMap")
    set_face_uv_rect(bm, uv_layer, tile)
    mat_loc = Matrix.Translation(Vector(loc))
    mat_rot = Matrix.Rotation(rot[2], 4, 'Z') @ Matrix.Rotation(rot[1], 4, 'Y') @ Matrix.Rotation(rot[0], 4, 'X')
    xf = mat_loc @ mat_rot
    if parent_mat is not None:
        xf = parent_mat @ xf
    bmesh.ops.transform(bm, matrix=xf, verts=bm.verts)
    mesh = bpy.data.meshes.new(name)
    bm.to_mesh(mesh)
    bm.free()
    obj = bpy.data.objects.new(name, mesh)
    (col or bpy.context.scene.collection).objects.link(obj)
    return obj


def add_mc_strut(name, p0, p1, r0, r1, segs=8, tile='iron_dark', col=None):
    v0 = Vector(p0)
    v1 = Vector(p1)
    diff = v1 - v0
    mid = (v0 + v1) * 0.5
    rot_q = diff.normalized().to_track_quat('Z', 'Y')
    return add_mc_oct_cyl(name, r0, r1, diff.length, segs=segs, loc=mid, rot=rot_q.to_euler(), tile=tile, col=col)


def join_collection(col, out_name):
    objs = list(col.objects)
    bpy.ops.object.select_all(action='DESELECT')
    for o in objs:
        o.select_set(True)
    bpy.context.view_layer.objects.active = objs[0]
    bpy.ops.object.join()
    joined = bpy.context.active_object
    joined.name = out_name
    bpy.ops.object.transform_apply(location=True, rotation=True, scale=True)
    return joined


def export_mc_obj(obj, filepath):
    mesh = obj.data
    verts = mesh.vertices
    uv_layer = mesh.uv_layers.active.data
    lines = ["# MC-Style Mimic Party OBJ (Blender -> Minecraft Y-up +Z-front)\n"]
    for v in verts:
        lines.append(f"v {-v.co.x:.5f} {v.co.z:.5f} {v.co.y:.5f}\n")
    vt_idx = 1
    vn_idx = 1
    face_lines = []
    for poly in mesh.polygons:
        lines.append(f"vn {-poly.normal.x:.5f} {poly.normal.z:.5f} {poly.normal.y:.5f}\n")
        cur_vn = vn_idx
        vn_idx += 1
        f_toks = []
        for li in poly.loop_indices:
            uv = uv_layer[li].uv
            lines.append(f"vt {uv.x:.5f} {1.0 - uv.y:.5f}\n")
            vi = mesh.loops[li].vertex_index + 1
            f_toks.append(f"{vi}/{vt_idx}/{cur_vn}")
            vt_idx += 1
        face_lines.append("f " + " ".join(f_toks) + "\n")
    lines.extend(face_lines)
    with open(filepath, "w", encoding="utf-8") as f:
        f.writelines(lines)
    print(f"[Blender-Mic] Exported OBJ: {filepath} ({len(mesh.polygons)} polys)")


def build_floor_mic():
    """
    MC-Style Stage Floor Microphone Stand (height ~1.48 blocks in MC):
      - Weighted tripod stage base with 3 splayed iron legs & rubber feet + central hub
      - Telescoping vertical matte-black + brushed chrome stand shaft with height clutch collar
      - Boom arm knuckle + angled vintage/stage condenser microphone with woven pixel mesh head & gold ring!
    """
    col = bpy.data.collections.new("FloorMic")
    bpy.context.scene.collection.children.link(col)

    # 1. Weighted Stage Tripod Base (Z = 0.0 .. 0.14)
    for i in range(3):
        ang = math.radians(i * 120.0 + 30.0)
        fx, fy = math.cos(ang) * 0.30, math.sin(ang) * 0.30
        tx, ty = math.cos(ang) * 0.05, math.sin(ang) * 0.05
        p_foot = Vector((fx, fy, 0.02))
        p_hub = Vector((tx, ty, 0.10))
        add_mc_oct_cyl(f"RubberFoot{i}", 0.032, 0.028, 0.026, segs=8, loc=(fx, fy, 0.013), tile='rubber', col=col)
        add_mc_strut(f"BaseLeg{i}", p_foot, p_hub, 0.022, 0.024, segs=8, tile='iron_dark', col=col)

    # Central weighted cast-iron base collar + brass accent ring
    add_mc_oct_cyl("BaseHub", 0.072, 0.062, 0.075, segs=8, loc=(0, 0, 0.095), tile='iron_dark', col=col)
    add_mc_oct_cyl("BaseBrassRing", 0.066, 0.066, 0.016, segs=8, loc=(0, 0, 0.136), tile='brass', col=col)

    # 2. Telescoping Stand Shaft (lower matte black tube -> clutch grip -> upper chrome shaft)
    add_mc_oct_cyl("LowerShaft", 0.028, 0.028, 0.66, segs=8, loc=(0, 0, 0.46), tile='iron_dark', col=col)
    add_mc_oct_cyl("HeightClutch", 0.042, 0.040, 0.09, segs=8, loc=(0, 0, 0.80), tile='rubber', col=col)
    add_mc_oct_cyl("ClutchRing", 0.044, 0.044, 0.016, segs=8, loc=(0, 0, 0.845), tile='brass', col=col)
    add_mc_oct_cyl("UpperShaft", 0.020, 0.020, 0.46, segs=8, loc=(0, 0, 1.07), tile='chrome', col=col)

    # 3. Top Swivel Knuckle + Shock-Mount Cradle + Angled Stage Condenser Microphone!
    add_mc_box("TopKnuckle", (0.068, 0.068, 0.068), loc=(0, 0, 1.31), tile='iron_dark', chamfer=0.008, col=col)
    add_mc_oct_cyl("TightenKnob", 0.024, 0.022, 0.048, segs=8, loc=(0.054, 0, 1.31), rot=(0, math.pi * 0.5, 0), tile='brass', col=col)

    # Tilted Microphone Assembly (angled +26° UPWARD toward the singer's mouth at +Y!)
    mic_pivot = Vector((0.0, 0.02, 1.38))
    mic_mat = Matrix.Translation(mic_pivot) @ Matrix.Rotation(math.radians(26.0), 4, 'X')

    # Rubber shock clip holding mic shaft (rot -pi/2 around X maps local +Z -> +Y forward!)
    add_mc_oct_cyl("MicClip", 0.042, 0.042, 0.068, segs=8, loc=(0, -0.02, -0.015), rot=(-math.pi * 0.5, 0, 0), tile='rubber', col=col, parent_mat=mic_mat)
    # Tapered matte-graphite microphone handle body (thin at back -Y, wider toward capsule +Y)
    add_mc_oct_cyl("MicHandle", 0.024, 0.038, 0.20, segs=8, loc=(0, 0.02, 0.0), rot=(-math.pi * 0.5, 0, 0), tile='mic_body', col=col, parent_mat=mic_mat)
    # Signature champagne-gold collar ring right below the steel mesh capsule!
    add_mc_oct_cyl("MicGoldRing", 0.042, 0.043, 0.018, segs=8, loc=(0, 0.125, 0.0), rot=(-math.pi * 0.5, 0, 0), tile='brass', col=col, parent_mat=mic_mat)
    # Iconic octagonal stage steel-mesh ball grille (smooth convex dome from base -> equator -> rounded tip!)
    add_mc_oct_cyl("GrilleBase", 0.042, 0.060, 0.036, segs=8, loc=(0, 0.150, 0.0), rot=(-math.pi * 0.5, 0, 0), tile='mic_grille', col=col, parent_mat=mic_mat)
    add_mc_oct_cyl("GrilleMid",  0.060, 0.058, 0.046, segs=8, loc=(0, 0.190, 0.0), rot=(-math.pi * 0.5, 0, 0), tile='mic_grille', col=col, parent_mat=mic_mat)
    add_mc_oct_cyl("GrilleCap",  0.058, 0.032, 0.026, segs=8, loc=(0, 0.226, 0.0), rot=(-math.pi * 0.5, 0, 0), tile='mic_grille', col=col, parent_mat=mic_mat)
    # Center horizontal chrome equator band around the mesh capsule
    add_mc_oct_cyl("GrilleBand", 0.063, 0.063, 0.012, segs=8, loc=(0, 0.184, 0.0), rot=(-math.pi * 0.5, 0, 0), tile='chrome', col=col, parent_mat=mic_mat)

    return join_collection(col, "FloorMic")


def build_remote():
    """MC-Style Wireless Microphone Linker Remote Control (for GUI / Hand 3D item render)."""
    col = bpy.data.collections.new("MicRemote")
    bpy.context.scene.collection.children.link(col)
    add_mc_box("RemoteBody", (0.24, 0.09, 0.44), loc=(0, 0, 0), tile='iron_dark', chamfer=0.014, col=col)
    add_mc_box("RemoteFace", (0.20, 0.018, 0.38), loc=(0, 0.045, 0), tile='remote_top', chamfer=0.004, col=col)
    add_mc_oct_cyl("Antenna", 0.016, 0.011, 0.18, segs=8, loc=(0.065, 0.0, 0.29), tile='chrome', col=col)
    add_mc_oct_cyl("AntennaTip", 0.022, 0.022, 0.028, segs=8, loc=(0.065, 0.0, 0.38), tile='led_idle', col=col)
    # Big link button + status LED
    add_mc_box("LinkBtn", (0.12, 0.028, 0.10), loc=(0, 0.056, 0.06), tile='led_green', chamfer=0.006, col=col)
    add_mc_box("ResetBtn", (0.12, 0.024, 0.055), loc=(0, 0.054, -0.07), tile='btn_accent', chamfer=0.004, col=col)
    add_mc_box("BrassTrim", (0.16, 0.014, 0.022), loc=(0, 0.052, -0.15), tile='brass', col=col)
    return join_collection(col, "MicRemote")


def main():
    bpy.ops.wm.read_factory_settings(use_empty=True)
    atlas_path = os.path.join(OUT_DIR, "mic_atlas.png")
    build_pixel_atlas(atlas_path)

    obj_mic = build_floor_mic()
    obj_remote = build_remote()

    bpy.ops.wm.save_as_mainfile(filepath=BLEND_OUT)
    export_mc_obj(obj_mic, os.path.join(OUT_DIR, "floor_mic_mc.obj"))
    export_mc_obj(obj_remote, os.path.join(OUT_DIR, "remote_mc.obj"))
    print("[Blender-Mic] ALL DONE!")


if __name__ == "__main__":
    main()
