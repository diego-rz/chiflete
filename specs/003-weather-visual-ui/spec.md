# Feature Specification: Interfaz visual que refleja el tiempo

**Feature Branch**: `003-weather-visual-ui`

**Created**: 2026-11-30

**Status**: Ready for planning

**Input**: User description: "Interfaz visual que refleja el tiempo. Rediseñar la interfaz de
Chiflete para que sea moderna, atractiva e intuitiva: el usuario entiende cómo está el tiempo en
una ciudad de un vistazo, antes de leer ningún número. Al mostrar el clima actual, la pantalla se
adapta a la condición meteorológica con un icono, un color o degradado de fondo y una
ilustración, distinguiendo día y noche. La condición y el día/noche deben venir del mismo
proveedor y la misma consulta que el clima actual. El rediseño abarca todas las pantallas y
estados actuales con un lenguaje visual coherente. Fuera de alcance: pronóstico, favoritos,
unidades configurables y cualquier dato meteorológico nuevo aparte de la condición y el
día/noche."

## Clarifications

### Session 2026-11-30

- Q: ¿Las ilustraciones son estáticas o animadas? → A: Con una animación ambiental sutil (nubes
  que se desplazan, lluvia que cae), estáticas si el usuario prefiere reducir el movimiento
  (FR-013, FR-023).
- Q: ¿Fuera de la ficha del clima hay tema claro y oscuro o uno único? → A: Tema claro y oscuro,
  según la preferencia del sistema (FR-018). La presentación de la condición no depende del tema.

## User Scenarios & Testing *(mandatory)*

### User Story 1 - Entender el tiempo de un vistazo (Priority: P1)

Una persona busca una ciudad (o usa su ubicación) y, en cuanto aparece el clima, entiende qué
tiempo hace sin leer ningún número: la pantalla le muestra un icono y un nombre de la condición
("Despejado", "Lluvia"…), un fondo con el color propio de esa condición y una ilustración que la
acompaña. Si en esa ciudad es de noche, la presentación es nocturna aunque en el dispositivo del
usuario sea de día.

**Why this priority**: es el valor central de la funcionalidad; sin la condición y el día/noche
el resto es solo un cambio estético.

**Independent Test**: se prueba de extremo a extremo con un proveedor simulado que informa, para
la misma ciudad, cada una de las condiciones de día y de noche, comprobando en cada caso el
icono, el nombre de la condición, el fondo y la ilustración mostrados.

**Acceptance Scenarios**:

1. **Given** el usuario eligió una ciudad donde está despejado y es de día, **When** se muestra
   su clima, **Then** ve el icono, el nombre "Despejado", el fondo y la ilustración de
   "despejado de día", además de los siete datos de la funcionalidad 001.
2. **Given** el usuario eligió una ciudad donde está despejado y es de noche, **When** se muestra
   su clima, **Then** ve la variante nocturna del icono, el fondo y la ilustración, distinta de la
   diurna.
3. **Given** el proveedor informa cualquiera de sus condiciones posibles, **When** se muestra el
   clima, **Then** la condición se presenta como exactamente una de las categorías de FR-003, con
   su variante de día o de noche.
4. **Given** el clima de una ciudad en pantalla, **When** el usuario elige otra ciudad con una
   condición distinta, **Then** la presentación cambia a la de la nueva ciudad; durante la carga
   no se ve la condición de la ciudad anterior.
5. **Given** el clima obtenido por ubicación (funcionalidad 002), **When** se muestra, **Then**
   tiene la misma presentación visual que el de una ciudad buscada escribiendo.
6. **Given** el clima en pantalla, **When** el usuario pulsa "Actualizar" y la condición cambió,
   **Then** la presentación refleja la condición nueva.

---

### User Story 2 - Una aplicación coherente y agradable en todas sus pantallas (Priority: P2)

La persona usa todas las partes de la aplicación (buscar, recorrer resultados, cargar más, usar
su ubicación, ver errores y avisos) y todas comparten el mismo lenguaje visual: tipografía,
colores, formas, espaciado e iconografía. Siempre sabe qué está pasando: cuándo algo está
cargando, cuándo no hay resultados y cuándo algo falló.

**Why this priority**: una ficha de clima vistosa dentro de una aplicación que sigue viéndose
como antes resultaría incoherente; pero la aplicación ya funciona sin esto.

**Independent Test**: se recorren todos los estados de la aplicación (inicial, buscando, con
resultados, sin resultados, cargando más, detectando ubicación, cada mensaje de ubicación,
cargando clima, clima mostrado, datos desactualizados, error interno) y se comprueba que cada uno
tiene su presentación definida y que todas siguen el mismo lenguaje visual.

