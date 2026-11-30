# Feature Specification: Clima en mi ubicación

**Feature Branch**: `002-user-location`

**Created**: 2026-11-22

**Status**: Ready for planning

**Input**: User description: "Quiero agregar una funcionalidad de detectar la ubicación del usuario para buscar una ciudad o región sin que tenga que tipear"

## Clarifications

### Session 2026-11-22

- Q: ¿Tras detectar la ubicación se muestra directamente el clima de la ciudad más cercana o una
  lista de ciudades cercanas para elegir? → A: Directamente el clima de la ciudad más cercana. Si
  no es la esperada, el usuario busca escribiendo.
- Q: ¿Qué se muestra si no hay ninguna ciudad cerca de la ubicación detectada? → A: La ciudad más
  cercana sin importar la distancia, indicando a cuántos km está de la ubicación del usuario.
  (Revisado el 2026-11-22 tras verificar el proveedor en la planificación: el alcance es de hasta
  300 km; más allá se muestra que no se encontró ninguna ciudad, FR-011b.)
- Q: ¿Qué cuenta como "ciudad" al identificarla por ubicación? → A: Una localidad de 1 000
  habitantes o más, o una capital. Sin ese umbral, el proveedor devuelve barrios dentro de las
  ciudades (en el centro de Buenos Aires, "San Nicolás" en lugar de "Buenos Aires").
- Q: ¿Se puede detectar la ubicación directamente al abrir la aplicación? → A: No. La
  constitución no lo prohíbe, pero se pide solo al pulsar "Usar mi ubicación": un pedido de
  permiso sin contexto se rechaza más, queda bloqueado en el navegador (inutilizando también el
  botón) y contradice que 001 abra con el cuadro de búsqueda vacío. Se descartó también detectar
  al abrir solo si el permiso ya estaba concedido.

## User Scenarios & Testing *(mandatory)*

### User Story 1 - Ver el clima de donde estoy sin escribir (Priority: P1)

Una persona quiere saber qué tiempo hace en el lugar donde se encuentra, pero no quiere (o no
sabe cómo) escribir el nombre de la ciudad. Junto al cuadro de búsqueda pulsa "Usar mi
ubicación", acepta que la aplicación conozca su ubicación y el sistema identifica la ciudad
más cercana y le muestra directamente su clima actual, igual que si la hubiera buscado y
seleccionado, indicando a qué distancia está esa ciudad de su ubicación.

**Why this priority**: es el objetivo completo de la funcionalidad: llegar al clima sin teclear.

**Independent Test**: se prueba de extremo a extremo simulando un dispositivo situado en Córdoba
(Argentina), pulsando "Usar mi ubicación", concediendo el permiso y comprobando que se muestra el
clima de "Córdoba, Córdoba, Argentina" con los siete datos, sus unidades y la hora de observación.

**Acceptance Scenarios**:

1. **Given** la pantalla inicial, **When** el usuario la observa, **Then** ve junto al cuadro de
   búsqueda una opción "Usar mi ubicación", y el sistema todavía no ha pedido su ubicación.
2. **Given** el usuario pulsa "Usar mi ubicación" por primera vez, **When** el dispositivo le pide
   permiso para compartir su ubicación, **Then** el sistema no hace nada más hasta que el usuario
   responda.
3. **Given** el usuario concedió el permiso, **When** se obtiene su ubicación, **Then** se muestra
   directamente, sin lista intermedia, el clima actual de la ciudad más cercana, identificada con
   ciudad, provincia y país, con los mismos datos, unidades, hora de observación y advertencia de
   desactualización que en una búsqueda escrita.
4. **Given** el clima obtenido por ubicación en pantalla, **When** el usuario lo observa, **Then**
   ve a cuántos km de su ubicación está la ciudad mostrada.
5. **Given** el clima obtenido por ubicación en pantalla, **When** el usuario pulsa "Actualizar",
   **Then** se obtiene la observación más reciente de esa misma ciudad, sin volver a pedir ni
   detectar la ubicación.
6. **Given** el clima obtenido por ubicación en pantalla, **When** el usuario busca y selecciona
   otra ciudad escribiendo, **Then** el clima se sustituye por el de la nueva ciudad, como en la
   funcionalidad 001.
