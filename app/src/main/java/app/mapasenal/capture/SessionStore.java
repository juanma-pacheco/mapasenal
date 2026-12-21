package app.mapasenal.capture;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import app.mapasenal.core.Metric;
import app.mapasenal.core.Sample;
import app.mapasenal.core.VoxelCloud;

/**
 * Guarda cada medición en una carpeta propia:
 *  - session.json: datos generales, recorrido y medidas de señal
 *  - voxels.bin: nube de puntos 3D en vóxeles
 */
public final class SessionStore {
    private static final int MAGIC = 0x4D534E31; // "MSN1"

    private SessionStore() {
    }

    public static File root(Context c) {
        File d = new File(c.getExternalFilesDir(null), "mediciones");
        //noinspection ResultOfMethodCallIgnored
        d.mkdirs();
        return d;
    }

    public static File newSessionDir(Context c) {
        String name = new SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.ROOT).format(new Date());
        File d = new File(root(c), name);
        //noinspection ResultOfMethodCallIgnored
        d.mkdirs();
        return d;
    }

    /**
     * Carpeta temporal para el registro de depuración de la medición en curso. Se pasa a la
     * carpeta de la medición (como "debug") al guardar. Empieza vacía.
     */
    public static File newDebugDir(Context c) {
        File d = new File(root(c), ".depuracion_en_curso");
        deleteRecursively(d);
        //noinspection ResultOfMethodCallIgnored
        d.mkdirs();
        return d;
    }

    public static File[] list(Context c) {
        File[] dirs = root(c).listFiles(f -> f.isDirectory() && new File(f, "session.json").exists());
        if (dirs == null) return new File[0];
        Arrays.sort(dirs, (a, b) -> b.getName().compareTo(a.getName()));
        return dirs;
    }

    public static void save(File dir, VoxelCloud cloud, List<Sample> samples, List<JSONObject> extras,
                            float[] path, int pathLen, float floorHint, JSONObject meta) throws IOException, JSONException {
        // Vóxeles
        final int n = cloud.size();
        final int[] buf = new int[n * 4];
        final int[] k = {0};
        cloud.forEach((ix, iy, iz, c) -> {
            if (k[0] + 4 <= buf.length) {
                buf[k[0]++] = ix;
                buf[k[0]++] = iy;
                buf[k[0]++] = iz;
                buf[k[0]++] = c;
            }
        });
        try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(
                new FileOutputStream(new File(dir, "voxels.bin")), 1 << 16))) {
            out.writeInt(MAGIC);
            out.writeFloat(cloud.voxel);
            out.writeInt(k[0] / 4);
            for (int i = 0; i < k[0]; i++) out.writeInt(buf[i]);
        }

        // JSON
        JSONObject root = meta != null ? meta : new JSONObject();
        root.put("version", 1);
        root.put("voxel", cloud.voxel);
        if (!Float.isNaN(floorHint)) root.put("floorHint", floorHint);
        JSONArray pa = new JSONArray();
        for (int i = 0; i < pathLen; i++) pa.put(round3(path[i]));
        root.put("path", pa);
        JSONArray sa = new JSONArray();
        for (int i = 0; i < samples.size(); i++) {
            Sample s = samples.get(i);
            JSONObject o = new JSONObject();
            o.put("t", s.t);
            o.put("x", round3(s.x));
            o.put("y", round3(s.y));
            o.put("z", round3(s.z));
            for (Metric m : Metric.values()) {
                float v = s.get(m);
                if (!Float.isNaN(v)) o.put(m.name(), v);
            }
            if (extras != null && i < extras.size() && extras.get(i) != null) o.put("extra", extras.get(i));
            sa.put(o);
        }
        root.put("samples", sa);
        try (OutputStream os = new FileOutputStream(new File(dir, "session.json"))) {
            os.write(root.toString().getBytes(StandardCharsets.UTF_8));
        }
    }

    private static double round3(float v) {
        return Math.round(v * 1000.0) / 1000.0;
    }

    public static final class Loaded {
        public VoxelCloud cloud;
        public List<Sample> samples = new ArrayList<>();
        public List<JSONObject> extras = new ArrayList<>();
        public float[] path = new float[0];
        public float floorHint = Float.NaN;
        public JSONObject meta;
    }

    public static Loaded load(File dir) throws IOException, JSONException {
        Loaded L = new Loaded();
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(
                new FileInputStream(new File(dir, "voxels.bin")), 1 << 16))) {
            if (in.readInt() != MAGIC) throw new IOException("Fichero de vóxeles no válido");
            float voxel = in.readFloat();
            int n = in.readInt();
            L.cloud = new VoxelCloud(voxel);
            for (int i = 0; i < n; i++) L.cloud.addVoxel(in.readInt(), in.readInt(), in.readInt(), in.readInt());
        }
        byte[] bytes;
        try (InputStream is = new FileInputStream(new File(dir, "session.json"))) {
            bytes = readAll(is);
        }
        JSONObject root = new JSONObject(new String(bytes, StandardCharsets.UTF_8));
        L.meta = root;
        L.floorHint = (float) root.optDouble("floorHint", Double.NaN);
        JSONArray pa = root.optJSONArray("path");
        if (pa != null) {
            L.path = new float[pa.length()];
            for (int i = 0; i < pa.length(); i++) L.path[i] = (float) pa.getDouble(i);
        }
        JSONArray sa = root.optJSONArray("samples");
        if (sa != null) {
            for (int i = 0; i < sa.length(); i++) {
                JSONObject o = sa.getJSONObject(i);
                float[] v = Sample.emptyValues();
                for (Metric m : Metric.values()) {
                    if (o.has(m.name())) v[m.ordinal()] = (float) o.getDouble(m.name());
                }
                L.samples.add(new Sample(o.optLong("t"), (float) o.getDouble("x"), (float) o.getDouble("y"),
                        (float) o.getDouble("z"), v));
                L.extras.add(o.optJSONObject("extra"));
            }
        }
        return L;
    }

    private static byte[] readAll(InputStream is) throws IOException {
        java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
        byte[] b = new byte[1 << 16];
        int r;
        while ((r = is.read(b)) > 0) bo.write(b, 0, r);
        return bo.toByteArray();
    }

    /** Comprime la carpeta de la medición (con sus subcarpetas) en un zip. */
    public static void zip(File dir, OutputStream os) throws IOException {
        try (ZipOutputStream zos = new ZipOutputStream(new BufferedOutputStream(os))) {
            addToZip(zos, dir, dir.getName(), new byte[1 << 16]);
        }
    }

    private static void addToZip(ZipOutputStream zos, File dir, String prefix, byte[] b) throws IOException {
        File[] files = dir.listFiles();
        if (files == null) return;
        Arrays.sort(files);
        for (File f : files) {
            String name = prefix + "/" + f.getName();
            if (f.isDirectory()) {
                addToZip(zos, f, name, b);
                continue;
            }
            zos.putNextEntry(new ZipEntry(name));
            try (InputStream in = new FileInputStream(f)) {
                int r;
                while ((r = in.read(b)) > 0) zos.write(b, 0, r);
            }
            zos.closeEntry();
        }
    }

    public static boolean delete(File dir) {
        return deleteRecursively(dir);
    }

    static boolean deleteRecursively(File f) {
        File[] files = f.listFiles();
        if (files != null) for (File c : files) deleteRecursively(c);
        return f.delete() || !f.exists();
    }
}
