# Base técnica: traducción continua de pantalla para FGO

Estado: investigación y diseño técnico. No implica que la captura continua o la superposición ya estén implementadas.

Rama de trabajo: `research/live-screen-translation-evidence`, basada en `feature/chaldea-translator-bridge`.

## 1. Decisión ejecutiva

No crear otro motor OCR ni reemplazar la biblioteca existente. La siguiente etapa debe conectar el OCR Android experimental y el puente local de ChaldeaTranslator mediante una capa nueva de captura, planificación de fotogramas, deduplicación y superposición.

La primera versión debe priorizar **modo de región de diálogo de FGO**, no OCR continuo de todos los píxeles. Mantener un modo de pantalla completa como etapa posterior.

Arquitectura propuesta:

```text
Activity / permisos
       |
MediaProjection foreground service
       |
VirtualDisplay -> ImageReader
       |
Frame gate: latest frame + luminance/tile change detection
       |
ROI selector / FGO dialogue region
       |
Bitmap crop (solo si hay cambio)
       |
PaddleOcrEngine (horizontal) / Tesseract jpn_vert (vertical)
       |
Block grouping + reading order + stable-text dedupe
       |
ChaldeaTranslator local HTTP bridge (loopback)
       |
Translation result keyed by source block ID
       |
Overlay renderer (positioned, draggable, pause/stop)
```

## 2. Estado real del repositorio revisado

La rama `feature/chaldea-translator-bridge` contiene:

- `:chaldea-ocr`: contrato común de entrada, resultados, regiones y errores.
- `:chaldea-ocr-paddle`: adaptador Android PP-OCRv6 sobre ONNX Runtime/OpenCV, con sesiones de detector y reconocedor mantenidas en memoria.
- Adaptador Tesseract en el módulo core para el diagnóstico y el japonés vertical.
- `:chaldea-ocr-demo`: selector de imagen, preparación de modelos, OCR y cliente HTTP para ChaldeaTranslator.
- `ChaldeaTranslatorClient`: envía texto, confianza y bounds; la captura original permanece local. El HTTP sin cifrar se limita a loopback.
- `OcrEngine.recognize` acepta `CancellationSignal`; Paddle comprueba cancelación entre etapas, pero una llamada ONNX ya iniciada no se interrumpe de forma forzosa.

Límites confirmados al revisar código:

1. El manifest de la demo no declara todavía servicio `mediaProjection`, `FOREGROUND_SERVICE_MEDIA_PROJECTION`, notificación de captura ni permiso de overlay.
2. `MainActivity` procesa imágenes elegidas por el usuario; no hay servicio de captura continua, `VirtualDisplay`, `ImageReader` ni ventana flotante.
3. PP-OCRv6 Small en este adaptador rechaza explícitamente `VERTICAL`; el fallback Tesseract japonés vertical necesita validación de calidad y orden en capturas reales.
4. La demo muestra traducción en su Activity y coordenadas en texto, no dibuja traducciones encima del juego.
5. La petición actual limita a 32 regiones. La documentación de integración indica que la API actual traduce regiones individualmente/secuencialmente; conviene agrupar el bloque de diálogo y evaluar un contrato batch antes de usarlo en cada frame.
6. El motor se mantiene vivo en la demo mediante un único worker. La futura sesión continua debe conservar esa propiedad y evitar inicializar ONNX por fotograma.

Por tanto, el siguiente trabajo no es “hacer otro OCR”: es crear y probar el runtime de captura y la capa de presentación, sin romper los adaptadores existentes.

## 3. Evidencia externa y qué significa

### 3.1 Android oficial: captura y ciclo de vida

La documentación oficial de MediaProjection establece:

- La captura usa un token de consentimiento del usuario.
- En Android 14+ cada sesión nueva requiere consentimiento; un token no se puede reutilizar para crear varias sesiones de captura.
- Para apps modernas se declara el tipo de foreground service `mediaProjection` y su permiso específico.
- Registrar `MediaProjection.Callback` y liberar `VirtualDisplay`, `Surface` y recursos cuando se invoque `onStop()`.
- En Android 15 QPR1+ el usuario puede detener la proyección desde el chip de sistema y el bloqueo de pantalla detiene la sesión.
- `onCapturedContentResize()` debe manejar cambios de tamaño/orientación.

Fuente: https://developer.android.com/media/grow/media-projection

La API de `ImageReader.acquireLatestImage()` descarta imágenes antiguas y es adecuada para procesamiento en tiempo real. Requiere margen de buffers suficiente (`maxImages >= 2`) y cerrar cada `Image` adquirida; de lo contrario puede agotarse el buffer o producirse `IllegalStateException`.

Fuente: https://developer.android.com/reference/android/media/ImageReader

