# Feature Specification: Endurecimiento del servicio

**Feature Branch**: `005-security-hardening`

**Created**: 2026-12-12

**Status**: Draft

**Input**: User description: "Endurecer el servicio antes de publicarlo: uso acotado de los
proveedores, entradas acotadas y validadas, respuestas de error coherentes, protecciones del
navegador, información operativa separada y artefactos de construcción reproducibles."

## Contexto

Chiflete es público y anónimo, y depende de proveedores con cupos gratuitos que comparten todos sus
usuarios. Esta funcionalidad fija las garantías que el servicio ofrece cuando la demanda es alta o
las peticiones no son las previstas. Para quien usa la aplicación solo cambian tres cosas: hay un
mensaje nuevo cuando el servicio está saturado, la búsqueda espera una pausa breve al escribir y el
clima y el pronóstico pueden haberse obtenido hasta 5 minutos antes.

Términos:

- **Proveedor**: servicio externo de datos (Open-Meteo, GeoNames). Todas las llamadas a Open-Meteo
  cuentan como un solo proveedor, sea cual sea la operación.
- **Consumo**: lo que una llamada descuenta del cupo del proveedor, en la unidad del proveedor. En
  Open-Meteo, 1 por llamada. En GeoNames, los créditos que su documentación asigna a la operación
  usada (3 por identificación de la localidad más cercana).
- **Tope**: consumo máximo que el servicio se permite por proveedor en un período, inferior al cupo
  del proveedor.
- **Servicio saturado**: no se puede atender una petición válida porque se alcanzó un tope o porque
  el proveedor informó que su cupo está agotado.
- **Respuesta guardada**: clima actual o pronóstico de una ciudad, obtenido del proveedor y conservado
  en la memoria del backend para atender otras peticiones de la misma ciudad.
- **Vigente**: se dice de una respuesta guardada que se puede servir (FR-061 y FR-066). No se refiere a
  la antigüedad de la observación, que sigue las reglas de 001.

## Clarifications

### Session 2026-12-12

- Q: ¿Puede el servicio guardar unos minutos el clima y el pronóstico de una ciudad para no volver a
  pedirlos al proveedor? → A: Sí, unos 5 minutos, por ciudad y en memoria; nunca el texto buscado ni la
  ubicación del usuario. Se acepta que "Actualizar" devuelva datos de hasta 5 minutos y que se revise
  el ADR 0001.
- Q: ¿Dónde se limita cuántas peticiones puede hacer un mismo cliente? → A: En el borde, como condición
  obligatoria antes de publicar. La aplicación no maneja direcciones IP.
- Q: ¿Qué ve la persona cuando el servicio está saturado? → A: Un mensaje propio, "El servicio está
  saturado. Inténtalo de nuevo más tarde.", con las mismas formas de reintentar.

## User Scenarios & Testing *(mandatory)*

### User Story 1 - El servicio respeta los cupos y explica cuándo está saturado (Priority: P1)

Una persona usa Chiflete en un momento de mucha demanda. El servicio nunca consume más de lo que
sus proveedores permiten, de modo que sigue disponible a largo plazo; si en ese momento no puede
atenderla, se lo dice con claridad y la invita a intentarlo más tarde.

**Why this priority**: todas las funcionalidades dependen de cupos gratuitos, compartidos y no
ampliables. Es condición para publicar el servicio.

**Independent Test**: con proveedores simulados y topes pequeños configurados, se envían más
peticiones válidas de ciudades distintas que el tope y se comprueba cuántas llamadas recibe cada proveedor, la respuesta
de las sobrantes, el mensaje en pantalla y que el servicio se recupera al pasar el período.

**Acceptance Scenarios**:

1. **Dado** un proveedor cuyo tope ya se alcanzó, **Cuando** llega una petición válida que lo
   necesita, **Entonces** el proveedor no recibe ninguna llamada y la respuesta indica que el
   servicio está saturado.
2. **Dado** el tope alcanzado, **Cuando** pasa el período correspondiente, **Entonces** las
   peticiones vuelven a atenderse sin intervención manual.
3. **Dado** que GeoNames informó que su cupo está agotado, **Cuando** alguien usa "Usar mi
   ubicación" durante la pausa de FR-005, **Entonces** GeoNames no recibe llamadas y la búsqueda
   por texto, el clima y el pronóstico siguen funcionando.
4. **Dado** el servicio saturado, **Cuando** una persona busca una ciudad, **Entonces** ve "El
   servicio está saturado. Inténtalo de nuevo más tarde." en el lugar de los resultados.
5. **Dado** el servicio saturado y una ciudad sin respuestas guardadas vigentes, **Cuando** una persona la
   elige, **Entonces** el clima actual y el pronóstico muestran cada uno el mensaje de saturación, con "Actualizar" y "Reintentar".
