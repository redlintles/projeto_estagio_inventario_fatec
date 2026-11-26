import { it, expect, vi, afterEach } from "vitest";
import { request, formatMoney, download, locationLabel, ApiError } from "./api";
import { describeError } from "./errors";
afterEach(() => vi.unstubAllGlobals());
it("propaga erro de conflito sem tratar como sucesso", async () => {
  vi.stubGlobal(
    "fetch",
    vi.fn().mockResolvedValue({
      ok: false,
      json: async () => ({ message: "O ativo mudou." }),
    }),
  );
  await expect(request("sync", "token", {})).rejects.toThrow("O ativo mudou.");
});
it("envia token e preserva payload JSON", async () => {
  const fetch = vi
    .fn()
    .mockResolvedValue({ ok: true, json: async () => ({ id: "1" }) });
  vi.stubGlobal("fetch", fetch);
  await request("assets", "token", { condition: 5 });
  expect(fetch.mock.calls[0][1].headers.Authorization).toBe("Bearer token");
  expect(JSON.parse(fetch.mock.calls[0][1].body)).toEqual({ condition: 5 });
});

it("formata somas grandes sem perder centavos", () => {
  expect(formatMoney("99999999999999999.99")).toBe(
    "R$ 99.999.999.999.999.999,99",
  );
});

it("mostra o motivo da recusa de exportação ao usuário", async () => {
  vi.stubGlobal(
    "fetch",
    vi.fn().mockResolvedValue({
      ok: false,
      status: 400,
      json: async () => ({
        message: "O relatório excede 20.000 bens ou registros.",
      }),
    }),
  );
  await expect(
    download("reports/byLocation", "token", "relatorio.xlsx"),
  ).rejects.toThrow("20.000");
});
it("trata erros HTML do proxy sem mostrar conteúdo técnico", async () => {
  vi.stubGlobal(
    "fetch",
    vi.fn().mockResolvedValue({
      ok: false,
      status: 502,
      json: async () => {
        throw new Error("HTML recebido");
      },
    }),
  );
  await expect(request("assets", "token")).rejects.toThrow("Confira a conexão");
});
it("identifica localizações por código e descrição", () => {
  expect(
    locationLabel({
      code: "LAB-01",
      description: "Laboratório de Informática 1",
    }),
  ).toBe("LAB-01 - Laboratório de Informática 1");
});
it("guarda detalhes técnicos e código do erro devolvidos pela API", async () => {
  vi.stubGlobal(
    "fetch",
    vi.fn().mockResolvedValue({
      ok: false,
      status: 409,
      json: async () => ({
        message: "Este ativo já foi conferido neste inventário.",
        code: "CONFLICT",
        requestId: "E-1A2B3C4D",
        details: { requestId: "E-1A2B3C4D", exception: "ConflictException" },
      }),
    }),
  );
  const error = await request<never>("inventories/1/scans", "token", {}).catch(
    (e: ApiError) => e,
  );
  expect(error).toBeInstanceOf(ApiError);
  expect(error.requestId).toBe("E-1A2B3C4D");
  const described = describeError(error);
  expect(described.message).toContain("já foi conferido");
  expect(described.details).toContain("Exceção: ConflictException");
});
it("explica falha de rede sem mostrar a mensagem do navegador", async () => {
  vi.stubGlobal(
    "fetch",
    vi.fn().mockRejectedValue(new TypeError("Failed to fetch")),
  );
  const error = await request<never>("assets", "token").catch(
    (e: ApiError) => e,
  );
  expect(error.status).toBe(0);
  expect(error.message).toContain("Não foi possível se comunicar");
  expect(describeError(error).details).toContain("Failed to fetch");
});
