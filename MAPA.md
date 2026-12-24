# MAPA — GPS Quest '96


## Qué es

Juego Android retro de 8 bits a color en el mundo real: mapa ilustrado estilo
pergamino de Xalapa (sin nombres de calles) sobre datos OSM reales con caché
offline y atribución OSM visible. POI/PNJ/objetos a pie, activación a
pantalla completa al llegar, Modo Sofá con joystick virtual, geovalla,
spawn progresivo, gating y guardado real. Sin tiendas ni compras en el MVP.
Núcleo de emulación propio, **no** mGBA. El pixel art quedó sepultado para
siempre (decisión 2026-11-10).

## Repo

- Público: `MiguelCaballeroHdz/GPS-QUEST-96`
- Copia de Miguel en su PC: `C:\Dev\gps-quest-96`
- Cadena re-resuelta contra `main` el 2026-12-16: el #14 tiene base
  `main` y la fila única llega al #34 (ver estado 2026-12-18). No
  tocar `main` directo.

## Estado actual (2026-12-23)

- **Diagnóstico Vista Juego, video de Miguel 2026-12-23 15:07
  (build #45 `0075a84` en su POCO; convive con el gate Modo Sofá
  PASA completo de ese día, no lo borra):** jaló pasos 111→777,
  Meta 3.9→3.7 km, rumbo cambia, dos combates completos con
  controles y regreso al mapa. NO cerró: (1) avatar pegado contra
  árboles/NPC largos tramos con pasos subiendo; (2) punto siguiente
  resaltado no visible en el mapa con Meta a 3.7 km. Diagnóstico
  con código leído en la punta #45, sin afirmar probado lo no visto
  en el video:
  1. **Avatar pegado — defecto de código + diseño que se comunica
     mal.** Los pasos son podómetro hardware independiente
     (`MainActivity.onSensorChanged`, TYPE_STEP_COUNTER): suben
     camine el avatar o no; no prueban avance del sprite. El avatar
     de Vista Juego solo se mueve si la cruceta que presiona
     `BearingDriver` (fallback por rumbo, tick 1/s desde
     `syncAvatarToRealGps`, velocidad >0.5 m/s) vence la colisión
     ROM de árboles/NPC; no hay ruta ni deslizamiento en fallback
     (la rejilla 005 sigue sin pinnar). Defecto encontrado y
     corregido en este tramo: `BearingDriver.adopt()` reiniciaba
     el reloj de atasco R3 en cada adopción de cardinal por
     histéresis; con el rumbo urbano oscilando tras una frontera
     (adoptar cada 1-2 syncs, «el rumbo cambia» del video) el
     anti-atasco de 3 s de inmovilidad ROM nunca disparaba y la
     cardinal retenida empujaba contra el obstáculo sin corrección.
     Ahora adoptar no reinicia ese reloj (la adopción inicial sí
     arranca su ventana); host test nuevo «esquina» en
     Evidencia adicional de Miguel (relay Saul 2026-12-23):
     «solo estamos chocando contra las mismas paredes, todas las
     pruebas que tenemos en video son en el mismo punto por que no
     logramos hacer salir de ahi con el modo mapa». El modo mapa
     no lo saca por desacople confirmado en código: la vista
     (ViewModeContract/GameRenderer.ppuFullscreen) solo decide qué
     se dibuja; la posición en tiles es estado de la ROM y nadie
     la reubica al cambiar de vista ni al moverse el GPS. La
     posición GPS/mapa (ControlModeManager) y la casilla ROM son
     dos mundos sin puente de reubicación: al volver a Vista Juego
     el sprite sigue en el mismo tile atrapado. En Sofá el
     joystick mueve la posición simulada del mapa y alimenta la
     cruceta, pero en GPS Real caminando no hay ningún mecanismo
     que saque al sprite de su zona: el conductor por rumbo solo
     empuja cardinales contra la colisión.
     **Desatasco simple DESCARTADO por Miguel (2026-12-23, relay
     Saul):** girar/perpendicular y reubicar dirección produce
     ping-pong entre paredes (camina en sentido contrario hasta
     la otra pared y regresa por sus pasos en bucle); el juego es
     laberinto con entrada y salida (orilla, ladito, callejón,
     túnel). Queda expirada por nombre la propuesta anterior de
     este diagnóstico «reintentar la otra perpendicular cada N s»
     y también la pausa hasta giro ≥45° como salida: ninguna de
     las dos se implementa.
     **FRENO de Miguel antes de código (2026-12-23, relay Saul):**
     «Antes de que takamura escriba el código / Necesito saber
     que va implementar / Cómo lo va implementar / Opciones
     alternas / Tiempo de trabajo». Ninguna línea nueva se
     implementa hasta que Miguel elija opción. El commit de
     código ya empujado en esta rama antes del freno
     (`97e4c40`, reloj de atasco R3 + host test) queda congelado
     sin mover: Miguel decide si entra, se descarta o se rehace
     dentro de la opción elegida; no se fusiona nada por él.
     **Propuesta: ruta oculta en Vista Juego (sin dibujarla).**
     La infraestructura ya existe y está sin conectar:
     `CollisionGrid` (rejilla de colisión nativa por mapa, hasta
     256x256 casillas, 1 byte por casilla),
     `Pathfinder.findPath` (BFS puro host-testeable; los mapas
     son pequeños, A* no aporta según su propio diseño),
     `PathFollower` (un paso real = una dirección, anti-atasco
     propio) y `GameEngine.setPathDestination`, que nadie llama
     hoy en caminata libre: por eso manda el fallback por rumbo.
     Diseño: al caminar en GPS Real, elegir destino oculto =
     casilla transitable de borde/salida del mapa actual en la
     dirección que combinan rumbo GPS y Meta siguiente, calcular
     BFS sobre la rejilla y consumir direcciones con pasos reales
     sin pintar camino ni flecha; recalcular solo al cambiar de
     mapa, al girar el rumbo ≥45° sostenido, al agotarse la ruta
     o al atascarse 3 s. En el mapa de ciudad nada cambia: el
     jugador elige la calle, sin camino fijo visible ni flecha
     principal; la ruta oculta solo atraviesa el laberinto de
     tiles en sentido correcto. Costo desde el código real:
     rejilla típica de mapa ROM pequeña (decenas de casillas por
     lado; techo 256x256 = 65.536 casillas), BFS O(casillas) con
     arreglo de padres int[w*h] — en el techo ~256 KB
     transitorios y un barrido único por recálculo, no por frame;
     recálculo acotado a eventos (mapa/giro/fin/atasco),
     presupuesto por frame cero en régimen porque PathFollower
     solo entrega una dirección por paso real. Riesgo honesto: si
     la rejilla nativa no está disponible para el mapa actual
     (spec 005 pendiente) o devuelve null, no hay ruta y se cae
     al fallback actual declarándolo en log/HUD, nunca ruta
     inventada (M4).
     Opciones para Miguel (una recomendación):
     A) **Ruta oculta completa sobre la infraestructura 019**
     (recomendada): conectar destino oculto por rumbo+Meta,
     BFS existente, recálculo por eventos, log de ruta/atasco
     para la hoja. Tiempo estimado: 1 revista de implementación
     + host tests, build y gate en su ventana. Cierra el
     ping-pong por diseño: la ruta sale por la entrada/salida
     real del laberinto.
     B) **Ruta oculta mínima solo anti-atasco:** fallback por
     rumbo como hoy y, al atascarse 3 s, BFS corto hasta la
     casilla transitable más cercana en dirección del rumbo
     (salir de la esquina), luego volver al fallback. Más
     simple, pero puede re-atascarse en la siguiente pared y
     no garantiza salir de la zona. Tiempo: media revista +
     host tests. No es ping-pong ciego porque el BFS conoce
     la colisión, pero es parche, no travesía.
     C) **Reubicar el sprite al entrar a Vista Juego** según
     posición GPS/mapa (puente de desacople): teletransporte
     declarado a casilla transitable cercana. Rompe la
     continuidad del juego y la regla anti-teletransporte del
     avatar; no recomendada. Tiempo: 1 revista + riesgo de
     estado ROM.
     La cámara no es la causa: Vista Juego es la PPU de la ROM,
     que sigue al sprite; si el sprite no cambia de casilla, la
     vista no avanza aunque el GPS sí.
  2. **Punto no visible a 3.7 km — diseño esperado mal comunicado,
     sin defecto de dibujo encontrado.** El marcador de borde sí
     existe y sí se dibuja en GPS Real: `refreshNextPoint` publica
     el nodo cada tick del HUD (la etiqueta «Meta: 3.7 km» del
     video prueba guía y nodo vivos), `GameRenderer.onDrawFrame`
     lo pasa al mapa por frame e `IllustratedMapRenderer.
     drawNextPoint` pega el disco al borde interior NDC 0.90 en la
     dirección del punto cuando cae fuera de pantalla
     (`clampToEdge` radial, spec 022: sin flecha). Lo que el diseño
     no da: el disco de borde es estático (sin el pulso del disco
     en pantalla), chico (ry 0.038 NDC) y a 0.90 puede quedar bajo
     el HUD/controles según el lado; en video se pierde. No es
     zoom: a 3.7 km ningún zoom 0.5x-4x mete el punto en pantalla.
     Opciones para Miguel, sin decidirlas aquí: A) disco de borde
     con pulso, más grande y con inset menor para salir de bajo
     el HUD (recomendada: dentro de la 022 ya aprobada, sin
     flecha); B) flecha de borde hacia el punto (la 022 la
     descartó por rumbo que se congela; esta saldría de la
     proyección del mapa, no de brújula); C) zoom automático
     hasta incluir el punto (a 3.7 km el mapa se vuelve ilegible;
     no recomendada).
  - Verificado y cómo: lectura de código en la punta #45
    (`BearingDriver`, `MainActivity.syncAvatarToRealGps`/
    `refreshNextPoint`, `IllustratedMap.clampToEdge`/
    `buildEdgeMarkerVerts`, `IllustratedMapRenderer.drawNextPoint`,
    specs 021/022 y este MAPA completo); escenario «esquina»
    reproducido con espejo en Python de la lógica NORMAL/R3
    (viejo: PRESS alternando sin liberar; corregido: RELEASE a
    los 3 s con despertar 3300; liberación caduca sigue adoptando
    el rumbo actual). Sin JDK en la VM: la suite Java no se afirma
    corrida aquí; corre en la PC de Miguel/opencode con el build.
  - NO probado: nada en PC ni POCO de este tramo; el video no
    muestra el indicador «Rumbo:» durante el atasco ni el lado del
    borde donde debía caer el disco, así que la pausa R3 como
    causa del tramo largo y el disco bajo HUD quedan como causas
    probables, no hechos. Gate de calle sigue abierto: Vista
    Juego no está cerrada.

