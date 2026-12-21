package app.mapasenal.core;

import static org.junit.Assert.assertEquals;

import java.util.HashMap;
import java.util.Map;

import org.junit.Test;

public class VoxelCloudTest {
    private static Map<String, Integer> contents(VoxelCloud c) {
        Map<String, Integer> out = new HashMap<>();
        c.forEach((ix, iy, iz, n) -> out.put(ix + "," + iy + "," + iz, n));
        return out;
    }

    @Test
    public void pointsInSameVoxelAccumulate() {
        VoxelCloud c = new VoxelCloud(0.05f);
        c.addPoint(0.01f, 0.01f, 0.01f, 1);
        c.addPoint(0.04f, 0.02f, 0.03f, 2);
        assertEquals(1, c.size());
        assertEquals(Integer.valueOf(3), contents(c).get("0,0,0"));
    }

    @Test
    public void negativeCoordinatesRoundDown() {
        VoxelCloud c = new VoxelCloud(0.05f);
        c.addPoint(-0.01f, -1.40f, -0.06f, 1);
        assertEquals(Integer.valueOf(1), contents(c).get("-1,-28,-2"));
    }

    @Test
    public void voxelIndicesRoundTrip() {
        VoxelCloud c = new VoxelCloud(0.05f);
        int[][] idx = {{0, 0, 0}, {-1, 2, -3}, {1000, -1000, 999}, {(1 << 20) - 1, -(1 << 20), 0}};
        for (int[] i : idx) c.addVoxel(i[0], i[1], i[2], 4);
        Map<String, Integer> got = contents(c);
        assertEquals(idx.length, got.size());
        for (int[] i : idx) assertEquals(Integer.valueOf(4), got.get(i[0] + "," + i[1] + "," + i[2]));
    }
}
