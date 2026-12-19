# Chaldea-OCR: especialización en novelas visuales, videojuegos e ilustraciones

Estado: propuesta técnica y plan de validación. No declara un motor ganador ni cambia el motor Android estable.

## Objetivo

Construir una canalización local, modular y eficiente para extraer texto japonés e inglés de:

- cuadros de diálogo y placas de hablante de novelas visuales;
- texto integrado en ilustraciones, CG y escenas de anime/juegos;
- interfaces de juego, menús, misiones, inventarios y subtítulos;
- texto vertical, efectos sonoros y composición mixta;
- secuencias de vídeo, evitando volver a reconocer fotogramas casi idénticos.

El producto debe seguir funcionando sin red después de descargar los modelos, y ser viable en Android ARM64 con memoria limitada.

## Qué aporta cada candidato

### MeikiOCR

Fuente: https://github.com/rtr46/meikiocr

Fortalezas observadas/documentadas:
- Está diseñado para texto renderizado en videojuegos, no para documentos genéricos.
- Pipeline de dos etapas: detección de líneas y reconocimiento por caracteres.
- Devuelve caracteres, cajas y confianza por carácter, lo que permite conservar incertidumbre.
- En el smoke real de CI del 19-12-2026 ejecutó inferencia sobre la imagen de demostración upstream, devolvió cinco líneas y tardó 136.79 ms en el runner Ubuntu. Esto solo confirma que el adaptador y el modelo ejecutan; no es una medida comparable ni una evaluación de FGO.

Límites que debemos tratar:
- Máximo documentado de 64 regiones y 48 caracteres por línea.
- El texto vertical está en beta.
- El dominio de videojuegos no garantiza precisión en ilustraciones con lettering, efectos, texto manuscrito o fondos muy complejos.
- No se debe confundir confianza por carácter con confianza calibrada entre motores.
- El adaptador inicial no conservaba la confianza por carácter ni medía memoria.

### PP-OCRv6 Manga v0.3

Fuente: https://huggingface.co/Kellenok/PP-OCRv6_manga

Fortalezas declaradas por su model card:
- Está entrenado/orientado a manga, anime e ilustraciones en japonés y chino.
- Pipeline ligero ONNX FP16: detector aproximado de 0.92 MB y reconocedor de 10.71 MB.
- Diccionario de 19,053 símbolos, con cobertura JIS X 0208 nivel 1 y 2.
- La tarjeta publica resultados separados para manga, webtoons, ilustraciones y efectos sonoros. En su conjunto de ilustraciones reporta CER end-to-end de 14.92% y recall del detector de 89.22% para v0.3. Son resultados del autor, no una garantía sobre FGO ni nuestras capturas.

Desventajas que debemos medir:
- Un CER de ilustraciones cercano al 15% deja margen importante de error.
- Los falsos positivos pueden incluir texto decorativo, marcas de agua, furigana o elementos del fondo.
- La detección y el orden de lectura de paneles/columnas son problemas distintos del reconocimiento de caracteres.
- El modelo de lenguaje opcional se describe como experimental y no recomendado para producción.
- No asumir que es mejor para interfaces limpias o texto de diálogo de videojuegos.

### Baseline Android actual

El módulo Paddle Android ya usa PP-OCRv6-small multilingüe con ONNX Runtime y validación de hashes. Su README documenta que está orientado a texto horizontal y que el modo vertical no está implementado de forma fiable. Se mantiene como baseline hasta completar la comparación con Manga v0.3 y MeikiOCR.

## Arquitectura propuesta: perfiles, no una mezcla indiscriminada

1. **Preanálisis barato de imagen**: resolución, orientación, contraste local, densidad de texto, relación de aspecto de regiones y posible tipo de escena.
2. **Perfil GAME_UI_DIALOGUE**: prioriza MeikiOCR para diálogo y texto renderizado de juego. Aplicar umbrales conservadores y mantener confianza por carácter.
3. **Perfil ILLUSTRATION_MANGA**: prioriza PP-OCRv6 Manga para ilustraciones, CG, manga y texto integrado en fondos.
4. **Perfil MIXED_SCENE**: ejecutar primero el detector más adecuado; invocar el segundo motor solo en regiones sin cubrir o de baja confianza. No ejecutar siempre ambos modelos sobre toda la imagen.
5. **Perfil VERTICAL_TEXT**: orientar/segmentar columnas, conservar dirección de lectura japonesa y comparar Meiki vertical beta con alternativas verticales. Nunca ordenar por coordenada X sin conocer la dirección.
6. **Perfil VIDEO**: muestrear fotogramas solo cuando cambie la escena o el texto; asociar regiones entre fotogramas, conservar texto estable y descartar duplicados temporales.
7. **Normalizador común**: texto, idioma/script estimado, polígono/caja, confianza por carácter, motor, perfil, orientación, tiempo y errores. No descartar regiones dudosas; marcarlas como inciertas.

