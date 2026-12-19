# Preprueba de fidelidad OCR y traducción

Estado: **implementación inicial de métrica determinista**. La documentación define el contrato de evaluación. El cálculo CER ya cuenta con una implementación Kotlin y pruebas unitarias; la pantalla de comparación y el flujo completo siguen pendientes. No se ha modificado el motor OCR, el modelo GGUF ni los parámetros de inferencia.

## Objetivo

Añadir al benchmark de rendimiento una evaluación reproducible que permita localizar si un error nace en la imagen, en el reconocimiento OCR o en la traducción. La prueba debe contrastar:

1. La captura original (evidencia visual).
2. Una transcripción de referencia del texto visible, revisada manualmente.
3. El texto producido por OCR.
4. Una traducción de referencia del idioma original al español.
5. La traducción producida por Index-Translate-2B.

La imagen y sus textos deben permanecer en el dispositivo. Compartirlos con un evaluador externo será una acción explícita del usuario, nunca automática.

## Diseño: dos modos separados

### A. Diagnóstico sin referencia (preprueba)

Permite ejecutar OCR y traducción sobre una captura y generar un paquete de revisión:

- Imagen original o recorte conservado localmente.
- Texto OCR con cajas, orden de lectura y confianza, si el motor los proporciona.
- Traducción generada.
- Modelo, cuantización, contexto, temperatura, hilos y versión del motor.
- Tiempos de OCR, prefill, decode y latencia total.
- Hash SHA-256 de la imagen para identificar la muestra sin duplicarla.

Este modo **no debe inventar un porcentaje de fidelidad**. Sin transcripción y traducción de referencia, el sistema solo puede marcar posibles anomalías y dejar la evaluación semántica como pendiente.

### B. Evaluación con referencia (benchmark de calidad)

Para cada imagen de prueba, un revisor prepara y confirma:

- `source_reference`: transcripción fiel del texto que realmente aparece en la imagen, en el orden de lectura esperado.
- `translation_reference_es`: traducción española revisada por una persona o una fuente fiable.
- Idioma de origen (`ja` o `en`), juego/región (FGO JP/NA), tipo de texto y notas opcionales de contexto.

Se ejecuta el OCR y la traducción con la misma muestra y configuración controlada. La comparación se hace por etapas, no con una sola nota global.

## Métricas

### 1. OCR: imagen → texto reconocido

- **CER** (Character Error Rate): distancia de edición de caracteres entre OCR y transcripción de referencia, dividida por el número de caracteres de referencia.
- **WER** (Word Error Rate) cuando la segmentación por palabras sea apropiada para el idioma. Para japonés, CER debe ser la métrica principal; WER se reporta solo si el tokenizador y su versión están identificados.
- **Cobertura de regiones**: regiones de referencia detectadas y regiones extra/omitidas, si existe anotación de cajas.
- **Orden de lectura**: revisión separada para texto vertical/horizontal y bloques de diálogo.

No comparar directamente la salida OCR con una traducción: son idiomas distintos. La referencia OCR debe transcribir lo que aparece visualmente.

### 2. Traducción: texto fuente → español

- **Fidelidad semántica**: revisión humana de si conserva quién hace qué, intención, negación, causalidad, tiempo y matices relevantes.
- **Omisiones/adiciones**: contenido presente en la referencia y ausente en la salida, o contenido añadido sin apoyo.
- **Terminología**: nombres propios, Servants, Noble Phantasms, habilidades y glosario Fate.
- **Naturalidad**: español latinoamericano claro sin alterar el significado.
- **Consistencia**: mismo término traducido de forma coherente dentro de una escena.

BLEU/chrF u otras métricas automáticas pueden guardarse como señales auxiliares, pero no deben presentarse como puntuación de comprensión ni sustituir la revisión semántica.

### 3. Diagnóstico de extremo a extremo

Clasificar cada discrepancia:

- `OCR_ERROR`: la imagen contiene el texto, pero OCR lo leyó mal o lo omitió.
- `READING_ORDER_ERROR`: caracteres correctos con orden de lectura incorrecto.
- `TRANSLATION_ERROR`: el texto OCR coincide con la referencia, pero la traducción altera el sentido.
- `CONTEXT_OR_GLOSSARY_ERROR`: el sentido general se pierde por contexto o terminología.
- `REFERENCE_UNCERTAIN`: la imagen o la referencia no permiten una conclusión segura.

Esto evita culpar al traductor por un carácter que el OCR nunca reconoció.

## Flujo de uso propuesto