7. **Given** se está detectando la ubicación o identificando la ciudad, **When** el usuario mira
   la pantalla, **Then** ve una indicación de que la operación está en curso.

---

### User Story 2 - Seguir pudiendo usar la aplicación si no comparto mi ubicación (Priority: P2)

La persona rechaza el permiso, su dispositivo no puede determinar la ubicación o tarda demasiado.
Recibe un mensaje claro de qué ocurrió y sigue pudiendo buscar escribiendo, sin bloqueos.

**Why this priority**: compartir la ubicación es opcional; la aplicación no puede quedar inútil
para quien no la comparte. El recorrido principal funciona sin esto, pero sin un tratamiento
explícito el usuario no entiende por qué no pasa nada.

**Independent Test**: se prueba simulando por separado permiso denegado, ubicación no disponible
y tiempo agotado, y comprobando en cada caso el mensaje mostrado y que la búsqueda escrita sigue
funcionando.

**Acceptance Scenarios**:

1. **Given** el usuario pulsa "Usar mi ubicación", **When** rechaza el permiso, **Then** se
   muestra un mensaje indicando que no se pudo usar su ubicación porque no dio permiso y que puede
   buscar la ciudad escribiendo; no se muestra ningún dato de clima.
2. **Given** el usuario ya rechazó el permiso anteriormente, **When** vuelve a pulsar "Usar mi
   ubicación", **Then** se muestra el mismo mensaje de permiso denegado sin errores adicionales.
3. **Given** el usuario concedió el permiso, **When** el dispositivo no logra determinar la
   ubicación, **Then** se muestra un mensaje indicando que no se pudo obtener la ubicación y que
   puede buscar escribiendo.
4. **Given** el usuario concedió el permiso, **When** el dispositivo no entrega la ubicación en
   10 segundos, **Then** se trata como ubicación no disponible (escenario 3).
5. **Given** el navegador o el dispositivo no ofrece detección de ubicación, **When** el usuario
   abre la aplicación, **Then** la opción "Usar mi ubicación" no se muestra y la búsqueda escrita
   funciona con normalidad.
6. **Given** se mostró cualquiera de estos mensajes, **When** el usuario escribe en el cuadro de
   búsqueda, **Then** el mensaje desaparece y la búsqueda funciona como en la funcionalidad 001.

---

### User Story 3 - Entender qué pasa si la ciudad está lejos o algo falla (Priority: P3)

La ubicación se obtuvo, pero no hay ninguna ciudad cerca (por ejemplo, en mar abierto o en una
zona despoblada), o el proveedor de datos falla. La persona recibe una indicación clara y nunca
ve el clima de un lugar lejano sin saberlo.

**Why this priority**: son situaciones poco frecuentes para el público objetivo, pero sin
tratamiento el usuario podría ver datos de un lugar que no reconoce.

**Independent Test**: se prueba simulando una ubicación alejada de toda ciudad, una ubicación
para la que el proveedor no devuelve ninguna ciudad y un proveedor caído, y comprobando lo
mostrado en cada caso.

**Acceptance Scenarios**:

1. **Given** la ubicación del usuario está a 120 km de la ciudad más cercana (dentro del alcance
   de 300 km), **When** el sistema
   identifica la ciudad, **Then** se muestra el clima de esa ciudad indicando que está a 120 km
   de la ubicación del usuario.
2. **Given** no hay ninguna ciudad a menos de 300 km de la ubicación detectada (por ejemplo, en
   mar abierto), o el proveedor no devuelve ninguna, **When** el
   sistema intenta identificar la ciudad, **Then** se muestra un mensaje indicando que no se
   encontró ninguna ciudad para su ubicación y que puede buscar escribiendo; no se muestra ningún
   dato de clima.
3. **Given** el proveedor de datos no está disponible o no responde en 5 segundos, **When** el
   sistema intenta identificar la ciudad o su clima, **Then** se muestra "Error interno" y ningún
   dato de clima.
4. **Given** se mostró "Error interno", **When** el usuario vuelve a pulsar "Usar mi ubicación",
   **Then** el sistema lo intenta de nuevo y, si el proveedor ya responde, muestra el resultado
   normal.

