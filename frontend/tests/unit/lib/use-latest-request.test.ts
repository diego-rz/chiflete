import { act, renderHook } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { useLatestRequest } from "@/lib/use-latest-request";

function deferred<T>() {
  let resolve!: (value: T) => void;
  const promise = new Promise<T>((r) => {
    resolve = r;
  });
  return { promise, resolve };
}

describe("useLatestRequest", () => {
  it("solo aplica la respuesta de la petición más reciente", async () => {
    const { result } = renderHook(() => useLatestRequest());
    const a = deferred<string>();
    const b = deferred<string>();
    const applied: string[] = [];

    act(() => {
      result.current.run(() => a.promise, (value) => applied.push(value));
      result.current.run(() => b.promise, (value) => applied.push(value));
    });
    await act(async () => {
      b.resolve("B");
      await b.promise;
    });
    await act(async () => {
      a.resolve("A");
      await a.promise;
    });

    expect(applied).toEqual(["B"]);
  });

  it("aborta la petición anterior y permite cancelar la última", async () => {
    const { result } = renderHook(() => useLatestRequest());
    const signals: AbortSignal[] = [];
    const applied: string[] = [];

    act(() => {
      result.current.run((signal) => {
        signals.push(signal);
        return new Promise<string>(() => undefined);
      }, (value) => applied.push(value));
      result.current.run((signal) => {
        signals.push(signal);
        return Promise.resolve("B");
      }, (value) => applied.push(value));
      result.current.cancel();
    });
    await act(async () => {
      await Promise.resolve();
    });

    expect(signals[0]?.aborted).toBe(true);
    expect(signals[1]?.aborted).toBe(true);
    expect(applied).toEqual([]);
  });
});

describe("useLatestRequest: el fallo llega a onError (005, FR-014)", () => {
  it("entrega el error de la petición más reciente a onError", async () => {
    const { result } = renderHook(() => useLatestRequest());
    const failure = new Error("fallo");
    const received: unknown[] = [];

    await act(async () => {
      result.current.run(
        () => Promise.reject(failure),
        () => undefined,
        (error) => received.push(error),
      );
      await Promise.resolve();
    });

    expect(received).toEqual([failure]);
  });

  it("no entrega el error de una petición que ya no es la más reciente", async () => {
    const { result } = renderHook(() => useLatestRequest());
    const received: unknown[] = [];
    let failFirst!: (error: Error) => void;
    const first = new Promise<string>((_resolve, reject) => {
      failFirst = reject;
    });

    await act(async () => {
      result.current.run(
        () => first,
        () => undefined,
        (error) => received.push(error),
      );
      result.current.run(
        () => Promise.resolve("B"),
        () => undefined,
      );
      failFirst(new Error("la primera falla tarde"));
      await Promise.resolve();
    });

    expect(received).toEqual([]);
  });
});

describe("useLatestRequest: espera antes de lanzar (005, FR-012)", () => {
  afterEach(() => {
    vi.useRealTimers();
  });

  function setup() {
    vi.useFakeTimers();
    const request = vi.fn(() => Promise.resolve("A"));
    const applied: string[] = [];
    const hook = renderHook(() => useLatestRequest());
    act(() => hook.result.current.run(request, (value) => applied.push(value), undefined, 300));
    return { hook, request, applied };
  }

  it("lanza la petición pasados los 300 ms, y no antes", async () => {
    const { request, applied } = setup();

    await act(async () => {
      await vi.advanceTimersByTimeAsync(299);
    });
    expect(request).not.toHaveBeenCalled();
    await act(async () => {
      await vi.advanceTimersByTimeAsync(1);
    });
    expect(request).toHaveBeenCalledOnce();
    expect(applied).toEqual(["A"]);
  });

  it("cancel() durante la espera descarta la petición", async () => {
    const { hook, request, applied } = setup();

    act(() => hook.result.current.cancel());
    await act(async () => {
      await vi.advanceTimersByTimeAsync(5000);
    });

    expect(request).not.toHaveBeenCalled();
    expect(applied).toEqual([]);
  });

  it("desmontar durante la espera descarta la petición", async () => {
    const { hook, request, applied } = setup();

    hook.unmount();
    await act(async () => {
      await vi.advanceTimersByTimeAsync(5000);
    });

    expect(request).not.toHaveBeenCalled();
    expect(applied).toEqual([]);
  });

  it("volver a llamar a run durante la espera descarta la anterior y reinicia los 300 ms", async () => {
    const { hook, request } = setup();
    const second = vi.fn(() => Promise.resolve("B"));
    await act(async () => {
      await vi.advanceTimersByTimeAsync(200);
    });

    act(() => hook.result.current.run(second, () => undefined, undefined, 300));
    await act(async () => {
      await vi.advanceTimersByTimeAsync(299);
    });
    expect(second).not.toHaveBeenCalled();
    await act(async () => {
      await vi.advanceTimersByTimeAsync(1);
    });

    expect(request).not.toHaveBeenCalled();
    expect(second).toHaveBeenCalledOnce();
  });
});