6. **Dada** una lista de resultados en pantalla, **Cuando** "Ver más resultados" encuentra el
   servicio saturado, **Entonces** se conservan los resultados, aparece debajo el mensaje de
   saturación y el botón sigue disponible.
7. **Dada** una persona que escribe un nombre de corrido, **Cuando** deja de escribir durante 300 ms,
   **Entonces** se hace una sola búsqueda, con el texto final.

---

### User Story 2 - Las peticiones con contenido están acotadas (Priority: P1)

La operación que recibe la ubicación acepta solo el contenido que necesita: un mensaje pequeño y en
el formato del contrato. Lo demás se rechaza pronto y con poco gasto de recursos.

**Why this priority**: es la única operación que recibe contenido, y acotarlo es condición para
publicar el servicio.

**Independent Test**: se envían a la operación contenidos por debajo y por encima del límite, con y
sin tamaño declarado y con distintos formatos, y se comprueba la respuesta y que los rechazados no
producen llamadas a proveedores.

**Acceptance Scenarios**:

1. **Dada** una ubicación válida en el formato del contrato, **Cuando** se envía, **Entonces** la
   operación responde igual que antes de esta funcionalidad.
2. **Dado** un contenido de más de 1024 bytes con tamaño declarado, **Cuando** se envía,
   **Entonces** se rechaza con 413 sin leerlo.
3. **Dado** un contenido de más de 1024 bytes sin tamaño declarado, **Cuando** se envía,
   **Entonces** la lectura se detiene al superar el límite y se rechaza con 413.
4. **Dado** un contenido cuyo formato declarado no es JSON, o que no declara formato, **Cuando** se
   envía, **Entonces** se rechaza con 415.

---

### User Story 3 - Las peticiones no previstas reciben una respuesta coherente (Priority: P2)

Quien integra u opera el servicio recibe, ante una petición incorrecta, una respuesta de error del
cliente conforme al contrato; los errores internos quedan reservados para fallos reales.

**Why this priority**: hace predecible el contrato y fiables las señales de operación.

**Independent Test**: se recorre una tabla de peticiones incorrectas (valores, métodos, rutas y
formatos) contra cada componente y se comprueban el estado, el cuerpo, la ausencia de llamadas a
proveedores y el nivel del registro.

**Acceptance Scenarios**:

1. **Dada** una consulta de clima o pronóstico con una coordenada ausente, vacía o que no es un
   número decimal, **Cuando** se envía, **Entonces** responde 400 `INVALID_REQUEST` y ningún
   proveedor recibe llamadas.
2. **Dada** una búsqueda con una posición de inicio fuera de 0 a 99, sea cual sea su
   magnitud, **Cuando** se envía, **Entonces** responde 400 `INVALID_REQUEST` y ningún
   proveedor recibe llamadas.
3. **Dado** un contenido JSON válido que no es un objeto con latitud y longitud numéricas,
   **Cuando** se envía a la operación de ubicación, **Entonces** responde 400 `INVALID_REQUEST`.
4. **Dada** una ruta que no existe o un método no admitido, **Cuando** se pide a cualquiera de los
   dos componentes, **Entonces** responde 404 o 405, respectivamente, sin detalles internos.
5. **Dado** un parámetro de consulta con codificación no válida, **Cuando** se envía a una operación de la
   API de cualquiera de los dos componentes, **Entonces** responde 400 `INVALID_REQUEST` y ningún proveedor recibe llamadas.
6. **Dada** cualquiera de las peticiones anteriores, **Cuando** se rechaza, **Entonces** no se
   registra como error interno ni se registra su contenido.

---

### User Story 4 - El navegador aplica protecciones a la página (Priority: P2)

Una persona usa Chiflete con la garantía de que su navegador solo carga recursos del propio
servicio, de que la página no se muestra dentro de otros sitios y de que solo Chiflete puede pedir
su ubicación desde ella.

**Why this priority**: añade una capa de protección a todas las pantallas sin cambiar su uso.

**Independent Test**: se inspeccionan las respuestas de la página, los recursos estáticos y la API, y
se recorre la aplicación completa en un navegador comprobando que no hay avisos de política
incumplida.

**Acceptance Scenarios**:

1. **Dada** la aplicación publicada, **Cuando** otro sitio intenta mostrarla en un marco,
   **Entonces** el navegador no la muestra.
2. **Dada** la aplicación, **Cuando** se recorren la búsqueda, la ubicación, el clima y el
   pronóstico, en tema claro y oscuro, **Entonces** todo funciona igual que antes y el navegador no
   informa incumplimientos de la política.
3. **Dada** cualquier respuesta del componente público, incluidas las de error, **Cuando** se
   inspecciona, **Entonces** lleva las protecciones y ninguna cabecera cuyo fin sea identificar el
   producto o su versión.

---

### User Story 5 - La información operativa está separada de la API (Priority: P2)

Quien opera el servicio consulta la salud y las métricas por un acceso interno propio, distinto del
que atiende la API.