---

### Edge Cases

- **Pulsaciones repetidas**: si el usuario pulsa "Usar mi ubicación" varias veces seguidas
  mientras hay una detección en curso, solo se realiza una detección y se muestra un único
  resultado.
- **Búsqueda escrita durante la detección**: si el usuario empieza a escribir o selecciona una
  ciudad de la lista mientras se detecta la ubicación, prevalece la acción del usuario; el
  resultado de la detección se descarta y no sustituye a lo que eligió.
- **Ubicación en el límite entre ciudades**: se muestra una única ciudad, la que corresponde a la
  ubicación según el criterio de cercanía; nunca una mezcla de datos de varias.
- **Ubicación poco precisa**: si el dispositivo solo ofrece una ubicación aproximada (por ejemplo,
  sin GPS), se usa igualmente; la ciudad mostrada puede ser una cercana a la real.
- **Usuario en movimiento**: la ubicación se detecta una sola vez por pulsación; el clima no
  cambia de ciudad por sí solo si el usuario se desplaza.
- **Pantalla abierta mucho tiempo**: "Actualizar" refresca el clima de la ciudad ya identificada;
  para volver a detectar la ubicación el usuario pulsa de nuevo "Usar mi ubicación".
- **Volver a abrir la aplicación**: la aplicación no detecta la ubicación al abrirse, aunque el
  usuario la haya compartido en una visita anterior; parte del cuadro de búsqueda vacío.
- **Conexión no segura**: si la aplicación se sirve en un contexto donde el navegador no permite
  pedir la ubicación, se aplica el escenario de detección no disponible (US2, escenario 5).
- **320 px**: la opción "Usar mi ubicación" y los mensajes asociados caben junto al cuadro de
  búsqueda sin provocar scroll horizontal.

## Requirements *(mandatory)*

### Functional Requirements

**Detección de ubicación**

- **FR-001**: El sistema DEBE ofrecer junto al cuadro de búsqueda una opción "Usar mi ubicación"
  que inicia la detección de la ubicación del usuario.
- **FR-002**: El sistema DEBE pedir la ubicación SOLO cuando el usuario pulsa "Usar mi
  ubicación". NO DEBE pedirla ni detectarla al abrir la aplicación ni de forma automática en
  ningún otro momento.
- **FR-003**: Si el navegador o el dispositivo no ofrece detección de ubicación, la opción "Usar
  mi ubicación" NO DEBE mostrarse.
- **FR-004**: Si el dispositivo no entrega la ubicación en 10 segundos desde que el usuario
  concede el permiso, el sistema DEBE tratarlo como ubicación no disponible.
- **FR-005**: Mientras se detecta la ubicación o se identifica la ciudad, el sistema DEBE indicar
  visualmente que la operación está en curso e ignorar nuevas pulsaciones de "Usar mi ubicación".
- **FR-006**: Si el usuario escribe en el cuadro de búsqueda o selecciona una ciudad mientras la
  detección está en curso, el sistema DEBE descartar el resultado de la detección.

**Identificación de la ciudad y clima**

- **FR-007**: A partir de la ubicación detectada, el sistema DEBE identificar la ciudad más
  cercana a esa ubicación entre las de 1 000 habitantes o más (o capitales) que ofrece la
  búsqueda de ciudades de la funcionalidad 001, identificada con su nombre, provincia (si existe)
  y país según las mismas reglas de nombre. Barrios y localidades más pequeñas no se identifican,
  aunque estén más cerca.
- **FR-008**: Una vez identificada la ciudad, el sistema DEBE mostrar su clima actual con todas
  las reglas de la funcionalidad 001 (datos, unidades métricas, "-" para datos ausentes, hora de
  observación en la zona horaria del dispositivo, advertencia de desactualización y botón
  "Actualizar"), directamente y sin lista intermedia de ciudades.
- **FR-009**: El clima mostrado DEBE corresponder a la ciudad identificada, no al punto exacto
  donde se encuentra el usuario, de modo que lo mostrado coincida con lo que vería buscando esa
  ciudad por su nombre.
- **FR-010**: "Actualizar" sobre un clima obtenido por ubicación DEBE refrescar la misma ciudad
  sin volver a detectar la ubicación.
