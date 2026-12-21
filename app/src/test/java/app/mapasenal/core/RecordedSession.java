package app.mapasenal.core;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.GZIPInputStream;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Medición real exportada por la app (session.json + voxels.bin), guardada como recurso de test
 * en src/test/resources/sessions/&lt;nombre&gt;/. Las copias del repo están anonimizadas: sin
 * identificadores de celda ni de Wi-Fi, sin modelo de móvil ni operador, y con el tiempo
 * empezando en 0.
 */
public final class RecordedSession {
    private static final int MAGIC = 0x4D534E31; // "MSN1", como SessionStore

    public VoxelCloud cloud;
    public final List<Sample> samples = new ArrayList<>();
    public float[] path = new float[0];
    public float floorHint = Float.NaN;

    public static RecordedSession load(String name) throws IOException, JSONException {
        RecordedSession s = new RecordedSession();
        String base = "/sessions/" + name + "/";
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(
                new GZIPInputStream(open(base + "voxels.bin.gz")), 1 << 16))) {
            if (in.readInt() != MAGIC) throw new IOException("Fichero de vóxeles no válido");
            float voxel = in.readFloat();
            int n = in.readInt();
            s.cloud = new VoxelCloud(voxel);
            for (int i = 0; i < n; i++) s.cloud.addVoxel(in.readInt(), in.readInt(), in.readInt(), in.readInt());
        }
        String text;
        try (InputStream in = open(base + "session.json")) {
            text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        JSONObject root = new JSONObject(text);
        s.floorHint = (float) root.optDouble("floorHint", Double.NaN);
        JSONArray pa = root.getJSONArray("path");
        s.path = new float[pa.length()];
        for (int i = 0; i < pa.length(); i++) s.path[i] = (float) pa.getDouble(i);
        JSONArray sa = root.getJSONArray("samples");
        for (int i = 0; i < sa.length(); i++) {
            JSONObject o = sa.getJSONObject(i);
            float[] v = Sample.emptyValues();
            for (Metric m : Metric.values()) {
                if (o.has(m.name())) v[m.ordinal()] = (float) o.getDouble(m.name());
            }
            s.samples.add(new Sample(o.getLong("t"), (float) o.getDouble("x"), (float) o.getDouble("y"),
                    (float) o.getDouble("z"), v));
        }
        return s;
    }

    public MapResult build() {
        return MapBuilder.build(cloud, samples, path, floorHint, null, null);
    }

    private static InputStream open(String resource) throws IOException {
        InputStream in = RecordedSession.class.getResourceAsStream(resource);
        if (in == null) throw new IOException("No está el recurso de test " + resource);
        return in;
    }
}
