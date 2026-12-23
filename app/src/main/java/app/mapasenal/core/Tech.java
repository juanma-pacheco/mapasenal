package app.mapasenal.core;

import java.util.ArrayList;
import java.util.List;

/** Tecnología de radio de una métrica: lo que se elige primero en el selector del mapa de calor. */
public enum Tech {
    WIFI("Wi-Fi"),
    LTE("4G"),
    NR("5G");

    public final String label;

    Tech(String label) {
        this.label = label;
    }

    /** Métricas de esta tecnología, la principal (intensidad) primero. */
    public List<Metric> metrics() {
        List<Metric> out = new ArrayList<>();
        for (Metric m : Metric.values()) if (m.tech == this) out.add(m);
        return out;
    }
}
