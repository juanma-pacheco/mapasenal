package app.mapasenal.core;

/**
 * Magnitudes de señal que la app registra y puede pintar como mapa de calor.
 * worst/best fijan la escala de color (rojo -> verde); badBelow marca el umbral
 * a partir del cual la calidad se considera mala para llamadas y navegación.
 */
public enum Metric {
    WIFI_RSSI("Wi-Fi RSSI", "dBm", -90f, -40f, -67f),
    LTE_RSRP("4G RSRP", "dBm", -125f, -75f, -105f),
    LTE_RSRQ("4G RSRQ", "dB", -20f, -5f, -15f),
    LTE_SINR("4G SINR", "dB", -5f, 25f, 3f),
    NR_RSRP("5G SS-RSRP", "dBm", -125f, -75f, -105f),
    NR_SINR("5G SS-SINR", "dB", -5f, 25f, 3f);

    public static final int COUNT = values().length;

    public final String label;
    public final String unit;
    public final float worst;
    public final float best;
    public final float badBelow;

    Metric(String label, String unit, float worst, float best, float badBelow) {
        this.label = label;
        this.unit = unit;
        this.worst = worst;
        this.best = best;
        this.badBelow = badBelow;
    }

    /** 0 = peor, 1 = mejor. */
    public float normalize(float v) {
        float t = (v - worst) / (best - worst);
        return t < 0f ? 0f : (t > 1f ? 1f : t);
    }
}
