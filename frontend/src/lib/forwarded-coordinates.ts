/**
 * La consulta con las coordenadas de la petición, para reenviarla al backend (005, FR-023).
 *
 * Se reenvía lo que llegó, como texto: sin `Number()`, que convertiría un valor ausente en 0 y uno ilegible en
 * `NaN`. El formato y el rango los decide el backend, en un solo sitio. Una coordenada ausente no se reenvía.
 */
export function coordinates(request: Request): string {
  const params = new URL(request.url).searchParams;
  const forwarded = new URLSearchParams();
  for (const name of ["latitude", "longitude"]) {
    const value = params.get(name);
    if (value !== null) forwarded.set(name, value);
  }
  return forwarded.toString();
}