### 3.2 Referencia de implementación con mediciones: ScreenTranslation

Se examinó el proyecto público https://github.com/Arimacose/ScreenTranslation, en especial `docs/DEVICE_TEST.md`. Su documentación contiene pruebas de dispositivo Android 16/HyperOS, no solo opiniones.

Resultados documentados por ese proyecto:

- En un A/B de cinco minutos, una optimización calcula una firma de luminancia directamente desde `Image.Plane` y evita materializar un Bitmap si no hay cambio.
- Construcciones/bytes de Bitmap: −83,58 %.
- CPU equivalente a un núcleo: −15,01 %.
- Pico PSS: −12,52 %.
- RSS mediano: −15,48 %.
- Ambas ejecuciones: 300 segundos, un PID, thermal status 0, cero errores OCR/procesamiento y cero crash/ANR/OOM.
- Otra prueba de 15 minutos documenta MediaProjection, VirtualDisplay y servicio persistentes, con PSS, temperatura y CPU medidos.
- La misma documentación registra fallos reales y sus correcciones: overlay que se reintroducía en OCR, texto nuevo descartado por una regla de similitud demasiado agresiva, permiso de overlay específico de ROM y limpieza tras detener la proyección.

Fuente de mediciones y límites: https://github.com/Arimacose/ScreenTranslation/blob/main/docs/DEVICE_TEST.md

**Interpretación:** la detección de cambios antes de crear Bitmaps es la optimización candidata número uno. No copiar cifras como promesa: el equipo de referencia es Xiaomi 15 Pro, no el Vivo V2436; las pruebas de OCR descritas no son un benchmark FGO japonés. Reproducir el A/B en nuestro hardware y con nuestras capturas antes de aceptar el cambio.

### 3.3 OCR: separar juego y CG

PP-OCRv6 Small oficial declara soporte multilingüe que incluye japonés. En su benchmark interno publicado, Small muestra 88,2 % de precisión de reconocimiento en la categoría japonesa y 79,7 % en pantalla. Son cifras del benchmark del proveedor, no CER de FGO ni mediciones en nuestro teléfono.

Fuente: https://github.com/PaddlePaddle/PaddleOCR/blob/main/docs/version3.x/algorithm/PP-OCRv6/PP-OCRv6.en.md

PP-OCRv6 Manga v0.3 es un candidato separado para CG/ilustraciones. Su model card publica 5,98 % CER en manga, 2,74 % en webtoons y 14,92 % en ilustraciones, con 89,22 % de recall de detección en ilustraciones. El pipeline ONNX/OpenVINO publicado es CPU y el modelo no está todavía integrado en nuestro adaptador Android. No reemplazar PP-OCRv6 Small para UI/dialogue basándose solo en esta tabla.

Fuente: https://huggingface.co/Kellenok/PP-OCRv6_manga

### 3.4 YouTube

Se intentó buscar tutoriales y demostraciones con el conector YouTube Transcript. El servicio respondió que la cuota diaria ya estaba agotada (límite alcanzado antes de obtener vídeos/transcripciones utilizables). No se extraen conclusiones técnicas de vídeos no leídos. La base de esta versión se apoya en documentación Android, repositorios/código y resultados medidos. Se puede repetir la búsqueda de vídeos cuando se restablezca la cuota y contrastar cada afirmación con código o pruebas.

## 4. Diseño técnico recomendado

### Fase A: captura robusta

Crear un módulo/capa independiente, sin acoplarla al motor OCR:

- `ScreenCaptureService`: foreground service con tipo `mediaProjection`, notificación visible y acción explícita Stop.
- `MediaProjectionController`: obtiene el consentimiento desde Activity, consume el resultado una sola vez, registra callback y controla el estado.
- `CaptureFrameSource`: crea `VirtualDisplay` y `ImageReader`; expone frames efímeros, no guarda capturas.
- `CaptureSessionState`: estados Idle, AwaitingConsent, Running, Paused, Stopping, Stopped y Error.
- Limpieza idempotente: cerrar Image, ImageReader, Surface, VirtualDisplay, callback, worker y overlay en Stop/onStop/error.

No iniciar captura al arrancar el teléfono ni reusar silenciosamente el token. El usuario siempre ve el estado de captura y puede detenerla desde la notificación/overlay.

### Fase B: evitar trabajo inútil

