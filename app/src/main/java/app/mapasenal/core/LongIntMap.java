package app.mapasenal.core;

import java.util.Arrays;

/** Tabla hash long -> int con direccionamiento abierto, sin objetos por entrada. */
public final class LongIntMap {
    private static final long EMPTY = Long.MIN_VALUE;

    private long[] keys;
    private int[] vals;
    private int size;
    private int mask;

    public LongIntMap(int expected) {
        int cap = 16;
        while (cap < expected * 2) cap <<= 1;
        alloc(cap);
    }

    private void alloc(int cap) {
        keys = new long[cap];
        Arrays.fill(keys, EMPTY);
        vals = new int[cap];
        mask = cap - 1;
        size = 0;
    }

    private static int hash(long k) {
        k ^= (k >>> 33);
        k *= 0xff51afd7ed558ccdL;
        k ^= (k >>> 33);
        k *= 0xc4ceb9fe1a85ec53L;
        k ^= (k >>> 33);
        return (int) k;
    }

    public void add(long k, int delta) {
        if ((size + 1) * 10 >= keys.length * 6) rehash();
        int i = hash(k) & mask;
        while (true) {
            long kk = keys[i];
            if (kk == EMPTY) {
                keys[i] = k;
                vals[i] = delta;
                size++;
                return;
            }
            if (kk == k) {
                vals[i] += delta;
                return;
            }
            i = (i + 1) & mask;
        }
    }

    public int get(long k) {
        int i = hash(k) & mask;
        while (true) {
            long kk = keys[i];
            if (kk == EMPTY) return 0;
            if (kk == k) return vals[i];
            i = (i + 1) & mask;
        }
    }

    public int size() {
        return size;
    }

    private void rehash() {
        long[] ok = keys;
        int[] ov = vals;
        alloc(ok.length * 2);
        for (int i = 0; i < ok.length; i++) {
            if (ok[i] != EMPTY) add(ok[i], ov[i]);
        }
    }

    public interface Visitor {
        void visit(long key, int value);
    }

    public void forEach(Visitor v) {
        for (int i = 0; i < keys.length; i++) {
            if (keys[i] != EMPTY) v.visit(keys[i], vals[i]);
        }
    }
}