**Why this priority**: permite publicar o enrutar la API sin incluir la información operativa.

**Independent Test**: con el backend en marcha se comprueba que el acceso de la API no sirve salud
ni métricas, y que el acceso de operación sí.

**Acceptance Scenarios**:

1. **Dado** el backend en marcha, **Cuando** se piden la salud o las métricas por el acceso de la
   API, **Entonces** responde 404.
2. **Dado** el backend en marcha, **Cuando** se piden por el acceso de operación, **Entonces** se
   obtienen con el mismo contenido que antes.
3. **Dado** el entorno local, **Cuando** se levanta, **Entonces** la comprobación de salud del
   backend funciona y el acceso de operación no se publica fuera de la red interna.

---

### User Story 6 - La construcción es reproducible y las dependencias se mantienen al día (Priority: P3)

Quien mantiene el proyecto sabe exactamente con qué se construye cada imagen, recibe propuestas de
actualización con un margen prudente y ofrece una política de seguridad con enlaces que funcionan.

**Why this priority**: reduce el riesgo a largo plazo; no afecta al uso inmediato.

**Independent Test**: se revisan de forma automática los archivos de construcción y de
actualización, se construyen las imágenes y se inspecciona su contenido.

**Acceptance Scenarios**:

1. **Dados** los archivos de construcción, **Cuando** se revisan, **Entonces** toda imagen base está
   identificada por su contenido exacto.
2. **Dada** la imagen final del frontend, **Cuando** se inspecciona, **Entonces** no contiene gestores
   de paquetes de Node y la aplicación arranca y responde.
3. **Dada** una descarga de la herramienta de construcción que no coincide con la suma de
   comprobación registrada, **Cuando** se construye, **Entonces** la construcción se detiene.
4. **Dada** una versión nueva de una dependencia que no corrige una vulnerabilidad, **Cuando** tiene
   menos de 7 días, **Entonces** no se propone todavía.

---

### User Story 7 - El entorno local aplica límites y comprueba la salud (Priority: P3)

Quien desarrolla levanta el proyecto con un solo comando en contenedores con recursos y privilegios
acotados, y sabe si cada componente está listo.

**Why this priority**: acerca el entorno local a las condiciones de publicación; es una mejora de
desarrollo.

**Independent Test**: se levanta el entorno local, se recorre la aplicación y se inspeccionan los
límites, los privilegios y el estado de salud de ambos contenedores.

**Acceptance Scenarios**:

1. **Dado** el entorno local, **Cuando** se levanta, **Entonces** ambos contenedores quedan en estado
   saludable y la aplicación funciona completa.
2. **Dado** el entorno en marcha, **Cuando** se inspecciona, **Entonces** cada contenedor tiene límites
   de memoria, procesador y número de procesos, y funciona sin privilegios añadidos.

---

### User Story 8 - Las consultas repetidas de una ciudad no gastan cupo (Priority: P2)

Varias personas consultan la misma ciudad en pocos minutos. La primera consulta se pide al proveedor y
las siguientes reciben los mismos datos, con su hora de observación, aunque en ese momento el servicio
esté saturado.

**Why this priority**: permite atender a más personas con el mismo cupo. Los topes de US1 ya protegen a
los proveedores sin ella, así que se puede entregar después.

**Independent Test**: con un proveedor simulado y un reloj controlado, se consulta varias veces la misma
ciudad antes y después de los 5 minutos, con el proveedor disponible, caído y saturado, y se comprueban
las llamadas que recibe y los datos servidos.

**Acceptance Scenarios**:

1. **Dada** una ciudad cuyo clima se obtuvo hace menos de 5 minutos, **Cuando** otra persona la consulta
   o alguien pulsa "Actualizar", **Entonces** recibe los mismos datos con la misma hora de observación y
   el proveedor no recibe ninguna llamada.
2. **Dada** una ciudad cuyo clima se obtuvo hace 5 minutos o más, **Cuando** se consulta, **Entonces** se
   pide de nuevo al proveedor.
3. **Dado** el servicio saturado y una respuesta guardada vigente, **Cuando** se consulta esa ciudad,
   **Entonces** se muestran sus datos con normalidad; cuando deja de estar vigente, se muestra el
   mensaje de saturación.
4. **Dado** un fallo del proveedor, **Cuando** se reintenta, **Entonces** se vuelve a llamar al proveedor.
5. **Dado** un pronóstico guardado, **Cuando** empieza un nuevo día en la ciudad, **Entonces** la consulta
   siguiente lo pide de nuevo y "Hoy" corresponde al nuevo día.
6. **Dada** una observación guardada que supera las 2 horas mientras está guardada, **Cuando** se sirve,
   **Entonces** aparece marcada como desactualizada.
7. **Dado** el máximo de respuestas guardadas, **Cuando** se obtiene la de otra ciudad, **Entonces** se
   descarta la más antigua y la nueva se guarda.