El enrutador inicial debe ser explicable y configurable. No introducir un clasificador pesado hasta que los datos demuestren que las reglas geométricas/visuales no bastan.

## Tabla de desventajas y correcciones

| Problema | Motor afectado | Corrección en Chaldea-OCR |
|---|---|---|
| Límite de regiones/caracteres | MeikiOCR | detectar saturación; dividir regiones grandes y ejecutar segundo pase solo en zonas recortadas |
| Texto vertical menos fiable | MeikiOCR | detector de orientación, rotación por columna y orden japonés explícito; marcar beta hasta medir |
| Lettering/efectos sobre ilustración | MeikiOCR | fallback localizado a Manga v0.3 y revisión de regiones con baja confianza |
| Falsos positivos en fondos y furigana | Manga v0.3 | filtro de tamaño/solapamiento, supresión de duplicados y política explícita para furigana |
| Lectura de orden compleja | ambos | agrupación por bloques, orientación, proximidad y layout; no concatenar todas las líneas por Y |
| Confianzas no comparables | ambos | guardar score crudo y calibrar por motor/perfil con un conjunto etiquetado |
| Memoria/latencia de dos modelos | ambos | carga bajo demanda, caché limitada, ejecución secuencial y medición de RSS/heap en dispositivo |
| Texto repetido en vídeo | ambos | muestreo por cambio de escena y deduplicación temporal |
| Texto de UI confundido con diálogo | ambos | perfil de juego con regiones y reglas de layout; conservar categoría OTHER |
| Errores de OCR corregidos de forma inventada | postproceso | corrección contextual solo si mejora CER en validación; nunca sustituir silenciosamente el original |

## Dataset y evaluación

Crear un conjunto privado y sin spoilers con capturas propias del usuario, si las proporciona. No subir capturas privadas ni imágenes de juego a CI. Cada muestra tendrá transcripción manual y, cuando sea posible, polígonos de texto.

Separar las particiones por juego/escena, no por recortes casi idénticos:
- diálogo horizontal;
- nombres de hablantes;
- menús/UI;
- CG e ilustraciones;
- texto vertical;
- efectos sonoros/lettering;
- subtítulos y texto pequeño;
- fotogramas consecutivos de vídeo.

Métricas obligatorias:
- CER y exact match por perfil y tipo de escena;
- precisión/recall de detección cuando existan cajas anotadas;
- tasa de falsos positivos y texto UI filtrado incorrectamente;
- orden de lectura y separación hablante/diálogo;
- latencia mediana y p95 tras warm-up;
- pico de memoria, tamaño de modelos, temperatura y consumo sostenido;
- fallos por imagen y tasa de fallback.

No comparar CPU contra GPU ni incluir carga inicial de modelos en una latencia y excluirla de otra. Publicar resultados sintéticos solo como prueba del harness, nunca como precisión real.

## Plan de implementación por fases

### Fase A: fiabilidad de adaptadores
- conservar confianza por carácter de MeikiOCR y agregarla a nivel línea sin perder el dato original;
- registrar pico de memoria del proceso y errores por imagen;
- hacer que el smoke workflow no falle si GitHub Actions agota la cuota de artefactos;
- mantener el resultado visible en logs como evidencia de ejecución.

### Fase B: PP-OCRv6 Manga v0.3 real
- fijar revisión exacta, hashes, licencia y dependencias;
- verificar el ejemplo upstream ONNX/OpenVINO;
- exportar polígonos completos, confianza y orden de lectura al esquema común;
- comparar FP32/FP16 si la ejecución lo permite.

### Fase C: evaluación representativa
- construir un pequeño conjunto etiquetado de diálogo, UI e ilustración;
- evaluar cada motor por separado y por perfil;
- no seleccionar ganador global si hay ganadores distintos por categoría.

### Fase D: fusión selectiva
- fusionar detecciones con IoU/NMS y deduplicación de texto;
- preservar el origen de cada región y sus scores;
- invocar segundo motor solo en zonas no resueltas;
- agregar lectura vertical y continuidad de vídeo como módulos separados.

### Fase E: Android ARM64
- integrar primero el candidato que supere las métricas del dispositivo;
- probar en el Vivo ARM64 objetivo con memoria, latencia y temperatura;
- cargar modelos bajo demanda y permitir desactivar cada perfil;
- conservar fallback y rollback; no reemplazar el baseline antes de pasar pruebas.

## Criterio de aceptación

No declarar especialización lograda hasta tener resultados en capturas reales etiquetadas y pruebas en Android ARM64. El éxito significa que Chaldea-OCR elige el motor correcto para cada escena, conserva incertidumbre y evita trabajo duplicado, no que un único OCR gane todos los casos.
