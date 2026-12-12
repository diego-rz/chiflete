# Java

- Deserialización: `ObjectInputStream`, XStream, SnakeYAML sin `SafeConstructor`, XML con DTD.
- XML: `DocumentBuilderFactory`/`SAXParserFactory`/`XMLInputFactory` con entidades externas desactivadas.
- Expresiones: SpEL, OGNL o plantillas evaluadas con entrada del usuario.
- `Runtime.exec`/`ProcessBuilder` con entrada.
- Expresiones regulares con entrada del usuario o con retroceso catastrófico (ReDoS).
- `java.net.http.HttpClient`: `connectTimeout` solo cubre la conexión; la petición necesita su propio
  `timeout`. `followRedirects` en `NEVER` o `NORMAL`, nunca `ALWAYS`.
- Aleatoriedad: `SecureRandom` cuando importa.
- Dependencias: Maven (`pom.xml`), plugins incluidos; repositorios no oficiales declarados.
