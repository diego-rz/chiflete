# Node.js y npm

- `package-lock.json` versionado y `npm ci` en builds; sin dependencias desde URLs o git sin fijar.
- Scripts de instalación (`postinstall`) de dependencias: considerar `--ignore-scripts` donde se pueda.
- Dependencias de desarrollo fuera de la imagen de producción.
- Prototype pollution: `Object.assign`/merge profundo con JSON no confiable.
- `child_process`, `eval`, `new Function`, `vm` con entrada.
- Expresiones regulares con entrada del usuario (ReDoS).
- `fetch` saliente con `AbortSignal.timeout`; sin seguir redirecciones a otros hosts cuando reenvía
  peticiones (`redirect: "manual"` o `"error"`).
- Versiones de Node fuera de soporte.
