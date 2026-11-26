import { describe, expect, it } from "vitest";
import {
  ConflictException,
  NotFoundException,
  PayloadTooLargeException,
} from "@nestjs/common";
import { QueryFailedError } from "typeorm";
import { z } from "zod";
import { buildErrorBody } from "../src/errors";
import { parse } from "../src/validation";

const request = {
  method: "POST",
  originalUrl: "/api/assets?patrimony=123",
  url: "",
};

describe("Mensagens de erro", () => {
  it("troca textos padrão em inglês por mensagem explicativa e inclui detalhes", () => {
    const body = buildErrorBody(new NotFoundException(), request);
    expect(body.statusCode).toBe(404);
    expect(body.message).toMatch(/não foi encontrado/);
    expect(body.code).toBe("NOT_FOUND");
    expect(body.requestId).toMatch(/^E-[0-9A-F]{8}$/);
    expect(body.details.requestId).toBe(body.requestId);
    expect(body.details.path).toBe("/api/assets");
    expect(body.details.method).toBe("POST");
    expect(body.details.exception).toBe("NotFoundException");
  });

  it("preserva a mensagem de negócio e os campos extras", () => {
    const body = buildErrorBody(
      new ConflictException({ message: "Ativo mudou.", current: { id: 1 } }),
      request,
    );
    expect(body.message).toBe("Ativo mudou.");
    expect(body.current).toEqual({ id: 1 });
  });

  it("traduz erros do Multer", () => {
    const body = buildErrorBody(
      new PayloadTooLargeException("File too large"),
      request,
    );
    expect(body.message).toMatch(/até 8 MB/);
    expect(body.details.technicalMessage).toContain("File too large");
  });

  it("explica violação de unicidade sem expor valores", () => {
    const error = new QueryFailedError("INSERT ...", ["segredo"], {
      code: "23505",
      constraint: "assets_patrimony_key",
      table: "assets",
      detail: "Key (patrimony)=(segredo) already exists.",
      message:
        'duplicate key value violates unique constraint "assets_patrimony_key"',
    } as unknown as Error);
    const body = buildErrorBody(error, request);
    expect(body.statusCode).toBe(409);
    expect(body.message).toMatch(/número de patrimônio/);
    expect(body.details.database).toMatchObject({
      sqlState: "23505",
      constraint: "assets_patrimony_key",
    });
    expect(JSON.stringify(body)).not.toContain("segredo");
  });

  it("não devolve o conteúdo do JSON malformado", () => {
    const error = Object.assign(
      new SyntaxError(
        'Unexpected token s, "{"senha":"segredo" is not valid JSON',
      ),
      { type: "entity.parse.failed" },
    );
    const body = buildErrorBody(error, request);
    expect(body.message).toContain("JSON inválido");
    expect(JSON.stringify(body)).not.toContain("segredo");
  });

  it("descreve erros de validação campo a campo, sem ecoar a entrada", () => {
    const schema = z
      .object({ patrimony: z.string().min(1), password: z.string().min(12) })
      .strict();
    try {
      parse(schema, { patrimony: "", password: "curta" });
      throw new Error("deveria falhar");
    } catch (error) {
      const body = buildErrorBody(error, request);
      expect(body.code).toBe("VALIDATION_FAILED");
      expect(body.message).toContain("Patrimônio não pode ficar em branco");
      expect(body.message).toContain(
        "Senha precisa ter pelo menos 12 caracteres",
      );
      expect(body.fields).toHaveLength(2);
      expect(JSON.stringify(body)).not.toContain('"curta"');
    }
  });

  it("informa campo obrigatório ausente", () => {
    expect.assertions(1);
    try {
      parse(z.object({ email: z.email() }), {});
    } catch (error) {
      expect(buildErrorBody(error, request).message).toBe(
        "Não foi possível salvar: E-mail é obrigatório e não foi informado.",
      );
    }
  });

  it("não expõe pilha de chamadas em produção", () => {
    const previous = process.env.NODE_ENV;
    process.env.NODE_ENV = "production";
    try {
      const body = buildErrorBody(new Error("falha"), request);
      expect(body.statusCode).toBe(500);
      expect(body.details.stack).toBeUndefined();
    } finally {
      process.env.NODE_ENV = previous;
    }
  });
});
