package app.mapasenal.core;

import static org.junit.Assert.assertEquals;

import java.util.HashMap;
import java.util.Map;
import java.util.Random;

import org.junit.Test;

public class LongIntMapTest {
    @Test
    public void missingKeyReturnsZero() {
        assertEquals(0, new LongIntMap(4).get(123L));
    }

    @Test
    public void accumulatesValuesPerKey() {
        LongIntMap m = new LongIntMap(4);
        m.add(5L, 2);
        m.add(5L, 3);
        m.add(-7L, 1);
        assertEquals(5, m.get(5L));
        assertEquals(1, m.get(-7L));
        assertEquals(2, m.size());
    }

    @Test
    public void growsBeyondInitialCapacityLikeHashMap() {
        LongIntMap m = new LongIntMap(1);
        Map<Long, Integer> ref = new HashMap<>();
        Random rnd = new Random(1);
        for (int i = 0; i < 50_000; i++) {
            long k = rnd.nextInt(20_000) - 10_000L * rnd.nextInt(3);
            int d = rnd.nextInt(5) + 1;
            m.add(k, d);
            ref.merge(k, d, Integer::sum);
        }
        assertEquals(ref.size(), m.size());
        for (Map.Entry<Long, Integer> e : ref.entrySet()) assertEquals((int) e.getValue(), m.get(e.getKey()));
        Map<Long, Integer> visited = new HashMap<>();
        m.forEach(visited::put);
        assertEquals(ref, visited);
    }
}