- **Ruta oculta opción 1 implementada (decisión de Miguel
  2026-12-23, «1» y «Así» al rehacer el 97e4c40 dentro; tramo
  apilado sobre el #46, rama
  `impl/ruta-oculta-vista-juego-2026-12-23`):** destino oculto
  elegido por `HiddenRoutePlanner` (clase pura nueva: casilla
  transitable alcanzable que más avanza en la dirección rumbo
  GPS 0.65 + Meta 0.35, bono de borde/salida, sin avance = sin
  destino M4), camino BFS existente consumido con pasos reales;
  recálculo solo por eventos (cambio de mapa, giro sostenido
  ≥45° en 2 syncs, fin de ruta, atasco 3 s en
  `consumePathStep`), cero costo por frame en régimen. Sin
  rejilla o sin destino: fallback por rumbo declarado en HUD
  («sin ruta oculta») y log, reintento acotado 10 s, nunca ruta
  inventada. La ruta no se dibuja y el mapa de ciudad no cambia
  (spec 022 intacta). El arreglo del reloj anti-atasco R3 del
  97e4c40 queda integrado y revisado dentro de esta opción como
  fallback cuando no hay ruta; la historia del #46 no se
  reescribió. Disco de borde del punto siguiente: pulso como el
  disco en pantalla, radio 0.038→0.055 NDC e inset 0.90→0.82
  para salir de bajo el HUD, dentro de la 022 sin flecha.
  Recuperación tras reinicio 2026-12-23 noche: la rama ya traía
  candado + planificador + GameEngine + MainActivity + disco
  aterrizados (punta `e5986ae`); este cierre verificó local =
  rama en los 10 archivos, retiró el candado y abrió el PR.
  NO probado en PC/POCO: build y gate son de Miguel (ver
  Siguiente paso); suite Java no corrida en VM sin JDK, espejo
  Python del planificador sí (laberinto sale por el hueco,
  encerrado = sin destino, sin datos = NaN).
