# P0: captura continua de pantalla para FGO

## Implementado en esta rama

- `ScreenCaptureService` usa MediaProjection tras el diálogo de consentimiento del sistema.
- La captura vive en un foreground service con notificación persistente y tipo `mediaProjection`.
- `ImageReader.acquireLatestImage()` descarta fotogramas antiguos; `maxImages=2` evita reservar un tercer buffer de pantalla.
- Se lee la luminancia de una cuadrícula pequeña en la región inferior. No se crea un Bitmap ni se ejecuta OCR si no hay cambios suficientes.
- El gate conserva la última muestra procesada, no la última muestra recibida, para que los cambios graduales no desaparezcan por acumulación.
- Solo al detectar un cambio se copia el ROI inferior (80% del ancho, desde el 58% de la altura) a un Bitmap.
- La cola de OCR mantiene como máximo un fotograma pendiente: uno nuevo reemplaza al anterior y el Bitmap descartado se recicla.
- La sesión se detiene al revocar Android la proyección, al pulsar Detener o al destruir la Activity.
- El callback de resize de Android 14+ recrea el ImageReader y reajusta el VirtualDisplay.
- No se escriben capturas en disco ni se transmiten imágenes. La traducción sigue usando el puente local existente y se activa manualmente con el último resultado.

## Correcciones de ciclo de vida y memoria

- Callback de MediaProjection registrado y desregistrado usando la misma instancia.
- Parada serializada en el hilo de captura para evitar cerrar ImageReader mientras se procesa un frame.
- `Image.close()` y reciclado de Bitmap en bloques `finally`.
- Buffer de captura reducido de tres imágenes a dos.
- Cola latest-wins para que una inferencia lenta no acumule Bitmaps.
- Limpieza idempotente de VirtualDisplay, ImageReader, MediaProjection, HandlerThread y estado del frame gate.
- Error de lectura de frame ahora detiene y limpia la sesión, en vez de dejar una captura activa con la interfaz indicando que se detuvo.

## Límites deliberados

- El ROI es una primera región inferior genérica para FGO, no un detector semántico del cuadro de diálogo. Hay que validar su posición en retrato, paisaje y pantallas con menús.
- PP-OCRv6 Small sigue trabajando en horizontal. No se ha añadido soporte vertical.
- La salida de OCR del ROI todavía no transforma las coordenadas a espacio de pantalla completo. Es suficiente para revisar texto y traducirlo, pero no para dibujar un overlay posicionado.
- La traducción no se ejecuta automáticamente en cada frame. El usuario decide cuándo enviar el último resultado al servicio local.
- El overlay flotante aún no forma parte de este P0.
- MediaProjection puede no capturar superficies protegidas (`FLAG_SECURE`) y Android puede detener la sesión en cualquier momento.
- No se declara validación física en el Vivo hasta instalar el APK y completar la matriz de pruebas.

## Pruebas

`FrameChangeGateTest` cubre primer frame, frame idéntico, ruido pequeño, cambio significativo, acumulación gradual, cambio de resolución y reset.

CI debe ejecutar `:chaldea-ocr-demo:check` y `:chaldea-ocr-demo:assembleDebug`. Después se requiere prueba manual en Android 16:

1. Conceder y revocar permiso de captura.
2. Iniciar/detener 20 veces.
3. Mantener FGO quieto y confirmar que no hay OCR repetido.
4. Cambiar una línea de diálogo y comprobar que el OCR se actualiza.
5. Cambiar orientación o tamaño de ventana.
6. Bloquear pantalla y comprobar que Android detiene la sesión y libera recursos.
7. Soak de 15 y 30 minutos con PSS/RSS, CPU, temperatura, batería y errores registrados.