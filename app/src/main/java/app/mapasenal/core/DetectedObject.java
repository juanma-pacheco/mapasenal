package app.mapasenal.core;

import java.util.Locale;

/** Objeto (mueble, electrodoméstico...) detectado como bloque con caja orientada. */
public final class DetectedObject {
    public int id;
    /** Centro en planta (m, mundo). */
    public float cx, cz;
    /** Lado largo y lado corto de la huella (m). */
    public float length, width;
    /** Ángulo del lado largo (radianes, sentido horario en el plano X-Z visto desde arriba). */
    public float angle;
    /** Altura máxima y mínima observadas sobre el suelo (m). */
    public float height, bottom;
    public float area;
    /** Superficie con suelo visible debajo (mesa, encimera volada, estante). */
    public boolean elevated;

    public boolean isElevated() {
        return elevated;
    }

    public String sizeClass() {
        if (height < 0.6f) return "bajo";
        if (height < 1.3f) return "medio";
        return "alto";
    }

    public String describe() {
        return String.format(Locale.ROOT, "%d: %.2f × %.2f m, alto %.2f m%s",
                id, length, width, height,
                isElevated() ? String.format(Locale.ROOT, ", superficie a %.2f m con hueco debajo (mesa/estante)", bottom) : "");
    }
}