8. **Dado** el servicio saturado y una ciudad con el clima guardado y vigente, pero sin pronóstico
   guardado, **Cuando** se muestra esa ciudad, **Entonces** el clima actual aparece completo y la sección
   del pronóstico muestra el mensaje de saturación y el botón "Reintentar".

---

### Edge Cases

- **Operación con dos proveedores**: "Usar mi ubicación" usa GeoNames y Open-Meteo. Si cualquiera de
  los dos no está disponible por saturación, no se llama a ninguno, para no gastar cupo en vano.
- **Peticiones simultáneas cerca del tope**: el consumo nunca supera el tope, aunque lleguen a la vez.
- **Petición inválida con el servicio saturado**: prevalece el rechazo por inválida (FR-080); una petición inválida no consume.
- **Llamada que falla o agota su tiempo**: cuenta para el tope, porque el proveedor pudo contarla.
- **Cupo todavía agotado al terminar la pausa**: si el proveedor vuelve a informarlo, empieza otra
  pausa, según FR-005.
- **Reinicio del servicio**: el consumo contado y las respuestas guardadas se pierden, porque no hay
  persistencia; el margen entre el tope y el cupo absorbe en parte lo primero.
- **Saturación tras "Actualizar"**: si no hay una respuesta guardada vigente, se comporta como un fallo al obtener el clima: no quedan datos
  anteriores en pantalla, solo el mensaje.
- **Saturación al identificar la ciudad**: el mensaje aparece donde aparecería el error de
  identificación, y desaparece al escribir en el cuadro de búsqueda.
- **Borrar el texto durante la espera**: si el texto queda por debajo de 3 caracteres antes de los
  300 ms, no se hace ninguna búsqueda.
- **Contenido de exactamente 1024 bytes**: se acepta por tamaño.
- **Varios motivos de rechazo a la vez**: prevalece el primero del orden de FR-080; por ejemplo, un
  contenido de formato no admitido y tamaño excesivo se rechaza con 415.
- **Contenido enviado a una ruta u operación que no lo acepta**: se responde como si no lo llevara, sin
  interpretarlo ni acumularlo en memoria.
- **Formato JSON con juego de caracteres declarado**: se acepta.
- **Coordenadas en los extremos** (±90, ±180) y con valor 0: son válidas; un 0 no es un dato ausente.
- **Configuración de topes no válida** (cero, negativa o no numérica): el servicio no arranca y el
  registro indica qué valor corregir.
- **Consultas simultáneas de una ciudad sin respuesta guardada**: cada una puede llamar al proveedor; todas
  cuentan para el tope.
- **Clima guardado y pronóstico no, o al revés**: cada uno tiene su propia vigencia; se sirve el guardado y
  se pide el otro.
- **Respuesta correcta con datos ausentes**: se guarda; los datos ausentes se siguen mostrando como "-".
- **Ciudad elegida por búsqueda o por ubicación**: si sus coordenadas son iguales, comparten la respuesta
  guardada, porque la clave es siempre la ciudad.
- **Nuevo día en la ciudad con el servicio saturado**: el pronóstico guardado ya no se sirve; se muestra el
  mensaje de saturación.

## Requirements *(mandatory)*

### Functional Requirements

**Uso acotado de los proveedores (US1)**

- **FR-001**: El consumo de Open-Meteo NO DEBE superar 480 llamadas en ningún período de 60 segundos,
  4 000 en ninguno de 60 minutos ni 8 000 en ninguno de 24 horas, sumando todas las operaciones.
- **FR-002**: El consumo de GeoNames NO DEBE superar 800 créditos en ningún período de 60 minutos ni
  8 000 en ninguno de 24 horas.
- **FR-003**: Los topes de FR-001 y FR-002 DEBEN poder cambiarse por configuración externa, con esos
  valores por defecto.
- **FR-004**: El servicio NO DEBE arrancar con un tope configurado que no sea un entero positivo.
- **FR-005**: Cuando un proveedor informe que su cupo está agotado, el sistema DEBE dejar de llamarlo
  durante 60 segundos si el proveedor indica que se agotó el cupo por minuto, y durante 15 minutos en
  cualquier otro caso.
- **FR-006**: La saturación de un proveedor NO DEBE impedir las operaciones que no lo usan.
- **FR-007**: Una operación que necesita varios proveedores NO DEBE llamar a ninguno si alguno de
  ellos está saturado.
- **FR-008**: El sistema DEBE volver a atender las peticiones sin intervención manual cuando termina
  la saturación.
- **FR-009**: Una petición válida que no se atiende por saturación DEBE responder 503 con el código
  nuevo `SERVICE_BUSY`, distinto de los de proveedor no disponible y tiempo agotado.
- **FR-010**: El contrato de la API DEBE incluir la respuesta de FR-009 en las cuatro operaciones antes
  de implementarla.
