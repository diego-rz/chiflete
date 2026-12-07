# Feature Specification: Pronóstico de los próximos días

**Feature Branch**: `004-daily-forecast`

**Created**: 2026-12-04

**Status**: Ready for planning

**Input**: User description: "Quiero agregar al proyecto una funcionalidad para ver el pronóstico
del clima de los próximos días, usando los mismos proveedores externos que ya usamos en el
proyecto. Por el momento la funcionalidad solo debe limitarse a mostrar datos concretos del clima
en los proximos dias, sin detalles por horas, solo los datos generales. Además debe conservarse la
identidad visual."

## Clarifications

### Decisiones previas del usuario (2026-12-04)

- Q: ¿Cuántos días abarca el pronóstico? → A: 7 en total: hoy más los 6 siguientes. Hoy aparece
  primero, con su máxima y su mínima del día completo.
- Q: ¿Qué datos se muestran de cada día? → A: La condición (las mismas 8 categorías e iconos de la
  funcionalidad 003), la temperatura máxima y la mínima, la probabilidad de precipitación (máxima
  del día, en %), el viento máximo con su dirección dominante (km/h y punto cardinal, como en el
  clima actual), el índice UV máximo y las horas de amanecer y atardecer. Sistema métrico.
- Q: ¿Se incluyen detalles por horas? → A: No; quedan fuera de alcance.
- Q: ¿Cómo se presenta? → A: Una lista vertical debajo del clima actual, en la misma pantalla,
  tanto para una ciudad buscada como para la ubicación detectada (002). Cada fila compacta muestra
  el día, el icono de la condición, la máxima, la mínima y la probabilidad de precipitación; al
  tocarla se despliegan el viento, el UV y el amanecer/atardecer de ese día. Conserva la identidad
  visual de 003 y cumple mobile-first.
- Q: ¿Qué pasa si falla el pronóstico? → A: El pronóstico y el clima actual son independientes.
  Si falla el pronóstico, el clima actual se sigue mostrando y la sección del pronóstico muestra
  su propio mensaje de error con un botón para reintentar.
- Q: ¿Qué proveedor se usa? → A: El proveedor de clima que ya usa el proyecto; no se agregan
  proveedores nuevos.

### Session 2026-12-04

- Q: ¿Con qué calendario y en qué zona horaria se muestran los días y el amanecer/atardecer del
  pronóstico? → A: Todo en hora de la ciudad. Los días ("Hoy" y los siguientes) siguen el
  calendario de la ciudad consultada, y el amanecer y el atardecer se muestran en la hora local
  de la ciudad, con una indicación en pantalla de que es hora local de la ciudad. Es una
  excepción explícita a FR-017 de 001, válida solo para el pronóstico (FR-006, FR-006a, FR-012a).
- Q: ¿Cómo se muestra el índice UV máximo de cada día en el detalle desplegado? → A: Con el
  número entero, el nivel de riesgo en texto según la escala de la OMS y el color de la OMS de
  ese nivel. Los colores cumplen el contraste WCAG AA en ambos temas y sobre los fondos de
  condición, y el color nunca es el único medio de transmitir el nivel (FR-012, FR-012b, SC-009;
  cómo se mide el contraste lo precisan la etiqueta con borde y las superficies de FR-012b).
- Q: ¿Se acepta ajustar la luminosidad de los colores de la OMS para cumplir el contraste? → A:
  Sí, dentro de la tolerancia de tono de FR-012b y solo cuando haga falta; la solución principal
  es la etiqueta con superficie propia (pregunta siguiente).
- Q: ¿El error del pronóstico usa el mismo texto "Error interno" del clima actual o un texto
  propio? → A: Un texto propio, distinto de "Error interno": "No se pudo cargar el pronóstico",
  con el botón "Reintentar" (FR-020).
- Q: ¿Cómo se garantiza el contraste del color del nivel UV? → A: Con una superficie propia con
  borde: cada nivel se muestra como una pequeña etiqueta rellena con el color de la OMS casi
  original, con un borde y un texto de contraste que garantizan el contraste, de modo que los
  colores sigan siendo reconocibles como los de la OMS (FR-012b).
- Q: ¿El texto de la etiqueta UV es siempre oscuro o claro u oscuro según el nivel? → A: Claro u
  oscuro según el nivel: cada nivel usa el color de texto que garantice al menos 4,5:1 sobre su
  relleno (por ejemplo, claro sobre violeta y oscuro sobre amarillo) (FR-012b). (Nota
  2026-12-04, tras T004: con los colores oficiales de la guía, el texto sobre el violeta
  `#c578a9` es oscuro; el criterio de ≥ 4,5:1 se mantiene. El usuario confirmó los colores
  oficiales.)
