# Integración Chaldea-OCR ↔ ChaldeaTranslator

## Flujo implementado

1. Chaldea-OCR decodifica la captura en Android.
2. PP-OCRv6 Small reconoce texto localmente y produce regiones con coordenadas y confianza.
3. La app de demostración envía únicamente las primeras 32 regiones no vacías a `http://127.0.0.1:8000/v1/translate/ocr`.
4. ChaldeaTranslator aplica su glosario Fate y llama al servidor llama.cpp local.
5. La respuesta conserva el ID de cada región, texto original, traducción, confianza y bounding box. La app muestra ambos textos y las coordenadas.

La imagen nunca sale del dispositivo. El puente HTTP solo acepta HTTP sin cifrar para `127.0.0.1` y `localhost`; la configuración de seguridad Android bloquea cleartext para otros dominios. La clave API se guarda en las preferencias privadas de la app de demostración.

## Preparación en el dispositivo

1. Inicia ChaldeaTranslator en Termux con `bash scripts/termux-local.sh start`.
2. Comprueba que la API local responde en `http://127.0.0.1:8000/health/ready`.
3. Copia la clave generada en `$HOME/.config/chaldeatranslator/api.key`.
4. Abre Chaldea OCR Test, pulsa **Configurar ChaldeaTranslator** y pega la clave.
5. Selecciona una captura de FGO y espera a que termine PaddleOCR.
6. Pulsa **Traducir texto reconocido**.

Ambas aplicaciones deben ejecutarse en el mismo dispositivo. La API de Termux debe permanecer enlazada a loopback; no cambies el host a `0.0.0.0`.

## Límites actuales

- La integración es una prueba funcional dentro de la app demo, no una interfaz flotante ni una captura continua sobre FGO.
- Se traducen como máximo 32 regiones por solicitud para limitar memoria, latencia y carga de inferencia.
- Las regiones se traducen individualmente y de forma secuencial en la API actual; diálogos divididos en varias cajas pueden necesitar agrupación antes de traducir.
- La app usa el perfil `dialogue` por ahora. La clasificación de diálogo, interfaz, narración y habilidades será una mejora posterior.
- Requiere que el usuario inicie ambos procesos locales y configure la clave. No se usa nube ni API de pago.

## Contrato HTTP

El endpoint está documentado en `ChaldeaTranslator/docs/API.md`: `POST /v1/translate/ocr`. Los identificadores y las coordenadas se devuelven sin alteración para que una futura capa de superposición pueda posicionar las traducciones.