**Acceptance Scenarios**:

1. **Given** la pantalla inicial, **When** el usuario la abre, **Then** ve una presentación
   neutra (sin sugerir ningún tiempo concreto) con el cuadro de búsqueda y "Usar mi ubicación"
   como acciones principales.
2. **Given** se está buscando, cargando más resultados, detectando la ubicación o cargando el
   clima, **When** el usuario mira la pantalla, **Then** ve una indicación visual de carga en el
   lugar donde aparecerá el resultado.
3. **Given** una búsqueda sin resultados, **When** se muestra, **Then** el estado vacío se
   distingue claramente de una carga en curso y de un error.
4. **Given** se produce "Error interno" o un mensaje de ubicación (permiso denegado, ubicación no
   disponible, ninguna ciudad cercana), **When** se muestra, **Then** se distingue visualmente
   como error o aviso, con icono y texto, y la acción para continuar (reintentar o buscar
   escribiendo) queda a la vista.
5. **Given** el sistema del usuario tiene preferencia por el modo oscuro (o por el claro),
   **When** abre la aplicación, **Then** las pantallas neutras usan el tema oscuro (o el claro)
   sin que el usuario haga nada.
6. **Given** cualquier pantalla a 320 px de ancho, **When** el usuario la recorre, **Then** todo
   es usable, sin scroll horizontal y con objetivos táctiles de al menos 44 × 44 px.

---

### User Story 3 - Accesible para todas las personas (Priority: P3)

Una persona con baja visión, daltonismo, que usa lector de pantalla o que tiene activada la
reducción de movimiento obtiene la misma información que el resto: la condición se anuncia como
texto, los textos se leen sobre cualquier fondo y nada se mueve si pidió que no se mueva.

**Why this priority**: es un requisito de calidad de un proyecto público; se apoya en que exista
la presentación de US1 y US2.

**Independent Test**: se recorre cada combinación de condición y día/noche midiendo el contraste
de todos los textos sobre su fondo, se navega con teclado y lector de pantalla, y se repite con
la preferencia de reducir movimiento activada.

**Acceptance Scenarios**:

1. **Given** el clima en pantalla, **When** se lee con un lector de pantalla, **Then** se anuncia
   el nombre de la condición; las ilustraciones puramente decorativas no se anuncian.
2. **Given** cualquier combinación de condición y día/noche, **When** se mide el contraste de
   cada texto e icono informativo sobre su fondo, **Then** cumple WCAG 2.2 AA.
3. **Given** el usuario tiene activada la preferencia de reducir movimiento, **When** cambia la
   condición mostrada o aparece un elemento, **Then** no hay animaciones ni transiciones de
   desplazamiento.
4. **Given** el usuario navega solo con teclado, **When** recorre la aplicación, **Then** todo
   elemento interactivo recibe el foco en un orden lógico y el foco es visible sobre cualquier
   fondo.

---

### Edge Cases

- **Condición no informada**: si el proveedor no informa la condición, se muestra la
  presentación neutra (sin icono de condición ni ilustración que sugieran un tiempo) y el nombre
  de la condición como "-", igual que cualquier otro dato ausente.
- **Día/noche no informado**: si se conoce la condición pero no si es de día o de noche, se usa
  la variante diurna de la condición.
- **Condición desconocida**: si el proveedor informa un valor de condición que el sistema no
  reconoce, se trata como condición no informada.
- **Datos desactualizados**: si la observación tiene más de 2 horas, además del aviso actual de
  la funcionalidad 001, la presentación de la condición se atenúa visiblemente de modo que no se
  confunda con una observación actual.
- **Error al cargar el clima**: se muestra la presentación neutra con "Error interno", nunca la
  condición de una ciudad anterior.
- **Cambio de ciudad durante la carga**: si el usuario elige otra ciudad mientras se carga el
  clima, solo se muestra la presentación de la última elegida.
- **Puesta o salida del sol**: la variante de día o de noche corresponde al instante de la
  observación en la ciudad mostrada; no cambia sola con el reloj del dispositivo, solo al
  actualizar.
- **Nombres de ciudad largos**: un nombre o región larga se ajusta en varias líneas sin tapar la
  ilustración ni los datos y sin scroll horizontal.
- **Cambio de tema con la aplicación abierta**: si el usuario cambia la preferencia de tema del
  sistema, las pantallas neutras pasan al nuevo tema sin recargar; la presentación de la
  condición no cambia.