- Q: ¿Se confirma la tolerancia de ±10° de matiz OKLCH respecto de los colores de la OMS? → A:
  Sí (FR-012b, SC-009).
- Q: ¿Dónde va la sección del pronóstico respecto de la escena del clima actual? → A: Como una
  tarjeta debajo de la escena, sobre el fondo del tema, no dentro del degradado de la condición
  (FR-009, FR-024; plan, research R6).
- Q: ¿Con qué formato se muestran los días y las horas? → A: "Hoy" para el primer día y luego el
  día de la semana abreviado con el número ("Mié 9"); amanecer y atardecer en 24 h ("06:04")
  (FR-013; plan, research R8).
- Q: Los colores de la guía de la OMS (verificados en T004) difieren de los de partida del plan;
  ¿cuáles se usan? → A: Los oficiales de la guía, sin ajustar: `#53b732`, `#f8f100`, `#efa000`,
  `#de0029` y, para "Extremo", `#c578a9` con texto oscuro, elegido expresamente por el usuario
  (FR-012b; research R5).

## User Scenarios & Testing *(mandatory)*

### User Story 1 - Ver cómo estará el tiempo los próximos días (Priority: P1)

Una persona busca una ciudad (o usa su ubicación) y, debajo del clima actual, ve una lista con
hoy y los 6 días siguientes. De un vistazo, en cada fila, sabe qué día es, qué tiempo hará (icono
de la condición), la máxima y la mínima, y la probabilidad de que llueva. Así puede planificar la
semana sin salir de la pantalla.

**Why this priority**: es el valor central de la funcionalidad; sin la lista resumida no hay
pronóstico.

**Independent Test**: se prueba de extremo a extremo con un proveedor simulado que informa un
pronóstico de 7 días para una ciudad, comprobando que, al elegirla, debajo del clima actual
aparecen 7 filas en orden, empezando por hoy, cada una con su día, icono y nombre accesible de la
condición, máxima, mínima y probabilidad de precipitación con sus unidades.

**Acceptance Scenarios**:

1. **Given** el usuario eligió una ciudad, **When** se muestra su clima actual, **Then** debajo
   aparece el pronóstico con 7 filas: hoy primero y los 6 días siguientes en orden cronológico.
2. **Given** el pronóstico en pantalla, **When** el usuario mira una fila, **Then** ve el día,
   el icono de la condición (una de las 8 categorías de 003), la temperatura máxima y la mínima
   en °C y la probabilidad máxima de precipitación del día en %.
3. **Given** el pronóstico en pantalla, **When** el usuario mira la fila de hoy, **Then** su
   máxima y su mínima corresponden al día completo, incluidas las horas ya transcurridas.
4. **Given** el clima obtenido por ubicación (002), **When** se muestra, **Then** debajo aparece
   el pronóstico de la misma ciudad identificada, con la misma presentación que para una ciudad
   buscada escribiendo.
5. **Given** el pronóstico de una ciudad en pantalla, **When** el usuario elige otra ciudad,
   **Then** el pronóstico se sustituye por el de la nueva ciudad; durante la carga no se ve el
   pronóstico de la ciudad anterior.
6. **Given** el pronóstico en pantalla, **When** el usuario pulsa "Actualizar", **Then** se
   vuelven a obtener tanto el clima actual como el pronóstico de la misma ciudad.
7. **Given** el usuario elige una ciudad cuya fecha local ya es otra que la de su dispositivo
   (por ejemplo, ya es mañana allí), **When** se muestra el pronóstico, **Then** la fila "Hoy"
   corresponde a la fecha local de la ciudad y los días siguientes siguen su calendario.

---

### User Story 2 - Ver el detalle de un día (Priority: P2)

La persona quiere saber más de un día concreto: toca su fila y se despliegan el viento máximo con
su dirección dominante, el índice UV máximo y las horas de amanecer y atardecer. Vuelve a tocarla
y el detalle se pliega.

**Why this priority**: amplía la información útil (viento, sol, UV) sin recargar la lista; la
lista resumida ya aporta valor por sí sola.

**Independent Test**: con un pronóstico simulado en pantalla, se toca cada fila y se comprueba que
se despliegan el viento (km/h y punto cardinal), el UV y el amanecer/atardecer de ese día, que el
estado desplegado se anuncia a las tecnologías de asistencia y que al volver a tocar se pliega.

