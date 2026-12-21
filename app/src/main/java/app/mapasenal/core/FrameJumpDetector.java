package app.mapasenal.core;

/**
 * Detecta cuándo ARCore cambia de golpe su sistema de referencia.
 *
 * Si ARCore pierde la referencia (por ejemplo con la cámara pegada a una pared lisa) puede seguir
 * con un mapa nuevo girado respecto al anterior: la orientación de la cámara salta decenas de
 * grados sin que el móvil haya girado. El giroscopio no tiene ese problema, así que se compara el
 * giro horizontal que da ARCore entre dos fotogramas seguidos con el que mide el giroscopio. Un
 * salto en la posición imposible para alguien que camina también cuenta.
 *
 * Al detectar un salto se estima la transformación del sistema anterior al nuevo, suponiendo que
 * el móvil está físicamente donde estaría si hubiera seguido a la misma velocidad. Ambos sistemas
 * tienen la Y vertical (ARCore los alinea con la gravedad), así que basta un giro alrededor de Y
 * más una traslación.
 *
 * Las poses son matrices 4x4 por columnas, de la cámara al mundo. No es segura entre hilos.
 */
public final class FrameJumpDetector {
    /** Diferencia de giro (rad) entre ARCore y el giroscopio que se considera un salto. */
    public static final double MAX_YAW_ERROR = Math.toRadians(5);
    /** Con la cámara muy inclinada el rumbo no está bien definido y no se compara. */
    public static final double MAX_PITCH = Math.toRadians(60);
    /** Desplazamiento (m) entre fotogramas seguidos que no puede ser caminar. */
    public static final float MAX_STEP = 0.5f;
    /** Velocidad máxima (m/s) que se admite durante una pérdida del seguimiento. */
    public static final float MAX_SPEED = 1.5f;
    /** Ventana (s) para estimar la velocidad al caminar. */
    private static final double VELOCITY_WINDOW = 0.5;

    private static final int HISTORY = 64;
    private final long[] histTs = new long[HISTORY];
    private final float[] histX = new float[HISTORY], histZ = new float[HISTORY];
    private int histCount, histNext;

    private boolean hasPrev;
    private long prevTs;
    private double prevYaw, prevHeading;
    private float prevX, prevY, prevZ;
    private boolean prevPitchOk;

    /** Último salto detectado: error de giro (rad), desplazamiento (m) y tiempo sin fotogramas (s). */
    public double lastYawError;
    public float lastStep;
    public double lastGap;

    /**
     * Procesa un fotograma con seguimiento.
     *
     * @param tsNs    marca de tiempo del fotograma (ns, mismo reloj que los sensores)
     * @param cam     pose de la cámara
     * @param heading rumbo del giroscopio en ese instante (rad, creciendo al girar a la derecha,
     *                sin saltos de 2π), o NaN si no hay giroscopio
     * @return transformación del sistema anterior al actual si ha habido un salto, o null
     */
    public float[] onFrame(long tsNs, float[] cam, double heading) {
        // Hacia donde mira la cámara: -Z de la cámara
        float fx = -cam[8], fy = -cam[9], fz = -cam[10];
        double yaw = Math.atan2(fx, -fz);
        boolean pitchOk = Math.abs(Math.asin(Math.max(-1f, Math.min(1f, fy)))) < MAX_PITCH;
        float x = cam[12], y = cam[13], z = cam[14];

        float[] jump = null;
        if (hasPrev) {
            double gap = (tsNs - prevTs) / 1e9;
            double err = 0;
            boolean rotJump = false;
            if (!Double.isNaN(heading) && !Double.isNaN(prevHeading) && pitchOk && prevPitchOk) {
                err = wrap((yaw - prevYaw) - (heading - prevHeading));
                rotJump = Math.abs(err) > MAX_YAW_ERROR;
            }
            float step = (float) Math.hypot(x - prevX, z - prevZ);
            boolean stepJump = step > MAX_STEP + MAX_SPEED * Math.max(0, gap - 0.1);
            if (rotJump || stepJump) {
                lastYawError = err;
                lastStep = step;
                lastGap = gap;
                // Dónde estaría el móvil en el sistema anterior si hubiera seguido caminando igual
                float[] v = velocity();
                float ox = prevX + (float) (v[0] * gap), oz = prevZ + (float) (v[1] * gap);
                jump = yawThenMove((float) -err, ox, prevY, oz, x, y, z);
                histCount = 0; // la velocidad del sistema anterior ya no vale
            }
        }
        hasPrev = true;
        prevTs = tsNs;
        prevYaw = yaw;
        prevHeading = heading;
        prevPitchOk = pitchOk;
        prevX = x;
        prevY = y;
        prevZ = z;
        histTs[histNext] = tsNs;
        histX[histNext] = x;
        histZ[histNext] = z;
        histNext = (histNext + 1) % HISTORY;
        if (histCount < HISTORY) histCount++;
        return jump;
    }

    /**
     * El rumbo del giroscopio deja de ser comparable con el anterior (p. ej. tras pausar la app y
     * volver a registrar el sensor): el siguiente fotograma sólo se compara por posición.
     */
    public void resetHeading() {
        prevHeading = Double.NaN;
    }

    /** Velocidad horizontal (vx, vz) en m/s de los últimos fotogramas. */
    private float[] velocity() {
        if (histCount < 2) return new float[2];
        int last = (histNext - 1 + HISTORY) % HISTORY;
        int first = last;
        for (int k = 1; k < histCount; k++) {
            int i = (last - k + HISTORY) % HISTORY;
            if ((histTs[last] - histTs[i]) / 1e9 > VELOCITY_WINDOW) break;
            first = i;
        }
        double dt = (histTs[last] - histTs[first]) / 1e9;
        if (dt < 0.1) return new float[2];
        return new float[]{(float) ((histX[last] - histX[first]) / dt), (float) ((histZ[last] - histZ[first]) / dt)};
    }

    /**
     * Giro de {@code angle} rad alrededor de Y (matriz Ry estándar: resta angle al rumbo de lo que
     * transforma) seguido de la traslación que lleva el punto (ox, oy, oz) a (nx, ny, nz).
     */
    static float[] yawThenMove(float angle, float ox, float oy, float oz, float nx, float ny, float nz) {
        float c = (float) Math.cos(angle), s = (float) Math.sin(angle);
        float[] m = AnchoredCapture.translation(0, 0, 0);
        m[0] = c;
        m[2] = -s;
        m[8] = s;
        m[10] = c;
        m[12] = nx - (c * ox + s * oz);
        m[13] = ny - oy;
        m[14] = nz - (-s * ox + c * oz);
        return m;
    }

    static double wrap(double a) {
        while (a > Math.PI) a -= 2 * Math.PI;
        while (a < -Math.PI) a += 2 * Math.PI;
        return a;
    }
}