1. Consumir el frame más reciente con `acquireLatestImage()`; cerrar siempre el objeto Image en `finally`.
2. Calcular una firma de luminancia/tile directamente desde los planes del Image, teniendo en cuenta rowStride, pixelStride y formato real.
3. No crear Bitmap si el ROI no cambió por encima del umbral calibrado.
4. Si cambió, comparar solo tiles/regiones candidatas; materializar un crop del ROI, no un Bitmap de pantalla completa.
5. Mantener cola de tamaño 1 y política latest-wins: un frame nuevo sustituye al pendiente si OCR todavía no empezó.
6. Cancelar trabajo obsoleto con CancellationSignal entre etapas. Nunca intentar interrumpir a la fuerza una llamada nativa ONNX en ejecución.
7. Usar muestreo adaptativo: rápido al detectar cambio; espaciar progresivamente cuando la escena queda quieta. Los intervalos exactos se determinan con benchmark en Vivo, no se fijan por intuición.
8. Reutilizar sesiones OCR y buffers de tamaño acotado. No recargar modelos por frame.

### Fase C: diálogo como unidad semántica

- Primer perfil: ROI configurable del cuadro de diálogo FGO y nombre del personaje.
- Detectar cajas y reconstruir líneas/bloques antes de traducir.
- Orden japonés: horizontal y vertical deben ser rutas distintas y probadas. No inferir orden vertical a partir de una lista de rectángulos sin validación.
- Identidad estable por bloque: geometría aproximada + texto normalizado + escena/generación.
- No traducir el mismo bloque mientras permanece estable.
- No descartar un cambio real solo porque sea parecido al texto anterior. Validar texto nuevo durante una ventana corta y permitir cambios pequeños, puntuación, números y nombres.
- Mantener la traducción asociada al ID y a la versión del texto de origen; una respuesta tardía no puede reemplazar una traducción más nueva.
- Para el primer MVP, enviar un bloque de diálogo agrupado, no 32 llamadas separadas.

### Fase D: overlay sin bucle de realimentación

- Overlay pequeño y arrastrable, con original y traducción, anclado a la región origen.
- Controles: Pausar/Reanudar, Mostrar/Ocultar, Copiar, Congelar texto, Ajustar región y Detener.
- No interceptar toques del juego fuera de los controles visibles.
- Evitar que la traducción vuelva a entrar al OCR. En modo pantalla completa, enmascarar la región física del overlay antes de detección/OCR; comprobar también el comportamiento real de captura de ventana en el Vivo.
- Posicionar etiquetas dentro de los límites visibles y evitar barra de estado, navegación y colisiones entre traducciones.
- No declarar compatibilidad con contenido protegido/DRM o pantallas `FLAG_SECURE`; Android puede impedir capturarlas.

### Fase E: integración con ChaldeaTranslator

- Mantener API en loopback y enviar solo texto/metadata necesaria, nunca screenshot.
- Añadir timeout, cancelación de petición, request ID y generación de escena.
- Agrupar el diálogo y contexto cercano en una petición cuando el contrato del traductor lo soporte.
- Respuesta tardía, duplicada o de generación anterior no se publica.
- Mantener el modelo y el servidor local activos; exponer estado de disponibilidad, no bloquear el hilo UI.
- Registrar latencias y conteos, no texto OCR, traducciones, claves ni imágenes.

## 5. Prioridad de implementación

| Prioridad | Trabajo | Motivo | Criterio para avanzar |
|---|---|---|---|
| P0 | Captura MediaProjection + notificación + limpieza | Sin captura no existe traducción en pantalla | Start/stop, revocación y bloqueo limpian todos los recursos |
| P0 | ImageReader + frame gate | Evita OCR y asignaciones constantes | A/B medido: CPU, PSS/RSS, bitmaps y frames omitidos |
| P0 | ROI diálogo FGO | Reduce coste y ruido de UI/CG | Captura de diálogo reconocida con coordenadas correctas |
| P0 | OCR -> bloque -> ChaldeaTranslator | Cierra la cadena funcional | Una traducción aparece para el bloque correcto |
| P0 | Overlay con Stop/Pause | Resultado visible y controlable | No tapa controles ni se reintroduce al OCR |
| P1 | Estabilidad, dedupe y latest-wins | Evita parpadeo y respuestas antiguas | Texto estable no se retraduce; cambio real sí |
| P1 | Vertical japonés | Requisito de novelas visuales y ciertos diseños | Corpus vertical anotado, CER y orden de lectura |
| P2 | Full-screen incremental | Más cobertura, más consumo | Supera 15 min sin regresiones de memoria/temperatura |
| P2 | PP-OCRv6 Manga para CG | Especialización en ilustraciones | Bench FGO-CG propio demuestra mejora neta |

## 6. Protocolo de benchmark y aceptación

### Corpus

Crear un conjunto de capturas FGO propias y anotadas manualmente, separado por:

- Diálogo horizontal: nombre, líneas, puntuación, cambios mínimos.
- Texto vertical.
- UI: menús, misiones, inventario, habilidades y botones.
- Batalla/evento: números, etiquetas y texto pequeño.
- CG/ilustración: lettering y texto integrado en la imagen.