**Acceptance Scenarios**:

1. **Given** el pronóstico en pantalla con todas las filas plegadas, **When** el usuario toca la
   fila de un día, **Then** se despliegan el viento máximo en km/h con su dirección dominante como
   punto cardinal, el índice UV máximo y las horas de amanecer y atardecer de ese día.
2. **Given** una fila desplegada con UV informado, **When** el usuario la mira, **Then** ve el
   número entero del UV, su nivel de riesgo en texto (bajo, moderado, alto, muy alto o extremo) y
   el color de ese nivel; con un lector de pantalla se anuncian el número y el nivel.
3. **Given** una fila desplegada de una ciudad en otra zona horaria, **When** el usuario mira el
   amanecer y el atardecer, **Then** están en la hora local de la ciudad y la pantalla indica que
   son hora local de la ciudad.
4. **Given** una fila desplegada, **When** el usuario vuelve a tocarla, **Then** el detalle se
   pliega.
5. **Given** el usuario navega con teclado o lector de pantalla, **When** llega a una fila, **Then**
   puede desplegarla y plegarla con el teclado y se le anuncia si está desplegada o plegada.
6. **Given** el pronóstico recién cargado, **When** aparece, **Then** todas las filas están
   plegadas.

---

### User Story 3 - El pronóstico falla sin perder el clima actual (Priority: P3)

Si el pronóstico no se puede obtener, la persona sigue viendo el clima actual de la ciudad; en el
lugar del pronóstico ve un mensaje de error y un botón para reintentar solo el pronóstico.

**Why this priority**: protege la funcionalidad existente (001/002/003) frente a fallos de la
nueva; se apoya en que exista US1.

**Independent Test**: con un proveedor simulado que responde bien al clima actual y falla (o
tarda más de 5 segundos) al pronóstico, se comprueba que el clima actual se muestra completo, que
la sección del pronóstico muestra su mensaje de error con "Reintentar" y que, al reintentar con el
proveedor ya recuperado, aparece el pronóstico sin que el clima actual cambie.

**Acceptance Scenarios**:

1. **Given** el proveedor falla al obtener el pronóstico pero no el clima actual, **When** se
   muestra la ciudad, **Then** el clima actual aparece completo y la sección del pronóstico
   muestra el mensaje "No se pudo cargar el pronóstico" y el botón "Reintentar".
2. **Given** el error del pronóstico en pantalla, **When** el usuario pulsa reintentar y el
   proveedor responde, **Then** aparece el pronóstico y el clima actual no se vuelve a pedir ni
   cambia.
3. **Given** el proveedor falla al obtener el clima actual pero no el pronóstico, **When** se
   muestra la ciudad, **Then** se muestra "Error interno" en el lugar del clima actual (como en
   001 y 003) y el pronóstico aparece debajo (excepción de FR-022a).
4. **Given** el proveedor no responde al pronóstico en 5 segundos, **When** se agota el tiempo,
   **Then** se trata como fallo del pronóstico (escenario 1).

---

### Edge Cases

- **Dato ausente de un día**: si el proveedor no informa algún dato de un día (máxima, mínima,
  probabilidad, viento, dirección, UV, amanecer o atardecer), se muestra "-" en su lugar y se
  siguen mostrando los demás. Un valor informado igual a cero (0 % de probabilidad, UV 0, 0 km/h)
  no es un dato ausente.
- **Condición ausente o no reconocida**: la fila muestra un icono neutro (sin sugerir ningún
  tiempo) y "-" como nombre de la condición, igual que en 003.
- **Menos de 7 días informados**: si el proveedor responde correctamente pero con menos días, se
  muestran los que haya, en orden, sin filas vacías; una respuesta válida con menos días no se
  considera parcial (FR-020). Si no devuelve ninguno, se trata como fallo del pronóstico.
- **Sin amanecer o atardecer**: en latitudes con sol de medianoche o noche polar, el dato que no
  ocurre ese día se muestra como "-", aunque el proveedor no lo omita (derivación de presentación
  permitida por FR-002a; cómo lo informa el proveedor se investiga en el plan).
- **Viento sin dirección**: si hay velocidad máxima pero no dirección dominante, la dirección se
  muestra como "-" (igual que en el clima actual).
- **Cambio de ciudad durante la carga**: si el usuario elige otra ciudad mientras se carga el
  pronóstico, solo se muestra el pronóstico de la última elegida.
- **Reintento con fallo repetido**: si el reintento vuelve a fallar, tras la indicación de carga
  (FR-018a) se vuelve a mostrar el mensaje de error del pronóstico y el botón para reintentar.