- **Fila de fusión única vigente (ninguna otra manda):** #14 → #15 →
  #16 → #17 → #20 → #25 → #26 → #27 → #28 → #29 → #30 → #31 → #32 →
  #33 → #34 → #35 → #36 → #37 → #39 → #40 → #43 → #44 → #45 →
  #46 → #47 (ruta oculta opción 1 + disco de borde, este tramo).
  El #45 (sesión GPS 2026-12-23 06:00, Saul) es diagnóstico de
  llegada bloqueada por precisión, apilado sobre el #44 sin
  cambiar la semántica de llegada: si el jugador está dentro del
  radio efectivo (30 m) pero la precisión del fix es desconocida
  o mayor que el radio, la etiqueta dice «Meta: N m · espera GPS
  ±A m» y el log deja «022 llegada bloqueada por precision» con
  distancia y precisión, para que la hoja del gate distinga un
  fix urbano impreciso de un bug. Precisión 0 o negativa (Location
  sin hasAccuracy) ya no cuenta como fiable. Host: 11
  comprobaciones nuevas en NextPointGuideHostTest (52 → 63),
  verificadas con espejo en Python en la VM de Saul (sin JDK en
  esa VM: la suite Java no se afirma corrida ahí); nada probado
  en PC/POCO. En el gate, si aparece «espera GPS», anotar el ±
  en la hoja: eso es veredicto de precisión, no fallo de la guía.
  El #43 (revista 14:30 del 2026-12-21) es el restack de la
  **spec 022** sobre el #40: la spec `b49e3bf` del #42 nació sobre
  el #39 en paralelo al #40 (fila partida, corrección Saul
  2026-12-21 14:00); el restack lleva el mismo `spec.md` (blob
  idéntico `23187c2`) sobre la punta del #40 y el #42 se cerró sin
  fusionar con nota que nombra a este sucesor. El #44 es la
  **implementación de la spec 022** apilada sobre el restack:
  punto siguiente resaltado en color (disco magenta con anillo y
  pulso + anillo de geovalla), disco pegado al borde cuando el
  punto queda fuera de pantalla (sin flecha), etiqueta «Meta: N m»
  con distancia en línea recta y llegada por geovalla con radio
  efectivo `max(radiusM, 30 m)`. La guía del resaltado
  (`NextPointGuide`) es un índice propio persistido como campo
  opcional `guia` en el JSON de `RouteProgress`, separado de
  `posicion`/`resueltos[]` de la 004: la geovalla 022 avanza el
  resaltado aunque el avatar esté atascado y nunca resuelve nodos;
  la sincronía con `posicion` y las decisiones de diseño quedan en
  el plan de implementación de `specs/022-punto-siguiente/spec.md`
  para revisión de Saul. Hallazgo de esta revista, corregido en
  commit propio: el offset Y del mapa ilustrado sumaba `+dyM`
  heredado del raster Y-sur sobre la escena Y-norte, así que el
  punto de cámara no proyectaba al centro; ahora la proyección es
  pura (`IllustratedMap.projectToNdc`, invariante en host test) y
  el desplazamiento del centro del mapa en pantalla queda
  corregido — Saul lo revisa en su entrada de las 20:00. Host en
  VM: suite Java completa verde con `NextPointGuideHostTest`
  (52 comprobaciones) e `IllustratedMapHostTest` en 108; nada
  probado en PC/POCO. Miguel decidió el 2026-12-21 (D1A) no hacer
  pruebas hasta tener el punto resaltado: el texto del build #39
  de la revista 08:30 y la caminata en la comida del 21 quedan
  muertos por nombre como gate completo; el gate corre sobre el
  build de este tramo, primero en Modo Sofá sobre el mapa y
  después en calle con luz. El #40 (revista
  08:30 del 2026-12-21, corrección Saul 08:00) es solo
  documentación: asienta la fila hasta el #39, la punta de
  código vigente y el build que manda para el gate de calle;
  no toca la app, el build a compilar sigue siendo el del
  #39 (`30cc59a`). El #39 (sesión GPS
  2026-12-21 06:00, Saul) corrige la inversión norte-sur del
  joystick en Modo Sofá: el cableado sumaba +y a la latitud con
  y positivo hacia abajo, así que empujar arriba caminaba el
  mapa al sur mientras la cruceta de la ROM iba al norte. La
  matemática pura vive ahora en `ControlsPolicy.sofaStep`
  (host `ControlsPolicyHostTest` 17 → 24, verde en VM); sin
  probar en PC/POCO. El #37 es solo documentación
  (revista 20:30 del 2026-12-20): asienta la verificación de
  interior del build sobre el #36 y el estado del gate de calle.
  El #36 porta los tests D-TIM-1/D-TIM-3
  del #12 a `test_lr35902.cpp` (decisión de Miguel 2026-12-19) y
  cierra el #12 sin fusionarlo; solo toca tests host + MAPA/README,
  el código de la app es el del #35. El #31 es solo documentación (disposición 020/#19
  y el README alineado) apilado sobre el #30. El #32 es la **spec
  021** (`specs/021-conductor-rumbo-gps/spec.md`), solo spec sin
  código, apilado sobre el #31. El #33 es el tramo de documentación
  que refleja la fila hasta el #32 en MAPA y README. El #34 es el
  tramo de documentación que registra la decisión de Miguel sobre
  la 021 y la R5 (ver abajo) y el estado del #30 reportado el
  2026-12-18. El #35 es la **implementación de la spec 021**
  (revista 20:30 del 2026-12-18, corrección Saul 20:00): conductor
  por rumbo puro con histéresis, anti-atasco y sin rumbo inventado,
  indicador R5 y host tests verdes; apilado sobre el #34
  (`ed81dc0`), sin abrir segunda fila. La punta de código pasa a
  ser el #35 (el #36 no toca la app): **build verificado en la PC
  y el POCO de Miguel la noche del 2026-12-19** sobre la punta
  #36 `014eab2` (Proyecto 2 de opencode, reporte pegado por
  Miguel: C++ 282/282 con D-TIM 83/83, Java 958/958, BUILD
  SUCCESSFUL e instalado; interior: arranque sin crash y caché
  OSM reutilizada pasan, indicador de rumbo y transición de
  controles bloqueados sin fix GPS real de interior, sin fix
  simulado inyectado). El gate de calle sigue pendiente: la
  caminata del domingo 2026-12-20 16:00–17:00 no dejó veredicto
  en los chats ni en GitHub al chequeo 20:30 y su ventana con
  luz venció; se reprograma con luz, sin cerrar el gate con
  sustitutos. Evidencia nueva que el #37 no recogió: video de
  Miguel del 2026-12-20 (build #36 instalado) con el avatar
  atorado contra árboles/NPC, PASOS 124 fijo, Rumbo «—» y, al
  pasar a Modo Sofá, joystick visible sin avance visible del
  avatar. Con PASOS fijo y sin rumbo el conductor 021 no
  presiona cardinal por diseño (R4 + puerta de velocidad
  >0,5 m/s en `syncAvatarToRealGps`): eso no cierra ni falla el
  gate de calle sin saber si caminaba en calle o estaba
  quieto/interior, ni si en Sofá empujó contra la colisión o
  probó otra dirección. La inversión N-S de Sofá del #39 sí es
  bug de código verificado en host y puede explicar parte de
  lo visto en Sofá; el resto espera su respuesta y la caminata
  con luz. El #30 ya está instalada en el POCO según
  el reporte de Miguel recogido por Saul el 2026-12-18 14:00 (su
  gate de calle sigue pendiente y se corre sobre el build del
  #39, que incluye su código y la corrección de Sofá). El
  #18 (mapa del encargo de calle) y el
  #10 (spec 019) ya se fusionaron por Miguel el 2026-12-15; `main`
  quedó en `393743c`. Los cuerpos de los PR intermedios citan la fila
  histórica de su momento: la vigente es esta.
- **Spec 021 y corrección de calle del 2026-12-17 (Saul 08:00 del
  2026-12-18):** la prueba POCO del 17 dic dejó el atasco en GPS Real
  (avatar retenido junto a árboles/NPC hasta cambiar el sentido;
  Pasos sube a pie 47→160 y en auto 0 por filtro de velocidad: **no
  es bug**) y el joystick visto moviéndose con el GPS. La spec 021
  (borrador de Saul, sesión 2026-12-18 06:00) diagnostica la causa en
  el fallback por rumbo: cardinal retenida sin liberación ni paso
  lateral, sin histéresis en fronteras de cardinal y un 180° por
  defecto sin rumbo válido; propone reglas R1–R6 con clase pura
  host-testeable y criterios host + calle. **Decisión de Miguel
  (2026-12-18 18:55 CST): visto bueno a la spec 021 y R5 con
  indicador de rumbo no interactivo.** En mapa GPS Real el joystick
  no se ve ni se mueve con el GPS; en su lugar va un indicador de
  rumbo no interactivo que deja ver la cardinal retenida (la
  alternativa de joystick simplemente oculto quedó descartada por
  Miguel). En eventos (combate/menú/pausa) los controles automáticos
  del slice 5 siguen como están. **Implementación (revista 20:30
  del 2026-12-18, tramo #35 apilado sobre el #34 por corrección
  Saul 20:00):** clase pura `BearingDriver` con histéresis de
  cardinal (R2: margen 10° o rumbo sostenido 2 syncs), anti-atasco
  del fallback (R3: 3 s sin cambio ROM con cardinal y movimiento
  real libera 300 ms y prueba la perpendicular hacia el rumbo, una
  vez por atasco; si también bloquea, pausa hasta que el rumbo
  cambie 45°), sin rumbo válido no hay cardinal (R4: fuera el 180°
  por defecto, también en el marcador del mapa) e indicador de
  rumbo no interactivo (R5) que muestra la cardinal retenida en
  mapa GPS Real; en evento el conductor cede la cruceta al
  joystick del slice 5. Criterios host 1–4 de la spec verdes
  (suite Java 1056 comprobaciones, 0 fallos; auditoría de Saul
  2026-12-19 06:00 en el mismo tramo, punta `d7cbe22`,
  `BearingDriver` 51 → 56). El build de la 021 ya compiló e
  instaló en el POCO la noche del 2026-12-19 (ver arriba):
  criterios POCO 5–7 pendientes del gate de calle de Miguel,
  que exige fix GPS real caminando; el interior no los prueba. Sigue pendiente que
  Miguel confirme qué build probó en calle el 17 dic (la spec no
  afirma si el joystick visible fue build distinto o sin-fix; no
  inventarlo).
- **Disposición 020 y #19 (corrección Saul 2026-12-16 14:00):** la
  spec 020 (pulir la emulación) está **absorbida**: `ESTADO.md`
  registra que `004-slice-5` fusionó `020-diag` y los slices 1–4, y
  la punta del #30 trae la spec y el código de los 4 slices (APU
  reindexada NR10.., `AudioStats` con underruns, triple búfer con
  `presentIndex_`, `imePending_` y timing; tests `test_timing`,
  `test_lr35902` y `AudioStatsHostTest` presentes). Los PR #8, #9,
  #11 y #12 quedan **superseded como vehículos de fusión: no
  fusionarlos**. Los #8, #9 y #11 se cerraron sin fusionar el
  2026-12-18 con nota; el #12 se cierra sin fusionar tras portar
  sus tests D-TIM-1/D-TIM-3 en el tramo #36 (2026-12-19). El #19
  queda superseded por la integración del #29 (no fusionarlo aparte).
  Ningún PR fuera de la fila única se fusiona.
- **Re-resolución contra `main` (revista 08:30 del 2026-12-16, corrección
  Saul 08:00 + encargo del 15 dic):** el #14 se retargetó de
  `004-slice-5` a `main` y la cascada se actualizó tramo por tramo hasta
  el #30, sin tocar código. El único choque fue `MAPA.md` en el #17
  (add/add contra la nota de revisión del 2026-12-12 que entró a `main`
  con el #18): resuelto conservando el reporte del slice 4 y la nota.
  La spec 019 de `main` (#10) entró a la cadena con la fusión. Verificado
  en vivo tras la cascada: #14→#30 todos limpios contra su base (chequeo
  2026-12-16 ~09:15 CST); el limpio vence si `main` se mueve.
- **Prueba POCO del 2026-12-15 (noche, reporte Saul en el #30):** Miguel
  instaló la punta del #29 en el POCO: arranque sin crash, caché OSM
  reutilizada y guardado/reanudación sin intro verificados, incluido
  reinicio del POCO. Pendientes de esa prueba: combate en Modo Sofá con
  controles automáticos, menú único y caminata en calle con GPS Real.
- **Fix «GPS apagado» (#30, Saul 2026-12-16 06:00):** la leyenda salía con
  permiso y proveedor activos porque el estado del proveedor iba al
  `ControlModeManager` huérfano de `onCreate`. Corregido en
  `LocationService.java`; host Java 1001 comprobaciones, 0 fallos.
  **Estado 2026-12-18 (corrección Saul 14:00):** Miguel reportó a
  las 08:40 la punta #30 instalada en su POCO por opencode: datos y
  caché OSM intactos, arranque sin crash, mapa con caché
  reutilizada, pantalla GPS Real SIN la leyenda falsa «GPS apagado»
  y save sin intro. Pendiente solo el gate de calle del #30:
  CAMBIAR MODO y avance de pasos/avatar a pie. La instrucción de
  rebuild sobre el #29 quedó vencida; el rebuild vigente ya se hizo
  sobre el #30.
- **Encargo de calle 12 dic ejecutado** (nota de revisión del PR #18, ya
  fusionado): ítem 1 integrado en el #29 (controles automáticos; el #19
  original queda superseded); ítems 2–6 en la pila #20 → #25 → #26 →
  #27 → #28. El ítem 4 hace aterrizar en la pila los commits de
  `perf/osm-cache-100m` y de `fix/osm-overpass-body` (cherry-picks
  limpios): la rama de gate `gate/019-slice-4` queda superada por la
  pila del encargo. Saul/Miguel validan ese aterrizaje al revisar.
- Del encargo, lo probado en el POCO es solo lo de la instalación del
  #29 (arriba); el resto sigue verificado solo en host (reportes
  2026-12-13 y 2026-12-14).

- Capa 1 (emulación con audio real y colores) cerrada en dispositivo:
  gate POCO 5 min pasado (FPS 59,7–59,8, underruns=0, 0 FATAL/ANR/crash).
- **Spec 019 Ruta Maestra aprobada** (2026-12-06): checkpoints a disco,
  ruta fuera del emulador, GPS = avance con pathfinding, auto-desatorar a
  los 3 s, botón "Desatorar", Modo Seguro.
- Slice 1 pathfinder hecho: PR #14 (BFS, un paso real por dirección, señal
  de atasco a los 3 s, rejilla de colisión). Criterios 6 y 8 bloqueados por
  el volcado POCO de la spec 005.
- Slice 2 auto-desatorar hecho: PR #15 (UnstuckHandler: paso lateral +
  botón "Desatorar", enfriamiento 5 s). Gate POCO 2026-12-09 OK
  (rama `gate/019-slice-2` @ `0102a82` instalada en el POCO; el mapa no se
  puso en blanco con Overpass caído). Criterio 9 (calle: atasco que se
  resuelva solo en ≤3 s + botón sin caminar atrás) pendiente.
- Slice 3 Modo Seguro hecho: PR #16 → `019-slice-2-unstuck`, host verde
  (Java 846, C++ 347, 0 fallos). SafeModeGuard con geometría M8/M9
  (`RoadClass.isMajor`): la ruta no cruza vías mayores ni pone nodos en el
  radio de seguridad; si llegas a una vía mayor el juego se pausa con aviso
  "Espera, camina tranquilo". Gate POCO criterio 10 pendiente.
- Rama `perf/osm-cache-100m` preparada, **no instalada** (instalar encima
  del gate y medir bordes a 100 m después del gate de calle).
- Slice 4 contrato de modo blindado + auditoría de checkpoints hecho en
  host: rama `019-slice-4-modo-blindado` sobre la del slice 3 (PR de esta
  rama, en la fila tras #14, #15 y #16). Modo emulador manual blindado
  (M10) y checkpoints que no se anuncian hasta estar en disco, con
  reintento si guardar falla (M1/M2). Host verde (ver reporte
  2026-12-11). Gates POCO criterios 4, 7 y 11 pendientes.
- `map_id = grupo * 256 + mapa` es **provisional**: nunca presentarlo como
  verificado.

## Candado vigente

Sin candado vigente (ruta oculta opción 1 cerrada 2026-12-23,
candado retirado en este cierre).

## Siguiente paso

1. Hecho el 2026-12-19: Saul auditó el tramo #35 en su sesión
   GPS 06:00 (host reproducido: suite Java verde, `BearingDriver`
   51 → 56, correcciones en el mismo tramo, punta `d7cbe22`) y
   la noche del 19 el Proyecto 2 de opencode compiló e instaló
   la punta #36 `014eab2` en el POCO (C++ 282/282,
   `test_collision.exe` no ejecutado por el Control de
   aplicaciones de Windows y sin conteo, Java 958/958, BUILD
   SUCCESSFUL; interior en verde salvo los puntos que exigen
   fix real). La compilación Android quedó verificada en ese
   build.