- **FR-011**: Si el cliente abandona una petición, el frontend DEBE cancelar su llamada en curso al
  backend.
- **FR-012**: La búsqueda DEBE lanzarse cuando pasan 300 ms sin cambios en el texto. Es una excepción
  explícita a FR-004 de 001 ("con cada cambio del texto"); la lista mostrada sigue correspondiendo
  siempre al texto actual y SC-002 de 001 se mantiene. Con 3 caracteres o más, desde cada cambio del
  texto la lista anterior DEBE dejar de mostrarse y DEBE aparecer la indicación de carga (FR-025 de 001),
  también durante la espera.

**Mensaje de saturación (US1)**

- **FR-014**: Ante `SERVICE_BUSY`, la pantalla DEBE mostrar "El servicio está saturado. Inténtalo de
  nuevo más tarde." en el lugar donde mostraría el error de esa operación. Es una excepción explícita,
  solo en cuanto al texto, a: de 001, FR-009a, FR-021, FR-022, SC-009, el escenario 6 de US2, los
  escenarios 2 y 3 de US3 y el supuesto "Error interno"; de 002, FR-014 y el escenario 3 de US3; de 003,
  el caso "Error al cargar el clima"; y de 004, FR-020, FR-022, FR-022a, SC-004, los escenarios de US3 y
  el caso "Fallan ambos".
- **FR-015**: Con el mensaje de saturación, el usuario DEBE conservar las mismas formas de reintentar
  que con el error al que sustituye.
- **FR-016**: La pantalla NO DEBE reintentar por sí sola una petición rechazada por saturación.
- **FR-017**: El mensaje DEBE provenir del catálogo de mensajes.
- **FR-018**: El mensaje DEBE anunciarse a las tecnologías de asistencia igual que el error al que
  sustituye.
- **FR-019**: El mensaje DEBE leerse completo a 320 px de ancho sin scroll horizontal.

**Contenido acotado (US2)**

- **FR-020**: La operación de ubicación DEBE rechazar con 413, en ambos componentes, todo contenido de
  más de 1024 bytes. Es la única operación que acepta contenido.
- **FR-021**: El rechazo por tamaño DEBE producirse sin esperar a recibir el contenido completo, se
  declare o no el tamaño.
- **FR-022**: La operación de ubicación DEBE rechazar con 415 todo contenido que no se declare como
  JSON.

**Respuestas coherentes (US3)**

- **FR-023**: En los parámetros de consulta, las coordenadas ausentes, vacías, fuera de rango o que
  no sean un número decimal (signo opcional, dígitos y, si la hay, parte decimal con punto) DEBEN rechazarse con 400 `INVALID_REQUEST`.
- **FR-024**: Una posición de inicio de búsqueda que no sea un entero decimal de 0 a 99 DEBE rechazarse
  con 400 `INVALID_REQUEST`; si se omite, vale 0.
- **FR-025**: Un contenido que no sea un objeto con latitud y longitud numéricas y dentro de rango DEBE
  rechazarse con 400 `INVALID_REQUEST`. Se admite cualquier forma de número válida en JSON.
- **FR-026**: Una petición rechazada por FR-020 a FR-025, FR-027 o FR-079 NO DEBE producir llamadas a proveedores.
- **FR-027**: Ambos componentes DEBEN responder 404 a toda ruta que no forme parte de lo que publican
  (en el backend, las del contrato en el acceso de la API y las de FR-042 en el de operación) y 405 a
  todo método no admitido. El backend DEBE responder 406 a un formato de respuesta que no ofrece. Ninguno
  de estos casos DEBE responderse con un estado de error interno.
- **FR-028**: Los rechazos de FR-020, FR-022, FR-079 y, en las rutas de la API, FR-027 DEBEN llevar el cuerpo de
  error del contrato con el código `INVALID_REQUEST`, o ningún cuerpo cuando el método o el formato
  pedido no lo permitan.
- **FR-029**: El contrato DEBE documentar, antes de implementarlos, las respuestas 413 y 415 de la
  operación de ubicación y el formato de las coordenadas de FR-023 en los parámetros de consulta.
- **FR-030**: Un error causado por la petición del cliente NO DEBE registrarse con nivel de error.
- **FR-079**: Las operaciones de la API de ambos componentes DEBEN rechazar con 400 `INVALID_REQUEST` los
  parámetros de consulta cuya codificación no sea válida. La página y los recursos estáticos quedan fuera.
- **FR-080**: Cuando concurran varios motivos, el rechazo DEBE seguir este orden: 404, 405, 415, 406, 413,
  400 y, por último, 503 por saturación.
- **FR-081**: Las rutas y operaciones que no aceptan contenido NO DEBEN interpretar ni acumular en memoria
  el que reciban.

**Protecciones del navegador (US4)**

- **FR-031**: Las respuestas del frontend DEBEN indicar al navegador que solo cargue recursos del propio
  servicio.