Separar train/tuning y test final. Las imágenes sintéticas sirven para pruebas unitarias del harness, nunca como precisión real. Registrar SHA-256 de cada fixture y versión de anotación.

### OCR

- CER normalizado y exactitud de bloque.
- Recall/precision de regiones con IoU >= 0.50.
- Exact match por categoría.
- Orden de lectura correcto.
- Latencia cold/warm, mediana y P95.
- Fallos, timeout, cancelaciones y cobertura.
- No eliminar del denominador imágenes fallidas o regiones no detectadas.

### Runtime Android

En el Vivo V2436 / Android 16 / Snapdragon SM4450 / Adreno 613:

- Inicio, consentimiento, revocación, Stop, bloqueo/desbloqueo y rotación.
- 15 minutos en modo ROI; luego 15 minutos en pantalla completa.
- Registrar PSS, RSS, VmHWM, CPU, temperatura, thermal status, batería, latencia y conteo de frames.
- 30 minutos como prueba de resistencia antes de etiquetar una build como estable.
- 20 ciclos rápidos Start/Stop.
- Verificar que no crece la cola, no hay OCR duplicado en pantalla quieta, no hay crash/ANR/OOM y todos los recursos desaparecen tras Stop.
- Registrar el SHA-256 del APK probado y la revisión exacta del código/modelo.

Los valores del Vivo deben ser la línea base de aceptación. No trasladar límites medidos en Xiaomi como si fueran datos del Vivo.

### UX y privacidad

- Inicio guiado en pocos pasos: preparar traductor, conceder overlay, iniciar captura, seleccionar modo.
- Mostrar claramente si OCR, traductor o captura no están disponibles.
- Mantener Stop siempre accesible.
- Pausar sin destruir la sesión; detener sí destruye recursos.
- No guardar capturas, OCR ni traducciones por defecto.
- No enviar imágenes ni texto a servicios externos.
- No usar AccessibilityService para leer el contenido de FGO; la ruta principal es MediaProjection con consentimiento explícito.

## 7. Riesgos que no debemos ocultar

1. El adaptador PP-OCRv6 actual no resuelve texto japonés vertical.
2. El benchmark PP-OCRv6 Manga no demuestra rendimiento Android en nuestro dispositivo.
3. La inferencia ONNX en curso no se puede cancelar de forma instantánea.
4. Un overlay puede contaminar la captura si se captura pantalla completa; necesita enmascarado y prueba en dispositivo.
5. La API actual puede traducir muchas regiones secuencialmente; el bloque de diálogo necesita agrupación/batch.
6. El usuario puede revocar MediaProjection, bloquear pantalla o iniciar otra proyección; el sistema debe terminar limpiamente.
7. La captura continua puede consumir batería/temperatura incluso si el OCR es rápido; la detección de cambios es prioritaria.
8. El Vivo no está disponible en CI. La automatización valida contrato y regresiones, pero la aceptación final de captura, overlay, térmica y rendimiento requiere el APK instalado en el dispositivo real.

## 8. Fuentes consultadas

- Android Developers, Media projection: https://developer.android.com/media/grow/media-projection
- Android API, ImageReader: https://developer.android.com/reference/android/media/ImageReader
- Android foreground service types: https://developer.android.com/develop/background-work/services/fgs/service-types
- ScreenTranslation, device test matrix and measured A/B: https://github.com/Arimacose/ScreenTranslation/blob/main/docs/DEVICE_TEST.md
- ScreenTranslation, repository: https://github.com/Arimacose/ScreenTranslation
- PaddleOCR PP-OCRv6 official model documentation: https://github.com/PaddlePaddle/PaddleOCR/blob/main/docs/version3.x/algorithm/PP-OCRv6/PP-OCRv6.en.md
- PP-OCRv6 Manga v0.3 model card and benchmark: https://huggingface.co/Kellenok/PP-OCRv6_manga

## 9. Veredicto

La vía con mejor fundamento para Chaldea-OCR es:

1. Reutilizar PP-OCRv6 Small Android para el primer perfil horizontal de diálogo/UI.
2. Implementar MediaProjection + ImageReader + frame gate + ROI, con métricas antes/después.
3. Agrupar las cajas del diálogo y conectar una sola traducción local por bloque estable.
4. Mostrar el resultado en un overlay controlable y evitar la realimentación del propio overlay.
5. Añadir vertical japonés y OCR de CG como perfiles especializados, después de medirlos por separado.

La referencia externa demuestra que este tipo de arquitectura y optimización se puede validar con números. Nuestra aceptación solo llegará cuando la misma cadena pase las pruebas en el Vivo y con capturas FGO anotadas.
