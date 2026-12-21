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
