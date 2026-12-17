package com.cnmimic.hot;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.class_1011;
import net.minecraft.class_1043;
import net.minecraft.class_1921;
import net.minecraft.class_2960;
import net.minecraft.class_310;
import net.minecraft.class_4587;
import net.minecraft.class_4588;
import net.minecraft.class_4597;
import net.minecraft.class_4608;
import org.joml.Matrix3f;
import org.joml.Matrix4f;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Loads Blender-exported MC-style OBJ meshes (floor_mic_mc.obj, remote_mc.obj)
 * and their 128x128 pixel-art texture atlas (mic_atlas.png), plus a 4x4 white texture.
 * Strictly guards GL texture allocation with RenderSystem.isOnRenderThread().
 */
public final class BlenderMicMesh {
    private static final String ATLAS_RES = "/cnmimic_models/mic_atlas.png";
    private static final String FLOOR_MIC_OBJ = "/cnmimic_models/floor_mic_mc.obj";
    private static final String REMOTE_OBJ = "/cnmimic_models/remote_mc.obj";

    private static final class Tri {
        final float[] x = new float[3];
        final float[] y = new float[3];
        final float[] z = new float[3];
        final float[] u = new float[3];
        final float[] v = new float[3];
        final float[] nx = new float[3];
        final float[] ny = new float[3];
        final float[] nz = new float[3];
    }

    private static List<Tri> floorMicTris;
    private static List<Tri> remoteTris;

    private static class_1043 atlasTex;
    private static class_2960 atlasId;
    private static class_1043 whiteTex;
    private static class_2960 whiteId;
    private static boolean parsedMeshes = false;

    private BlenderMicMesh() {}

    private static void ensureMeshesParsed() {
        if (parsedMeshes) return;
        parsedMeshes = true;
        floorMicTris = loadObj(FLOOR_MIC_OBJ);
        remoteTris = loadObj(REMOTE_OBJ);
    }

    private static boolean ensureGlReady() {
        if (!RenderSystem.isOnRenderThread()) return false;
        class_310 mc = class_310.method_1551();
        if (mc == null || mc.method_1531() == null) return false;

        if (atlasId == null) {
            try (InputStream in = BlenderMicMesh.class.getResourceAsStream(ATLAS_RES)) {
                if (in != null) {
                    class_1011 img = class_1011.method_4309(in);
                    atlasTex = new class_1043(img);
                    atlasId = new class_2960("cnmimic", "dynamic/mic_atlas_" + System.nanoTime());
                    mc.method_1531().method_4616(atlasId, atlasTex);
                }
            } catch (Throwable t) {
                System.err.println("[CnMimic] Failed loading mic_atlas.png: " + t.getMessage());
            }
        }
        if (whiteId == null) {
            try {
                class_1011 img = new class_1011(4, 4, true);
                for (int y = 0; y < 4; y++) {
                    for (int x = 0; x < 4; x++) {
                        img.method_4305(x, y, 0xFFFFFFFF);
                    }
                }
                whiteTex = new class_1043(img);
                whiteId = new class_2960("cnmimic", "dynamic/mic_white_" + System.nanoTime());
                mc.method_1531().method_4616(whiteId, whiteTex);
            } catch (Throwable ignored) {}
        }
        return atlasId != null;
    }

    public static class_2960 getWhiteTex() {
        ensureGlReady();
        return whiteId;
    }

    public static void destroyGl() {
        if (!RenderSystem.isOnRenderThread()) return;
        class_310 mc = class_310.method_1551();
        if (mc != null && mc.method_1531() != null) {
            if (atlasId != null) {
                try { mc.method_1531().method_4615(atlasId); } catch (Throwable ignored) {}
            }
            if (whiteId != null) {
                try { mc.method_1531().method_4615(whiteId); } catch (Throwable ignored) {}
            }
        }
        if (atlasTex != null) {
            try { atlasTex.close(); } catch (Throwable ignored) {}
        }
        if (whiteTex != null) {
            try { whiteTex.close(); } catch (Throwable ignored) {}
        }
        atlasTex = null;
        atlasId = null;
        whiteTex = null;
        whiteId = null;
    }

    public static void renderFloorMic(class_4587 matrices, class_4597 consumers, int light, int overlay) {
        ensureMeshesParsed();
        if (!ensureGlReady() || floorMicTris == null || floorMicTris.isEmpty()) return;
        renderMesh(floorMicTris, matrices, consumers, light, overlay);
    }

    public static void renderRemote(class_4587 matrices, class_4597 consumers, int light, int overlay) {
        ensureMeshesParsed();
        if (!ensureGlReady() || remoteTris == null || remoteTris.isEmpty()) return;
        renderMesh(remoteTris, matrices, consumers, light, overlay);
    }