- **FR-011**: El sistema DEBE identificar la ciudad más cercana siempre que esté a 300 km o menos
  de la ubicación, sin ningún otro límite de distancia.
- **FR-011a**: Junto al clima obtenido por ubicación, el sistema DEBE indicar la distancia en
  línea recta entre la ubicación del usuario y la ciudad mostrada, en km redondeados a la unidad;
  por debajo de 1 km se indica "a menos de 1 km". Al cambiar a una ciudad buscada escribiendo, la
  distancia deja de mostrarse.
- **FR-011b**: Si no hay ninguna ciudad a 300 km o menos, o el proveedor no devuelve ninguna
  ciudad para la ubicación, el sistema DEBE
  mostrar un mensaje que indique que no se encontró ninguna ciudad para su ubicación y que puede
  buscar escribiendo. NO DEBE mostrar datos de clima.

**Errores y estados**

- **FR-012**: Si el usuario rechaza el permiso (ahora o en una visita anterior), el sistema DEBE
  mostrar un mensaje que indique que no se pudo usar la ubicación por falta de permiso y que puede
  buscar escribiendo. NO DEBE mostrar datos de clima.
- **FR-013**: Si la ubicación no puede determinarse o se agota el tiempo (FR-004), el sistema DEBE
  mostrar un mensaje que indique que no se pudo obtener la ubicación y que puede buscar
  escribiendo. NO DEBE mostrar datos de clima.
- **FR-014**: Si el proveedor de datos no está disponible o no responde en 5 segundos al
  identificar la ciudad o al obtener su clima, el sistema DEBE mostrar "Error interno" y NO DEBE
  mostrar datos de clima.
- **FR-015**: Los mensajes de error NO DEBEN revelar detalles técnicos, el nombre del proveedor ni
  la ubicación del usuario.
- **FR-016**: Tras cualquier error, el usuario DEBE poder reintentar pulsando de nuevo "Usar mi
  ubicación" o buscar escribiendo, sin recargar la aplicación.
- **FR-017**: Al escribir en el cuadro de búsqueda, cualquier mensaje de la detección de ubicación
  DEBE desaparecer.

**Privacidad**

- **FR-018**: La ubicación del usuario DEBE reducirse a una precisión no mayor que
  aproximadamente 1 km antes de salir de su dispositivo.
- **FR-019**: La ubicación del usuario se usa ÚNICAMENTE para identificar la ciudad. El sistema
  NO DEBE guardarla, ni en el dispositivo ni en el servidor, y NO DEBE recordar entre visitas que
  el usuario usó su ubicación ni qué ciudad se identificó.
- **FR-020**: La ubicación del usuario NUNCA DEBE aparecer en registros, métricas ni respuestas de
  error, ni siquiera con precisión reducida.
- **FR-021**: El sistema DEBE registrar cada petición de identificación de ciudad por ubicación con
  su resultado (ciudad encontrada, ninguna ciudad, error del proveedor o tiempo agotado) y su
  duración. La distancia a la ciudad no se registra, porque junto con la ciudad revelaría la
  ubicación del usuario. La petición de clima posterior se registra como cualquier petición de clima de la
  funcionalidad 001 (con las coordenadas de la ciudad, no las del usuario).
- **FR-022**: El sistema DEBE medir las peticiones de identificación de ciudad por ubicación
  (número, latencia y tasa de error) igual que los demás endpoints.