- **Fallan ambos**: si fallan el clima actual y el pronóstico, se muestran sus dos mensajes de
  error ("Error interno" y "No se pudo cargar el pronóstico"), cada uno con su forma de reintentar
  ("Actualizar" vuelve a pedir ambos; "Reintentar", solo el pronóstico).
- **La ficha del clima deja de mostrarse**: si hay una ciudad en pantalla y el usuario pulsa "Usar
  mi ubicación" y la detección termina en permiso denegado, ubicación no disponible, ninguna ciudad
  cercana o error al identificarla, la ficha del clima actual desaparece (002) y el pronóstico
  desaparece con ella; nunca queda el pronóstico de la ciudad anterior junto al mensaje de
  ubicación (FR-017a).
- **"Actualizar" o "Reintentar" en curso**: mientras se vuelve a pedir el pronóstico, la sección
  muestra su indicación de carga en lugar de los datos anteriores; al llegar los nuevos datos,
  todas las filas aparecen plegadas (FR-018a).
- **Pantalla abierta mucho tiempo / cambio de día**: el pronóstico no se actualiza solo; si pasa
  la medianoche de la ciudad, "Hoy" sigue siendo el primer día devuelto en la consulta (FR-006)
  hasta que el usuario pulse "Actualizar" o elija una ciudad.
- **Ciudad en otra zona horaria**: "Hoy" es la fecha local de la ciudad, aunque en el dispositivo
  del usuario sea otro día; el amanecer y el atardecer se muestran en hora local de la ciudad, no
  convertidos a la del dispositivo.
- **Cambio de horario de verano dentro de la semana**: el amanecer y el atardecer de cada día se
  muestran en la hora local que rige en la ciudad ese día.
- **Convivencia con la hora de observación**: la hora de observación del clima actual sigue en la
  zona del dispositivo (FR-017 de 001); solo las horas del pronóstico van en hora de la ciudad, y
  por eso llevan su indicación. Esto vale también en el flujo por ubicación: la ciudad puede estar
  en otra zona horaria que el dispositivo.
- **UV ausente**: si el proveedor no informa el UV de un día, se muestra "-" sin nivel ni color.
- **UV en el límite entre niveles**: el nivel y el color se determinan a partir del número entero
  mostrado (por ejemplo, 2,6 se muestra como 3 y es "moderado"), de modo que número y nivel nunca
  se contradicen.
- **Datos desactualizados del clima actual**: el aviso de desactualización de 001/003 se refiere
  solo al clima actual y no atenúa el pronóstico, aunque el fondo de la escena sobre el que se
  dibuje sí se atenúe (en ese caso, el fondo atenuado es una superficie más para FR-012b y
  FR-025).
- **Varias filas desplegadas**: desplegar una fila no pliega las demás.
- **Textos largos a 320 px**: nombres de día y valores no producen scroll horizontal ni se solapan.

## Requirements *(mandatory)*

### Functional Requirements

**Obtención del pronóstico**

- **FR-001**: Para la ciudad cuyo clima actual se muestra (buscada o identificada por ubicación),
  el sistema DEBE obtener el pronóstico diario de 7 días: hoy y los 6 días siguientes.
- **FR-002**: De cada día, el sistema DEBE obtener: la condición más significativa del día según
  el proveedor, la temperatura máxima y la mínima, la probabilidad máxima de precipitación, la
  velocidad máxima del viento, la dirección dominante del viento, el índice UV máximo y las horas
  de amanecer y atardecer, tal como los informa el proveedor, sin cálculos propios sobre los datos
  meteorológicos.
- **FR-002a**: Se permiten únicamente estas derivaciones de presentación sobre los datos del
  proveedor: redondear el UV a un entero y obtener su nivel (FR-012), convertir la dirección en
  punto cardinal, clasificar la condición (FR-005) y mostrar "-" para un amanecer o atardecer que
  no ocurre ese día (sol de medianoche o noche polar), aunque el proveedor no lo omita.
- **FR-003**: El pronóstico DEBE obtenerse del mismo proveedor de clima que el clima actual, sin
  añadir proveedores ni credenciales.
- **FR-004**: El pronóstico DEBE incorporarse al contrato de la API antes de implementarse; todo
  dato que sea una magnitud DEBE indicar su unidad y el sistema de medida, y los datos no
  informados DEBEN omitirse (no enviarse vacíos).
