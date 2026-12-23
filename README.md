# CopiaTexto para Android

Aplicación Android nativa (Kotlin + Jetpack Compose + Material 3 + ML Kit Text Recognition v2 integrado) para **seleccionar y copiar texto directamente sobre fotografías y capturas de pantalla**, inspirada en **Texto en vivo** del iPhone.

100 % local y sin conexión: no requiere cuentas, servidores, claves de API ni servicios de accesibilidad.

## Características implementadas

- **Apertura directa y compartida (`ShareReceiverActivity`)**: admite `ACTION_SEND` y `ACTION_SEND_MULTIPLE` (`image/*`) desde Galería de Samsung, Google Fotos o la barra de captura de pantalla, además del selector nativo de fotos de Android (sin pedir permisos amplios de almacenamiento).
- **Visor interactivo tipo Texto en vivo (`PhotoViewerScreen`)**:
  - Imagen a pantalla completa sin recuadros permanentes.
  - Pulsación larga sobre una palabra para resaltarla con dos marcadores arrastrables.
  - **Lupa** desplazada sobre el dedo mientras se ajusta un marcador.
  - Menú flotante contextual (**Copiar**, **Todo**, **Editar**, **Compartir** solo texto).
  - Zoom y desplazamiento (pellizcar/arrastrar) manteniendo la selección anclada a las letras.
  - Botón **Ver texto** con modos **Bloque**, **Línea**, **Área** y **Lista** accesible de líneas.
  - Ajustes temporales sobre una copia: **Girar**, **Recortar y volver a leer**, **Contraste** y **Deshacer**.
- **OCR local integrado (`TextRecognizer`)**: usa `com.google.mlkit:text-recognition` con el modelo latino incluido en el APK para funcionar en **modo avión desde el primer inicio**. Incluye procesamiento por franjas con solapamiento para capturas verticales muy largas.
- **Revisión precisa (`EditorScreen`)**: texto editable con controles nativos de Android, vista de referencia original para contrastar `0/O`, `1/I` y `5/S`, modos **Una línea** / **Conservar párrafos**, **Deshacer**, **Compartir** y **Copiar**.
- **Varias capturas (`MultiPageScreen`)**: miniaturas numeradas, reordenamiento, selección por página y detección de líneas repetidas entre páginas consecutivas (nunca borra texto sin confirmación del usuario).
- **Botón rápido de Android (`CaptureTileService` + `ProjectionService`)**: tile **Copiar pantalla** en el panel de ajustes rápidos que solicita consentimiento puntual con `MediaProjection`, guarda un único fotograma en memoria (expira en 2 minutos), libera todos los recursos de inmediato y publica una notificación con acción **Seleccionar texto**.

## Compilación con Gradle Wrapper

Requisitos:
- JDK 17 o superior
- Android SDK con `platforms;android-35` y `build-tools;35.0.0`

```bash
# Ejecutar pruebas unitarias JVM
./gradlew testDebugUnitTest

# Compilar APK de depuración
./gradlew assembleDebug
```

El APK de prueba se genera en `app/build/outputs/apk/debug/app-debug.apk`.

### APK firmada de distribución

Mantén tu archivo `.jks` / `.keystore` y `keystore.properties` **fuera del repositorio** (ya están incluidos en `.gitignore`).

## Instalación y pruebas en Samsung Galaxy S25

1. Instala `app-debug.apk` en el dispositivo (por USB con `adb install -r app/build/outputs/apk/debug/app-debug.apk` o copiando el APK).
2. **Desde Galería de Samsung o Google Fotos**: abre una foto o captura → **Compartir → CopiaTexto** → mantén pulsada una palabra → ajusta los extremos → pulsa **Copiar**.
3. **Configurar el botón rápido**: abre CopiaTexto → pulsa **Agregar botón rápido** (en Android 13+ se pedirá permiso de notificaciones para el aviso de resultado). También puedes editar el panel rápido de One UI y arrastrar **Copiar pantalla**.
4. **Mercado Libre / Falabella Perú**:
   - Para títulos de varias líneas: comparte la captura, selecciona el título y elige **Editar → Una línea → Copiar**.
   - Para descripciones largas: toma varias capturas consecutivas dejando una línea en común, ábrelas desde **Elegir fotos o capturas**, pulsa **Unir selección**, confirma los duplicados y pulsa **Copiar**.

## Privacidad y permisos

El `AndroidManifest.xml` **no solicita** `INTERNET`, `CAMERA`, `RECORD_AUDIO`, `READ_EXTERNAL_STORAGE` ni `BIND_ACCESSIBILITY_SERVICE`.

Permisos declarados:
- `FOREGROUND_SERVICE` y `FOREGROUND_SERVICE_MEDIA_PROJECTION`: únicamente durante la captura puntual solicitada desde el botón rápido.
- `POST_NOTIFICATIONS`: opcional en Android 13+ para mostrar la acción **Seleccionar texto** tras una captura rápida.

## Pruebas en dispositivo

Consulta [COMPATIBILIDAD_S25.md](COMPATIBILIDAD_S25.md) para registrar la validación en el Galaxy S25 y la comparación con Galería de Samsung.
