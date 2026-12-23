package app.mapasenal.core;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.Test;

public class Cloud3DTest {
    @Test
    public void colorCloudAveragesPositionAndColourPerCube() {
        ColorCloud c = new ColorCloud(0.1f, 4);
        c.add(0.01f, 0.02f, 0.03f, 100, 0, 50);
        c.add(0.05f, 0.06f, 0.07f, 200, 100, 150);
        c.add(0.55f, 0.02f, 0.02f, 10, 20, 30);
        for (int i = 0; i < 40; i++) c.add(1f + i, 0, 0, 1, 2, 3); // obliga a crecer
        assertEquals(42, c.size());
        List<float[]> seen = new ArrayList<>();
        c.forEach((x, y, z, r, g, b, n) -> {
            if (n == 2) seen.add(new float[]{x, y, z, r, g, b});
        });
        assertEquals(1, seen.size());
        assertArrayEquals(new float[]{0.03f, 0.04f, 0.05f, 150, 50, 100}, seen.get(0), 1e-5f);
    }

    @Test
    public void mergedColoursFollowTheirAnchor() {
        AnchoredCapture ac = new AnchoredCapture(0.05f);
        int a = ac.addAnchor(AnchoredCapture.translation(0, 0, 0));
        ac.colors(a).add(1f, 0.5f, 0f, 255, 0, 0);
        ac.colors(-1).add(-2f, 0f, 0f, 0, 255, 0);
        ac.setPose(a, AnchoredCapture.translation(0, 0, 3f));
        Cloud3D m = ac.mergedColors();
        assertEquals(2, m.size());
        assertArrayEquals(new float[]{1f, 0.5f, 3f, -2f, 0f, 0f}, m.xyz, 1e-5f);
        assertArrayEquals(new byte[]{(byte) 255, 0, 0, 0, (byte) 255, 0}, m.rgb);
    }

    @Test
    public void writesABinaryPly() throws IOException {
        Cloud3D c = new Cloud3D(new float[]{1f, 2f, 3f, -1f, 0.5f, 0f}, new byte[]{10, 20, 30, (byte) 200, 0, 1}, "foto");
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        c.writePly(bo);
        byte[] all = bo.toByteArray();
        String text = new String(all, StandardCharsets.US_ASCII);
        int end = text.indexOf("end_header\n") + "end_header\n".length();
        assertTrue(text.startsWith("ply\nformat binary_little_endian 1.0\n"));
        assertTrue(text.contains("element vertex 2\n"));
        assertEquals(end + 2 * 15, all.length);
        ByteBuffer b = ByteBuffer.wrap(all, end, 30).order(ByteOrder.LITTLE_ENDIAN);
        assertEquals(1f, b.getFloat(), 0f);
        assertEquals(2f, b.getFloat(), 0f);
        assertEquals(3f, b.getFloat(), 0f);
        assertEquals(10, b.get());
        b.position(b.position() + 2 + 12);
        assertEquals((byte) 200, b.get());
    }

    @Test
    public void limitKeepsPointsSpreadOverTheCloud() {
        float[] xyz = new float[300];
        byte[] rgb = new byte[300];
        for (int i = 0; i < 100; i++) xyz[3 * i] = i;
        Cloud3D c = new Cloud3D(xyz, rgb, "foto");
        assertSame(c, c.limit(100));
        Cloud3D l = c.limit(10);
        assertEquals(10, l.size());
        assertEquals(0f, l.xyz[0], 0f);
        assertEquals(90f, l.xyz[27], 0f);
    }

    @Test
    public void oldSessionsAreColouredByHeightWithoutSingleHits() {
        VoxelCloud v = new VoxelCloud(0.1f);
        v.addVoxel(0, 0, 0, 5);
        v.addVoxel(0, 20, 0, 5);
        v.addVoxel(3, 3, 3, 1); // ruido
        Cloud3D c = Cloud3D.byHeight(v);
        assertEquals(2, c.size());
        assertEquals("altura", c.coloring);
        int low = c.xyz[1] < c.xyz[4] ? 0 : 1;
        assertEquals(0.05f, c.xyz[3 * low + 1], 1e-6f);
        assertEquals(Cloud3D.heightColor(0f), rgb(c, low));
        assertEquals(Cloud3D.heightColor(1f), rgb(c, 1 - low));
        assertTrue("lo bajo es azul", (Cloud3D.heightColor(0f) & 0xFF) > (Cloud3D.heightColor(0f) >> 16));
    }

    private static int rgb(Cloud3D c, int i) {
        return ((c.rgb[3 * i] & 0xFF) << 16) | ((c.rgb[3 * i + 1] & 0xFF) << 8) | (c.rgb[3 * i + 2] & 0xFF);
    }

    @Test
    public void viewerTemplateGetsEveryPlaceholderFilled() throws IOException {
        File f = new File("src/main/assets/vista_3d.html");
        if (!f.exists()) f = new File("app/src/main/assets/vista_3d.html");
        String template = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
        for (String key : new String[]{"__TITLE__", "__POINTS__", "__COLORS__", "__PATH__", "__COLORING__", "__LANG__"}) {
            assertTrue(key, template.contains(key));
        }
        Cloud3D c = new Cloud3D(new float[]{1f, 2f, 3f}, new byte[]{1, 2, 3}, "foto");
        String html = c.viewerHtml(template, "Medición <21/12>", new float[]{0f, 1f, 2f, 3f, 4f, 5f}, Lang.ES);
        assertFalse(html.contains("__"));
        assertTrue(html.contains("Medición &lt;21/12&gt;"));
        Matcher m = Pattern.compile("new Float32Array\\(b64\\(\"([^\"]*)\"\\)\\)").matcher(html);
        assertTrue(m.find());
        ByteBuffer pts = ByteBuffer.wrap(Base64.getDecoder().decode(m.group(1))).order(ByteOrder.LITTLE_ENDIAN);
        assertEquals(12, pts.remaining());
        assertEquals(2f, pts.getFloat(4), 0f);
    }
}