- **FR-032**: Las respuestas del frontend DEBEN impedir que otros sitios muestren la página en un marco.
- **FR-033**: Las respuestas del frontend DEBEN impedir que el navegador interprete un recurso como un
  tipo distinto del declarado.
- **FR-034**: Al seguir un enlace a otro sitio, el navegador NO DEBE enviar más que el origen de
  Chiflete.
- **FR-035**: La página DEBE permitir la geolocalización solo a su propio origen.
- **FR-036**: La página DEBE desactivar la cámara y el micrófono, que no usa.
- **FR-037**: Ninguna respuesta de ambos componentes DEBE llevar cabeceras cuyo fin sea identificar el
  producto o la versión del servidor (`Server`, `X-Powered-By` y equivalentes). Las cabeceras que la
  plataforma necesita para funcionar quedan fuera de este requisito.
- **FR-038**: FR-031 a FR-037 DEBEN cumplirse en todas las respuestas que genera la aplicación: la página,
  los recursos estáticos, la API y los errores. Quedan fuera las que el servidor da a mensajes HTTP mal
  formados, que no llegan a la aplicación.
- **FR-039**: Toda relajación de la política de recursos que exija la plataforma DEBE limitarse a lo
  imprescindible y quedar justificada en el plan.

**Información operativa (US5)**

- **FR-040**: La salud y las métricas del backend DEBEN servirse por un acceso distinto del de la API.
- **FR-041**: El acceso de la API DEBE responder 404 a las rutas de salud y métricas.
- **FR-042**: El acceso de operación DEBE ofrecer solo salud, sin detalles, y métricas.
- **FR-043**: El entorno local NO DEBE publicar el acceso de operación fuera de la red interna.

**Construcción y mantenimiento (US6)**

- **FR-044**: Toda imagen base DEBE estar fijada por un identificador inmutable de su contenido, junto a
  su etiqueta legible.
- **FR-045**: Las actualizaciones de las imágenes base fijadas DEBEN proponerse de forma automática.
- **FR-046**: Las imágenes finales NO DEBEN contener gestores de paquetes de Node, compiladores ni
  herramientas de construcción.
- **FR-047**: La distribución de la herramienta de construcción del backend DEBE verificarse con una
  suma de comprobación versionada antes de usarse.
- **FR-048**: Las propuestas automáticas de versiones nuevas DEBEN esperar 7 días desde su publicación en
  todos los ecosistemas, salvo las que corrigen vulnerabilidades, que no esperan.
- **FR-078**: Las herramientas de construcción y sus dependencias NO DEBEN incluir componentes con
  vulnerabilidades conocidas publicadas para las que exista una versión corregida compatible. Es compatible
  la versión con la que pasa la batería de pruebas completa. Se comprueba al cerrar la funcionalidad.
- **FR-049**: Todos los enlaces de la política de seguridad DEBEN llevar a un destino existente.

**Entorno local (US7)**

- **FR-050**: Cada contenedor del entorno local DEBE tener límites de memoria, procesador y número de
  procesos.
- **FR-051**: Cada contenedor del entorno local DEBE funcionar sin capacidades añadidas, sin posibilidad
  de ganar privilegios y con su sistema de archivos en solo lectura, salvo los temporales que necesite.
- **FR-052**: El entorno local DEBE comprobar la salud de ambos componentes.

**Privacidad, observabilidad y documentación (todas las historias)**

- **FR-053**: Nada de lo añadido por esta funcionalidad DEBE llevar direcciones IP, texto buscado,
  ubicación del usuario ni credenciales a registros, métricas o respuestas de error.
- **FR-054**: Cada petición rechazada por saturación DEBE registrarse con un resultado propio que
  indique el proveedor y el motivo (tope alcanzado o cupo agotado). Amplía los resultados que enumeran
  FR-028a de 001, FR-021 de 002 y FR-034 de 004.
- **FR-055**: El sistema DEBE medir, por proveedor y motivo, cuántas peticiones rechaza por saturación.
- **FR-056**: El frontend DEBE registrar una petición abandonada por el cliente como cancelada, no como
  fallo ni tiempo agotado. Amplía los mismos resultados que FR-054. El backend registra el resultado que
  obtuvo del proveedor, sin necesidad de detectar el abandono.
- **FR-057**: Las decisiones sobre topes, pausa, respuestas guardadas y acceso de operación DEBEN registrarse en un ADR que
  enlace los anteriores a los que complementa.
- **FR-058**: El ADR 0002 y el README del backend DEBEN expresar el cupo de GeoNames en créditos, con su equivalencia en
  identificaciones de ciudad.
- **FR-059**: La configuración nueva DEBE documentarse en el README de cada componente afectado.

**Respuestas guardadas (US8)**