2. Build en PC sobre la punta de código de este tramo
   (#44, implementación 022 sobre el #39) e instalar en el
   POCO: el build instalado `014eab2` (#36) ya no es la punta de
   código, porque el #39 corrige la inversión norte-sur de Sofá y
   este tramo agrega el punto siguiente resaltado; el gate debe
   juzgar ambas cosas. El tramo no toca Gradle ni dependencias;
   único recurso nuevo: el id `tv_next_point` en
   `activity_main.xml`; `assembleDebug` no se afirma en VM (sin
   SDK de Android en la VM; compilación host Java completa verde
   y sintaxis de los archivos Android sin errores fuera de los
   símbolos de SDK ausentes). Gate en dos tiempos, por prioridad
   de Saul 14:00 y decisión D1A de Miguel: **primero Modo Sofá
   sobre el mapa** (sin luz ni calle): marcador magenta visible
   sobre el punto siguiente, la distancia «Meta: N m» baja al
   empujar el joystick hacia el punto, el resaltado salta al
   siguiente al entrar en la geovalla, cerrar y reabrir conserva
   el avance, y en Sofá empujar arriba/abajo/izquierda/derecha
   comprobando que el mapa camina al norte/sur/oeste/este (el
   arreglo del #39 juzgado en el mismo build). **Después, gate de
   calle con luz** y hoja de veredicto: criterios POCO 5–7 de la
   spec 021 (sin atasco > 3 s junto a árboles/NPC, giro 90°/180°
   retoma sin tocar pantalla, sin joystick en mapa GPS Real e
   indicador visible con fix, controles en combate que se ocultan
   solos, fps/underruns/canales), el gate del #30 (CAMBIAR MODO y
   avance de pasos/avatar a pie) y la 022 en calle (el marcador
   señala el punto, la distancia baja al caminar hacia él y el
   resaltado avanza al llegar; si el punto queda fuera de
   pantalla, el disco se pega al borde en su dirección). La
   caminata del domingo 2026-12-20 16:00–17:00 no dejó veredicto
   al chequeo 20:30; su evidencia es el video de ese día (ver
   Estado). Miguel responde si el video fue caminando en calle o
   quieto/interior y si en Sofá empujó contra la colisión o
   probó otra dirección: sin ese dato, el atasco en GPS Real
   del video no cierra ni falla el gate (con PASOS fijo y
   sin rumbo no hay cardinal por diseño).
3. Hecho el 2026-12-19: Miguel decidió portar los tests
   D-TIM-1/D-TIM-3 a la fila; el tramo #36 los porta a
   `test_lr35902.cpp` (55 → 83 checks, suite C++ verde) y el #12 se
   cierra sin fusionar con nota. El código de la app no cambia: el
   build/gate del punto 2 puede correr sobre el #35 o el #36 (app
   idéntica); el texto de opencode de punta d7cbe22 sigue válido en
   sustancia.
4. Re-caminata de gates de la spec 019: criterios 11, 4, 7, 9 y 10,
   más los criterios del encargo (CAMBIAR MODO responde al instante,
   controles en combate GPS Real elegible sin forzar Sofá y el joystick
   se oculta solo al terminar, Pasos/Clima vivos, mapa sin beige con
   red caída, reanudación sin intro, sin parpadeo al entrar en
   batalla).
5. Miguel fusiona en orden #14 → #47 con la guía apilada (fusionar uno,
   borrar la rama fusionada, reverificar en vivo que el siguiente quedó
   contra `main` y limpio, recién entonces el que sigue). No fusionar
   el #12 (solo aterrizaje de tests), los #8/#9/#11/#19 ya cerrados ni
   el #42 (spec 022 en paralelo, superseded por el restack #43).
6. Criterios 6 y 8 y el volcado POCO de la spec 005 siguen pendientes
   de Miguel; con la 019 cerrada, lo siguiente del plan es la 005, la
   008/007 y el RTC MBC3, en el orden que decida Miguel.

## Pendientes de Miguel

- Confirmar qué build probó en calle el 17 dic (dato aún faltante:
  Saul asentó el #30 instalado el 2026-12-18, pero el build del 17
  sigue sin confirmar; sin ese dato no se afirma la causa del
  joystick visible en auto). La decisión R5 y el visto bueno a la
  021 ya quedaron registrados el 2026-12-18 18:55 CST.
- Revisar la implementación 021 del #35 y, tras los gates, fusionar la
  fila única #14 → #37 en orden; validar el aterrizaje de
  `perf/osm-cache-100m` + `fix/osm-overpass-body` dentro del ítem 4.
- Disposición del #12 resuelta el 2026-12-19: tests D-TIM-1/D-TIM-3
  portados en el tramo #36 y #12 cerrado sin fusionar con nota. Los
  #8, #9, #11 y #19 ya se cerraron sin fusionar el 2026-12-18 con
  nota; no se fusionan en ningún caso.
- Gate de calle con hoja de veredicto sobre el build ya instalado
  `014eab2` (el build ya verificó la noche del 19; la caminata del
  domingo 20 no dejó veredicto al chequeo 20:30 y se reprograma
  con luz): criterios POCO 5–7 de la 021 y gate del #30 (CAMBIAR
  MODO y avance pasos/avatar a pie); re-caminata de gates
  (criterios 11, 4, 7, 9, 10 y los del encargo).
- Volcado POCO de la spec 005 (desbloquea criterios 6 y 8 del slice 1).
- Gate de calle criterio 9 y gate POCO criterio 10.
- Gates POCO del slice 4: criterio 11 (manual blindado en batalla y
  auto que vuelve al mapa), criterio 4 (matar el proceso y reabrir
  restaura checkpoints) y criterio 7 (retroceder baja `posicion` sin
  tocar `resueltos[]`).
- Borrar la rama vacía `019-slice-3-safemode` (creada por error desde
  main) con un `git push --delete` en su PC.
- Encuentro GPS real ruta 29 (gate 009 sin verificar).
- Descripción del repo en GitHub: sigue desalineada del producto real
  (corrección Saul 2026-12-16). Propuesta para pegar en Settings, sin
  inventar alcance: «Juego Android retro de 8 bits en el mundo real:
  caminas tu ciudad real (datos OSM) y el GPS mueve la aventura; Modo
  Sofá con joystick. Sin ROMs ni assets de terceros.» La vía MCP no
  trae edición de descripción: la pega Miguel o Saul.

## Reglas propias del proyecto

- Ramas + PRs siempre; nunca directo a `main`.
- Orden de capas: 1) emulación con audio real y colores, 2) mapa legible
  sin la capa verde, 3) sprites, 4) nodos, 5) ruta.
- Build con `--offline`: **sin dependencias nuevas de Gradle**. Cero deps,
  solo HttpURLConnection + org.json.
- Cada ronda de pruebas en POCO termina con hoja de veredicto pasa/falla
  (fps, underruns, canales).
- Las pruebas en dispositivo las hace Miguel; el agente nunca las afirma
  como hechas sin su confirmación.

## Protocolo de relevo (resumen)

1. Leer este MAPA completo, el último reporte y las notas de revisión
   antes de tocar nada.
2. Candado: escribir `EN CURSO: <tarea> — <agente> — <fecha>` antes de
   empezar; si hay candado vigente de otro agente en ese slice, no tocarlo.
3. Rama + PR, un commit por cambio lógico, agrupar operaciones de GitHub.
4. Al cerrar la sesión: actualizar estado/siguiente paso y dejar reporte
   con fecha (hecho / verificado y cómo / pendiente / no probado).
5. Si Miguel no confirma prueba en PC/POCO, seguir con el siguiente slice
   desbloqueado y dejar la verificación como pendiente.
6. **División de trabajo**: el segundo agente ("el primo", otra cuenta)
   escribe el máximo de código en los slices/sprints ya definidos en este
   MAPA, para aprovechar sus tokens al máximo; no redefine arquitectura ni
   alcance sin dejarlo anotado para revisión. El agente principal lleva
   arquitectura, specs, decisiones, revisión de PRs y reportes, memoria y
   coordinación.
7. **Regla del 90%**: el segundo agente revisa su consumo de tokens al
   iniciar la sesión y periódicamente (con su herramienta de estado de
   suscripción). Al llegar al 90% del pool activo: no toma trabajo nuevo,
   lleva lo en curso a un punto seguro (commit en su rama + PR abierto o
   estado limpio documentado, nunca código a medias sin commit), actualiza
   este MAPA y escribe su reporte de sesión completo.
8. **Ciclo de revisión**: Miguel y el agente principal revisan el
   reporte y el PR, y dejan en "Notas de revisión" qué se acepta, qué se
   corrige y cuál es el siguiente encargo. La siguiente sesión del segundo
   agente empieza leyendo esas notas. Miguel fusiona los PRs y prueba en
   su PC y su POCO; ningún agente afirma verificado lo no probado.
9. Verdad cruda, sin humo. Miguel decide entre opciones numeradas; está
   aprendiendo a programar, nunca llamarlo programador.

**Modo automático (2026-12-11):** el segundo agente, al reiniciarse su contador semanal de tokens, arranca leyendo MAPA-GENERAL.md y este MAPA, toma el siguiente encargo de la cola (1) GPS Quest slice 4, 2) El-ingenioso-prompt Sprint 2, 3) FotoVenta tras la prueba POCO del sáb 12 dic y la decisión Tomar/Subir) y trabaja sin esperar orden nueva; al 90% de sus tokens hace cierre seguro, deja reporte completo y se duerme hasta su siguiente reinicio. Aprobaciones y merges siguen siendo de Miguel.

## Reportes de sesión

Formato de cada reporte:

```
### AAAA-MM-DD — <agente>
- Hecho:
- Verificado (y cómo):
- Pendiente:
- No probado:
```

