package app.mapasenal.core;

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

    public String describe(Lang L) {
        return L.format(L.object(), id, length, width, height,
                isElevated() ? L.format(L.objectElevated(), bottom) : "");
    }
}