- **FR-013**: El backend DEBE guardar las respuestas correctas de clima actual y de pronóstico, y
  reutilizarlas en las peticiones de la misma ciudad mientras estén vigentes (se detalla en FR-060 a FR-074).
- **FR-060**: La clave de una respuesta guardada DEBE ser el tipo de dato (clima o pronóstico) y las
  coordenadas de la ciudad consultada, comparadas por su valor numérico exacto.
- **FR-061**: Una respuesta guardada DEBE dejar de servirse a los 5 minutos de obtenerse del proveedor;
  servirla no prolonga ese plazo.
- **FR-062**: El sistema NO DEBE guardar las respuestas de la búsqueda de ciudades ni de la identificación
  de la ciudad más cercana, ni el texto buscado, ni la ubicación del usuario.
- **FR-063**: El sistema NO DEBE guardar fallos, tiempos agotados ni rechazos.
- **FR-064**: El sistema DEBE guardar como máximo 1 000 respuestas de clima y 1 000 de pronóstico; al
  alcanzar un máximo, DEBE descartar la obtenida hace más tiempo para guardar la nueva.
- **FR-065**: Una petición atendida con una respuesta guardada NO DEBE llamar al proveedor ni contar como
  consumo, y DEBE atenderse aunque el proveedor esté saturado, en pausa o caído. Es una excepción explícita a
  FR-022, SC-009 y el escenario 3 de US3 de 001, a FR-014 y el escenario 3 de US3 de 002, y a FR-020 de
  004, que siguen rigiendo cuando no hay una respuesta guardada vigente.
- **FR-066**: Un pronóstico guardado NO DEBE servirse si la fecha local de la ciudad ya no es la de su
  primer día. Así se mantiene FR-006 de 004.
- **FR-067**: La marca de dato desactualizado (más de 2 horas, FR-014 y FR-015 de 001) DEBE calcularse en
  el momento de cada petición, también con una respuesta guardada.
- **FR-068**: La hora de observación mostrada DEBE ser siempre la de la observación, no la de la entrega
  ni la del guardado.
- **FR-069**: Elegir una ciudad, identificarla por ubicación, "Actualizar" y "Reintentar" PUEDEN mostrar
  una respuesta guardada vigente. Es una excepción
  explícita a FR-014 y FR-020a de 001, a FR-010 de 002, a FR-018 y FR-021 de 004, al escenario 9
  de US1 de 001, al escenario de 002 sobre "Actualizar", al escenario 6 de US1 de 004 y al supuesto "Sin caché ni
  persistencia" de 004.
- **FR-070**: Las respuestas guardadas DEBEN vivir solo en la memoria del backend, sin relación con ningún
  usuario ni petición. Con esa condición, es una excepción explícita a FR-026 y SC-008 de 001 y a FR-033
  de 004 en lo relativo a las ciudades consultadas. FR-019 de 002 se mantiene: una respuesta guardada no
  indica si la ciudad se buscó o se identificó por ubicación, ni quién la consultó.
- **FR-071**: Las respuestas de la API DEBEN indicar al navegador y a los intermediarios que no las
  guarden, para que el plazo de FR-061 sea el único.
- **FR-072**: El registro de cada petición de clima y pronóstico DEBE indicar si se atendió con una
  respuesta guardada, sin añadir ningún otro dato.
- **FR-073**: El sistema DEBE medir, por tipo de dato, cuántas peticiones atiende con respuestas guardadas
  y cuántas con el proveedor, sin coordenadas ni nombres de ciudad.
- **FR-074**: El contrato DEBE indicar, antes de implementarlo, que el clima y el pronóstico pueden haberse
  obtenido hasta 5 minutos antes.
- **FR-075**: El ADR 0001 (decisión 5) y la guía del proyecto (`CLAUDE.md`, "Sin persistencia ni caché")
  DEBEN actualizarse para reflejar las respuestas guardadas y que sigue sin haber persistencia.

**Límite por cliente (todas las historias)**

- **FR-076**: La aplicación NO DEBE leer, guardar ni usar la dirección IP del cliente.
- **FR-077**: La documentación del proyecto DEBE indicar, como condición obligatoria antes de publicar el
  servicio, un límite de frecuencia por cliente en el borde del despliegue, más estricto en la operación
  de ubicación.
- **FR-082**: La misma lista de condiciones previas DEBE incluir además: que solo el frontend sea accesible
  desde internet; que la red interna admita solo las comunicaciones necesarias; que todo el acceso público
  use HTTPS y el navegador lo recuerde; límites de tamaño y de tiempo de las peticiones en el borde; la
  credencial suministrada por un gestor de secretos; registros de acceso sin IP, texto buscado ni
  ubicación; y alertas por saturación y por fallos de los proveedores.

### Key Entities

- **Tope de proveedor**: proveedor, período y consumo máximo. Configurable.
- **Consumo reciente**: cantidad usada por proveedor en cada período. Es un total, sin relación con
  ninguna persona ni petición concreta; vive solo en memoria.