    private static void renderMesh(List<Tri> tris, class_4587 matrices, class_4597 consumers, int light, int overlay) {
        class_4588 vc = consumers.getBuffer(class_1921.method_23580(atlasId));
        class_4587.class_4665 entry = matrices.method_23760();
        Matrix4f posMat = entry.method_23761();
        Matrix3f normMat = entry.method_23762();

        int ov = (overlay == 0) ? class_4608.field_21444 : overlay;
        for (Tri t : tris) {
            // Emit quad from triangle (duplicate vertex 2) for QUADS vertex format compatibility
            emitVert(vc, posMat, normMat, t, 0, light, ov);
            emitVert(vc, posMat, normMat, t, 1, light, ov);
            emitVert(vc, posMat, normMat, t, 2, light, ov);
            emitVert(vc, posMat, normMat, t, 2, light, ov);
        }
    }

    private static void emitVert(class_4588 vc, Matrix4f posMat, Matrix3f normMat, Tri t, int i, int light, int ov) {
        vc.method_22918(posMat, t.x[i], t.y[i], t.z[i])
          .method_1336(255, 255, 255, 255)
          .method_22913(t.u[i], t.v[i])
          .method_22922(ov)
          .method_22921(light & 0xFFFF, (light >>> 16) & 0xFFFF)
          .method_23763(normMat, t.nx[i], t.ny[i], t.nz[i])
          .method_1344();
    }

    private static List<Tri> loadObj(String resPath) {
        List<Tri> result = new ArrayList<>();
        List<float[]> verts = new ArrayList<>();
        List<float[]> uvs = new ArrayList<>();
        List<float[]> norms = new ArrayList<>();

        try (InputStream in = BlenderMicMesh.class.getResourceAsStream(resPath)) {
            if (in == null) {
                System.err.println("[CnMimic] OBJ resource missing: " + resPath);
                return result;
            }
            BufferedReader br = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
            String line;
            while ((line = br.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty() || line.startsWith("#")) continue;
                String[] parts = line.split("\\s+");
                if (parts.length < 2) continue;
                switch (parts[0]) {
                    case "v" -> {
                        if (parts.length >= 4) {
                            verts.add(new float[]{
                                    Float.parseFloat(parts[1]),
                                    Float.parseFloat(parts[2]),
                                    Float.parseFloat(parts[3])
                            });
                        }
                    }
                    case "vt" -> {
                        if (parts.length >= 3) {
                            uvs.add(new float[]{
                                    Float.parseFloat(parts[1]),
                                    Float.parseFloat(parts[2])
                            });
                        }
                    }
                    case "vn" -> {
                        if (parts.length >= 4) {
                            norms.add(new float[]{
                                    Float.parseFloat(parts[1]),
                                    Float.parseFloat(parts[2]),
                                    Float.parseFloat(parts[3])
                            });
                        }
                    }
                    case "f" -> {
                        int count = parts.length - 1;
                        if (count < 3) continue;
                        int[] vi = new int[count];
                        int[] ti = new int[count];
                        int[] ni = new int[count];
                        for (int k = 0; k < count; k++) {
                            String[] tok = parts[k + 1].split("/");
                            vi[k] = parseObjIdx(tok[0], verts.size());
                            ti[k] = (tok.length > 1 && !tok[1].isEmpty()) ? parseObjIdx(tok[1], uvs.size()) : -1;
                            ni[k] = (tok.length > 2 && !tok[2].isEmpty()) ? parseObjIdx(tok[2], norms.size()) : -1;
                        }
                        for (int k = 1; k + 1 < count; k++) {
                            Tri tri = new Tri();
                            int[] idxs = {0, k, k + 1};
                            for (int m = 0; m < 3; m++) {
                                int idx = idxs[m];
                                float[] vp = verts.get(vi[idx]);
                                tri.x[m] = vp[0];
                                tri.y[m] = vp[1];
                                tri.z[m] = vp[2];
                                if (ti[idx] >= 0 && ti[idx] < uvs.size()) {
                                    float[] uv = uvs.get(ti[idx]);
                                    tri.u[m] = uv[0];
                                    tri.v[m] = uv[1];
                                }
                                if (ni[idx] >= 0 && ni[idx] < norms.size()) {
                                    float[] np = norms.get(ni[idx]);
                                    tri.nx[m] = np[0];
                                    tri.ny[m] = np[1];
                                    tri.nz[m] = np[2];
                                } else {
                                    tri.ny[m] = 1.0f;
                                }
                            }
                            result.add(tri);
                        }
                    }
                }
            }
        } catch (Throwable t) {
            System.err.println("[CnMimic] Failed parsing OBJ " + resPath + ": " + t.getMessage());
        }
        return result;
    }

    private static int parseObjIdx(String s, int size) {
        int raw = Integer.parseInt(s);
        return (raw < 0) ? (size + raw) : (raw - 1);
    }
}