- **FR-005**: La condición de cada día DEBE clasificarse en las mismas 8 categorías de 003
  (despejado, parcialmente nublado, nublado, niebla, llovizna, lluvia, nieve y tormenta), con el
  mismo reparto de condiciones del proveedor; una condición no reconocida se trata como no
  informada.
- **FR-006**: Los días del pronóstico DEBEN seguir el calendario de la ciudad consultada. "Hoy" es
  el primer día devuelto por la consulta, que es la fecha local de la ciudad en el momento de la
  consulta; los datos de cada día (máxima, mínima, probabilidad, viento, UV, condición)
  corresponden a ese día local de la ciudad.
- **FR-006a**: Como excepción explícita a FR-017 de la funcionalidad 001 y a su supuesto "Hora
  mostrada" ("no se muestra la hora local de la ciudad consultada"), válida solo para el
  pronóstico, las fechas del pronóstico y las horas de amanecer y atardecer DEBEN expresarse en
  la hora local de la ciudad consultada, no en la del dispositivo. El resto de fechas y horas
  (incluida la hora de observación del clima actual) siguen FR-017 de 001.
- **FR-007**: La máxima y la mínima de hoy DEBEN corresponder al día completo, incluidas las horas
  ya transcurridas.
- **FR-008**: El pronóstico NO DEBE incluir ningún dato por horas.

**Presentación**

- **FR-009**: El pronóstico DEBE mostrarse como una lista vertical debajo del clima actual, en la
  misma pantalla, con una fila por día en orden cronológico empezando por hoy.
- **FR-010**: Cada fila plegada DEBE mostrar: el día, el icono de la condición, la temperatura
  máxima y la mínima en °C y la probabilidad de precipitación en %.
- **FR-011**: Al tocar o activar una fila, DEBEN desplegarse en ella: la velocidad máxima del
  viento en km/h con su dirección dominante como punto cardinal (igual que en el clima actual),
  el índice UV máximo y las horas de amanecer y atardecer. Activarla otra vez DEBE plegarla. Cada
  fila se despliega y se pliega de forma independiente; al cargarse el pronóstico todas están
  plegadas.
- **FR-012**: El índice UV máximo DEBE mostrarse como su número entero, acompañado de su nivel de
  riesgo en texto según la escala de la OMS (bajo: 0–2; moderado: 3–5; alto: 6–7; muy alto:
  8–10; extremo: 11 o más) y del color de la OMS para ese nivel (verde, amarillo, naranja, rojo y
  violeta, respectivamente). El nivel y el color se determinan a partir del número entero
  mostrado.
- **FR-012a**: Las horas de amanecer y atardecer DEBEN mostrarse junto con una indicación visible
  (y disponible para tecnologías de asistencia) de que están en hora local de la ciudad.
- **FR-012b**: El nivel UV DEBE mostrarse como una pequeña etiqueta con superficie propia:
  - **Relleno**: el color de la OMS del nivel, tomado de la guía de la OMS "Global Solar UV Index:
    A Practical Guide" (2002) (verde, amarillo, naranja, rojo y violeta). El relleno DEBE estar a
    ±10° de matiz OKLCH del color de referencia; su luminosidad solo PUEDE ajustarse cuando haga
    falta para cumplir los contrastes de este requisito, sin salir de esa tolerancia de matiz.
    Los valores exactos de referencia y finales se fijan en el plan.
  - **Texto**: el texto del nivel dentro de la etiqueta DEBE tener al menos 4,5:1 frente al
    relleno (texto oscuro o claro según el nivel).
  - **Borde**: la etiqueta DEBE tener un borde con al menos 3:1 frente a cada superficie sobre la
    que se dibuja, para que su contorno sea perceptible aunque el relleno no contraste con ella.
  - **Superficies**: el contraste se mide contra cada superficie sobre la que se dibuje
    efectivamente la etiqueta, en tema claro y en tema oscuro; el plan las enumera. Si la sección
    del pronóstico se dibuja sobre la escena de la condición de 003, las superficies incluyen sus
    16 presentaciones, la presentación neutra y su versión atenuada, en todo punto de sus
    degradados y en cualquier fotograma de sus animaciones (como en FR-022 de 003).
  - El color nunca es el único medio de transmitir el nivel: el nivel siempre aparece en texto.
- **FR-013**: El primer día DEBE identificarse como "Hoy"; los demás, por un nombre de día que el
  usuario reconozca sin ambigüedad dentro de la semana mostrada.
- **FR-014**: La condición de cada día DEBE mostrarse con el mismo icono de 003 para su categoría
  (variante diurna, porque el pronóstico es del día completo) y su nombre DEBE estar disponible
  como texto para tecnologías de asistencia. Sin condición, se usa un icono neutro y "-".