1. El usuario elige una captura desde el selector de imágenes o una muestra ya guardada.
2. La app conserva la imagen original localmente y ejecuta OCR.
3. La app ejecuta la traducción con la configuración seleccionada.
4. Una pantalla de comparación muestra imagen, cajas OCR, texto reconocido y traducción en paneles vinculados.
5. El usuario puede corregir la transcripción de referencia y añadir/confirmar la traducción de referencia.
6. Se calcula CER/WER donde proceda y se prepara un informe de diferencias.
7. El usuario puede exportar voluntariamente un informe JSON/CSV y, si lo desea, la imagen. La exportación debe advertir que las capturas pueden contener datos personales.

## Formato de muestra sugerido

```json
{
  "schema_version": 1,
  "sample_id": "fgo-jp-001",
  "image_sha256": "<sha256>",
  "source_language": "ja",
  "target_language": "es-419",
  "source_reference": "Texto japonés transcrito y revisado",
  "ocr_output": "Texto reconocido por el motor",
  "translation_reference_es": "Traducción de referencia revisada",
  "translation_output_es": "Salida de Index-Translate-2B",
  "engine": {
    "ocr": "pp-ocrv6-small",
    "translator": "Index-Translate-2B.Q4_K_M",
    "threads": 2,
    "context": 2048,
    "temperature": 0
  },
  "timings_ms": {
    "ocr": null,
    "prefill": null,
    "decode": null,
    "total": null
  },
  "review": {
    "ocr_cer": null,
    "ocr_wer": null,
    "semantic_fidelity": null,
    "dialogue_fidelity": null,
    "fate_terminology": null,
    "spanish_naturalness": null,
    "error_class": "REFERENCE_UNCERTAIN",
    "reviewer_notes": ""
  }
}
```

Los valores `null` significan “no medido”, nunca cero. Las notas y puntuaciones de revisión deben conservar quién o qué las produjo (usuario, revisor humano o evaluación asistida por IA).

## Reglas de puntuación

Cuando se use una escala de 0–100, mostrar criterios y evidencia junto a la nota. No generar una puntuación global si faltan referencias. La evaluación asistida por IA es orientativa: debe citar el fragmento de origen que sustenta cada discrepancia y permitir que el usuario la corrija. No usar una IA para validar sus propias traducciones sin referencia independiente.

## Implementación actual

- [x] Calculadora CER determinista en Kotlin, independiente del motor OCR y del traductor.
- [x] Normalización Unicode NFC y comparación por puntos de código, para no contar emojis u otros caracteres suplementarios como dos unidades UTF-16.
- [x] Casos unitarios para coincidencia, inserción, eliminación, sustitución, japonés con Unicode descompuesto, caracteres suplementarios, espacios y referencia vacía.
- [x] Pantalla Android de revisión con vista de la captura original, texto OCR, traducción generada y referencias editables.
- [x] Integración de la pantalla con el flujo OCR y la traducción local.
- [x] Cálculo CER desde la pantalla de revisión.
- [x] Clasificación manual de discrepancias y notas del revisor.
- [x] Exportación JSON explícita mediante el selector de documentos de Android, sin adjuntar la captura ni transmitirla.
- [x] Copia privada de la imagen de origen con límite de 32 MiB y SHA-256 de los bytes originales.
- [ ] WER con tokenizador japonés identificado y versionado.
- [ ] Pruebas instrumentadas del flujo completo y verificación física en el Vivo.
- [ ] CI debe compilar y ejecutar todas las pruebas de esta rama antes de considerar la implementación validada.

La calculadora CER devuelve una tasa nula cuando la referencia está vacía, en vez de mostrar un porcentaje engañoso. Conserva espacios y puntuación, por lo que las dos transcripciones deben seguir la misma política de preparación. Esta implementación no mide fidelidad semántica de traducción.

## Criterios de aceptación para la implementación completa

- [ ] El usuario puede seleccionar una imagen de prueba sin activar captura continua ni overlay.
- [ ] Se conserva la imagen original localmente y se asocia mediante hash con la salida OCR/traducción.
- [ ] Se muestran imagen, regiones OCR, texto reconocido y traducción lado a lado.
- [ ] El usuario puede introducir/corregir transcripción y traducción de referencia.
- [ ] CER se calcula de forma determinista; WER solo se habilita con tokenizador identificado.
- [ ] La evaluación semántica permanece “pendiente” sin referencia fiable.
- [ ] Cada discrepancia puede clasificarse por etapa (OCR, orden, traducción, contexto/glosario).
- [ ] Se registran configuración y latencias sin modificar los valores del motor.
- [ ] Exportar datos/imágenes requiere acción explícita y no sube contenido a servicios externos.
- [ ] Prueba instrumentada valida el flujo con al menos una muestra japonesa y una inglesa.
- [ ] La compilación y la prueba en el Vivo se verifican antes de declarar la función terminada.

La pantalla de comparación ya está conectada al módulo demo. El benchmark de CPU existente sigue siendo independiente y sus resultados (2 hilos, 6.77 tok/s mediana en la prueba reportada) se conservan como línea base, no como puntuación de calidad.
