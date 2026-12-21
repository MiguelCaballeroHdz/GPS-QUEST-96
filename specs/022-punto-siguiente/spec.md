# Spec 022 — Punto siguiente resaltado (orientación en el mapa)

Estado: encargo urgente de Miguel, 2026-12-21. Crítico para las pruebas
reales: sin indicativo de la siguiente meta, el jugador no sabe hacia dónde
caminar y el gate de calle no prueba el juego, solo el GPS.
Rama/PR apilado sobre la punta vigente (#39). Implementa Takamura en su
siguiente ronda; Saul revisa; Miguel compila, prueba en POCO y fusiona.

## Decisión de Miguel (21 dic 2026)

- Resaltar **en color** el siguiente punto sobre el mapa de la ciudad.
- El jugador **elige la calle** por la cual llegar. Sin camino fijo trazado:
  si tomas otra calle, el juego no pelea contigo ni recalcula rutas.
- Llegada por **geovalla**: entrar al radio del punto cuenta, por cualquier
  ruta. Al llegar, se resalta el punto siguiente de la ruta maestra.
- **Sin flecha** en esta spec: un indicativo de rumbo puede congelarse
  (evidencia: video 20 dic, Rumbo «—» con avatar atorado) y mentir. El punto
  pintado en el mapa no se congela; la distancia se recalcula de la posición
  GPS en vivo y se apaga si el dato se pone viejo.

## Alcance mínimo (slice único)

1. Dato: lista ordenada de puntos de la ruta maestra (nodos fijos) con
   coordenadas; índice del punto siguiente guardado a disco (sobrevive
   cierre/reinicio, como los checkpoints ya diseñados).
2. Dibujo: marcador en color contrastante sobre el pergamino, visible en
   GPS Real y en Modo Sofá; pulso suave opcional sin tapar calles.
3. Distancia en metros al punto siguiente, recalculada con cada fix GPS;
   sin fix o con fix viejo, mostrar «—» (nunca un número congelado).
4. Geovalla de llegada (radio por definir en plan, sugerido 25–40 m por
   precisión GPS urbana): al entrar, avance al siguiente punto + guardado.
5. Fuera de pantalla: si el punto queda fuera del área visible, borde del
   mapa teñido hacia ese lado o marcador pegado al borde en la dirección
   del punto (sin flecha de rumbo; posición derivada del mapa, no del
   compás). Definir en plan la opción más simple que no pueda congelarse.

## Fuera de alcance

- Camino trazado / pathfinding visual, flecha de compás, tiendas, compras,
  mando Bluetooth (anotado futuro, no desplaza este slice).

## Criterios de aceptación (gate de calle)

- En POCO, GPS Real: el punto siguiente se ve en color y la distancia baja
  al caminar hacia él por cualquier calle.
- Al entrar a la geovalla, el resaltado salta al punto siguiente sin
  reiniciar la app; cerrar y reabrir conserva el avance.
- Sin fix GPS, la distancia marca «—» y nada se congela en pantalla.
- Host tests del cálculo distancia/geovalla/avance en verde; build en PC de
  Miguel + prueba en POCO antes de afirmar verificado.

## Plan de implementación (Takamura, revista 2026-12-21 14:30)

Decisiones que la spec dejaba al plan, para revisión de Saul:

1. **Radio de geovalla:** el `radius_m` del nodo con mínimo de 30 m
   (dentro del 25–40 m sugerido). Los nodos generados traen 15 m;
   con precisión GPS urbana ese radio se puede rozar sin entrar.
   Un nodo importado con radio mayor conserva el suyo. El anillo
   dibujado en el mapa es ese radio efectivo.
2. **Fuera de pantalla:** marcador pegado al borde interior (NDC
   0.90) con clamp radial desde el centro: queda en el lado hacia
   el que está el punto, derivado de la proyección del mapa en
   cada frame. Sin flecha de rumbo y sin brújula: si el mapa se
   mueve, el marcador de borde se mueve con él.
3. **Índice de la guía vs `posicion` (spec 004):** la guía lleva
   índice propio (`guia` en el JSON del progreso, campo opcional:
   los progresos viejos arrancan la guía en `posicion`). La
   geovalla de la 022 avanza el resaltado aunque el avatar esté
   atascado; `posicion` y `resueltos[]` siguen con las reglas de
   la 004 (consumo + destino). Sincronía: si `posicion` supera a
   la guía, la guía sube; si hay re-enganche, la guía baja con
   `posicion`. La guía nunca resuelve nodos.
4. **Fix fiable y fresco:** la llegada exige precisión conocida y
   ≤ radio efectivo; la distancia se muestra solo con fix de
   ≤10 s de edad, si no «—». En Modo Sofá la posición es la del
   mapa (simulada): la geovalla y la distancia se evalúan contra
   ella, para que el gate de Sofá pruebe el resaltado en casa.
5. **Corrección de proyección:** el offset Y del slide del mapa
   ilustrado llevaba el signo del raster (rejilla Y-sur) sobre una
   escena Y-norte: el punto de la cámara no proyectaba a (0,0).
   Se corrige a negativo como el X, con la proyección pura y su
   invariante en host test. Sin esto el marcador no podía caer
   sobre su nodo al alejarse del centro de escena.
