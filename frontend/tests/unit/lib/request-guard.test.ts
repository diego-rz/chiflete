// @vitest-environment node
import { mkdirSync, mkdtempSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import {
  BAD_QUERY,
  GUARD_HEADER,
  UNKNOWN_API_PATH,
  guard,
  staticResources,
  type GuardedRequest,
  type GuardedResponse,
} from "@/lib/request-guard";
import { securityHeaders } from "@/lib/security-headers";

/**
 * Guarda de peticiones (005, FR-027, FR-079, research R6): decide sobre la petición antes de que Next.js
 * la procese. Con el servidor real, que cada método, ruta y consulta dé el estado esperado lo comprueban
 * `tests/e2e/unexpected-requests.spec.ts`; aquí, las decisiones y que la guarda nunca lanza.
 */

function request(method: string, url: string, headers: GuardedRequest["headers"] = {}): GuardedRequest {
  return { method, url, headers: { ...headers } };
}

describe("método (FR-027)", () => {
  it.each(["GET", "HEAD"])("la página admite %s y no lo cambia", (method) => {
    const incoming = request(method, "/");

    guard(incoming);

    expect(incoming.method).toBe(method);
  });

  it.each(["POST", "PUT", "PATCH", "DELETE", "OPTIONS", "TRACE", "PROPFIND", "LOCK", "CONNECT", "post", ""])(
    "la página no admite %j: pasa a un método que Next.js rechaza con 405, también en recursos estáticos",
    (method) => {
      for (const url of ["/", "/nope", "/_next/static/chunks/app.js", "/favicon.ico", "/?x=%ZZ"]) {
        const incoming = request(method, url);

        guard(incoming);

        expect(incoming.method, `${method} ${url}`).toBe("DELETE");
      }
    },
  );

  it.each(["GET", "HEAD", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"])(
    "la API conserva %s, que un Route Handler puede atender",
    (method) => {
      const incoming = request(method, "/api/cities?query=cordoba");

      guard(incoming);

      expect(incoming.method).toBe(method);
    },
  );

  it.each(["TRACE", "PROPFIND", "LOCK", "LINK", "SEARCH", "PURGE", "CONNECT", "get", "Post", ""])(
    "la API no atiende %j: pasa a uno que cada ruta responde con su 405 o su 404",
    (method) => {
      const incoming = request(method, "/api/current-weather?latitude=1&longitude=2");

      guard(incoming);

      expect(incoming.method).toBe("DELETE");
    },
  );

  /** Los recursos que existen en el build: lo único bajo `/_next/` que la guarda lleva a la página. */
  const built = new Set(["chunks/app.js", "css/app.css", "media/Fuente[x].woff2"]);
  const exists = (path: string) => built.has(path);

  it.each(["POST", "PUT", "DELETE", "OPTIONS", "TRACE", "PROPFIND"])(
    "un recurso estático que existe con %s se dirige a la página, que responde 405: con el suyo Next.js respondería 500",
    (method) => {
      for (const url of [
        "/_next/static/chunks/app.js",
        "/_next/static/css/app.css?v=1",
        "/_next/static/media/Fuente%5Bx%5D.woff2",
        "/_next/static/media/Fuente[x].woff2",
      ]) {
        const incoming = request(method, url);

        guard(incoming, exists);

        expect(incoming.method, `${method} ${url}`).toBe("DELETE");
        expect(incoming.url, `${method} ${url}`).toBe("/");
      }
    },
  );

  it.each(["POST", "PUT", "DELETE", "OPTIONS", "TRACE", "PROPFIND"])(
    "un recurso de /_next/ que no existe con %s va a una ruta que no se publica y da 404, antes que 405 (FR-080)",
    (method) => {
      for (const url of [
        "/_next/static/chunks/inexistente.js",
        "/_next/static/chunks/",
        "/_next/static/",
        "/_next/static",
        "/_next/static/chunks/../chunks/app.js",
        "/_next/static/%2e%2e/static/chunks/app.js",
        "/_next/static/chunks/app.js/",
        "/_next/static/chunks/%ZZ",
        "/_next/image?url=%2Fa.png",
        "/_next/data/x.json",
        "/_next/",
        "/_next",
      ]) {
        const incoming = request(method, url);

        guard(incoming, exists);

        expect(incoming.method, `${method} ${url}`).toBe("DELETE");
        expect(incoming.url, `${method} ${url}`).toBe(UNKNOWN_API_PATH);
      }
    },
  );

  it("sin recursos construidos todo lo de /_next/ con un método no admitido da 404, y no lanza", () => {
    const incoming = request("POST", "/_next/static/chunks/app.js");

    expect(() => guard(incoming, () => false)).not.toThrow();

    expect(incoming.url).toBe(UNKNOWN_API_PATH);
  });

  it.each(["GET", "HEAD"])("un recurso estático con %s sigue su camino", (method) => {
    const incoming = request(method, "/_next/static/chunks/app.js?v=%ZZ");

    guard(incoming, () => false);

    expect(incoming.method).toBe(method);
    expect(incoming.url).toBe("/_next/static/chunks/app.js?v=%ZZ");
  });

  it("fuera de los recursos de Next.js, la ruta no se toca: una ruta desconocida sigue dando 404 antes que 405", () => {
    const incoming = request("POST", "/nope?x=1");

    guard(incoming);

    expect(incoming.method).toBe("DELETE");
    expect(incoming.url).toBe("/nope?x=1");
  });

  it("una petición sin método se trata como un método no admitido", () => {
    const incoming: GuardedRequest = { url: "/", headers: {} };

    guard(incoming);

    expect(incoming.method).toBe("DELETE");
  });
});

describe("camino de la API (FR-027, FR-080)", () => {
  it.each([
    "/api/",
    "/api/cities/",
    "/api/current-weather/",
    "/api/nearest-city/?x=1",
    "/api/cities/extra/",
    "/api/%ZZ",
    "/api/cities/%ZZ",
    "/api/%C3%28",
    "/api/%",
    "/api/cities%",
    "/api/%FF/",
  ])("%s se dirige a la ruta que responde 404 con el cuerpo del contrato", (url) => {
    const incoming = request("GET", url);

    guard(incoming);

    expect(incoming.url).toBe(UNKNOWN_API_PATH);
    expect(UNKNOWN_API_PATH.startsWith("/api/")).toBe(true);
    expect(incoming.headers[GUARD_HEADER], "la consulta de una ruta desconocida no se marca").toBeUndefined();
  });

  it.each(["/api", "/api/cities", "/api/cities?query=c%C3%B3rdoba", "/api/nope", "/api/cities%2F", "/api/a/b/c", "/apix/"])(
    "%s sigue su camino sin cambios",
    (url) => {
      const incoming = request("GET", url);

      guard(incoming);

      expect(incoming.url).toBe(url);
    },
  );

  it("fuera de la API una barra final o un camino mal codificado no se tocan", () => {
    for (const url of ["/nope/", "/%ZZ", "/_next/static/"]) {
      const incoming = request("GET", url);

      guard(incoming);

      expect(incoming.url).toBe(url);
    }
  });
});

describe("codificación de la consulta (FR-079)", () => {
  const invalid = ["%ZZ", "%", "%A", "%G1", "%C3%28", "%FF", "%C0%AF", "%ED%A0%80", "%80", "%E0%80%80", "%F8%88%80%80%80"];

  it.each(invalid)("una consulta de la API con %s se marca, sea el nombre o el valor", (bad) => {
    for (const query of [`x=${bad}`, `${bad}=1`, `query=cordoba&x=${bad}`, `latitude=${bad}&longitude=1`, `a=1&&b=${bad}&c`]) {
      const incoming = request("GET", `/api/cities?${query}`);

      guard(incoming);

      expect(incoming.headers[GUARD_HEADER], query).toBe(BAD_QUERY);
      expect(incoming.url, "el camino sigue siendo el publicado").toBe(`/api/cities?${query}`);
    }
  });

  it.each([
    "query=C%C3%B3rdoba",
    "query=San+Juan",
    "x=%C3%B3",
    "x=%7E%2B%25",
    "query=%E2%82%AC%E2%82%AC%E2%82%AC",
    "latitude=%2D31.42&longitude=-64.18",
    "x=%F0%9F%99%82",
    "x=%c3%b3%e2%82%ac",
    "",
    "&&",
    "x",
    "x=",
    "=1",
  ])("la consulta %j, bien codificada, no se marca", (query) => {
    const incoming = request("GET", `/api/cities?${query}`);

    guard(incoming);

    expect(incoming.headers[GUARD_HEADER]).toBeUndefined();
  });

  it("también se marca en las demás operaciones y métodos de la API", () => {
    for (const [method, path] of [
      ["HEAD", "/api/current-weather"],
      ["GET", "/api/daily-forecast"],
      ["POST", "/api/nearest-city"],
    ] as const) {
      const incoming = request(method, `${path}?x=%ZZ`);

      guard(incoming);

      expect(incoming.headers[GUARD_HEADER], `${method} ${path}`).toBe(BAD_QUERY);
    }
  });

  it("la página y los recursos estáticos quedan fuera: no se marca ni se rechaza", () => {
    for (const url of ["/?x=%ZZ", "/_next/static/chunks/app.js?v=%FF", "/nope?x=%"]) {
      const incoming = request("GET", url);

      guard(incoming);

      expect(incoming.headers[GUARD_HEADER], url).toBeUndefined();
      expect(incoming.url).toBe(url);
    }
  });
});

describe("destino que no es un camino (FR-027, FR-030)", () => {
  it.each(["OPTIONS", "GET", "HEAD", "POST", "DELETE", "PUT", "TRACE"])(
    "%s * va a una ruta que no se publica y da 404, sin 500",
    (method) => {
      const incoming = request(method, "*");

      guard(incoming);

      expect(incoming.url).toBe(UNKNOWN_API_PATH);
      expect(["GET", "HEAD", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"]).toContain(incoming.method);
    },
  );

  it.each(["", "x", "host:80", "api/cities", "*?x=%ZZ", "%2fapi", "\\api", "http:/api"])(
    "el destino %j, que no empieza por / ni es una URL absoluta, va a la ruta que da 404",
    (url) => {
      const incoming = request("GET", url);

      guard(incoming);

      expect(incoming.url).toBe(UNKNOWN_API_PATH);
    },
  );

  it("la guarda tampoco lanza ni deja el destino roto con una URL absoluta ilegible", () => {
    for (const url of ["http://", "http://[::1", "http://host:99999/x", "https://%/x"]) {
      const incoming = request("GET", url);

      expect(() => guard(incoming), url).not.toThrow();
      expect(incoming.url, url).toBe(UNKNOWN_API_PATH);
    }
  });

  it.each([
    ["GET", "http://host/api/zqm/", UNKNOWN_API_PATH],
    ["GET", "http://host/api/cities", "/api/cities"],
    ["GET", "https://host:8080/nope?x=1", "/nope?x=1"],
    ["GET", "http://host", "/"],
    ["GET", "http://host?x=1", "/?x=1"],
  ])("el destino en forma absoluta %s %s se trata como su camino y consulta", (method, url, expected) => {
    const incoming = request(method, url);

    guard(incoming);

    expect(incoming.url).toBe(expected);
  });

  it("en forma absoluta se aplican las mismas reglas: consulta mal codificada, método y recurso interno", () => {
    const badQuery = request("GET", "http://host/api/cities?query=%ZZ");
    guard(badQuery);
    expect(badQuery.url).toBe("/api/cities?query=%ZZ");
    expect(badQuery.headers[GUARD_HEADER]).toBe(BAD_QUERY);

    const post = request("POST", "http://host/");
    guard(post);
    expect(post.method).toBe("DELETE");
    expect(post.url).toBe("/");

    const asset = request("POST", "http://host/_next/static/chunks/app.js");
    guard(asset, (path) => path === "chunks/app.js");
    expect(asset.method).toBe("DELETE");
    expect(asset.url).toBe("/");
  });

  it("el destino en forma absoluta con codificación no válida en el camino de la API va a la ruta 404", () => {
    const incoming = request("GET", "http://host/api/%ZZ");

    guard(incoming);

    expect(incoming.url).toBe(UNKNOWN_API_PATH);
  });
});

describe("recursos construidos (FR-080)", () => {
  let dir: string;

  beforeEach(() => {
    dir = mkdtempSync(join(tmpdir(), "chiflete-static-"));
    mkdirSync(join(dir, "chunks", "hondo"), { recursive: true });
    writeFileSync(join(dir, "chunks", "app.js"), "");
    writeFileSync(join(dir, "chunks", "hondo", "otro.css"), "");
    mkdirSync(join(dir, "media"));
    writeFileSync(join(dir, "media", "Fuente[x].woff2"), "");
  });

  afterEach(() => {
    rmSync(dir, { recursive: true, force: true });
  });

  it("reconoce los archivos del directorio, a cualquier profundidad", () => {
    const exists = staticResources(dir);

    expect(exists("chunks/app.js")).toBe(true);
    expect(exists("chunks/hondo/otro.css")).toBe(true);
    expect(exists("media/Fuente[x].woff2")).toBe(true);
  });

  it("no reconoce directorios, rutas inexistentes, ni salidas del directorio", () => {
    const exists = staticResources(dir);

    for (const path of ["", "chunks", "chunks/", "chunks/nada.js", "../chunks/app.js", "chunks/../chunks/app.js", "/chunks/app.js", "chunks//app.js", "chunks\\app.js", "chunks/app.js/"]) {
      expect(exists(path), path).toBe(false);
    }
  });

  it("solo recorre el directorio una vez, y cuando hace falta", () => {
    const exists = staticResources(dir);
    expect(exists("chunks/app.js")).toBe(true);

    writeFileSync(join(dir, "chunks", "nuevo.js"), "");

    expect(exists("chunks/nuevo.js")).toBe(false);
  });

  it("si el directorio no existe, nada existe y no lanza", () => {
    const exists = staticResources(join(dir, "no-existe"));

    expect(() => exists("chunks/app.js")).not.toThrow();
    expect(exists("chunks/app.js")).toBe(false);
  });
});

describe("cabecera interna: lo que envía el cliente no tiene efecto (FR-079)", () => {
  it.each(["", "1", "true", "ok", "valid", BAD_QUERY, "invalid-encoding", "%ZZ", "x".repeat(300)])(
    "con %j: se borra antes de decidir",
    (value) => {
      for (const url of ["/api/cities?query=cordoba", "/", "/api/nope", "/api/cities/", "/_next/static/a.js"]) {
        const incoming = request("GET", url, { [GUARD_HEADER]: value, accept: "*/*" });

        guard(incoming);

        expect(incoming.headers[GUARD_HEADER], url).toBeUndefined();
        expect(incoming.headers.accept, "las demás cabeceras no se tocan").toBe("*/*");
      }
    },
  );

  it("un valor del cliente tampoco sobrevive cuando la consulta está mal codificada: lo fija la guarda", () => {
    const incoming = request("GET", "/api/cities?x=%ZZ", { [GUARD_HEADER]: ["otro", "valor"] });

    guard(incoming);

    expect(incoming.headers[GUARD_HEADER]).toBe(BAD_QUERY);
  });
});

describe("la guarda nunca lanza (FR-027)", () => {
  const log = vi.fn<(line: string) => void>();

  beforeEach(() => {
    log.mockReset();
    vi.spyOn(console, "error").mockImplementation((line: unknown) => log(String(line)));
  });

  afterEach(() => {
    vi.restoreAllMocks();
  });

  function expectOneLineWithoutData(secret: string): void {
    expect(log).toHaveBeenCalledTimes(1);
    const line = log.mock.calls[0]?.[0] ?? "";
    const parsed = JSON.parse(line) as Record<string, unknown>;
    expect(parsed["log.level"]).toBe("ERROR");
    expect(typeof parsed["@timestamp"]).toBe("string");
    expect(line).not.toContain(secret);
  }

  it("una petición sin URL se deja pasar sin registrar nada: no hay qué decidir", () => {
    const incoming: GuardedRequest = { method: "GET", headers: { [GUARD_HEADER]: "x" } };

    expect(() => guard(incoming)).not.toThrow();
    expect(incoming.headers[GUARD_HEADER]).toBeUndefined();
    expect(log).not.toHaveBeenCalled();
  });

  it("una petición sin cabeceras no lanza y registra una línea sin datos de la petición", () => {
    const incoming = { method: "GET", url: "/api/cities?query=zqmsecret&x=%ZZ" } as unknown as GuardedRequest;

    expect(() => guard(incoming)).not.toThrow();
    expectOneLineWithoutData("zqmsecret");
  });

  it("si cambiar el método falla, lo registra sin datos de la petición y sigue", () => {
    const incoming = request("PUT", "/zqmsecret");
    Object.defineProperty(incoming, "method", {
      get: () => "PUT",
      set: () => {
        throw new TypeError("zqmsecret no se puede cambiar");
      },
    });

    expect(() => guard(incoming)).not.toThrow();
    expectOneLineWithoutData("zqmsecret");
  });

  it("si cambiar la URL falla, lo registra sin datos de la petición y sigue", () => {
    const incoming = request("GET", "/api/zqmsecret/");
    Object.defineProperty(incoming, "url", {
      get: () => "/api/zqmsecret/",
      set: () => {
        throw new Error("zqmsecret");
      },
    });

    expect(() => guard(incoming)).not.toThrow();
    expectOneLineWithoutData("zqmsecret");
  });

  it("si las cabeceras no se pueden modificar, lo registra sin datos de la petición y sigue", () => {
    const headers = Object.freeze({ [GUARD_HEADER]: "x" });
    const incoming: GuardedRequest = { method: "GET", url: "/api/cities?query=zqmsecret", headers };

    expect(() => guard(incoming)).not.toThrow();
    expectOneLineWithoutData("zqmsecret");
  });

  it("algo que no es una petición tampoco lanza", () => {
    for (const value of [null, undefined, 42, "texto", {}]) {
      expect(() => guard(value as unknown as GuardedRequest)).not.toThrow();
    }
    expect(log.mock.calls.every(([line]) => !line.includes("texto"))).toBe(true);
  });

  it("si registrar falla, tampoco lanza", () => {
    vi.spyOn(console, "error").mockImplementation(() => {
      throw new Error("la salida está cerrada");
    });
    const incoming = { method: "GET", url: "/x" } as unknown as GuardedRequest;

    expect(() => guard(incoming)).not.toThrow();
  });
});


describe("cabeceras de protección (005, US4, FR-031 a FR-036, FR-038, research R7)", () => {
  /** Una respuesta de Node: una cabecera por nombre, sin importar las mayúsculas, y la última escritura gana. */
  function response(): GuardedResponse & { stored: Map<string, string> } {
    const stored = new Map<string, string>();
    return { stored, setHeader: (name, value) => stored.set(name.toLowerCase(), String(value)) };
  }

  const expected = new Map(securityHeaders().map(({ key, value }) => [key.toLowerCase(), value]));

  it.each([
    ["la página", "GET", "/"],
    ["un recurso estático", "GET", "/_next/static/chunks/app.js"],
    ["la API", "GET", "/api/cities?query=cordoba"],
    ["la API con contenido", "POST", "/api/nearest-city"],
    ["un método que no se admite", "TRACE", "/"],
    ["una ruta de la API con barra final (redirección)", "GET", "/api/cities/"],
    ["una ruta con dos barras", "GET", "//"],
    ["el destino `*`", "OPTIONS", "*"],
    ["un camino de la API mal codificado", "GET", "/api/%ZZ"],
  ])("pone las cinco cabeceras en %s", (_name, method, url) => {
    const out = response();

    guard(request(method, url), () => false, out);

    // `Cache-Control: no-store` de la API no es una de las cinco: se comprueba aparte (005, US8, FR-071).
    out.stored.delete("cache-control");
    expect(out.stored).toEqual(expected);
  });

  it("las pone también cuando la petición no tiene URL ni método", () => {
    const out = response();

    guard({ headers: {} }, () => false, out);

    expect(out.stored).toEqual(expected);
  });

  it("la guarda sigue decidiendo sobre la petición con una respuesta presente", () => {
    const incoming = request("PUT", "/");

    guard(incoming, () => false, response());

    expect(incoming.method).toBe("DELETE");
  });

  it("sin respuesta, la guarda se comporta como antes", () => {
    const incoming = request("PUT", "/");

    expect(() => guard(incoming)).not.toThrow();
    expect(incoming.method).toBe("DELETE");
  });

  it("fija cada cabecera una sola vez: no usa append, que duplicaría la de headers() de Next.js", () => {
    const calls: string[] = [];
    const out: GuardedResponse = { setHeader: (name) => void calls.push(name.toLowerCase()) };

    guard(request("GET", "/"), () => false, out);

    expect(calls.sort()).toEqual([...expected.keys()].sort());
  });

  it.each([undefined, null, {}, { setHeader: "no es una función" }, "texto", 42])(
    "una respuesta inesperada (%j) no lanza ni impide decidir sobre la petición",
    (unexpected) => {
      vi.spyOn(console, "error").mockImplementation(() => undefined);
      const incoming = request("PUT", "/");

      expect(() => guard(incoming, () => false, unexpected as unknown as GuardedResponse)).not.toThrow();
      expect(incoming.method).toBe("DELETE");
      vi.restoreAllMocks();
    },
  );

  it("si fijar una cabecera falla, lo registra sin datos de la petición, intenta las demás y sigue", () => {
    const error = vi.spyOn(console, "error").mockImplementation(() => undefined);
    const fixed: string[] = [];
    const out: GuardedResponse = {
      setHeader: (name) => {
        if (name.toLowerCase() === "x-frame-options") throw new Error("zqmsecret");
        fixed.push(name.toLowerCase());
      },
    };
    const incoming = request("PUT", "/zqmsecret");

    expect(() => guard(incoming, () => false, out)).not.toThrow();

    expect(incoming.method).toBe("DELETE");
    expect(fixed).toHaveLength(expected.size - 1);
    expect(error).toHaveBeenCalledTimes(1);
    expect(String(error.mock.calls[0]?.[0])).not.toContain("zqmsecret");
    vi.restoreAllMocks();
  });
});

describe("Cache-Control: no-store en la API (005, US8, FR-071)", () => {
  function response(): GuardedResponse & { stored: Map<string, string>; calls: string[] } {
    const stored = new Map<string, string>();
    const calls: string[] = [];
    return {
      stored,
      calls,
      setHeader: (name, value) => {
        calls.push(name.toLowerCase());
        stored.set(name.toLowerCase(), String(value));
      },
    };
  }

  it.each([
    ["la API", "GET", "/api/cities?query=cordoba"],
    ["la API con contenido", "POST", "/api/nearest-city"],
    ["la raíz de la API", "GET", "/api"],
    ["una ruta de la API que no se publica", "GET", "/api/no-existe"],
    ["un método que la API no admite", "TRACE", "/api/cities"],
    ["una ruta de la API con barra final (redirección)", "GET", "/api/cities/"],
    ["un camino de la API mal codificado", "GET", "/api/%ZZ"],
    ["una consulta de la API mal codificada", "GET", "/api/cities?query=%ZZ"],
    ["la API en forma absoluta", "GET", "http://localhost/api/current-weather?latitude=1&longitude=1"],
    ["un destino que no es un camino, que responde la ruta 404 de la API", "OPTIONS", "*"],
  ])("la respuesta de %s lleva no-store, una sola vez", (_name, method, url) => {
    const out = response();

    guard(request(method, url), () => false, out);

    expect(out.stored.get("cache-control")).toBe("no-store");
    expect(out.calls.filter((name) => name === "cache-control")).toHaveLength(1);
  });

  it.each([
    ["la página", "GET", "/"],
    ["un recurso estático", "GET", "/_next/static/chunks/app.js"],
    ["una ruta que solo empieza como la API", "GET", "/apis"],
  ])("la respuesta de %s no lleva no-store: se puede guardar", (_name, method, url) => {
    const out = response();

    guard(request(method, url), () => false, out);

    expect(out.stored.has("cache-control")).toBe(false);
  });

  it("si fijarlo falla, lo registra sin datos de la petición y las cinco de protección siguen puestas", () => {
    const error = vi.spyOn(console, "error").mockImplementation(() => undefined);
    const stored = new Set<string>();
    const out: GuardedResponse = {
      setHeader: (name) => {
        if (name.toLowerCase() === "cache-control") throw new Error("zqmsecret");
        stored.add(name.toLowerCase());
      },
    };

    expect(() => guard(request("GET", "/api/zqmsecret"), () => false, out)).not.toThrow();

    expect(stored.size).toBe(securityHeaders().length);
    expect(error).toHaveBeenCalledTimes(1);
    expect(String(error.mock.calls[0]?.[0])).not.toContain("zqmsecret");
    vi.restoreAllMocks();
  });
});

describe("rutas internas de Next.js que no se publican (005, FR-027, FR-030, FR-080)", () => {
  /** Los recursos que existen en el build: lo único de /_next/ que se publica es lo de /_next/static. */
  const built = new Set(["chunks/app.js"]);
  const exists = (path: string) => built.has(path);

  const NOT_PUBLISHED = [
    "/_next/image",
    "/_next/image?url=%2Fa.png&w=64&q=75",
    "/_next/image/",
    "/_next/data/BUILD/index.json",
    "/_next/data/x.json?x=%ZZ",
    "/_next/webpack-hmr",
    "/_next/static",
    "/_next/",
    "/_next",
    "/_next/otra/ruta",
    "/_next/imagen",
  ];

  it.each(["GET", "HEAD"])(
    "%s a una ruta de /_next/ que no es de /_next/static va a la ruta que responde 404, sin llegar a Next.js",
    (method) => {
      for (const url of NOT_PUBLISHED) {
        const incoming = request(method, url);

        guard(incoming, exists);

        expect(incoming.url, `${method} ${url}`).toBe(UNKNOWN_API_PATH);
        expect(incoming.method, `${method} ${url}`).toBe(method);
      }
    },
  );

  it("lo mismo en forma absoluta y con cualquier recurso construido: solo se publica /_next/static", () => {
    for (const url of ["http://localhost/_next/image?url=%2Fa.png", "http://localhost:3000/_next/data/x.json"]) {
      const incoming = request("GET", url);

      guard(incoming, () => true);

      expect(incoming.url, url).toBe(UNKNOWN_API_PATH);
    }
  });

  it.each(["GET", "HEAD"])("un recurso de /_next/static sigue su camino con %s, exista o no en el build", (method) => {
    for (const url of ["/_next/static/chunks/app.js", "/_next/static/chunks/nada.js?v=%ZZ"]) {
      const incoming = request(method, url);

      guard(incoming, exists);

      expect(incoming.url, `${method} ${url}`).toBe(url);
      expect(incoming.method, `${method} ${url}`).toBe(method);
    }
  });

  it("un camino que solo se parece a /_next/ no se toca", () => {
    for (const url of ["/_nextx/image", "/x/_next/image", "/_next-image"]) {
      const incoming = request("GET", url);

      guard(incoming, exists);

      expect(incoming.url, url).toBe(url);
    }
  });
});

describe("segmentos de punto en el camino (005, FR-027, FR-079)", () => {
  const DOTTED = [
    "/x/../api/cities?query=c%ZZor",
    "/x/../api/cities/",
    "/x/./api/cities",
    "/api/../api/cities?query=c%ZZor",
    "/api/cities/..",
    "/api/cities/.",
    "/x/%2e%2e/api/cities?query=c%ZZor",
    "/x/%2E%2E/api/cities",
    "/x/.%2e/api/cities",
    "/x/%2e./api/cities",
    "/x/%2e/api/cities",
    "/../api/cities",
    "/_next/static/chunks/../../image",
    "/_next/static/%2e%2e/image",
    "/./",
    "/..",
    "/..?x=1",
  ];

  it.each(["GET", "HEAD", "POST", "OPTIONS"])(
    "un camino con segmentos . o .., también codificados, va a la ruta que responde 404, con %s",
    (method) => {
      for (const url of DOTTED) {
        const incoming = request(method, url);

        guard(incoming);

        expect(incoming.url, `${method} ${url}`).toBe(UNKNOWN_API_PATH);
        expect(incoming.headers[GUARD_HEADER], `${method} ${url}`).toBeUndefined();
      }
    },
  );

  it("la respuesta lleva Cache-Control: no-store, como toda la ruta de la API que responde 404", () => {
    const calls: [string, string][] = [];
    const response: GuardedResponse = { setHeader: (name, value) => calls.push([name, value]) };

    guard(request("GET", "/x/../api/cities/"), undefined, response);

    expect(calls.map(([name]) => name.toLowerCase())).toContain("cache-control");
  });

  it("los puntos que no son un segmento completo no son un segmento de punto", () => {
    for (const url of ["/a.b/c", "/api/cities?query=a/../b", "/api/.well-known", "/api/c..d", "/x/...", "/x/%2e%2e%2e/y"]) {
      const incoming = request("GET", url);

      guard(incoming);

      expect(incoming.url, url).not.toBe(UNKNOWN_API_PATH);
    }
  });
});
