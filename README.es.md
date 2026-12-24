# Mapa de señal (Android)

[English](README.md) · Español

App que recorre la casa con la cámara del móvil, reconstruye el plano (paredes y muebles con
sus medidas) y pinta encima un mapa de calor de la señal Wi-Fi, 4G y 5G.

Probada en simulación. Pensada para el Samsung Galaxy A16 5G, que es compatible con ARCore
y con la profundidad por cámara (Depth API).

## Instalar

1. Descarga `MapaSenal.apk` de la [última release](https://github.com/juanma-pacheco/mapasenal/releases/latest)
   en el móvil y ábrelo.
2. Android pedirá permiso para "instalar apps desconocidas" desde la app con la que lo abras
   (Archivos, Chrome...). Acéptalo para esa app.
3. Si te lo pide al abrirla, instala o actualiza **Servicios de Google Play para RA** desde Play Store.
4. Concede cámara y ubicación. La ubicación la exige Android para leer qué celda 4G/5G usas;
   la app no usa el GPS ni envía nada a internet.
5. Deja activada la ubicación del móvil (el ajuste general) durante la medición.

## Idioma

La app sigue el idioma del teléfono: español (castellano) si el teléfono está en español e inglés
en cualquier otro caso. Para cambiarlo, toca **Idioma** en la barra superior de la pantalla
principal y elige entre el idioma del teléfono, Español o English. El informe (`informe.txt`) y
el visor 3D exportado salen en el mismo idioma.

## Medir

1. "Nueva medición". Mueve el móvil despacio unos segundos hasta que desaparezca el aviso de
   "Buscando referencias".
2. Recorre la casa a paso lento con el móvil delante, a la altura del pecho. Apunta a paredes,
   suelo y muebles e inclina el móvil arriba y abajo de vez en cuando para que se vean las
   paredes de suelo a techo.
3. El minimapa de abajo a la izquierda muestra en gris lo que ya se ha "visto" y en azul tu
   recorrido: vuelve a las zonas que se vean vacías.
4. Buena luz y paredes con algo de detalle ayudan. Una pared blanca lisa de cerca cuesta más.
5. No salgas de la app durante la medición: al volver, el seguimiento puede reiniciarse.
6. "Terminar y procesar". En unos segundos verás el plano.

## Resultado

- Selector del mapa de calor: **Wi-Fi**, **4G**, **5G** o **Plano** (solo el plano). Una
  tecnología sale en gris si tiene menos de 5 medidas. En 4G y 5G, una segunda fila elige la
  magnitud: RSRP / RSRQ / SINR en 4G y SS-RSRP / SS-SINR en 5G (las que tu móvil haya reportado).
- Colores de rojo (malo) a verde (bueno). La raya de la leyenda marca el umbral de "malo"
  (p. ej. −67 dBm en Wi-Fi, que es lo mínimo recomendable para llamadas por wifi).
- La zona coloreada se vuelve más transparente cuanto más lejos está de una medida real.
- Muebles numerados con su caja; en el texto de abajo, largo × ancho y alto. Los contornos
  discontinuos son superficies con hueco debajo (mesas, estantes).
- Abajo: resumen con mediana, mínimo, máximo y % de medidas por debajo del umbral, y las
  celdas 4G/5G usadas (PCI, EARFCN, banda, CI, TAC), útil para reclamar a la operadora.
- "Ver en 3D": vista 3D del lugar, con la nube de puntos coloreada con las fotos de la cámara y
  el recorrido. Arrastra para girar, pellizca para acercar y baja la altura máxima para ver el
  interior sin el techo. Las paredes lisas sin textura no salen, porque la cámara no puede medir
  su distancia. Las mediciones anteriores a la versión 1.6 no tienen color y se ven coloreadas por
  altura.
- "Guardar imágenes": PNG de cada mapa en Imágenes/MapaSenal.
- "Exportar datos": zip con todo en Descargas/MapaSenal (session.json con las medidas y el
  recorrido, voxels.bin con la nube 3D, los PNG, informe.txt, nube.ply con la nube de puntos con
  color, que se abre con MeshLab, CloudCompare, Blender o visores web, y vista_3d.html, la misma
  vista 3D, que se abre en cualquier navegador sin conexión).
- El zip lleva también una carpeta `debug` con un registro de depuración de la captura, para
  poder analizar fuera del móvil problemas como un recorrido que se desvía o paredes que no se
  detectan. Contiene la pose de la cámara de cada fotograma tal como la dio ARCore en ese
  momento, la creación y cada corrección de los anclajes, los sensores de movimiento del móvil
  (acelerómetro, giroscopio, magnetómetro, vectores de rotación, gravedad), el barómetro y la luz
  ambiente, una foto de la cámara y una imagen de profundidad "raw" (con su confianza) por
  segundo, los planos detectados y los puntos de seguimiento. La clase `DebugRecorder` describe
  los ficheros. **Las fotos muestran las habitaciones medidas**: tenlo en cuenta antes de
  compartir el zip. Una captura de un minuto ocupa unos 5–10 MB más.

## Precisión esperada

- Paredes: posición con unos pocos centímetros de error si se han visto bien.
- Muebles: largo/ancho/alto con ±5–10 cm. Muebles altos pegados a la pared (armarios de
  casi 2 m) pueden quedar como parte de la pared.
- La profundidad por cámara se usa hasta 3,5 m: su error crece rápido con la distancia y más lejos
  se descarta.
- La señal móvil la reporta el módem cada 1–2 s; en 5G NSA algunos móviles no dan todos los
  valores de 5G.

## Cómo funciona

- `core/AnchoredCapture`: el seguimiento AR acumula deriva y ARCore la corrige de golpe cuando
  reconoce un sitio ya visto. Los puntos, el recorrido y las medidas se guardan relativos a anclajes
  de ARCore (uno por metro recorrido), que ARCore recoloca al corregir su mapa, y se pasan al mundo
  con la pose final de cada anclaje. Así las correcciones se aplican también a lo capturado antes.
  Sólo reciben datos nuevos los anclajes que ARCore está siguiendo.
- `core/FrameJumpDetector`: si ARCore pierde la referencia (p. ej. con la cámara pegada a una
  pared lisa) puede seguir con un mapa nuevo girado decenas de grados, y los anclajes del mapa
  anterior se quedan atrás. El giroscopio compara el giro que da ARCore entre fotogramas con el
  real; si hay un salto, los anclajes que se quedaron atrás se recolocan con el cambio estimado
  hasta que ARCore los reconozca. La pantalla de captura avisa cuando la cámara ve poca textura.
- `capture/DepthCollector`: profundidad "raw" de ARCore (hasta 3,5 m, cada imagen colocada con la
  pose de la cámara del instante en que se tomó) → puntos 3D → vóxeles de 5 cm, más puntos de
  seguimiento y planos detectados.
- `capture/SignalSampler`: cada 0,5 s lee Wi-Fi y red móvil y lo asocia a la posición AR.
- `core/MapBuilder` (Java puro, sin Android):
  1. suelo y techo por histograma de alturas; si el suelo no está a la misma altura en todas
     partes (escalones, un patio más bajo, deriva vertical) se mide por zonas de 1 m, partiendo
     de la altura a la que se llevaba el móvil por ahí, y cada punto se refiere al suelo que tiene
     debajo; además se mide el grosor con el que sale el suelo (la
     profundidad de la cámara da un suelo de varios centímetros) para no tomar ruido por muebles;
  2. rejilla de 10 cm: pared si ocupa casi hasta el techo (con techos altos de
     oficina bastan 2,2 m), objeto si está sobre el suelo y se ve
     al menos la mitad de veces que el suelo de debajo;
  3. paredes como segmentos (Hough iterativo, alineadas a la orientación dominante,
     esquinas cerradas), uniendo las dos caras de una pared gruesa y abriendo hueco donde el
     recorrido atraviesa una pared (una puerta);
  4. objetos como grupos conectados (los grupos grandes se parten por los puentes de una celda),
     medidos sobre los puntos 3D con caja orientada (alto: percentil 97 de los puntos, para que
     unos pocos puntos sueltos cerca del techo no cuenten); se quitan las cajas que cruza el recorrido;
  5. mapa de calor por distancia inversa con una distancia que penaliza cruzar paredes,
     recortado al interior de la vivienda.
- `app/src/test`: tests JUnit. Ejecutan el procesado sobre una casa simulada (`SyntheticHouse`) y
  sobre cinco mediciones reales (anonimizadas: sin identificadores de celda ni de Wi-Fi, sin móvil,
  operador ni fechas).
- `tools/SyntheticTest.java`: ejecuta la casa simulada y pinta los mapas en PNG.

## Compilar

La organización del código, cómo pasar los tests sin el SDK de Android, el formato del export y
las herramientas de análisis están en la [guía para desarrolladores](docs/DEVELOPMENT.md) (en inglés).

Android Studio (abrir la carpeta) o, con el SDK instalado:

    ./gradlew assembleRelease

GitHub Actions pasa los tests unitarios y Android Lint en cada push y pull request (los errores de
lint rompen el build; los avisos salen como anotaciones). Si pasan, compila el APK (se descarga desde los artifacts de la ejecución). Al
subir una etiqueta `v*` publica además una release con el APK. La clave de firma sale de los
secretos del repo `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS` y `KEY_PASSWORD`; sin ellos
se firma con la clave de depuración.

Tests unitarios y lint:

    ./gradlew testDebugUnitTest lintDebug

Para pintar la casa simulada en el ordenador (sólo hace falta un JDK):

    javac -d build/test app/src/main/java/app/mapasenal/core/*.java \
        app/src/test/java/app/mapasenal/core/SyntheticHouse.java tools/SyntheticTest.java
    java -cp build/test SyntheticTest
