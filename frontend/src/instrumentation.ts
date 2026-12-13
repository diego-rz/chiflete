/**
 * Arranque del servidor (005, research R6): activa la guarda de peticiones, que solo existe en Node.
 * Next.js llama a `register` una vez al iniciar una instancia y espera a que termine antes de atender.
 */
export async function register(): Promise<void> {
  if (process.env.NEXT_RUNTIME === "nodejs") {
    const { start } = await import("./instrumentation-node");
    start();
  }
}