- **Recursos visuales que no cargan**: si una ilustración no se puede cargar, los datos, el icono
  y el nombre de la condición siguen visibles y legibles.

## Requirements *(mandatory)*

### Functional Requirements

**Condición y día/noche**

- **FR-001**: El sistema DEBE obtener, junto con el clima actual, la condición meteorológica y si
  en la ciudad es de día o de noche en el instante de la observación, del mismo proveedor y en la
  misma consulta que el resto de los datos del clima actual.
- **FR-002**: La condición y el día/noche DEBEN incorporarse al contrato de la API antes de
  implementarse, como el resto de los datos del clima actual, y omitirse (no enviarse vacíos)
  cuando el proveedor no los informa.
- **FR-003**: El sistema DEBE clasificar toda condición informada por el proveedor en exactamente
  una de estas categorías: despejado, parcialmente nublado, nublado, niebla, llovizna, lluvia,
  nieve y tormenta.
- **FR-004**: Una condición del proveedor no reconocida DEBE tratarse como condición no
  informada.

**Presentación del clima**

- **FR-005**: Al mostrar el clima actual, el sistema DEBE presentar para la categoría de la
  condición y su variante de día o de noche: un icono, el nombre de la condición como texto, un
  color o degradado de fondo y una ilustración, cada uno distinto entre categorías y entre día y
  noche de la misma categoría.
- **FR-006**: La presentación de la condición DEBE ocupar la pantalla de la ficha del clima
  actual (no solo un elemento aislado), de modo que la condición se perciba antes que los datos
  numéricos.
- **FR-007**: El sistema DEBE seguir mostrando los siete datos de la funcionalidad 001 con sus
  unidades métricas, "-" para los ausentes, la hora de observación, el aviso de datos
  desactualizados, la distancia de la funcionalidad 002 cuando corresponda y "Actualizar".
- **FR-008**: Si la condición no está informada o no se reconoce, el sistema DEBE usar una
  presentación neutra que no sugiera ningún tiempo concreto y mostrar "-" como nombre de la
  condición.
- **FR-009**: Si se conoce la condición pero no el día/noche, el sistema DEBE usar la variante
  diurna.
- **FR-010**: Con datos desactualizados, la presentación de la condición DEBE atenuarse de forma
  visible, además del aviso de la funcionalidad 001.
- **FR-011**: Mientras se carga el clima de una ciudad o si falla su carga, el sistema DEBE usar
  la presentación neutra; nunca la condición de una ciudad mostrada antes.
- **FR-012**: La pantalla inicial, antes de elegir una ciudad, DEBE usar la presentación neutra.
- **FR-013**: Las ilustraciones DEBEN tener una animación ambiental sutil propia de la condición
  (por ejemplo, nubes que se desplazan o lluvia que cae), en bucle, sin destellos de más de 3 por
  segundo y sin desplazar el contenido. Con la preferencia de reducir movimiento (FR-023) se
  muestran estáticas, en un fotograma representativo de la condición.

**Lenguaje visual común**

- **FR-014**: Todas las pantallas y estados actuales (búsqueda, lista de resultados, "Ver más
  resultados", "Usar mi ubicación" y sus mensajes, ficha del clima, aviso de desactualización,
  "Error interno" y atribución de fuentes) DEBEN rediseñarse con un mismo lenguaje visual:
  tipografía, paleta, formas, espaciado e iconografía comunes.
- **FR-015**: Los estados de carga, vacío, aviso y error DEBEN distinguirse entre sí visualmente
  y por texto.
- **FR-016**: Los estados de carga DEBEN mostrarse en el lugar donde aparecerá el resultado.
- **FR-017**: El comportamiento funcional de las funcionalidades 001 y 002 (qué se busca, cuándo,
  qué se muestra y en qué orden) NO DEBE cambiar; esta funcionalidad cambia solo su presentación
  y añade la condición y el día/noche.
- **FR-018**: Fuera de la presentación de la condición (pantalla inicial, búsqueda, resultados,
  mensajes, errores y presentación neutra), la aplicación DEBE ofrecer un tema claro y uno
  oscuro, y aplicar automáticamente el que corresponda a la preferencia del sistema del usuario.
  La presentación de cada condición no depende del tema: su variante la fija el día/noche de la
  ciudad.
- **FR-019**: La atribución de las fuentes de datos (Open-Meteo y GeoNames) DEBE seguir visible y
  legible sobre cualquier fondo.

**Accesibilidad y restricciones del proyecto**

- **FR-020**: El nombre de la condición DEBE estar disponible como texto para tecnologías de
  asistencia; el color, el icono o la ilustración nunca son el único medio para transmitir la
  condición ni ningún otro dato.
