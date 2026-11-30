// @vitest-environment node
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { POST } from "@/app/api/nearest-city/route";

describe("POST /api/nearest-city", () => {
  const fetchMock = vi.fn<typeof fetch>();

  beforeEach(() => {
    vi.stubGlobal("fetch", fetchMock);
    vi.stubEnv("BACKEND_URL", "http://backend.internal:8080");
    vi.spyOn(console, "log").mockImplementation(() => undefined);
    fetchMock.mockReset();
  });

  afterEach(() => {
    vi.unstubAllGlobals();
    vi.unstubAllEnvs();
    vi.restoreAllMocks();
  });

  function request(body: string): Request {
    return new Request("http://localhost:3000/api/nearest-city", {
      method: "POST",
      headers: { "content-type": "application/json" },
      body,
    });
  }

  it("reenvía la ubicación al backend por POST, en el cuerpo y no en la URL", async () => {
    const answer = '{"city":{"id":3860259,"name":"Córdoba","latitude":-31.40648,"longitude":-64.18853},"distance":1.7}';
    fetchMock.mockResolvedValue(new Response(answer, { status: 200, headers: { "content-type": "application/json" } }));

    const response = await POST(request('{"latitude":-31.42,"longitude":-64.18}'));

    const [url, init] = fetchMock.mock.calls[0] ?? [];
    expect(String(url)).toBe("http://backend.internal:8080/api/v1/nearest-city");
    expect(init?.method).toBe("POST");
    expect(JSON.parse(String(init?.body))).toEqual({ latitude: -31.42, longitude: -64.18 });
    expect(response.status).toBe(200);
    expect(await response.json()).toEqual(JSON.parse(answer));
  });

  it("reenvía los errores del backend tal cual", async () => {
    fetchMock.mockResolvedValue(
      new Response('{"code":"NO_CITY_FOUND"}', { status: 404, headers: { "content-type": "application/json" } }),
    );

    const response = await POST(request('{"latitude":-45,"longitude":-50}'));

    expect(response.status).toBe(404);
    expect(await response.json()).toEqual({ code: "NO_CITY_FOUND" });
  });

  it("un cuerpo que no es JSON responde 400 INVALID_REQUEST sin llamar al backend", async () => {
    const response = await POST(request("no es json"));

    expect(response.status).toBe(400);
    expect(await response.json()).toEqual({ code: "INVALID_REQUEST" });
    expect(fetchMock).not.toHaveBeenCalled();
  });
});
