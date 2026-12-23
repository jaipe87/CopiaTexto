# Reporte de compatibilidad y pruebas · Samsung Galaxy S25

Plantilla para registrar la validación real de **CopiaTexto** en el teléfono, según la sección 6 del plan.

## Datos del dispositivo

- Modelo: Samsung Galaxy S25
- Versión de Android:
- Versión de One UI:
- Versión de CopiaTexto: `1.0.0`
- Versión de Mercado Libre:
- Versión de Falabella Perú:

## 1. Compatibilidad por pantalla

| App | Pantalla | Modo de captura | Estado (Completa / Parcial / Bloqueada) | Notas |
| --- | --- | --- | --- | --- |
| Mercado Libre | Título y precio | Compartir captura | Pendiente | |
| Mercado Libre | Título y promoción | Botón rápido | Pendiente | |
| Mercado Libre | Descripción expandida | Varias capturas | Pendiente | |
| Falabella Perú | Título y modelo | Compartir captura | Pendiente | |
| Falabella Perú | Descripción expandida | Varias capturas | Pendiente | |
| Falabella Perú | Ficha técnica (2 columnas) | Compartir captura | Pendiente | |

## 2. Comparación con Galería de Samsung (20 fotos)

5 fotos por grupo: etiquetas de productos, boletas, carteles y documentos impresos.

| # | Grupo | Fragmento objetivo | CopiaTexto (OCR ok / 1er intento / seg) | Galería Samsung (OCR ok / 1er intento / seg) | Notas |
| - | ----- | ------------------ | --------------------------------------- | -------------------------------------------- | ----- |
| 1 | Etiqueta | | | | |
| 2 | Etiqueta | | | | |
| 3 | Etiqueta | | | | |
| 4 | Etiqueta | | | | |
| 5 | Etiqueta | | | | |
| 6 | Boleta | | | | |
| 7 | Boleta | | | | |
| 8 | Boleta | | | | |
| 9 | Boleta | | | | |
| 10 | Boleta | | | | |
| 11 | Cartel | | | | |
| 12 | Cartel | | | | |
| 13 | Cartel | | | | |
| 14 | Cartel | | | | |
| 15 | Cartel | | | | |
| 16 | Documento | | | | |
| 17 | Documento | | | | |
| 18 | Documento | | | | |
| 19 | Documento | | | | |
| 20 | Documento | | | | |

## 3. Lista de verificación de aceptación

- [ ] Galería de Samsung y Google Fotos: compartir, pulsación larga y copiar sin editor.
- [ ] Etiqueta con letra pequeña: lupa y copia exacta de códigos (`BK-8220VO/NG`, `60 W`, `S/ 129.90`).
- [ ] Boleta con columnas: seleccionar descripción sin cantidades ni precios vecinos.
- [ ] Foto HEIC girada / texto inclinado: resaltados alineados antes y después de zoom/girar/recortar.
- [ ] Cambio rápido de foto: solo se muestran resultados de la imagen actual.
- [ ] Tres capturas consecutivas: propuesta de línea repetida sin borrado automático.
- [ ] Permiso rechazado o pantalla bloqueada: no altera el portapapeles ni deja proyección activa.
- [ ] Modo avión desde el primer inicio: reconocimiento local sin descargas.
- [ ] 20 capturas directas seguidas: sin fugas de memoria ni servicios colgados.