- **FR-015**: Cuando el proveedor no informe un dato de un día, el sistema DEBE mostrar "-" en su
  lugar y seguir mostrando el resto. Un valor informado igual a cero NO es un dato ausente.
- **FR-016**: El pronóstico DEBE aparecer igual para una ciudad buscada escribiendo y para la
  ciudad identificada por ubicación (002).
- **FR-017**: Elegir otra ciudad DEBE sustituir por completo el pronóstico mostrado; mientras se
  carga, la sección DEBE mostrar una indicación de carga en su lugar y nunca el pronóstico de una
  ciudad anterior.
- **FR-017a**: El pronóstico solo se muestra mientras se muestra la ficha del clima actual de una
  ciudad (cargando, con datos o con error). Cuando la ficha del clima actual deja de mostrarse
  (por ejemplo, tras un error de la detección de ubicación de 002: permiso denegado, ubicación no
  disponible, ninguna ciudad cercana o error al identificarla), el pronóstico DEBE desaparecer
  también.
- **FR-018**: "Actualizar" DEBE volver a obtener el clima actual y el pronóstico de la misma
  ciudad. El pronóstico NO DEBE actualizarse de forma automática.
- **FR-018a**: Mientras se vuelve a obtener el pronóstico por "Actualizar" o "Reintentar", la
  sección DEBE mostrar su indicación de carga en lugar de los datos o del error anteriores (como
  FR-016 de 003); al llegar los nuevos datos, todas las filas aparecen plegadas.

**Independencia y errores**

- **FR-019**: El clima actual y el pronóstico DEBEN obtenerse y mostrarse de forma independiente:
  el fallo o la demora de uno no impide ni retrasa mostrar el otro.
- **FR-020**: Si el proveedor no está disponible, falla, no responde en 5 segundos o no devuelve
  ningún día al obtener el pronóstico, la sección del pronóstico DEBE mostrar su propio mensaje de
  error, "No se pudo cargar el pronóstico" (distinto de "Error interno"), y un botón "Reintentar",
  sin mostrar ningún dato de esa respuesta fallida; el clima actual se sigue mostrando. Una
  respuesta válida con menos de 7 días no es un fallo: se muestran los días recibidos.
- **FR-021**: El botón para reintentar del pronóstico DEBE volver a obtener solo el pronóstico de
  la misma ciudad, sin recargar la aplicación ni el clima actual.
- **FR-022**: Si falla el clima actual pero no el pronóstico, el sistema DEBE mostrar "Error
  interno" en el lugar del clima actual (comportamiento de 001/003) y el pronóstico debajo.
- **FR-022a**: Como excepción explícita a FR-022, al escenario 3 de US3 y a SC-009 de 001, a su
  supuesto "Error interno", y a FR-014 y al escenario 3 de US3 de 002: esas reglas se aplican a la búsqueda, a la
  identificación de la ciudad y al clima actual, y "datos de clima" en ellas significa el clima
  actual. El pronóstico se rige por FR-019 a FR-021 de esta funcionalidad: sus fallos muestran
  "No se pudo cargar el pronóstico" (FR-020), y sus datos pueden mostrarse aunque falle el clima
  actual (FR-022).
- **FR-023**: Los mensajes de error NO DEBEN revelar detalles técnicos ni el nombre del
  proveedor.

**Identidad visual, accesibilidad y restricciones del proyecto**

- **FR-024**: La sección del pronóstico DEBE usar el lenguaje visual de 003: tipografía, paletas,
  formas, espaciado, iconografía y temas claro y oscuro, y distinguir sus estados de carga, error
  y datos visualmente y por texto.
- **FR-025**: Todo texto e icono informativo del pronóstico DEBE cumplir WCAG 2.2 AA frente a
  cada superficie sobre la que se dibuja efectivamente, en ambos temas (las superficies se
  determinan como en FR-012b). Para la etiqueta UV, el contraste se rige por FR-012b.
- **FR-026**: Ni el color ni el icono DEBEN ser el único medio para transmitir un dato; cada fila
  DEBE ser comprensible con lector de pantalla (día, condición, máxima, mínima, probabilidad) y su
  estado plegado o desplegado DEBE anunciarse.
- **FR-027**: Todo elemento interactivo del pronóstico (filas y botón para reintentar) DEBE ser
  operable con teclado, con foco visible sobre cualquier fondo, y tener un objetivo táctil de al
  menos 44 × 44 px.