- **FR-023**: Esta funcionalidad sustituye a FR-027 de la funcionalidad 001 ("El sistema NO DEBE
  solicitar ni utilizar la ubicación del usuario"): la ubicación se solicita y utiliza solo en
  los términos de FR-002, FR-018, FR-019 y FR-020. El resto de reglas de privacidad de 001 siguen
  vigentes.

**Presentación**

- **FR-024**: La opción "Usar mi ubicación" y sus mensajes DEBEN ser utilizables a 320 px de ancho,
  sin scroll horizontal, y la opción DEBE tener un tamaño cómodo para el dedo.
- **FR-025**: Todos los textos nuevos (etiqueta de la opción, indicación de carga, mensajes de
  permiso denegado, ubicación no disponible, ninguna ciudad encontrada y distancia) DEBEN ser traducibles; el idioma
  inicial es el español. La opción DEBE tener un nombre accesible aunque se muestre solo como
  icono.

### Key Entities

- **Ubicación del usuario**: posición aproximada del dispositivo (latitud y longitud con precisión
  reducida a ~1 km). Existe solo durante la identificación de la ciudad; nunca se guarda ni se
  registra.
- **Ciudad identificada**: la ciudad de la funcionalidad 001 (nombre, provincia, país y
  coordenadas propias) de 1 000 habitantes o más (o capital) más cercana a la ubicación del
  usuario, a 300 km como máximo, junto con
  su distancia en km a esa ubicación. A partir de ella el flujo es el mismo que tras seleccionar
  una ciudad en la búsqueda.

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: Un usuario que concede el permiso ve el clima de su ciudad con una sola pulsación,
  sin escribir ningún carácter.
- **SC-002**: En el 95 % de los casos, desde que el dispositivo entrega la ubicación hasta que se
  muestra el clima pasan menos de 3 segundos.
- **SC-003**: En el 100 % de los casos de permiso denegado, ubicación no disponible o tiempo
  agotado, el usuario ve un mensaje que le indica que puede buscar escribiendo, y la búsqueda
  escrita sigue funcionando sin recargar.
- **SC-004**: Para una ubicación situada en el centro de una ciudad de 1 000 habitantes o más,
  la ciudad identificada es esa ciudad en el 100 % de los casos probados.
- **SC-005**: Ningún registro, métrica, respuesta de error ni almacenamiento del dispositivo
  contiene la ubicación del usuario (verificado con pruebas automatizadas).
- **SC-006**: Al abrir la aplicación nunca se pide la ubicación: el 100 % de las solicitudes de
  permiso ocurren tras pulsar "Usar mi ubicación".
- **SC-007**: El recorrido completo (pulsar "Usar mi ubicación", conceder permiso y leer el clima)
  se puede realizar en una pantalla de 320 px sin scroll horizontal.
- **SC-008**: El 100 % de los climas obtenidos por ubicación muestra la distancia en km a la
  ciudad, incluidas las ciudades a más de 50 km; el 100 % de las ubicaciones sin ninguna ciudad a
  300 km o menos muestra el mensaje de que no se encontró ninguna ciudad.

## Assumptions

- **Disparo explícito**: la ubicación se detecta solo al pulsar un botón, no al abrir la
  aplicación; es la práctica recomendada por los navegadores y respeta el Principio IV.
- **"Región"**: se interpreta como la ciudad (con su provincia y país) que corresponde a la
  ubicación; no se introduce una entidad nueva de región ni se muestra clima de una provincia
  completa.
- **Permiso**: lo gestiona el navegador/dispositivo, que puede recordarlo entre visitas por su
  cuenta; la aplicación no guarda nada al respecto.
- **Precisión**: ~1 km basta para identificar la ciudad y reduce el riesgo de identificar al
  usuario (Principio IV).
- **Distancia**: se calcula en línea recta desde la ubicación con precisión reducida, por lo que
  puede diferir hasta ~1 km de la real; por eso se redondea a km enteros.
- **Tiempos**: 10 s para obtener la ubicación del dispositivo; 5 s para el proveedor, igual que en
  001.
- **Proveedor**: la identificación de la ciudad a partir de coordenadas depende de un proveedor
  externo de datos (elegido en la planificación). El umbral de 1 000 habitantes y el alcance de
  300 km vienen de lo que ese proveedor ofrece de forma gratuita.
- **Reutilización**: la visualización del clima, sus reglas y sus errores son los de la
  funcionalidad 001, que esta funcionalidad no modifica salvo FR-027.

## Out of Scope

- Detección automática de la ubicación al abrir la aplicación o de forma continua.
- Recordar la ubicación o la ciudad identificada entre visitas ("mi ciudad", favoritos).
- Mostrar el clima del punto exacto del usuario en lugar del de una ciudad.
- Lista de ciudades cercanas para elegir tras detectar la ubicación.
- Mapas o selección de la ubicación sobre un mapa.
- Detección de ubicación por dirección IP.
- Introducir la ubicación manualmente por coordenadas.