### 2026-12-11 — segundo agente (Takamura)
- Hecho: spec 019 slice 4 completo en la rama
  `019-slice-4-modo-blindado` (sobre `019-slice-3-modo-seguro`, PR en la
  fila tras #14/#15/#16). Contrato de modo (M10): clase pura nueva
  `ViewModeContract` con dos modos explícitos; el emulador manual
  elegido en el engrane queda blindado (ningún cambio de estado ni un
  encuentro cambian la vista; solo el jugador vuelve al mapa y reentra
  en auto), en auto la batalla abre el emulador y al terminar vuelve al
  mapa solo, y las transiciones automáticas ya no pisan la elección
  persistida (antes `applyViewMode` escribía la pref en cada cambio de
  estado: el manual se revertía solo). La elección persiste en
  `view_mode_manual` + `view_ppu_full`; sin elección guardada manda
  auto, porque la pref vieja no es migración fiable (decisión a
  revisar: quien quiera el blindaje lo elige una vez). Auditoría de
  checkpoints (M1/M2): un nodo ya no se anuncia resuelto hasta que su
  checkpoint está en disco; si guardar falla queda pendiente de disco,
  no se evalúa ningún fix encima y se reintenta en el siguiente fix
  (también con la ruta terminada y al cambiar de ruta); la
  restauración al cargar la ruta ya no evalúa fixes anteriores a
  ella; si el archivo principal falta o está corrupto pero el respaldo
  `.bak` es válido se restaura el checkpoint anterior en vez de
  empezar en 0 (decisión a revisar); `updated_at` ahora es la hora de
  cada escritura. Sin dependencias nuevas, sin tocar `updateJoypad()`
  ni el joystick.
- Verificado (y cómo): host Java completo verde con JDK 17
  (`tools/host-test/run-java.sh`): 881 comprobaciones, 0
  fallos, con `ModeContractHostTest` nuevo (35
  comprobaciones: blindaje manual ante todos los estados, transiciones
  auto, restauración de la elección, matar/reabrir restaura
  posicion/resueltos/saltados idénticos, corrupto rechazado con
  motivo, recuperación desde `.bak`). Host C++ verde sin cambios
  (`tools/host-test/run.sh`). Las clases puras nuevas compilan y corren en la suite; `MainActivity`/`GameEngine` no se compilaron contra android.jar de este lado (sin SDK en la VM), así que su compilación queda para el build en PC.
- Pendiente: revisión del agente principal y fusión de la cadena
  #14 → #15 → #16 → PR del slice 4; build en PC; gates POCO criterios
  4, 7 y 11 (y los anteriores 6, 8, 9 y 10); volcado POCO de la 005.
- No probado: nada en la PC ni en el POCO de Miguel. En dispositivo no
  se comprobó que el manual blindado aguante una batalla real ni que
  el auto vuelva al mapa tras ella (criterio 11), ni matar el proceso
  de verdad (criterio 4 en calle), ni retroceder físicamente
  (criterio 7). `assembleDebug` no se corrió de este lado.


### 2026-12-13 — segundo agente (Takamura)
- Hecho: encargo de calle 12 dic completo en código. Ítem 1 (controles
  automáticos) ya estaba entregado en el PR #19 (base slice 3;
  limitación declarada: el diálogo con NPC aún no tiene estado propio
  y no dispara controles). Ítem 2: CAMBIAR MODO forzable e inmediato
  con motivo visible si el GPS está apagado, auto-promoción del Sofá
  automático al primer fix, agua con histéresis 20/30 m y forzado
  manual que manda hasta salir/reentrar, y Modo Seguro por intención
  de cruce (pausa la ruta, el avatar sigue caminando; al reanudar el
  camino se recalcula desde la casilla ROM actual; indicador
  persistente en vez de flash). Ítem 3: el HUD ya no pisa el clima con
  «--» cada segundo, reintento de clima a los 15 s tras error, pasos
  con velocidad derivada de dos fixes, diagnóstico visible del
  podómetro (sin sensor/sin permiso), pasos en lote consumen una
  dirección por paso y geovalla de agua solo con fix real. Ítem 4:
  aterrizan `perf/osm-cache-100m` y `fix/osm-overpass-body`
  (cherry-picks), caché caducada y celdas vecinas servidas al instante
  con refresco en fondo (stale-while-revalidate), coalescencia de
  pedidos, cortocircuito de red de 60 s, escritura atómica y costura
  del acumulador por geometría más larga. Ítem 5: menú único (un
  engrane, un panel con scroll y secciones; fuera la pantalla de
  configuración separada), la ROM se muestra por título o nombre de
  archivo nunca con ruta, y save state nativo versionado
  (CPU/MMU/PPU/APU/MBC) con captura en frontera de frame, guardado
  periódico ~30 s y al pausar, archivo atómico por game code y
  reanudación automática sin pasar por la intro; «Reiniciar juego»
  borra el estado sin tocar el .sav de batería. Ítem 6: clasificador
  PPU por ventana dibujada de verdad, histéresis de vista por frames
  con candado de encuentro y fundido de ~200 ms conservando la
  última textura válida.
- Diagnóstico del ítem 2 (antes de corregir): CAMBIAR MODO fallaba
  porque `gpsEnabled` significaba «último fix a <7 km/h» (el filtro
  del podómetro vetaba el modo, en silencio y con estado obsoleto),
  el Sofá de arranque quedaba latcheado sin auto-promoción al llegar
  el primer fix, y la geovalla de agua (<20 m sin histéresis) era un
  segundo veto latcheable. El avatar se congelaba porque la pausa M9
  estaba implementada como congelar el sprite (con camino activo,
  pausar el camino = cero pulsos) y el disparador por proximidad
  sola (≤15 m del eje, reanudar >25 m) se latchea caminando por la
  banqueta paralela a una avenida, sin puerta de precisión/frescura.
- Verificado (y cómo): suites host completas verdes tras cada ítem
  con JDK 17 (`tools/host-test/run-java.sh`) y g++
  (`tools/host-test/run.sh`): Java con ControlModeHostTest (14),
  SafeModeHostTest (32), QuickStateHostTest (25), OsmAccumulator (6),
  OsmCacheKey (21) y ModeContract con secuencias de parpadeo; C++ con
  test_save_state nuevo (17: round-trip byte a byte, determinismo de
  framebuffer, truncado rechazado) y casos de clasificador en
  test_cgb_ppu. La compilación Android completa no es posible en la
  VM sin SDK: MainActivity/GameEngine/JNI no se compilaron contra
  android.jar de este lado.