- **FR-028**: La pantalla con el pronóstico, plegado o desplegado, DEBE ser usable a 320 px sin
  scroll horizontal.
- **FR-029**: Con la preferencia de reducir movimiento, desplegar y plegar filas NO DEBE usar
  animaciones ni transiciones de desplazamiento.
- **FR-030**: Todo texto visible nuevo (nombres de día, "Hoy", etiquetas, unidades, nombres de
  los niveles UV, indicación de hora local de la ciudad, mensajes de error, botón para reintentar
  y textos alternativos) DEBE provenir del catálogo de mensajes.
- **FR-031**: No se incorporan recursos visuales nuevos cargados desde servicios de terceros en el
  navegador; los iconos de condición son los de 003.

**Privacidad y observabilidad**

- **FR-032**: El pronóstico se pide para la ciudad, nunca para la ubicación del usuario; la
  ubicación (002) NO DEBE enviarse al pedir el pronóstico ni aparecer en registros, métricas ni
  respuestas de error del pronóstico. Esta regla DEBE verificarse con pruebas automatizadas.
- **FR-033**: El sistema NO DEBE guardar ninguna información del usuario por esta funcionalidad
  (ni ciudades consultadas ni filas desplegadas).
- **FR-034**: El sistema DEBE registrar cada petición de pronóstico (selección, "Actualizar" y
  reintento se registran igual) con su resultado (éxito, error del proveedor o tiempo agotado),
  su duración y las coordenadas de la ciudad consultada, sin ningún dato que identifique al
  usuario.
- **FR-035**: El sistema DEBE medir las peticiones de pronóstico (número, latencia y tasa de
  error) por separado de las del clima actual.

### Key Entities

- **Pronóstico diario**: conjunto ordenado de hasta 7 días para una ciudad, empezando por hoy,
  con el sistema de medida en que se expresan sus datos.
- **Día del pronóstico**: fecha del día en el calendario de la ciudad y, como datos opcionales,
  su condición (una de las 8 categorías de 003), temperatura máxima y mínima (°C), probabilidad
  máxima de precipitación (%), velocidad máxima del viento (km/h), dirección dominante del viento
  (grados, mostrada como punto cardinal), índice UV máximo (adimensional) y horas de amanecer y
  atardecer en hora local de la ciudad.
- **Nivel de riesgo UV**: clasificación del índice UV entero según la escala de la OMS en cinco
  niveles (bajo, moderado, alto, muy alto, extremo), cada uno con su nombre en el catálogo de
  mensajes y su color.
- **Ciudad** (de 001) y **clima actual** (de 001 y 003): no cambian; el pronóstico se asocia a la
  misma ciudad que el clima actual.

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: En el 95 % de las selecciones de ciudad, el pronóstico completo aparece en menos de
  3 segundos en una conexión móvil típica.
- **SC-002**: El 100 % de los pronósticos mostrados tiene la fila de hoy primero y los días en
  orden cronológico, sin repetidos ni huecos.
- **SC-003**: En una prueba con usuarios, al menos el 90 % responde correctamente qué día de la
  semana mostrada tendrá la máxima más alta y si lloverá mañana, en 10 segundos o menos.
- **SC-004**: En el 100 % de los fallos del pronóstico, el clima actual sigue visible y completo,
  y la sección del pronóstico muestra su mensaje de error y el botón para reintentar.
- **SC-005**: El 100 % de los datos del pronóstico no informados por el proveedor se muestra como
  "-"; nunca como cero, vacío o un valor estimado.
- **SC-006**: Una auditoría automática de accesibilidad no encuentra infracciones de nivel A ni AA
  en la sección del pronóstico (cargando, con datos plegados y desplegados, y con error), en tema
  claro ni en tema oscuro.
- **SC-007**: La pantalla con el pronóstico, en cualquier estado, no produce scroll horizontal a
  320 px y todos sus objetivos táctiles miden al menos 44 × 44 px.
- **SC-008**: Todas las pruebas de aceptación de las funcionalidades 001, 002 y 003 siguen
  pasando sin cambios en lo que afirman, salvo estas excepciones declaradas: "Actualizar" ahora
  también refresca el pronóstico (FR-018); el pronóstico puede mostrarse cuando falla el clima
  actual, y sus fallos muestran "No se pudo cargar el pronóstico" en lugar de "Error interno"
  (FR-022a, que exceptúa FR-022, el escenario 3 de US3 y SC-009 de 001, su supuesto "Error
  interno", y FR-014 y el escenario 3 de US3 de 002). Se permite acotar sus selectores (por
  ejemplo, para no confundir la lista del pronóstico con la de resultados) y ampliar el backend simulado, pero no cambiar lo que se
  afirma.