- **Pausa de proveedor**: proveedor e instante en que termina. Vive solo en memoria.
- **Respuesta guardada**: tipo de dato, coordenadas de la ciudad, datos del proveedor e instante en que se
  obtuvieron; en el pronóstico, también lo necesario para conocer la fecha local de la ciudad. No
  contiene nada del usuario y vive solo en memoria.

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: Con una demanda de ciudades distintas de 10 veces el tope, secuencial o simultánea, el consumo de cada proveedor
  no supera su tope en ningún período.
- **SC-002**: El 100 % de las peticiones válidas no atendidas por saturación muestra el mensaje de
  saturación, y ninguna otra situación lo muestra.
- **SC-003**: Una petición rechazada por saturación se responde en menos de 500 ms.
- **SC-004**: Escribir de corrido un nombre de 10 letras, con menos de 300 ms entre pulsaciones, produce
  una sola búsqueda.
- **SC-005**: El 100 % de los contenidos por encima del límite enviados a la operación de ubicación se
  rechaza, ningún contenido enviado a otra ruta u operación se interpreta ni se acumula en memoria, y la memoria que usa el servicio en
  ambos casos no depende del tamaño.
- **SC-006**: Ninguna petición de la tabla de casos incorrectos (valores, codificación, métodos, rutas y formatos)
  produce un estado 5xx ni un registro con nivel de error.
- **SC-007**: El recorrido completo de las funcionalidades 001 a 004 se realiza sin ningún aviso de
  política incumplida en el navegador.
- **SC-008**: El 100 % de las imágenes base y de las herramientas de construcción descargadas por los
  archivos de construcción está fijado o verificado por su contenido. No incluye las herramientas de
  análisis de la integración continua, que no intervienen en lo que se construye.
- **SC-009**: Ningún registro, métrica o respuesta de error producido por las pruebas de esta
  funcionalidad contiene IP, texto buscado, ubicación del usuario ni credenciales.
- **SC-010**: Todas las pruebas de las funcionalidades 001 a 004 siguen pasando, salvo las que cambian
  por FR-009, FR-011, FR-012, FR-014, FR-054, FR-056, FR-065, FR-069 y FR-070, y por el traslado de
  FR-040.
- **SC-011**: 100 consultas sucesivas del clima de una misma ciudad en menos de 5 minutos producen una sola
  llamada al proveedor, y lo mismo ocurre con su pronóstico.
- **SC-012**: Ningún clima ni pronóstico servido se obtuvo del proveedor hace 5 minutos o más, y ningún
  pronóstico servido empieza en un día distinto del actual en la ciudad.
- **SC-013**: Tras consultar 10 000 ciudades distintas, hay como máximo 1 000 respuestas guardadas de cada
  tipo.

## Assumptions

- **Cupos de los proveedores** (planes gratuitos, consultados el 2026-12-12): Open-Meteo, 600 llamadas
  por minuto, 5 000 por hora y 10 000 por día; GeoNames, 1 000 créditos por hora y 10 000 por día, a 3
  créditos por identificación. Los topes por defecto son el 80 % de esos cupos: en GeoNames equivalen
  a unas 266 identificaciones por hora y 2 666 por día.
- Open-Meteo limita además a 300 000 llamadas por mes; el tope diario lo respeta (248 000 en 31 días).
  GeoNames puede informar de un cupo semanal agotado, pero no publica su cifra: se trata con la pausa de
  FR-005.
- Que las correcciones de vulnerabilidades se propongan sin espera (FR-048) y que el canal de la política de
  seguridad funcione (FR-049) depende también de la configuración de la plataforma del repositorio.
- Open-Meteo no aclara si el límite es común a sus distintas API; se supone que sí.
- El backend funciona con una sola instancia. Con varias, cada una cuenta y guarda por separado, y
  los topes se reparten por configuración.
- El contenido legítimo de la operación de ubicación ocupa menos de 100 bytes.
- No se añaden cuentas, identificadores de usuario ni almacenamiento persistente.
- La aplicación pide el clima y el pronóstico con las coordenadas de la ciudad elegida o identificada, nunca
  con la ubicación del usuario (FR-009 de 002 y FR-032 de 004).

## Fuera de alcance

- **Límite de frecuencia por cliente**: lo aplica el borde del despliegue, que conoce el origen real de
  cada conexión. Aquí solo se documenta como condición obligatoria antes de publicar (FR-077). Las demás
  condiciones del despliegue se documentan igual (FR-082).
- Manifiestos y configuración del despliegue: red, cifrado en el borde (incluida la obligación de usar
  HTTPS), gestión de secretos, escalado, registros de acceso, alertas, y publicación, análisis y firma
  de imágenes.
- La configuración de la plataforma que aloja el repositorio, que gestiona su propietario.
- Contratar planes de pago o cambiar de proveedor.