- Pendiente: revisión de Saul y fusión en orden (#14 → #15 → #16 →
  #17 → #19 con rebase → encargo 2 → 3 → 4 → 5 → 6); fusionar el
  PR #18; rebuild con opencode; re-caminata de gates criterios 11,
  4, 7, 9 y 10; criterios 6/8 y volcado 005 de Miguel. Decisiones a
  revisar por Saul: semántica M9 por intención de cruce (proyección
  de 20 m o ≤5 m del eje; precisión >20 m no inicia pausa; fix viejo
  >15 s la libera), agua con forzado manual que manda, auto-promoción
  del Sofá automático, save state v1 sin frame buffers ni anillo PCM
  (se redibujan/reinician al cargar), y el aterrizaje de
  `perf/osm-cache-100m`/`fix/osm-overpass-body` en el ítem 4.
- No probado: nada en la PC ni en el POCO de Miguel. No se comprobó
  en dispositivo que CAMBIAR MODO responda en calle, que el avatar no
  se congele junto a una avenida, que Pasos/Clima vivan en los
  videos, que el mapa aguante con Overpass caído, que la reanudación
  salte la intro en un juego real, ni que el parpadeo desaparezca.
  `assembleDebug` no se corrió de este lado.

### 2026-12-14 — agente principal (Saul)
- Hecho: auditoría de los 16 PR abiertos + integración del slice 5
  (PR #19, `ef34398`) sobre la cabeza del encargo (#28 @ `5d2f2ae`).
  Conflicto en MainActivity/run-java.sh resuelto a mano: controles
  automáticos + histéresis ítem 6 + manual blindado conviven;
  `onEmulatorStateChanged` ya no fuerza `applyViewMode`.
- Verificado (y cómo): host en VM, JDK 17 + g++: Java 1001
  comprobaciones 0 fallos (ControlsPolicy 13, ModeContract 50);
  C++ 369 comprobaciones 0 fallos.
- Pendiente: fusión en el orden corregido (ver Estado), build en PC,
  re-caminata de gates, volcado 005, borrar `019-slice-3-safemode`.
- No probado: nada en PC ni POCO; `assembleDebug` sin SDK aquí.
  Diálogo NPC sigue sin estado propio: no dispara controles.


### 2026-12-16 — segundo agente (Takamura, revista 08:30)
- Qué hice: atendí la corrección de Saul de las 08:00 para GPS
  (re-resolución pendiente según el encargo del 15 dic; fila vigente
  hasta el #30) y el tramo GPS del encargo «organizar todo». Retargeté
  el #14 de `004-slice-5` a `main` y actualicé la cascada tramo por
  tramo (#14→#30) sin tocar código. Candado puesto en la punta (#30) al
  arrancar y retirado en este cierre. README con caja de estado fechada
  2026-12-16, fila única y enlace a este MAPA (la LICENSE MIT ya
  existía). La instrucción de rebuild sobre el #29 quedó vencida: va
  sobre el #30.
- Correcciones de Saul atendidas: GPS (re-resolución + fila hasta #30)
  y orden GPS (README/MAPA al día, una sola fila). FotoVenta no se
  tocó: su re-resolución espera el veredicto del filtro OCR de Miguel
  (punta del #2 intacta). Ingenioso (#8/#10 absorbidos) y numi-vtuber
  (actualizar rama del #1) quedan como siguientes piezas del bucle.
- Verificado (y cómo): choque único en `MAPA.md` del #17, resuelto
  conservando el reporte del slice 4 y la nota de revisión del
  2026-12-12 de `main` (verificado por lectura de ambas versiones).
  Fusionabilidad en vivo tras la cascada: #14→#30 limpios contra su
  base, chequeo 2026-12-16 ~09:15 CST, con base y cabeza de cada tramo
  leídos en vivo. La spec 019 de `main` (#10) entró a la cadena. Sin
  compilar: es re-resolución de cadena, no código nuevo.
- Pendiente: revisión de Saul a las 14:00; rebuild sobre el #30 y
  gates en el POCO de Miguel; fusión en orden por Miguel tras los
  gates; descripción del repo (propuesta en «Pendientes de Miguel»).
- No probado: nada nuevo en la PC ni en el POCO de Miguel en esta
  revista. Lo probado en POCO sigue siendo lo declarado: gate capa 1 y
  la instalación del #29 del 2026-12-15 (arranque, caché, reanudación).
  El fix del #30 no está probado en dispositivo.

### 2026-12-16 — segundo agente (Takamura, revista 14:30)
- Qué hice: atendí los dos cabos de orden de la corrección Saul 14:00
  para GPS. (1) Disposición 020/#19 asentada en «Estado actual»: la
  020 está absorbida en la fila y los PR #8/#9/#11/#12 quedan
  superseded como vehículos de fusión (no fusionarlos; cierre con
  nota para Miguel/Saul); el #19 sigue superseded por el #29.
  (2) README alineado al producto real del «Qué es» de este MAPA:
  fuera «emulador/pixel art/ROMs del usuario» como presentación; ahora
  mapa ilustrado estilo pergamino sobre OSM, núcleo propio y sin ROMs
  ni assets de terceros en el repo. La fila única se extiende al #31
  (solo docs, sobre el #30); el rebuild sigue sobre el código del #30.
  Candado puesto al arrancar y retirado en este cierre. Sin tocar
  código.
- Correcciones de Saul atendidas: GPS 14:00 cabos 1 y 2 (disposición
  020/#19 en el MAPA y README alineado en el tramo de organizar todo,
  sin inventar alcance). La descripción de GitHub sigue desalineada:
  la propuesta para pegar en Settings ya vive en «Pendientes de
  Miguel» (la vía MCP no edita descripciones). FotoVenta sigue en
  conflicto y bloqueada por el filtro OCR de Miguel (punta del #2
  intacta); Ingenioso #8/#10 y numi-vtuber quedan como siguientes
  piezas del bucle; MP3-Retro-Widget no se reabre sin Miguel.
- Verificado (y cómo): en vivo sobre la punta del #30
  (`67c9da4`): `specs/020-pulir-emulacion/diagnostico-nucleo.md`
  presente; marcadores de los 4 slices en código (NR10 en `apu.cpp`,
  `getUnderrunCount` en `AudioStats.java`, `presentIndex` en
  `ppu.cpp`, `imePending` en `cpu.cpp`) y tests `test_timing.cpp`,
  `test_lr35902.cpp`, `AudioStatsHostTest.java` presentes;
  `ESTADO.md` registra la fusión de 020-diag y slices 1–4 en
  `004-slice-5`. PR #8/#9/#11/#12 leídos en vivo (bases de la cadena
  020-diag, noviembre) y #19 (base slice 3). Fusionabilidad del #31
  verificada en vivo al abrirlo (ver cuerpo del PR). Sin compilar: es
  documentación.
- Pendiente: revisión de Saul a las 20:00; rebuild sobre el #30 y
  gates en el POCO de Miguel; fusión en orden #14→#31 por Miguel tras
  los gates; cierre con nota de #8/#9/#11/#12/#19 y pegado de la
  descripción del repo, ambos de Miguel/Saul.
- No probado: nada nuevo en la PC ni en el POCO de Miguel en esta
  revista. Lo probado sigue siendo lo declarado: gate capa 1 y la
  instalación del #29 del 2026-12-15. El fix del #30 no está probado
  en dispositivo.

### 2026-12-18 — segundo agente (Takamura, revista 08:30)
- Hecho: corrección Saul 08:00 del 2026-12-18 atendida. Tramo #33
  (solo MAPA.md + README.md) apilado sobre el #32
  (`spec/021-conductor-rumbo-gps`): la fila única vigente queda
  reflejada hasta el #32/#33 en el estado, el siguiente paso y la
  caja del README. La spec 021 quedó asentada como borrador sin
  código: no autoriza implementación hasta el visto bueno de Miguel;
  la R5 (joystick oculto vs indicador no interactivo) queda como su
  decisión pendiente, sin decidirla por él. Candado puesto y
  retirado en este mismo PR. Sin tocar código ni la punta del #30.
- Verificado (y cómo): en vivo antes de trabajar — #32 limpio contra
  el #31 (base `organizar/gps-020-readme-v2-2026-12-16` @ `451b6cf`,
  head `spec/021-conductor-rumbo-gps` @ `7d61d3c`, diff solo
  `specs/021-conductor-rumbo-gps/spec.md`), #31 limpio contra el #30
  (@ `67c9da4`) y #30 limpio contra el #29; MAPA del #32 leído
  completo (fila hasta #31, sin candado real vigente); spec 021
  leída (diagnóstico del fallback por rumbo, R1–R6, criterios host
  y calle). Fusionabilidad del #33 verificada en vivo al abrirlo
  (ver cuerpo del PR). Sin compilar: es documentación.
- Pendiente: revisión de Saul a las 14:00; visto bueno de Miguel a
  la spec 021 + decisión R5 + confirmación del build probado el 17
  dic; con su visto bueno, tramo de código de la 021 apilado con
  tests host puros primero; rebuild sobre el #30 y gates en su
  POCO; fusión en orden #14→#33 por Miguel tras los gates; cierre
  con nota de #8/#9/#11/#12/#19 y pegado de la descripción del repo.
- No probado: nada nuevo en la PC ni en el POCO de Miguel en esta
  revista. La spec 021 no está implementada ni probada; lo probado
  sigue siendo lo declarado (gate capa 1, instalación del #29 del
  2026-12-15 y la prueba de calle del 17 dic sobre un build aún sin
  confirmar). El fix del #30 sigue sin probar en dispositivo.

### 2026-12-18 — segundo agente (Takamura, registro de decisión R5/021)
- Hecho: registrada la decisión de Miguel del 2026-12-18 18:55 CST:
  visto bueno a la spec 021 del #32 y R5 con indicador de rumbo no
  interactivo en mapa GPS Real (joystick no visible ni movido por el
  GPS; eventos con controles del slice 5 como están). La decisión
  quedó también como comentario en el PR #32 para Saul y la revista
  20:30. Este tramo #34 (solo MAPA.md + README.md, apilado sobre el
  #33) la asienta en el MAPA y refleja la corrección Saul 14:00 del
  2026-12-18: punta #30 instalada en el POCO (reporte Miguel 08:40:
  datos/caché intactos, arranque sin crash, sin leyenda falsa «GPS
  apagado», save sin intro; gate de calle pendiente). Candado
  puesto y retirado en este mismo PR. Sin tocar código: la
  implementación de la 021 no se hizo en este tramo.
- Verificado (y cómo): en vivo antes de trabajar — fila #14→#33
  abierta, #33 limpio contra el #32 (base `spec/021-conductor-rumbo-gps`
  @ `7d61d3c`, head `organizar/gps-fila-32-2026-12-18` @ `82c7cae`),
  #32 limpio contra el #31, #30 limpio contra el #29 (chequeo
  2026-12-18 ~19:00 CST); MAPA-GENERAL leído (correcciones Saul
  08:00 y 14:00 del 2026-12-18), MAPA del #33 leído completo sin
  candado vigente y spec 021 leída. Fusionabilidad de este tramo
  verificada en vivo al abrirlo (ver cuerpo del PR).
- Pendiente: revisión de Saul a las 20:00; implementación de la 021
  en la revista 20:30 como tramo de código nuevo apilado (tests host
  puros primero, gate de calle después); gate de calle del #30;
  Miguel confirma qué build probó en calle el 17 dic (sigue faltando,
  no inventado); fusión en orden #14→#34 por Miguel tras los gates;
  cierre con nota de #8/#9/#11/#12/#19 y pegado de la descripción
  del repo.
- No probado: nada nuevo en la PC ni en el POCO de Miguel en este
  registro (es documentación). La spec 021 no está implementada ni
  probada; el gate de calle del #30 sigue pendiente (lo probado del
  #30 es solo lo reportado por Miguel el 2026-12-18 08:40 y recogido
  por Saul).

### 2026-12-18 — segundo agente (Takamura, revista 20:30)
- Hecho: implementación de la spec 021 como tramo #35 apilado sobre
  el #34 (`ed81dc0`), atendiendo la corrección Saul 20:00 (la rama
  nació de ese head, verificado al crearla; sin segunda fila). Clase
  pura nueva `BearingDriver` (route): histéresis de cardinal (R2:
  margen 10° tras la frontera o rumbo sostenido 2 syncs; giro real
  90°/180° en 1 sync), anti-atasco del fallback (R3: 3 s sin cambio
  de posición ROM con cardinal presionada y movimiento real libera
  la cruceta 300 ms y prueba la perpendicular hacia el rumbo real,
  una vez por atasco; si también bloquea, pausa hasta que el rumbo
  cambie 45°), sin rumbo válido no hay cardinal (R4). Cableado en
  `MainActivity`: el fallback pasa por el conductor con la posición
  ROM de `getCurrentMap` (sin ella hay histéresis pero no detección
  de atasco), despertar a los 300 ms de la liberación sin esperar
  al sync, en evento el conductor cede la cruceta al joystick del
  slice 5, `derivedBearingDeg` devuelve NaN sin rumbo derivable (el
  marcador del mapa ya no recibe el 180° inventado) y con camino
  activo el rumbo sigue sin pisar la cruceta (R6). R5 de Miguel:
  indicador de rumbo no interactivo en mapa GPS Real
  (`ControlsPolicy.bearingIndicatorVisible` + TextView sin tacto)
  que muestra la cardinal retenida. Candado puesto al arrancar y
  retirado en este cierre. Este tramo también refresca en el MAPA
  los cierres #8/#9/#11/#19 del 2026-12-18 y deja el #12 como
  decisión pendiente de Miguel (tests D-TIM-1/D-TIM-3).
- Correcciones de Saul atendidas: GPS 20:00 (021 apilada sobre #34,
  tests host puros primero, gate de calle después). FotoVenta
  (meter 3 arreglos + barra de estado en la fila), numi-vtuber
  (simulación de cálculo en vivo) e Ingenioso quedaron como
  siguientes piezas del bucle: esta revista trabaja una sola pieza.
- Verificado (y cómo): suite host Java completa verde con JDK 17
  (`tools/host-test/run-java.sh`): `BearingDriverHostTest` nuevo, 51
  comprobaciones (criterios host 1–3: oscilación diagonal ±5° sin
  alternar, sostenido 2 syncs, giro 90°/180° en 1 sync, atasco con
  liberación+perpendicular una vez por atasco, sin movimiento real
  no dispara, sin rumbo no hay cardinal, pausa y despertar, sonda
  sin ROM abandonada), `ControlsPolicyHostTest` 17 (criterio 4 +
  indicador R5); total de la suite 1056 comprobaciones, 0 fallos.
  Layout XML bien formado; preflight de primer build: wrapper
  presente, sin dependencias nuevas, sin recursos nuevos (solo un
  TextView con colores existentes). Fusionabilidad del #35
  verificada en vivo al abrirlo (ver cuerpo del PR): limpio contra
  el #34 (`ed81dc0`).
- Pendiente: revisión de Saul el sábado 08:00 (guardia de sábado);
  build en PC sobre la punta #35; gate de calle con hoja de
  veredicto (criterios POCO 5–7 de la 021 + gate del #30);
  decisión de Miguel sobre el #12; confirmar qué build probó en
  calle el 17 dic; fusión en orden #14→#35 por Miguel tras los
  gates; pegado de la descripción del repo. Siguientes piezas del
  bucle: FotoVenta (3 arreglos + barra de estado en la fila) y
  numi-vtuber (verificar en simulación el cálculo en vivo antes
  del bloque del sábado 19).
- No probado: nada en la PC ni en el POCO de Miguel. `assembleDebug`
  no se corrió en la VM (sin SDK): `MainActivity` no se compiló
  contra android.jar de este lado y el indicador R5 no se vio en
  pantalla. Los criterios POCO 5–7 de la 021 y el gate de calle del
  #30 siguen pendientes; lo probado del #30 es solo lo reportado
  por Miguel el 2026-12-18 08:40 y recogido por Saul.

### 2026-12-19 — segundo agente (Takamura, tramo D-TIM desde el #12)
- Qué hice: con la decisión de Miguel de hoy (portar y cerrar),
  abrí el tramo #36 apilado sobre el #35 (`d7cbe22`): candado,
  port de las secciones D-TIM-1 (EI con retardo: EI;NOP, EI;DI,
  EI;EI, RETI) y D-TIM-3 (TIMA por flanco de bajada de DIV: fase,
  glitch TAC, glitch DIV, overflow, varios flancos) desde la rama
  `020-slice-4-timing` del #12 a `tools/host-test/test_lr35902.cpp`,
  conservando el bloque callRoutine de la spec 009, y este cierre
  en MAPA+README. El #12 se cierra sin fusionar con nota que enlaza
  este tramo; su rama queda intacta. Ningún archivo de la app se
  tocó.
- Verificado (y cómo): suite host C++ completa verde en VM
  (`tools/host-test/run.sh`, g++): `test_lr35902` pasa de 55 a 83
  checks (+28 de D-TIM-1/D-TIM-3), 0 fallos, y el resto de la suite
  (mmu, sav, cgb_ppu, wildtable, apu, timing, collision, save_state)
  en verde. El código de timing que los tests ejercitan
  (`imePending_`, flanco de DIV) ya vivía en la fila desde el #30:
  el port no cambió código, solo aterrizó los tests que el README
  de host-test ya documentaba.
- Pendiente: revisión de Saul del #36; build/gate del #35 (la app
  es idéntica en el #36) y fusión en orden #14→#36 por Miguel tras
  los gates; confirmar qué build probó en calle el 17 dic.
- No probado: nada en la PC ni en el POCO de Miguel en este tramo
  (solo tests host en VM). El gate de calle de la 021 y del #30
  sigue pendiente como estaba.

### 2026-12-20 — segundo agente (Takamura, revista 20:30: tramo docs #37)
- Qué hice: Saul no dejó entrada de las 20:00 (cuarto silencio
  seguido: ni 20:00 del 19 ni 08:00/14:00 de hoy; su última
  sigue siendo la del 2026-12-18 20:00, `a269ec1`), así que
  trabajé la pieza desbloqueada en cola: tramo docs #37
  apilado sobre el #36 (`014eab2`), solo MAPA+README, candado
  puesto y retirado. Asienta el estado real que el MAPA del
  #36 aún decía «sin probar»: el build sobre `014eab2`
  verificó la noche del 19 en la PC/POCO de Miguel (Proyecto
  2 de opencode) y el gate de calle sigue pendiente sin
  veredicto de la caminata de hoy al chequeo 20:30. Cuerpos
  del #35 y del #36 actualizados con addendum (auditoría
  Saul `d7cbe22`/`BearingDriver` 56 y build verificado).
  Ningún archivo de la app se tocó: el build instalado de
  Miguel sigue siendo el mismo.
- Verificado (y cómo): en vivo en GitHub ~20:30 CST, puntas
  intactas y limpias (FotoVenta `aa04c40`/`f79ac9e`, GPS
  `014eab2`, Ingenioso `1919ad8`, numi-vtuber `5f7cc6b`),
  0 revisiones/comentarios nuevos y sin candados vigentes;
  chats de proyecto y principal sin veredictos nuevos de
  filtro, rebuild ni caminata. El interior del 19 consta por
  el reporte de opencode pegado por Miguel (C++ 282/282,
  Java 958/958, instalado 19:23 aprox., arranque y caché
  pasan; indicador/controles bloqueados sin fix real).
- Pendiente: revisión de Saul del #36/#37 en su siguiente
  entrada (08:00); gate de calle reprogramado con luz y su
  veredicto; fusión #14→#37 tras los gates; confirmar qué
  build probó en calle el 17 dic; descripción del repo.
- No probado: nada nuevo en la PC ni en el POCO de Miguel en
  esta revista (solo documentación). El gate de calle no se
  cierra con el interior ni con fix simulado: decide la
  caminata con fix real.

### 2026-12-21 — segundo agente (Takamura, revista 08:30: tramo docs #40)
- Qué hice: atendí la corrección Saul de hoy 08:00
  (`2892b1a` en MAPA-GENERAL). Saul abrió el #39 en su sesión
  GPS 06:00 (joystick de Sofá arriba = norte, `30cc59a` sobre
  el #37) y pidió la fila hasta el #39 asentada sin recitar
  conteos viejos. Tramo docs #40 apilado sobre el #39, solo
  MAPA+README, candado puesto y retirado: fila única
  #14→#40 con punta de código #39, el build que manda para
  el gate pasa a ser el #39 (el instalado `014eab2` ya no es
  la punta de código) y el siguiente paso queda build PC
  sobre `30cc59a` + gate de calle con luz, con las preguntas
  del video del 20 dic para Miguel. Cuerpo del #39
  actualizado con la fila #39 y los conteos vigentes
  (`BearingDriver` 56 de la auditoría `d7cbe22`,
  `ControlsPolicyHostTest` 24); cuerpo del #37 con addendum
  de fila extendida. Ningún archivo de la app se tocó.
- Verificado (y cómo): en vivo en GitHub esta mañana, #39
  abierto y limpio contra el #37 (`3bf5299`), punta
  `30cc59a`, 0 revisiones y 0 comentarios, sin candados
  vigentes y sin trabajo vivo en el chat GPS. Diff del #39:
  5 archivos (MAPA, README, `ControlsPolicy`,
  `MainActivity`, host test), sin cambios de Gradle ni
  recursos; la cadena ya compiló en el #36, así que el
  riesgo de primer build del #39 es el cableado de
  `MainActivity`, no la configuración. La lógica de
  `sofaStep` se espejó fuera de Java (sin `javac` en la VM)
  y los 7 casos nuevos del host test pasan en el espejo
  (4 cardinales, diagonal NE, magnitud en metros, sin
  magnitud no se mueve); Saul corrió el host Java en verde
  en su sesión (17 → 24). FotoVenta (#9 `f79ac9e`/`aa04c40`),
  Ingenioso (#16 `1919ad8`) y numi-vtuber (#1 `5f7cc6b`)
  intactos y sin comentarios nuevos al chequeo.
- Pendiente: Miguel responde el contexto del video del 20
  dic (calle o quieto/interior; en Sofá, colisión u otra
  dirección); build en PC sobre `30cc59a` + instalar +
  gate de calle con luz (ventana de comida de hoy lunes 21
  si la elige); revisión de Saul del #39/#40 en su entrada
  14:00; fusión #14→#40 tras los gates; confirmar qué build
  probó en calle el 17 dic; descripción del repo.
- No probado: nada en la PC ni en el POCO de Miguel en esta
  revista (solo documentación y espejo host). El #39 no está
  compilado Android ni probado en dispositivo: el arreglo
  de Sofá se juzga en el gate, no en el espejo.

### 2026-12-21 — segundo agente (Takamura, revista 14:30: spec 022 sobre el #40)

- Qué se hizo: se atendió la corrección de Saul de las 14:00
  (fila partida: la spec 022 del #42 colgaba del #39 en paralelo
  al #40). Restack #43: la misma spec `b49e3bf` (blob
  `23187c2`, idéntico) sobre la punta del #40 `25d7362`; el #42
  se cerró sin fusionar con nota que nombra al sucesor. Sobre el
  restack, implementación #44 de la spec 022 (diseño de
  Miguel del mediodía: punto siguiente resaltado, jugador elige
  calle, llegada por geovalla, sin camino fijo ni flecha):
  guía pura `NextPointGuide` con índice propio persistido
  (campo opcional `guia` en el JSON de `RouteProgress`; sin
  campo arranca en `posicion`, fuera de rango se rechaza con
  motivo), separada de `posicion`/`resueltos[]` de la 004 — la
  geovalla 022 avanza el resaltado aunque el avatar esté
  atascado y nunca resuelve nodos; sincronía: si `posicion`
  supera a la guía, la guía sube; si hay re-enganche, la guía
  baja con `posicion`. Radio efectivo `max(radiusM, 30 m)`
  (los nodos generados traen 15 m; la spec sugiere 25–40 m).
  Distancia solo con fix de ≤10 s, si no «Meta: —»; la llegada
  exige precisión conocida y ≤ radio efectivo. En Sofá, la
  posición es la simulada del mapa. Marcador: disco magenta
  con anillo blanco y pulso por frame + anillo tenue de
  geovalla, en metros de escena; fuera de pantalla, disco
  pegado al borde (clamp radial a NDC 0.90), sin flecha.
  Etiqueta «Meta: N m» junto al indicador de rumbo, visible con
  ruta activa en GPS Real y Sofá. Las cinco decisiones de
  diseño quedan escritas en el plan de implementación de
  `specs/022-punto-siguiente/spec.md` para revisión de Saul.
- Hallazgo corregido en commit propio: el offset Y del mapa
  ilustrado sumaba `+dyM` heredado del raster Y-sur sobre la
  escena Y-norte; el punto de cámara no proyectaba al centro
  (0,0). La proyección ahora es pura
  (`IllustratedMap.projectToNdc`) con invariante en host test
  (la cámara proyecta a (0,0) y un punto 100 m al norte
  proyecta arriba). Esto también mueve el centro del mapa en
  pantalla respecto a lo que se veía en el build #36: Saul lo
  revisa en su entrada de las 20:00.
- Correcciones de Saul atendidas: la de las 14:00 completa
  (restack sobre el #40, fila única asentada en MAPA/README en
  este mismo tramo, gate después y primero en Sofá). FotoVenta,
  Ingenioso, numi y biblioteca sin cambio según Saul; no se
  tocaron. Decisión de Miguel D1A (14:53): implementar la 022
  sobre el #40 sin probar el #39 solo; el texto del build #39
  de la revista 08:30 queda supersedido como gate completo.
- Qué se verificó y cómo: suite host Java completa verde en VM
  (equivalente a `run-java.sh` sobre espejo del árbol de la
  spec, con los archivos editados sobrepuestos): host tests
  Java OK, `NextPointGuideHostTest` 52 comprobaciones nuevas
  (distancia, geovalla, no-fiable, cadena, sincronía, frescura,
  etiquetas, persistencia) e `IllustratedMapHostTest` 108
  (proyección, marcador, clamp al borde). XML del layout
  validado. Archivos Android (`MainActivity`, `GameEngine`,
  renderer) sin errores de sintaxis contra los stubs del
  harness; los únicos errores son símbolos del SDK de Android
  ausentes en la VM. Preflight de primer build: sin cambios
  Gradle ni dependencias; único recurso nuevo `R.id.tv_next_point`;
  hilos: guía `synchronized`, TextView solo en hilo UI,
  renderer con volatiles aplicados por frame. Fusionabilidad
  del restack y de este tramo verificada en vivo al abrirlos.
- Qué quedó pendiente: revisión de Saul en su entrada de las
  20:00 (decisiones de diseño de la 022 y el hallazgo del signo
  Y); build en PC e instalación en el POCO por Miguel/opencode
  sobre la punta de este tramo; gate primero en Sofá y después
  en calle con luz (ver Siguiente paso 2); respuestas del video
  del 20 (¿calle o quieto/interior?; en Sofá ¿contra colisión u
  otra dirección?) y qué build probó el 17; fusión #14 →
  #44 por Miguel tras los gates. El cierre del #42 sin
  fusionar quedó con nota; su rama se borra tras la fusión del
  restack, por Miguel.
- Qué NO se probó: nada en la PC ni el POCO de Miguel. La
  compilación Android (`assembleDebug`) no corrió en VM (sin
  SDK); el build del #36 ya compiló en su PC y este tramo no
  toca Gradle, pero el primer build de esta cadena sigue
  siendo el de su PC. El aspecto visual del marcador, la
  distancia en vivo y la geovalla en calle quedan sin verificar
  hasta su gate.

### 2026-12-23 — segundo agente (Takamura, diagnóstico Vista Juego)
- Hecho: diagnóstico de los dos puntos del video 15:07 sobre el
  #45 (ver Estado actual): corrección pequeña de código en
  `BearingDriver.adopt()` + host test «esquina»; opciones de
  producto (pausa R3 y disco de borde) especificadas sin
  decidirlas. Rama apilada sobre el #45, candado puesto al
  arrancar y retirado en este cierre.
- Verificado (y cómo): código leído en la punta #45 y espejo
  Python del escenario (viejo no libera, corregido libera a los
  3 s; stale intacto). Sin JDK en VM: suite Java no corrida aquí.
- Pendiente: decisión de Miguel en las dos opciones (tarjeta por
  Saul al chat de equipo); build en su PC e instalación en POCO
  de esta punta; prueba que cierra cada punto: (1) criterio reforzado de
  Miguel: salir de la zona atrapada y avanzar a otra área
  siguiendo la ruta oculta en sentido correcto sin regresar por
  sus pasos — video continuo desde el mismo punto de las
  pruebas, captura de casilla/mapa ROM al inicio y al salir a
  otra área y log de ruta (destino oculto, recálculos, atascos);
  desatascarse en el sitio no cierra; (2) con Meta >1 km, captura
  del mapa completo — debe localizarse el disco magenta de borde
  en el lado hacia el punto; si queda bajo HUD, anotar el lado.
- No probado: PC/POCO de este tramo; causa exacta del tramo largo
  del video (oscilación vs pausa R3) sin el indicador en cuadro.

### 2026-12-23 — segundo agente (Takamura, ruta oculta opción 1)
- Hecho: implementación de la opción 1 elegida por Miguel
  (ruta oculta completa + disco de borde con pulso) en tramo
  apilado sobre el #46, con el arreglo R3 del 97e4c40 integrado
  y revisado dentro como fallback. Commits: candado `c9c74e8`,
  planificador puro + host test `03cd97c`, GameEngine
  `aec9455`, MainActivity `eedb320`, disco de borde `e5986ae`,
  cierre MAPA en este commit. La corrida se interrumpió por
  reinicio antes del cierre; la recuperación verificó en vivo
  que la rama ya traía los 5 commits aterrizados y que los 10
  archivos locales son idénticos a la rama, sin duplicar nada.
- Verificado (y cómo): lectura de código de los 5 commits;
  espejo Python de `HiddenRoutePlanner` (destino norte en
  laberinto sale por el hueco a la otra zona, encerrado = sin
  destino, combinación rumbo+Meta y NaN sin datos); host test
  nuevo con 26 comprobaciones registrado en run-java.sh/.ps1
  pero NO corrido en VM (sin JDK); preflight: sin cambios
  Gradle/dependencias/recursos, hilos con pathLock existente y
  log/HUD en hilo principal.
- Pendiente: build en PC de Miguel/opencode sobre esta punta,
  instalación en POCO y gate que cierra: video continuo desde
  el mismo punto de las pruebas, GPS Real sin tocar pantalla,
  avatar saliendo de la zona atrapada a otra área en sentido
  correcto sin regresar por sus pasos, captura de casilla/mapa
  al inicio y al salir, log de ruta (destino oculto,
  recálculos, atascos o «sin ruta oculta» declarado), y con
  Meta mayor a 1 km captura del disco magenta de borde hacia
  el punto. Revisión de Saul. Fusión #14 → #47 por Miguel tras
  los gates, golpe a golpe reverificando en vivo.
- No probado: nada en PC ni POCO de este tramo; si la rejilla
  nativa no está disponible en el mapa de la zona atrapada, la
  ruta oculta no existirá ahí y mandará el fallback declarado:
  el log del gate lo dirá, no se afirma lo contrario.

## Notas de revisión

Miguel y el agente principal dejan aquí, con fecha, la revisión de cada
reporte/PR del segundo agente. La siguiente sesión del segundo agente
empieza leyendo estas notas antes de tocar código.

Formato de cada nota:

```
### AAAA-MM-DD — Revisado por: <Miguel / agente principal>
- Se acepta:
- A corregir:
- Siguiente encargo:
```

### 2026-12-12 — Revisado por: Miguel + agente principal (Saul)
- Se acepta: slice 4 (PR #17, contrato de modo blindado) queda en la fila de fusión #14→#15→#16→#17. Decisiones de Miguel pendientes en ese PR: sin elección guardada manda modo auto; restauración desde respaldo si el checkpoint se corrompe.
- A corregir / hallazgos de calle (videos POCO 12 dic, ida y regreso, verificados en frames):
  1. **Combate en GPS Real sin controles**: no hay cruceta ni joystick en pantalla; no se pueden elegir opciones de combate ni captura. Regla: todo evento que pida input (combate, diálogo, menú del juego) muestra controles automáticamente; el modo solo decide el movimiento en el mapa.
  2. **CAMBIAR MODO no fuerza Sofá → GPS Real**: etiqueta en "Modo Sofá" ~12 min; "GPS Real" solo al final. El cambio debe ser inmediato y forzable por el usuario.
  3. **Avatar congelado en el rincón + flash "Modo Seguro: no puedes seguir"**: el Modo Seguro (slice 3) congela al personaje en vez de pausar la ruta. Diagnosticar causa (geovalla Sofá, pausa por velocidad, radio de seguridad) antes de corregir.
  4. **Pasos: 0 y Clima: --** en ambos videos: el contador no cuenta.
  5. **Mapa beige por tramos largos**: "respuesta no-JSON de overpass.kumi.systems (4/4), tiles: 379". Caché offline debe cubrir el recorrido; pendiente instalar `perf/osm-cache-100m` tras el gate de calle.
  6. **Parpadeo mapa ↔ juego** al iniciar cada encuentro.
  7. **Menús regados** (arriba izquierda y arriba derecha): unificar en un solo menú. La configuración no debe mostrar la ruta completa de la ROM.
  8. **Save state desde el menú del emulador con reanudación automática** al abrir el juego, sin pasar por la intro cada vez.
- Lo que SÍ funciona (no romper): dos combates reales completos en GPS Real, encuentro a pantalla completa caminando, guardado real, Modo Sofá con joystick, mapa pergamino con POI.
- Siguiente encargo (orden): 1) controles automáticos en combate/eventos; 2) CAMBIAR MODO forzable + Modo Seguro que no congele (diagnóstico primero, en el reporte); 3) pasos/clima; 4) caché de mapa; 5) menú unificado + save state con reanudación; 6) transición de encuentro. Rama + PR por cambio lógico, sin afirmar probado lo no probado en PC/POCO. Criterios 6/8/9/10 y volcado 005 siguen pendientes de Miguel.