- **SC-009**: El 100 % de los valores UV informados se muestra con su número entero, su nivel en
  texto y su etiqueta de color, con el nivel correcto en los límites de la escala (2/3, 5/6, 7/8,
  10/11); y las 5 etiquetas cumplen FR-012b (matiz a ±10° OKLCH de la referencia de la OMS, texto
  a 4,5:1 sobre el relleno y borde a 3:1 sobre cada superficie enumerada en el plan), en tema
  claro y en tema oscuro, verificado con pruebas automatizadas.
- **SC-010**: Para una ciudad cuya fecha local difiere de la del dispositivo, el 100 % de los
  pronósticos muestra "Hoy" con la fecha local de la ciudad y el amanecer y el atardecer en hora
  local de la ciudad, con su indicación.
- **SC-011**: Ninguna petición, registro, métrica ni respuesta de error del pronóstico contiene la
  ubicación del usuario, verificado con pruebas automatizadas.
- **SC-012**: En el 100 % de los casos en que la ficha del clima actual deja de mostrarse (FR-017a),
  el pronóstico tampoco se muestra.

## Assumptions

- **Proveedor**: Open-Meteo, el proveedor de clima actual, ofrece el pronóstico diario con todos
  los datos de FR-002 en una consulta por ciudad, sin credenciales. GeoNames (002) solo se sigue
  usando para identificar la ciudad por ubicación; el pronóstico se pide con las coordenadas de la
  ciudad ya identificada.
- **Consulta separada**: para que los errores sean independientes (FR-019), el pronóstico se
  obtiene en una petición propia, distinta de la del clima actual; ambas se lanzan a la vez al
  elegir una ciudad. El diseño concreto se decide en el plan.
- **Tiempo de espera**: 5 segundos, igual que el resto de operaciones (001).
- **Condición diaria**: es la condición más significativa del día según el proveedor (la más
  severa que informa, no la más frecuente, que exigiría datos por horas), con
  el mismo código y la misma clasificación que la condición actual de 003; se muestra con la
  variante diurna del icono, porque un día completo no tiene día/noche.
- **Probabilidad de precipitación**: es la máxima del día que informa el proveedor (no se muestra
  la cantidad de precipitación prevista).
- **Viento**: velocidad sostenida máxima del día (sin ráfagas), como en 001; dirección dominante
  convertida a punto cardinal con la misma rosa que el clima actual.
- **UV**: el valor numérico informado por el proveedor se redondea al entero más cercano (las
  mitades, hacia arriba); el nivel y el color se derivan de ese entero. Los nombres de los niveles
  salen del catálogo de mensajes; los colores exactos (ajustados para el contraste según FR-012b)
  se fijan en el plan junto a las paletas de 003, en su fuente única de colores.
- **Zona horaria**: el proveedor informa los días y las horas de amanecer y atardecer en la hora
  local de la ciudad cuando se le pide. La zona horaria del dispositivo nunca se usa como atajo
  para el pronóstico, tampoco en el flujo por ubicación: la ciudad identificada puede estar a
  hasta 300 km (002), al otro lado de una frontera de zona horaria, y el dispositivo puede tener
  otra zona configurada.
- **Nombres de día**: "Hoy" para el primero; para los demás, el nombre del día de la semana con su
  número de día del mes, de modo que no haya ambigüedad. El formato concreto se decide en el plan
  dentro del catálogo de mensajes.
- **Presentación concreta**: la disposición, el fondo de la sección y los colores se deciden en el
  plan, reutilizando las paletas, la tipografía y los iconos de 003; esta especificación fija qué
  debe comunicar y qué restricciones cumplir.
- **Sin caché ni persistencia**: como el resto del sistema, cada petición consulta al proveedor.
- **Idioma**: español, desde el catálogo de mensajes existente.

## Out of Scope

- Cualquier dato o detalle por horas (temperatura hora a hora, gráficos horarios).
- Más de 7 días de pronóstico o selección del número de días.
- Cantidad de precipitación prevista (mm), ráfagas, humedad, presión o visibilidad diarias.
- Proveedores de datos nuevos o pronósticos combinados de varios modelos.
- Alertas meteorológicas, notificaciones o actualización automática.
- Pronóstico de varias ciudades a la vez, favoritos o recordar la ciudad.
- Pantalla o ruta separada para el pronóstico.
- Unidades configurables (sigue rigiendo el sistema métrico global).
