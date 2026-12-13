import { expect, test as base } from "@playwright/test";

/**
 * Detector de incumplimientos de la política de contenido (005, US4, FR-031, SC-007).
 *
 * El navegador avisa de cada recurso, script o estilo que la política (`Content-Security-Policy`) le
 * impide usar con un evento `securitypolicyviolation`. Este `test` registra esos eventos en todas las
 * páginas y marcos del contexto, desde antes de que cargue cualquier script de la página, y hace fallar
 * la prueba si queda alguno: el recorrido de una funcionalidad no puede incumplir su propia política.
 *
 * Se usa en lugar del de `@playwright/test`, que el resto de especificaciones solo cambian en la
 * importación (`import { expect, test } from "./policy"`): no cambia lo que afirman. Es un fixture
 * automático, así que no hay que pedirlo ni llamarlo.
 *
 * Una prueba que provoca un incumplimiento a propósito (por ejemplo, para comprobar que la política
 * está en vigor) pide el fixture `policy` y declara lo ocurrido con {@link PolicyWatcher.takeAll}, que
 * lo devuelve y lo retira: lo que quede al terminar la prueba la hace fallar.
 */

/** Lo que el navegador informa de un incumplimiento. Ningún dato de la persona: solo lo de la página. */
export interface PolicyViolation {
  /** Directiva que se incumplió (`style-src-attr`, `img-src`...). */
  directive: string;
  /** Lo bloqueado: una URL, `inline` o `eval`. */
  blocked: string;
  /** Documento que lo intentó. */
  document: string;
  /** Primeros caracteres del código en línea bloqueado, si el navegador lo informa. */
  sample: string;
}

/** Incumplimientos registrados desde el comienzo de la prueba. */
export class PolicyWatcher {
  private readonly found: PolicyViolation[] = [];

  /** @internal Lo llama el navegador por la función expuesta. */
  record(violation: PolicyViolation): void {
    this.found.push(violation);
  }

  /** Los que hay ahora, sin retirarlos. */
  violations(): readonly PolicyViolation[] {
    return [...this.found];
  }

  /** Devuelve los incumplimientos registrados y los retira: la prueba los declara como esperados. */
  takeAll(): PolicyViolation[] {
    return this.found.splice(0);
  }
}

/** Nombre de la función que el navegador llama al producirse un incumplimiento. */
const BINDING = "__chifletePolicyViolation";

export const test = base.extend<{ policy: PolicyWatcher }>({
  policy: [
    async ({ context }, use) => {
      const watcher = new PolicyWatcher();
      await context.exposeFunction(BINDING, (violation: PolicyViolation) => watcher.record(violation));
      await context.addInitScript((binding: string) => {
        // En la fase de captura y en `document`: así llega también lo que ocurre antes de que exista `body`.
        document.addEventListener(
          "securitypolicyviolation",
          (event) => {
            const report = (window as unknown as Record<string, (violation: PolicyViolation) => void>)[binding];
            report?.({
              directive: event.effectiveDirective,
              blocked: event.blockedURI,
              document: event.documentURI,
              sample: event.sample,
            });
          },
          true,
        );
      }, BINDING);

      await use(watcher);

      expect(
        watcher.violations(),
        "(005, FR-031, SC-007) el navegador informó incumplimientos de la política de contenido",
      ).toEqual([]);
    },
    { auto: true },
  ],
});

export { expect };