- **FR-021**: Las ilustraciones decorativas DEBEN ocultarse a las tecnologías de asistencia; los
  iconos informativos DEBEN tener texto alternativo.
- **FR-022**: Todo texto e icono informativo DEBE cumplir el contraste WCAG 2.2 AA sobre cada
  fondo posible, incluidas todas las combinaciones de condición y día/noche, su versión atenuada,
  y la presentación neutra y las demás pantallas en tema claro y en tema oscuro, en cualquier
  fotograma de las animaciones.
- **FR-023**: Si el usuario indicó en su sistema que prefiere reducir el movimiento, el sistema
  NO DEBE reproducir animaciones ni transiciones de desplazamiento.
- **FR-024**: Todo elemento interactivo DEBE tener un foco visible sobre cualquier fondo.
- **FR-025**: Toda pantalla DEBE ser usable a 320 px sin scroll horizontal y con objetivos
  táctiles de al menos 44 × 44 px.
- **FR-026**: Todo texto visible, incluidos los nombres de condición y los textos alternativos,
  DEBE provenir del catálogo de mensajes.
- **FR-027**: Las ilustraciones, iconos y tipografías incorporados DEBEN ser propios del proyecto
  o tener una licencia que permita su uso en un proyecto público, registrada en el repositorio.
- **FR-028**: Los recursos visuales NO DEBEN cargarse desde servicios de terceros en el navegador
  del usuario, para no exponer su IP ni su actividad a otros servicios.

### Key Entities

- **Condición meteorológica**: categoría del tiempo observado en una ciudad (despejado,
  parcialmente nublado, nublado, niebla, llovizna, lluvia, nieve, tormenta), derivada de la
  condición que informa el proveedor. Opcional: puede no estar informada.
- **Día/noche**: si en la ciudad es de día o de noche en el instante de la observación. Opcional.
- **Presentación de la condición**: conjunto de icono, nombre, fondo e ilustración asociado a una
  categoría y su variante de día o de noche; existe además una presentación neutra.
- **Clima actual** (de la funcionalidad 001): se amplía con la condición y el día/noche.

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: En una prueba con usuarios, al menos el 90 % identifica correctamente la condición
  (de entre las 8 categorías) y si es de día o de noche mirando la pantalla durante 3 segundos o
  menos.
- **SC-002**: El 100 % de las combinaciones de categoría y día/noche (16) más la presentación
  neutra tienen icono, nombre, fondo e ilustración definidos y distintos entre sí.
- **SC-003**: El 100 % de los textos e iconos informativos cumplen el contraste WCAG 2.2 AA en
  todas las presentaciones posibles, incluida su versión atenuada, y en ambos temas.
- **SC-004**: Una auditoría automática de accesibilidad no encuentra infracciones de nivel A ni
  AA en ninguno de los estados de la aplicación, en tema claro ni en tema oscuro.
- **SC-005**: En una conexión móvil típica, el clima con su presentación visual completa aparece
  en 3 segundos o menos desde que el usuario elige una ciudad, en al menos el 95 % de los casos.
- **SC-006**: Ninguna pantalla, en ningún estado, produce scroll horizontal a 320 px, y todos los
  objetivos táctiles miden al menos 44 × 44 px.
- **SC-007**: Todas las pruebas de aceptación de las funcionalidades 001 y 002 siguen pasando sin
  cambios en el comportamiento que verifican.

## Assumptions

- La condición se agrupa en las 8 categorías de FR-003: chubascos se consideran lluvia, lluvia
  y llovizna helada se consideran lluvia y llovizna respectivamente, y tormentas con granizo se
  consideran tormenta. El reparto exacto de cada código del proveedor se define en el plan.
- El día/noche lo determina el proveedor para la ubicación de la ciudad, no la hora del
  dispositivo del usuario.
- El proveedor actual de clima (Open-Meteo) ofrece la condición y el día/noche en la misma
  consulta del clima actual, por lo que no se añaden llamadas, proveedores ni credenciales.
- No se recoge ni se guarda ningún dato nuevo del usuario: la presentación depende solo de los
  datos del clima de la ciudad.
- La presentación cambia solo cuando cambian los datos mostrados (al elegir otra ciudad o al
  pulsar "Actualizar"); no hay actualización automática.
- La identidad visual (paleta, tipografía, estilo de ilustración) se decide en el plan; esta
  especificación fija qué debe comunicar y qué restricciones debe cumplir.
- El idioma de la interfaz sigue siendo el español, desde el catálogo de mensajes existente.
