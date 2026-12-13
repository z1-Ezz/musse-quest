# Musse para Meta Quest 3 — v3.4 (presencia como la imagen aprobada)

APK panel 2D de Horizon OS (`es.z.mussequest`, versionCode 8 / 3.2) que
carga la web oficial de Muse (https://muse.ai): es la Musse real, con tu
cuenta y tu memoria. Actualiza sobre versiones anteriores sin desinstalar
(misma firma); conserva sesión y modelo de voz.

## Novedades v3.4 (diseño aprobado por Z en imagen)
1. **Presencia como la imagen**: Musse grande y centrada ocupando el panel
   transparente, sin ventana/marco/tarjeta/disco portal; sombra suave bajo
   ella; bocadillo blanco pequeño centrado debajo; micro/dictar abajo-
   izquierda, ✕ colgar abajo-derecha (en llamada), CC/CAM mínimos arriba.
   Asset: frames idle reales del avatar web (pestañeo/mirada/cabeza/pelo,
   camiseta XXL mostaza, mechón rojo) a mayor tamaño. Intento de aislar el
   avatar animado real de la llamada web por JS (video/canvas a pantalla);
   si la web no lo expone, fallback frames.
2. **Cámara pantalla grande**: al pulsar 📷 o decir «qué estoy viendo» se
   intenta redimensionar el panel a 1280×800 y la retícula va a todo el
   perímetro; al salir vuelve a 320×500 (tamaño app móvil). Horizon puede
   limitar el redimensionado: entonces retícula a bordes del panel actual.
3. **Subtítulos reales**: causa del fallo — el sondeo solo buscaba
   selectores de chat inexistentes en llamada y volcaba a bocadillo casual.
   Ahora MutationObserver + escaneo amplio (aria-live/caption/transcript)
   cada 0,7 s y volcado al permanente; Musse se encoge 22 % y sube al
   hablar con CC permanente. Si la web no expone texto en llamada, límite
   documentado: no hay API de transcripción de la llamada.
4. **Ruta 3D real**: modelo fotorealista anclado exige app inmersiva
   Spatial SDK/Unity + asset 3D riggeado (glTF/FBX con blendshapes y
   animaciones idle/habla); en panel 2D esto es la aproximación máxima.

## Novedades v3.2 (transparencia total + retícula con clip)

1. **Transparencia TOTAL, sin velo gris**: fondos del cristal a alpha 0
   (antes alpha 46 acumulado en raíz + capa, que se veía como
   transparencia gris), ventana sin atenuación (alpha 1.0; antes 0,97
   lavaba avatar y botones) y halo del avatar reducido a casi nada.
   Solo se ven el avatar vivo y los botones. Límite del sistema: si
   Horizon OS fuerza superficie opaca en el panel, ese fondo no lo
   puede quitar la app; todo lo nuestro es alpha 0.
2. **Modo cámara con retícula y clip** (📷 o «¿qué estoy viendo?»):
   - Al entrar, **el avatar desaparece** y solo queda la retícula 4:3
     tipo gafas inteligentes de Meta (esquinas marcadas, velo fuera del
     marco): lo que entra en la retícula es exactamente lo que se graba
     (cámara passthrough 1280×960); lo de fuera queda fuera.
   - Empieza a grabar un **clip MP4 H.264** (12 fps) desde que pulsas,
     con indicador **● REC m:ss / 1:00**, mientras preguntas en voz
     alta («¿qué estás viendo?», «¿qué te parece esto?»…). Tu pregunta
     se transcribe offline (Vosk) y se graba en WAV; al enviar se mezcla
     dentro del MP4 como pista AAC si se puede.
   - **Detección de silencio**: cuando te callas ~2,8 s, para el clip y
     lo envía solo al chat de Muse con tu pregunta transcrita en el
     texto. También botón **⏹ Enviar ya**. Máximo **60 s** por clip con
     aviso a los 55 s.
   - **No sale del modo al responder**: tras enviar sigue «viendo a
     través» con la retícula puesta y empieza otro clip para la
     siguiente pregunta. Salida solo manual: **✕ Salir** (o atrás);
     al salir vuelve el avatar.
   - Fallback honesto: si el chat web no acepta adjuntar vídeo (input
     con accept solo imagen, clip >12 MB o error JS), envía hasta 4
     **fotogramas clave JPEG + tu pregunta transcrita** y lo avisa en
     pantalla. Adjuntar por JS al input de muse.ai sigue siendo mejor
     esfuerzo.
   - En llamada de voz web el micro lo manda la llamada: el clip va sin
     transcripción ni audio mezclado y se para con ⏹ o al llegar a 60 s
     (la pregunta la oye Musse por la llamada).
   - Permiso de cámara como en v3.1: secuencial + botón ⚙ ajustes.

## Novedades v3.1 (fallos de la v3.0 corregidos)

1. **Avatar VIVO, no foto estática**: frames reales de la animación idle
   del avatar web (`avatar-…-16-attempt-…-rgba.webm`, 5 s): pestañeo,
   desplazamiento de mirada, giro de cabeza y pelo, extraídos a hoja de
   60 frames a 12 fps con alpha (chroma del fondo verde + despill),
   desvanecido lateral/inferior y bucle ping-pong. Centrado con margen
   en el cristal (88 % del ancho), sin recorte por los bordes de la
   ventana. Encima respiración/balanceo y parallax en modo 3D. Límite:
   el asset fuente es retrato/medio busto, sin manos en cuadro; no hay
   cuerpo entero ni gestos de manos reales hasta generar un asset nuevo.
2. **Subtítulos que se ven**: al activar CC aparece al instante el
   globito «Subtítulos activados ✓» (permanente: queda debajo y Musse
   sube; casual: con cada frase), alto contraste, elevación y
   bringToFront sobre avatar y botones. En llamada se sondea la web
   cada 2,5 s buscando el texto de Musse para el globito; si la web no
   lo expone, el permanente queda con «Musse está hablando…», nunca
   invisible. Causa del fallo v3.0: en llamada nadie alimentaba el
   globito (solo mensajes de sistema) y el aviso era efímero.
3. **Permiso de cámara**: se pide de uno en uno (la API de Meta solo
   maneja una petición cada vez; pedir ambos juntos podía no mostrar
   diálogo): primero `horizonos.permission.HEADSET_CAMERA`, si se
   deniega `android.permission.CAMERA`. Si ambos se deniegan aparece el
   botón «⚙ Abrir ajustes» que abre los ajustes de la app; al volver
   con el permiso concedido, captura sola.
   - Ruta manual en el visor: **Ajustes → Privacidad y seguridad →
     Permisos de aplicaciones → Cámaras del visor → Musse → Permitir**
     (o en los ajustes de la app: Permisos → Cámara → Permitir).
   - **SideQuest no concede este permiso**: no aparece como opción ahí.
   - Por ADB (PC conectado al visor):
     `adb shell pm grant es.z.mussequest horizonos.permission.HEADSET_CAMERA`
     `adb shell pm grant es.z.mussequest android.permission.CAMERA`
     Comprobar: `adb shell dumpsys package es.z.mussequest | grep -i CAMERA`

## Novedades v3.0 (lista de Z aplicada entera)

1. **Sin marco, transparencia intacta** (de la v2.3, probada: «funciona súper bien»).
2. **Botones estilo Horizon OS**: píldoras translúcidas oscuras con borde
   sutil y texto claro, como la interfaz del sistema.
3. **Botón pequeñito «✕ Colgar»** rojo debajo de Musse, visible solo en llamada.
4. **Avatar actual en vez de hada**: tu avatar pixel art de Muse (pelo negro
   muy largo con mechón rojo mate, flequillo, pecas, sombra ahumada,
   camiseta XXL mostaza), recortado con alpha suave en pelo/bordes, efecto
   retrato. Asset local `res/drawable-nodpi/avatar_musse.png`.
5. **Animado 2D/3D provisional**: flotación, respiración, balanceo y pulso
   con tu voz. Botón **2D/3D** arriba a la izquierda: el 3D es pseudo-3D por
   capas (sombra, capa de pelo con parallax, leve perspectiva), **no** un
   modelo 3D real — fase de pruebas para que decidas.
6. **Subtítulos CC**: botón arriba a la izquierda, tres modos: casual
   (globito efímero), **permanente** (globito debajo y Musse se desplaza
   hacia arriba, como en la app de Android) y apagado.
7. **📷 Ver a través** (esquina superior derecha, o decir «¿qué estoy
   viendo?»): Passthrough Camera API de Horizon OS (Camera2, Quest 3/3S,
   v74+; permiso `horizonos.permission.HEADSET_CAMERA` + `CAMERA`, se pide
   en el visor la primera vez; el passthrough debe estar activado). Captura
   un fotograma 1280×960 de la cámara frontal, lo adjunta al chat de Muse
   en el WebView con la pregunta «¿Qué estás viendo? Descríbelo y guárdalo
   en contexto» y se envía. Límites honestos: adjuntar por JS al input de
   archivos de la web es mejor esfuerzo (si la web cambia, avisa y toca
   adjuntar a mano en el panel); la foto es el rectángulo de la cámara,
   no todo tu campo visual; sin probar aún en el visor físico.

Se mantiene: «Ei, Musse» = llamada de voz real, 🎙 verde = dictado aparte,
bocadillo efímero, panel cristal 320×500.

---

## Qué hace ahora cada cosa (v2.3)

- **Sin marco (nuevo en v2.3)**: eliminado el borde claro redondeado del
  panel y el brillo diagonal que delimitaba el rectángulo. La
  transparencia queda tal cual funcionaba en la v2.2 (probada en el
  visor: «funciona súper bien»), igual que el tamaño 320×500, la hada,
  el bocadillo, la llamada por «Ei, Musse», el 🎙 de dictado y el ▦ de
  panel. **Límite**: si Horizon OS dibuja su propio marco de sistema
  alrededor del panel (asa/barra de arrastre), ese no se puede quitar
  desde la app; todo el marco nuestro ha desaparecido.

- **«Ei, Musse» = llamada de voz real, no texto.** Con la escucha activada
  (botón ✦ Ei, Musse), al oír la frase la app busca por JS el botón de
  llamada de voz de muse.ai en el WebView (aria-label/título/texto:
  «voice call», «llamada de voz», «call», «llamada», «hablar»…), lo pulsa,
  concede el permiso de micrófono al WebView (solo origen muse.ai, solo
  audio) y quedas **en llamada**: micro abierto = llamada activa continua.
  Reintenta ~25 s por si la página carga o pide login.
- **Colgar**: botón **📞 En llamada / Colgar** junto a la hada (y en el
  panel), o decir **«cuelga»** / «cancela la llamada» — esto último es
  mejor esfuerzo: durante la llamada el micro lo manda la web (Android da
  prioridad a la captura de comunicación y la escucha nativa puede recibir
  silencio), así que el botón es la vía segura. Al colgar vuelve a escuchar
  «Ei, Musse» si estaba activado.
- **🎙 verde junto a la hada = dictado de texto aparte** (tipo micro de
  WhatsApp): una frase, se inserta en el chat y, con «Enviar solo (2 s)»
  del panel, se envía tras cuenta atrás cancelable. Tocar 🎙 otra vez
  termina el dictado. El wake word ya **no** inserta texto.
- **🔇** silencio total. **▦** panel web completo (✦ en la barra vuelve).
- **Cristal mínimo**: el panel abre a **320×500 dp**, el mínimo que permite
  Horizon OS (documentación Meta «Panels»: smallest resize 320×500), con
  tema translúcido (`windowIsTranslucent`, fondo de ventana transparente,
  sin dim, alpha de ventana 0,97) y fondos de vista con alpha muy bajo,
  sin borde ni brillo que delimiten el rectángulo: pantalla de cristal
  flotando. **Límite honesto**: un panel 2D es una superficie rectangular
  del compositor; si Horizon OS fuerza opaco, no verás tu habitación a
  través de él, solo el cristal falso sobre oscuro. La transparencia real
  con ente libre exige escena inmersiva Spatial SDK (abajo). Si Horizon
  recuerda un tamaño mayor de versiones anteriores, encoge el panel una
  vez desde una esquina.
- **Límite de la llamada automática**: depende de que el botón de llamada
  de la web sea reconocible por su etiqueta. Si Muse cambia la interfaz o
  no has iniciado sesión, la app lo dice en el bocadillo y toca abrir
  ▦ Panel, iniciar sesión y pulsar el botón de llamada a mano una vez;
  después el estado «En llamada» y el botón de colgar siguen funcionando
  si el botón de colgar web es reconocible.

## Privacidad

- Wake word y transcripción son **offline en el visor** con Vosk: ningún
  audio sale del dispositivo. Solo viaja a muse.ai el texto que envíes,
  igual que si lo escribieras.
- Sin analíticas, sin credenciales incrustadas, sin falsear el user-agent.
  El inicio de sesión lo haces tú en la web; si el login dentro de la app
  fuera rechazado, el botón ↗ abre muse.ai en el navegador de Quest.
- Permisos: internet, estado de red, micrófono y ajuste de audio. Sin cámara.

## Passthrough real: estado honesto

La v2.3 **no** es una escena inmersiva Spatial SDK con passthrough propio:
es un panel pequeño flotando sobre el passthrough del sistema, con la hada
dentro del panel. El panel de Horizon OS es una superficie rectangular
opaca: no hay forma de que una app 2D sea un ente sin ventana rondando la
habitación ni de que el fondo sea transparente de verdad; lo más cercano
posible en panel es esto (panel mínimo 320×500, cristal translúcido/
falso, bocadillo efímero). Para el ente libre en passthrough hace falta la escena Spatial
SDK de abajo. Se intentó la vía Spatial SDK (muestras oficiales HybridSample /
MixedRealitySample de meta-quest/Meta-Spatial-SDK-Samples), pero en esta
máquina de build no fue viable: las muestras exportan sus escenas con Meta
Spatial Editor (CLI de macOS/Windows, no disponible headless en Linux), el
build exige Gradle 9 + AGP 8.11 + Kotlin + Compose + plugin Spatial con
~2 GB de heap de daemon y aquí quedaban ~200 MB de RAM libres, y el contenido
clonado no pasó el chequeo de seguridad de ejecución del entorno.

Siguiente paso para passthrough inmersivo de verdad: proyecto Spatial SDK
mínimo escrito desde cero (sin escenas de Spatial Editor): actividad
`AppSystemActivity`, passthrough activado, panel transparente con la hada y
panel WebView debajo, compilado en una máquina con Android Studio / más RAM
(o en tu PC con Windows) reutilizando tal cual `VoiceEngine` y la lógica de
dictado de esta v2. Como mejora futura del wake word: openWakeWord con un
modelo entrenado «ei musse» (en la v2 se usa gramática restringida de Vosk,
sin entrenamiento).

## Instalación / actualización

1. Modo desarrollador activado (app Meta Horizon en el móvil; organización de
   desarrollador gratuita si la pide).
2. Instala con SideQuest, Meta Quest Developer Hub o
   `adb install -r Musse-Quest3.apk` (el `-r` actualiza sobre la v1).
3. En el visor: Biblioteca → **Fuentes desconocidas** → **Musse**.
4. Inicia sesión en la web, toca **✦ Ei, Musse**, acepta el micro y espera a
   que se descargue el modelo la primera vez. Luego di «Ei, Musse»: se
   activa la llamada de voz. Para dictar texto, toca el 🎙 verde.

## v3.3 — portal + código Skarred Ghost
- Busto vivo sobre disco portal violeta con contorno blanco fino, fondo
  transparente total, una tarjeta a la izquierda, CC/cámara en esquinas
  superiores y resto en periferia inferior. Centro limpio.
- Cámara oficial Passthrough (HEADSET_CAMERA) principal. Plan B si se
  deniega o falla: botón «Compartir pantalla» = MediaProjection nativo
  (servicio foreground mediaProjection, VirtualDisplay/ImageReader
  1024×1024, recorte del centro, fotogramas al chat), equivalente sin
  Unity del demo MIT trev3d/QuestDisplayAccessDemo citado por Skarred
  Ghost; sin código copiado. Pegas: captura pantalla MR con virtuales,
  puede impedir la grabación de Horizon, latencia y coste.
- Al capturar desaparece toda la UI salvo retícula/REC; la respuesta va
  a la tarjeta sin tapar el centro y el modo no se cierra.
- Anclaje real a mesa, Scene Mesh y canvas en mando exigen Spatial
  SDK/Unity: en panel es aproximación visual.

## Limitaciones conocidas

- La v2/v2.1 sí se probaron en un Quest 3 físico (ventana grande; wake
  word despertaba pero dictaba texto). La v2.2 también se probó en el
  visor: la transparencia del cristal funciona súper bien; solo sobraba
  el marco, eliminado en la v2.3. La v2.3 está verificada en
  compilación, firma y manifest (320×500 por defecto); que no se vea
  ningún marco nuestro, por confirmar en el visor.
- El bocadillo con la respuesta es de mejor esfuerzo: si la estructura de
  la web cambia, solo verás tu dictado y «Enviado»; la respuesta completa
  está siempre en el panel ▦.
- La precisión del wake word con tu voz está validada por Z en el
  visor (despierta bien); quedan variantes de pronunciación por si acaso.
- La inserción/envío en el compositor depende de la estructura actual de la
  web de Muse; si cambia, el texto queda en la ventanita para copiarlo.
- El modelo de voz se descarga de alphacephei.com en el primer uso; sin wifi
  en ese momento, los modos de micro no arrancan (el chat sí funciona).

## Recompilar

`./build.sh` descarga un toolchain mínimo (JDK 17, platform/build-tools 34,
Vosk Android 0.3.75 y JNA 5.13.0 de Maven Central) en `./toolchain` si no
existe y firma con la clave de `./signing` (se genera una sola vez; consérvala
fuera del ZIP de fuentes: sin ella no se puede actualizar sobre esta versión).

## Licencias de terceros

- Vosk / vosk-android (alphacep) — Apache License 2.0.
  https://github.com/alphacep/vosk-api
- Modelo vosk-model-small-es-0.42 — Apache License 2.0 (descarga en primer uso).
- JNA (Java Native Access) 5.13.0 — Apache License 2.0 / LGPL 2.1+.
  https://github.com/java-native-access/jna
- Referencias consultadas (sin copiar código ni assets): muestras MIT de
  meta-quest/Meta-Spatial-SDK-Samples, trev3d/QuestDisplayAccessDemo
  (MIT, Unity; equivalente nativo propio) y documentación de Meta.
